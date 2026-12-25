package com.wyzro.cassandra.core.model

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
data class FormatOptions(
    val mode: DownloadMode = DownloadMode.VIDEO,
    val preset: QualityPreset = QualityPreset.BEST,
    val formatSelector: String = "",
    val formatSort: String = "",
    val mergeOutputFormat: String = "mp4",
    val remuxVideo: String = "",
    val recodeVideo: String = "",
    val audioFormat: String = "m4a",
    val audioQuality: String = "0",
    val audioMultistreams: Boolean = false,
    val videoMultistreams: Boolean = false,
    val preferFreeFormats: Boolean = false,
    val checkFormatsMode: String = "",
    val formatSortForce: Boolean = false,
    val keepVideo: Boolean = false,
    val convertThumbnails: String = "",
    val fixupPolicy: String = "",
    val hlsUseMpegts: Boolean = false,
    val cropAspect: CropAspect = CropAspect.OFF,
)

@Serializable
data class SubtitleOptions(
    val writeSubtitles: Boolean = false,
    val writeAutoSubtitles: Boolean = false,
    val embedSubtitles: Boolean = false,
    val subtitleLanguages: String = "en.*",
    val subtitleFormat: String = "srt/best",
    val convertSubtitles: String = "",
    val burnSubtitles: Boolean = false,
)

@Serializable
data class MetadataOptions(
    val embedMetadata: Boolean = true,
    val embedThumbnail: Boolean = true,
    val embedChapters: Boolean = true,
    val writeThumbnail: Boolean = false,
    val writeDescription: Boolean = false,
    val writeInfoJson: Boolean = false,
    val writeLinkFormat: String = "",
    val writeComments: Boolean = false,
    val embedInfoJson: Boolean = false,
    val writePlaylistMetafiles: Boolean = false,
    val parseMetadata: String = "",
    val replaceMetadataFields: String = "",
    val replaceMetadataRegex: String = "",
    val replaceMetadataReplacement: String = "",
    val markWatchedMode: String = "",
    val lyricsMode: LyricsMode = LyricsMode.OFF,
    val metadataTitle: String = "",
    val metadataArtist: String = "",
    val metadataAlbum: String = "",
    val coverArtUrl: String = "",
    val deArrow: Boolean = false,
)

@Serializable
data class SponsorBlockOptions(
    val sponsorBlockMode: SponsorBlockMode = SponsorBlockMode.OFF,
    val sponsorBlockCategories: String = "sponsor,intro,outro,selfpromo,interaction",
    @Serializable(with = SponsorBlockApiSecretSerializer::class)
    val sponsorBlockApi: String = "",
    val downloadSections: String = "",
    val forceKeyframesAtCuts: Boolean = false,
    val splitChapters: Boolean = false,
    val removeChapters: String = "",
    val sponsorBlockChapterTitle: String = "",
    val previewSegments: Boolean = false,
)

@Serializable
data class FileOptions(
    val filenameTemplate: String = "%(title).180B [%(id)s].%(ext)s",
    val restrictFilenames: Boolean = false,
    val trimFilenames: Int = 0,
    val downloadArchive: Boolean = false,
    val noOverwrites: Boolean = false,
    val continueDownload: Boolean = true,
    val forceOverwrites: Boolean = false,
    val windowsFilenames: Boolean = false,
    val noMtime: Boolean = false,
    val keepFragments: Boolean = false,
    val minFileSize: String = "",
    val maxFileSize: String = "",
)

@Serializable
data class AuthOptions(
    val cookieProfileId: String? = null,
    @Serializable(with = PoTokenSecretSerializer::class)
    val poToken: String = "",
    val impersonate: String = "",
    val userAgent: String = "",
    @Serializable(with = RefererSecretSerializer::class)
    val referer: String = "",
    @Serializable(with = HttpHeadersSecretSerializer::class)
    val httpHeaders: String = "",
    val geoBypassCountry: String = "",
    val ageLimit: Int = 0,
    @Serializable(with = SourceAddressSecretSerializer::class)
    val sourceAddress: String = "",
    val noCheckCertificates: Boolean = false,
)

@Serializable
data class NetworkOptions(
    val useAria2c: Boolean = false,
    val aria2cConnections: Int = 4,
    val concurrentFragments: Int = 4,
    val rateLimit: String = "",
    val throttledRate: String = "",
    @Serializable(with = ProxySecretSerializer::class)
    val proxy: String = "",
    val forceIpv4: Boolean = false,
    val forceIpv6: Boolean = false,
    val socketTimeoutSeconds: Int = 30,
    val sleepRequestsSeconds: Int = 0,
    val sleepIntervalSeconds: Int = 0,
    val maxSleepIntervalSeconds: Int = 0,
    val httpChunkSize: String = "",
    val abortOnUnavailableFragments: Boolean = false,
)

@Serializable
data class PlaylistOptions(
    val matchFilters: String = "",
    val breakMatchFilters: String = "",
    val liveFromStart: Boolean = false,
    val waitForVideoSeconds: Int = 0,
    val playlistReverse: Boolean = false,
    val playlistRandom: Boolean = false,
    val playlistItems: String = "",
    val maxDownloads: Int = 0,
    val dateAfter: String = "",
    val dateBefore: String = "",
    val minViews: Long = 0,
    val maxViews: Long = 0,
    val matchTitle: String = "",
    val rejectTitle: String = "",
    val breakOnFilter: Boolean = false,
    val skipPlaylistAfterErrors: Int = 0,
    val lazyPlaylist: Boolean = false,
    val breakOnExisting: Boolean = false,
)

@Serializable
data class RetryOptions(
    val retries: Int = 10,
    val fragmentRetries: Int = 10,
    val extractorRetries: Int = 3,
    val fileAccessRetries: Int = 3,
    val retrySleep: String = "",
)

@Serializable
data class CustomOptions(
    @Serializable(with = CustomArgumentsSecretSerializer::class)
    val customArguments: String = "",
    @Serializable(with = CustomCommandSecretSerializer::class)
    val customCommand: String = "",
    @Serializable(with = ExtractorArgumentsSecretSerializer::class)
    val extractorArguments: String = "",
    val jsRuntime: String = "quickjs",
)

/**
 * Grouped value objects are the stored form in memory; the JSON form
 * stays the historical flat object (see DownloadOptionsSerializer), so existing
 * settings, templates, tasks, and backups decode unchanged and new
 * writes remain readable by older builds. Flat accessors, the flat
 * secondary constructor, and the flat copy extension keep existing
 * call sites working; new code should prefer the grouped form.
 */
@Serializable(with = DownloadOptionsSerializer::class)
data class DownloadOptions(
    val format: FormatOptions,
    val subtitles: SubtitleOptions,
    val metadata: MetadataOptions,
    val sponsorBlock: SponsorBlockOptions,
    val file: FileOptions,
    val auth: AuthOptions,
    val network: NetworkOptions,
    val playlist: PlaylistOptions,
    val retry: RetryOptions,
    val custom: CustomOptions,
) {
    constructor(
        mode: DownloadMode = DownloadMode.VIDEO,
        preset: QualityPreset = QualityPreset.BEST,
        formatSelector: String = "",
        formatSort: String = "",
        mergeOutputFormat: String = "mp4",
        remuxVideo: String = "",
        recodeVideo: String = "",
        audioFormat: String = "m4a",
        audioQuality: String = "0",
        audioMultistreams: Boolean = false,
        writeSubtitles: Boolean = false,
        writeAutoSubtitles: Boolean = false,
        embedSubtitles: Boolean = false,
        subtitleLanguages: String = "en.*",
        subtitleFormat: String = "srt/best",
        convertSubtitles: String = "",
        embedMetadata: Boolean = true,
        embedThumbnail: Boolean = true,
        embedChapters: Boolean = true,
        writeThumbnail: Boolean = false,
        writeDescription: Boolean = false,
        writeInfoJson: Boolean = false,
        sponsorBlockMode: SponsorBlockMode = SponsorBlockMode.OFF,
        sponsorBlockCategories: String = "sponsor,intro,outro,selfpromo,interaction",
        sponsorBlockApi: String = "",
        downloadSections: String = "",
        forceKeyframesAtCuts: Boolean = false,
        splitChapters: Boolean = false,
        removeChapters: String = "",
        filenameTemplate: String = "%(title).180B [%(id)s].%(ext)s",
        restrictFilenames: Boolean = false,
        trimFilenames: Int = 0,
        cookieProfileId: String? = null,
        useAria2c: Boolean = false,
        aria2cConnections: Int = 4,
        concurrentFragments: Int = 4,
        rateLimit: String = "",
        throttledRate: String = "",
        proxy: String = "",
        forceIpv4: Boolean = false,
        forceIpv6: Boolean = false,
        socketTimeoutSeconds: Int = 30,
        retries: Int = 10,
        fragmentRetries: Int = 10,
        sleepRequestsSeconds: Int = 0,
        sleepIntervalSeconds: Int = 0,
        maxSleepIntervalSeconds: Int = 0,
        matchFilters: String = "",
        breakMatchFilters: String = "",
        downloadArchive: Boolean = false,
        noOverwrites: Boolean = false,
        continueDownload: Boolean = true,
        customArguments: String = "",
        customCommand: String = "",
        extractorArguments: String = "",
        poToken: String = "",
        jsRuntime: String = "quickjs",
        impersonate: String = "",
        userAgent: String = "",
        referer: String = "",
        httpHeaders: String = "",
        geoBypassCountry: String = "",
        ageLimit: Int = 0,
        liveFromStart: Boolean = false,
        waitForVideoSeconds: Int = 0,
        playlistReverse: Boolean = false,
        playlistRandom: Boolean = false,
        playlistItems: String = "",
        maxDownloads: Int = 0,
        dateAfter: String = "",
        dateBefore: String = "",
        minViews: Long = 0,
        maxViews: Long = 0,
        matchTitle: String = "",
        rejectTitle: String = "",
        breakOnFilter: Boolean = false,
        skipPlaylistAfterErrors: Int = 0,
        lazyPlaylist: Boolean = false,
        breakOnExisting: Boolean = false,
        writeLinkFormat: String = "",
        writeComments: Boolean = false,
        embedInfoJson: Boolean = false,
        writePlaylistMetafiles: Boolean = false,
        forceOverwrites: Boolean = false,
        windowsFilenames: Boolean = false,
        noMtime: Boolean = false,
        keepFragments: Boolean = false,
        minFileSize: String = "",
        maxFileSize: String = "",
        preferFreeFormats: Boolean = false,
        videoMultistreams: Boolean = false,
        checkFormatsMode: String = "",
        formatSortForce: Boolean = false,
        extractorRetries: Int = 3,
        fileAccessRetries: Int = 3,
        retrySleep: String = "",
        httpChunkSize: String = "",
        abortOnUnavailableFragments: Boolean = false,
        noCheckCertificates: Boolean = false,
        sourceAddress: String = "",
        keepVideo: Boolean = false,
        convertThumbnails: String = "",
        fixupPolicy: String = "",
        sponsorBlockChapterTitle: String = "",
        markWatchedMode: String = "",
        hlsUseMpegts: Boolean = false,
        parseMetadata: String = "",
        replaceMetadataFields: String = "",
        replaceMetadataRegex: String = "",
        replaceMetadataReplacement: String = "",
        lyricsMode: LyricsMode = LyricsMode.OFF,
        metadataTitle: String = "",
        metadataArtist: String = "",
        metadataAlbum: String = "",
        coverArtUrl: String = "",
        cropAspect: CropAspect = CropAspect.OFF,
        burnSubtitles: Boolean = false,
        deArrow: Boolean = false,
        previewSegments: Boolean = false,
    ) : this(
        format = FormatOptions(mode = mode, preset = preset, formatSelector = formatSelector, formatSort = formatSort, mergeOutputFormat = mergeOutputFormat, remuxVideo = remuxVideo, recodeVideo = recodeVideo, audioFormat = audioFormat, audioQuality = audioQuality, audioMultistreams = audioMultistreams, videoMultistreams = videoMultistreams, preferFreeFormats = preferFreeFormats, checkFormatsMode = checkFormatsMode, formatSortForce = formatSortForce, keepVideo = keepVideo, convertThumbnails = convertThumbnails, fixupPolicy = fixupPolicy, hlsUseMpegts = hlsUseMpegts, cropAspect = cropAspect),
        subtitles = SubtitleOptions(writeSubtitles = writeSubtitles, writeAutoSubtitles = writeAutoSubtitles, embedSubtitles = embedSubtitles, subtitleLanguages = subtitleLanguages, subtitleFormat = subtitleFormat, convertSubtitles = convertSubtitles, burnSubtitles = burnSubtitles),
        metadata = MetadataOptions(embedMetadata = embedMetadata, embedThumbnail = embedThumbnail, embedChapters = embedChapters, writeThumbnail = writeThumbnail, writeDescription = writeDescription, writeInfoJson = writeInfoJson, writeLinkFormat = writeLinkFormat, writeComments = writeComments, embedInfoJson = embedInfoJson, writePlaylistMetafiles = writePlaylistMetafiles, parseMetadata = parseMetadata, replaceMetadataFields = replaceMetadataFields, replaceMetadataRegex = replaceMetadataRegex, replaceMetadataReplacement = replaceMetadataReplacement, markWatchedMode = markWatchedMode, lyricsMode = lyricsMode, metadataTitle = metadataTitle, metadataArtist = metadataArtist, metadataAlbum = metadataAlbum, coverArtUrl = coverArtUrl, deArrow = deArrow),
        sponsorBlock = SponsorBlockOptions(sponsorBlockMode = sponsorBlockMode, sponsorBlockCategories = sponsorBlockCategories, sponsorBlockApi = sponsorBlockApi, downloadSections = downloadSections, forceKeyframesAtCuts = forceKeyframesAtCuts, splitChapters = splitChapters, removeChapters = removeChapters, sponsorBlockChapterTitle = sponsorBlockChapterTitle, previewSegments = previewSegments),
        file = FileOptions(filenameTemplate = filenameTemplate, restrictFilenames = restrictFilenames, trimFilenames = trimFilenames, downloadArchive = downloadArchive, noOverwrites = noOverwrites, continueDownload = continueDownload, forceOverwrites = forceOverwrites, windowsFilenames = windowsFilenames, noMtime = noMtime, keepFragments = keepFragments, minFileSize = minFileSize, maxFileSize = maxFileSize),
        auth = AuthOptions(cookieProfileId = cookieProfileId, poToken = poToken, impersonate = impersonate, userAgent = userAgent, referer = referer, httpHeaders = httpHeaders, geoBypassCountry = geoBypassCountry, ageLimit = ageLimit, sourceAddress = sourceAddress, noCheckCertificates = noCheckCertificates),
        network = NetworkOptions(useAria2c = useAria2c, aria2cConnections = aria2cConnections, concurrentFragments = concurrentFragments, rateLimit = rateLimit, throttledRate = throttledRate, proxy = proxy, forceIpv4 = forceIpv4, forceIpv6 = forceIpv6, socketTimeoutSeconds = socketTimeoutSeconds, sleepRequestsSeconds = sleepRequestsSeconds, sleepIntervalSeconds = sleepIntervalSeconds, maxSleepIntervalSeconds = maxSleepIntervalSeconds, httpChunkSize = httpChunkSize, abortOnUnavailableFragments = abortOnUnavailableFragments),
        playlist = PlaylistOptions(matchFilters = matchFilters, breakMatchFilters = breakMatchFilters, liveFromStart = liveFromStart, waitForVideoSeconds = waitForVideoSeconds, playlistReverse = playlistReverse, playlistRandom = playlistRandom, playlistItems = playlistItems, maxDownloads = maxDownloads, dateAfter = dateAfter, dateBefore = dateBefore, minViews = minViews, maxViews = maxViews, matchTitle = matchTitle, rejectTitle = rejectTitle, breakOnFilter = breakOnFilter, skipPlaylistAfterErrors = skipPlaylistAfterErrors, lazyPlaylist = lazyPlaylist, breakOnExisting = breakOnExisting),
        retry = RetryOptions(retries = retries, fragmentRetries = fragmentRetries, extractorRetries = extractorRetries, fileAccessRetries = fileAccessRetries, retrySleep = retrySleep),
        custom = CustomOptions(customArguments = customArguments, customCommand = customCommand, extractorArguments = extractorArguments, jsRuntime = jsRuntime),
    )

    val mode: DownloadMode get() = format.mode
    val preset: QualityPreset get() = format.preset
    val formatSelector: String get() = format.formatSelector
    val formatSort: String get() = format.formatSort
    val mergeOutputFormat: String get() = format.mergeOutputFormat
    val remuxVideo: String get() = format.remuxVideo
    val recodeVideo: String get() = format.recodeVideo
    val audioFormat: String get() = format.audioFormat
    val audioQuality: String get() = format.audioQuality
    val audioMultistreams: Boolean get() = format.audioMultistreams
    val videoMultistreams: Boolean get() = format.videoMultistreams
    val preferFreeFormats: Boolean get() = format.preferFreeFormats
    val checkFormatsMode: String get() = format.checkFormatsMode
    val formatSortForce: Boolean get() = format.formatSortForce
    val keepVideo: Boolean get() = format.keepVideo
    val convertThumbnails: String get() = format.convertThumbnails
    val fixupPolicy: String get() = format.fixupPolicy
    val hlsUseMpegts: Boolean get() = format.hlsUseMpegts
    val cropAspect: CropAspect get() = format.cropAspect
    val writeSubtitles: Boolean get() = subtitles.writeSubtitles
    val writeAutoSubtitles: Boolean get() = subtitles.writeAutoSubtitles
    val embedSubtitles: Boolean get() = subtitles.embedSubtitles
    val subtitleLanguages: String get() = subtitles.subtitleLanguages
    val subtitleFormat: String get() = subtitles.subtitleFormat
    val convertSubtitles: String get() = subtitles.convertSubtitles
    val burnSubtitles: Boolean get() = subtitles.burnSubtitles
    val embedMetadata: Boolean get() = metadata.embedMetadata
    val embedThumbnail: Boolean get() = metadata.embedThumbnail
    val embedChapters: Boolean get() = metadata.embedChapters
    val writeThumbnail: Boolean get() = metadata.writeThumbnail
    val writeDescription: Boolean get() = metadata.writeDescription
    val writeInfoJson: Boolean get() = metadata.writeInfoJson
    val writeLinkFormat: String get() = metadata.writeLinkFormat
    val writeComments: Boolean get() = metadata.writeComments
    val embedInfoJson: Boolean get() = metadata.embedInfoJson
    val writePlaylistMetafiles: Boolean get() = metadata.writePlaylistMetafiles
    val parseMetadata: String get() = metadata.parseMetadata
    val replaceMetadataFields: String get() = metadata.replaceMetadataFields
    val replaceMetadataRegex: String get() = metadata.replaceMetadataRegex
    val replaceMetadataReplacement: String get() = metadata.replaceMetadataReplacement
    val markWatchedMode: String get() = metadata.markWatchedMode
    val lyricsMode: LyricsMode get() = metadata.lyricsMode
    val metadataTitle: String get() = metadata.metadataTitle
    val metadataArtist: String get() = metadata.metadataArtist
    val metadataAlbum: String get() = metadata.metadataAlbum
    val coverArtUrl: String get() = metadata.coverArtUrl
    val deArrow: Boolean get() = metadata.deArrow
    val sponsorBlockMode: SponsorBlockMode get() = sponsorBlock.sponsorBlockMode
    val sponsorBlockCategories: String get() = sponsorBlock.sponsorBlockCategories
    val sponsorBlockApi: String get() = sponsorBlock.sponsorBlockApi
    val downloadSections: String get() = sponsorBlock.downloadSections
    val forceKeyframesAtCuts: Boolean get() = sponsorBlock.forceKeyframesAtCuts
    val splitChapters: Boolean get() = sponsorBlock.splitChapters
    val removeChapters: String get() = sponsorBlock.removeChapters
    val sponsorBlockChapterTitle: String get() = sponsorBlock.sponsorBlockChapterTitle
    val previewSegments: Boolean get() = sponsorBlock.previewSegments
    val filenameTemplate: String get() = file.filenameTemplate
    val restrictFilenames: Boolean get() = file.restrictFilenames
    val trimFilenames: Int get() = file.trimFilenames
    val downloadArchive: Boolean get() = file.downloadArchive
    val noOverwrites: Boolean get() = file.noOverwrites
    val continueDownload: Boolean get() = file.continueDownload
    val forceOverwrites: Boolean get() = file.forceOverwrites
    val windowsFilenames: Boolean get() = file.windowsFilenames
    val noMtime: Boolean get() = file.noMtime
    val keepFragments: Boolean get() = file.keepFragments
    val minFileSize: String get() = file.minFileSize
    val maxFileSize: String get() = file.maxFileSize
    val cookieProfileId: String? get() = auth.cookieProfileId
    val poToken: String get() = auth.poToken
    val impersonate: String get() = auth.impersonate
    val userAgent: String get() = auth.userAgent
    val referer: String get() = auth.referer
    val httpHeaders: String get() = auth.httpHeaders
    val geoBypassCountry: String get() = auth.geoBypassCountry
    val ageLimit: Int get() = auth.ageLimit
    val sourceAddress: String get() = auth.sourceAddress
    val noCheckCertificates: Boolean get() = auth.noCheckCertificates
    val useAria2c: Boolean get() = network.useAria2c
    val aria2cConnections: Int get() = network.aria2cConnections
    val concurrentFragments: Int get() = network.concurrentFragments
    val rateLimit: String get() = network.rateLimit
    val throttledRate: String get() = network.throttledRate
    val proxy: String get() = network.proxy
    val forceIpv4: Boolean get() = network.forceIpv4
    val forceIpv6: Boolean get() = network.forceIpv6
    val socketTimeoutSeconds: Int get() = network.socketTimeoutSeconds
    val sleepRequestsSeconds: Int get() = network.sleepRequestsSeconds
    val sleepIntervalSeconds: Int get() = network.sleepIntervalSeconds
    val maxSleepIntervalSeconds: Int get() = network.maxSleepIntervalSeconds
    val httpChunkSize: String get() = network.httpChunkSize
    val abortOnUnavailableFragments: Boolean get() = network.abortOnUnavailableFragments
    val matchFilters: String get() = playlist.matchFilters
    val breakMatchFilters: String get() = playlist.breakMatchFilters
    val liveFromStart: Boolean get() = playlist.liveFromStart
    val waitForVideoSeconds: Int get() = playlist.waitForVideoSeconds
    val playlistReverse: Boolean get() = playlist.playlistReverse
    val playlistRandom: Boolean get() = playlist.playlistRandom
    val playlistItems: String get() = playlist.playlistItems
    val maxDownloads: Int get() = playlist.maxDownloads
    val dateAfter: String get() = playlist.dateAfter
    val dateBefore: String get() = playlist.dateBefore
    val minViews: Long get() = playlist.minViews
    val maxViews: Long get() = playlist.maxViews
    val matchTitle: String get() = playlist.matchTitle
    val rejectTitle: String get() = playlist.rejectTitle
    val breakOnFilter: Boolean get() = playlist.breakOnFilter
    val skipPlaylistAfterErrors: Int get() = playlist.skipPlaylistAfterErrors
    val lazyPlaylist: Boolean get() = playlist.lazyPlaylist
    val breakOnExisting: Boolean get() = playlist.breakOnExisting
    val retries: Int get() = retry.retries
    val fragmentRetries: Int get() = retry.fragmentRetries
    val extractorRetries: Int get() = retry.extractorRetries
    val fileAccessRetries: Int get() = retry.fileAccessRetries
    val retrySleep: String get() = retry.retrySleep
    val customArguments: String get() = custom.customArguments
    val customCommand: String get() = custom.customCommand
    val extractorArguments: String get() = custom.extractorArguments
    val jsRuntime: String get() = custom.jsRuntime
    /** Flat copy kept for existing call sites; prefer grouped copy/with helpers. */
    fun copy(
        mode: DownloadMode = this.mode,
        preset: QualityPreset = this.preset,
        formatSelector: String = this.formatSelector,
        formatSort: String = this.formatSort,
        mergeOutputFormat: String = this.mergeOutputFormat,
        remuxVideo: String = this.remuxVideo,
        recodeVideo: String = this.recodeVideo,
        audioFormat: String = this.audioFormat,
        audioQuality: String = this.audioQuality,
        audioMultistreams: Boolean = this.audioMultistreams,
        writeSubtitles: Boolean = this.writeSubtitles,
        writeAutoSubtitles: Boolean = this.writeAutoSubtitles,
        embedSubtitles: Boolean = this.embedSubtitles,
        subtitleLanguages: String = this.subtitleLanguages,
        subtitleFormat: String = this.subtitleFormat,
        convertSubtitles: String = this.convertSubtitles,
        embedMetadata: Boolean = this.embedMetadata,
        embedThumbnail: Boolean = this.embedThumbnail,
        embedChapters: Boolean = this.embedChapters,
        writeThumbnail: Boolean = this.writeThumbnail,
        writeDescription: Boolean = this.writeDescription,
        writeInfoJson: Boolean = this.writeInfoJson,
        sponsorBlockMode: SponsorBlockMode = this.sponsorBlockMode,
        sponsorBlockCategories: String = this.sponsorBlockCategories,
        sponsorBlockApi: String = this.sponsorBlockApi,
        downloadSections: String = this.downloadSections,
        forceKeyframesAtCuts: Boolean = this.forceKeyframesAtCuts,
        splitChapters: Boolean = this.splitChapters,
        removeChapters: String = this.removeChapters,
        filenameTemplate: String = this.filenameTemplate,
        restrictFilenames: Boolean = this.restrictFilenames,
        trimFilenames: Int = this.trimFilenames,
        cookieProfileId: String? = this.cookieProfileId,
        useAria2c: Boolean = this.useAria2c,
        aria2cConnections: Int = this.aria2cConnections,
        concurrentFragments: Int = this.concurrentFragments,
        rateLimit: String = this.rateLimit,
        throttledRate: String = this.throttledRate,
        proxy: String = this.proxy,
        forceIpv4: Boolean = this.forceIpv4,
        forceIpv6: Boolean = this.forceIpv6,
        socketTimeoutSeconds: Int = this.socketTimeoutSeconds,
        retries: Int = this.retries,
        fragmentRetries: Int = this.fragmentRetries,
        sleepRequestsSeconds: Int = this.sleepRequestsSeconds,
        sleepIntervalSeconds: Int = this.sleepIntervalSeconds,
        maxSleepIntervalSeconds: Int = this.maxSleepIntervalSeconds,
        matchFilters: String = this.matchFilters,
        breakMatchFilters: String = this.breakMatchFilters,
        downloadArchive: Boolean = this.downloadArchive,
        noOverwrites: Boolean = this.noOverwrites,
        continueDownload: Boolean = this.continueDownload,
        customArguments: String = this.customArguments,
        customCommand: String = this.customCommand,
        extractorArguments: String = this.extractorArguments,
        poToken: String = this.poToken,
        jsRuntime: String = this.jsRuntime,
        impersonate: String = this.impersonate,
        userAgent: String = this.userAgent,
        referer: String = this.referer,
        httpHeaders: String = this.httpHeaders,
        geoBypassCountry: String = this.geoBypassCountry,
        ageLimit: Int = this.ageLimit,
        liveFromStart: Boolean = this.liveFromStart,
        waitForVideoSeconds: Int = this.waitForVideoSeconds,
        playlistReverse: Boolean = this.playlistReverse,
        playlistRandom: Boolean = this.playlistRandom,
        playlistItems: String = this.playlistItems,
        maxDownloads: Int = this.maxDownloads,
        dateAfter: String = this.dateAfter,
        dateBefore: String = this.dateBefore,
        minViews: Long = this.minViews,
        maxViews: Long = this.maxViews,
        matchTitle: String = this.matchTitle,
        rejectTitle: String = this.rejectTitle,
        breakOnFilter: Boolean = this.breakOnFilter,
        skipPlaylistAfterErrors: Int = this.skipPlaylistAfterErrors,
        lazyPlaylist: Boolean = this.lazyPlaylist,
        breakOnExisting: Boolean = this.breakOnExisting,
        writeLinkFormat: String = this.writeLinkFormat,
        writeComments: Boolean = this.writeComments,
        embedInfoJson: Boolean = this.embedInfoJson,
        writePlaylistMetafiles: Boolean = this.writePlaylistMetafiles,
        forceOverwrites: Boolean = this.forceOverwrites,
        windowsFilenames: Boolean = this.windowsFilenames,
        noMtime: Boolean = this.noMtime,
        keepFragments: Boolean = this.keepFragments,
        minFileSize: String = this.minFileSize,
        maxFileSize: String = this.maxFileSize,
        preferFreeFormats: Boolean = this.preferFreeFormats,
        videoMultistreams: Boolean = this.videoMultistreams,
        checkFormatsMode: String = this.checkFormatsMode,
        formatSortForce: Boolean = this.formatSortForce,
        extractorRetries: Int = this.extractorRetries,
        fileAccessRetries: Int = this.fileAccessRetries,
        retrySleep: String = this.retrySleep,
        httpChunkSize: String = this.httpChunkSize,
        abortOnUnavailableFragments: Boolean = this.abortOnUnavailableFragments,
        noCheckCertificates: Boolean = this.noCheckCertificates,
        sourceAddress: String = this.sourceAddress,
        keepVideo: Boolean = this.keepVideo,
        convertThumbnails: String = this.convertThumbnails,
        fixupPolicy: String = this.fixupPolicy,
        sponsorBlockChapterTitle: String = this.sponsorBlockChapterTitle,
        markWatchedMode: String = this.markWatchedMode,
        hlsUseMpegts: Boolean = this.hlsUseMpegts,
        parseMetadata: String = this.parseMetadata,
        replaceMetadataFields: String = this.replaceMetadataFields,
        replaceMetadataRegex: String = this.replaceMetadataRegex,
        replaceMetadataReplacement: String = this.replaceMetadataReplacement,
        lyricsMode: LyricsMode = this.lyricsMode,
        metadataTitle: String = this.metadataTitle,
        metadataArtist: String = this.metadataArtist,
        metadataAlbum: String = this.metadataAlbum,
        coverArtUrl: String = this.coverArtUrl,
        cropAspect: CropAspect = this.cropAspect,
        burnSubtitles: Boolean = this.burnSubtitles,
        deArrow: Boolean = this.deArrow,
        previewSegments: Boolean = this.previewSegments,
    ): DownloadOptions = DownloadOptions(
        format = FormatOptions(mode = mode, preset = preset, formatSelector = formatSelector, formatSort = formatSort, mergeOutputFormat = mergeOutputFormat, remuxVideo = remuxVideo, recodeVideo = recodeVideo, audioFormat = audioFormat, audioQuality = audioQuality, audioMultistreams = audioMultistreams, videoMultistreams = videoMultistreams, preferFreeFormats = preferFreeFormats, checkFormatsMode = checkFormatsMode, formatSortForce = formatSortForce, keepVideo = keepVideo, convertThumbnails = convertThumbnails, fixupPolicy = fixupPolicy, hlsUseMpegts = hlsUseMpegts, cropAspect = cropAspect),
        subtitles = SubtitleOptions(writeSubtitles = writeSubtitles, writeAutoSubtitles = writeAutoSubtitles, embedSubtitles = embedSubtitles, subtitleLanguages = subtitleLanguages, subtitleFormat = subtitleFormat, convertSubtitles = convertSubtitles, burnSubtitles = burnSubtitles),
        metadata = MetadataOptions(embedMetadata = embedMetadata, embedThumbnail = embedThumbnail, embedChapters = embedChapters, writeThumbnail = writeThumbnail, writeDescription = writeDescription, writeInfoJson = writeInfoJson, writeLinkFormat = writeLinkFormat, writeComments = writeComments, embedInfoJson = embedInfoJson, writePlaylistMetafiles = writePlaylistMetafiles, parseMetadata = parseMetadata, replaceMetadataFields = replaceMetadataFields, replaceMetadataRegex = replaceMetadataRegex, replaceMetadataReplacement = replaceMetadataReplacement, markWatchedMode = markWatchedMode, lyricsMode = lyricsMode, metadataTitle = metadataTitle, metadataArtist = metadataArtist, metadataAlbum = metadataAlbum, coverArtUrl = coverArtUrl, deArrow = deArrow),
        sponsorBlock = SponsorBlockOptions(sponsorBlockMode = sponsorBlockMode, sponsorBlockCategories = sponsorBlockCategories, sponsorBlockApi = sponsorBlockApi, downloadSections = downloadSections, forceKeyframesAtCuts = forceKeyframesAtCuts, splitChapters = splitChapters, removeChapters = removeChapters, sponsorBlockChapterTitle = sponsorBlockChapterTitle, previewSegments = previewSegments),
        file = FileOptions(filenameTemplate = filenameTemplate, restrictFilenames = restrictFilenames, trimFilenames = trimFilenames, downloadArchive = downloadArchive, noOverwrites = noOverwrites, continueDownload = continueDownload, forceOverwrites = forceOverwrites, windowsFilenames = windowsFilenames, noMtime = noMtime, keepFragments = keepFragments, minFileSize = minFileSize, maxFileSize = maxFileSize),
        auth = AuthOptions(cookieProfileId = cookieProfileId, poToken = poToken, impersonate = impersonate, userAgent = userAgent, referer = referer, httpHeaders = httpHeaders, geoBypassCountry = geoBypassCountry, ageLimit = ageLimit, sourceAddress = sourceAddress, noCheckCertificates = noCheckCertificates),
        network = NetworkOptions(useAria2c = useAria2c, aria2cConnections = aria2cConnections, concurrentFragments = concurrentFragments, rateLimit = rateLimit, throttledRate = throttledRate, proxy = proxy, forceIpv4 = forceIpv4, forceIpv6 = forceIpv6, socketTimeoutSeconds = socketTimeoutSeconds, sleepRequestsSeconds = sleepRequestsSeconds, sleepIntervalSeconds = sleepIntervalSeconds, maxSleepIntervalSeconds = maxSleepIntervalSeconds, httpChunkSize = httpChunkSize, abortOnUnavailableFragments = abortOnUnavailableFragments),
        playlist = PlaylistOptions(matchFilters = matchFilters, breakMatchFilters = breakMatchFilters, liveFromStart = liveFromStart, waitForVideoSeconds = waitForVideoSeconds, playlistReverse = playlistReverse, playlistRandom = playlistRandom, playlistItems = playlistItems, maxDownloads = maxDownloads, dateAfter = dateAfter, dateBefore = dateBefore, minViews = minViews, maxViews = maxViews, matchTitle = matchTitle, rejectTitle = rejectTitle, breakOnFilter = breakOnFilter, skipPlaylistAfterErrors = skipPlaylistAfterErrors, lazyPlaylist = lazyPlaylist, breakOnExisting = breakOnExisting),
        retry = RetryOptions(retries = retries, fragmentRetries = fragmentRetries, extractorRetries = extractorRetries, fileAccessRetries = fileAccessRetries, retrySleep = retrySleep),
        custom = CustomOptions(customArguments = customArguments, customCommand = customCommand, extractorArguments = extractorArguments, jsRuntime = jsRuntime),
    )
}

fun DownloadOptions.withFormat(transform: (FormatOptions) -> FormatOptions): DownloadOptions =
    copy(format = transform(format))

fun DownloadOptions.withSubtitles(transform: (SubtitleOptions) -> SubtitleOptions): DownloadOptions =
    copy(subtitles = transform(subtitles))

fun DownloadOptions.withMetadata(transform: (MetadataOptions) -> MetadataOptions): DownloadOptions =
    copy(metadata = transform(metadata))

fun DownloadOptions.withSponsorBlock(transform: (SponsorBlockOptions) -> SponsorBlockOptions): DownloadOptions =
    copy(sponsorBlock = transform(sponsorBlock))

fun DownloadOptions.withFile(transform: (FileOptions) -> FileOptions): DownloadOptions =
    copy(file = transform(file))

fun DownloadOptions.withAuth(transform: (AuthOptions) -> AuthOptions): DownloadOptions =
    copy(auth = transform(auth))

fun DownloadOptions.withNetwork(transform: (NetworkOptions) -> NetworkOptions): DownloadOptions =
    copy(network = transform(network))

fun DownloadOptions.withPlaylist(transform: (PlaylistOptions) -> PlaylistOptions): DownloadOptions =
    copy(playlist = transform(playlist))

fun DownloadOptions.withRetry(transform: (RetryOptions) -> RetryOptions): DownloadOptions =
    copy(retry = transform(retry))

fun DownloadOptions.withCustom(transform: (CustomOptions) -> CustomOptions): DownloadOptions =
    copy(custom = transform(custom))

object DownloadOptionsSerializer : KSerializer<DownloadOptions> {
    override val descriptor: SerialDescriptor =
        buildClassSerialDescriptor("com.wyzro.cassandra.DownloadOptions")

    override fun serialize(encoder: Encoder, value: DownloadOptions) {
        val jsonEncoder = encoder as? JsonEncoder
            ?: throw SerializationException("DownloadOptions supports JSON only")
        val merged = linkedMapOf<String, JsonElement>()
        merged.putAll(jsonEncoder.json.encodeToJsonElement(value.format).jsonObject)
        merged.putAll(jsonEncoder.json.encodeToJsonElement(value.subtitles).jsonObject)
        merged.putAll(jsonEncoder.json.encodeToJsonElement(value.metadata).jsonObject)
        merged.putAll(jsonEncoder.json.encodeToJsonElement(value.sponsorBlock).jsonObject)
        merged.putAll(jsonEncoder.json.encodeToJsonElement(value.file).jsonObject)
        merged.putAll(jsonEncoder.json.encodeToJsonElement(value.auth).jsonObject)
        merged.putAll(jsonEncoder.json.encodeToJsonElement(value.network).jsonObject)
        merged.putAll(jsonEncoder.json.encodeToJsonElement(value.playlist).jsonObject)
        merged.putAll(jsonEncoder.json.encodeToJsonElement(value.retry).jsonObject)
        merged.putAll(jsonEncoder.json.encodeToJsonElement(value.custom).jsonObject)
        jsonEncoder.encodeJsonElement(JsonObject(merged))
    }

    override fun deserialize(decoder: Decoder): DownloadOptions {
        val jsonDecoder = decoder as? JsonDecoder
            ?: throw SerializationException("DownloadOptions supports JSON only")
        val json = jsonDecoder.json
        val root = jsonDecoder.decodeJsonElement().jsonObject
        val flat = flattenGroupedJson(root, GROUP_KEYS)
        return DownloadOptions(
            format = json.decodeFromJsonElement(
                JsonObject(flat.filterKeys { it in setOf("mode", "preset", "formatSelector", "formatSort", "mergeOutputFormat", "remuxVideo", "recodeVideo", "audioFormat", "audioQuality", "audioMultistreams", "videoMultistreams", "preferFreeFormats", "checkFormatsMode", "formatSortForce", "keepVideo", "convertThumbnails", "fixupPolicy", "hlsUseMpegts", "cropAspect") }),
            ),
            subtitles = json.decodeFromJsonElement(
                JsonObject(flat.filterKeys { it in setOf("writeSubtitles", "writeAutoSubtitles", "embedSubtitles", "subtitleLanguages", "subtitleFormat", "convertSubtitles", "burnSubtitles") }),
            ),
            metadata = json.decodeFromJsonElement(
                JsonObject(flat.filterKeys { it in setOf("embedMetadata", "embedThumbnail", "embedChapters", "writeThumbnail", "writeDescription", "writeInfoJson", "writeLinkFormat", "writeComments", "embedInfoJson", "writePlaylistMetafiles", "parseMetadata", "replaceMetadataFields", "replaceMetadataRegex", "replaceMetadataReplacement", "markWatchedMode", "lyricsMode", "metadataTitle", "metadataArtist", "metadataAlbum", "coverArtUrl", "deArrow") }),
            ),
            sponsorBlock = json.decodeFromJsonElement(
                JsonObject(flat.filterKeys { it in setOf("sponsorBlockMode", "sponsorBlockCategories", "sponsorBlockApi", "downloadSections", "forceKeyframesAtCuts", "splitChapters", "removeChapters", "sponsorBlockChapterTitle", "previewSegments") }),
            ),
            file = json.decodeFromJsonElement(
                JsonObject(flat.filterKeys { it in setOf("filenameTemplate", "restrictFilenames", "trimFilenames", "downloadArchive", "noOverwrites", "continueDownload", "forceOverwrites", "windowsFilenames", "noMtime", "keepFragments", "minFileSize", "maxFileSize") }),
            ),
            auth = json.decodeFromJsonElement(
                JsonObject(flat.filterKeys { it in setOf("cookieProfileId", "poToken", "impersonate", "userAgent", "referer", "httpHeaders", "geoBypassCountry", "ageLimit", "sourceAddress", "noCheckCertificates") }),
            ),
            network = json.decodeFromJsonElement(
                JsonObject(flat.filterKeys { it in setOf("useAria2c", "aria2cConnections", "concurrentFragments", "rateLimit", "throttledRate", "proxy", "forceIpv4", "forceIpv6", "socketTimeoutSeconds", "sleepRequestsSeconds", "sleepIntervalSeconds", "maxSleepIntervalSeconds", "httpChunkSize", "abortOnUnavailableFragments") }),
            ),
            playlist = json.decodeFromJsonElement(
                JsonObject(flat.filterKeys { it in setOf("matchFilters", "breakMatchFilters", "liveFromStart", "waitForVideoSeconds", "playlistReverse", "playlistRandom", "playlistItems", "maxDownloads", "dateAfter", "dateBefore", "minViews", "maxViews", "matchTitle", "rejectTitle", "breakOnFilter", "skipPlaylistAfterErrors", "lazyPlaylist", "breakOnExisting") }),
            ),
            retry = json.decodeFromJsonElement(
                JsonObject(flat.filterKeys { it in setOf("retries", "fragmentRetries", "extractorRetries", "fileAccessRetries", "retrySleep") }),
            ),
            custom = json.decodeFromJsonElement(
                JsonObject(flat.filterKeys { it in setOf("customArguments", "customCommand", "extractorArguments", "jsRuntime") }),
            ),
        )
    }

    private val GROUP_KEYS: Map<String, Set<String>> = mapOf(
        "format" to setOf("mode", "preset", "formatSelector", "formatSort", "mergeOutputFormat", "remuxVideo", "recodeVideo", "audioFormat", "audioQuality", "audioMultistreams", "videoMultistreams", "preferFreeFormats", "checkFormatsMode", "formatSortForce", "keepVideo", "convertThumbnails", "fixupPolicy", "hlsUseMpegts", "cropAspect"),
        "subtitles" to setOf("writeSubtitles", "writeAutoSubtitles", "embedSubtitles", "subtitleLanguages", "subtitleFormat", "convertSubtitles", "burnSubtitles"),
        "metadata" to setOf("embedMetadata", "embedThumbnail", "embedChapters", "writeThumbnail", "writeDescription", "writeInfoJson", "writeLinkFormat", "writeComments", "embedInfoJson", "writePlaylistMetafiles", "parseMetadata", "replaceMetadataFields", "replaceMetadataRegex", "replaceMetadataReplacement", "markWatchedMode", "lyricsMode", "metadataTitle", "metadataArtist", "metadataAlbum", "coverArtUrl", "deArrow"),
        "sponsorBlock" to setOf("sponsorBlockMode", "sponsorBlockCategories", "sponsorBlockApi", "downloadSections", "forceKeyframesAtCuts", "splitChapters", "removeChapters", "sponsorBlockChapterTitle", "previewSegments"),
        "file" to setOf("filenameTemplate", "restrictFilenames", "trimFilenames", "downloadArchive", "noOverwrites", "continueDownload", "forceOverwrites", "windowsFilenames", "noMtime", "keepFragments", "minFileSize", "maxFileSize"),
        "auth" to setOf("cookieProfileId", "poToken", "impersonate", "userAgent", "referer", "httpHeaders", "geoBypassCountry", "ageLimit", "sourceAddress", "noCheckCertificates"),
        "network" to setOf("useAria2c", "aria2cConnections", "concurrentFragments", "rateLimit", "throttledRate", "proxy", "forceIpv4", "forceIpv6", "socketTimeoutSeconds", "sleepRequestsSeconds", "sleepIntervalSeconds", "maxSleepIntervalSeconds", "httpChunkSize", "abortOnUnavailableFragments"),
        "playlist" to setOf("matchFilters", "breakMatchFilters", "liveFromStart", "waitForVideoSeconds", "playlistReverse", "playlistRandom", "playlistItems", "maxDownloads", "dateAfter", "dateBefore", "minViews", "maxViews", "matchTitle", "rejectTitle", "breakOnFilter", "skipPlaylistAfterErrors", "lazyPlaylist", "breakOnExisting"),
        "retry" to setOf("retries", "fragmentRetries", "extractorRetries", "fileAccessRetries", "retrySleep"),
        "custom" to setOf("customArguments", "customCommand", "extractorArguments", "jsRuntime"),
    )
}
