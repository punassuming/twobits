package com.twobits.appkit.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import java.io.File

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
            if (granted && uri != null) {
                take.launch(uri)
            } else {
                Toast.makeText(context, "Photos need the camera. Turn it on for this app in your phone's Settings, under Apps.", Toast.LENGTH_LONG).show()
                onTaken(false)
            }
        }
    return PictureTaker { uri ->
        // An app that doesn't declare the camera can open the camera app without asking.
        if (!declaresCamera(context) || ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            take.launch(uri)
        } else {
            pending = uri
            ask.launch(Manifest.permission.CAMERA)
        }
    }
}

/** A photo file kept across the activity being recreated while the camera app is open. */
val FileStateSaver: Saver<File?, String> =
    Saver(save = { it?.path.orEmpty() }, restore = { path -> path.takeIf { it.isNotEmpty() }?.let(::File) })

private fun declaresCamera(context: Context): Boolean =
    runCatching {
        val info =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()))
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
            }
        info.requestedPermissions?.contains(Manifest.permission.CAMERA) == true
    }.getOrDefault(true)
