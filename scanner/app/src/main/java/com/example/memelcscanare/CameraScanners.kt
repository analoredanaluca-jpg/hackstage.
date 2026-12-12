package com.example.memelcscanare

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
                        if (handled.compareAndSet(false, true)) {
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
private fun CameraAnalysisPreview(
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
                }.onFailure { android.util.Log.e("CameraScanner", "Camera binding failed", it) }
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

fun parseMrz(rawText: String): MrzData? {
    val lines = rawText
        .uppercase()
        .lines()
        .map { it.replace(" ", "").trim() }
        .filter { it.length >= 26 && it.contains("<") }

    // TD1 (ID / CEI): 3 lines of ~30 chars
    // Line 1: I<ROU<doc_number(9)>...
    // Line 2: YYMMDD<check><sex><YYMMDD><check>...
    val td1Line1Regex = Regex("^[IAC][A-Z0-9<][A-Z]{3}([A-Z0-9<]{9})[0-9<].*$")
    val td1Line2Regex = Regex("^([0-9]{6})[0-9][MFX<]([0-9]{6})[0-9].*$")

    for (i in 0 until lines.size - 1) {
        val m1 = td1Line1Regex.find(lines[i])
        val m2 = td1Line2Regex.find(lines[i + 1])
        if (m1 != null && m2 != null) {
            val docNum = m1.groupValues[1].replace("<", "")
            val dob = m2.groupValues[1]
            val exp = m2.groupValues[2]
            if (docNum.isNotEmpty()) {
                return MrzData(docNum, dob, exp)
            }
        }
    }

    // TD3 (Passport): 2 lines of ~44 chars
    // Line 2: <doc_number(9)><check><nat(3)><YYMMDD><check><sex><YYMMDD><check>...
    val td3Line2Regex = Regex("^([A-Z0-9<]{9})[0-9][A-Z<]{3}([0-9]{6})[0-9][MFX<]([0-9]{6})[0-9].*$")
    for (line in lines) {
        val m = td3Line2Regex.find(line)
        if (m != null) {
            val docNum = m.groupValues[1].replace("<", "")
            val dob = m.groupValues[2]
            val exp = m.groupValues[3]
            if (docNum.isNotEmpty()) {
                return MrzData(docNum, dob, exp)
            }
        }
    }

    return null
}
