package com.wyzro.cassandra.automation

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.wyzro.cassandra.CassandraApplication
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.feature.EnqueueDownloads
import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Opt-in automation intents for other apps (Tasker and similar).
 *
 * The surface is deliberately tiny: one broadcast action, a user token,
 * and four commands. There is no way to pass custom arguments, cookies,
 * or settings changes; any extra beyond the allowlist rejects the whole
 * intent. Automation is off until the user enables it in Settings.
 */
object AutomationContract {
    const val ACTION = "com.wyzro.cassandra.action.AUTOMATION"
    const val EXTRA_TOKEN = "token"
    const val EXTRA_COMMAND = "command"
    const val EXTRA_URL = "url"

    val allowedExtras: Set<String> = setOf(EXTRA_TOKEN, EXTRA_COMMAND, EXTRA_URL)
}

enum class AutomationCommand(val wireName: String) {
    ENQUEUE_URL("enqueue_url"),
    PAUSE_ALL("pause_all"),
    RESUME_ALL("resume_all"),
    CANCEL_ALL("cancel_all"),
    ;

    companion object {
        fun parse(value: String?): AutomationCommand? =
            entries.firstOrNull { it.wireName == value }
    }
}

data class AutomationRequest(
    val command: AutomationCommand,
    val url: String? = null,
)

enum class AutomationRejection {
    WRONG_ACTION,
    DISABLED,
    BAD_TOKEN,
    UNKNOWN_COMMAND,
    UNEXPECTED_EXTRA,
    INVALID_URL,
}

sealed interface AutomationDecision {
    data class Accepted(val request: AutomationRequest) : AutomationDecision
    data class Rejected(val reason: AutomationRejection) : AutomationDecision
}

object AutomationAuth {
    private const val MAX_URL_LENGTH = 2048
    private const val MIN_TOKEN_LENGTH = 32

    fun generateToken(random: SecureRandom = SecureRandom()): String {
        val bytes = ByteArray(32)
        random.nextBytes(bytes)
        return encodeBase64Url(bytes)
    }

    /** Base64url without padding; java.util.Base64 needs API 26. */
    private fun encodeBase64Url(bytes: ByteArray): String {
        val alphabet =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
        val out = StringBuilder((bytes.size * 4 + 2) / 3)
        var index = 0
        while (index + 3 <= bytes.size) {
            val value = (bytes[index].toInt() and 0xFF shl 16) or
                (bytes[index + 1].toInt() and 0xFF shl 8) or
                (bytes[index + 2].toInt() and 0xFF)
            out.append(alphabet[value shr 18 and 0x3F])
            out.append(alphabet[value shr 12 and 0x3F])
            out.append(alphabet[value shr 6 and 0x3F])
            out.append(alphabet[value and 0x3F])
            index += 3
        }
        when (bytes.size - index) {
            1 -> {
                val value = bytes[index].toInt() and 0xFF shl 16
                out.append(alphabet[value shr 18 and 0x3F])
                out.append(alphabet[value shr 12 and 0x3F])
            }
            2 -> {
                val value = (bytes[index].toInt() and 0xFF shl 16) or
                    (bytes[index + 1].toInt() and 0xFF shl 8)
                out.append(alphabet[value shr 18 and 0x3F])
                out.append(alphabet[value shr 12 and 0x3F])
                out.append(alphabet[value shr 6 and 0x3F])
            }
        }
        return out.toString()
    }

    /**
     * Validates one automation intent against the stored settings.
     * Every check must pass; the token comparison is constant-time and
     * runs even when the command is unknown, so responses do not leak
     * which part failed through timing.
     */
    fun evaluate(
        enabled: Boolean,
        storedToken: String,
        action: String?,
        providedToken: String?,
        command: String?,
        url: String?,
        extraKeys: Set<String>,
        hasData: Boolean = false,
    ): AutomationDecision {
        if (action != AutomationContract.ACTION || hasData) {
            return AutomationDecision.Rejected(AutomationRejection.WRONG_ACTION)
        }
        if (!extraKeys.all { it in AutomationContract.allowedExtras }) {
            return AutomationDecision.Rejected(
                AutomationRejection.UNEXPECTED_EXTRA,
            )
        }
        val tokenOk = storedToken.length >= MIN_TOKEN_LENGTH &&
            providedToken != null &&
            MessageDigest.isEqual(
                storedToken.toByteArray(Charsets.UTF_8),
                providedToken.toByteArray(Charsets.UTF_8),
            )
        if (!enabled) {
            return AutomationDecision.Rejected(AutomationRejection.DISABLED)
        }
        if (!tokenOk) {
            return AutomationDecision.Rejected(AutomationRejection.BAD_TOKEN)
        }
        val parsed = AutomationCommand.parse(command)
            ?: return AutomationDecision.Rejected(
                AutomationRejection.UNKNOWN_COMMAND,
            )
        return when (parsed) {
            AutomationCommand.ENQUEUE_URL -> {
                val validUrl = url?.trim()?.takeIf { isValidAutomationUrl(it) }
                    ?: return AutomationDecision.Rejected(
                        AutomationRejection.INVALID_URL,
                    )
                AutomationDecision.Accepted(
                    AutomationRequest(parsed, validUrl),
                )
            }
            else -> {
                // Queue-wide commands take no URL; a stray one means the
                // sender is not speaking this contract.
                if (!url.isNullOrBlank()) {
                    AutomationDecision.Rejected(AutomationRejection.INVALID_URL)
                } else {
                    AutomationDecision.Accepted(AutomationRequest(parsed))
                }
            }
        }
    }

    /** Only plain http(s) media URLs; no credentials, search, or flags. */
    fun isValidAutomationUrl(value: String): Boolean {
        if (value.isBlank() || value.length > MAX_URL_LENGTH) return false
        if (value.any { it.isWhitespace() || it.isISOControl() }) return false
        val uri = runCatching { URI(value) }.getOrNull() ?: return false
        if (!uri.scheme.equals("http", true) &&
            !uri.scheme.equals("https", true)
        ) {
            return false
        }
        if (uri.host.isNullOrBlank() || uri.userInfo != null) return false
        if (uri.port != -1 && uri.port !in 1..65535) return false
        return true
    }
}

/** Sliding-window limiter shared by every automation attempt. */
class AutomationRateLimiter(
    private val maxAttempts: Int = 10,
    private val windowMillis: Long = 60_000,
) {
    private val attempts = ArrayDeque<Long>()

    @Synchronized
    fun tryAcquire(nowMillis: Long): Boolean {
        while (attempts.isNotEmpty() &&
            nowMillis - attempts.first() >= windowMillis
        ) {
            attempts.removeFirst()
        }
        if (attempts.size >= maxAttempts) return false
        attempts.addLast(nowMillis)
        return true
    }
}

/** Queue actions an accepted automation request can trigger. */
internal interface AutomationActions {
    fun enqueue(specs: List<DownloadSpec>, wifiOnly: Boolean?)
    fun pauseAll()
    fun resumeAll()
    fun cancelAll()
}

/**
 * Validates one automation intent and, when accepted, dispatches it to
 * [actions]. Returns true only when a command was dispatched; rejected
 * intents have no effect.
 */
internal fun handleAutomationIntent(
    settings: AppSettings,
    action: String?,
    providedToken: String?,
    command: String?,
    url: String?,
    extraKeys: Set<String>,
    hasData: Boolean,
    actions: AutomationActions,
): Boolean {
    val decision = AutomationAuth.evaluate(
        enabled = settings.automationEnabled,
        storedToken = settings.automationToken,
        action = action,
        providedToken = providedToken,
        command = command,
        url = url,
        extraKeys = extraKeys,
        hasData = hasData,
    )
    val request = (decision as? AutomationDecision.Accepted)?.request
        ?: return false
    when (request.command) {
        AutomationCommand.ENQUEUE_URL -> {
            val enqueueUrl = request.url ?: return false
            val plan = EnqueueDownloads.planUrls(
                settings = settings,
                urls = listOf(enqueueUrl),
                options = settings.defaultOptions,
                meteredNetwork = false,
            )
            actions.enqueue(plan.specs, wifiOnly = plan.wifiOnly)
        }
        AutomationCommand.PAUSE_ALL -> actions.pauseAll()
        AutomationCommand.RESUME_ALL -> actions.resumeAll()
        AutomationCommand.CANCEL_ALL -> actions.cancelAll()
    }
    return true
}

/**
 * Exported receiver for [AutomationContract.ACTION]. Rejected intents
 * are dropped silently; nothing about the token or settings is echoed
 * back to the sender.
 */
class AutomationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!rateLimiter.tryAcquire(System.currentTimeMillis())) return
        val pending = goAsync()
        val app = context.applicationContext as? CassandraApplication
        if (app == null) {
            pending.finish()
            return
        }
        val extraKeys = intent.extras?.keySet()?.toSet().orEmpty()
        scope.launch {
            try {
                val settings = app.container.settingsStore.current()
                val manager = app.container.downloadManager
                handleAutomationIntent(
                    settings = settings,
                    action = intent.action,
                    providedToken = intent.getStringExtra(
                        AutomationContract.EXTRA_TOKEN,
                    ),
                    command = intent.getStringExtra(
                        AutomationContract.EXTRA_COMMAND,
                    ),
                    url = intent.getStringExtra(AutomationContract.EXTRA_URL),
                    extraKeys = extraKeys,
                    hasData = intent.data != null,
                    actions = object : AutomationActions {
                        override fun enqueue(
                            specs: List<DownloadSpec>,
                            wifiOnly: Boolean?,
                        ) = manager.enqueue(specs, wifiOnly = wifiOnly)

                        override fun pauseAll() = manager.pauseAll()
                        override fun resumeAll() = manager.resumeAll()
                        override fun cancelAll() = manager.cancelAll()
                    },
                )
            } catch (_: Exception) {
                // Automation failures stay silent to the sender and never
                // surface token or settings detail.
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val rateLimiter = AutomationRateLimiter()
    }
}
