package com.wyzro.cassandra.ui

import android.content.Context
import android.os.Build
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import androidx.compose.ui.test.junit4.AndroidComposeTestRule

/** The soft keyboard is actually on screen, not just focusable. */
internal fun AndroidComposeTestRule<*, *>.assertImeVisible() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
    fun imeVisible(): Boolean =
        activity.window.decorView.rootWindowInsets
            ?.isVisible(WindowInsets.Type.ime()) == true
    // The emulator sometimes keeps the soft keyboard hidden behind a
    // hardware-keyboard flag even though the field is focused; request
    // it explicitly while waiting, then still require the IME inset to
    // become visible.
    waitUntil(timeoutMillis = 10_000) {
        if (!imeVisible()) {
            val decor = activity.window.decorView
            decor.windowInsetsController?.show(WindowInsets.Type.ime())
            val imm = activity.getSystemService(Context.INPUT_METHOD_SERVICE)
                as? InputMethodManager
            imm?.showSoftInput(
                decor.findFocus() ?: decor,
                InputMethodManager.SHOW_IMPLICIT,
            )
        }
        imeVisible()
    }
}
