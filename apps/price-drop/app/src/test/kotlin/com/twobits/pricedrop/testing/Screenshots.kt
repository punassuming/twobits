package com.twobits.pricedrop.testing

import android.app.Activity
import android.graphics.Bitmap
import androidx.core.view.drawToBitmap
import androidx.test.core.app.ActivityScenario
import java.io.File

/**
 * Writes a PNG of the activity's window to build/outputs/screenshots/<name>.png. Robolectric
 * renders with its native graphics mode (set in build.gradle.kts), so these are real
 * pixels, kept as review artifacts rather than compared against golden images.
 */
fun <A : Activity> ActivityScenario<A>.saveScreenshot(name: String) {
    val dir = File(System.getProperty("twobits.screenshotDir") ?: "build/outputs/screenshots")
    dir.mkdirs()
    onActivity { activity ->
        val root = activity.window.decorView.rootView
        val bitmap = root.drawToBitmap()
        File(dir, "$name.png").outputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
    }
}
