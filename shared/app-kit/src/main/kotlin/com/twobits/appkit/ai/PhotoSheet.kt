package com.twobits.appkit.ai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Rect
import android.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.sqrt

/**
 * The on-device model reads one picture per prompt. So an item shot from several sides (Shelf
 * Snap's multi-photo read, Hoardr's "one item from several sides") goes to it as one contact sheet:
 * up to four photos in a grid, instead of only the first photo.
 */
object PhotoSheet {
    const val MAX_PHOTOS = 4
    private const val SHEET_PX = 1280
    private const val JPEG_QUALITY = 88

    /** Columns and rows for [count] photos: 2 side by side, 3 or 4 in a 2 by 2 grid. */
    fun grid(count: Int): Pair<Int, Int> {
        val n = count.coerceIn(1, MAX_PHOTOS)
        val columns = ceil(sqrt(n.toDouble())).toInt()
        val rows = ceil(n / columns.toDouble()).toInt()
        return columns to rows
    }

    /**
     * One JPEG holding every photo, upright, or the only photo unchanged. Null when none could be
     * read. Decoding is heavy, so it runs off the main thread.
     */
    suspend fun combine(images: List<ByteArray>): ByteArray? = withContext(Dispatchers.Default) { combineNow(images) }

    private fun combineNow(images: List<ByteArray>): ByteArray? {
        if (images.size <= 1) return images.firstOrNull()
        val bitmaps = images.take(MAX_PHOTOS).mapNotNull { decode(it) }
        if (bitmaps.isEmpty()) return null
        if (bitmaps.size == 1) return images.first()
        val (columns, rows) = grid(bitmaps.size)
        val cell = SHEET_PX / max(columns, rows)
        val sheet = Bitmap.createBitmap(cell * columns, cell * rows, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        canvas.drawColor(Color.WHITE)
        bitmaps.forEachIndexed { i, bitmap ->
            val scale = minOf(cell.toFloat() / bitmap.width, cell.toFloat() / bitmap.height)
            val w = (bitmap.width * scale).toInt()
            val h = (bitmap.height * scale).toInt()
            val left = (i % columns) * cell + (cell - w) / 2
            val top = (i / columns) * cell + (cell - h) / 2
            canvas.drawBitmap(bitmap, null, Rect(left, top, left + w, top + h), null)
            bitmap.recycle()
        }
        val out = ByteArrayOutputStream()
        sheet.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
        sheet.recycle()
        return out.toByteArray()
    }

    private fun decode(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= SHEET_PX / 2) sample *= 2
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val turn = rotationOf(bytes)
        if (turn == 0) return bitmap
        val upright = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(turn.toFloat()) }, true)
        if (upright !== bitmap) bitmap.recycle()
        return upright
    }

    /** The camera's rotation tag, so a label in a sideways photo reaches the model upright. */
    private fun rotationOf(bytes: ByteArray): Int =
        runCatching {
            when (ExifInterface(ByteArrayInputStream(bytes)).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> QUARTER_TURN
                ExifInterface.ORIENTATION_ROTATE_180 -> HALF_TURN
                ExifInterface.ORIENTATION_ROTATE_270 -> THREE_QUARTER_TURN
                else -> 0
            }
        }.getOrDefault(0)

    private const val QUARTER_TURN = 90
    private const val HALF_TURN = 180
    private const val THREE_QUARTER_TURN = 270
}
