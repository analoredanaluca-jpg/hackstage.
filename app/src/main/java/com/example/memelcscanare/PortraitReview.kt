package com.example.memelcscanare

import android.graphics.Bitmap
import android.content.Context
import dev.keiji.jp2k.Config
import dev.keiji.jp2k.Jp2kDecoder
import kotlinx.coroutines.launch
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
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal const val MAX_PORTRAIT_BYTES = 2 * 1024 * 1024

private fun endpoint(base: String, path: String, key: String): HttpURLConnection? {
    val origin = URL(base)
    val url = URL(origin, path)
    if (origin.protocol != "https" || url.protocol != "https" ||
        url.host != origin.host || url.port != origin.port || url.userInfo != null
    ) return null
    return (url.openConnection() as HttpURLConnection).apply {
        setRequestProperty("X-Gate-Photo-Key", key)
        useCaches = false
        instanceFollowRedirects = false
        connectTimeout = 4000
        readTimeout = 5000
    }
}

private suspend fun savePhoto(base: String, path: String, photo: Bitmap, key: String): Boolean =
    withContext(Dispatchers.IO) {
        try {
            val output = java.io.ByteArrayOutputStream()
            if (!photo.compress(Bitmap.CompressFormat.JPEG, 90, output) ||
                output.size() > MAX_PORTRAIT_BYTES
            ) return@withContext false
            val connection = endpoint(base, path, key) ?: return@withContext false
            try {
                connection.requestMethod = "PUT"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "image/jpeg")
                connection.setFixedLengthStreamingMode(output.size())
                connection.outputStream.use { output.writeTo(it) }
                connection.responseCode in listOf(200, 201, 204)
            } finally {
                connection.disconnect()
            }
        } catch (_: java.io.IOException) {
            false
        }
    }

private fun fetchPhoto(base: String, path: String, key: String): ByteArray? {
    val connection = endpoint(base, path, key) ?: return null
    return try {
        if (connection.responseCode != 200 || connection.contentLengthLong > MAX_PORTRAIT_BYTES) return null
        connection.inputStream.use { input ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (output.size() + count > MAX_PORTRAIT_BYTES) return null
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        }
    } finally {
        connection.disconnect()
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

private data class Photos(val chip: Bitmap?, val ticket: Bitmap?)

@Composable
internal fun PortraitReview(state: CheckInUiState, onMatch: () -> Unit, onCancel: () -> Unit) {
    val ticket = state.validateResult?.ticket
    val chip = state.ceiReadResult?.portrait
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val destination = ticket?.passId?.takeIf { it.isNotBlank() }?.let {
        "/api/tickets/${android.net.Uri.encode(it)}/photo"
    }
    var input by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    val path = destination?.takeIf { key.isNotEmpty() }
    val secure = state.apiBaseUrl.startsWith("https://", ignoreCase = true)
    var saving by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf<Boolean?>(null) }
    val photos by produceState<Photos?>(null, chip, path, state.apiBaseUrl, key) {
        value = null
        value = withContext(Dispatchers.IO) {
            suspend fun load(fromChip: Boolean, source: () -> ByteArray?): Bitmap? = try {
                source()?.let { decodePortrait(context, it, fromChip) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            Photos(load(true) { chip }, load(false) { path?.let { fetchPhoto(state.apiBaseUrl, it, key) } })
        }
    }
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Check attendee photo", style = MaterialTheme.typography.titleLarge)
        Text(ticket?.fullName?.ifBlank { null } ?: state.ceiReadResult?.fullName.orEmpty())
        if (secure && destination != null && !saving) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                label = { Text("Photo access key") },
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                singleLine = true,
                trailingIcon = {
                    TextButton(onClick = { key = input }, enabled = input.isNotBlank()) { Text("Load") }
                }
            )
        }
        val result = photos
        if (result == null) {
            CircularProgressIndicator()
            Text("Loading photos…")
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Document")
                    val image = result.chip
                    if (image != null) {
                        Image(image.asImageBitmap(), "Chip portrait", Modifier.fillMaxWidth().height(200.dp))
                    } else {
                        Text("Check the original document photo in person.")
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text("Precheck")
                    val image = result.ticket
                    if (image != null) {
                        Image(image.asImageBitmap(), "Precheck photo", Modifier.fillMaxWidth().height(200.dp))
                    } else {
                        Text(if (!secure) "Photo access requires HTTPS" else "No photo available")
                    }
                }
            }
            Text("Compare the attendee with the original ID and all available photos before issuing a wristband.")
            if (result.chip != null && destination != null && saved != true) {
                if (secure && key.isNotBlank()) {
                    Button(
                        enabled = !saving,
                        onClick = {
                            saving = true
                            scope.launch {
                                saved = savePhoto(state.apiBaseUrl, destination, result.chip, key)
                                saving = false
                                if (saved == true) onMatch()
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (saving) "Saving…" else "Match confirmed · Save ID photo for future visits")
                    }
                    if (saved == false) Text("Photo save failed. Retry or continue without saving.")
                } else {
                    Text("Chip photo is temporary. HTTPS and photo access are required to save it.")
                }
            }
            Button(onClick = onMatch, enabled = !saving, modifier = Modifier.fillMaxWidth()) {
                Text("Match confirmed · Continue without saving")
            }
        }
        OutlinedButton(onClick = onCancel, enabled = !saving, modifier = Modifier.fillMaxWidth()) {
            Text("Mismatch or cancel")
        }
    }
}
