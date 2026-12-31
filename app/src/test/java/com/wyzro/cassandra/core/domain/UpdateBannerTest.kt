package com.wyzro.cassandra.core.domain

import com.wyzro.cassandra.core.model.AppUpdateChannel
import com.wyzro.cassandra.core.model.UpdateInfo
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.fakes.FakeAppUpdateGateway
import com.wyzro.cassandra.fakes.FakeSettingsRepository
import com.wyzro.cassandra.feature.settings.AppUpdateController
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateBannerTest {
    private val day = 24L * 60 * 60 * 1000
    private val now = 1_800_000_000_000L

    private fun info(version: String, installedPublishedAt: Long = 0) =
        UpdateInfo(
            version = version,
            notes = "notes",
            apkUrl = "https://github.com/wyzro/Cassandra/releases/" +
                "download/v$version/app.apk",
            apkName = "app.apk",
            installedPublishedAtMillis = installedPublishedAt,
        )

    private fun controller(
        gateway: FakeAppUpdateGateway,
        store: InMemoryUpdateBannerStore,
        clock: () -> Long,
        settings: FakeSettingsRepository = FakeSettingsRepository(),
    ) = AppUpdateController(
        scope = CoroutineScope(Dispatchers.Unconfined),
        settingsRepository = settings,
        appUpdates = gateway,
        bannerStore = store,
        clock = clock,
    )

    @Test
    fun severityByVersionDistance() {
        fun severity(current: String, latest: String) =
            UpdateLogic.severity(current, latest, 0, now)
        assertEquals(UpdateSeverity.NORMAL, severity("1.6.0", "1.7.0"))
        assertEquals(UpdateSeverity.NORMAL, severity("1.6.0", "1.8.2"))
        assertEquals(UpdateSeverity.VERY_OLD, severity("1.6.0", "1.9.0"))
        // A major step alone can be a single release: not very old
        // without age evidence.
        assertEquals(UpdateSeverity.NORMAL, severity("1.9.0", "2.0.0"))
        assertEquals(UpdateSeverity.NORMAL, severity("1.6.0", "2.0.0"))
        assertEquals(UpdateSeverity.NORMAL, severity("1.6.0", "1.6.1"))
        assertEquals(UpdateSeverity.NORMAL, severity("1.6.0", "1.6.0"))
        assertEquals(UpdateSeverity.NORMAL, severity("1.6.0", "1.5.0"))
        assertEquals(
            UpdateSeverity.NORMAL,
            severity("1.7.0-beta.1", "1.7.0"),
        )
        assertEquals(
            UpdateSeverity.VERY_OLD,
            severity("1.6.0", "1.9.0-beta.1"),
        )
        assertEquals(UpdateSeverity.NORMAL, severity("bad", "1.9.0"))
    }

    @Test
    fun severityByInstalledReleaseAge() {
        assertEquals(
            UpdateSeverity.VERY_OLD,
            UpdateLogic.severity("1.6.0", "1.7.0", now - 91 * day, now),
        )
        assertEquals(
            UpdateSeverity.NORMAL,
            UpdateLogic.severity("1.6.0", "1.7.0", now - 90 * day, now),
        )
        // Unknown installed date never triggers the age rule.
        assertEquals(
            UpdateSeverity.NORMAL,
            UpdateLogic.severity("1.6.0", "1.7.0", 0, now),
        )
        // Age evidence makes even a major step very old.
        assertEquals(
            UpdateSeverity.VERY_OLD,
            UpdateLogic.severity("1.9.0", "2.0.0", now - 91 * day, now),
        )
        // Age alone never prompts when already current.
        assertEquals(
            UpdateSeverity.NORMAL,
            UpdateLogic.severity("1.7.0", "1.7.0", now - 365 * day, now),
        )
    }

    @Test
    fun checkThrottleAndSnoozeExpiry() {
        assertTrue(UpdateLogic.isCheckDue(0, now))
        assertFalse(UpdateLogic.isCheckDue(now - 60 * 60 * 1000, now))
        assertTrue(UpdateLogic.isCheckDue(now - day, now))
        assertTrue(UpdateLogic.isCheckDue(now + day, now))

        val until = now + 7 * day
        assertTrue(UpdateLogic.isSnoozed("1.7.0", until, "1.7.0", now))
        assertTrue(UpdateLogic.isSnoozed("v1.7.0", until, "1.7.0", now))
        assertFalse(UpdateLogic.isSnoozed("1.7.0", until, "1.7.0", until))
        assertFalse(UpdateLogic.isSnoozed("1.7.0", until, "1.8.0", now))
        assertFalse(UpdateLogic.isSnoozed("", until, "1.7.0", now))
    }

    @Test
    fun installedReleaseDateComesFromReleaseList() {
        fun candidate(tag: String, publishedAt: Long, draft: Boolean = false) =
            ReleaseCandidate(
                tag = tag,
                prerelease = false,
                draft = draft,
                notes = "",
                assets = emptyList(),
                publishedAtMillis = publishedAt,
            )
        val candidates = listOf(
            candidate("v1.7.0", now),
            candidate("v1.6.0", now - 30 * day),
            candidate("v1.6.0", now - day, draft = true),
        )
        assertEquals(
            now - 30 * day,
            UpdateLogic.installedReleasePublishedAt(candidates, "1.6.0"),
        )
        assertEquals(
            0L,
            UpdateLogic.installedReleasePublishedAt(candidates, "1.5.0"),
        )
    }

    @Test
    fun prereleaseOnlyPromptsOnBetaChannel() {
        val candidates = listOf(
            ReleaseCandidate(
                tag = "v1.7.0-beta.1",
                prerelease = true,
                draft = false,
                notes = "",
                assets = emptyList(),
            ),
        )
        assertNull(
            UpdateLogic.selectRelease(
                candidates,
                AppUpdateChannel.STABLE,
                "1.6.0",
            ),
        )
        assertEquals(
            "v1.7.0-beta.1",
            UpdateLogic.selectRelease(
                candidates,
                AppUpdateChannel.BETA,
                "1.6.0",
            )?.tag,
        )
    }

    @Test
    fun refreshShowsBannerAndThrottlesChecks() {
        var clockNow = now
        val gateway = FakeAppUpdateGateway(updateInfo = info("1.7.0"))
        val store = InMemoryUpdateBannerStore()
        val controller = controller(gateway, store, { clockNow })

        controller.refreshUpdateBanner("1.6.0")
        assertEquals("1.7.0", controller.updateBannerState.value?.version)
        assertEquals(
            UpdateSeverity.NORMAL,
            controller.updateBannerState.value?.severity,
        )
        assertEquals(1, gateway.checkCalls)

        // Re-entering Home within a day reuses the cached result.
        controller.refreshUpdateBanner("1.6.0")
        assertEquals(1, gateway.checkCalls)
        assertEquals("1.7.0", controller.updateBannerState.value?.version)

        clockNow += day
        controller.refreshUpdateBanner("1.6.0")
        assertEquals(2, gateway.checkCalls)
    }

    @Test
    fun manualCheckAlwaysForceRefreshes() {
        val gateway = FakeAppUpdateGateway(updateInfo = info("1.9.0"))
        val controller = controller(
            gateway,
            InMemoryUpdateBannerStore(),
            { now },
        )
        controller.refreshUpdateBanner("1.8.2")
        assertEquals(false, gateway.lastForceRefresh)
        controller.checkForAppUpdate("1.8.2")
        assertEquals(true, gateway.lastForceRefresh)
    }

    @Test
    fun laterSnoozesNormalUpdateForSevenDays() {
        var clockNow = now
        val gateway = FakeAppUpdateGateway(updateInfo = info("1.7.0"))
        val store = InMemoryUpdateBannerStore()
        val controller = controller(gateway, store, { clockNow })

        controller.refreshUpdateBanner("1.6.0")
        controller.dismissUpdateBanner()
        assertNull(controller.updateBannerState.value)
        assertEquals("1.7.0", store.load().snoozedVersion)
        assertEquals(now + 7 * day, store.load().snoozedUntilMillis)

        clockNow += 6 * day
        controller.refreshUpdateBanner("1.6.0")
        assertNull(controller.updateBannerState.value)

        clockNow += day + 1
        controller.refreshUpdateBanner("1.6.0")
        assertEquals("1.7.0", controller.updateBannerState.value?.version)
    }

    @Test
    fun laterOnlySnoozesVeryOldUpdateForTheSession() {
        val gateway = FakeAppUpdateGateway(updateInfo = info("1.9.0"))
        val store = InMemoryUpdateBannerStore()
        val controller = controller(gateway, store, { now })

        controller.refreshUpdateBanner("1.6.0")
        assertEquals(
            UpdateSeverity.VERY_OLD,
            controller.updateBannerState.value?.severity,
        )
        controller.dismissUpdateBanner()
        assertNull(controller.updateBannerState.value)
        assertEquals("", store.load().snoozedVersion)

        // Same session stays hidden; a new launch shows it again.
        controller.refreshUpdateBanner("1.6.0")
        assertNull(controller.updateBannerState.value)
        val nextLaunch = controller(gateway, store, { now })
        nextLaunch.refreshUpdateBanner("1.6.0")
        assertEquals("1.9.0", nextLaunch.updateBannerState.value?.version)
    }

    @Test
    fun failedCheckKeepsCachedBannerAndBacksOff() {
        var clockNow = now
        val gateway = FakeAppUpdateGateway(
            updateInfo = info("1.7.0"),
            checkFailure = IOException("offline"),
        )
        val store = InMemoryUpdateBannerStore(
            UpdateBannerRecord(
                lastCheckMillis = now - 2 * day,
                channel = AppUpdateChannel.STABLE,
                info = info("1.7.0"),
            ),
        )
        val controller = controller(gateway, store, { clockNow })

        controller.refreshUpdateBanner("1.6.0")
        assertEquals("1.7.0", controller.updateBannerState.value?.version)
        assertEquals(1, gateway.checkCalls)

        // No retry storm while offline: next attempt is an hour out.
        clockNow += 30 * 60 * 1000
        controller.refreshUpdateBanner("1.6.0")
        assertEquals(1, gateway.checkCalls)
        clockNow += 31 * 60 * 1000
        controller.refreshUpdateBanner("1.6.0")
        assertEquals(2, gateway.checkCalls)
    }

    @Test
    fun noBannerWhenCurrentOrCacheFromOtherChannel() {
        val gateway = FakeAppUpdateGateway(updateInfo = null)
        val store = InMemoryUpdateBannerStore(
            UpdateBannerRecord(
                lastCheckMillis = now,
                channel = AppUpdateChannel.BETA,
                info = info("1.7.0-beta.1"),
            ),
        )
        val settings = FakeSettingsRepository(
            AppSettings(appUpdateChannel = AppUpdateChannel.STABLE),
        )
        val controller = controller(gateway, store, { now }, settings)

        // The beta cache is not shown on stable, and switching channel
        // checks again despite the recent timestamp.
        controller.refreshUpdateBanner("1.6.0")
        assertNull(controller.updateBannerState.value)
        assertEquals(1, gateway.checkCalls)
    }

    @Test
    fun failedFirstCheckThrottlesRetries() {
        var clockNow = now
        val gateway = FakeAppUpdateGateway(
            updateInfo = info("1.7.0"),
            checkFailure = IOException("offline"),
        )
        val store = InMemoryUpdateBannerStore()
        val controller = controller(gateway, store, { clockNow })

        controller.refreshUpdateBanner("1.6.0")
        assertEquals(1, gateway.checkCalls)
        assertEquals(AppUpdateChannel.STABLE, store.load().channel)

        clockNow += 30 * 60 * 1000
        controller.refreshUpdateBanner("1.6.0")
        assertEquals(1, gateway.checkCalls)

        clockNow += 31 * 60 * 1000
        controller.refreshUpdateBanner("1.6.0")
        assertEquals(2, gateway.checkCalls)
    }

    @Test
    fun failedChannelSwitchCheckThrottlesAndDropsOtherChannelCache() {
        var clockNow = now
        val gateway = FakeAppUpdateGateway(
            updateInfo = info("1.7.0"),
            checkFailure = IOException("offline"),
        )
        val store = InMemoryUpdateBannerStore(
            UpdateBannerRecord(
                lastCheckMillis = now,
                channel = AppUpdateChannel.BETA,
                info = info("1.7.0-beta.1"),
            ),
        )
        val settings = FakeSettingsRepository(
            AppSettings(appUpdateChannel = AppUpdateChannel.STABLE),
        )
        val controller = controller(gateway, store, { clockNow }, settings)

        controller.refreshUpdateBanner("1.6.0")
        assertEquals(1, gateway.checkCalls)
        assertNull(controller.updateBannerState.value)
        assertEquals(AppUpdateChannel.STABLE, store.load().channel)
        assertNull(store.load().info)

        clockNow += 30 * 60 * 1000
        controller.refreshUpdateBanner("1.6.0")
        assertEquals(1, gateway.checkCalls)
        assertNull(controller.updateBannerState.value)
    }

    @Test
    fun newerReleaseInvalidatesDownloadedOlderApk() {
        var clockNow = now
        val gateway = FakeAppUpdateGateway(updateInfo = info("1.7.0"))
        val store = InMemoryUpdateBannerStore()
        val controller = controller(gateway, store, { clockNow })

        controller.refreshUpdateBanner("1.6.0")
        var installReady: File? = null
        controller.downloadAppUpdate(
            canInstall = { true },
            onInstallReady = { installReady = it },
            onInstallPermissionNeeded = {},
        )
        assertEquals("ready", controller.appUpdateState.value.phase)
        assertTrue(installReady?.isFile == true)

        gateway.updateInfo = info("1.8.0")
        clockNow += day
        controller.refreshUpdateBanner("1.6.0")

        // Banner and install target agree on the newer release; the
        // older downloaded APK is no longer offered.
        assertEquals("1.8.0", controller.updateBannerState.value?.version)
        assertEquals("available", controller.appUpdateState.value.phase)
        assertEquals("1.8.0", controller.appUpdateState.value.info?.version)
        assertEquals("", controller.appUpdateState.value.downloadedApkPath)
    }

    @Test
    fun newerReleaseWaitsForDownloadInFlightThenTakesOver() {
        var clockNow = now
        val gateway = FakeAppUpdateGateway(updateInfo = info("1.7.0"))
        val store = InMemoryUpdateBannerStore()
        val controller = controller(gateway, store, { clockNow })

        controller.refreshUpdateBanner("1.6.0")
        val gate = CompletableDeferred<Unit>()
        gateway.downloadGate = gate
        var installReady: File? = null
        controller.downloadAppUpdate(
            canInstall = { true },
            onInstallReady = { installReady = it },
            onInstallPermissionNeeded = {},
        )
        assertEquals("downloading", controller.appUpdateState.value.phase)

        gateway.updateInfo = info("1.8.0")
        clockNow += day
        controller.refreshUpdateBanner("1.6.0")

        // The banner does not advance past the APK in flight.
        assertEquals("1.7.0", controller.updateBannerState.value?.version)
        assertEquals("1.7.0", controller.appUpdateState.value.info?.version)

        gate.complete(Unit)

        // Once it lands, the newer release takes over and the older
        // APK is not offered for install.
        assertNull(installReady)
        assertEquals("1.8.0", controller.updateBannerState.value?.version)
        assertEquals("available", controller.appUpdateState.value.phase)
        assertEquals("1.8.0", controller.appUpdateState.value.info?.version)
        assertEquals("", controller.appUpdateState.value.downloadedApkPath)
    }

    @Test
    fun laterSnoozeIsRespectedWhileReadyAndDownloading() {
        val gateway = FakeAppUpdateGateway(updateInfo = info("1.7.0"))
        val store = InMemoryUpdateBannerStore()
        val controller = controller(gateway, store, { now })

        controller.refreshUpdateBanner("1.6.0")
        controller.downloadAppUpdate(
            canInstall = { true },
            onInstallReady = {},
            onInstallPermissionNeeded = {},
        )
        assertEquals("ready", controller.appUpdateState.value.phase)
        controller.dismissUpdateBanner()
        controller.refreshUpdateBanner("1.6.0")
        assertNull(controller.updateBannerState.value)
        assertEquals("ready", controller.appUpdateState.value.phase)

        val downloadingGateway =
            FakeAppUpdateGateway(updateInfo = info("1.7.0"))
        val downloading = controller(
            downloadingGateway,
            InMemoryUpdateBannerStore(),
            { now },
        )
        downloading.refreshUpdateBanner("1.6.0")
        val gate = CompletableDeferred<Unit>()
        downloadingGateway.downloadGate = gate
        downloading.downloadAppUpdate(
            canInstall = { true },
            onInstallReady = {},
            onInstallPermissionNeeded = {},
        )
        assertEquals("downloading", downloading.appUpdateState.value.phase)
        downloading.dismissUpdateBanner()
        downloading.refreshUpdateBanner("1.6.0")
        assertNull(downloading.updateBannerState.value)
        gate.complete(Unit)
        assertEquals("ready", downloading.appUpdateState.value.phase)
        assertNull(downloading.updateBannerState.value)
    }

    @Test
    fun downloadRoutesToInstallPermissionWhenNotAllowed() {
        val gateway = FakeAppUpdateGateway(updateInfo = info("1.7.0"))
        val controller = controller(
            gateway,
            InMemoryUpdateBannerStore(),
            { now },
        )
        controller.refreshUpdateBanner("1.6.0")

        var permissionRequests = 0
        var installReady: File? = null
        controller.downloadAppUpdate(
            canInstall = { false },
            onInstallReady = { installReady = it },
            onInstallPermissionNeeded = { permissionRequests++ },
        )
        assertEquals("ready", controller.appUpdateState.value.phase)
        assertEquals(1, permissionRequests)
        assertNull(installReady)

        // After granting, the downloaded APK installs without a
        // second download.
        controller.downloadAppUpdate(
            canInstall = { true },
            onInstallReady = { installReady = it },
            onInstallPermissionNeeded = { permissionRequests++ },
        )
        assertEquals(1, permissionRequests)
        assertTrue(installReady?.isFile == true)
        assertEquals(listOf("1.7.0"), gateway.downloadedVersions)
    }

    @Test
    fun channelSwitchDuringCheckRechecksNewChannel() {
        val gate = CompletableDeferred<Unit>()
        val checkedChannels = mutableListOf<AppUpdateChannel>()
        val gateway = object : AppUpdateGateway {
            override suspend fun check(
                currentVersion: String,
                channel: AppUpdateChannel,
                forceRefresh: Boolean,
            ): UpdateInfo? {
                checkedChannels += channel
                if (channel == AppUpdateChannel.STABLE) gate.await()
                return info(
                    if (channel == AppUpdateChannel.BETA) {
                        "1.7.0-beta.1"
                    } else {
                        "1.7.0"
                    },
                )
            }

            override suspend fun download(
                info: UpdateInfo,
                onProgress: (Float) -> Unit,
            ): File = File.createTempFile("update", ".apk")
        }
        val settings = FakeSettingsRepository()
        val controller = AppUpdateController(
            scope = CoroutineScope(Dispatchers.Unconfined),
            settingsRepository = settings,
            appUpdates = gateway,
            bannerStore = InMemoryUpdateBannerStore(),
            clock = { now },
        )

        controller.refreshUpdateBanner("1.6.0")
        settings.value = AppSettings(
            appUpdateChannel = AppUpdateChannel.BETA,
        )
        controller.refreshUpdateBanner("1.6.0")
        gate.complete(Unit)

        assertEquals(
            listOf(AppUpdateChannel.STABLE, AppUpdateChannel.BETA),
            checkedChannels,
        )
        assertEquals(
            "1.7.0-beta.1",
            controller.updateBannerState.value?.version,
        )
    }
}
