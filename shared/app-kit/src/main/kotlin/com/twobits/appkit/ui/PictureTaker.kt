package com.twobits.appkit.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat

/** Opens the camera app to take one photo into a file. */
fun interface PictureTaker {
    fun launch(uri: Uri)
}

/**
 * The system camera's "take a photo", with the camera permission asked for first. An app that
 * declares the camera permission (as the kit's barcode scanner needs) must hold it before it can
 * open the camera app, or Android refuses. [onTaken] gets false when the person says no.
 */
@Composable
fun rememberTakePicture(onTaken: (Boolean) -> Unit): PictureTaker {
    val context = LocalContext.current
    var pending by rememberSaveable { mutableStateOf<Uri?>(null) }
    val take = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { onTaken(it) }
    val ask =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val uri = pending
            pending = null
            if (granted && uri != null) take.launch(uri) else onTaken(false)
        }
    return PictureTaker { uri ->
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            take.launch(uri)
        } else {
            pending = uri
            ask.launch(Manifest.permission.CAMERA)
        }
    }
}
