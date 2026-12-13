package com.example.memelcscanare

import org.jmrtd.lds.icao.MRZInfo
import android.util.Size
import androidx.annotation.OptIn
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

@Composable
fun QrCodeScannerView(
    onQrScanned: (String) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scanner = remember {
        BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
        )
    }
    DisposableEffect(scanner) { onDispose { scanner.close() } }
    val handled = remember { AtomicBoolean(false) }

    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Scan Ticket QR Code",
            style = MaterialTheme.typography.titleMedium
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            CameraAnalysisPreview(
                onAnalyze = { imageProxy ->
                    analyzeBarcode(imageProxy, scanner) { value ->
                        if (handled.compareAndSet(false, true)) {
                            onQrScanned(value)
                        }
                    }
                }
            )
            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(12.dp)
            ) {
                Text(
                    text = "Point camera at guest's ticket QR",
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
        OutlinedButton(
            onClick = onCancel,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Cancel")
        }
    }
}

@Composable
fun MrzScannerView(
    onMrzCaptured: (MrzData) -> Unit,
    onManualTestFill: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val recognizer = remember { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    val capture = remember { MrzCapture() }
    val handled = remember { AtomicBoolean(false) }

    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Scan ID or passport MRZ",
            style = MaterialTheme.typography.titleMedium
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            CameraAnalysisPreview(
                onAnalyze = { imageProxy ->
                    analyzeMrzText(imageProxy, recognizer) { mrz ->
                        if (capture.ready(mrz, android.os.SystemClock.elapsedRealtime()) && handled.compareAndSet(false, true)) {
                            onMrzCaptured(mrz)
                        }
                    }
                }
            )
            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(12.dp)
            ) {
                Text(
                    text = "Align the 2 or 3 MRZ lines inside the frame",
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onCancel,
                modifier = Modifier.weight(1f)
            ) {
                Text("Cancel")
            }
            Button(
                onClick = onManualTestFill,
                modifier = Modifier.weight(1f)
            ) {
                Text("Quick Test MRZ")
            }
        }
    }
}

@Composable
internal fun CameraAnalysisPreview(
    onError: () -> Unit = {},
    onAnalyze: (ImageProxy) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember(context) { PreviewView(context) }
    val currentAnalyze = androidx.compose.runtime.rememberUpdatedState(onAnalyze)

    DisposableEffect(previewView, lifecycleOwner) {
        val executor = Executors.newSingleThreadExecutor()
        val future = ProcessCameraProvider.getInstance(context)
        val preview = Preview.Builder().build().also {
            it.surfaceProvider = previewView.surfaceProvider
        }
        val analysis = ImageAnalysis.Builder()
            .setTargetResolution(Size(1280, 720))
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()
        analysis.setAnalyzer(executor) { currentAnalyze.value(it) }

        var disposed = false
        var provider: ProcessCameraProvider? = null
        future.addListener({
            if (!disposed) {
                runCatching {
                    val camera = future.get()
                    provider = camera
                    camera.bindToLifecycle(
                        lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis
                    )
                }.onFailure {
                    android.util.Log.e("CameraScanner", "Camera binding failed", it)
                    onError()
                }
            }
        }, ContextCompat.getMainExecutor(context))

        onDispose {
            disposed = true
            analysis.clearAnalyzer()
            provider?.unbind(preview, analysis)
            executor.shutdown()
        }
    }

    AndroidView(
        factory = { previewView },
        modifier = Modifier
            .fillMaxWidth()
            .height(320.dp)
    )
}

@OptIn(ExperimentalGetImage::class)
private fun analyzeBarcode(
    imageProxy: ImageProxy,
    scanner: com.google.mlkit.vision.barcode.BarcodeScanner,
    onFound: (String) -> Unit
) {
    val mediaImage = imageProxy.image
    if (mediaImage == null) {
        imageProxy.close()
        return
    }
    val image = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
    scanner.process(image)
        .addOnSuccessListener { barcodes ->
            val value = barcodes.firstOrNull { !it.rawValue.isNullOrBlank() }?.rawValue
            if (value != null) {
                onFound(value)
            }
        }
        .addOnCompleteListener {
            imageProxy.close()
        }
}

@OptIn(ExperimentalGetImage::class)
private fun analyzeMrzText(
    imageProxy: ImageProxy,
    recognizer: com.google.mlkit.vision.text.TextRecognizer,
    onFound: (MrzData) -> Unit
) {
    val mediaImage = imageProxy.image
    if (mediaImage == null) {
        imageProxy.close()
        return
    }
    val image = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
    recognizer.process(image)
        .addOnSuccessListener { visionText ->
            parseMrz(visionText.text)?.let(onFound)
        }
        .addOnCompleteListener {
            imageProxy.close()
        }
}

// Capture each field together with its printed check digit. The optional data
// and trailing fillers can be cropped without changing the chip access key.
private val td1Document = Regex("^[IAC][A-Z0-9<][A-Z]{3}([A-Z0-9<]{9}[0-9])")
private val td1Dates = Regex("^([0-9]{7})[MFX<]([0-9]{7})")
private val nameHeader = Regex("^[PIAC][A-Z0-9<][A-Z]{3}")
private val nameField = Regex("[A-Z]+(?:<[A-Z]+)*<{2,}[A-Z]+(?:<[A-Z]+)*<*")
private val td3Fields = Regex("^([A-Z0-9<]{9}[0-9])[A-Z<]{3}([0-9]{7})[MFX<]([0-9]{7})")

private fun checkedMrz(document: String, birth: String, expiry: String): MrzData? {
    fun checked(field: String): String? = field.dropLast(1).takeIf {
        MRZInfo.checkDigit(it) == field.last()
    }
    val number = checked(document)?.trimEnd('<') ?: return null
    if (number.isEmpty()) return null
    return MrzData(number, checked(birth) ?: return null, checked(expiry) ?: return null)
}

// OCR may find the access key before the name. Never require a name for chip access.
internal class MrzCapture {
    private var partial: MrzData? = null
    private var firstSeen = 0L

    fun ready(mrz: MrzData, now: Long): Boolean {
        if (mrz.fullName.isNotBlank()) return true
        if (partial != mrz) {
            partial = mrz
            firstSeen = now
        }
        return now - firstSeen >= 800L
    }
}

private fun mrzName(field: String?): String {
    if (field == null || !nameField.matches(field)) return ""
    return field.split('<').filter { it.isNotEmpty() }.joinToString(" ")
}

fun parseMrz(rawText: String): MrzData? {
    val lines = rawText.uppercase().lines()
        .map { it.filterNot(Char::isWhitespace).replace('«', '<') }
        .filter { it.length >= 15 || "<<" in it }

    for (i in 0 until lines.lastIndex) {
        val document = td1Document.find(lines[i])?.groupValues ?: continue
        val dates = td1Dates.find(lines[i + 1])?.groupValues ?: continue
        checkedMrz(document[1], dates[1], dates[2])?.let {
            return it.copy(fullName = mrzName(lines.getOrNull(i + 2)))
        }
    }
    for ((i, line) in lines.withIndex()) {
        val fields = td3Fields.find(line)?.groupValues ?: continue
        checkedMrz(fields[1], fields[2], fields[3])?.let {
            // TD2 IDs and TD3 passports put the name after the type and issuer.
            val header = lines.getOrNull(i - 1)?.takeIf { nameHeader.containsMatchIn(it) }
            return it.copy(fullName = mrzName(header?.drop(5)))
        }
    }
    return null
}
