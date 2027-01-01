package com.twobits.items

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

/**
 * Photo files for the item apps: each photo is copied into the app's own files, upright, so it
 * stays after the camera roll changes, and a smaller JPEG is made for the AI.
 */
class PhotoFiles(
    private val context: Context,
    private val folder: String = "photos",
) {
    private val dir: File get() = File(context.filesDir, folder).apply { mkdirs() }

    /** A new empty file for the camera to write into, shared through the app's FileProvider. */
    fun newCameraFile(): File = File(dir, "photo_${UUID.randomUUID()}.jpg")

    /** The FileProvider authority the apps declare: `<applicationId>.fileprovider`. */
    val authority: String get() = "${context.packageName}.fileprovider"

    /** Copies a picked photo into the app, upright, and returns its file; null when it can't be read. */
    fun import(uri: Uri): File? {
        val bytes = runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull() ?: return null
        val out = newCameraFile()
        val upright = uprightJpeg(bytes, MAX_KEPT_SIDE) ?: return null
        out.writeBytes(upright)
        return out
    }

    /** The photo at [file] as a JPEG for the AI, at most [maxSide] pixels on its long side. */
    fun forAi(
        file: File,
        maxSide: Int = MAX_AI_SIDE,
    ): ByteArray? = runCatching { uprightJpeg(file.readBytes(), maxSide) }.getOrNull()

    fun delete(path: String) {
        val file = File(path)
        if (file.parentFile?.canonicalPath == dir.canonicalPath) file.delete()
    }

    companion object {
        const val MAX_AI_SIDE = 1280
        const val MAX_KEPT_SIDE = 2400
        private const val JPEG_QUALITY = 85
        private const val DEGREES_90 = 90f
        private const val DEGREES_180 = 180f
        private const val DEGREES_270 = 270f

        /** [bytes] decoded, turned by its EXIF orientation, scaled to [maxSide] and saved as JPEG. */
        fun uprightJpeg(
            bytes: ByteArray,
            maxSide: Int,
        ): ByteArray? {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
            val rotation =
                when (runCatching { ExifInterface(bytes.inputStream()).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }.getOrDefault(1)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> DEGREES_90
                    ExifInterface.ORIENTATION_ROTATE_180 -> DEGREES_180
                    ExifInterface.ORIENTATION_ROTATE_270 -> DEGREES_270
                    else -> 0f
                }
            val scale = minOf(1f, maxSide.toFloat() / maxOf(decoded.width, decoded.height))
            val matrix =
                Matrix().apply {
                    postRotate(rotation)
                    postScale(scale, scale)
                }
            val upright = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            return ByteArrayOutputStream().use { out ->
                upright.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
                out.toByteArray()
            }
        }
    }
}
