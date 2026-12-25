package com.wyzro.cassandra.core.util

object Redaction {
    private val patterns = listOf(
        Regex(
            """(?i)(cookie|set-cookie|authorization|proxy-authorization|x-api-key|api-key|x-auth-token)\s*[:=]\s*[^\r\n]+""",
        ) to "$1: [redacted]",
        Regex("""(?i)(--cookies(?:=|\s+))\S+""") to "$1[redacted]",
        Regex("""(?i)(--proxy(?:=|\s+))\S+""") to "$1[redacted]",
        Regex("""(?i)(--(?:add-header|header)(?:=|\s+))\S+""") to "$1[redacted]",
        Regex("""(?i)(--extractor-(?:args|arguments)(?:=|\s+))\S+""") to "$1[redacted]",
        Regex("""(?i)(--[\w-]*password(?:=|\s+))\S+""") to "$1[redacted]",
        Regex("""(?i)(--(?:username|ap-username|netrc-cmd|referer)(?:=|\s+))\S+""") to "$1[redacted]",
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
