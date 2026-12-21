package com.wyzro.cassandra.core.util

object Arguments {
    fun tokenize(value: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var quote: Char? = null
        var escaped = false
        var hasToken = false

        value.forEach { character ->
            when {
                escaped -> {
                    current.append(character)
                    escaped = false
                    hasToken = true
                }
                character == '\\' && quote != '\'' -> escaped = true
                quote != null && character == quote -> quote = null
                quote == null && (character == '\'' || character == '"') -> {
                    quote = character
                    hasToken = true
                }
                quote == null && character.isWhitespace() -> {
                    if (hasToken || current.isNotEmpty()) {
                        result += current.toString()
                        current.clear()
                        hasToken = false
                    }
                }
                else -> {
                    current.append(character)
                    hasToken = true
                }
            }
        }
        if (escaped) current.append('\\')
        if (hasToken || current.isNotEmpty()) result += current.toString()
        return result
    }

    fun validateCustomArguments(arguments: List<String>): String? {
        val blocked = setOf(
            "--exec",
            "--exec-before-download",
            "--config-location",
            "--config-locations",
            "--plugin-dirs",
            "--downloader",
            "--external-downloader",
            "--update",
            "--update-to",
            "--cookies-from-browser",
            "--netrc-location",
            "--client-certificate",
            "--client-certificate-key",
            "--client-certificate-password",
            "--batch-file",
            "--load-info-json",
            "--print-to-file",
            "--write-pages",
            "--dump-pages",
            "--cache-dir",
            "--no-cache-dir",
            "--paths",
            "-P",
            "--output",
            "-o",
            "--ffmpeg-location",
            "--aria2c-location",
            "--js-runtimes",
            "--remote-components",
            "--allow-dynamic-mpd",
        )
        val blockedPrefixes = listOf(
            "--exec=",
            "--config-location=",
            "--plugin-dirs=",
            "--downloader=",
            "--external-downloader=",
            "--update-to=",
            "--cookies-from-browser=",
            "--netrc-location=",
            "--batch-file=",
            "--load-info-json=",
            "--print-to-file=",
            "--cache-dir=",
            "--paths=",
            "--output=",
            "--ffmpeg-location=",
            "--js-runtimes=",
            "--remote-components=",
        )
        arguments.forEach { argument ->
            if (argument in blocked || blockedPrefixes.any { argument.startsWith(it) }) {
                return "Argument is not allowed in Cassandra custom commands: $argument"
            }
            if (argument.startsWith("file://", ignoreCase = true)) {
                return "Local file URLs are not allowed in custom commands."
            }
        }
        return null
    }
}
