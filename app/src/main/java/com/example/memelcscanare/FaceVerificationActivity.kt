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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageProxy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.scannermemelc.ui.theme.ScannerMemelcTheme
import com.example.scannermemelc.validServer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicReference

internal class FaceCheck(
    private val server: String,
    private val passId: String,
    private val uid: String,
    private val record: ByteArray
) {
    fun intent(context: Context) = Intent(context, FaceVerificationActivity::class.java)
        .putExtra("server", server).putExtra("pass", passId)
        .putExtra("uid", uid).putExtra("record", record)

    fun compare(probe: ByteArray): Boolean {
        require(validServer(server) && server.startsWith("https://"))
        require(probe.size == 320 && record.size == SEALED_SIZE)
        val body = JSONObject().put("model", FACE_MODEL).put("pass_id", passId)
            .put("wristband_uid", uid).put("face_record", record.b64()).put("probe", probe.b64())
        return gateJson("$server/api/band/face-verify", body).use {
            check(it.code == 200)
            JSONObject(it.body!!.string()).get("similar") as Boolean
        }
    }
}

class FaceVerificationActivity : ComponentActivity() {
    private val quiet by lazy { NfcStandby(this) }
    private var foreground by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val check = FaceCheck(
            requireNotNull(intent.getStringExtra("server")), requireNotNull(intent.getStringExtra("pass")),
            requireNotNull(intent.getStringExtra("uid")), requireNotNull(intent.getByteArrayExtra("record"))
        )
        setContent {
            ScannerMemelcTheme {
                Surface(Modifier.fillMaxSize()) {
                    if (foreground) Verification(check, ::finish)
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

@Composable
private fun Verification(check: FaceCheck, done: () -> Unit) {
    val context = LocalContext.current
    val camera = Manifest.permission.CAMERA
    var granted by remember { mutableStateOf(context.checkSelfPermission(camera) == PackageManager.PERMISSION_GRANTED) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    val scope = rememberCoroutineScope()
    val pending = remember { AtomicReference<CompletableDeferred<Bitmap>?>() }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var cameraError by remember { mutableStateOf(false) }
    var ready by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Boolean?>(null) }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Verificare facială", style = MaterialTheme.typography.headlineSmall)
        Text("Demo · Cere acordul persoanei. Se trimite la server doar vectorul facial. Imaginea nu se salvează.")
        when {
            result != null -> {
                Text(if (result == true) "Fețe similare" else "Potrivire neconfirmată",
                    style = MaterialTheme.typography.titleLarge,
                    color = if (result == true) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                Text("Rezultat orientativ. Nu verifică prezența fizică. Confirmă identitatea și vizual.")
                OutlinedButton(onClick = { result = null }) { Text("Repetă") }
            }
            !granted -> Button(onClick = { permission.launch(camera) }) { Text("Permite accesul la cameră") }
            cameraError -> Text("Camera nu este disponibilă. Verifică manual.")
            else -> {
                LaunchedEffect(ready) {
                    if (!ready) {
                        delay(15000)
                        cameraError = true
                    }
                }
                CameraAnalysisPreview(onError = { cameraError = true }) { image ->
                    if (!ready) ready = true
                    val request = pending.getAndSet(null)
                    try {
                        if (request != null) request.complete(upright(image))
                    } catch (e: Exception) {
                        request?.completeExceptionally(e)
                    } finally {
                        image.close()
                    }
                }
                Text("Încadrează o singură față, din față, în lumină bună.")
                Button(enabled = ready && !busy, modifier = Modifier.fillMaxWidth(), onClick = {
                    busy = true
                    message = ""
                    scope.launch {
                        try {
                            val frame = CompletableDeferred<Bitmap>()
                            pending.set(frame)
                            val image = withTimeoutOrNull(3500) { frame.await() }
                            if (image == null) {
                                message = "Camera nu a trimis imaginea. Încearcă din nou."
                            } else {
                                val probe = withContext(Dispatchers.Default) { ArcFace.embed(context, image) }
                                result = withContext(Dispatchers.IO) { check.compare(probe) }
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: FaceCaptureError) {
                            message = "Este necesară o singură față clară. Încearcă din nou."
                        } catch (_: Exception) {
                            message = "Verificare indisponibilă. Verifică serverul și brățara sau confirmă manual."
                        } finally {
                            pending.set(null)
                            busy = false
                        }
                    }
                }) { Text(when {
                    !ready -> "Se deschide camera…"
                    busy -> "Se verifică…"
                    else -> "Compară cu brățara"
                }) }
                if (message.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.error)
            }
        }
        OutlinedButton(onClick = done, modifier = Modifier.fillMaxWidth()) { Text("Închide") }
    }
}
