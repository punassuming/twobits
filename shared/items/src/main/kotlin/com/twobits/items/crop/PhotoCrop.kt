package com.twobits.items.crop

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A crop as fractions of the upright photo, each from 0 to 1, so it doesn't depend on the size the
 * photo is shown at. The full photo is (0, 0, 1, 1).
 */
data class CropRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val isFull: Boolean get() = left <= 0f && top <= 0f && right >= 1f && bottom >= 1f

    companion object {
        val FULL = CropRect(0f, 0f, 1f, 1f)

        /** The smallest side a crop may have, as a fraction of the photo, so a stray drag can't make it vanish. */
        const val MIN_SIZE = 0.08f
    }
}

/** Which corner or edge a drag holds, or [MOVE] for the inside of the crop. */
enum class CropHandle { TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT, MOVE }

/** Keeps a crop inside the photo and at least [CropRect.MIN_SIZE] on each side. */
fun CropRect.clamped(): CropRect {
    val w = width.coerceIn(CropRect.MIN_SIZE, 1f)
    val h = height.coerceIn(CropRect.MIN_SIZE, 1f)
    val l = left.coerceIn(0f, 1f - w)
    val t = top.coerceIn(0f, 1f - h)
    return CropRect(l, t, l + w, t + h)
}

/**
 * The crop after dragging [handle] by (dx, dy), both fractions of the photo. With [square] set the
 * crop keeps equal sides on screen, which for a photo of [aspect] (width / height) means its
 * fractional height is its fractional width times [aspect].
 */
fun CropRect.dragged(
    handle: CropHandle,
    dx: Float,
    dy: Float,
    square: Boolean,
    aspect: Float,
): CropRect {
    if (handle == CropHandle.MOVE) {
        val l = (left + dx).coerceIn(0f, 1f - width)
        val t = (top + dy).coerceIn(0f, 1f - height)
        return CropRect(l, t, l + width, t + height)
    }
    val min = CropRect.MIN_SIZE
    var l = left
    var t = top
    var r = right
    var b = bottom
    when (handle) {
        CropHandle.TOP_LEFT -> {
            l = (l + dx).coerceIn(0f, r - min)
            t = (t + dy).coerceIn(0f, b - min)
        }
        CropHandle.TOP_RIGHT -> {
            r = (r + dx).coerceIn(l + min, 1f)
            t = (t + dy).coerceIn(0f, b - min)
        }
        CropHandle.BOTTOM_LEFT -> {
            l = (l + dx).coerceIn(0f, r - min)
            b = (b + dy).coerceIn(t + min, 1f)
        }
        CropHandle.BOTTOM_RIGHT -> {
            r = (r + dx).coerceIn(l + min, 1f)
            b = (b + dy).coerceIn(t + min, 1f)
        }
        CropHandle.MOVE -> Unit
    }
    val free = CropRect(l, t, r, b)
    return if (square) free.squaredFrom(handle, aspect) else free
}

/** Makes the crop square on screen, keeping the corner opposite [anchorHandle] where it is. */
private fun CropRect.squaredFrom(
    anchorHandle: CropHandle,
    aspect: Float,
): CropRect {
    val safeAspect = aspect.takeIf { it > 0f } ?: 1f
    // Side in photo-width fractions; the same side in height fractions is side * aspect.
    var side = min(width, height / safeAspect)
    val growsLeft = anchorHandle == CropHandle.TOP_LEFT || anchorHandle == CropHandle.BOTTOM_LEFT
    val growsUp = anchorHandle == CropHandle.TOP_LEFT || anchorHandle == CropHandle.TOP_RIGHT
    val fixedX = if (growsLeft) right else left
    val fixedY = if (growsUp) bottom else top
    val roomX = if (growsLeft) fixedX else 1f - fixedX
    val roomY = (if (growsUp) fixedY else 1f - fixedY) / safeAspect
    side = min(side, min(roomX, roomY)).coerceAtLeast(CropRect.MIN_SIZE)
    val sideY = side * safeAspect
    val l = if (growsLeft) fixedX - side else fixedX
    val t = if (growsUp) fixedY - sideY else fixedY
    return CropRect(l, t, l + side, t + sideY).clamped()
}

/** The largest square crop, centred, for a photo of [aspect] (width / height). */
fun centredSquare(aspect: Float): CropRect {
    val safeAspect = aspect.takeIf { it > 0f } ?: 1f
    return if (safeAspect >= 1f) {
        val w = 1f / safeAspect
        CropRect((1f - w) / 2f, 0f, (1f + w) / 2f, 1f)
    } else {
        val h = safeAspect
        CropRect(0f, (1f - h) / 2f, 1f, (1f + h) / 2f)
    }
}

/** The crop in pixels of an upright photo of [width] x [height]: left, top, width, height. */
fun CropRect.toPixels(
    width: Int,
    height: Int,
): IntArray {
    val c = clamped()
    val l = (c.left * width).roundToInt().coerceIn(0, width - 1)
    val t = (c.top * height).roundToInt().coerceIn(0, height - 1)
    val r = (c.right * width).roundToInt().coerceIn(l + 1, width)
    val b = (c.bottom * height).roundToInt().coerceIn(t + 1, height)
    return intArrayOf(l, t, r - l, b - t)
}

private val CROP_SUFFIX = Regex("_crop_\\d+\\.jpg$")

/** The file a new crop of [path] is written to: next to the original, named after it. */
fun croppedPathFor(
    path: String,
    now: Long,
): String = "${originalPathOf(path).removeSuffix(".jpg")}_crop_$now.jpg"

/** The uncropped photo a crop came from, or [path] itself when it isn't a crop. */
fun originalPathOf(path: String): String = if (CROP_SUFFIX.containsMatchIn(path)) path.replace(CROP_SUFFIX, ".jpg") else path

/** True when [path] is a crop written by [PhotoCropper]. */
fun isCroppedPath(path: String): Boolean = CROP_SUFFIX.containsMatchIn(path)

/**
 * Writes crops of item photos. The crop is cut from the uncropped original when it is still on
 * the phone, so cropping again can widen the frame, and the result is saved upright (the camera's
 * rotation tag is applied), so every viewer and the AI see it the same way.
 */
object PhotoCropper {
    /** The upright size of the photo at [path], or null when it can't be read. */
    fun uprightSize(path: String): Pair<Int, Int>? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        return if (rotationOf(path) % HALF_TURN != 0) bounds.outHeight to bounds.outWidth else bounds.outWidth to bounds.outHeight
    }

    /**
     * Crops [source] (a crop of an earlier crop works from its original) and returns the new
     * file's path, or null when the photo couldn't be read or written. [crop] is a fraction of
     * the photo the person saw, which for a crop of a crop is the original.
     */
    fun crop(
        source: String,
        crop: CropRect,
        now: Long = System.currentTimeMillis(),
    ): String? =
        runCatching {
            val original = originalPathOf(source).takeIf { File(it).exists() } ?: source
            val upright = decodeUpright(original) ?: return null
            val (l, t, w, h) = crop.toPixels(upright.width, upright.height).toList()
            val cut = Bitmap.createBitmap(upright, l, t, w, h)
            val out = File(croppedPathFor(original, now))
            out.outputStream().use { cut.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }
            if (cut !== upright) cut.recycle()
            upright.recycle()
            out.absolutePath
        }.getOrNull()

    /** Deletes [path] when it is a crop; the original photo is never deleted here. */
    fun deleteIfCrop(path: String) {
        if (isCroppedPath(path)) File(path).delete()
    }

    /** The photo upright and at most [maxDim] on its long side, for showing it while cropping. */
    fun uprightPreview(
        path: String,
        maxDim: Int = PREVIEW_DIM,
    ): Bitmap? = runCatching { decodeUpright(path, maxDim) }.getOrNull()

    private fun decodeUpright(
        path: String,
        maxDim: Int = MAX_DIM,
    ): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > maxDim) sample *= 2
        val bitmap = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val rotation = rotationOf(path)
        if (rotation == 0) return bitmap
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(rotation.toFloat()) }, true)
        if (rotated !== bitmap) bitmap.recycle()
        return rotated
    }

    private fun rotationOf(path: String): Int =
        runCatching {
            when (ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> QUARTER_TURN
                ExifInterface.ORIENTATION_ROTATE_180 -> HALF_TURN
                ExifInterface.ORIENTATION_ROTATE_270 -> THREE_QUARTER_TURN
                else -> 0
            }
        }.getOrDefault(0)

    /** Crops stay sharp enough to read a model number off a label without filling memory. */
    private const val MAX_DIM = 4096
    private const val PREVIEW_DIM = 2048
    private const val JPEG_QUALITY = 92
    private const val QUARTER_TURN = 90
    private const val HALF_TURN = 180
    private const val THREE_QUARTER_TURN = 270
}
