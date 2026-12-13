package com.example.memelcscanare

import android.graphics.Bitmap
import android.content.Context
import dev.keiji.jp2k.Config
import dev.keiji.jp2k.Jp2kDecoder
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import android.graphics.BitmapFactory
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
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal const val MAX_PORTRAIT_BYTES = 2 * 1024 * 1024

internal data class Photos(
    val chip: Bitmap? = null,
    val ticket: Bitmap? = null,
    val message: String,
    val failed: Boolean = false
)

private fun fetchPhoto(request: Request, client: OkHttpClient): ByteArray? {
    executeGate(request, client = client).use { response ->
        if (response.code == 404) return null
        if (!response.isSuccessful) throw PhotoError(response.code)
        val body = response.body ?: throw IOException()
        if (body.contentLength() > MAX_PORTRAIT_BYTES) throw IOException()
        val source = body.source()
        if (source.request(MAX_PORTRAIT_BYTES + 1L)) throw IOException()
        return source.readByteArray()
    }
}

private class PhotoError(val code: Int) : IOException()

private fun savePhoto(request: Request, image: Bitmap) {
    val output = java.io.ByteArrayOutputStream()
    if (!image.compress(Bitmap.CompressFormat.JPEG, 90, output) || output.size() > MAX_PORTRAIT_BYTES) {
        throw IOException()
    }
    val put = request.newBuilder().header("If-None-Match", "*")
        .put(output.toByteArray().toRequestBody("image/jpeg".toMediaType())).build()
    executeGate(put, 8000).use { response ->
        // Another gate may have created the thumbnail after our GET.
        if (!response.isSuccessful && response.code != 412) throw PhotoError(response.code)
    }
}

internal suspend fun loadPhotos(
    context: Context,
    server: String,
    passId: String,
    chipData: ByteArray? = null,
    mayStore: Boolean = false,
    client: OkHttpClient = gateClient,
    printed: Bitmap? = null
): Photos = withContext(Dispatchers.IO) {
    val chip = printed ?: try {
        chipData?.let { decodePortrait(context, it, true) }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
    fun failure(text: String) = Photos(chip, message = text, failed = true)
    val base = server.trim().trimEnd('/')
    if (!base.startsWith("https://") || !com.example.scannermemelc.validServer(base)) {
        return@withContext failure("Photos require an HTTPS server.")
    }
    if (!passId.matches(Regex("[A-Za-z0-9._-]{1,128}")) || passId in setOf(".", "..")) {
        return@withContext failure("Missing or invalid pass ID.")
    }
    try {
        val request = Request.Builder().url("$base/api/tickets/$passId/photo")
            .header("Cache-Control", "no-store").build()
        var bytes = fetchPhoto(request, client)
        var saved = false
        if (bytes == null && chip != null && mayStore) {
            savePhoto(request, chip)
            bytes = fetchPhoto(request, client) ?: return@withContext failure("Could not verify the saved thumbnail.")
            saved = true
        }
        if (bytes == null) {
            return@withContext when {
                chip != null -> failure("Photo not saved. Check the ID number on this ticket.")
                chipData != null -> failure("Could not decode the ID portrait.")
                else -> Photos(message = "No photo on file")
            }
        }
        val thumbnail = decodePortrait(context, bytes, false)
            ?: return@withContext failure("Could not display the server photo.")
        Photos(chip, thumbnail, if (saved) "Thumbnail saved" else "Photo on file")
    } catch (e: CancellationException) {
        throw e
    } catch (e: PhotoError) {
        failure(if (e.code == 401 || e.code == 403) "Photo access denied. Check the gate server version." else "Photo request failed (HTTP ${e.code}).")
    } catch (_: Exception) {
        failure("Could not sync the photo. Check the connection.")
    }
}

private suspend fun decodePortrait(context: Context, data: ByteArray, fromChip: Boolean): Bitmap? {
    if (fromChip && data.size >= 12 &&
        (data.copyOfRange(4, 8).decodeToString() == "jP  " ||
            (data[0] == 0xff.toByte() && data[1] == 0x4f.toByte()))
    ) {
        if (android.os.Build.VERSION.SDK_INT < 26) return null
        return Jp2kDecoder(Config()).use { decoder ->
            decoder.init(context)
            decoder.decodeImage(data)
        }
    }
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(data, 0, data.size, options)
    if (options.outWidth <= 0 || options.outHeight <= 0) return null
    while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize.coerceAtLeast(1) > 1024) {
        options.inSampleSize = options.inSampleSize.coerceAtLeast(1) * 2
    }
    options.inJustDecodeBounds = false
    return BitmapFactory.decodeByteArray(data, 0, data.size, options)
}

internal fun CheckInUiState.canStorePortrait(): Boolean {
    val doc = ceiReadResult?.documentNumber?.trim()?.takeIf { it.isNotBlank() } ?: return false
    val result = validateResult ?: return false
    return !result.isHttpError && !result.fromCache &&
        doc.equals(result.ticket?.ceiRef?.trim(), ignoreCase = true)
}

internal fun CheckInUiState.canEnrollFace() = validateResult?.supportsFace == true && ceiReadResult?.chipRead == true &&
    apiBaseUrl.startsWith("https://") && canStorePortrait()

@Composable
internal fun PortraitReview(
    state: CheckInUiState,
    onMatch: (ByteArray?) -> Unit,
    onCancel: () -> Unit,
    cameraGranted: Boolean = false,
    requestCamera: () -> Unit = {}
) {
    val ticket = state.validateResult?.ticket
    val chip = state.ceiReadResult?.portrait
    val context = LocalContext.current.applicationContext
    val server = state.apiBaseUrl.trim().trimEnd('/')
    var printed by remember(server, ticket?.passId, state.ceiReadResult) { mutableStateOf<Bitmap?>(null) }
    var capturing by remember(server, ticket?.passId, state.ceiReadResult) { mutableStateOf(false) }
    if (capturing && cameraGranted && state.canCapturePrintedPortrait()) {
        PrintedIdPortrait(onCancel = { capturing = false }, onApprove = {
            printed = it
            capturing = false
        })
    }
    var attempt by remember { mutableIntStateOf(0) }
    val photos by produceState<Photos?>(null, chip, ticket, server, attempt, printed) {
        value = null
        value = loadPhotos(context, server, ticket?.passId.orEmpty(), chip, state.canStorePortrait(),
            printed = printed?.takeIf { state.canCapturePrintedPortrait() })
    }
    val review = state.state == CheckInState.PHOTO_REVIEW
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val available = remember { ArcFace.available(context) }
    Column(
        Modifier.fillMaxWidth().then(if (review) Modifier.verticalScroll(rememberScrollState()) else Modifier),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (review) {
            Text(ticket?.fullName?.ifBlank { null } ?: state.ceiReadResult?.fullName.orEmpty(),
                style = MaterialTheme.typography.titleLarge)
            if (ticket != null) Text("${ticket.passId} · ${ticket.tier}", style = MaterialTheme.typography.bodyMedium)
            ticket?.scansToday?.let { Text("Scans today · $it", color = MaterialTheme.colorScheme.primary) }
        }
        val result = photos
        if (result == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text("Checking the server photo…")
        } else {
            val image = result.chip ?: result.ticket
            if (image != null) {
                Image(image.asImageBitmap(), "Attendee portrait", Modifier.fillMaxWidth().height(if (review) 206.dp else 128.dp))
            }
            Text(result.message, color = if (result.failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            if (result.failed && server.startsWith("https://")) {
                OutlinedButton(enabled = !busy, onClick = { attempt++ }) { Text("Retry photo sync") }
            }
            if (review) {
                if (state.canCapturePrintedPortrait() && image == null && !result.failed && printed == null) {
                    Text("With the guest’s consent, turn the ID to the photo side.")
                    Button(onClick = {
                        if (cameraGranted) capturing = true else requestCamera()
                    }) { Text(if (cameraGranted) "Capture ID portrait" else "Allow camera for ID portrait") }
                }
                Text("Compare the guest with the original ID and any photo shown. If they match, continue to the wristband step.")
                if (state.canEnrollFace() && image != null && available) {
                    val source = if (result.chip != null) "ID chip" else "saved ticket photo"
                    Text("Optional research demo · Use the $source only with the guest’s consent. " +
                        "A face template will be stored on the server and encrypted on the wristband.",
                        style = MaterialTheme.typography.bodyMedium)
                    OutlinedButton(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = {
                        busy = true
                        error = ""
                        scope.launch {
                            try {
                                val template = withContext(Dispatchers.Default) { ArcFace.embed(context, image) }
                                onMatch(template)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: FaceCaptureError) {
                                error = "One clear face is needed. Continue without enrollment."
                            } catch (_: Exception) {
                                error = "Model unavailable. Continue without enrollment."
                            } finally {
                                busy = false
                            }
                        }
                    }) { Text(if (busy) "Preparing template…" else "Match confirmed · Enroll face with consent") }
                    if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
                }
                if (state.ceiReadResult?.chipRead == true && image != null && available &&
                    state.canStorePortrait() && state.validateResult?.supportsFace != true) {
                    Text("Face enrollment needs the updated gate server.", style = MaterialTheme.typography.bodySmall)
                }
                Button(enabled = !busy, onClick = { onMatch(null) }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (result.failed) "Match confirmed · Continue without sync" else "Match confirmed · Issue wristband")
                }
            }
        }
        if (review) {
            OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("Mismatch or cancel") }
        }
    }
}
