package com.wyzro.cassandra.feature

import com.wyzro.cassandra.core.model.MediaMetadata
import com.wyzro.cassandra.core.model.PlaylistEntry
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.core.util.SearchSource

/**
 * One real stage of a running probe, shown as a single ticker line.
 * [primary] and [secondary] carry only bounded, sanitized tokens such
 * as an extractor name, a host, a count, or a cookie profile label;
 * raw process output, URLs with query strings, and secret values
 * never reach this model.
 */
data class ProbeActivity(
    val kind: ProbeActivityKind,
    val primary: String = "",
    val secondary: String = "",
)

enum class ProbeActivityKind {
    ENGINE,
    RESOLVING,
    EXTRACTOR,
    WEBPAGE,
    METADATA,
    PLAYER,
    FORMATS,
    SUBTITLES,
    CHAPTERS,
    THUMBNAIL,
    PLAYLIST,
    SEARCH,
    CHALLENGE,
    CHALLENGE_RESOLVED,
    CAPTCHA,
    CAPTCHA_RESOLVED,
    COOKIE_PROFILE,
    COOKIE_NONE,
    COOKIE_VALID,
    COOKIE_REJECTED,
    PO_TOKEN,
    RATE_LIMIT,
    LOGIN_GATE,
    AGE_GATE,
    RETRY,
}

sealed interface SearchState {
    data object Idle : SearchState
    data class Searching(
        val source: SearchSource,
        val query: String,
        val activity: List<ProbeActivity> = emptyList(),
    ) : SearchState
    data class Results(
        val source: SearchSource,
        val query: String,
        val entries: List<PlaylistEntry>,
    ) : SearchState
    data class Failed(
        val source: SearchSource,
        val query: String,
        val message: String,
        val cookieFailureAction: CookieFailureAction? = null,
    ) : SearchState
}

data class QueuedEvent(
    val taskIds: List<String>,
    val count: Int,
    val changeUrl: String?,
    val restoreInput: String,
    /**
     * False when the preview this enqueue started from was dismissed
     * or replaced while queueing, so the caller must not navigate
     * away from whatever the user moved on to.
     */
    val previewStillOpen: Boolean = true,
)

enum class CookieFailureAction {
    ADD_PROFILE,
    TEST_OR_REFRESH_PROFILE,
}

sealed interface ProbeState {
    data object Idle : ProbeState
    data class Analyzing(
        val url: String,
        val previewEntry: PlaylistEntry? = null,
        val activity: List<ProbeActivity> = emptyList(),
    ) : ProbeState
    data class Ready(val url: String, val metadata: MediaMetadata) : ProbeState
    data class Failed(
        val url: String,
        val message: String,
        val technicalDetail: String = "",
        val previewEntry: PlaylistEntry? = null,
        val cookieFailureAction: CookieFailureAction? = null,
    ) : ProbeState
}

sealed interface SettingsState {
    data object Loading : SettingsState
    data class Loaded(val settings: AppSettings) : SettingsState
}
