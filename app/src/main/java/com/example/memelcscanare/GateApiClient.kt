package com.example.memelcscanare

import com.example.scannermemelc.ServerVersionCheck
import com.example.scannermemelc.parseServerVersionResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class HealthCheckResult(
    val ok: Boolean,
    val detail: String,
    val versionCheck: ServerVersionCheck? = null
)

object GateApiClient {

    private fun normalizeBaseUrl(baseUrl: String): String {
        val trimmed = baseUrl.trim().trimEnd('/')
        return if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "http://$trimmed"
        }
    }

    suspend fun checkHealth(baseUrl: String): HealthCheckResult = withContext(Dispatchers.IO) {
        val cleanUrl = normalizeBaseUrl(baseUrl)
        val urlString = "$cleanUrl/health"
        try {
            var failureMessage: String? = null
            val healthJson: JSONObject? = gateJson(urlString, timeoutMs = 3500).use { response ->
                val raw = response.body?.string().orEmpty()
                val json: JSONObject? = runCatching { JSONObject(raw) }.getOrNull()
                if (response.isSuccessful && json?.optBoolean("ok") == true) {
                    json
                } else {
                    failureMessage = "Health check failed (HTTP ${response.code})"
                    null
                }
            }
            if (healthJson == null) {
                return@withContext HealthCheckResult(false, failureMessage ?: "Health check failed")
            }
            val healthApiVersion = healthJson.optString("api_version").ifBlank { null }
                ?: healthJson.optString("version").ifBlank { null }
            val versionCheck = runCatching {
                gateJson("$cleanUrl/api/version", timeoutMs = 2500).use { verResponse ->
                    parseServerVersionResponse(
                        statusCode = verResponse.code,
                        body = verResponse.body?.string(),
                        healthApiVersion = healthApiVersion
                    )
                }
            }.getOrNull()
            HealthCheckResult(true, "Connected to $cleanUrl", versionCheck)
        } catch (e: Exception) {
            HealthCheckResult(false, e.localizedMessage ?: "Connection failed")
        }
    }

    suspend fun fetchTickets(baseUrl: String): Result<List<TicketInfo>> = withContext(Dispatchers.IO) {
        val cleanUrl = normalizeBaseUrl(baseUrl)
        val raw = getRaw("$cleanUrl/api/tickets")
            ?: return@withContext Result.failure(IllegalStateException("Unable to reach $cleanUrl/api/tickets"))
        runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    add(parseTicket(array.getJSONObject(i)))
                }
            }
        }
    }

    fun hasPortrait(
        baseUrl: String,
        documentNumber: String,
        fullName: String = "",
        dob: String = ""
    ): Boolean? {
        val base = normalizeBaseUrl(baseUrl)
        val payload = JSONObject().put("cei_ref", documentNumber)
        if (base.startsWith("https://") && fullName.isNotBlank() && dob.isNotBlank()) {
            payload.put("full_name", fullName).put("dob", dob)
        }
        val response = postJson("$base/api/tickets/portrait-status", payload, 1200)
        (response.opt("has_thumbnail") as? Boolean)?.let { return it }
        // A timeout or an unsupported gateway is not evidence that the photo is missing.
        if (response.optInt("_http_status") !in listOf(403, 404, 405)) return null
        val snapshot = getRaw("${normalizeBaseUrl(baseUrl)}/api/tickets", 2200) ?: return null
        return runCatching { snapshotHasPortrait(JSONArray(snapshot), documentNumber) }.getOrNull()
    }

    internal fun snapshotHasPortrait(tickets: JSONArray, documentNumber: String): Boolean {
        if (documentNumber.isBlank()) return false
        for (i in 0 until tickets.length()) {
            val row = tickets.getJSONObject(i)
            if (!row.isNull("cei_ref") && documentNumber.equals(row.optString("cei_ref"), true)) {
                return row.optInt("has_thumbnail") == 1 || row.optBoolean("has_thumbnail")
            }
        }
        return false
    }

    suspend fun validate(
        baseUrl: String,
        query: String,
        scanId: String = java.util.UUID.randomUUID().toString(),
        documentOnly: Boolean = false
    ): ValidateResult = withContext(Dispatchers.IO) {
        val cleanUrl = normalizeBaseUrl(baseUrl)
        val payload = JSONObject().apply {
            put("query", query)
            put("scan_id", scanId)
            put("document_only", documentOnly)
        }

        val response = postJson("$cleanUrl/api/validate", payload)
        if (response.optBoolean("_http_error", false)) {
            val detail = response.optString(
                "detail",
                response.optString("reason", response.optString("message", "Validation failed"))
            )
            return@withContext ValidateResult(
                allowed = false,
                needsGuardian = false,
                reason = detail,
                ticket = null,
                httpStatus = response.optInt("_http_status"),
                isHttpError = true
            )
        }

        val allowed = response.optBoolean("allowed", false)
        val needsGuardian = response.optBoolean("needs_guardian", false)
        val reason = response.optString(
            "reason",
            if (allowed) "Valid for wristband binding" else "Entry blocked"
        )
        val ticketJson = response.optJSONObject("ticket")
        val ticket = ticketJson?.let { parseTicket(it) }

        ValidateResult(
            allowed = allowed,
            needsGuardian = needsGuardian,
            reason = reason,
            ticket = ticket,
            supportsQueue = ticketJson?.has("face_job") == true,
            faceJob = ticketJson?.optString("face_job")?.takeUnless { it == "null" },
            supportsPrecheck = ticketJson?.has("precheck_revision") == true,
            precheckRevision = ticketJson?.optString("precheck_revision")
                ?.takeIf { it.matches(Regex("[a-f0-9]{32}")) },
            supportsFace = ticketJson?.optString("face_model") == FACE_MODEL,
            isHttpError = false
        )
    }

    suspend fun precheckFace(
        baseUrl: String,
        ticket: TicketInfo,
        photoHash: String,
        template: ByteArray
    ): Boolean = withContext(Dispatchers.IO) {
        val base = normalizeBaseUrl(baseUrl)
        require(base.startsWith("https://") && template.size == 320)
        val payload = JSONObject().apply {
            put("pass_id", ticket.passId)
            put("cei_ref", ticket.ceiRef)
            put("model", FACE_MODEL)
            put("photo_sha256", photoHash)
            put("face_int5", template.b64())
        }
        postJson("$base/api/tickets/precheck-face", payload).optBoolean("prechecked")
    }

    fun bindWristbandBlocking(
        baseUrl: String,
        passId: String,
        wristbandUid: String,
        deviceId: String = "SCANNER-1",
        guardianOverride: Boolean = false,
        faceTemplate: ByteArray? = null,
        capacity: Int,
        precheckRevision: String? = null
    ): BindResult {
        val cleanUrl = normalizeBaseUrl(baseUrl)
        val payload = JSONObject().apply {
            put("pass_id", passId)
            put("wristband_uid", wristbandUid)
            put("format", 2)
            put("capacity", capacity)
            put("device_id", deviceId)
            put("guardian_override", guardianOverride)
            if (faceTemplate != null || precheckRevision != null) {
                require(cleanUrl.startsWith("https://"))
                put("model", FACE_MODEL)
                if (faceTemplate != null) {
                    require(faceTemplate.size == 320 && precheckRevision == null)
                    put("face_int5", faceTemplate.b64())
                } else {
                    put("precheck_revision", precheckRevision)
                }
            }
        }

        val route = if (faceTemplate == null && precheckRevision == null) "/api/band/raw-bind" else "/api/band/raw-face-bind"
        val response = postJson(cleanUrl + route, payload, timeoutMs = 4000)
        val isError = response.optBoolean("_http_error", false)
        val ok = !isError && response.optBoolean("ok", false) && response.optInt("format") == 2
        val returnedPassId = response.optString("pass_id")
        val returnedUid = response.optString("wristband_uid")
        val nfcPayload = response.optString("nfc_payload", "")
        val message = if (ok) {
            "Wristband bound and checked in"
        } else if (response.optInt("_http_status") in listOf(403, 404, 405)) {
            "RAW v2 unavailable. Update both the API and gateway."
        } else {
            response.opt("detail") as? String ?: response.optString("message", "Bind failed")
        }

        return BindResult(
            ok = ok,
            passId = returnedPassId,
            wristbandUid = returnedUid,
            nfcPayload = nfcPayload,
            bandDigest = response.optString("band_digest"),
            rejected = isError && response.optInt("_http_status") in 400..499,
            message = message
        )
    }

    suspend fun registerTicket(
        baseUrl: String,
        ceiRef: String,
        fullName: String,
        dob: String,
        tier: String,
        guardianVerified: Boolean,
        ticketCode: String,
        deviceId: String = "SCANNER-1"
    ): RegisterTicketResult = withContext(Dispatchers.IO) {
        val cleanUrl = normalizeBaseUrl(baseUrl)
        val payload = JSONObject().apply {
            put("cei_ref", ceiRef.trim())
            put("full_name", fullName.trim())
            put("dob", dob.trim())
            put("tier", tier.trim())
            put("guardian_verified", guardianVerified)
            put("ticket_code", ticketCode.trim())
            put("require_issued", true)
            put("device_id", deviceId)
        }

        val response = postJson("$cleanUrl/api/tickets/register", payload)
        if (response.optBoolean("_http_error", false)) {
            val detail = response.optString(
                "detail",
                response.optString("reason", response.optString("message", "Registration failed"))
            )
            return@withContext RegisterTicketResult(
                ok = false,
                message = detail,
                ticket = null
            )
        }

        val ticketJson = response.optJSONObject("ticket") ?: response.takeIf { it.has("pass_id") }
        val ticket = ticketJson?.let { parseTicket(it) }
        val ok = response.optBoolean("ok", ticket != null)
        val message = response.optString("message", if (ok) "Ticket registered" else "Registration failed")

        RegisterTicketResult(
            ok = ok,
            message = message,
            ticket = ticket
        )
    }

    private fun parseTicket(obj: JSONObject): TicketInfo = TicketInfo(
        passId = obj.optString("pass_id", ""),
        ticketCode = obj.optString("ticket_code", ""),
        ceiRef = obj.optString("cei_ref", ""),
        fullName = obj.optString("full_name", ""),
        dob = obj.optString("dob", ""),
        ageBand = obj.optString("age_band", "ADULT_18_PLUS"),
        tier = obj.optString("tier", "GA"),
        status = obj.optString("status", ""),
        guardianVerified = obj.optInt("guardian_verified", 0),
        scansToday = obj.optInt("scans_today", -1).takeIf { it >= 0 },
        photoUrl = obj.optString("photo_url").takeIf { it.isNotBlank() && it != "null" },
        wristbandUid = obj.optString("wristband_uid", "").takeIf { it.isNotBlank() && it != "null" }
    )

    private fun getRaw(urlString: String, timeoutMs: Int = 3500): String? = try {
        gateJson(urlString, timeoutMs = timeoutMs).use { if (it.isSuccessful) it.body?.string() else null }
    } catch (_: Exception) {
        null
    }

    private fun postJson(urlString: String, body: JSONObject, timeoutMs: Int = 5000): JSONObject = try {
        gateJson(urlString, body, timeoutMs).use { response ->
            val text = response.body?.string().orEmpty()
            val json = runCatching { JSONObject(text) }.getOrElse { JSONObject() }
            if (!response.isSuccessful) {
                json.put("_http_status", response.code)
                json.put("_http_error", true)
                if (!json.has("detail") && !json.has("message")) json.put("message", "HTTP ${response.code}")
            }
            json
        }
    } catch (e: Exception) {
        JSONObject().put("_http_error", true).put("message", e.localizedMessage ?: "Network error")
    }
}
