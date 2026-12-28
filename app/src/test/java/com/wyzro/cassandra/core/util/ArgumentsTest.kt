package com.wyzro.cassandra.core.util

import com.wyzro.cassandra.core.engine.CommandBuilder
import com.wyzro.cassandra.core.engine.CommandContext
import com.wyzro.cassandra.core.model.DownloadMode
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.DownloadSpec
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ArgumentsTest {
    private fun assertRejected(text: String, allowUrlPlaceholder: Boolean = false) {
        val error = Arguments.validateCustomArgumentText(text, allowUrlPlaceholder)
        assertNotNull("Expected rejection: $text", error)
    }

    private fun assertAccepted(text: String, allowUrlPlaceholder: Boolean = false) {
        val error = Arguments.validateCustomArgumentText(text, allowUrlPlaceholder)
        assertNull("Expected acceptance: $text (error: $error)", error)
    }

    @Test
    fun rejectsExecutionAndFilesystemOptionsInEveryForm() {
        val rejected = listOf(
            // Command execution and postprocessing hooks.
            "--exec 'echo hi'",
            "--exec=echo",
            "--exec-before-download 'echo hi'",
            "--exec-before-download=echo",
            "--use-postprocessor '{\"key\":\"Exec\"}'",
            "--postprocessor-args 'ffmpeg:-i /tmp/x'",
            "--ppa 'ffmpeg:-i /tmp/x'",
            // Configuration, plugins, and components loaded from disk or network.
            "--config-locations /tmp/yt-dlp.conf",
            "--config-locations=/tmp/yt-dlp.conf",
            "--config-location /tmp/yt-dlp.conf",
            "--no-ignore-config",
            "--plugin-dirs /tmp/plugins",
            "--plugin-dirs=/tmp/plugins",
            "--remote-components ejs:github",
            "--js-runtimes node:/tmp/node",
            "--js-runtimes=node",
            "--ffmpeg-location /tmp/ffmpeg",
            "--ffmpeg-location=/tmp/ffmpeg",
            "--aria2c-location /tmp/aria2c",
            // Downloaders and their arguments.
            "--downloader aria2c",
            "--downloader=aria2c",
            "--external-downloader aria2c",
            "--external-downloader-args 'aria2c:-x 16'",
            "--downloader-args 'aria2c:-x 16'",
            // Output paths and file inputs.
            "-o /tmp/%(title)s.%(ext)s",
            "-o/tmp/%(title)s.%(ext)s",
            "-o=/tmp/%(title)s.%(ext)s",
            "--output /tmp/%(title)s.%(ext)s",
            "--output=/tmp/%(title)s.%(ext)s",
            "-P /tmp",
            "-P/tmp",
            "--paths home:/tmp",
            "--paths=/tmp",
            "--batch-file /tmp/urls.txt",
            "-a /tmp/urls.txt",
            "-a/tmp/urls.txt",
            "--load-info-json /tmp/info.json",
            "--download-archive /tmp/archive.txt",
            "--cache-dir /tmp/cache",
            "--no-cache-dir",
            "--print-to-file title /tmp/title.txt",
            "--print-to-file=title:/tmp/title.txt",
            "--write-pages",
            "--dump-pages",
            "--output-na-placeholder /tmp",
            // Credentials and certificate material.
            "--cookies /tmp/cookies.txt",
            "--cookies=/tmp/cookies.txt",
            "--cookies-from-browser chrome",
            "--netrc",
            "--netrc-location /tmp/.netrc",
            "--username user",
            "-u user",
            "--password secret",
            "--video-password secret",
            "--ap-username user",
            "--ap-password secret",
            "--client-certificate /tmp/cert.pem",
            "--client-certificate-key /tmp/key.pem",
            "--client-certificate-password secret",
            // Engine self-update and output modes that break the download flow.
            "--update",
            "-U",
            "--update-to nightly",
            "--version",
            "--help",
            "-h",
            "--dump-json",
            "-j",
            "--dump-single-json",
            "-J",
            "--get-url",
            "-g",
            "--get-title",
            "-e",
            "--list-formats",
            "-F",
            "--list-subs",
            "--simulate",
            "-s",
            "--skip-download",
            "--print title",
            "--progress-template download:done",
            "--verbose",
            "-v",
            "--allow-dynamic-mpd",
            "--allow-unplayable-formats",
            "--compat-options allow-unsafe-extensions",
            "--call-home",
            "--no-check-certificates",
            "--legacy-server-connect",
            "--prefer-insecure",
        )
        rejected.forEach { assertRejected(it) }
    }

    @Test
    fun rejectsAbbreviationsClustersAndPositionalTokens() {
        val rejected = listOf(
            // Abbreviated or misspelled long options never match the allowlist.
            "--exec-before 'echo hi'",
            "--out /tmp/x",
            "--cook /tmp/cookies.txt",
            "--format-sor res",
            "--EXEC 'echo hi'",
            "--Exec 'echo hi'",
            // Short clusters hiding a blocked option behind allowed flags.
            "-io/tmp/x",
            "-qo/tmp/x",
            "-xiP/tmp",
            "-a/tmp/urls.txt",
            "-exec 'echo hi'",
            "-output /tmp/x",
            "-Uq",
            // Positional links, paths, terminators, and placeholders.
            "https://example.com/video",
            "file:///tmp/video.mp4",
            "/tmp/video.mp4",
            "-- --exec 'echo hi'",
            "--",
            "-",
            "{url}",
            "--format best https://example.com/video",
            // Flags do not take values, and value options need one.
            "--quiet=true",
            "--ignore-errors=1",
            "--format",
            "--format=",
            "-f",
            "--retries",
            // Unknown options of any shape.
            "--frobnicate",
            "--frobnicate=1",
            "-z",
            "-iz",
        )
        rejected.forEach { assertRejected(it) }
        // The placeholder is only a placeholder, never an option value.
        assertRejected("--format {url}", allowUrlPlaceholder = true)
        assertRejected("{url} --exec 'echo hi'", allowUrlPlaceholder = true)
    }

    @Test
    fun rejectsValuesOutsideTheirSchema() {
        val rejected = listOf(
            "--retries infinite",
            "--retries -1",
            "--retries 101",
            "--retries 1.5",
            "--retries abc",
            "--concurrent-fragments 0",
            "--concurrent-fragments 64",
            "--socket-timeout 0",
            "--socket-timeout 9999",
            "--limit-rate fast",
            "--limit-rate 10XB",
            "--max-filesize -5M",
            "--audio-format exe",
            "--merge-output-format exe",
            "--convert-subs exe",
            "--fixup sometimes",
            "--preset-alias exe",
            "--date 20261340",
            "--date yesterday-ish",
            "--playlist-items first",
            "--playlist-items 1;rm",
            "--sub-langs 'en;rm'",
            "--sponsorblock-mark everything",
            "--sponsorblock-api http://example.com/api",
            "--sponsorblock-api file:///tmp/api",
            "--proxy file:///tmp/proxy",
            "--proxy 'socks5://127.0.0.1:1080 --exec x'",
            "--referer file:///tmp/page",
            "--add-header 'NoColonHere'",
            "--impersonate '/tmp/chrome'",
            "--xff 'ID;rm'",
            "--source-address example.com",
            "--extractor-args 'youtube:player_client=/tmp/x'",
            "--extractor-args 'youtube:skip=hls;bad key=rm'",
            "--extractor-args 'player_client=default'",
            "--retry-sleep 'linear=1;rm'",
            "--sleep-interval -5",
            "--sleep-interval 99999",
            "--wait-for-video soon",
            "--trim-filenames 9999",
            "--age-limit 101",
            "--replace-in-metadata 'Title' 'a' 'b'",
            "--replace-in-metadata title 'a'",
            "--parse-metadata no-colon-here",
        )
        rejected.forEach { assertRejected(it) }
    }

    @Test
    fun acceptsCommonSupportedOptionsInEveryForm() {
        val accepted = listOf(
            "",
            "--no-mtime --write-comments",
            "--format best",
            "--format=best",
            "-f best",
            "-fbest",
            "-f=best",
            "-f 'bv*[height<=720]+ba/b'",
            "--format-sort 'res:720,fps,codec:avc'",
            "-S res,fps",
            "-x --audio-format mp3 --audio-quality 0",
            "-xk",
            "-ixkq4",
            "-t mp3",
            "--preset-alias=mp4",
            "--merge-output-format mkv --remux-video mp4",
            "--write-subs --write-auto-subs --sub-langs 'en.*,id,-live_chat' --sub-format srt/best",
            "--embed-subs --embed-metadata --embed-thumbnail --embed-chapters",
            "--no-embed-metadata --convert-thumbnails jpg --convert-subs srt",
            "--write-thumbnail --write-description --write-info-json --clean-info-json",
            "--sponsorblock-remove sponsor,intro --sponsorblock-mark all,-filler",
            "--sponsorblock-api https://sponsor.ajay.app",
            "--download-sections '*10:00-20:00' --force-keyframes-at-cuts",
            "--remove-chapters 'intro|outro'",
            "--split-chapters",
            "--playlist-items 1:3,7,-5::2 --playlist-reverse",
            "--max-downloads 10 --dateafter today-2weeks --datebefore 20261231",
            "--match-title 'hello world' --reject-title trailer",
            "--match-filters 'duration > 60 & !is_live'",
            "--min-views 1000 --max-views 1000000 --age-limit 18",
            "--limit-rate 2M -r 500K --throttled-rate 100K",
            "--retries 20 -R 5 --fragment-retries 20 --extractor-retries 3",
            "--retry-sleep 'exp=1:20' --retry-sleep http:5",
            "--sleep-requests 1 --sleep-interval 5-10 --max-sleep-interval 30",
            "--socket-timeout 60 --concurrent-fragments 8 -N 4",
            "--proxy socks5://127.0.0.1:1080",
            "--proxy=",
            "--force-ipv4 -6 --geo-bypass --xff ID",
            "--user-agent 'Mozilla/5.0' --referer https://example.com/watch",
            "--add-header 'Accept-Language: en-US'",
            "--impersonate chrome-110:windows-10",
            "--extractor-args youtube:player_client=default",
            "--extractor-args 'youtube:player_client=android,web;skip=hls'",
            "--continue --no-overwrites -w -c --restrict-filenames --windows-filenames",
            "--trim-filenames 100 --min-filesize 1M --max-filesize 500M",
            "--quiet --no-warnings --ignore-errors --no-abort-on-error",
            "--live-from-start --wait-for-video 60-300",
            "--parse-metadata '%(title)s:%(meta_title)s'",
            "--replace-in-metadata title,uploader '\\s+' ' '",
            "--buffer-size 64K --http-chunk-size 10M --resize-buffer",
            "--hls-use-mpegts --prefer-free-formats --check-formats --fixup force",
            "--mark-watched --no-netrc --break-on-existing",
        )
        accepted.forEach { assertAccepted(it) }
        assertAccepted("-f bv*+ba/b {url}", allowUrlPlaceholder = true)
        assertAccepted("{url} --no-mtime", allowUrlPlaceholder = true)
    }

    @Test
    fun validatesTypedOptionFieldsThatReachTheCommandLine() {
        assertNull(Arguments.validateOptions(DownloadOptions()))
        assertNull(
            Arguments.validateOptions(
                DownloadOptions(
                    customArguments = "--no-mtime",
                    customCommand = "-f best {url}",
                    extractorArguments = "youtube:player_client=default",
                    jsRuntime = "deno",
                    filenameTemplate = "%(uploader)s/%(title)s.%(ext)s",
                    poToken = "abcDEF123-_+/=",
                ),
            ),
        )
        val rejected = listOf(
            DownloadOptions(customArguments = "-o/tmp/x"),
            DownloadOptions(customCommand = "--exec 'echo hi' {url}"),
            DownloadOptions(customCommand = "https://example.com/video"),
            DownloadOptions(extractorArguments = "youtube:player_client=/tmp/x"),
            DownloadOptions(jsRuntime = "node:/tmp/node"),
            DownloadOptions(jsRuntime = "/tmp/node"),
            DownloadOptions(jsRuntime = "python"),
            DownloadOptions(filenameTemplate = "../%(title)s.%(ext)s"),
            DownloadOptions(filenameTemplate = "%(uploader)s/../../%(title)s.%(ext)s"),
            DownloadOptions(filenameTemplate = "/tmp/%(title)s.%(ext)s"),
            DownloadOptions(filenameTemplate = "..\\%(title)s.%(ext)s"),
            DownloadOptions(poToken = "token;player_client=android"),
            DownloadOptions(poToken = "token with spaces"),
            DownloadOptions(aria2cConnections = 0),
            DownloadOptions(aria2cConnections = 17),
            DownloadOptions(concurrentFragments = 0),
            DownloadOptions(socketTimeoutSeconds = 0),
            DownloadOptions(retries = 101),
            DownloadOptions(sleepIntervalSeconds = 10, maxSleepIntervalSeconds = 5),
            DownloadOptions(minViews = 100, maxViews = 50),
            DownloadOptions(ageLimit = 100),
        )
        rejected.forEach { options ->
            assertNotNull("Expected rejection: $options", Arguments.validateFormOptions(options))
        }
    }

    @Test
    fun commandBuilderRejectsBypassFormsForStoredOptions() {
        val context = CommandContext(outputTemplate = "/tmp/cassandra/%(title)s.%(ext)s")
        val bypasses = listOf(
            DownloadOptions(customArguments = "-o/tmp/%(title)s.%(ext)s"),
            DownloadOptions(customArguments = "--exec-before-download='echo hi'"),
            DownloadOptions(customArguments = "--cookies /tmp/cookies.txt"),
            DownloadOptions(customArguments = "--postprocessor-args 'ffmpeg:-i /tmp/x'"),
            DownloadOptions(
                mode = DownloadMode.CUSTOM,
                customCommand = "-P/tmp -f best {url}",
            ),
            DownloadOptions(
                mode = DownloadMode.CUSTOM,
                customCommand = "--config-locations=/tmp/yt-dlp.conf {url}",
            ),
            DownloadOptions(jsRuntime = "node:/tmp/node"),
            DownloadOptions(extractorArguments = "youtube:player_client=/tmp/x"),
        )
        bypasses.forEach { options ->
            try {
                CommandBuilder.downloadArguments(
                    DownloadSpec(url = "https://example.com/video", options = options),
                    context,
                )
                fail("Expected rejection: $options")
            } catch (error: IllegalArgumentException) {
                assertTrue(error.message.orEmpty().isNotBlank())
            }
        }
        val accepted = CommandBuilder.downloadArguments(
            DownloadSpec(
                url = "https://example.com/video",
                options = DownloadOptions(customArguments = "--no-mtime -f best"),
            ),
            context,
        )
        assertTrue(accepted.containsAll(listOf("--no-mtime", "-f", "best")))
    }
}
