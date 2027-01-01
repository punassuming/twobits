package com.twobits.items.crop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.twobits.items.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Full-screen crop for one item photo. A photo that was cropped before opens on its uncropped
 * original, so the frame can be widened again. [onCropped] gets the path to use from now on: a
 * new crop, or the original when the person picked Full photo on a cropped photo. Closing without
 * a change calls [onDismiss] only.
 */
@Composable
fun PhotoCropDialog(
    path: String,
    photoNumber: Int,
    onCropped: (String) -> Unit,
    onFailed: () -> Unit,
    onDismiss: () -> Unit,
) {
    val source = remember(path) { originalPathOf(path).takeIf { File(it).exists() } ?: path }
    val size by produceState<Pair<Int, Int>?>(null, source) {
        value = withContext(Dispatchers.IO) { PhotoCropper.uprightSize(source) }
    }
    val preview by produceState<ImageBitmap?>(null, source) {
        value = withContext(Dispatchers.IO) { PhotoCropper.uprightPreview(source)?.asImageBitmap() }
    }
    var crop by remember(path) { mutableStateOf(CropRect.FULL) }
    var square by remember(path) { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val aspect = size?.let { (w, h) -> w.toFloat() / h } ?: 1f

    val finish: () -> Unit = {
        when {
            crop.isFull && source == path -> onDismiss()
            crop.isFull -> onCropped(source)
            else -> {
                saving = true
                scope.launch {
                    val out = withContext(Dispatchers.IO) { PhotoCropper.crop(source, crop) }
                    saving = false
                    if (out == null) onFailed() else onCropped(out)
                }
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.crop_close), tint = Color.White)
                }
                Text(
                    text = stringResource(R.string.crop_photo_n, photoNumber),
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    modifier = Modifier.weight(1f),
                )
                if (saving) {
                    CircularProgressIndicator(Modifier.size(24.dp).padding(end = 12.dp), strokeWidth = 2.dp)
                } else {
                    TextButton(onClick = finish, enabled = size != null) {
                        Text(stringResource(R.string.crop_done), color = MaterialTheme.colorScheme.primary)
                    }
                }
            }

            BoxWithConstraints(
                modifier = Modifier.weight(1f).fillMaxWidth().padding(16.dp),
                contentAlignment = Alignment.Center,
            ) {
                val density = LocalDensity.current
                val boxW = with(density) { maxWidth.toPx() }
                val boxH = with(density) { maxHeight.toPx() }
                // Where the upright photo sits inside the box when fitted, in pixels.
                val shownW = if (boxW / boxH > aspect) boxH * aspect else boxW
                val shownH = if (boxW / boxH > aspect) boxH else boxW / aspect
                val originX = (boxW - shownW) / 2f
                val originY = (boxH - shownH) / 2f
                preview?.let {
                    Image(
                        bitmap = it,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                if (size != null) {
                    val handleReach = with(density) { 36.dp.toPx() }
                    var active by remember { mutableStateOf<CropHandle?>(null) }
                    Canvas(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .pointerInput(originX, originY, shownW, shownH, square, aspect) {
                                    detectDragGestures(
                                        onDragStart = { at ->
                                            active = handleAt(at, crop, originX, originY, shownW, shownH, handleReach)
                                        },
                                        onDragEnd = { active = null },
                                        onDragCancel = { active = null },
                                        onDrag = { change, amount ->
                                            val handle = active ?: return@detectDragGestures
                                            change.consume()
                                            crop = crop.dragged(handle, amount.x / shownW, amount.y / shownH, square, aspect)
                                        },
                                    )
                                },
                    ) {
                        val frame =
                            Rect(
                                originX + crop.left * shownW,
                                originY + crop.top * shownH,
                                originX + crop.right * shownW,
                                originY + crop.bottom * shownH,
                            )
                        clipRect(frame.left, frame.top, frame.right, frame.bottom, clipOp = ClipOp.Difference) {
                            drawRect(Color.Black.copy(alpha = 0.55f), topLeft = Offset(originX, originY), size = Size(shownW, shownH))
                        }
                        val thin = 1.dp.toPx()
                        for (i in 1..2) {
                            val x = frame.left + frame.width * i / 3f
                            val y = frame.top + frame.height * i / 3f
                            drawLine(Color.White.copy(alpha = 0.4f), Offset(x, frame.top), Offset(x, frame.bottom), thin)
                            drawLine(Color.White.copy(alpha = 0.4f), Offset(frame.left, y), Offset(frame.right, y), thin)
                        }
                        drawRect(Color.White, topLeft = frame.topLeft, size = frame.size, style = Stroke(2.dp.toPx()))
                        val r = 7.dp.toPx()
                        listOf(frame.topLeft, frame.topRight, frame.bottomLeft, frame.bottomRight).forEach {
                            drawCircle(Color.White, radius = r, center = it)
                        }
                    }
                }
            }

            Text(
                text = stringResource(R.string.crop_hint),
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.7f),
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            ) {
                CropChip(stringResource(R.string.crop_free), selected = !square) { square = false }
                CropChip(stringResource(R.string.crop_square), selected = square) {
                    square = true
                    crop = centredSquare(aspect)
                }
                CropChip(stringResource(R.string.crop_reset), selected = crop.isFull) {
                    square = false
                    crop = CropRect.FULL
                }
            }
        }
    }
}

@Composable
private fun CropChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        colors =
            FilterChipDefaults.filterChipColors(
                labelColor = Color.White,
                selectedContainerColor = MaterialTheme.colorScheme.primary,
                selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
            ),
    )
}

/** The corner nearest [at] within [reach] pixels, else [CropHandle.MOVE] inside the crop, else null. */
internal fun handleAt(
    at: Offset,
    crop: CropRect,
    originX: Float,
    originY: Float,
    shownW: Float,
    shownH: Float,
    reach: Float,
): CropHandle? {
    val left = originX + crop.left * shownW
    val right = originX + crop.right * shownW
    val top = originY + crop.top * shownH
    val bottom = originY + crop.bottom * shownH
    val corners =
        listOf(
            CropHandle.TOP_LEFT to Offset(left, top),
            CropHandle.TOP_RIGHT to Offset(right, top),
            CropHandle.BOTTOM_LEFT to Offset(left, bottom),
            CropHandle.BOTTOM_RIGHT to Offset(right, bottom),
        )
    val nearest = corners.minBy { (_, p) -> (p - at).getDistance() }
    if ((nearest.second - at).getDistance() <= reach) return nearest.first
    return if (at.x in left..right && at.y in top..bottom) CropHandle.MOVE else null
}
