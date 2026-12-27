package com.wyzro.cassandra.ui

import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext

/** Pure decision so motion behavior stays testable. */
fun effectiveReduceMotion(userSetting: Boolean, animatorDurationScale: Float): Boolean =
    userSetting || animatorDurationScale == 0f

/**
 * The in-app setting and the system animator scale both count:
 * either one asking for no motion turns custom animation off.
 */
@Composable
fun rememberEffectiveReduceMotion(userSetting: Boolean): Boolean {
    val context = LocalContext.current
    val animatorScale = remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            )
        }.getOrDefault(1f)
    }
    return effectiveReduceMotion(userSetting, animatorScale)
}

/** Effective reduced-motion for the whole tree, provided once. */
val LocalReduceMotion = staticCompositionLocalOf { false }

/**
 * Back handling that participates in the system predictive-back
 * gesture: the action runs only when the gesture completes, and a
 * cancelled gesture leaves the page untouched.
 */
@androidx.compose.runtime.Composable
fun PredictiveBack(enabled: Boolean = true, onBack: () -> Unit) {
    androidx.activity.compose.PredictiveBackHandler(enabled = enabled) { progress ->
        try {
            progress.collect { }
            onBack()
        } catch (_: kotlinx.coroutines.CancellationException) {
            // Gesture cancelled; stay on the page.
        }
    }
}
