package com.twobits.design.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext

/**
 * While the calling screen shows, the keyboard resizes the window instead of panning it, so a
 * screen that pads itself with `imePadding()` keeps its input right above the keyboard. Under the
 * default pan, the window slid up by the keyboard's height and the padding moved the input up a
 * second time, leaving a gap the height of the keyboard (Rich, Dec 27). The window's own mode
 * comes back when the screen leaves, so screens that rely on panning keep it.
 */
@Composable
fun ResizeWindowForKeyboard() {
    val activity = LocalContext.current.findActivity() ?: return
    DisposableEffect(activity) {
        val window = activity.window
        val previous = window.attributes.softInputMode
        val adjustBits = WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST
        window.setSoftInputMode((previous and adjustBits.inv()) or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        onDispose { window.setSoftInputMode(previous) }
    }
}

private tailrec fun Context.findActivity(): Activity? =
    when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
