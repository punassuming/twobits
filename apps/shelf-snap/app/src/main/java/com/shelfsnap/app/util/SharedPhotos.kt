package com.shelfsnap.app.util

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat
import java.io.File

/** Photos another app shared to Shelf Snap, and the name it gave them, if any. */
data class SharedPhotos(
    val uris: List<Uri>,
    val title: String,
)

/**
 * The images in a share (one or many), or null when the intent isn't a share of images. [ownPackage]
 * is Shelf Snap's package: an address served by Shelf Snap itself is refused, because another app
 * could point it at Shelf Snap's own private files (its database, say) to have them copied out.
 */
fun sharedPhotosOf(
    intent: Intent?,
    ownPackage: String,
    ownerOf: (String) -> String? = { null },
): SharedPhotos? {
    if (intent == null || intent.type?.startsWith("image/") != true) return null
    val uris =
        when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> return null
        }
    // Only content the sender grants; a file:// address could point into Shelf Snap's own files.
    val allowed = uris.filter { it.scheme == ContentResolver.SCHEME_CONTENT && !isOwn(it, ownPackage, ownerOf) }.take(MAX_SHARED_PHOTOS)
    if (allowed.isEmpty()) return null
    val title =
        (intent.getStringExtra(Intent.EXTRA_SUBJECT) ?: intent.getStringExtra(Intent.EXTRA_TEXT))
            .orEmpty()
            .lineSequence()
            .firstOrNull()
            .orEmpty()
            .trim()
            .take(MAX_TITLE)
    return SharedPhotos(allowed, title)
}

/**
 * True when [uri] is served by this app. The host is compared, not the authority: an authority can
 * carry a user prefix ("0@com.shelfsnap.app.fileprovider") that the system drops when opening it.
 * [ownerOf] names the app that owns a provider host, when known.
 */
internal fun isOwn(
    uri: Uri,
    ownPackage: String,
    ownerOf: (String) -> String? = { null },
): Boolean {
    val host =
        uri.host?.lowercase() ?: uri.authority
            ?.substringAfterLast('@')
            ?.lowercase()
            .orEmpty()
    val own = ownPackage.lowercase()
    return host == own || host.startsWith("$own.") || ownerOf(host)?.lowercase() == own
}

/** Copies shared photos into Shelf Snap's own pictures folder, skipping any that can't be read or are too big. */
fun copySharedPhotos(
    context: Context,
    uris: List<Uri>,
): List<String> =
    uris.mapNotNull { uri ->
        val file = ImageUtils.createImageFile(context) ?: return@mapNotNull null
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                file.outputStream().use { output ->
                    val buffer = ByteArray(BUFFER)
                    var total = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        check(total <= MAX_PHOTO_BYTES) { "Photo too large" }
                        output.write(buffer, 0, read)
                    }
                }
            } ?: error("No stream")
            file.path
        }.getOrElse {
            File(file.path).delete()
            null
        }
    }

private const val MAX_SHARED_PHOTOS = 12
private const val MAX_TITLE = 120
private const val BUFFER = 64 * 1024
private const val MAX_PHOTO_BYTES = 30L * 1024 * 1024
