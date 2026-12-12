package com.example.memelcscanare

import okhttp3.ConnectionPool
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

// Android's resolver may not see mDNS while the phone hosts the hotspot.
// Only the socket address changes. TLS still verifies the configured hostname.
internal val gateClient = OkHttpClient.Builder()
    .dns(object : Dns {
        override fun lookup(hostname: String): List<InetAddress> = try {
            Dns.SYSTEM.lookup(hostname)
        } catch (missing: UnknownHostException) {
            if (hostname != "hackstage-gate.local") throw missing
            listOf(InetAddress.getByName("10.59.92.224"))
        }
    })
    .followRedirects(false)
    // Drop idle connections before the gateway's keep-alive timeout during camera/NFC pauses.
    .connectionPool(ConnectionPool(5, 3, TimeUnit.SECONDS))
    .retryOnConnectionFailure(false)
    .connectTimeout(2500, TimeUnit.MILLISECONDS)
    .build()

internal fun executeGate(request: Request, timeoutMs: Int = 5000, client: OkHttpClient = gateClient): Response {
    val call = client.newCall(request)
    call.timeout().timeout(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
    return call.execute()
}

internal fun gateJson(url: String, payload: JSONObject? = null, timeoutMs: Int = 5000, client: OkHttpClient = gateClient): Response {
    val request = Request.Builder().url(url).header("Accept", "application/json")
    if (payload != null) {
        request.post(payload.toString().toRequestBody("application/json".toMediaType()))
    }
    return executeGate(request.build(), timeoutMs, client)
}
