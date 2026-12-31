package com.wyzro.cassandra.core.settings

import com.wyzro.cassandra.core.model.AppUpdateChannel
import com.wyzro.cassandra.core.model.AutomationTokenSecretSerializer
import com.wyzro.cassandra.core.model.DownloadMode
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.ThemeMode
import com.wyzro.cassandra.core.model.UpdateChannel
import com.wyzro.cassandra.core.model.flattenGroupedJson
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject

@Serializable
data class DestinationSettings(
    val destinationUri: String = "",
    val destinationLabel: String = "Download/Cassandra",
    val videoDestinationUri: String = "",
    val videoDestinationLabel: String = "",
    val audioDestinationUri: String = "",
    val audioDestinationLabel: String = "",
)

@Serializable
data class QueueSettings(
    val maxConcurrentDownloads: Int = 2,
    val wifiOnly: Boolean = false,
    val chargingOnly: Boolean = false,
    val meteredAllowed: Boolean = true,
    val autoRetry: Boolean = true,
    val maxAutoRetries: Int = 3,
    val notificationsEnabled: Boolean = true,
    val autoWifiForHeavy: Boolean = false,
    val heavyThresholdMb: Int = 200,
)

@Serializable
data class AppearanceSettings(
    val dynamicColor: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val seedColorArgb: Long = 0xFF6750A4,
    val compactCards: Boolean = false,
    val showThumbnails: Boolean = true,
    val highContrast: Boolean = false,
    val reduceMotion: Boolean = false,
    // Custom theme overrides; zero color means "keep the scheme color".
    val customThemeEnabled: Boolean = false,
    val customPrimaryArgb: Long = 0,
    val customSurfaceArgb: Long = 0,
    val customTextArgb: Long = 0,
    val customRadiusDp: Int = 16,
    val customTitleScalePercent: Int = 100,
    val customBodyScalePercent: Int = 100,
)

@Serializable
data class EngineSettings(
    val updateChannel: UpdateChannel = UpdateChannel.STABLE,
    val autoCheckEngineUpdates: Boolean = true,
    val autoUpdateEngine: Boolean = true,
    val engineVersion: String = "",
    val engineLastCheckedMillis: Long = 0,
    val engineLastUpdatedMillis: Long = 0,
    /** External PO token provider; off unless the user configures it. */
    val potProviderEnabled: Boolean = false,
    val potProviderBaseUrl: String = "",
    /**
     * Safe mode: downloads ignore advanced defaults, custom
     * arguments, aria2c, cookie profiles, and PO token injection,
     * and use stable per-site format presets. Off by default;
     * stored advanced values are kept while it is on.
     */
    val safeMode: Boolean = false,
)

@Serializable
data class PrivacySettings(
    val incognito: Boolean = false,
    val keepHistory: Boolean = true,
    val historyLimit: Int = 500,
    val logRetentionDays: Int = 14,
    val secureScreen: Boolean = false,
    val storageBudgetGb: Int = 0,
    val retentionDays: Int = 0,
)

@Serializable
data class GeneralSettings(
    val quickDownloadPreset: String = "BEST",
    val lastSearchSource: String = "YOUTUBE",
    val askBeforeQuickDownload: Boolean = true,
    val firstRunComplete: Boolean = false,
    /** 0 until onboarding is finished or skipped; see ONBOARDING_CURRENT_VERSION. */
    val onboardingVersion: Int = 0,
    val captionFirst: Boolean = false,
    val searchHistory: List<String> = emptyList(),
    val appUpdateChannel: AppUpdateChannel = AppUpdateChannel.STABLE,
    /** Opt-in automation intents; off until the user enables them. */
    val automationEnabled: Boolean = false,
    @Serializable(with = AutomationTokenSecretSerializer::class)
    val automationToken: String = "",
)

/** Current onboarding flow version. Stored settings written before this
 * field existed are migrated to it on decode, so existing users are not
 * shown onboarding again. */
const val ONBOARDING_CURRENT_VERSION = 1

/**
 * User-visible settings recovery state. [Corrupt] means the stored
 * settings could not be read and the original bytes were preserved
 * instead of being silently overwritten. A [Corrupt.Kind.PAYLOAD]
 * copy can be restored from Settings; a [Corrupt.Kind.FILE] copy is
 * an unreadable settings file kept aside, which cannot be restored
 * automatically and can only be discarded.
 */
sealed interface SettingsRecoveryState {
    data object None : SettingsRecoveryState

    data class Corrupt(
        val preservedAtMillis: Long,
        val payloadBytes: Int,
        /** True when a lenient decode salvaged most values. */
        val salvaged: Boolean,
        val kind: Kind = Kind.PAYLOAD,
    ) : SettingsRecoveryState {
        enum class Kind {
            /** Undecodable settings payload preserved under a backup key. */
            PAYLOAD,

            /** Unreadable settings file copied aside before replacement. */
            FILE,
        }
    }
}

/**
 * Grouped value objects are the stored form in memory; the JSON form
 * stays the historical flat object (see AppSettingsSerializer), so existing
 * settings, templates, tasks, and backups decode unchanged and new
 * writes remain readable by older builds. Flat accessors, the flat
 * secondary constructor, and the flat copy extension keep existing
 * call sites working; new code should prefer the grouped form.
 */
@Serializable(with = AppSettingsSerializer::class)
data class AppSettings(
    val destination: DestinationSettings,
    val queue: QueueSettings,
    val appearance: AppearanceSettings,
    val engine: EngineSettings,
    val privacy: PrivacySettings,
    val general: GeneralSettings,
    val defaultOptions: DownloadOptions,
) {
    constructor(
        defaultOptions: DownloadOptions = DownloadOptions(),
        destinationUri: String = "",
        destinationLabel: String = "Download/Cassandra",
        videoDestinationUri: String = "",
        videoDestinationLabel: String = "",
        audioDestinationUri: String = "",
        audioDestinationLabel: String = "",
        maxConcurrentDownloads: Int = 2,
        wifiOnly: Boolean = false,
        chargingOnly: Boolean = false,
        meteredAllowed: Boolean = true,
        autoRetry: Boolean = true,
        maxAutoRetries: Int = 3,
        notificationsEnabled: Boolean = true,
        incognito: Boolean = false,
        dynamicColor: Boolean = true,
        themeMode: ThemeMode = ThemeMode.SYSTEM,
        seedColorArgb: Long = 0xFF6750A4,
        compactCards: Boolean = false,
        showThumbnails: Boolean = true,
        updateChannel: UpdateChannel = UpdateChannel.STABLE,
        autoCheckEngineUpdates: Boolean = true,
        autoUpdateEngine: Boolean = true,
        engineVersion: String = "",
        engineLastCheckedMillis: Long = 0,
        engineLastUpdatedMillis: Long = 0,
        potProviderEnabled: Boolean = false,
        potProviderBaseUrl: String = "",
        safeMode: Boolean = false,
        quickDownloadPreset: String = "BEST",
        lastSearchSource: String = "YOUTUBE",
        askBeforeQuickDownload: Boolean = true,
        keepHistory: Boolean = true,
        historyLimit: Int = 500,
        logRetentionDays: Int = 14,
        secureScreen: Boolean = false,
        firstRunComplete: Boolean = false,
        onboardingVersion: Int = 0,
        captionFirst: Boolean = false,
        searchHistory: List<String> = emptyList(),
        appUpdateChannel: AppUpdateChannel = AppUpdateChannel.STABLE,
        automationEnabled: Boolean = false,
        automationToken: String = "",
        highContrast: Boolean = false,
        reduceMotion: Boolean = false,
        customThemeEnabled: Boolean = false,
        customPrimaryArgb: Long = 0,
        customSurfaceArgb: Long = 0,
        customTextArgb: Long = 0,
        customRadiusDp: Int = 16,
        customTitleScalePercent: Int = 100,
        customBodyScalePercent: Int = 100,
        storageBudgetGb: Int = 0,
        retentionDays: Int = 0,
        autoWifiForHeavy: Boolean = false,
        heavyThresholdMb: Int = 200,
    ) : this(
        destination = DestinationSettings(
            destinationUri = destinationUri,
            destinationLabel = destinationLabel,
            videoDestinationUri = videoDestinationUri,
            videoDestinationLabel = videoDestinationLabel,
            audioDestinationUri = audioDestinationUri,
            audioDestinationLabel = audioDestinationLabel,
        ),
        queue = QueueSettings(
            maxConcurrentDownloads = maxConcurrentDownloads,
            wifiOnly = wifiOnly,
            chargingOnly = chargingOnly,
            meteredAllowed = meteredAllowed,
            autoRetry = autoRetry,
            maxAutoRetries = maxAutoRetries,
            notificationsEnabled = notificationsEnabled,
            autoWifiForHeavy = autoWifiForHeavy,
            heavyThresholdMb = heavyThresholdMb,
        ),
        appearance = AppearanceSettings(
            dynamicColor = dynamicColor,
            themeMode = themeMode,
            seedColorArgb = seedColorArgb,
            compactCards = compactCards,
            showThumbnails = showThumbnails,
            highContrast = highContrast,
            reduceMotion = reduceMotion,
            customThemeEnabled = customThemeEnabled,
            customPrimaryArgb = customPrimaryArgb,
            customSurfaceArgb = customSurfaceArgb,
            customTextArgb = customTextArgb,
            customRadiusDp = customRadiusDp,
            customTitleScalePercent = customTitleScalePercent,
            customBodyScalePercent = customBodyScalePercent,
        ),
        engine = EngineSettings(
            updateChannel = updateChannel,
            autoCheckEngineUpdates = autoCheckEngineUpdates,
            autoUpdateEngine = autoUpdateEngine,
            engineVersion = engineVersion,
            engineLastCheckedMillis = engineLastCheckedMillis,
            engineLastUpdatedMillis = engineLastUpdatedMillis,
            potProviderEnabled = potProviderEnabled,
            potProviderBaseUrl = potProviderBaseUrl,
            safeMode = safeMode,
        ),
        privacy = PrivacySettings(
            incognito = incognito,
            keepHistory = keepHistory,
            historyLimit = historyLimit,
            logRetentionDays = logRetentionDays,
            secureScreen = secureScreen,
            storageBudgetGb = storageBudgetGb,
            retentionDays = retentionDays,
        ),
        general = GeneralSettings(
            quickDownloadPreset = quickDownloadPreset,
            lastSearchSource = lastSearchSource,
            askBeforeQuickDownload = askBeforeQuickDownload,
            firstRunComplete = firstRunComplete,
            onboardingVersion = onboardingVersion,
            captionFirst = captionFirst,
            searchHistory = searchHistory,
            appUpdateChannel = appUpdateChannel,
            automationEnabled = automationEnabled,
            automationToken = automationToken,
        ),
        defaultOptions = defaultOptions,
    )

    val destinationUri: String get() = destination.destinationUri
    val destinationLabel: String get() = destination.destinationLabel
    val videoDestinationUri: String get() = destination.videoDestinationUri
    val videoDestinationLabel: String get() = destination.videoDestinationLabel
    val audioDestinationUri: String get() = destination.audioDestinationUri
    val audioDestinationLabel: String get() = destination.audioDestinationLabel
    val maxConcurrentDownloads: Int get() = queue.maxConcurrentDownloads
    val wifiOnly: Boolean get() = queue.wifiOnly
    val chargingOnly: Boolean get() = queue.chargingOnly
    val meteredAllowed: Boolean get() = queue.meteredAllowed
    val autoRetry: Boolean get() = queue.autoRetry
    val maxAutoRetries: Int get() = queue.maxAutoRetries
    val notificationsEnabled: Boolean get() = queue.notificationsEnabled
    val autoWifiForHeavy: Boolean get() = queue.autoWifiForHeavy
    val heavyThresholdMb: Int get() = queue.heavyThresholdMb
    val dynamicColor: Boolean get() = appearance.dynamicColor
    val themeMode: ThemeMode get() = appearance.themeMode
    val seedColorArgb: Long get() = appearance.seedColorArgb
    val compactCards: Boolean get() = appearance.compactCards
    val showThumbnails: Boolean get() = appearance.showThumbnails
    val highContrast: Boolean get() = appearance.highContrast
    val reduceMotion: Boolean get() = appearance.reduceMotion
    val updateChannel: UpdateChannel get() = engine.updateChannel
    val autoCheckEngineUpdates: Boolean get() = engine.autoCheckEngineUpdates
    val autoUpdateEngine: Boolean get() = engine.autoUpdateEngine
    val engineVersion: String get() = engine.engineVersion
    val engineLastCheckedMillis: Long get() = engine.engineLastCheckedMillis
    val engineLastUpdatedMillis: Long get() = engine.engineLastUpdatedMillis
    val potProviderEnabled: Boolean get() = engine.potProviderEnabled
    val potProviderBaseUrl: String get() = engine.potProviderBaseUrl
    val safeMode: Boolean get() = engine.safeMode
    val incognito: Boolean get() = privacy.incognito
    val keepHistory: Boolean get() = privacy.keepHistory
    val historyLimit: Int get() = privacy.historyLimit
    val logRetentionDays: Int get() = privacy.logRetentionDays
    val secureScreen: Boolean get() = privacy.secureScreen
    val storageBudgetGb: Int get() = privacy.storageBudgetGb
    val retentionDays: Int get() = privacy.retentionDays
    val quickDownloadPreset: String get() = general.quickDownloadPreset
    val lastSearchSource: String get() = general.lastSearchSource
    val askBeforeQuickDownload: Boolean get() = general.askBeforeQuickDownload
    val firstRunComplete: Boolean get() = general.firstRunComplete
    val onboardingVersion: Int get() = general.onboardingVersion
    val captionFirst: Boolean get() = general.captionFirst
    val searchHistory: List<String> get() = general.searchHistory
    val appUpdateChannel: AppUpdateChannel get() = general.appUpdateChannel
    val automationEnabled: Boolean get() = general.automationEnabled
    val automationToken: String get() = general.automationToken

    fun destinationFor(mode: DownloadMode): String = when (mode) {
        DownloadMode.VIDEO -> videoDestinationUri.ifBlank { destinationUri }
        DownloadMode.AUDIO -> audioDestinationUri.ifBlank { destinationUri }
        DownloadMode.SUBTITLES, DownloadMode.CUSTOM -> destinationUri
    }

    /** Flat copy kept for existing call sites; prefer grouped copy/with helpers. */
    fun copy(
        defaultOptions: DownloadOptions = this.defaultOptions,
        destinationUri: String = this.destinationUri,
        destinationLabel: String = this.destinationLabel,
        videoDestinationUri: String = this.videoDestinationUri,
        videoDestinationLabel: String = this.videoDestinationLabel,
        audioDestinationUri: String = this.audioDestinationUri,
        audioDestinationLabel: String = this.audioDestinationLabel,
        maxConcurrentDownloads: Int = this.maxConcurrentDownloads,
        wifiOnly: Boolean = this.wifiOnly,
        chargingOnly: Boolean = this.chargingOnly,
        meteredAllowed: Boolean = this.meteredAllowed,
        autoRetry: Boolean = this.autoRetry,
        maxAutoRetries: Int = this.maxAutoRetries,
        notificationsEnabled: Boolean = this.notificationsEnabled,
        incognito: Boolean = this.incognito,
        dynamicColor: Boolean = this.dynamicColor,
        themeMode: ThemeMode = this.themeMode,
        seedColorArgb: Long = this.seedColorArgb,
        compactCards: Boolean = this.compactCards,
        showThumbnails: Boolean = this.showThumbnails,
        updateChannel: UpdateChannel = this.updateChannel,
        autoCheckEngineUpdates: Boolean = this.autoCheckEngineUpdates,
        autoUpdateEngine: Boolean = this.autoUpdateEngine,
        engineVersion: String = this.engineVersion,
        engineLastCheckedMillis: Long = this.engineLastCheckedMillis,
        engineLastUpdatedMillis: Long = this.engineLastUpdatedMillis,
        potProviderEnabled: Boolean = this.potProviderEnabled,
        potProviderBaseUrl: String = this.potProviderBaseUrl,
        safeMode: Boolean = this.safeMode,
        quickDownloadPreset: String = this.quickDownloadPreset,
        lastSearchSource: String = this.lastSearchSource,
        askBeforeQuickDownload: Boolean = this.askBeforeQuickDownload,
        keepHistory: Boolean = this.keepHistory,
        historyLimit: Int = this.historyLimit,
        logRetentionDays: Int = this.logRetentionDays,
        secureScreen: Boolean = this.secureScreen,
        firstRunComplete: Boolean = this.firstRunComplete,
        onboardingVersion: Int = this.onboardingVersion,
        captionFirst: Boolean = this.captionFirst,
        searchHistory: List<String> = this.searchHistory,
        appUpdateChannel: AppUpdateChannel = this.appUpdateChannel,
        automationEnabled: Boolean = this.automationEnabled,
        automationToken: String = this.automationToken,
        highContrast: Boolean = this.highContrast,
        reduceMotion: Boolean = this.reduceMotion,
        customThemeEnabled: Boolean = this.appearance.customThemeEnabled,
        customPrimaryArgb: Long = this.appearance.customPrimaryArgb,
        customSurfaceArgb: Long = this.appearance.customSurfaceArgb,
        customTextArgb: Long = this.appearance.customTextArgb,
        customRadiusDp: Int = this.appearance.customRadiusDp,
        customTitleScalePercent: Int = this.appearance.customTitleScalePercent,
        customBodyScalePercent: Int = this.appearance.customBodyScalePercent,
        storageBudgetGb: Int = this.storageBudgetGb,
        retentionDays: Int = this.retentionDays,
        autoWifiForHeavy: Boolean = this.autoWifiForHeavy,
        heavyThresholdMb: Int = this.heavyThresholdMb,
    ): AppSettings = AppSettings(
        destination = DestinationSettings(
            destinationUri = destinationUri,
            destinationLabel = destinationLabel,
            videoDestinationUri = videoDestinationUri,
            videoDestinationLabel = videoDestinationLabel,
            audioDestinationUri = audioDestinationUri,
            audioDestinationLabel = audioDestinationLabel,
        ),
        queue = QueueSettings(
            maxConcurrentDownloads = maxConcurrentDownloads,
            wifiOnly = wifiOnly,
            chargingOnly = chargingOnly,
            meteredAllowed = meteredAllowed,
            autoRetry = autoRetry,
            maxAutoRetries = maxAutoRetries,
            notificationsEnabled = notificationsEnabled,
            autoWifiForHeavy = autoWifiForHeavy,
            heavyThresholdMb = heavyThresholdMb,
        ),
        appearance = AppearanceSettings(
            dynamicColor = dynamicColor,
            themeMode = themeMode,
            seedColorArgb = seedColorArgb,
            compactCards = compactCards,
            showThumbnails = showThumbnails,
            highContrast = highContrast,
            reduceMotion = reduceMotion,
            customThemeEnabled = customThemeEnabled,
            customPrimaryArgb = customPrimaryArgb,
            customSurfaceArgb = customSurfaceArgb,
            customTextArgb = customTextArgb,
            customRadiusDp = customRadiusDp,
            customTitleScalePercent = customTitleScalePercent,
            customBodyScalePercent = customBodyScalePercent,
        ),
        engine = EngineSettings(
            updateChannel = updateChannel,
            autoCheckEngineUpdates = autoCheckEngineUpdates,
            autoUpdateEngine = autoUpdateEngine,
            engineVersion = engineVersion,
            engineLastCheckedMillis = engineLastCheckedMillis,
            engineLastUpdatedMillis = engineLastUpdatedMillis,
            potProviderEnabled = potProviderEnabled,
            potProviderBaseUrl = potProviderBaseUrl,
            safeMode = safeMode,
        ),
        privacy = PrivacySettings(
            incognito = incognito,
            keepHistory = keepHistory,
            historyLimit = historyLimit,
            logRetentionDays = logRetentionDays,
            secureScreen = secureScreen,
            storageBudgetGb = storageBudgetGb,
            retentionDays = retentionDays,
        ),
        general = GeneralSettings(
            quickDownloadPreset = quickDownloadPreset,
            lastSearchSource = lastSearchSource,
            askBeforeQuickDownload = askBeforeQuickDownload,
            firstRunComplete = firstRunComplete,
            onboardingVersion = onboardingVersion,
            captionFirst = captionFirst,
            searchHistory = searchHistory,
            appUpdateChannel = appUpdateChannel,
            automationEnabled = automationEnabled,
            automationToken = automationToken,
        ),
        defaultOptions = defaultOptions,
    )
}

fun AppSettings.withDestination(transform: (DestinationSettings) -> DestinationSettings): AppSettings =
    copy(destination = transform(destination))

fun AppSettings.withQueue(transform: (QueueSettings) -> QueueSettings): AppSettings =
    copy(queue = transform(queue))

fun AppSettings.withAppearance(transform: (AppearanceSettings) -> AppearanceSettings): AppSettings =
    copy(appearance = transform(appearance))

fun AppSettings.withEngine(transform: (EngineSettings) -> EngineSettings): AppSettings =
    copy(engine = transform(engine))

fun AppSettings.withPrivacy(transform: (PrivacySettings) -> PrivacySettings): AppSettings =
    copy(privacy = transform(privacy))

fun AppSettings.withGeneral(transform: (GeneralSettings) -> GeneralSettings): AppSettings =
    copy(general = transform(general))

object AppSettingsSerializer : KSerializer<AppSettings> {
    override val descriptor: SerialDescriptor =
        buildClassSerialDescriptor("com.wyzro.cassandra.AppSettings")

    override fun serialize(encoder: Encoder, value: AppSettings) {
        val jsonEncoder = encoder as? JsonEncoder
            ?: throw SerializationException("AppSettings supports JSON only")
        val merged = linkedMapOf<String, JsonElement>()
        merged.putAll(jsonEncoder.json.encodeToJsonElement(value.destination).jsonObject)
        merged.putAll(jsonEncoder.json.encodeToJsonElement(value.queue).jsonObject)
        merged.putAll(jsonEncoder.json.encodeToJsonElement(value.appearance).jsonObject)
        merged.putAll(jsonEncoder.json.encodeToJsonElement(value.engine).jsonObject)
        merged.putAll(jsonEncoder.json.encodeToJsonElement(value.privacy).jsonObject)
        merged.putAll(jsonEncoder.json.encodeToJsonElement(value.general).jsonObject)
        merged["defaultOptions"] =
            jsonEncoder.json.encodeToJsonElement(value.defaultOptions)
        jsonEncoder.encodeJsonElement(JsonObject(merged))
    }

    override fun deserialize(decoder: Decoder): AppSettings {
        val jsonDecoder = decoder as? JsonDecoder
            ?: throw SerializationException("AppSettings supports JSON only")
        val json = jsonDecoder.json
        val root = jsonDecoder.decodeJsonElement().jsonObject
        val flat = flattenGroupedJson(root, GROUP_KEYS)
        return AppSettings(
            destination = json.decodeFromJsonElement(
                JsonObject(flat.filterKeys { it in GROUP_KEYS.getValue("destination") }),
            ),
            queue = json.decodeFromJsonElement(
                JsonObject(flat.filterKeys { it in GROUP_KEYS.getValue("queue") }),
            ),
            appearance = json.decodeFromJsonElement(
                JsonObject(flat.filterKeys { it in GROUP_KEYS.getValue("appearance") }),
            ),
            engine = json.decodeFromJsonElement(
                JsonObject(flat.filterKeys { it in GROUP_KEYS.getValue("engine") }),
            ),
            privacy = json.decodeFromJsonElement(
                JsonObject(flat.filterKeys { it in GROUP_KEYS.getValue("privacy") }),
            ),
            general = json.decodeFromJsonElement(
                JsonObject(flat.filterKeys { it in GROUP_KEYS.getValue("general") }),
            ),
            defaultOptions = root["defaultOptions"]
                ?.let { json.decodeFromJsonElement<DownloadOptions>(it) }
                ?: DownloadOptions(),
        )
    }

    private val GROUP_KEYS: Map<String, Set<String>> = mapOf(
        "destination" to setOf(
            "destinationUri",
            "destinationLabel",
            "videoDestinationUri",
            "videoDestinationLabel",
            "audioDestinationUri",
            "audioDestinationLabel",
        ),
        "queue" to setOf(
            "maxConcurrentDownloads",
            "wifiOnly",
            "chargingOnly",
            "meteredAllowed",
            "autoRetry",
            "maxAutoRetries",
            "notificationsEnabled",
            "autoWifiForHeavy",
            "heavyThresholdMb",
        ),
        "appearance" to setOf(
            "dynamicColor",
            "themeMode",
            "seedColorArgb",
            "compactCards",
            "showThumbnails",
            "highContrast",
            "reduceMotion",
            "customThemeEnabled",
            "customPrimaryArgb",
            "customSurfaceArgb",
            "customTextArgb",
            "customRadiusDp",
            "customTitleScalePercent",
            "customBodyScalePercent",
        ),
        "engine" to setOf(
            "updateChannel",
            "autoCheckEngineUpdates",
            "autoUpdateEngine",
            "engineVersion",
            "engineLastCheckedMillis",
            "engineLastUpdatedMillis",
            "potProviderEnabled",
            "potProviderBaseUrl",
            "safeMode",
        ),
        "privacy" to setOf(
            "incognito",
            "keepHistory",
            "historyLimit",
            "logRetentionDays",
            "secureScreen",
            "storageBudgetGb",
            "retentionDays",
        ),
        "general" to setOf(
            "quickDownloadPreset",
            "lastSearchSource",
            "askBeforeQuickDownload",
            "firstRunComplete",
            "onboardingVersion",
            "captionFirst",
            "searchHistory",
            "appUpdateChannel",
            "automationEnabled",
            "automationToken",
        ),
    )
}
