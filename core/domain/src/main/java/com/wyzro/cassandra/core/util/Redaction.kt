package com.wyzro.cassandra.core.util

object Redaction {
    // Header, extractor-argument, and passphrase values may contain
    // spaces, so the whole remainder of the line is treated as the
    // secret value for those forms.
    private val patterns = listOf(
        Regex(
            """(?i)(--(?:add-header|header|extractor-args|extractor-arguments)(?:\s*=\s*|\s+))(?:"[^"\r\n]*"|'[^'\r\n]*'|[^\r\n]+)""",
        ) to "$1[redacted]",
        Regex(
            """(?i)(["']?(?:cookie|set-cookie|authorization|proxy-authorization|x-api-key|api-key|x-auth-token)["']?\s*[:=]\s*)[^\r\n]+""",
        ) to "$1[redacted]",
        Regex(
            """(?im)^(\s*[\w-]+\s*:\s*)(?:bearer|basic|token)\s+(?=[A-Za-z0-9._~+/=-]*[0-9._~+/=-])[A-Za-z0-9._~+/=-]{8,}[^\r\n]*""",
        ) to "$1[redacted]",
        Regex(
            """(?i)(--(?:cookies|proxy|username|ap-username|netrc-cmd|referer)(?:\s*=\s*|\s+))(?:"[^"\r\n]*"|'[^'\r\n]*'|\S+)""",
        ) to "$1[redacted]",
        Regex(
            """(?i)(--(?:[\w]+-)*(?:password|passwd|token|secret|api[-_]?key)(?:-[\w]+)*(?:\s*=\s*|\s+))(?:"[^"\r\n]*"|'[^'\r\n]*'|[^\r\n]+)""",
        ) to "$1[redacted]",
        Regex(
            """(?i)(["']?(?:password|passwd|secret)["']?\s*[:=]\s*)(?!["'])[^\r\n;,}\]]+""",
        ) to "$1[redacted]",
        Regex(
            """(?i)(["']?(?:po[\s_-]?token|visitor[\s_-]?data|access[\s_-]?token|auth[\s_-]?token|api[\s_-]?key|client[\s_-]?secret|password|passwd|secret|token)["']?\s*[:=]\s*)(?:"[^"\r\n]*"|'[^'\r\n]*'|[^\s,;}\]]+)""",
        ) to "$1[redacted]",
        Regex(
            """(?i)\b(authorization\s+(?:bearer|basic|token)\s+)\S+""",
        ) to "$1[redacted]",
        Regex(
            """(?i)\b(bearer|basic)\s+(?=[A-Za-z0-9._~+/=-]*[0-9._~+/=-])[A-Za-z0-9._~+/=-]{8,}""",
        ) to "$1 [redacted]",
        Regex("""(?i)(base_url\s*[:=]\s*)\S+""") to "$1[redacted]",
        Regex(
            """(?i)([?&](?:token|access_token|api_key|auth_key|signature|sig|key|auth|password|secret|po_token|visitor_data|expires|expire|ip|id|session|x-amz-signature|x-amz-credential|x-amz-security-token|x-goog-signature)\s*(?:=|%3d)\s*)[^&\s]+""",
        ) to "$1[redacted]",
        Regex(
            """(?i)((?:https?|socks4a?|socks5h?|ftp)://)[^/@\s:]+(?::[^/@\s]+)?@""",
        ) to "$1[redacted]@",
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
