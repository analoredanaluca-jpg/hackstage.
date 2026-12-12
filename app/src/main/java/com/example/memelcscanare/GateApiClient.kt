package com.example.memelcscanare

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

data class HealthCheckResult(
    val ok: Boolean,
    val detail: String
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
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 3500
                readTimeout = 3500
                setRequestProperty("Accept", "application/json")
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.let {
                BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { reader -> reader.readText() }
            }.orEmpty()
            if (code !in 200..299) {
                return@withContext HealthCheckResult(false, "HTTP $code from $urlString")
            }
            val ok = runCatching { JSONObject(body).optBoolean("ok", false) }.getOrDefault(false)
            if (ok) {
                HealthCheckResult(true, "Connected to $cleanUrl")
            } else {
                HealthCheckResult(false, "Unexpected /health response: $body")
            }
        } catch (e: Exception) {
            HealthCheckResult(
                ok = false,
                detail = "${e.javaClass.simpleName}: ${e.localizedMessage ?: "Connection failed"} ($urlString)"
            )
        } finally {
            connection?.disconnect()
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

    suspend fun validate(
        baseUrl: String,
        query: String
    ): ValidateResult = withContext(Dispatchers.IO) {
        val cleanUrl = normalizeBaseUrl(baseUrl)
        val payload = JSONObject().apply {
            put("query", query)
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
            isHttpError = false
        )
    }

    fun bindWristbandBlocking(
        baseUrl: String,
        passId: String,
        wristbandUid: String,
        deviceId: String = "SCANNER-1",
        guardianOverride: Boolean = false
    ): BindResult {
        val cleanUrl = normalizeBaseUrl(baseUrl)
        val payload = JSONObject().apply {
            put("pass_id", passId)
            put("wristband_uid", wristbandUid)
            put("device_id", deviceId)
            put("guardian_override", guardianOverride)
        }

        val response = postJson("$cleanUrl/api/bind", payload, timeoutMs = 4000)
        val isError = response.optBoolean("_http_error", false)
        val ok = !isError && response.optBoolean("ok", false)
        val returnedPassId = response.optString("pass_id", passId)
        val returnedUid = response.optString("wristband_uid", wristbandUid)
        val nfcPayload = response.optString("nfc_payload", "")
        val message = if (ok) {
            "Wristband bound and checked in"
        } else {
            response.optString("detail", response.optString("message", "Bind failed"))
        }

        return BindResult(
            ok = ok,
            passId = returnedPassId,
            wristbandUid = returnedUid,
            nfcPayload = nfcPayload,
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
        photoUrl = obj.optString("photo_url").takeIf { it.isNotBlank() && it != "null" },
        wristbandUid = obj.optString("wristband_uid", "").takeIf { it.isNotBlank() && it != "null" }
    )

    private fun getJson(urlString: String): JSONObject? {
        val raw = getRaw(urlString) ?: return null
        return runCatching { JSONObject(raw) }.getOrNull()
    }

    private fun getRaw(urlString: String, timeoutMs: Int = 3500): String? {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                setRequestProperty("Accept", "application/json")
            }
            if (connection.responseCode !in 200..299) return null
            BufferedReader(InputStreamReader(connection.inputStream, Charsets.UTF_8)).use { it.readText() }
        } catch (_: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun postJson(urlString: String, body: JSONObject, timeoutMs: Int = 5000): JSONObject {
        var connection: HttpURLConnection? = null
        return try {
            val url = URL(urlString)
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json")
            }

            OutputStreamWriter(connection.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(body.toString())
                writer.flush()
            }

            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.let {
                BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { reader -> reader.readText() }
            }.orEmpty()

            val json = runCatching { JSONObject(text) }.getOrElse { JSONObject() }
            if (code !in 200..299) {
                json.put("_http_status", code)
                json.put("_http_error", true)
                if (!json.has("detail") && !json.has("message")) {
                    json.put("message", "HTTP $code: ${text.ifBlank { connection.responseMessage }}")
                }
            }
            json
        } catch (e: Exception) {
            JSONObject().apply {
                put("_http_error", true)
                put("message", e.localizedMessage ?: "Network error")
            }
        } finally {
            connection?.disconnect()
        }
    }
}
