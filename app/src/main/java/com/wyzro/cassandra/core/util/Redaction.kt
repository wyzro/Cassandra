package com.wyzro.cassandra.core.util

object Redaction {
    // Header and extractor-argument values may contain spaces, so the
    // whole remainder of the line is treated as the secret value.
    private val patterns = listOf(
        Regex(
            """(?i)(--(?:add-header|header|extractor-args|extractor-arguments)(?:=|\s+))(?:"[^"\r\n]*"|'[^'\r\n]*'|[^\r\n]+)""",
        ) to "$1[redacted]",
        Regex(
            """(?i)(cookie|set-cookie|authorization|proxy-authorization|x-api-key|api-key|x-auth-token)\s*[:=]\s*[^\r\n]+""",
        ) to "$1: [redacted]",
        Regex(
            """(?im)^(\s*[\w-]+\s*:\s*)(?:bearer|basic|token)\s+[^\r\n]+""",
        ) to "$1[redacted]",
        Regex(
            """(?i)(--(?:cookies|proxy|username|ap-username|netrc-cmd|referer)(?:=|\s+))(?:"[^"\r\n]*"|'[^'\r\n]*'|\S+)""",
        ) to "$1[redacted]",
        Regex(
            """(?i)(--[\w-]*(?:password|token|secret|api[-_]?key)[\w-]*(?:=|\s+))(?:"[^"\r\n]*"|'[^'\r\n]*'|\S+)""",
        ) to "$1[redacted]",
        Regex("""(?i)(po[_-]?token\s*[:=]\s*)[^\s,;]+""") to "$1[redacted]",
        Regex("""(?i)(base_url\s*[:=]\s*)\S+""") to "$1[redacted]",
        Regex("""(?i)(visitor[_-]?data\s*[:=]\s*)[^\s,;]+""") to "$1[redacted]",
        Regex("""(?i)(password\s*[:=]\s*)[^\s,;]+""") to "$1[redacted]",
        Regex(
            """(?i)([?&](?:token|access_token|api_key|signature|sig|key|auth|expires|expire|ip|id)=)[^&\s]+""",
        ) to "$1[redacted]",
        Regex("""(?i)(https?://)[^/@\s:]+:[^/@\s]+@""") to "$1[redacted]@",
    )

    fun redact(value: String): String {
        var result = value
        patterns.forEach { (pattern, replacement) ->
            result = pattern.replace(result, replacement)
        }
        return result
    }

    fun redactLines(lines: Iterable<String>): String = redact(lines.joinToString("\n"))
}
