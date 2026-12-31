package com.wyzro.cassandra.feature.cookies

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import androidx.webkit.CookieManagerCompat
import androidx.webkit.WebViewFeature
import com.wyzro.cassandra.core.model.CookieRecord
import com.wyzro.cassandra.core.util.Urls
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * WebView cookie capture and parsing, outside the UI layer so the
 * parsing rules are unit-testable. Captured records are credentials:
 * callers hand them straight to the cookie repository and never log
 * or persist them elsewhere.
 */
object CookieCapture {
    fun capture(
        siteKey: String,
        startUrl: String,
        currentUrl: String,
    ): List<CookieRecord> {
        val cookieManager = CookieManager.getInstance()
        cookieManager.flush()
        // Query the canonical site and its alias origins, so cookies
        // set on either name are captured for the same profile.
        val urls = (
            listOf(currentUrl, startUrl) + siteOrigins(siteKey)
            ).filter { it.startsWith("https://", ignoreCase = true) }.distinct()
        val records = mutableListOf<CookieRecord>()

        if (WebViewFeature.isFeatureSupported(WebViewFeature.GET_COOKIE_INFO)) {
            urls.forEach { url ->
                runCatching { CookieManagerCompat.getCookieInfo(cookieManager, url) }
                    .getOrDefault(emptyList())
                    .forEach { setCookie ->
                        parseSetCookie(setCookie, url)?.let(records::add)
                    }
            }
        }

        if (records.isEmpty()) {
            urls.forEach { url ->
                val host = Urls.host(url)
                cookieManager.getCookie(url)
                    ?.split(';')
                    ?.map { it.trim() }
                    ?.filter { it.contains('=') }
                    ?.forEach { pair ->
                        val name = pair.substringBefore('=').trim()
                        val value = pair.substringAfter('=', "")
                        if (name.isNotBlank() && host.isNotBlank()) {
                            records += CookieRecord(
                                domain = host,
                                includeSubdomains = false,
                                path = "/",
                                secure = true,
                                expiresAtSeconds = 0,
                                name = name,
                                value = value,
                                httpOnly = false,
                            )
                        }
                    }
            }
        }

        return records
            .filter { record -> Urls.sameSite(record.domain, siteKey) }
            .distinctBy { listOf(it.domain.lowercase(), it.path, it.name) }
            .sortedWith(compareBy<CookieRecord> { it.domain }.thenBy { it.name })
    }

    fun parseSetCookie(
        setCookie: String,
        requestUrl: String,
        nowSeconds: Long = System.currentTimeMillis() / 1000,
    ): CookieRecord? {
        val parts = setCookie.split(';').map { it.trim() }.filter { it.isNotBlank() }
        val first = parts.firstOrNull() ?: return null
        val name = first.substringBefore('=', "").trim()
        if (name.isBlank() || !first.contains('=')) return null
        val value = first.substringAfter('=', "")
        val attributes = parts.drop(1).associate { part ->
            val key = part.substringBefore('=', part).trim().lowercase()
            val attributeValue = if (part.contains('=')) {
                part.substringAfter('=', "").trim()
            } else {
                ""
            }
            key to attributeValue
        }
        val requestHost = Urls.host(requestUrl)
        val domainAttribute = attributes["domain"]?.trim()?.lowercase().orEmpty()
        val domain = domainAttribute.ifBlank { requestHost }
        if (domain.isBlank()) return null
        val maxAge = attributes["max-age"]?.toLongOrNull()
        val expires = when {
            maxAge != null && maxAge > 0 -> nowSeconds + maxAge
            maxAge != null && maxAge <= 0 -> 1
            else -> parseCookieExpiry(attributes["expires"].orEmpty())
        }
        return CookieRecord(
            domain = domain,
            includeSubdomains = domain.startsWith(".") || domainAttribute.isNotBlank(),
            path = attributes["path"]?.ifBlank { "/" } ?: "/",
            secure = attributes.containsKey("secure") ||
                requestUrl.startsWith("https://", ignoreCase = true),
            expiresAtSeconds = expires,
            name = name,
            value = value,
            httpOnly = attributes.containsKey("httponly"),
        )
    }

    fun parseCookieExpiry(value: String): Long {
        if (value.isBlank()) return 0
        val patterns = listOf(
            "EEE, dd MMM yyyy HH:mm:ss zzz",
            "EEE, dd-MMM-yyyy HH:mm:ss zzz",
            "EEE, dd MMM yyyy HH:mm:ss 'GMT'",
            "EEE, dd-MMM-yyyy HH:mm:ss 'GMT'",
        )
        patterns.forEach { pattern ->
            runCatching {
                val parser = SimpleDateFormat(pattern, Locale.US).apply {
                    isLenient = false
                    timeZone = TimeZone.getTimeZone("GMT")
                }
                return parser.parse(value)?.time?.div(1000) ?: 0
            }
        }
        return 0
    }

    /**
     * Sites whose login commonly completes through a separate auth
     * domain (for example YouTube through accounts.google.com) need
     * third-party cookies during sign-in. Everywhere else they stay
     * off, so an ordinary login page cannot set cross-site cookies.
     */
    fun needsThirdPartyCookies(siteKey: String, startUrl: String): Boolean {
        val site = Urls.siteKey(
            siteKey.ifBlank { startUrl }.let {
                if (it.contains("://")) it else "https://$it"
            },
        )
        return site in THIRD_PARTY_COOKIE_SITES
    }

    /**
     * Origins that belong to one login site, for capture and per-site
     * clearing: the canonical site, its alias hosts, and any given
     * address on the same site. Other sites are never included.
     */
    fun siteOrigins(siteKey: String, vararg urls: String): List<String> {
        val hosts = linkedSetOf<String>()
        val site = siteKey.trim().removePrefix(".").lowercase()
        if (site.isNotBlank()) {
            val canonical = Urls.siteKey("https://$site")
            (listOf(canonical) + Urls.legacySiteKeys(canonical))
                .filter { it.isNotBlank() }
                .forEach { host ->
                    hosts += host
                    hosts += "www.$host"
                }
        }
        urls.forEach { url ->
            val host = Urls.host(url).lowercase()
            if (host.isNotBlank() &&
                (site.isBlank() || Urls.sameSite(host, site))
            ) {
                hosts += host
            }
        }
        return hosts.map { "https://$it" }
    }

    /** Expired Set-Cookie values that delete every cookie in [header]. */
    fun expiredCookieHeaders(header: String?, host: String): List<String> {
        val names = header.orEmpty().split(';')
            .map { it.substringBefore('=').trim() }
            .filter { it.isNotBlank() }
            .distinct()
        return names.flatMap { name ->
            listOf(
                "$name=; Expires=$EXPIRED; Path=/",
                "$name=; Expires=$EXPIRED; Path=/; Domain=$host",
                "$name=; Expires=$EXPIRED; Path=/; Domain=.$host",
            )
        }
    }

    /**
     * Clears one site's login data without touching other sites.
     * CookieManager has no per-origin delete API, so cookies visible
     * for the site's origins are expired individually (host-only and
     * domain variants) and WebStorage is deleted per origin. Cookies
     * a site set only on unrelated auth subdomains cannot be
     * enumerated through the platform API; the explicit
     * [clearAllWebViewData] action covers those.
     */
    fun clearSiteData(siteKey: String, vararg urls: String) {
        val cookieManager = CookieManager.getInstance()
        siteOrigins(siteKey, *urls).forEach { origin ->
            val host = Urls.host(origin)
            expiredCookieHeaders(cookieManager.getCookie(origin), host)
                .forEach { header -> cookieManager.setCookie(origin, header) }
            WebStorage.getInstance().deleteOrigin(origin)
        }
        cookieManager.flush()
    }

    /** Explicit user action: clears every site's login browser data. */
    fun clearAllWebViewData(context: Context) {
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
        WebStorage.getInstance().deleteAllData()
        runCatching {
            WebView(context).apply {
                clearCache(true)
                clearHistory()
                clearFormData()
                destroy()
            }
        }
    }

    private const val EXPIRED = "Thu, 01 Jan 1970 00:00:00 GMT"

    private val THIRD_PARTY_COOKIE_SITES = setOf(
        "youtube.com",
        "google.com",
        "facebook.com",
        "instagram.com",
        "x.com",
        "tiktok.com",
    )
}
