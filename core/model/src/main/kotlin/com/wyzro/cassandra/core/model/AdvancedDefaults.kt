package com.wyzro.cassandra.core.model

/**
 * Advanced download options are edited once as defaults in Settings and
 * applied to every download. The download flow only edits the frequent
 * choices (mode, quality, container, title, thumbnail, chapters,
 * subtitles, SponsorBlock, trimming, and the filename), so merging is
 * split by that line:
 *
 * - Frequent fields always keep the per-download value.
 * - Advanced fields take the Settings default when seeding a new
 *   download ([defaultsWin] true), because the seeded value may be a
 *   stale copy from an earlier download.
 * - At enqueue time ([defaultsWin] false) an advanced field that was
 *   explicitly set for this download (for example by applying a
 *   template) is kept, and only untouched fields fall back to the
 *   current Settings default. No stored value is ever dropped.
 */
fun DownloadOptions.withAdvancedDefaults(
    defaults: DownloadOptions,
    defaultsWin: Boolean,
): DownloadOptions {
    val stock = DownloadOptions()
    fun <T> pick(value: T, default: T, stockValue: T): T = when {
        defaultsWin -> default
        value != stockValue -> value
        else -> default
    }
    return copy(
        format = format.copy(
            formatSelector = formatSelector.ifBlank { defaults.formatSelector },
            formatSort = pick(formatSort, defaults.formatSort, stock.formatSort),
            remuxVideo = pick(remuxVideo, defaults.remuxVideo, stock.remuxVideo),
            recodeVideo = pick(recodeVideo, defaults.recodeVideo, stock.recodeVideo),
            audioMultistreams = pick(
                audioMultistreams,
                defaults.audioMultistreams,
                stock.audioMultistreams,
            ),
            videoMultistreams = pick(
                videoMultistreams,
                defaults.videoMultistreams,
                stock.videoMultistreams,
            ),
            preferFreeFormats = pick(
                preferFreeFormats,
                defaults.preferFreeFormats,
                stock.preferFreeFormats,
            ),
            checkFormatsMode = pick(
                checkFormatsMode,
                defaults.checkFormatsMode,
                stock.checkFormatsMode,
            ),
            formatSortForce = pick(
                formatSortForce,
                defaults.formatSortForce,
                stock.formatSortForce,
            ),
            keepVideo = pick(keepVideo, defaults.keepVideo, stock.keepVideo),
            fixupPolicy = pick(fixupPolicy, defaults.fixupPolicy, stock.fixupPolicy),
            hlsUseMpegts = pick(hlsUseMpegts, defaults.hlsUseMpegts, stock.hlsUseMpegts),
        ),
        metadata = metadata.copy(
            embedMetadata = pick(embedMetadata, defaults.embedMetadata, stock.embedMetadata),
            writeDescription = pick(
                writeDescription,
                defaults.writeDescription,
                stock.writeDescription,
            ),
            writeInfoJson = pick(writeInfoJson, defaults.writeInfoJson, stock.writeInfoJson),
            writeLinkFormat = pick(
                writeLinkFormat,
                defaults.writeLinkFormat,
                stock.writeLinkFormat,
            ),
            writeComments = pick(writeComments, defaults.writeComments, stock.writeComments),
            embedInfoJson = pick(embedInfoJson, defaults.embedInfoJson, stock.embedInfoJson),
            writePlaylistMetafiles = pick(
                writePlaylistMetafiles,
                defaults.writePlaylistMetafiles,
                stock.writePlaylistMetafiles,
            ),
            parseMetadata = pick(parseMetadata, defaults.parseMetadata, stock.parseMetadata),
            replaceMetadataFields = pick(
                replaceMetadataFields,
                defaults.replaceMetadataFields,
                stock.replaceMetadataFields,
            ),
            replaceMetadataRegex = pick(
                replaceMetadataRegex,
                defaults.replaceMetadataRegex,
                stock.replaceMetadataRegex,
            ),
            replaceMetadataReplacement = pick(
                replaceMetadataReplacement,
                defaults.replaceMetadataReplacement,
                stock.replaceMetadataReplacement,
            ),
            markWatchedMode = pick(
                markWatchedMode,
                defaults.markWatchedMode,
                stock.markWatchedMode,
            ),
            deArrow = pick(deArrow, defaults.deArrow, stock.deArrow),
        ),
        sponsorBlock = sponsorBlock.copy(
            previewSegments = pick(
                previewSegments,
                defaults.previewSegments,
                stock.previewSegments,
            ),
        ),
        file = file.copy(
            filenameTemplate = if (filenameTemplate == stock.filenameTemplate) {
                defaults.filenameTemplate
            } else {
                filenameTemplate
            },
            restrictFilenames = pick(
                restrictFilenames,
                defaults.restrictFilenames,
                stock.restrictFilenames,
            ),
            trimFilenames = pick(trimFilenames, defaults.trimFilenames, stock.trimFilenames),
            downloadArchive = pick(
                downloadArchive,
                defaults.downloadArchive,
                stock.downloadArchive,
            ),
            noOverwrites = pick(noOverwrites, defaults.noOverwrites, stock.noOverwrites),
            continueDownload = pick(
                continueDownload,
                defaults.continueDownload,
                stock.continueDownload,
            ),
            forceOverwrites = pick(
                forceOverwrites,
                defaults.forceOverwrites,
                stock.forceOverwrites,
            ),
            windowsFilenames = pick(
                windowsFilenames,
                defaults.windowsFilenames,
                stock.windowsFilenames,
            ),
            noMtime = pick(noMtime, defaults.noMtime, stock.noMtime),
            keepFragments = pick(keepFragments, defaults.keepFragments, stock.keepFragments),
            minFileSize = pick(minFileSize, defaults.minFileSize, stock.minFileSize),
            maxFileSize = pick(maxFileSize, defaults.maxFileSize, stock.maxFileSize),
        ),
        auth = auth.copy(
            cookieProfileId = cookieProfileId ?: defaults.cookieProfileId,
            poToken = pick(poToken, defaults.poToken, stock.poToken),
            impersonate = pick(impersonate, defaults.impersonate, stock.impersonate),
            userAgent = pick(userAgent, defaults.userAgent, stock.userAgent),
            referer = pick(referer, defaults.referer, stock.referer),
            httpHeaders = pick(httpHeaders, defaults.httpHeaders, stock.httpHeaders),
            geoBypassCountry = pick(
                geoBypassCountry,
                defaults.geoBypassCountry,
                stock.geoBypassCountry,
            ),
            ageLimit = pick(ageLimit, defaults.ageLimit, stock.ageLimit),
            sourceAddress = pick(sourceAddress, defaults.sourceAddress, stock.sourceAddress),
            noCheckCertificates = pick(
                noCheckCertificates,
                defaults.noCheckCertificates,
                stock.noCheckCertificates,
            ),
        ),
        network = if (defaultsWin) {
            defaults.network
        } else {
            NetworkOptions(
                useAria2c = pick(useAria2c, defaults.useAria2c, stock.useAria2c),
                aria2cConnections = pick(
                    aria2cConnections,
                    defaults.aria2cConnections,
                    stock.aria2cConnections,
                ),
                concurrentFragments = pick(
                    concurrentFragments,
                    defaults.concurrentFragments,
                    stock.concurrentFragments,
                ),
                rateLimit = pick(rateLimit, defaults.rateLimit, stock.rateLimit),
                throttledRate = pick(throttledRate, defaults.throttledRate, stock.throttledRate),
                proxy = pick(proxy, defaults.proxy, stock.proxy),
                forceIpv4 = pick(forceIpv4, defaults.forceIpv4, stock.forceIpv4),
                forceIpv6 = pick(forceIpv6, defaults.forceIpv6, stock.forceIpv6),
                socketTimeoutSeconds = pick(
                    socketTimeoutSeconds,
                    defaults.socketTimeoutSeconds,
                    stock.socketTimeoutSeconds,
                ),
                sleepRequestsSeconds = pick(
                    sleepRequestsSeconds,
                    defaults.sleepRequestsSeconds,
                    stock.sleepRequestsSeconds,
                ),
                sleepIntervalSeconds = pick(
                    sleepIntervalSeconds,
                    defaults.sleepIntervalSeconds,
                    stock.sleepIntervalSeconds,
                ),
                maxSleepIntervalSeconds = pick(
                    maxSleepIntervalSeconds,
                    defaults.maxSleepIntervalSeconds,
                    stock.maxSleepIntervalSeconds,
                ),
                httpChunkSize = pick(httpChunkSize, defaults.httpChunkSize, stock.httpChunkSize),
                abortOnUnavailableFragments = pick(
                    abortOnUnavailableFragments,
                    defaults.abortOnUnavailableFragments,
                    stock.abortOnUnavailableFragments,
                ),
            )
        },
        playlist = if (defaultsWin) {
            defaults.playlist
        } else {
            PlaylistOptions(
                matchFilters = pick(matchFilters, defaults.matchFilters, stock.matchFilters),
                breakMatchFilters = pick(
                    breakMatchFilters,
                    defaults.breakMatchFilters,
                    stock.breakMatchFilters,
                ),
                liveFromStart = pick(liveFromStart, defaults.liveFromStart, stock.liveFromStart),
                waitForVideoSeconds = pick(
                    waitForVideoSeconds,
                    defaults.waitForVideoSeconds,
                    stock.waitForVideoSeconds,
                ),
                playlistReverse = pick(
                    playlistReverse,
                    defaults.playlistReverse,
                    stock.playlistReverse,
                ),
                playlistRandom = pick(
                    playlistRandom,
                    defaults.playlistRandom,
                    stock.playlistRandom,
                ),
                playlistItems = pick(playlistItems, defaults.playlistItems, stock.playlistItems),
                maxDownloads = pick(maxDownloads, defaults.maxDownloads, stock.maxDownloads),
                dateAfter = pick(dateAfter, defaults.dateAfter, stock.dateAfter),
                dateBefore = pick(dateBefore, defaults.dateBefore, stock.dateBefore),
                minViews = pick(minViews, defaults.minViews, stock.minViews),
                maxViews = pick(maxViews, defaults.maxViews, stock.maxViews),
                matchTitle = pick(matchTitle, defaults.matchTitle, stock.matchTitle),
                rejectTitle = pick(rejectTitle, defaults.rejectTitle, stock.rejectTitle),
                breakOnFilter = pick(breakOnFilter, defaults.breakOnFilter, stock.breakOnFilter),
                skipPlaylistAfterErrors = pick(
                    skipPlaylistAfterErrors,
                    defaults.skipPlaylistAfterErrors,
                    stock.skipPlaylistAfterErrors,
                ),
                lazyPlaylist = pick(lazyPlaylist, defaults.lazyPlaylist, stock.lazyPlaylist),
                breakOnExisting = pick(
                    breakOnExisting,
                    defaults.breakOnExisting,
                    stock.breakOnExisting,
                ),
            )
        },
        retry = if (defaultsWin) {
            defaults.retry
        } else {
            RetryOptions(
                retries = pick(retries, defaults.retries, stock.retries),
                fragmentRetries = pick(
                    fragmentRetries,
                    defaults.fragmentRetries,
                    stock.fragmentRetries,
                ),
                extractorRetries = pick(
                    extractorRetries,
                    defaults.extractorRetries,
                    stock.extractorRetries,
                ),
                fileAccessRetries = pick(
                    fileAccessRetries,
                    defaults.fileAccessRetries,
                    stock.fileAccessRetries,
                ),
                retrySleep = pick(retrySleep, defaults.retrySleep, stock.retrySleep),
            )
        },
        custom = custom.copy(
            customArguments = customArguments.ifBlank { defaults.customArguments },
            customCommand = pick(customCommand, defaults.customCommand, stock.customCommand),
            extractorArguments = pick(
                extractorArguments,
                defaults.extractorArguments,
                stock.extractorArguments,
            ),
            jsRuntime = pick(jsRuntime, defaults.jsRuntime, stock.jsRuntime),
        ),
    )
}

/**
 * How many advanced defaults differ from the stock values. The download
 * flow shows this as a badge instead of the options themselves.
 */
fun DownloadOptions.activeAdvancedDefaultCount(): Int {
    val stock = DownloadOptions()
    var count = 0
    fun check(value: Any?, stockValue: Any?) {
        if (value != stockValue) count++
    }
    check(formatSort, stock.formatSort)
    check(remuxVideo, stock.remuxVideo)
    check(recodeVideo, stock.recodeVideo)
    check(audioMultistreams, stock.audioMultistreams)
    check(videoMultistreams, stock.videoMultistreams)
    check(preferFreeFormats, stock.preferFreeFormats)
    check(checkFormatsMode, stock.checkFormatsMode)
    check(formatSortForce, stock.formatSortForce)
    check(keepVideo, stock.keepVideo)
    check(fixupPolicy, stock.fixupPolicy)
    check(hlsUseMpegts, stock.hlsUseMpegts)
    check(embedMetadata, stock.embedMetadata)
    check(writeDescription, stock.writeDescription)
    check(writeInfoJson, stock.writeInfoJson)
    check(writeLinkFormat, stock.writeLinkFormat)
    check(writeComments, stock.writeComments)
    check(embedInfoJson, stock.embedInfoJson)
    check(writePlaylistMetafiles, stock.writePlaylistMetafiles)
    check(parseMetadata, stock.parseMetadata)
    check(replaceMetadataFields, stock.replaceMetadataFields)
    check(replaceMetadataRegex, stock.replaceMetadataRegex)
    check(replaceMetadataReplacement, stock.replaceMetadataReplacement)
    check(markWatchedMode, stock.markWatchedMode)
    check(deArrow, stock.deArrow)
    check(previewSegments, stock.previewSegments)
    check(filenameTemplate, stock.filenameTemplate)
    check(restrictFilenames, stock.restrictFilenames)
    check(trimFilenames, stock.trimFilenames)
    check(downloadArchive, stock.downloadArchive)
    check(noOverwrites, stock.noOverwrites)
    check(continueDownload, stock.continueDownload)
    check(forceOverwrites, stock.forceOverwrites)
    check(windowsFilenames, stock.windowsFilenames)
    check(noMtime, stock.noMtime)
    check(keepFragments, stock.keepFragments)
    check(minFileSize, stock.minFileSize)
    check(maxFileSize, stock.maxFileSize)
    check(poToken, stock.poToken)
    check(impersonate, stock.impersonate)
    check(userAgent, stock.userAgent)
    check(referer, stock.referer)
    check(httpHeaders, stock.httpHeaders)
    check(geoBypassCountry, stock.geoBypassCountry)
    check(ageLimit, stock.ageLimit)
    check(sourceAddress, stock.sourceAddress)
    check(noCheckCertificates, stock.noCheckCertificates)
    check(useAria2c, stock.useAria2c)
    check(aria2cConnections, stock.aria2cConnections)
    check(concurrentFragments, stock.concurrentFragments)
    check(rateLimit, stock.rateLimit)
    check(throttledRate, stock.throttledRate)
    check(proxy, stock.proxy)
    check(forceIpv4, stock.forceIpv4)
    check(forceIpv6, stock.forceIpv6)
    check(socketTimeoutSeconds, stock.socketTimeoutSeconds)
    check(sleepRequestsSeconds, stock.sleepRequestsSeconds)
    check(sleepIntervalSeconds, stock.sleepIntervalSeconds)
    check(maxSleepIntervalSeconds, stock.maxSleepIntervalSeconds)
    check(httpChunkSize, stock.httpChunkSize)
    check(abortOnUnavailableFragments, stock.abortOnUnavailableFragments)
    check(matchFilters, stock.matchFilters)
    check(breakMatchFilters, stock.breakMatchFilters)
    check(liveFromStart, stock.liveFromStart)
    check(waitForVideoSeconds, stock.waitForVideoSeconds)
    check(playlistReverse, stock.playlistReverse)
    check(playlistRandom, stock.playlistRandom)
    check(playlistItems, stock.playlistItems)
    check(maxDownloads, stock.maxDownloads)
    check(dateAfter, stock.dateAfter)
    check(dateBefore, stock.dateBefore)
    check(minViews, stock.minViews)
    check(maxViews, stock.maxViews)
    check(matchTitle, stock.matchTitle)
    check(rejectTitle, stock.rejectTitle)
    check(breakOnFilter, stock.breakOnFilter)
    check(skipPlaylistAfterErrors, stock.skipPlaylistAfterErrors)
    check(lazyPlaylist, stock.lazyPlaylist)
    check(breakOnExisting, stock.breakOnExisting)
    check(retries, stock.retries)
    check(fragmentRetries, stock.fragmentRetries)
    check(extractorRetries, stock.extractorRetries)
    check(fileAccessRetries, stock.fileAccessRetries)
    check(retrySleep, stock.retrySleep)
    check(customCommand, stock.customCommand)
    check(extractorArguments, stock.extractorArguments)
    check(jsRuntime, stock.jsRuntime)
    check(customArguments, stock.customArguments)
    return count
}
