package com.wyzro.cassandra.ui.theme

import androidx.compose.ui.graphics.Color

/** Parses "#RRGGBB" or "RRGGBB" (alpha forced opaque); null if invalid. */
internal fun parseHexColor(text: String): Long? {
    val hex = text.trim().removePrefix("#")
    if (hex.length != 6 ||
        hex.any { it !in '0'..'9' && it !in 'a'..'f' && it !in 'A'..'F' }
    ) {
        return null
    }
    return 0xFF000000L or hex.toLong(16)
}

/**
 * True when a hex draft can never become a color by typing more:
 * it holds a non-hex character or more than six digits. A short
 * all-hex draft is still being typed, so it is not an error yet.
 */
internal fun isHexColorDraftInvalid(text: String): Boolean {
    val hex = text.trim().removePrefix("#")
    return hex.length > 6 ||
        hex.any { it !in '0'..'9' && it !in 'a'..'f' && it !in 'A'..'F' }
}

internal fun formatHexColor(argb: Long): String =
    "#%06X".format(argb and 0xFFFFFFL)

/** Black or white, whichever reads better on [background]. */
internal fun contrastingOnColor(background: Color): Color {
    val luminance = 0.2126f * background.red +
        0.7152f * background.green +
        0.0722f * background.blue
    return if (luminance > 0.55f) Color.Black else Color.White
}
