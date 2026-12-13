package com.example.scannermemelc

import android.nfc.NdefRecord
import android.nfc.Tag
import ro.hackstage.band.RawBand
import ro.hackstage.band.readRaw
import ro.hackstage.band.legacyPrefix
import ro.hackstage.band.legacyTicket
import ro.hackstage.band.validLegacyTicket
import android.nfc.tech.Ndef
import com.example.memelcscanare.gateJson
import com.example.memelcscanare.gateClient
import okhttp3.OkHttpClient
import com.example.memelcscanare.BandBinding
import com.example.memelcscanare.FaceCheck
import com.example.memelcscanare.SEALED_SIZE
import com.example.memelcscanare.isFaceRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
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

internal data class Lookup(val query: String? = null, val uid: String? = null, val face: BandBinding? = null,
    val raw: RawBand? = null, val damaged: Boolean = false) {
    fun faceCheck(server: String, result: ResultCard): FaceCheck? {
        if (raw != null) {
            if (uid == null || !server.startsWith("https://") || result.status != ScanStatus.Active ||
                raw.passId != result.holder?.passId || raw.digest != result.bandDigest) return null
            return FaceCheck(server, raw.passId, uid, raw.face ?: return null)
        }
        val binding = face ?: return null
        if (result.status != ScanStatus.Active || result.holder?.passId != binding.passId ||
            uid == null || !binding.matches(uid) || !server.startsWith("https://")) return null
        return FaceCheck(server, binding.passId, uid, binding.face?.payload ?: return null)
    }
}
internal data class ResultCard(
    val status: ScanStatus,
    val holder: TicketHolder? = null,
    val scansToday: Int? = null,
    val scanIn: Int? = null,
    val scanOut: Int? = null,
    val queued: Boolean = false,
    val bandDigest: String? = null,
    val thumbnail: ByteArray? = null
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ResultCard) return false
        return status == other.status && holder == other.holder &&
            scansToday == other.scansToday && scanIn == other.scanIn &&
            scanOut == other.scanOut && queued == other.queued &&
            bandDigest == other.bandDigest && thumbnail.contentEquals(other.thumbnail)
    }

    override fun hashCode(): Int {
        var result = status.hashCode()
        result = 31 * result + (holder?.hashCode() ?: 0)
        result = 31 * result + (scansToday ?: 0)
        result = 31 * result + (scanIn ?: 0)
        result = 31 * result + (scanOut ?: 0)
        result = 31 * result + queued.hashCode()
        result = 31 * result + (bandDigest?.hashCode() ?: 0)
        result = 31 * result + (thumbnail?.contentHashCode() ?: 0)
        return result
    }
}

internal fun readTag(tag: Tag): Lookup {
    val uid = tag.id?.joinToString("") { "%02X".format(it) }?.ifEmpty { null }

    return bandLookup(uid, Ndef.get(tag)?.cachedNdefMessage?.records.orEmpty())
}

internal fun bandLookup(uid: String?, records: Array<out NdefRecord>): Lookup {
    try {
        readRaw(uid.orEmpty(), records)?.let { return Lookup(uid = uid, raw = it) }
    } catch (_: Exception) {
        return Lookup(damaged = true)
    }
    val prefix = legacyPrefix(records)
    if (prefix > 0) {
        val payload = records.getOrNull(prefix)?.let(::legacyTicket)
        if (payload == null || !validLegacyTicket(payload, uid.orEmpty())) return Lookup(damaged = true)
        return bandLookup(uid, records.copyOfRange(prefix, records.size))
    }
    // Never fall back to UID-only admission for a stripped or damaged profile band.
    if (records.firstOrNull()?.let { it.tnf == NdefRecord.TNF_WELL_KNOWN &&
            it.type.contentEquals(NdefRecord.RTD_URI) } == true) return Lookup(damaged = true)
    if (records.firstOrNull()?.tnf == NdefRecord.TNF_UNKNOWN &&
        records.first().payload.any { it.toInt() !in 32..126 }) return Lookup(damaged = true)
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
    val storedUid = text?.split('|')?.getOrNull(3)
    if (!storedUid.isNullOrBlank() && !storedUid.equals(uid, true)) return Lookup(damaged = true)
    return if (text != null && text.matches(Regex("[A-Za-z0-9._-]{1,128}"))) {
        Lookup(query = text, uid = uid)
    } else {
        val face = records.filter(::isFaceRecord).singleOrNull()?.takeIf { it.payload.size == SEALED_SIZE }
        val binding = if (uid != null && face != null && text != null) {
            BandBinding(uid, text.substringBefore('|'), text, face).takeIf { it.matches(uid) }
        } else null
        Lookup(uid = uid, face = binding)
    }
}

private class ServerError(val code: Int = 0) : IOException()

internal class FestivalApi(
    val server: String,
    private val cacheFile: File? = null,
    private val onQueued: () -> Unit = {},
    private val route: () -> OkHttpClient = { gateClient }
) {
    private val cache = cacheFile?.let { TicketCache(it, server) }
    private val queue = cacheFile?.let { ScanQueue(it, server) }
    val rejectedCount get() = queue?.rejectedCount() ?: 0
    fun retryRejected() {
        queue?.retryRejected()
        if (pendingCount > 0) onQueued()
    }
    val pendingCount get() = queue?.size() ?: 0
    val lastSync get() = cacheFile?.lastModified() ?: 0L
    val ticketCount get() = cache?.count()
    fun clearCache() = cache?.clear() == true

    @Synchronized
    fun sync(): Boolean = try {
        val withPhotos = server.startsWith("https://", ignoreCase = true)
        requireNotNull(cache).refresh { cursor ->
            val path = if (withPhotos) "/api/tickets?since=$cursor&photos=1" else "/api/tickets?since=$cursor"
            try {
                request(path) ?: throw ServerError()
            } catch (e: ServerError) {
                if (withPhotos && e.code in listOf(400, 403)) {
                    request("/api/tickets?since=$cursor") ?: throw ServerError()
                } else {
                    throw e
                }
            }
        }
    } catch (_: IOException) {
        false
    } catch (_: JSONException) {
        false
    } catch (_: SecurityException) {
        false
    }

    private fun request(path: String, body: JSONObject? = null): String? {
        val timeout = when (path.substringBefore('?')) {
            "/api/tickets" -> 10000
            else -> 3500
        }
        return gateJson(server + path, body, timeout, route()).use {
            when (it.code) {
                200 -> it.body?.string() ?: throw ServerError()
                404 -> null
                else -> throw ServerError(it.code)
            }
        }
    }

    fun healthy(client: OkHttpClient = route()): Boolean = runCatching {
        gateJson(server + "/health", timeoutMs = 2500, client = client).use {
            it.isSuccessful && it.body?.string()?.let { json -> JSONObject(json).getBoolean("ok") } == true
        }
    }.getOrDefault(false)

    data class ServerProbeResult(val healthy: Boolean, val version: ServerVersionCheck? = null)

    fun probeVersion(client: OkHttpClient = route()): ServerProbeResult {
        val healthJson: JSONObject = runCatching {
            gateJson(server + "/health", timeoutMs = 2500, client = client).use { response ->
                if (!response.isSuccessful) null
                else response.body?.string()?.let { raw -> JSONObject(raw) }?.takeIf { json -> json.optBoolean("ok") }
            }
        }.getOrNull() ?: return ServerProbeResult(healthy = false)

        val healthApiVersion = healthJson.optString("api_version").ifBlank { null }
            ?: healthJson.optString("version").ifBlank { null }
        val versionCheck = runCatching {
            gateJson(server + "/api/version", timeoutMs = 2500, client = client).use {
                parseServerVersionResponse(
                    statusCode = it.code,
                    body = it.body?.string(),
                    healthApiVersion = healthApiVersion
                )
            }
        }.getOrNull()
        return ServerProbeResult(healthy = true, version = versionCheck)
    }

    // Never wait for health or a full snapshot before the first attempt.
    suspend fun scan(
        input: Lookup,
        waitForNetwork: suspend (Long) -> Unit
    ): ResultCard {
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

    suspend fun confirm(passId: String, direction: ScanDirection, offline: Boolean): ResultCard =
        withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) {
            val scan = PendingScan(UUID.randomUUID().toString(), passId,
                System.currentTimeMillis() / 1000, direction)
            val saved = queue?.save(scan) == true
            if (saved) onQueued()
            val sent = if (offline && saved) null else send(scan)
            sent ?: ResultCard(ScanStatus.ServerError, queued = saved && queue?.contains(scan) == true)
        }

    private fun JSONObject.counts() = ResultCard(ScanStatus.Active, scansToday = today(),
        scanIn = optInt("scans_in_today"), scanOut = optInt("scans_out_today"))

    fun countsFor(passId: String): ResultCard? = runCatching {
        validate(passId)?.optJSONObject("ticket")?.takeIf { it.getString("pass_id") == passId }?.counts()
    }.getOrNull()

    // Foreground and worker retries share the same immutable action ID.
    private fun send(scan: PendingScan): ResultCard? {
        return try {
            val body = JSONObject().put("pass_id", scan.passId).put("scan_id", scan.id)
                .put("direction", scan.direction.name).put("scanned_at", scan.scannedAt)
            val response = JSONObject(request("/api/scans", body) ?: throw ServerError(404))
            val ticket = response.getJSONObject("ticket")
            if (ticket.getString("pass_id") != scan.passId || ticket.today() == null) return null
            queue?.remove(scan)
            ticket.counts()
        } catch (error: ServerError) {
            if (error.code in listOf(404, 409, 422)) queue?.reject(scan)
            null
        } catch (_: IOException) {
            null
        } catch (_: JSONException) {
            null
        } catch (_: SecurityException) {
            null
        }
    }

    suspend fun flushPending(continueUpload: () -> Boolean = { true }) = withContext(Dispatchers.IO) {
        for (scan in queue?.pending().orEmpty()) {
            ensureActive()
            if (!continueUpload()) break
            if (send(scan) == null && queue?.contains(scan) == true) break
        }
    }

    private fun validate(query: String): JSONObject? =
        request("/api/validate", JSONObject().put("query", query))?.let { JSONObject(it) }

    private fun JSONObject.today() = optInt("scans_today", -1).takeIf { it >= 0 }

    fun lookup(input: Lookup): ResultCard = try {
        if (input.damaged) ResultCard(ScanStatus.DamagedBand)
        else cache?.find(input) ?: resolve(input)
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
            val data = validate(input.query)
            if (data != null) {
                val status = when {
                    data.getBoolean("needs_guardian") -> ScanStatus.Guardian
                    data.getBoolean("allowed") -> ScanStatus.Success
                    else -> ScanStatus.Denied
                }
                val ticket = data.optJSONObject("ticket")
                if (ticket == null && status == ScanStatus.Success) throw JSONException("Missing ticket")
                val active = ticket?.optString("status") == "CHECKED_IN" && ticket.optString("band_state") == "ACTIVE"
                return ResultCard(if (active) ScanStatus.Active else status, ticket?.toHolder(), ticket?.today(),
                    ticket?.optInt("scans_in_today"), ticket?.optInt("scans_out_today"))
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
        val digest = band.optString("band_digest").ifEmpty { null }
        if (input.raw != null && (digest != input.raw.digest || input.raw.passId != band.getString("pass_id"))) {
            return ResultCard(ScanStatus.DamagedBand)
        }
        return ResultCard(if (active) ScanStatus.Active else ScanStatus.Denied, band.toHolder(), bandDigest = digest)
    }
}


