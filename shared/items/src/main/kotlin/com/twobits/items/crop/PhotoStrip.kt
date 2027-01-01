package com.twobits.items.crop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.twobits.items.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A row of item photos, as in Shelf Snap: tap one to crop it, and the cross removes it. The same
 * row is used wherever an app reads photos, so a label or a model number can be framed before
 * the AI reads it. [onCropped] gets the photo's index and the path to use from now on.
 */
@Composable
fun PhotoStrip(
    paths: List<String>,
    onCropped: (index: Int, path: String) -> Unit,
    modifier: Modifier = Modifier,
    onRemove: ((index: Int) -> Unit)? = null,
    onCropFailed: () -> Unit = {},
    thumbSize: Dp = 72.dp,
    showHint: Boolean = true,
) {
    var cropping by remember { mutableStateOf<Int?>(null) }
    Column(modifier) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            paths.forEachIndexed { index, path ->
                Box {
                    PhotoThumb(path, Modifier.size(thumbSize).clip(RoundedCornerShape(10.dp)).clickable { cropping = index })
                    if (onRemove != null) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = stringResource(R.string.crop_remove_n, index + 1),
                            tint = Color.White,
                            modifier =
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(3.dp)
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.55f))
                                    .clickable { onRemove(index) }
                                    .padding(2.dp),
                        )
                    }
                }
            }
        }
        if (showHint && paths.isNotEmpty()) {
            Text(
                stringResource(R.string.crop_tap_hint_full),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
    cropping?.let { index ->
        val path = paths.getOrNull(index)
        if (path == null) {
            cropping = null
        } else {
            PhotoCropDialog(
                path = path,
                photoNumber = index + 1,
                onCropped = { out ->
                    cropping = null
                    onCropped(index, out)
                },
                onFailed = {
                    cropping = null
                    onCropFailed()
                },
                onDismiss = { cropping = null },
            )
        }
    }
}

/** One photo, upright and scaled down, without an image-loading library. */
@Composable
fun PhotoThumb(
    path: String,
    modifier: Modifier = Modifier,
) {
    val bitmap by produceState<ImageBitmap?>(null, path) {
        value = withContext(Dispatchers.IO) { PhotoCropper.uprightPreview(path, THUMB_DIM)?.asImageBitmap() }
    }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant)) {
        bitmap?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize()) }
    }
}

private const val THUMB_DIM = 360
