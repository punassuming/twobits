package com.twobits.appkit.app

import android.content.Context
import android.content.Intent
import android.net.Uri

/** The TwoBits apps one app hands things to, by package. */
object TwoBitsApps {
    const val HOARDR = "com.twobits.hoardr"
    const val SHELF_SNAP = "com.shelfsnap.app"
    const val GIVEN = "com.twobits.given"
}

/**
 * Hands photos and a name to another TwoBits app through its share intake (Given's Keep to
 * Hoardr, Hoardr's Sell to Shelf Snap). When the app isn't installed its store page opens instead.
 * Returns true when the app itself opened.
 */
fun sendToApp(
    context: Context,
    packageName: String,
    name: String,
    photos: List<Uri>,
): Boolean {
    val intent =
        Intent(if (photos.size > 1) Intent.ACTION_SEND_MULTIPLE else Intent.ACTION_SEND)
            .setPackage(packageName)
            .setType("image/jpeg")
            .putExtra(Intent.EXTRA_SUBJECT, name)
            .putExtra(Intent.EXTRA_TEXT, name)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    if (photos.size > 1) {
        intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(photos))
    } else {
        photos.firstOrNull()?.let { intent.putExtra(Intent.EXTRA_STREAM, it) }
    }
    if (runCatching { context.startActivity(intent) }.isSuccess) return true
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$packageName"))) }
    return false
}
