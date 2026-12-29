package com.wyzro.cassandra.core.util

/**
 * Title resolution for downloads whose extractor metadata is thin.
 *
 * Social extractors often return no title, a bare host name from a
 * shared link, or only a description, while the finished file name
 * still carries the real media name from the output template. A task
 * with a published file must never stay untitled when any of those
 * sources can name it.
 */
object MediaTitles {
    private val trailingIdSuffix = Regex("""\s*\[[^\]]*]\s*$""")
    private val repeatedWhitespace = Regex("""\s+""")

    /** True when [title] carries no media name for [url]. */
    fun isPlaceholder(title: String, url: String): Boolean {
        val clean = title.trim()
        return clean.isBlank() ||
            clean.equals("Untitled", ignoreCase = true) ||
            clean.equals("Untitled media", ignoreCase = true) ||
            clean == url.trim() ||
            clean.equals(Urls.displayHost(url), ignoreCase = true) ||
            clean.equals(Urls.host(url), ignoreCase = true)
    }

    /**
     * Human title from a published file name: extension and the
     * trailing `[media-id]` template suffix are dropped, underscores
     * become spaces. Blank when nothing readable remains.
     */
    fun fromOutputName(outputName: String): String {
        val base = outputName.substringAfterLast('/').substringAfterLast('\\')
        val withoutExtension = base.substringBeforeLast('.', base)
        val withoutId = withoutExtension
            .replace(trailingIdSuffix, "")
            .trim()
        return withoutId
            .replace('_', ' ')
            .replace(repeatedWhitespace, " ")
            .trim()
            .trim('-', '·', '|')
            .trim()
    }

    /** First readable description line, capped for list display. */
    fun fromDescription(description: String): String =
        description.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.isNotBlank() }
            ?.take(120)
            .orEmpty()

    /**
     * Best available title: the current one when it names the media,
     * otherwise the first usable candidate in order.
     */
    fun resolve(
        currentTitle: String,
        url: String,
        vararg candidates: String,
    ): String {
        if (!isPlaceholder(currentTitle, url)) return currentTitle.trim()
        return candidates.firstOrNull { !isPlaceholder(it, url) }
            ?.trim()
            ?: currentTitle.trim()
    }
}
