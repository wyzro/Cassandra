package com.wyzro.cassandra.feature

import com.wyzro.cassandra.automation.AutomationActions
import com.wyzro.cassandra.automation.AutomationAuth
import com.wyzro.cassandra.automation.AutomationCommand
import com.wyzro.cassandra.automation.AutomationContract
import com.wyzro.cassandra.automation.AutomationDecision
import com.wyzro.cassandra.automation.AutomationRateLimiter
import com.wyzro.cassandra.automation.AutomationRejection
import com.wyzro.cassandra.automation.handleAutomationIntent
import com.wyzro.cassandra.core.domain.CassandraBackup
import com.wyzro.cassandra.core.domain.ReleaseAsset
import com.wyzro.cassandra.core.domain.ReleaseCandidate
import com.wyzro.cassandra.core.domain.UpdateLogic
import com.wyzro.cassandra.core.domain.containsSecrets
import com.wyzro.cassandra.core.domain.redactedForExport
import com.wyzro.cassandra.core.model.AppUpdateChannel
import com.wyzro.cassandra.core.model.DownloadMode
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.MediaMetadata
import com.wyzro.cassandra.core.model.PlaylistEntry
import com.wyzro.cassandra.core.model.QualityPreset
import com.wyzro.cassandra.core.model.SecretProtector
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.fakes.testJson
import com.wyzro.cassandra.feature.home.BulkSort
import com.wyzro.cassandra.feature.home.PerItemOverride
import com.wyzro.cassandra.feature.home.PlaylistSort
import com.wyzro.cassandra.feature.home.perItemOptions
import com.wyzro.cassandra.feature.home.playlistEntryKeys
import com.wyzro.cassandra.feature.home.playlistPreviewHeightDp
import com.wyzro.cassandra.feature.home.playlistSelectionKeys
import com.wyzro.cassandra.feature.home.sortBulkUrls
import com.wyzro.cassandra.feature.home.sortPlaylistEntries
import com.wyzro.cassandra.notification.ActiveNotificationStyle
import com.wyzro.cassandra.notification.LiveNotificationDecision
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkflowTest {
    private fun settings() = AppSettings(
        destinationUri = "content://default",
        videoDestinationUri = "content://video",
        audioDestinationUri = "content://audio",
        captionFirst = true,
    )

    @Test
    fun perItemUrlPlanUsesItemModeDestinationAndCaptions() {
        val base = DownloadOptions(mode = DownloadMode.VIDEO)
        val overrides = mapOf(
            "https://a.example/1" to PerItemOverride(mode = DownloadMode.AUDIO),
        )
        val plan = EnqueueDownloads.planUrls(
            settings = settings(),
            urls = listOf("https://a.example/1", "https://b.example/2"),
            options = base,
            meteredNetwork = false,
            perItemOptions = perItemOptions(base, overrides),
        )
        assertEquals(DownloadMode.AUDIO, plan.specs[0].options.mode)
        assertEquals("content://audio", plan.specs[0].destinationUri)
        assertTrue(plan.specs[0].options.writeSubtitles)
        assertEquals(DownloadMode.VIDEO, plan.specs[1].options.mode)
        assertEquals("content://video", plan.specs[1].destinationUri)
    }

    @Test
    fun perItemPlaylistPlanKeysByEntryId() {
        val entries = listOf(
            PlaylistEntry("one", "https://a.example/1", "One", index = 1),
            PlaylistEntry("two", "https://a.example/2", "Two", index = 2),
        )
        val metadata = MediaMetadata(
            id = "list",
            title = "List",
            playlistEntries = entries,
        )
        val base = DownloadOptions(
            mode = DownloadMode.VIDEO,
            preset = QualityPreset.BEST,
        )
        val plan = EnqueueDownloads.planMetadata(
            settings = settings(),
            url = "https://a.example/list",
            metadata = metadata,
            selectedEntries = entries.reversed(),
            options = base,
            perItemOptions = perItemOptions(
                base,
                mapOf(
                    "two" to PerItemOverride(
                        mode = DownloadMode.AUDIO,
                        audioFormat = "flac",
                    ),
                    "one" to PerItemOverride(preset = QualityPreset.P480),
                ),
            ),
        )
        assertEquals(listOf("Two", "One"), plan.specs.map { it.title })
        assertEquals(DownloadMode.AUDIO, plan.specs[0].options.mode)
        assertEquals("flac", plan.specs[0].options.audioFormat)
        assertEquals("content://audio", plan.specs[0].destinationUri)
        assertEquals(QualityPreset.P480, plan.specs[1].options.preset)
        assertEquals("content://video", plan.specs[1].destinationUri)
    }

    @Test
    fun overrideEncodeDecodeRoundTripsAndDropsInvalid() {
        val overrides = mapOf(
            "https://a.example/1" to PerItemOverride(
                mode = DownloadMode.AUDIO,
                preset = QualityPreset.P720,
                audioFormat = "mp3",
            ),
        )
        assertEquals(
            overrides,
            PerItemOverride.decodeAll(PerItemOverride.encodeAll(overrides)),
        )
        assertTrue(
            PerItemOverride.decodeAll(
                listOf("k\tNOPE\tCUSTOM_FORMAT\texe", "broken", "\tAUDIO\t\t"),
            ).isEmpty(),
        )
        // A preset override clears a shared format selector.
        val applied = PerItemOverride(preset = QualityPreset.P360).applyTo(
            DownloadOptions(formatSelector = "137+140"),
        )
        assertEquals("", applied.formatSelector)
    }

    @Test
    fun playlistAndBulkSorting() {
        val entries = listOf(
            PlaylistEntry("b", "https://x/b", "Beta", durationSeconds = 30, index = 2),
            PlaylistEntry("a", "https://x/a", "alpha", durationSeconds = 90, index = 1),
            PlaylistEntry("c", "https://x/c", "Gamma", durationSeconds = 10, index = 3),
        )
        assertEquals(
            listOf("a", "b", "c"),
            sortPlaylistEntries(entries, PlaylistSort.INDEX_ASC).map { it.id },
        )
        assertEquals(
            listOf("c", "b", "a"),
            sortPlaylistEntries(entries, PlaylistSort.INDEX_DESC).map { it.id },
        )
        assertEquals(
            listOf("a", "b", "c"),
            sortPlaylistEntries(entries, PlaylistSort.TITLE_ASC).map { it.id },
        )
        assertEquals(
            listOf("c", "b", "a"),
            sortPlaylistEntries(entries, PlaylistSort.TITLE_DESC).map { it.id },
        )
        assertEquals(
            listOf("c", "b", "a"),
            sortPlaylistEntries(entries, PlaylistSort.DURATION_ASC).map { it.id },
        )
        assertEquals(
            listOf("a", "b", "c"),
            sortPlaylistEntries(entries, PlaylistSort.DURATION_DESC).map { it.id },
        )

        val urls = listOf(
            "https://b.example/2",
            "https://a.example/9",
            "https://a.example/1",
        )
        assertEquals(urls, sortBulkUrls(urls, BulkSort.ORIGINAL))
        assertEquals(
            listOf(urls[2], urls[1], urls[0]),
            sortBulkUrls(urls, BulkSort.URL_ASC),
        )
        assertEquals(
            listOf(urls[0], urls[1], urls[2]),
            sortBulkUrls(urls, BulkSort.URL_DESC),
        )
        assertEquals(
            listOf(urls[2], urls[1], urls[0]),
            sortBulkUrls(urls, BulkSort.HOST_ASC),
        )
        assertEquals(
            listOf(urls[0], urls[2], urls[1]),
            sortBulkUrls(urls, BulkSort.HOST_DESC),
        )
    }

    @Test
    fun playlistPreviewHeightAndKeysFollowVisibleEntries() {
        assertEquals(0, playlistPreviewHeightDp(0))
        assertEquals(76, playlistPreviewHeightDp(1))
        assertEquals(160, playlistPreviewHeightDp(2))
        assertEquals(360, playlistPreviewHeightDp(5))
        assertEquals(360, playlistPreviewHeightDp(100))

        val duplicates = listOf(
            PlaylistEntry("same", "https://x/same", "One", index = 1),
            PlaylistEntry("same", "https://x/same", "Two", index = 2),
            PlaylistEntry("same", "https://x/same", "Again", index = 2),
        )
        assertEquals(
            listOf("1:same", "2:same", "2:same#1"),
            playlistEntryKeys(duplicates),
        )
        // Duplicate entries share one selection key, so they are
        // selected, counted, and enqueued once.
        assertEquals(listOf("same"), playlistSelectionKeys(duplicates))
        // Sorting keeps each entry's key with the entry.
        val sorted = sortPlaylistEntries(
            duplicates,
            PlaylistSort.INDEX_DESC,
        )
        assertEquals(
            listOf("2:same", "2:same#1", "1:same"),
            playlistEntryKeys(sorted),
        )
    }

    private val token = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFG"

    private fun evaluate(
        enabled: Boolean = true,
        storedToken: String = token,
        action: String? = AutomationContract.ACTION,
        providedToken: String? = token,
        command: String? = "enqueue_url",
        url: String? = "https://a.example/watch?v=1",
        extraKeys: Set<String> = setOf("token", "command", "url"),
        hasData: Boolean = false,
    ) = AutomationAuth.evaluate(
        enabled, storedToken, action, providedToken, command, url,
        extraKeys, hasData,
    )

    private fun rejection(decision: AutomationDecision) =
        (decision as AutomationDecision.Rejected).reason

    @Test
    fun automationAcceptsOnlyAllowlistedCommands() {
        val accepted = evaluate() as AutomationDecision.Accepted
        assertEquals(AutomationCommand.ENQUEUE_URL, accepted.request.command)
        assertEquals("https://a.example/watch?v=1", accepted.request.url)
        listOf("pause_all", "resume_all", "cancel_all").forEach { command ->
            val decision = evaluate(
                command = command,
                url = null,
                extraKeys = setOf("token", "command"),
            )
            assertTrue(decision is AutomationDecision.Accepted)
        }
    }

    @Test
    fun automationRejectsDisabledBadTokenAndExtras() {
        assertEquals(
            AutomationRejection.DISABLED,
            rejection(evaluate(enabled = false)),
        )
        assertEquals(
            AutomationRejection.BAD_TOKEN,
            rejection(evaluate(providedToken = "x".repeat(43))),
        )
        assertEquals(
            AutomationRejection.BAD_TOKEN,
            rejection(evaluate(providedToken = null)),
        )
        assertEquals(
            AutomationRejection.BAD_TOKEN,
            rejection(evaluate(storedToken = "short", providedToken = "short")),
        )
        assertEquals(
            AutomationRejection.WRONG_ACTION,
            rejection(evaluate(action = "com.example.OTHER")),
        )
        assertEquals(
            AutomationRejection.WRONG_ACTION,
            rejection(evaluate(hasData = true)),
        )
        // Custom arguments, cookies, and settings changes are not extras
        // this contract accepts; one unknown extra rejects everything.
        listOf("arguments", "cookies", "settings", "options").forEach { extra ->
            assertEquals(
                AutomationRejection.UNEXPECTED_EXTRA,
                rejection(evaluate(extraKeys = setOf("token", "command", "url", extra))),
            )
        }
        assertEquals(
            AutomationRejection.UNKNOWN_COMMAND,
            rejection(evaluate(command = "delete_all")),
        )
    }

    @Test
    fun automationValidatesUrlsStrictly() {
        listOf(
            null,
            "",
            "ytsearch5:cats",
            "ftp://a.example/file",
            "https://user:pass@a.example/watch",
            "https://a.example/watch v=1",
            "https:///watch",
            "--exec=rm",
        ).forEach { bad ->
            assertEquals(
                AutomationRejection.INVALID_URL,
                rejection(evaluate(url = bad)),
            )
        }
        // Queue commands must not carry a URL.
        assertEquals(
            AutomationRejection.INVALID_URL,
            rejection(evaluate(command = "pause_all")),
        )
        assertTrue(AutomationAuth.isValidAutomationUrl("http://a.example:8080/x"))
        assertFalse(AutomationAuth.isValidAutomationUrl("https://a.example:99999/x"))
    }

    @Test
    fun automationRateLimiterAndTokenGeneration() {
        val limiter = AutomationRateLimiter(maxAttempts = 3, windowMillis = 1000)
        assertTrue(limiter.tryAcquire(0))
        assertTrue(limiter.tryAcquire(100))
        assertTrue(limiter.tryAcquire(200))
        assertFalse(limiter.tryAcquire(300))
        assertTrue(limiter.tryAcquire(1001))

        val generated = AutomationAuth.generateToken()
        assertTrue(generated.length >= 43)
        assertTrue(generated.all { it.isLetterOrDigit() || it == '-' || it == '_' })
        assertFalse(generated == AutomationAuth.generateToken())
    }

    @Test
    fun appUpdateChannelSelectsStableVsBeta() {
        fun candidate(tag: String, prerelease: Boolean, draft: Boolean = false) =
            ReleaseCandidate(
                tag = tag,
                prerelease = prerelease,
                draft = draft,
                notes = "",
                assets = listOf(
                    ReleaseAsset(
                        "app-arm64-v8a-release.apk",
                        "https://github.com/wyzro/Cassandra/releases/download/$tag/app.apk",
                    ),
                ),
            )
        val candidates = listOf(
            candidate("v1.1.0", prerelease = false),
            candidate("v1.2.0-beta.1", prerelease = true),
            candidate("v1.3.0", prerelease = false, draft = true),
            candidate("v0.9.0", prerelease = false),
        )
        assertEquals(
            "v1.1.0",
            UpdateLogic.selectRelease(
                candidates, AppUpdateChannel.STABLE, "1.0.0",
            )?.tag,
        )
        assertEquals(
            "v1.2.0-beta.1",
            UpdateLogic.selectRelease(
                candidates, AppUpdateChannel.BETA, "1.0.0",
            )?.tag,
        )
        // A stable newer than the beta wins on the beta channel too.
        assertEquals(
            "v1.2.0",
            UpdateLogic.selectRelease(
                candidates + candidate("v1.2.0", prerelease = false),
                AppUpdateChannel.BETA,
                "1.0.0",
            )?.tag,
        )
        // Nothing newer than the installed build.
        assertNull(
            UpdateLogic.selectRelease(
                candidates, AppUpdateChannel.BETA, "1.2.0-beta.1",
            ),
        )
        assertNull(
            UpdateLogic.selectRelease(
                candidates, AppUpdateChannel.STABLE, "1.1.0",
            ),
        )
    }

    @Test
    fun liveNotificationDecisionGuardsPlatformVersions() {
        assertEquals(
            ActiveNotificationStyle.COMPAT,
            LiveNotificationDecision.decide(35, 0, true, true),
        )
        assertEquals(
            ActiveNotificationStyle.COMPAT,
            LiveNotificationDecision.decide(37, 0, true, false),
        )
        // API 36.0 has ProgressStyle but not promoted ongoing.
        assertEquals(
            ActiveNotificationStyle.PROGRESS_STYLE,
            LiveNotificationDecision.decide(36, 0, true, true),
        )
        assertEquals(
            ActiveNotificationStyle.PROGRESS_STYLE_PROMOTED,
            LiveNotificationDecision.decide(36, 1, true, true),
        )
        assertEquals(
            ActiveNotificationStyle.PROGRESS_STYLE,
            LiveNotificationDecision.decide(37, 0, false, true),
        )
        assertEquals(
            ActiveNotificationStyle.PROGRESS_STYLE_PROMOTED,
            LiveNotificationDecision.decide(37, 1, true, true),
        )
    }

    @Test
    fun settingsDefaultsAndAutomationTokenSecretRoundTrip() {
        val defaults = AppSettings()
        assertEquals(AppUpdateChannel.STABLE, defaults.appUpdateChannel)
        assertFalse(defaults.automationEnabled)
        assertEquals("", defaults.automationToken)

        val protector = object : SecretProtector {
            override fun protect(field: String, value: String): String =
                "protected:" + value.reversed()

            override fun reveal(field: String, stored: String): String =
                stored.removePrefix("protected:").reversed()
        }
        val json = testJson(protector)
        val settings = AppSettings(
            appUpdateChannel = AppUpdateChannel.BETA,
            automationEnabled = true,
            automationToken = token,
        )
        val encoded = json.encodeToString(settings)
        assertFalse(encoded.contains(token))
        val decoded = json.decodeFromString<AppSettings>(encoded)
        assertEquals(AppUpdateChannel.BETA, decoded.appUpdateChannel)
        assertTrue(decoded.automationEnabled)
        assertEquals(token, decoded.automationToken)

        // Backups never carry the token or leave automation on.
        val backup = CassandraBackup(
            exportedAtMillis = 1,
            settings = settings,
        )
        assertTrue(backup.containsSecrets(json))
        val redacted = backup.redactedForExport(json)
        assertFalse(redacted.settings.automationEnabled)
        assertEquals("", redacted.settings.automationToken)
        assertEquals(
            AppUpdateChannel.BETA,
            redacted.settings.appUpdateChannel,
        )
        assertFalse(json.encodeToString(redacted).contains(token))
    }

    private class RecordingActions : AutomationActions {
        val enqueued = mutableListOf<Pair<List<DownloadSpec>, Boolean?>>()
        var pauseCount = 0
        var resumeCount = 0
        var cancelCount = 0

        override fun enqueue(specs: List<DownloadSpec>, wifiOnly: Boolean?) {
            enqueued += specs to wifiOnly
        }

        override fun pauseAll() {
            pauseCount += 1
        }

        override fun resumeAll() {
            resumeCount += 1
        }

        override fun cancelAll() {
            cancelCount += 1
        }

        fun totalCalls(): Int =
            enqueued.size + pauseCount + resumeCount + cancelCount
    }

    private fun handle(
        actions: RecordingActions,
        settings: AppSettings = AppSettings(
            automationEnabled = true,
            automationToken = token,
        ),
        action: String? = AutomationContract.ACTION,
        providedToken: String? = token,
        command: String? = "enqueue_url",
        url: String? = "https://a.example/watch?v=1",
        extraKeys: Set<String> = setOf("token", "command", "url"),
        hasData: Boolean = false,
    ): Boolean = handleAutomationIntent(
        settings = settings,
        action = action,
        providedToken = providedToken,
        command = command,
        url = url,
        extraKeys = extraKeys,
        hasData = hasData,
        actions = actions,
    )

    @Test
    fun acceptedEnqueueDispatchesPlannedSpec() {
        val actions = RecordingActions()
        assertTrue(handle(actions))
        assertEquals(1, actions.enqueued.size)
        val (specs, wifiOnly) = actions.enqueued.single()
        assertEquals(1, specs.size)
        assertEquals("https://a.example/watch?v=1", specs.single().url)
        assertEquals(null, wifiOnly)
    }

    @Test
    fun queueCommandsDispatchToMatchingAction() {
        val actions = RecordingActions()
        listOf("pause_all", "resume_all", "cancel_all").forEach { command ->
            assertTrue(
                handle(
                    actions,
                    command = command,
                    url = null,
                    extraKeys = setOf("token", "command"),
                ),
            )
        }
        assertEquals(1, actions.pauseCount)
        assertEquals(1, actions.resumeCount)
        assertEquals(1, actions.cancelCount)
        assertTrue(actions.enqueued.isEmpty())
    }

    @Test
    fun rejectedIntentsDispatchNothing() {
        val actions = RecordingActions()
        assertFalse(
            handle(
                actions,
                settings = AppSettings(
                    automationEnabled = false,
                    automationToken = token,
                ),
            ),
        )
        assertFalse(handle(actions, providedToken = "x".repeat(43)))
        assertFalse(handle(actions, action = "com.example.OTHER"))
        assertFalse(handle(actions, command = "delete_all"))
        assertFalse(handle(actions, url = "ftp://a.example/file"))
        assertFalse(
            handle(
                actions,
                extraKeys = setOf("token", "command", "url", "arguments"),
            ),
        )
        assertFalse(handle(actions, hasData = true))
        assertEquals(0, actions.totalCalls())
    }
}
