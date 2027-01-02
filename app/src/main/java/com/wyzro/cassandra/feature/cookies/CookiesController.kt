package com.wyzro.cassandra.feature.cookies

import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.domain.CookieRepository
import com.wyzro.cassandra.core.domain.PlatformActions
import com.wyzro.cassandra.core.domain.SettingsRepository
import com.wyzro.cassandra.core.model.CookieProfileUi
import com.wyzro.cassandra.core.model.CookieRecord
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.util.Urls
import com.wyzro.cassandra.feature.MessageSink
import com.wyzro.cassandra.feature.launchGuarded
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Cookie profile state and operations, behind [CookieRepository]. */
class CookiesController(
    private val scope: CoroutineScope,
    private val cookies: CookieRepository,
    private val settingsRepository: SettingsRepository,
    private val platform: PlatformActions,
    private val messages: MessageSink,
    private val analyzeUrl: (String, DownloadOptions) -> Unit,
) {
    val cookieProfiles: StateFlow<List<CookieProfileUi>> = cookies.observeProfiles()
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun saveCookieProfile(
        existingId: String?,
        label: String,
        siteKey: String,
        records: List<CookieRecord>,
        captureMode: String,
        isDefaultForSite: Boolean,
        onComplete: (Boolean) -> Unit = {},
    ) {
        scope.launch {
            runCatching {
                cookies.saveProfile(
                    existingId = existingId,
                    label = label,
                    siteKey = siteKey,
                    records = records,
                    captureMode = captureMode,
                    isDefaultForSite = isDefaultForSite,
                )
            }.onSuccess {
                messages.showRes(R.string.ui_cookie_profile_saved)
                onComplete(true)
            }.onFailure { error ->
                if (error is kotlinx.coroutines.CancellationException) throw error
                messages.show(error.message ?: platform.string(R.string.msg_could_not_save_cookie_profile))
                onComplete(false)
            }
        }
    }

    fun importCookies(
        label: String,
        text: String,
        domainFilter: String,
        isDefaultForSite: Boolean,
    ) {
        scope.launch {
            runCatching {
                val preview = cookies.previewImport(text)
                val records = if (domainFilter.isBlank()) {
                    preview.records
                } else {
                    preview.records.filter { record ->
                        Urls.sameSite(record.domain, domainFilter)
                    }
                }
                require(records.isNotEmpty()) {
                    platform.string(R.string.msg_no_cookies_matched)
                }
                val siteKey = Urls.siteKey(
                    "https://${records.first().domain.removePrefix(".")}",
                )
                cookies.saveProfile(
                    existingId = null,
                    label = label.ifBlank { siteKey },
                    siteKey = siteKey,
                    records = records,
                    captureMode = "imported",
                    isDefaultForSite = isDefaultForSite,
                )
            }.onSuccess {
                messages.showRes(R.string.ui_cookie_profile_imported)
            }.onFailure { error ->
                if (error is kotlinx.coroutines.CancellationException) throw error
                messages.show(error.message ?: platform.string(R.string.msg_could_not_import_cookies))
            }
        }
    }

    fun previewImport(text: String) = cookies.previewImport(text)

    suspend fun exportCookies(profileId: String): String = cookies.exportText(profileId)

    fun deleteCookieProfile(profileId: String) {
        scope.launchGuarded(messages) {
            cookies.delete(profileId)
            messages.showRes(R.string.ui_cookie_profile_deleted)
        }
    }

    fun setDefaultCookieProfile(profileId: String, isDefault: Boolean) {
        scope.launchGuarded(messages) { cookies.setDefault(profileId, isDefault) }
    }

    fun testCookieProfile(profileId: String) {
        scope.launchGuarded(messages) {
            val profile = cookies.profile(profileId) ?: return@launchGuarded
            val url = "https://${profile.siteKey}"
            val options = settingsRepository.current().defaultOptions
                .copy(cookieProfileId = profileId)
            analyzeUrl(url, options)
            messages.showRes(R.string.msg_testing_cookie_profile, profile.label, profile.siteKey)
        }
    }

    fun clearCookieProfiles() {
        scope.launchGuarded(messages) {
            cookies.clearAll()
            messages.showRes(R.string.ui_all_cookie_profiles_deleted)
        }
    }
}
