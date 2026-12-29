package com.wyzro.cassandra.ui

import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.edit
import androidx.core.net.toUri

/**
 * Battery-optimization state for background downloads. The foreground
 * service keeps downloads running; exemption from battery optimization
 * stops aggressive OEM power management from killing it mid-download.
 */
object BackgroundActivity {
    private const val PREFS = "background_activity"
    private const val KEY_PROMPT_DISMISSED = "prompt_dismissed"

    fun isAllowed(context: Context): Boolean {
        val power = context.getSystemService(PowerManager::class.java)
            ?: return true
        return power.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun shouldPrompt(allowed: Boolean, dismissed: Boolean): Boolean =
        !allowed && !dismissed

    fun promptDismissed(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_PROMPT_DISMISSED, false)

    fun rememberPromptDismissed(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit { putBoolean(KEY_PROMPT_DISMISSED, true) }
    }

    /** Opens the system request, falling back to battery settings. */
    fun request(context: Context) {
        val request = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            "package:${context.packageName}".toUri(),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val opened = runCatching { context.startActivity(request) }.isSuccess
        if (!opened) {
            val settings = Intent(
                Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS,
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(settings) }
                .onFailure {
                    val details = Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        "package:${context.packageName}".toUri(),
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(details) }
                }
        }
    }
}
