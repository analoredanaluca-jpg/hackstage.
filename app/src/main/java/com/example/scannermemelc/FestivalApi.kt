package com.example.scannermemelc

import android.nfc.NdefRecord
import android.nfc.Tag
import android.nfc.tech.Ndef
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

internal val DEFAULT_SERVER = BuildConfig.GATE_URL.ifBlank { "http://10.59.92.224:8000" }

internal fun validServer(value: String): Boolean = runCatching {
    val uri = URI(value)
    uri.scheme in listOf("http", "https") && uri.host != null &&
        uri.userInfo == null && uri.query == null && uri.fragment == null &&
        uri.path.isEmpty() && (uri.port == -1 || uri.port in 1..65535)
}.getOrDefault(false)

internal data class Lookup(val query: String? = null, val uid: String? = null)
internal data class ResultCard(val status: ScanStatus, val holder: TicketHolder? = null)

internal fun readTag(tag: Tag): Lookup {
    val uid = tag.id?.joinToString("") { "%02X".format(it) }?.ifEmpty { null }

    val records = Ndef.get(tag)?.cachedNdefMessage?.records.orEmpty()
    val text = records.firstNotNullOfOrNull { record ->
        val bytes = record.payload
        val decoded = when {
            bytes.isEmpty() || bytes.size > 512 -> null
            record.tnf == NdefRecord.TNF_WELL_KNOWN &&
                record.type.contentEquals(NdefRecord.RTD_TEXT) -> {
                val header = bytes[0].toInt()
                val offset = 1 + (header and 63)
                val encoding = if (header and 128 == 0) Charsets.UTF_8 else Charsets.UTF_16
                if (offset >= bytes.size) null else String(bytes, offset, bytes.size - offset, encoding)
            }
            record.toMimeType() == "text/plain" || record.tnf == NdefRecord.TNF_UNKNOWN ->
                String(bytes, Charsets.UTF_8)
            else -> null
        }
        decoded?.trim()?.takeIf { it.isNotEmpty() }
    }
    // A signed band payload is not a ticket query. Look up the physical UID.
    return if (text != null && text.matches(Regex("[A-Za-z0-9._-]{1,128}"))) {
        Lookup(query = text, uid = uid)
    } else Lookup(uid = uid)
}

private class ServerError : IOException()

internal class FestivalApi(val server: String, cacheFile: File? = null) {
    private val cache = cacheFile?.let { TicketCache(it, server) }
    val ticketCount get() = cache?.count()
    fun clearCache() = cache?.clear() == true

    @Synchronized
    fun sync(): Boolean = try {
        requireNotNull(cache).refresh {
            JSONArray(request("/api/tickets") ?: throw ServerError())
        }
    } catch (_: IOException) {
        false
    } catch (_: JSONException) {
        false
    } catch (_: SecurityException) {
        false
    }

    private fun request(path: String, body: JSONObject? = null): String? {
        val connection = URL(server + path).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = if (path == "/health") 1500 else 2500
            connection.readTimeout = when (path) {
                "/health" -> 1500
                "/api/tickets" -> 10000
                else -> 3500
            }
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.setRequestProperty("Accept", "application/json")
            if (body != null) {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            return when (connection.responseCode) {
                200 -> connection.inputStream.bufferedReader().use { it.readText() }
                404 -> null
                else -> throw ServerError()
            }
        } finally {
            connection.disconnect()
        }
    }

    fun healthy(): Boolean = runCatching { request("/health")?.let { JSONObject(it) }?.getBoolean("ok") == true }
        .getOrDefault(false)

    // Never wait for health or a full snapshot before the first attempt.
    suspend fun scan(input: Lookup, waitForNetwork: suspend (Long) -> Unit): ResultCard {
        val started = System.nanoTime()
        var result = withContext(Dispatchers.IO) { lookup(input) }
        for (pause in listOf(400L, 1_200L, 3_600L)) {
            if (result.status != ScanStatus.Offline && result.status != ScanStatus.ServerError) break
            val remaining = 5_500L - (System.nanoTime() - started) / 1_000_000L
            if (remaining <= 0L) break
            waitForNetwork(minOf(pause, remaining))
            result = withContext(Dispatchers.IO) { lookup(input) }
        }
        return result
    }

    fun lookup(input: Lookup): ResultCard = try {
        cache?.find(input) ?: resolve(input)
    } catch (_: ServerError) {
        ResultCard(ScanStatus.ServerError)
    } catch (_: IOException) {
        ResultCard(ScanStatus.Offline)
    } catch (_: JSONException) {
        ResultCard(ScanStatus.InvalidResponse)
    } catch (_: SecurityException) {
        ResultCard(ScanStatus.Offline)
    }

    private fun resolve(input: Lookup): ResultCard {
        if (input.query != null) {
            val data = request("/api/validate", JSONObject().put("query", input.query))?.let { JSONObject(it) }
            if (data != null) {
                val status = when {
                    data.getBoolean("needs_guardian") -> ScanStatus.Guardian
                    data.getBoolean("allowed") -> ScanStatus.Success
                    else -> ScanStatus.Denied
                }
                return ResultCard(status, data.optJSONObject("ticket")?.toHolder()
                    ?: if (status == ScanStatus.Success) throw JSONException("Missing ticket") else null)
            }
        }
        val uid = input.uid ?: return ResultCard(
            if (input.query == null) ScanStatus.Failure else ScanStatus.Unknown
        )
        val band = request("/api/band/$uid")?.let { JSONObject(it) } ?: return ResultCard(ScanStatus.Unknown)
        if (!band.getString("wristband_uid").equals(uid, ignoreCase = true)) {
            return ResultCard(ScanStatus.InvalidResponse)
        }
        val active = band.getString("state") == "ACTIVE" && band.getString("status") == "CHECKED_IN"
        return ResultCard(if (active) ScanStatus.Active else ScanStatus.Denied, band.toHolder())
    }
}


