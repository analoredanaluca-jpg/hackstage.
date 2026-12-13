package com.example.memelcscanare

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageProxy
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import com.example.scannermemelc.R
import androidx.compose.ui.unit.dp
import com.example.scannermemelc.ui.theme.ScannerMemelcTheme
import com.example.scannermemelc.validServer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicReference

internal data class FaceMatch(val similar: Boolean, val score: Double?, val threshold: Double?) : java.io.Serializable {
    companion object {
        fun parse(json: JSONObject): FaceMatch {
            fun value(key: String) = (json.opt(key) as? Number)?.toDouble()?.takeIf { it in -1.0..1.0 }
            return FaceMatch(json.get("similar") as Boolean, value("similarity"), value("threshold"))
        }
    }
}

internal class FaceCheck(
    private val server: String,
    private val passId: String,
    private val uid: String,
    private val record: ByteArray
) {
    fun intent(context: Context) = Intent(context, FaceVerificationActivity::class.java)
        .putExtra("server", server).putExtra("pass", passId)
        .putExtra("uid", uid).putExtra("record", record)

    fun compare(probe: ByteArray): FaceMatch {
        require(validServer(server) && server.startsWith("https://"))
        require(probe.size == 320 && record.size == SEALED_SIZE)
        val body = JSONObject().put("model", FACE_MODEL).put("pass_id", passId)
            .put("wristband_uid", uid).put("face_record", record.b64()).put("probe", probe.b64())
        return gateJson("$server/api/band/face-verify", body).use {
            check(it.code == 200)
            FaceMatch.parse(JSONObject(it.body!!.string()))
        }
    }
}

class FaceVerificationActivity : ComponentActivity() {
    private val quiet by lazy { NfcStandby(this) }
    private var foreground by mutableStateOf(false)

    private val requestCamera = registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (!allowed) finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val check = FaceCheck(
            requireNotNull(intent.getStringExtra("server")), requireNotNull(intent.getStringExtra("pass")),
            requireNotNull(intent.getStringExtra("uid")), requireNotNull(intent.getByteArrayExtra("record"))
        )
        if (savedInstanceState == null && checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestCamera.launch(Manifest.permission.CAMERA)
        }
        setContent {
            ScannerMemelcTheme {
                Surface(Modifier.fillMaxSize()) {
                    Verification(
                        check = check,
                        foreground = foreground,
                        onMatchResult = { match ->
                            setResult(RESULT_OK, Intent().apply {
                                putExtra("similar", match.similar)
                                match.score?.let { putExtra("similarity", it) }
                                match.threshold?.let { putExtra("threshold", it) }
                            })
                        },
                        done = ::finish
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        quiet.enter()
        foreground = true
    }

    override fun onPause() {
        foreground = false
        quiet.leave()
        super.onPause()
    }
}

private fun upright(frame: ImageProxy): Bitmap {
    val bitmap = frame.toBitmap()
    val rotation = Matrix().apply { setRotate(frame.imageInfo.rotationDegrees.toFloat()) }
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, rotation, true)
}

// Retry only local detection. Each session sends at most one probe, even on a mismatch.
internal suspend fun liveFaceProbe(
    capture: suspend () -> ByteArray,
    onMiss: () -> Unit
): ByteArray {
    while (true) {
        try {
            return capture()
        } catch (_: FaceCaptureError) {
            onMiss()
            delay(300)
        }
    }
}

@Composable
internal fun MatchMeter(match: FaceMatch) {
    val score = match.score ?: return
    val threshold = match.threshold ?: return
    val colors = MaterialTheme.colorScheme
    val accent = if (match.similar) colors.primary else colors.error
    fun label(value: Double) = String.format(java.util.Locale.ROOT, "%.2f", value)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.face_score), style = MaterialTheme.typography.titleMedium)
            Text(label(score), style = MaterialTheme.typography.headlineLarge, color = accent)
            Canvas(Modifier.fillMaxWidth().height(24.dp)) {
                val pad = 7.dp.toPx()
                fun point(value: Double) = Offset(pad + (size.width - 2 * pad) * ((value + 1) / 2).toFloat(), center.y)
                drawLine(colors.outlineVariant, point(-1.0), point(1.0), 8.dp.toPx(), StrokeCap.Round)
                drawLine(accent, point(-1.0), point(score), 8.dp.toPx(), StrokeCap.Round)
                drawCircle(accent, pad, point(score))
                val x = point(threshold).x
                drawLine(colors.onSurface, Offset(x, 0f), Offset(x, size.height), 2.dp.toPx())
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("−1")
                Text(stringResource(R.string.score_threshold, label(threshold)), style = MaterialTheme.typography.labelLarge)
                Text("+1")
            }
            Text(stringResource(R.string.score_guide), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun Verification(
    check: FaceCheck,
    foreground: Boolean,
    onMatchResult: (FaceMatch) -> Unit,
    done: () -> Unit
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    var result by rememberSaveable { mutableStateOf<FaceMatch?>(null) }
    var failure by rememberSaveable { mutableStateOf("") }
    var comparing by rememberSaveable { mutableStateOf(false) }
    val granted = foreground && context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(resources.getString(R.string.face_title), style = MaterialTheme.typography.headlineSmall)
        when {
            result != null -> {
                val match = requireNotNull(result)
                Text(if (match.similar) resources.getString(R.string.similar) else resources.getString(R.string.face_unconfirmed),
                    style = MaterialTheme.typography.titleLarge,
                    color = if (match.similar) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                MatchMeter(match)
                Text(resources.getString(R.string.face_guide))
            }
            failure.isNotEmpty() -> Text(failure, color = MaterialTheme.colorScheme.error)
            !granted -> Text(resources.getString(R.string.need_camera))
            else -> {
                val pending = remember { AtomicReference<CompletableDeferred<Bitmap>?>() }
                var hint by remember { mutableStateOf(resources.getString(R.string.camera_opening)) }
                if (!comparing) {
                    CameraAnalysisPreview(onError = { failure = resources.getString(R.string.camera_failed) }) { image ->
                        val request = pending.getAndSet(null)
                        try {
                            if (request != null) request.complete(upright(image))
                        } catch (e: Exception) {
                            request?.completeExceptionally(e)
                        } finally {
                            image.close()
                        }
                    }
                }
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(if (comparing) resources.getString(R.string.face_loading) else hint)
                Text(resources.getString(R.string.face_data),
                    style = MaterialTheme.typography.bodySmall)
                LaunchedEffect(Unit) {
                    if (comparing) {
                        failure = resources.getString(R.string.face_interrupted)
                        return@LaunchedEffect
                    }
                    try {
                        var firstFrame = true
                        val probe = withTimeoutOrNull(30000) {
                            liveFaceProbe(capture = {
                                val frame = CompletableDeferred<Bitmap>()
                                pending.set(frame)
                                val image = frame.await()
                                if (firstFrame) {
                                    firstFrame = false
                                    hint = resources.getString(R.string.face_automatic)
                                }
                                withContext(Dispatchers.Default) { ArcFace.embed(context, image) }
                            }, onMiss = {
                                hint = resources.getString(R.string.face_frame)
                            })
                        }
                        if (probe == null) {
                            failure = resources.getString(R.string.face_timeout)
                        } else {
                            comparing = true
                            val match = withContext(Dispatchers.IO) { check.compare(probe) }
                            result = match
                            onMatchResult(match)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        failure = resources.getString(R.string.face_error)
                    } finally {
                        pending.getAndSet(null)?.cancel()
                    }
                }
            }
        }
        if (failure.isNotEmpty() || result?.similar == false) {
            OutlinedButton(onClick = { comparing = false; failure = ""; result = null }) { Text(resources.getString(R.string.repeat_check)) }
        }
        OutlinedButton(onClick = done, modifier = Modifier.fillMaxWidth()) { Text(resources.getString(R.string.close)) }
    }
}
