package com.example.memelcscanare

import android.graphics.Bitmap
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun CheckInUiState.canCapturePrintedPortrait() =
    state == CheckInState.PHOTO_REVIEW && ceiReadResult?.chipRead == false &&
        (mrzData != null || documentCheck?.confirmed == true) &&
        (validateResult?.allowed == true || guardianOverride) && canStorePortrait()

internal data class PortraitCrop(val x: Int, val y: Int, val width: Int, val height: Int)

internal fun portraitCrop(w: Int, h: Int, l: Int, t: Int, r: Int, b: Int): PortraitCrop? {
    if (r - l < 80 || b - t < 80 || l <= 0 || t <= 0 || r >= w || b >= h) return null
    val margin = (r - l) / 8
    val x = maxOf(0, l - margin)
    val y = maxOf(0, t - margin)
    return PortraitCrop(x, y, minOf(w, r + margin) - x, minOf(h, b + margin) - y)
}

private class CaptureFailure(message: String) : Exception(message)

private fun extractPortrait(frame: Bitmap): Bitmap {
    val options = FaceDetectorOptions.Builder()
        .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE).build()
    val faces = FaceDetection.getClient(options).use {
        Tasks.await(it.process(InputImage.fromBitmap(frame, 0)))
    }
    if (faces.isEmpty()) throw CaptureFailure("No face found. Reduce glare and hold the ID still.")
    val box = faces.singleOrNull()?.boundingBox
        ?: throw CaptureFailure("Show only one printed face.")
    val crop = portraitCrop(frame.width, frame.height, box.left, box.top, box.right, box.bottom)
        ?: throw CaptureFailure("Center the whole face and move closer if it looks small.")
    val bitmap = Bitmap.createBitmap(frame, crop.x, crop.y, crop.width, crop.height)
    return if (bitmap === frame) frame.copy(Bitmap.Config.ARGB_8888, false) else bitmap
}

@Composable
internal fun PrintedIdPortrait(onCancel: () -> Unit, onApprove: (Bitmap) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var crop by remember { mutableStateOf<Bitmap?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    Dialog(onDismissRequest = onCancel) {
        Surface(shape = MaterialTheme.shapes.large) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val image = crop
                val bounds = Modifier.fillMaxWidth().height(300.dp)
                if (image == null) {
                    Text("Fill the frame with the printed portrait. Avoid glare and keep ID text out of view.")
                    val preview = remember { PreviewView(context).apply {
                        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                    } }
                    AndroidView(factory = { preview }, modifier = bounds)
                    DisposableEffect(owner, preview) {
                        val camera = LifecycleCameraController(context)
                        try {
                            camera.setEnabledUseCases(CameraController.IMAGE_CAPTURE)
                            preview.controller = camera
                            camera.bindToLifecycle(owner)
                        } catch (_: Exception) {
                            error = "Camera unavailable. Close and try again."
                        }
                        onDispose {
                            preview.controller = null
                            camera.unbind()
                        }
                    }
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    Button(enabled = !busy, onClick = {
                        // PreviewView already applies sensor rotation and the visible crop.
                        val frame = preview.bitmap
                        if (frame == null) {
                            error = "Wait for the camera preview and try again."
                        } else {
                            busy = true
                            error = null
                            scope.launch {
                                try {
                                    crop = withContext(Dispatchers.IO) { extractPortrait(frame) }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: CaptureFailure) {
                                    error = e.message
                                } catch (_: Exception) {
                                    error = "Could not read the portrait. Try again."
                                } finally {
                                    frame.recycle()
                                    busy = false
                                }
                            }
                        }
                    }) { Text(if (busy) "Finding portrait…" else "Capture portrait") }
                } else {
                    Text("Check that only the guest’s portrait is visible. This crop will be saved to the ticket.")
                    Image(image.asImageBitmap(), "Printed ID portrait", bounds)
                    Button(onClick = { onApprove(image) }) { Text("Save with consent") }
                    OutlinedButton(onClick = { crop = null }) { Text("Retake") }
                }
                TextButton(onClick = onCancel) { Text("Cancel") }
            }
        }
    }
}
