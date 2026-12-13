package com.example.memelcscanare

import android.content.Context
import com.example.scannermemelc.validServer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal fun CheckInUiState.canUseSavedFace() = canEnrollFace() ||
    (validateResult?.supportsFace == true && apiBaseUrl.startsWith("https://") && canCapturePrintedPortrait())

private fun faceJob(server: String, action: String, body: JSONObject): JSONObject {
    require(server.startsWith("https://") && validServer(server))
    return gateJson("$server/api/face-jobs/$action", body).use {
        check(it.isSuccessful)
        JSONObject(it.body?.string().orEmpty())
    }
}

internal suspend fun queuePortrait(server: String, ticket: TicketInfo, hash: String): Boolean =
    withContext(Dispatchers.IO) {
        try {
            faceJob(server, "queue", JSONObject().apply {
                put("pass_id", ticket.passId)
                put("cei_ref", ticket.ceiRef)
                put("photo_sha256", hash)
                put("consent", true)
            }).optBoolean("queued")
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

// The server owns the lease. A stopped phone needs no persistent biometric cache.
internal suspend fun processFaceQueue(context: Context, server: String) = withContext(Dispatchers.IO) {
    if (!server.startsWith("https://") || !validServer(server) || !ArcFace.available(context)) {
        return@withContext
    }
    while (currentCoroutineContext().isActive) {
        try {
            val job = faceJob(server, "claim", JSONObject().put("model", FACE_MODEL))
            if (!job.has("pass_id")) {
                delay(5000)
                continue
            }
            val photos = loadPhotos(context, server, job.getString("pass_id"))
            val image = checkNotNull(photos.ticket)
            job.put("photo_sha256", checkNotNull(photos.photoHash))
            job.put("model", FACE_MODEL)
            try {
                val packed = withContext(Dispatchers.Default) { ArcFace.embed(context, image) }
                job.put("face_int5", packed.b64())
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // A failed job stays visible for operator review and explicit retry.
            }
            faceJob(server, "finish", job)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            delay(15000)
        }
    }
}
