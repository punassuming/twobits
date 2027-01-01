package com.twobits.appkit.barcode

import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.Executors

/**
 * A camera preview that keeps reading barcodes and QR codes and hands each one it sees to
 * [onCode] (often many times a second; the caller drops repeats). The same CameraX and ML Kit
 * scanner as PriceDrop's.
 */
@Composable
@androidx.annotation.OptIn(androidx.camera.core.ExperimentalGetImage::class)
fun BarcodeCamera(
    onCode: (String) -> Unit,
    onError: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    val scanner = remember { BarcodeScanning.getClient() }
    // What was bound, so leaving (a dialog closing, say) turns the camera off even while the screen stays.
    val bound = remember { BoundCamera() }
    DisposableEffect(Unit) {
        onDispose {
            bound.release()
            scanner.close()
            executor.shutdown()
        }
    }
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            PreviewView(ctx).also { previewView ->
                val future = ProcessCameraProvider.getInstance(ctx)
                future.addListener({
                    if (bound.released) return@addListener
                    val provider = future.get()
                    val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                    val analysis =
                        ImageAnalysis
                            .Builder()
                            .setTargetResolution(Size(WIDTH, HEIGHT))
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .build()
                    analysis.setAnalyzer(executor) { proxy ->
                        val media = proxy.image
                        if (media == null) {
                            proxy.close()
                        } else {
                            scanner
                                .process(InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees))
                                .addOnSuccessListener { codes -> codes.mapNotNull { it.rawValue }.forEach(onCode) }
                                .addOnCompleteListener { proxy.close() }
                        }
                    }
                    runCatching {
                        provider.unbindAll()
                        provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                        bound.hold(provider, listOf(preview, analysis))
                    }.onFailure { onError("The camera didn't start: ${it.message}") }
                }, ContextCompat.getMainExecutor(ctx))
            }
        },
    )
}

/** The camera use cases this scanner bound, unbound when it leaves the screen. */
private class BoundCamera {
    private var provider: ProcessCameraProvider? = null
    private var cases: List<androidx.camera.core.UseCase> = emptyList()
    var released = false
        private set

    fun hold(
        provider: ProcessCameraProvider,
        cases: List<androidx.camera.core.UseCase>,
    ) {
        this.provider = provider
        this.cases = cases
    }

    fun release() {
        released = true
        provider?.unbind(*cases.toTypedArray())
        provider = null
        cases = emptyList()
    }
}

private const val WIDTH = 1280
private const val HEIGHT = 720
