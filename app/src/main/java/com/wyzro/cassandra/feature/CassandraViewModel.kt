package com.wyzro.cassandra.feature
import com.wyzro.cassandra.R

import android.app.Application
import android.net.ConnectivityManager
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.wyzro.cassandra.CassandraApplication
import com.wyzro.cassandra.core.data.CommandTemplateEntity
import com.wyzro.cassandra.core.data.CookieProfileEntity
import com.wyzro.cassandra.core.data.DownloadTaskEntity
import com.wyzro.cassandra.core.data.ObservedSourceEntity
import com.wyzro.cassandra.core.engine.EngineCanceledException
import com.wyzro.cassandra.core.engine.EngineExecutionException
import com.wyzro.cassandra.core.engine.EngineFreshnessStatus
import com.wyzro.cassandra.core.engine.ErrorClassifier
import com.wyzro.cassandra.core.engine.YtDlpEngine
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.MediaMetadata
import com.wyzro.cassandra.core.model.PlaylistEntry
import com.wyzro.cassandra.core.model.QualityPreset
import com.wyzro.cassandra.core.security.CookieRecord
import com.wyzro.cassandra.core.security.NetscapeCookies
import com.wyzro.cassandra.core.security.SecretVault
import com.wyzro.cassandra.core.security.hasSecrets
import com.wyzro.cassandra.core.security.withoutSecrets
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.core.util.Arguments
import com.wyzro.cassandra.core.util.LibraryInsights
import com.wyzro.cassandra.core.util.Redaction
import com.wyzro.cassandra.core.util.SearchSource
import com.wyzro.cassandra.core.util.Urls
import com.wyzro.cassandra.worker.WorkScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

sealed interface SearchState {
    data object Idle : SearchState
    data class Searching(val source: SearchSource, val query: String) : SearchState
    data class Results(
        val source: SearchSource,
        val query: String,
        val entries: List<PlaylistEntry>,
    ) : SearchState
    data class Failed(val source: SearchSource, val query: String, val message: String) : SearchState
}

data class QueuedEvent(
    val taskIds: List<String>,
    val count: Int,
    val changeUrl: String?,
    val restoreInput: String,
)

sealed interface ProbeState {
    data object Idle : ProbeState
    data class Analyzing(val url: String, val previewEntry: PlaylistEntry? = null) : ProbeState
    data class Ready(val url: String, val metadata: MediaMetadata) : ProbeState
    data class Failed(
        val url: String,
        val message: String,
        val technicalDetail: String = "",
        val previewEntry: PlaylistEntry? = null,
    ) : ProbeState
}

@Serializable
data class CassandraBackup(
    val schemaVersion: Int = 1,
    val exportedAtMillis: Long,
    val settings: AppSettings,
    val templates: List<BackupTemplate> = emptyList(),
    val observedSources: List<BackupObservedSource> = emptyList(),
)

@Serializable
data class BackupTemplate(
    val name: String,
    val arguments: String,
    val optionsJson: String = "",
)

@Serializable
data class BackupObservedSource(
    val label: String,
    val url: String,
    val optionsJson: String,
    val destinationUri: String = "",
    val enabled: Boolean = true,
    val intervalMinutes: Long = 360,
    val wifiOnly: Boolean = true,
    val chargingOnly: Boolean = false,
)

/**
 * Backups never carry secret option values: proxy credentials, tokens,
 * headers, custom arguments, and similar fields are blanked, and template
 * arguments are omitted entirely. They must be entered again after a
 * restore. Options that cannot be decoded are dropped rather than exported
 * raw.
 */
internal fun CassandraBackup.redactedForExport(json: Json): CassandraBackup {
    fun redactedOptionsJson(optionsJson: String): String {
        if (optionsJson.isBlank()) return ""
        val options = runCatching {
            json.decodeFromString<DownloadOptions>(optionsJson)
        }.getOrNull() ?: return ""
        return json.encodeToString(options.withoutSecrets())
    }
    return copy(
        settings = settings.copy(defaultOptions = settings.defaultOptions.withoutSecrets()),
        templates = templates.map { template ->
            template.copy(arguments = "", optionsJson = redactedOptionsJson(template.optionsJson))
        },
        observedSources = observedSources.map { source ->
            source.copy(optionsJson = redactedOptionsJson(source.optionsJson))
        },
    )
}

internal fun CassandraBackup.containsSecrets(json: Json): Boolean {
    fun optionsHaveSecrets(optionsJson: String): Boolean {
        if (optionsJson.isBlank()) return false
        return runCatching {
            json.decodeFromString<DownloadOptions>(optionsJson).hasSecrets()
        }.getOrDefault(false)
    }
    return settings.defaultOptions.hasSecrets() ||
        templates.any { it.arguments.isNotBlank() || optionsHaveSecrets(it.optionsJson) } ||
        observedSources.any { optionsHaveSecrets(it.optionsJson) }
}

class CassandraViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as CassandraApplication).container

    val settings: StateFlow<AppSettings> = container.settingsStore.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())

    val tasks: StateFlow<List<DownloadTaskEntity>> = container.database.downloadTasks().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val cookieProfiles: StateFlow<List<CookieProfileEntity>> = container.cookieVault.observeProfiles()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val templates: StateFlow<List<CommandTemplateEntity>> = container.database.commandTemplates().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val observedSources: StateFlow<List<ObservedSourceEntity>> = container.database.observedSources().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val engineState = container.engine.state

    suspend fun currentSettings(): AppSettings = container.settingsStore.current()

    private val _probeState = MutableStateFlow<ProbeState>(ProbeState.Idle)
    val probeState: StateFlow<ProbeState> = _probeState.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _queuedEvent = MutableStateFlow<QueuedEvent?>(null)
    val queuedEvent: StateFlow<QueuedEvent?> = _queuedEvent.asStateFlow()

    private val _searchState = MutableStateFlow<SearchState>(SearchState.Idle)
    val searchState: StateFlow<SearchState> = _searchState.asStateFlow()

    private var searchJob: Job? = null
    private var searchProcessId: String = ""

    fun refreshEngineVersion() {
        viewModelScope.launch {
            val actual = container.engine.version()
            if (settings.value.engineVersion != actual) {
                container.settingsStore.update { it.copy(engineVersion = actual) }
            }
        }
    }

    private suspend fun ensureEngineFresh() {
        val current = container.settingsStore.current()
        if (!YtDlpEngine.isStale(container.engine.version())) return
        if (!current.autoCheckEngineUpdates && !current.autoUpdateEngine) return
        val freshness = try {
            container.engine.ensureFresh(current.updateChannel)
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (_: Throwable) {
            return
        }
        container.settingsStore.update {
            it.copy(
                engineVersion = freshness.versionAfter,
                engineLastCheckedMillis = System.currentTimeMillis(),
                engineLastUpdatedMillis = if (
                    freshness.status == EngineFreshnessStatus.UPDATED
                ) {
                    System.currentTimeMillis()
                } else {
                    it.engineLastUpdatedMillis
                },
            )
        }
        if (freshness.status != EngineFreshnessStatus.CURRENT) {
            showMessage(freshness.message)
        }
    }

    fun search(source: SearchSource, rawQuery: String, options: DownloadOptions = settings.value.defaultOptions) {
        val query = rawQuery.trim()
        if (query.isBlank()) return
        updateSettings { it.copy(lastSearchSource = source.name) }
        cancelProbe()
        searchJob?.cancel()
        if (searchProcessId.isNotBlank()) container.engine.cancel(searchProcessId)
        searchJob = viewModelScope.launch {
            _searchState.value = SearchState.Searching(source, query)
            try {
                ensureEngineFresh()
                searchProcessId = "search-${UUID.randomUUID()}"
                val metadata = container.engine.probe(
                    url = source.query(query),
                    flatPlaylist = true,
                    options = options,
                    processId = searchProcessId,
                )
                _searchState.value = SearchState.Results(source, query, metadata.playlistEntries)
            } catch (_: EngineCanceledException) {
                _searchState.value = SearchState.Idle
            } catch (error: Throwable) {
                val output = (error as? EngineExecutionException)?.output ?: error.message.orEmpty()
                val classified = ErrorClassifier.classify(output, 1)
                _searchState.value = SearchState.Failed(source, query, classified.message)
            }
        }
    }

    fun clearSearchResults() {
        if (_searchState.value !is SearchState.Searching) {
            _searchState.value = SearchState.Idle
        }
    }

    fun cancelSearch() {
        if (searchProcessId.isNotBlank()) container.engine.cancel(searchProcessId)
        searchJob?.cancel()
        _searchState.value = SearchState.Idle
    }

    private var probeJob: Job? = null
    private var probeProcessId: String = ""

    fun analyze(
        rawInput: String,
        options: DownloadOptions = settings.value.defaultOptions,
        previewEntry: PlaylistEntry? = null,
    ) {
        val url = Urls.first(rawInput) ?: rawInput.trim()
        if (!Urls.isSupportedInput(url)) {
            _probeState.value = ProbeState.Failed(url, "Enter a valid media link or search query.", previewEntry = previewEntry)
            return
        }
        probeJob?.cancel()
        if (probeProcessId.isNotBlank()) container.engine.cancel(probeProcessId)
        probeJob = viewModelScope.launch {
            _probeState.value = ProbeState.Analyzing(url, previewEntry)
            var cookieFile: File? = null
            var cookieProfileId: String? = null
            try {
                ensureEngineFresh()
                cookieProfileId = container.cookieVault.resolveProfileId(options.cookieProfileId, url)
                if (cookieProfileId != null) {
                    cookieFile = container.cookieVault.materialize(cookieProfileId, "probe-${UUID.randomUUID()}")
                }
                probeProcessId = "probe-${UUID.randomUUID()}"
                val flat = container.engine.probe(
                    url = url,
                    flatPlaylist = true,
                    options = options,
                    cookieFile = cookieFile,
                    processId = probeProcessId,
                )
                val metadata = if (flat.playlistEntries.size == 1 && flat.formats.isEmpty()) {
                    val entry = flat.playlistEntries.first()
                    runCatching {
                        container.engine.probe(
                            url = entry.url.ifBlank { url },
                            flatPlaylist = false,
                            options = options,
                            cookieFile = cookieFile,
                            processId = "probe-${UUID.randomUUID()}",
                        )
                    }.getOrDefault(flat)
                } else if (flat.playlistEntries.isEmpty() && flat.formats.isEmpty()) {
                    runCatching {
                        container.engine.probe(
                            url = url,
                            flatPlaylist = false,
                            options = options,
                            cookieFile = cookieFile,
                            processId = "probe-${UUID.randomUUID()}",
                        )
                    }.getOrDefault(flat)
                } else {
                    flat
                }
                _probeState.value = ProbeState.Ready(url, metadata)
            } catch (_: EngineCanceledException) {
                _probeState.value = ProbeState.Idle
            } catch (error: Throwable) {
                val output = (error as? EngineExecutionException)?.output ?: error.message.orEmpty()
                val classified = ErrorClassifier.classify(output, 1)
                if (classified.kind.name == "COOKIE_INVALID" && cookieProfileId != null) {
                    container.cookieVault.markStatus(cookieProfileId, "needs-login")
                }
                _probeState.value = ProbeState.Failed(
                    url = url,
                    message = classified.message,
                    technicalDetail = classified.technicalDetail,
                    previewEntry = previewEntry,
                )
            } finally {
                if (cookieProfileId != null && cookieFile != null) {
                    container.cookieVault.readBackAndDelete(cookieProfileId, cookieFile)
                } else {
                    cookieFile?.delete()
                }
            }
        }
    }

    fun cancelProbe() {
        if (probeProcessId.isNotBlank()) container.engine.cancel(probeProcessId)
        probeJob?.cancel()
        _probeState.value = ProbeState.Idle
    }

    fun clearProbe() {
        cancelProbe()
    }

    fun rememberLastChoices(options: DownloadOptions) {
        updateSettings { settings ->
            settings.copy(
                defaultOptions = settings.defaultOptions.copy(
                    mode = options.mode,
                    preset = if (options.preset == QualityPreset.CUSTOM_FORMAT) {
                        settings.defaultOptions.preset
                    } else {
                        options.preset
                    },
                    audioFormat = options.audioFormat,
                    audioQuality = options.audioQuality,
                    writeSubtitles = options.writeSubtitles,
                    writeAutoSubtitles = options.writeAutoSubtitles,
                    subtitleLanguages = options.subtitleLanguages,
                ),
            )
        }
    }

    fun consumeQueuedEvent() {
        _queuedEvent.value = null
    }

    fun cancelQueued(taskIds: List<String>) {
        taskIds.forEach { remove(it, deleteFile = false) }
    }

    fun enqueueMetadata(
        url: String,
        metadata: MediaMetadata,
        selectedEntries: List<PlaylistEntry>,
        options: DownloadOptions,
        scheduledAtMillis: Long = 0,
        wifiOnly: Boolean? = null,
        chargingOnly: Boolean? = null,
    ) {
        val effectiveOptions = applyAccessibilityDefaults(options)
        rememberLastChoices(options)
        val effectiveWifiOnly = wifiOnly ?: if (
            settings.value.autoWifiForHeavy &&
            LibraryInsights.estimatePresetBytes(metadata.formats, effectiveOptions.preset) >
            settings.value.heavyThresholdMb * 1024L * 1024L
        ) {
            true
        } else {
            null
        }
        val specs = if (metadata.isPlaylist) {
            selectedEntries.map { entry ->
                DownloadSpec(
                    url = entry.url,
                    title = entry.title,
                    thumbnailUrl = entry.thumbnailUrl,
                    extractor = metadata.extractor,
                    mediaId = entry.id,
                    uploader = entry.uploader,
                    durationSeconds = entry.durationSeconds,
                    playlistId = metadata.playlistId,
                    playlistTitle = metadata.playlistTitle,
                    playlistIndex = entry.index,
                    options = effectiveOptions,
                    destinationUri = settings.value.destinationUri,
                    incognito = settings.value.incognito,
                )
            }
        } else {
            listOf(
                DownloadSpec(
                    url = metadata.webpageUrl.ifBlank { url },
                    title = metadata.title,
                    thumbnailUrl = metadata.thumbnailUrl,
                    extractor = metadata.extractor,
                    mediaId = metadata.id,
                    uploader = metadata.uploader.ifBlank { metadata.channel },
                    durationSeconds = metadata.durationSeconds,
                    options = effectiveOptions,
                    destinationUri = settings.value.destinationUri,
                    incognito = settings.value.incognito,
                ),
            )
        }
        enqueueSpecs(specs, scheduledAtMillis, effectiveWifiOnly, chargingOnly)
    }

    fun enqueueUrls(
        rawInput: String,
        options: DownloadOptions = settings.value.defaultOptions,
        scheduledAtMillis: Long = 0,
        rememberChoices: Boolean = true,
        notify: Boolean = true,
    ) {
        val urls = Urls.extract(rawInput).ifEmpty { listOf(rawInput.trim()) }
            .filter { Urls.isSupportedInput(it) }
        if (urls.isEmpty()) {
            showMessage(getApplication<Application>().getString(R.string.ui_no_supported_links_were_found))
            return
        }
        val effectiveOptions = applyAccessibilityDefaults(options)
        if (rememberChoices) rememberLastChoices(options)
        val specs = urls.map { url ->
            DownloadSpec(
                url = url,
                title = Urls.displayHost(url).ifBlank { url },
                options = effectiveOptions,
                destinationUri = settings.value.destinationUri,
                incognito = settings.value.incognito,
            )
        }
        enqueueSpecs(
            specs,
            scheduledAtMillis,
            wifiOnly = if (settings.value.autoWifiForHeavy && isMeteredNetwork()) true else null,
            notify = notify,
            changeUrl = urls.singleOrNull(),
            restoreInput = rawInput,
        )
    }

    fun enqueueSpecs(
        specs: List<DownloadSpec>,
        scheduledAtMillis: Long = 0,
        wifiOnly: Boolean? = null,
        chargingOnly: Boolean? = null,
        notify: Boolean = true,
        changeUrl: String? = null,
        restoreInput: String = "",
    ) {
        if (specs.isEmpty()) {
            showMessage(getApplication<Application>().getString(R.string.ui_select_at_least_one_item_to_download))
            return
        }
        viewModelScope.launch {
            try {
                val taskIds = container.downloadManager.enqueueNow(
                    specs = specs,
                    scheduledAtMillis = scheduledAtMillis,
                    wifiOnly = wifiOnly,
                    chargingOnly = chargingOnly,
                )
                if (scheduledAtMillis > System.currentTimeMillis()) {
                    WorkScheduler.scheduleDownload(
                        context = getApplication(),
                        scheduledAtMillis = scheduledAtMillis,
                        wifiOnly = wifiOnly ?: settings.value.wifiOnly,
                        chargingOnly = chargingOnly ?: settings.value.chargingOnly,
                    )
                    showMessage(getApplication<Application>().getString(R.string.ui_download_scheduled))
                } else {
                    container.downloadManager.startService()
                    if (notify) {
                        showMessage(if (specs.size == 1) "Added to download queue." else "Added ${specs.size} items to the queue.")
                    } else {
                        _queuedEvent.value = QueuedEvent(
                            taskIds = taskIds,
                            count = specs.size,
                            changeUrl = changeUrl,
                            restoreInput = restoreInput,
                        )
                    }
                }
                _probeState.value = ProbeState.Idle
            } catch (error: IllegalArgumentException) {
                showMessage(error.message ?: "These download options are not supported.")
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (_: Exception) {
                showMessage("Could not queue the download securely.")
            }
        }
    }

    fun isMeteredNetwork(): Boolean {
        val connectivity = getApplication<Application>()
            .getSystemService(ConnectivityManager::class.java)
        return connectivity?.isActiveNetworkMetered == true
    }

    private fun applyAccessibilityDefaults(options: DownloadOptions): DownloadOptions {
        return if (settings.value.captionFirst) {
            options.copy(
                writeSubtitles = true,
                writeAutoSubtitles = true,
                embedSubtitles = true,
            )
        } else {
            options
        }
    }

    suspend fun provenanceJson(taskId: String): String {
        val task = container.database.downloadTasks().getById(taskId)
            ?: return "{\"error\": \"task not found\"}"
        val spec = runCatching {
            container.json.decodeFromString<DownloadSpec>(task.specJson)
        }.getOrNull()
        val checksum = withContext(Dispatchers.IO) {
            if (task.outputUri.isBlank()) {
                ""
            } else {
                runCatching {
                    val digest = java.security.MessageDigest.getInstance("SHA-256")
                    getApplication<Application>().contentResolver
                        .openInputStream(Uri.parse(task.outputUri))
                        ?.use { stream ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val read = stream.read(buffer)
                                if (read <= 0) break
                                digest.update(buffer, 0, read)
                            }
                        }
                    digest.digest().joinToString("") { byte ->
                        "%02x".format(byte.toInt() and 0xff)
                    }
                }.getOrDefault("")
            }
        }
        fun esc(value: String): String = value
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", " ")
        val incognito = task.incognito
        return buildString {
            appendLine("{")
            appendLine("  \"schema\": \"cassandra-provenance/1\",")
            appendLine("  \"title\": \"${esc(if (incognito) "" else task.title)}\",")
            appendLine("  \"sourceUrl\": \"${esc(if (incognito) "" else task.url)}\",")
            appendLine("  \"extractor\": \"${esc(if (incognito) "" else task.extractor)}\",")
            appendLine("  \"mediaId\": \"${esc(if (incognito) "" else task.mediaId)}\",")
            appendLine(
                "  \"uploader\": \"${esc(if (incognito) "" else spec?.uploader.orEmpty())}\",",
            )
            appendLine("  \"durationSeconds\": ${if (incognito) 0 else spec?.durationSeconds ?: 0},")
            appendLine(
                "  \"thumbnailUrl\": \"${esc(if (incognito) "" else task.thumbnailUrl)}\",",
            )
            appendLine("  \"mode\": \"${spec?.options?.mode?.name.orEmpty()}\",")
            appendLine("  \"preset\": \"${spec?.options?.preset?.name.orEmpty()}\",")
            appendLine("  \"captions\": ${spec?.options?.writeSubtitles == true || spec?.options?.embedSubtitles == true},")
            appendLine("  \"outputName\": \"${esc(if (incognito) "" else task.outputName)}\",")
            appendLine("  \"outputMimeType\": \"${esc(task.outputMimeType)}\",")
            appendLine("  \"outputSizeBytes\": ${task.outputSizeBytes},")
            appendLine("  \"sha256\": \"$checksum\",")
            appendLine("  \"completedAtMillis\": ${task.completedAtMillis}")
            append("}")
        }
    }

    fun task(taskId: String) = container.database.downloadTasks().observeById(taskId)

    fun logs(taskId: String) = container.database.taskLogs().observeForTask(taskId)

    fun pause(taskId: String) = container.downloadManager.pause(taskId)
    fun resume(taskId: String) = container.downloadManager.resume(taskId)
    fun cancel(taskId: String) = container.downloadManager.cancel(taskId)
    fun retry(taskId: String) = container.downloadManager.retry(taskId)
    fun remove(taskId: String, deleteFile: Boolean) = container.downloadManager.remove(taskId, deleteFile)
    fun reorder(taskId: String, direction: Int) = container.downloadManager.reorder(taskId, direction)
    fun pauseAll() = container.downloadManager.pauseAll()
    fun resumeAll() = container.downloadManager.resumeAll()
    fun cancelAll() = container.downloadManager.cancelAll()

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val current = settings.value
        val preview = transform(current)
        val error = Arguments.validateOptions(preview.defaultOptions)
        if (error != null && argumentFieldsChanged(current.defaultOptions, preview.defaultOptions)) {
            showMessage(error)
            return
        }
        viewModelScope.launch {
            runCatching { container.settingsStore.update(transform) }
                .onFailure { error ->
                    if (error is kotlinx.coroutines.CancellationException) throw error
                    showMessage("Could not save settings securely.")
                }
        }
    }

    private fun argumentFieldsChanged(before: DownloadOptions, after: DownloadOptions): Boolean {
        return before.customArguments != after.customArguments ||
            before.customCommand != after.customCommand ||
            before.extractorArguments != after.extractorArguments ||
            before.jsRuntime != after.jsRuntime ||
            before.filenameTemplate != after.filenameTemplate ||
            before.poToken != after.poToken
    }

    fun saveCookieProfile(
        existingId: String?,
        label: String,
        siteKey: String,
        records: List<CookieRecord>,
        captureMode: String,
        isDefaultForSite: Boolean,
        onComplete: (Boolean) -> Unit = {},
    ) {
        viewModelScope.launch {
            runCatching {
                container.cookieVault.saveProfile(
                    existingId = existingId,
                    label = label,
                    siteKey = siteKey,
                    records = records,
                    captureMode = captureMode,
                    isDefaultForSite = isDefaultForSite,
                )
            }.onSuccess {
                showMessage(getApplication<Application>().getString(R.string.ui_cookie_profile_saved))
                onComplete(true)
            }.onFailure { error ->
                showMessage(error.message ?: "Could not save cookie profile.")
                onComplete(false)
            }
        }
    }

    fun importCookies(
        label: String,
        text: String,
        domainFilter: String,
        isDefaultForSite: Boolean,
    ) {
        viewModelScope.launch {
            runCatching {
                val preview = NetscapeCookies.preview(text)
                val records = if (domainFilter.isBlank()) {
                    preview.records
                } else {
                    preview.records.filter {
                        it.domain.removePrefix(".").endsWith(domainFilter.removePrefix("."), ignoreCase = true)
                    }
                }
                require(records.isNotEmpty()) { "No cookies matched the selected domain." }
                val siteKey = Urls.registrableDomain(
                    "https://${records.first().domain.removePrefix(".")}",
                )
                container.cookieVault.saveProfile(
                    existingId = null,
                    label = label.ifBlank { siteKey },
                    siteKey = siteKey,
                    records = records,
                    captureMode = "imported",
                    isDefaultForSite = isDefaultForSite,
                )
            }.onSuccess {
                showMessage(getApplication<Application>().getString(R.string.ui_cookie_profile_imported))
            }.onFailure { error ->
                showMessage(error.message ?: "Could not import cookies.")
            }
        }
    }

    suspend fun exportCookies(profileId: String): String = container.cookieVault.exportText(profileId)

    fun deleteCookieProfile(profileId: String) {
        viewModelScope.launch {
            container.cookieVault.delete(profileId)
            showMessage(getApplication<Application>().getString(R.string.ui_cookie_profile_deleted))
        }
    }

    fun setDefaultCookieProfile(profileId: String, isDefault: Boolean) {
        viewModelScope.launch { container.cookieVault.setDefault(profileId, isDefault) }
    }

    fun testCookieProfile(profileId: String) {
        val profile = cookieProfiles.value.firstOrNull { it.id == profileId } ?: return
        val url = "https://${profile.siteKey}"
        analyze(url, settings.value.defaultOptions.copy(cookieProfileId = profileId))
        showMessage("Testing ${profile.label} by analyzing ${profile.siteKey}.")
    }

    fun saveTemplate(id: String?, name: String, arguments: String, options: DownloadOptions?) {
        val error = Arguments.validateCustomArgumentText(arguments)
            ?: options?.let { Arguments.validateOptions(it) }
        if (error != null) {
            showMessage(error)
            return
        }
        viewModelScope.launch {
            runCatching {
                val now = System.currentTimeMillis()
                val existing = id?.let { container.database.commandTemplates().getById(it) }
                container.database.commandTemplates().insert(
                    CommandTemplateEntity(
                        id = id ?: UUID.randomUUID().toString(),
                        name = name.trim().ifBlank { "Custom template" },
                        arguments = SecretVault.protect(
                            SecretVault.TEMPLATE_ARGUMENTS_FIELD,
                            arguments.trim(),
                        ),
                        optionsJson = options?.let {
                            container.json.encodeToString(it)
                        }.orEmpty(),
                        createdAtMillis = existing?.createdAtMillis ?: now,
                        updatedAtMillis = now,
                    ),
                )
            }.onSuccess {
                showMessage(getApplication<Application>().getString(R.string.ui_template_saved))
            }.onFailure { error ->
                if (error is kotlinx.coroutines.CancellationException) throw error
                showMessage("Could not save the template securely.")
            }
        }
    }

    fun deleteTemplate(id: String) {
        viewModelScope.launch { container.database.commandTemplates().deleteById(id) }
    }

    fun saveObservedSource(
        id: String?,
        label: String,
        url: String,
        options: DownloadOptions,
        intervalMinutes: Long,
        wifiOnly: Boolean,
        chargingOnly: Boolean,
        enabled: Boolean,
    ) {
        Arguments.validateOptions(options)?.let { error ->
            showMessage(error)
            return
        }
        viewModelScope.launch {
            runCatching {
            val now = System.currentTimeMillis()
            val existing = id?.let { container.database.observedSources().getById(it) }
            container.database.observedSources().insert(
                ObservedSourceEntity(
                    id = id ?: UUID.randomUUID().toString(),
                    label = label.trim().ifBlank { Urls.displayHost(url).ifBlank { "Observed source" } },
                    url = url.trim(),
                    optionsJson = container.json.encodeToString(options),
                    destinationUri = settings.value.destinationUri,
                    enabled = enabled,
                    intervalMinutes = intervalMinutes.coerceAtLeast(15),
                    wifiOnly = wifiOnly,
                    chargingOnly = chargingOnly,
                    lastCheckedAtMillis = existing?.lastCheckedAtMillis ?: 0,
                    nextCheckAtMillis = existing?.nextCheckAtMillis ?: now,
                    lastError = existing?.lastError.orEmpty(),
                    createdAtMillis = existing?.createdAtMillis ?: now,
                    updatedAtMillis = now,
                ),
            )
            WorkScheduler.schedulePeriodic(getApplication())
            }.onSuccess {
                showMessage(
                    getApplication<Application>().getString(R.string.ui_observed_source_saved),
                )
            }.onFailure { error ->
                if (error is kotlinx.coroutines.CancellationException) throw error
                showMessage("Could not save the observed source securely.")
            }
        }
    }

    fun deleteObservedSource(id: String) {
        viewModelScope.launch { container.database.observedSources().deleteById(id) }
    }

    fun checkObservedSourcesNow() {
        WorkScheduler.checkObservedSourcesNow(getApplication())
        showMessage(getApplication<Application>().getString(R.string.ui_checking_observed_sources))
    }

    fun updateEngine() {
        viewModelScope.launch {
            runCatching {
                if (container.downloadManager.runningCount() > 0) {
                    throw IllegalStateException("Pause or finish running downloads before updating yt-dlp.")
                }
                val result = container.engine.update(settings.value.updateChannel)
                container.settingsStore.update {
                    it.copy(
                        engineVersion = container.engine.version(),
                        engineLastCheckedMillis = System.currentTimeMillis(),
                        engineLastUpdatedMillis = System.currentTimeMillis(),
                    )
                }
                result
            }.onSuccess(::showMessage)
                .onFailure { showMessage(it.message ?: "Engine update failed.") }
        }
    }

    fun initializeEngine() {
        viewModelScope.launch {
            runCatching { container.engine.initialize() }
                .onSuccess {
                    container.settingsStore.update {
                        it.copy(engineVersion = container.engine.version())
                    }
                    showMessage("Download engine is ready (${container.engine.version()}).")
                }
                .onFailure { showMessage(it.message ?: "Download engine failed to initialize.") }
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            container.database.downloadTasks().clearHistory()
            showMessage(getApplication<Application>().getString(R.string.ui_download_history_cleared))
        }
    }

    fun clearLogs() {
        viewModelScope.launch {
            container.database.taskLogs().clearAll()
            showMessage(getApplication<Application>().getString(R.string.ui_logs_cleared))
        }
    }

    fun clearTaskLogs(taskId: String) {
        viewModelScope.launch {
            container.database.taskLogs().deleteForTask(taskId)
            showMessage(getApplication<Application>().getString(R.string.ui_task_log_cleared))
        }
    }

    fun clearTemporaryFiles() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val application = getApplication<Application>()
                application.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
                application.externalCacheDir?.listFiles()?.forEach { it.deleteRecursively() }
                val protectedTaskIds = tasks.value
                    .filter {
                        it.status in setOf(
                            "QUEUED",
                            "RUNNING",
                            "PROBING",
                            "SCHEDULED",
                            "PAUSED",
                            "INTERRUPTED",
                            "CANCELING",
                        )
                    }
                    .map { it.id }
                    .toSet()
                val downloadsRoot = File(
                    application.getExternalFilesDir(null) ?: application.filesDir,
                    "downloads",
                )
                downloadsRoot.listFiles()
                    ?.filter { it.name !in protectedTaskIds }
                    ?.forEach { it.deleteRecursively() }
                if (protectedTaskIds.isEmpty()) {
                    File(application.noBackupFilesDir, "cookie-jobs")
                        .listFiles()
                        ?.forEach { it.delete() }
                }
            }
            showMessage(getApplication<Application>().getString(R.string.ui_cache_and_finished_temporary_files_cleared))
        }
    }

    fun clearCookieProfiles() {
        viewModelScope.launch {
            container.cookieVault.clearAll()
            showMessage(getApplication<Application>().getString(R.string.ui_all_cookie_profiles_deleted))
        }
    }

    fun clearDownloadArchive() {
        viewModelScope.launch {
            container.database.downloadArchive().clearAll()
            container.storagePublisher.archiveFile().writeText("")
            showMessage(getApplication<Application>().getString(R.string.ui_download_archive_cleared))
        }
    }

    suspend fun exportBackup(): String {
        val backup = CassandraBackup(
            exportedAtMillis = System.currentTimeMillis(),
            settings = settings.value,
            templates = templates.value.map {
                BackupTemplate(it.name, it.arguments, it.optionsJson)
            },
            observedSources = observedSources.value.map {
                BackupObservedSource(
                    label = it.label,
                    url = it.url,
                    optionsJson = it.optionsJson,
                    destinationUri = it.destinationUri,
                    enabled = it.enabled,
                    intervalMinutes = it.intervalMinutes,
                    wifiOnly = it.wifiOnly,
                    chargingOnly = it.chargingOnly,
                )
            },
        )
        return container.json.encodeToString(backup.redactedForExport(container.json))
    }

    fun importBackup(text: String) {
        viewModelScope.launch {
            runCatching {
                val backup = container.json.decodeFromString<CassandraBackup>(text)
                require(backup.schemaVersion == 1) { "Unsupported backup version." }
                val skipped = mutableListOf<String>()
                var adjustedSettings = false
                val migratedSecrets = backup.containsSecrets(container.json)
                val settings = if (
                    Arguments.validateOptions(backup.settings.defaultOptions) == null
                ) {
                    backup.settings
                } else {
                    adjustedSettings = true
                    backup.settings.copy(
                        defaultOptions = backup.settings.defaultOptions.copy(
                            customArguments = "",
                            customCommand = "",
                            extractorArguments = "",
                            poToken = "",
                            jsRuntime = "quickjs",
                            filenameTemplate = DownloadOptions().filenameTemplate,
                        ),
                    )
                }
                container.settingsStore.replace(settings)
                val now = System.currentTimeMillis()
                backup.templates.forEach { template ->
                    val templateOptions = template.optionsJson
                        .takeIf { it.isNotBlank() }
                        ?.let {
                            runCatching {
                                container.json.decodeFromString<DownloadOptions>(it)
                            }.getOrNull()
                        }
                    val valid = Arguments.validateCustomArgumentText(template.arguments) == null &&
                        (template.optionsJson.isBlank() || templateOptions != null) &&
                        (templateOptions == null ||
                            Arguments.validateOptions(templateOptions) == null)
                    if (!valid) {
                        skipped += template.name.ifBlank { "Template" }
                        return@forEach
                    }
                    container.database.commandTemplates().insert(
                        CommandTemplateEntity(
                            id = UUID.randomUUID().toString(),
                            name = template.name,
                            arguments = SecretVault.protect(
                                SecretVault.TEMPLATE_ARGUMENTS_FIELD,
                                template.arguments,
                            ),
                            optionsJson = templateOptions?.let {
                                container.json.encodeToString(it)
                            }.orEmpty(),
                            createdAtMillis = now,
                            updatedAtMillis = now,
                        ),
                    )
                }
                backup.observedSources.forEach { source ->
                    val sourceOptions = runCatching {
                        container.json.decodeFromString<DownloadOptions>(source.optionsJson)
                    }.getOrNull()
                    if (sourceOptions == null ||
                        Arguments.validateOptions(sourceOptions) != null
                    ) {
                        skipped += source.label.ifBlank { "Observed source" }
                        return@forEach
                    }
                    container.database.observedSources().insert(
                        ObservedSourceEntity(
                            id = UUID.randomUUID().toString(),
                            label = source.label,
                            url = source.url,
                            optionsJson = container.json.encodeToString(sourceOptions),
                            destinationUri = source.destinationUri,
                            enabled = source.enabled,
                            intervalMinutes = source.intervalMinutes,
                            wifiOnly = source.wifiOnly,
                            chargingOnly = source.chargingOnly,
                            nextCheckAtMillis = now,
                            createdAtMillis = now,
                            updatedAtMillis = now,
                        ),
                    )
                }
                Triple(skipped, adjustedSettings, migratedSecrets)
            }.onSuccess { (skipped, adjustedSettings, migratedSecrets) ->
                val restored = getApplication<Application>()
                    .getString(R.string.ui_backup_restored_cookie_profiles_were_not_include)
                val notes = buildList {
                    if (migratedSecrets) {
                        add(
                            "Sensitive options from the backup were moved to " +
                                "encrypted storage on this device.",
                        )
                    }
                    if (adjustedSettings) {
                        add("Unsupported custom arguments in the restored defaults were cleared.")
                    }
                    if (skipped.isNotEmpty()) {
                        val names = skipped.take(3).joinToString(", ") +
                            if (skipped.size > 3) ", and ${skipped.size - 3} more" else ""
                        add(
                            "Skipped ${skipped.size} item(s) with unsupported " +
                                "custom arguments: $names.",
                        )
                    }
                }
                showMessage((listOf(restored) + notes).joinToString(" "))
            }.onFailure { error ->
                if (error is kotlinx.coroutines.CancellationException) throw error
                showMessage(
                    Redaction.redact(error.message ?: "Could not restore backup."),
                )
            }
        }
    }

    fun showMessage(message: String) {
        _message.value = message
    }

    fun consumeMessage() {
        _message.value = null
    }
}
