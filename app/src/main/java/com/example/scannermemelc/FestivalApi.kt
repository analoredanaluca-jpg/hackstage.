package com.example.scannermemelc

import android.nfc.NdefRecord
import android.nfc.Tag
import android.nfc.tech.Ndef
import com.example.memelcscanare.gateJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URI
import java.util.UUID

internal val DEFAULT_SERVER = BuildConfig.GATE_URL.ifBlank { "https://hackstage-gate.local:8443" }

internal fun validServer(value: String): Boolean = runCatching {
    val uri = URI(value)
    uri.scheme in listOf("http", "https") && uri.host != null &&
        uri.userInfo == null && uri.query == null && uri.fragment == null &&
        uri.path.isEmpty() && (uri.port == -1 || uri.port in 1..65535)
}.getOrDefault(false)

internal data class Lookup(val query: String? = null, val uid: String? = null)
internal data class ResultCard(
    val status: ScanStatus,
    val holder: TicketHolder? = null,
    val scansToday: Int? = null,
    val validated: Boolean = false
)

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
        val timeout = when (path) {
            "/health" -> 2500
            "/api/tickets" -> 10000
            else -> 3500
        }
        return gateJson(server + path, body, timeout).use {
            when (it.code) {
                200 -> it.body?.string() ?: throw ServerError()
                404 -> null
                else -> throw ServerError()
            }
        }
    }

    fun healthy(): Boolean = runCatching { request("/health")?.let { JSONObject(it) }?.getBoolean("ok") == true }
        .getOrDefault(false)

    // Never wait for health or a full snapshot before the first attempt.
    suspend fun scan(
        input: Lookup,
        onMatch: (ResultCard) -> Unit = {},
        waitForNetwork: suspend (Long) -> Unit
    ): ResultCard {
        val scanId = UUID.randomUUID().toString()
        val started = System.nanoTime()
        var result = withContext(Dispatchers.IO) { lookup(input, scanId) }
        for (pause in listOf(400L, 1_200L, 3_600L)) {
            if (result.status != ScanStatus.Offline && result.status != ScanStatus.ServerError) break
            val remaining = 5_500L - (System.nanoTime() - started) / 1_000_000L
            if (remaining <= 0L) break
            waitForNetwork(minOf(pause, remaining))
            result = withContext(Dispatchers.IO) { lookup(input, scanId) }
        }
        onMatch(result)
        val holder = result.holder
        // Live validation counts once already. Cache hits and band GETs are read-only.
        if (holder != null && !result.validated) {
            val count = withContext(Dispatchers.IO) {
                try {
                    val ticket = validate(holder.passId, scanId)?.optJSONObject("ticket")
                    if (ticket?.optString("pass_id") == holder.passId) ticket.today() else null
                } catch (_: IOException) {
                    null
                } catch (_: JSONException) {
                    null
                } catch (_: SecurityException) {
                    null
                }
            }
            return result.copy(scansToday = count)
        }
        return result
    }

    private fun validate(query: String, scanId: String): JSONObject? =
        request("/api/validate", JSONObject().put("query", query).put("scan_id", scanId))
            ?.let { JSONObject(it) }

    private fun JSONObject.today() = optInt("scans_today", -1).takeIf { it >= 0 }

    fun lookup(input: Lookup, scanId: String = UUID.randomUUID().toString()): ResultCard = try {
        cache?.find(input) ?: resolve(input, scanId)
    } catch (_: ServerError) {
        ResultCard(ScanStatus.ServerError)
    } catch (_: IOException) {
        ResultCard(ScanStatus.Offline)
    } catch (_: JSONException) {
        ResultCard(ScanStatus.InvalidResponse)
    } catch (_: SecurityException) {
        ResultCard(ScanStatus.Offline)
    }

    private fun resolve(input: Lookup, scanId: String): ResultCard {
        if (input.query != null) {
            val data = validate(input.query, scanId)
            if (data != null) {
                val status = when {
                    data.getBoolean("needs_guardian") -> ScanStatus.Guardian
                    data.getBoolean("allowed") -> ScanStatus.Success
                    else -> ScanStatus.Denied
                }
                val ticket = data.optJSONObject("ticket")
                if (ticket == null && status == ScanStatus.Success) throw JSONException("Missing ticket")
                return ResultCard(status, ticket?.toHolder(), ticket?.today(), validated = true)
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


