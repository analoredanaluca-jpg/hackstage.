package com.example.memelcscanare

import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.Tag
import android.nfc.tech.IsoDep
import android.nfc.tech.MifareUltralight
import android.nfc.tech.Ndef
import android.nfc.tech.NdefFormatable
import com.example.scannermemelc.isBrandRecord
import android.util.Base64
import ro.hackstage.band.RawBand
import ro.hackstage.band.extraOf
import ro.hackstage.band.isRaw
import ro.hackstage.band.publicProfile
import ro.hackstage.band.rawRecord
import ro.hackstage.band.rewriteMessage
import ro.hackstage.band.hasPublicMarker
import ro.hackstage.band.readRaw
import ro.hackstage.band.legacyPrefix
import ro.hackstage.band.legacyTicket
import ro.hackstage.band.publishedField
import ro.hackstage.band.profileMessage
import org.json.JSONObject
import java.io.IOException

internal data class BandBinding(val uid: String, val passId: String, val payload: String, val face: NdefRecord? = null) {
    fun matches(tagUid: String): Boolean {
        val fields = payload.split('|')
        return uid.equals(tagUid, true) && uid.isNotBlank() && passId.isNotBlank() &&
            fields.size == 5 && fields[0] == passId && fields[1] in listOf("A", "M") &&
            fields[2].isNotBlank() && fields[3].equals(uid, true) &&
            fields[4].matches(Regex("[0-9a-fA-F]{12}"))
    }
}

internal class BandProblem(message: String) : Exception(message)

internal data class RepairBinding(
    val uid: String,
    val passId: String,
    val payload: String,
    val staged: Boolean = false
) {
    fun raw() = RawBand.decode(uid, Base64.decode(payload, Base64.NO_WRAP))
}

internal fun BindResult.rawBand(uid: String, pass: String): RawBand {
    require(ok && wristbandUid.equals(uid, true) && passId == pass) { "Binding mismatch. Inspect the band." }
    val raw = RepairBinding(uid, pass, nfcPayload).raw()
    require(raw.passId == pass && raw.digest == bandDigest) { "Invalid RAW binding. Inspect the band." }
    return raw
}

private fun stagedBinding(server: String, uid: String): RepairBinding? {
    if (!server.startsWith("https://")) return null
    gateJson("$server/api/face-jobs/stage", JSONObject().put("wristband_uid", uid)).use { response ->
        if (response.code in listOf(403, 404, 405)) return null
        if (!response.isSuccessful) throw BandProblem("Cannot check queued encodings. Inspect again.")
        val json = JSONObject(response.body?.string().orEmpty())
        if (!json.has("nfc_payload")) return null
        val binding = RepairBinding(uid, json.getString("pass_id"), json.getString("nfc_payload"), true)
        val raw = binding.raw()
        require(json.getString("wristband_uid").equals(uid, true) && raw.face != null &&
            raw.passId == binding.passId && raw.digest == json.getString("band_digest"))
        return binding
    }
}

private fun confirmFaceSync(server: String, binding: RepairBinding, report: BandReport): BandReport {
    if (!binding.staged || !report.verified) return report
    val confirmed = runCatching {
        val body = JSONObject().put("wristband_uid", binding.uid).put("band_digest", binding.raw().digest)
        gateJson("$server/api/face-jobs/confirm", body).use {
            it.isSuccessful && JSONObject(it.body?.string().orEmpty()).optBoolean("confirmed")
        }
    }.getOrDefault(false)
    return if (confirmed) BandReport("Face synced and wristband verified.", verified = true)
    else BandReport("Band written. Server confirmation pending. Inspect this band again before use.")
}

internal fun getRepairBinding(server: String, uid: String): RepairBinding {
    try {
        stagedBinding(server, uid)?.let { return it }
        gateJson("$server/api/band/raw-repair", JSONObject().put("format", 2).put("wristband_uid", uid)).use { response ->
            val json = JSONObject(response.body?.string().orEmpty())
            when (response.code) {
                403, 405 -> throw BandProblem("RAW v2 repair unavailable. Update both the gate API and gateway.")
                404 -> throw BandProblem(if (json.optString("detail") == "Not Found")
                    "Update the gate API to enable repairs." else
                    "No wristband binding. Check the dashboard or use normal check-in for a new band.")
                409 -> throw BandProblem(json.optString("detail", "Inactive wristband. Check the dashboard."))
                200 -> {
                    val binding = RepairBinding(json.getString("wristband_uid"), json.getString("pass_id"),
                        json.getString("nfc_payload"))
                    if (json.optBoolean("ok") && json.optInt("format") == 2 && binding.uid.equals(uid, true)) {
                        val raw = binding.raw()
                        if (raw.passId == binding.passId && raw.digest == json.getString("band_digest")) return binding
                    }
                }
            }
            throw BandProblem("The server could not confirm this binding. No data written.")
        }
    } catch (_: IllegalArgumentException) {
        throw BandProblem("Invalid RAW response. No data written.")
    } catch (_: IOException) {
        throw BandProblem("Cannot reach the gate server. Check the connection and inspect again.")
    } catch (_: org.json.JSONException) {
        throw BandProblem("Unexpected server response. Check the gate API version.")
    }
}

internal data class RepairPlan(
    val binding: RepairBinding,
    val original: NdefMessage?,
    val replacement: NdefMessage,
    val format: Boolean
)

internal data class BandReport(
    val detail: String,
    val plan: RepairPlan? = null,
    val verified: Boolean = false
)

private fun ticketText(record: NdefRecord): String? {
    val bytes = record.payload
    if (record.tnf == NdefRecord.TNF_EMPTY) return ""
    if (record.toMimeType() == "text/plain" && record.tnf == NdefRecord.TNF_MIME_MEDIA) {
        return bytes.decodeToString().trim()
    }
    if (record.tnf != NdefRecord.TNF_WELL_KNOWN || !record.type.contentEquals(NdefRecord.RTD_TEXT)) return null
    if (bytes.isEmpty()) return ""
    val offset = (bytes[0].toInt() and 63) + 1
    if (offset >= bytes.size) return ""
    return String(bytes, offset, bytes.size - offset, if (bytes[0] < 0) Charsets.UTF_16 else Charsets.UTF_8).trim()
}

/** Only show the record structure. Untrusted card contents are not operator instructions. */
internal fun localBandStatus(uid: String, message: NdefMessage?): String {
    val records = message?.records.orEmpty()
    if (records.any(::isRaw)) {
        val raw = runCatching { readRaw(uid, records) }.getOrNull()
            ?: return "Unreadable RAW data · Check version, integrity and physical UID"
        return "RAW v2 · ${message!!.byteArrayLength} bytes used · ${raw.visits.countOneBits()} visits\n" +
            (if (raw.face != null) "Encrypted face present" else "No face enrollment") +
            " · ${raw.extras.size} extra fields" +
            (if (publicProfile(records) != null) " · Instagram tap link" else "")
    }
    val first = records.getOrNull(legacyPrefix(records))
    val ticket = when {
        first == null || isBrandRecord(first) || isFaceRecord(first) -> ""
        else -> ticketText(first)
    }
    val fields = ticket.orEmpty().split('|')
    val status = when {
        ticket == null -> "Unknown first record"
        ticket.isEmpty() -> "No ticket record"
        fields.size < 4 || fields[3].isBlank() -> "Legacy or incomplete ticket"
        !fields[3].equals(uid, true) -> "Stored UID mismatch"
        !BandBinding(uid, fields.first(), ticket).matches(uid) -> "Missing or malformed signature"
        else -> "Signed ticket present"
    }
    val brands = records.filter(::isBrandRecord)
    val visits = when {
        brands.isEmpty() -> ""
        brands.size > 1 || brands.first().payload.size != 8 || brands.first().payload[0] < 0 ->
            " · Check brand data at the desk"
        else -> " · Brand record present"
    }
    val faces = records.filter(::isFaceRecord)
    return status + visits + when {
        faces.isEmpty() -> ""
        faces.size == 1 && faces.first().payload.size == SEALED_SIZE -> " · Face record present"
        else -> " · Invalid face record"
    }
}

internal fun planRepair(binding: RepairBinding, message: NdefMessage?, capacity: Int?, writable: Boolean): BandReport {
    val records = message?.records.orEmpty()
    val target = binding.raw()
    if (target.passId != binding.passId) return BandReport("Server ticket mismatch. Inspect again.")
    var visits = target.visits
    val extras: List<RawBand.Extra>
    val action: String
    var removing = records.any(::isFaceRecord) && target.face == null
    if (records.any(::isRaw)) {
        val current = runCatching { readRaw(binding.uid, records) }.getOrNull()
        val old = current ?: runCatching { rawRecord(records) }.getOrNull()
            ?.let { target.recover(binding.uid, it.payload)?.takeUnless { recovered -> recovered.hasPublicMarker() } }
            ?: return BandReport("RAW data is damaged, mixed or belongs to another UID. Cannot safely preserve it. Replace the band.")
        if (old.passId != binding.passId) return BandReport("Ticket conflict. Check the binding at the desk.")
        visits = visits or old.visits
        extras = old.extras
        removing = old.face != null && target.face == null
        action = if (current == null) "Rebuild damaged RAW ticket" else "Refresh RAW ticket"
    } else {
        val prefix = legacyPrefix(records)
        val first = records.getOrNull(prefix)
        if (prefix > 0 && first?.let(::legacyTicket) == null) {
            return BandReport("Public profile without a ticket. No changes made.")
        }
        val missing = first == null || isBrandRecord(first) || isFaceRecord(first)
        val old = if (missing) "" else ticketText(requireNotNull(first)) ?: legacyTicket(first)
            ?: return BandReport("Unknown first record. No changes made.")
        val fields = old.split('|')
        if (old.isNotBlank() && !fields.first().equals(binding.passId, true)) {
            return BandReport("Ticket conflict. Check the binding at the desk.")
        }
        if (fields.size >= 4 && fields[3].isNotBlank() && !fields[3].equals(binding.uid, true)) {
            return BandReport("The stored UID belongs to another card. Check the binding at the desk.")
        }
        val tail = records.drop(prefix + if (missing) 0 else 1)
        for (brand in tail.filter(::isBrandRecord)) {
            val bytes = brand.payload
            if (bytes.size != 8 || bytes[0] < 0) return BandReport("Damaged sponsor data. No changes made.")
            visits = visits or java.nio.ByteBuffer.wrap(bytes).long
        }
        val other = tail.filterNot { isBrandRecord(it) || isFaceRecord(it) || it.tnf == NdefRecord.TNF_EMPTY }
        if (other.any { ticketText(it)?.count { c -> c == '|' }?.let { n -> n >= 3 } == true }) {
            return BandReport("Multiple ticket records. Review the band at the desk.")
        }
        extras = other.map(::extraOf) + records.take(prefix).map { requireNotNull(publishedField(it)) }
        action = when {
            capacity == null -> "Format and restore RAW ticket"
            old.isBlank() -> "Restore missing ticket as RAW v2"
            else -> "Convert legacy ticket to RAW v2"
        }
    }
    val updated = if (records.none(::isRaw) && legacyPrefix(records) > 0) {
        profileMessage(target, binding.uid, visits, extras)
    } else rewriteMessage(records, target, binding.uid, visits, extras)
    val used = updated.byteArrayLength
    val face = when {
        binding.staged -> "Sync queued face encoding"
        target.face != null -> "Restore encrypted face"
        else -> "No server face enrollment"
    }
    if (updated == message) {
        return BandReport("RAW v2 matches the server. " + if (writable) "No repair needed." else "Read-only band.", verified = true)
    }
    if (!writable) return BandReport("Read-only band. Request a replacement at the desk.")
    if (capacity != null && used > capacity) return BandReport("Needs $used bytes · ${used-capacity} bytes short. No changes made.")
    val before = message?.byteArrayLength ?: 0
    val free = capacity?.let { " · ${it-used} bytes free" }.orEmpty()
    val link = if (publicProfile(records) != null) "\nKeep Instagram tap link" else ""
    val summary = "$action$link\n$before → $used bytes$free\n${visits.countOneBits()} visits · ${extras.size} extra fields\n" +
        if (removing) "Remove stale face data · No server enrollment" else face
    return BandReport(summary, RepairPlan(binding, message, updated, capacity == null))
}

internal fun Tag.bandUid() = id?.joinToString("") { "%02X".format(it) }.orEmpty()

internal fun serviceBand(tag: Tag, server: String, approved: RepairPlan?, active: () -> Boolean): BandReport {
    val uid = tag.bandUid()
    if (uid.isBlank() || IsoDep.get(tag) != null) return BandReport("Use a festival wristband. ID and payment cards are unsupported.")
    if (approved != null && !approved.binding.uid.equals(uid, true)) {
        return BandReport("Different wristband. No data written. Inspect the original band again.")
    }
    val ndef = Ndef.get(tag)
    val formatter = if (ndef == null) NdefFormatable.get(tag) else null
    if (ndef == null && formatter == null) return BandReport("NDEF unavailable. Try another reader or replace this band.")
    val binding = getRepairBinding(server, uid)
    if (!active()) throw BandProblem("Interrupted. Inspect the card again.")
    if (approved != null && approved.binding != binding) return BandReport("Binding changed. Inspect again before repairing.")
    if (ndef == null) {
        val report = planRepair(binding, null, null, true)
        if (approved == null) return report
        if (!approved.format) return BandReport("Card format changed. Inspect again.")
        val card = requireNotNull(formatter)
        try {
            card.connect()
            if (!active()) throw BandProblem("Interrupted. Inspect again.")
            // Android exposes Ndef only after rediscovery, even if format() returns normally.
            writeAndCheck({ card.format(approved.replacement) }, null, approved.replacement.toByteArray())
        } finally {
            runCatching { card.close() }
        }
        return BandReport("Lift the band, choose Inspect again and tap the same band to verify the ticket.")
    }
    val outcome = ndef.use {
        it.connect()
        val current = it.ndefMessage
        val report = planRepair(binding, current, it.maxSize, it.isWritable)
        if (approved == null || report.plan == null) return@use report
        if (approved != report.plan || !active()) return@use BandReport("Card data changed. Inspect again.")
        val verified = writeAndCheck(
            write = { it.writeNdefMessage(approved.replacement) },
            read = { it.ndefMessage?.toByteArray() },
            expected = approved.replacement.toByteArray()
        )
        if (!verified) return@use BandReport("The ticket may already be on the band. Lift it and inspect again before use.")
        BandReport("RAW v2 restored and verified. Visits and extra fields preserved.\n" +
            localBandStatus(uid, approved.replacement), verified = true)
    }
    return confirmFaceSync(server, binding, outcome)
}

internal fun emptyNdefMessage(): NdefMessage =
    NdefMessage(NdefRecord(NdefRecord.TNF_EMPTY, ByteArray(0), ByteArray(0), ByteArray(0)))

internal fun isBlankNdefMessage(message: NdefMessage?): Boolean =
    message == null || message.records.none { it.tnf != NdefRecord.TNF_EMPTY }

internal fun lastType2UserPage(maxSize: Int, ultralightType: Int): Int {
    val fromNdef = if (maxSize >= 4) 4 + (maxSize / 4) - 1 else 3
    val hardLimit = when (ultralightType) {
        MifareUltralight.TYPE_ULTRALIGHT -> 15
        MifareUltralight.TYPE_ULTRALIGHT_C -> 39
        else -> fromNdef
    }
    return minOf(fromNdef, hardLimit).coerceAtLeast(3)
}

internal sealed interface ClearServerResult {
    data class Cleared(val previousPassId: String?) : ClearServerResult
    data object AlreadyUnbound : ClearServerResult
    data class Failed(val message: String) : ClearServerResult
}

internal fun parseClearBandResponse(statusCode: Int, body: String?): ClearServerResult {
    if (statusCode == 200) {
        return runCatching {
            val json = JSONObject(body.orEmpty())
            if (!json.optBoolean("ok")) {
                ClearServerResult.Failed("Server rejected band clear.")
            } else if (json.optBoolean("cleared")) {
                ClearServerResult.Cleared(json.optString("pass_id").ifBlank { null })
            } else {
                ClearServerResult.AlreadyUnbound
            }
        }.getOrElse {
            ClearServerResult.Failed("Unexpected response from server.")
        }
    }
    return when (statusCode) {
        403, 404, 405 -> ClearServerResult.Failed(
            "Server does not support /api/band/clear (HTTP $statusCode). Update the server or unbind in the dashboard."
        )
        else -> ClearServerResult.Failed("Server returned HTTP $statusCode while clearing binding.")
    }
}

internal fun clearBandOnServer(server: String, uid: String): ClearServerResult = try {
    gateJson("$server/api/band/clear", JSONObject().put("wristband_uid", uid)).use { response ->
        parseClearBandResponse(response.code, response.body?.string())
    }
} catch (_: IOException) {
    ClearServerResult.Failed("Cannot reach the gate server to release any old binding.")
} catch (_: org.json.JSONException) {
    ClearServerResult.Failed("Unexpected response from the gate server.")
}

internal fun clearAndFormatBand(tag: Tag, server: String, active: () -> Boolean): BandReport {
    val uid = tag.bandUid()
    if (uid.isBlank() || IsoDep.get(tag) != null) {
        return BandReport("Use a festival wristband. ID and payment cards are unsupported.")
    }
    val ndef = Ndef.get(tag)
    val formatter = if (ndef == null) NdefFormatable.get(tag) else null
    if (ndef == null && formatter == null) {
        return BandReport("NDEF unavailable. Try another reader or replace this band.")
    }

    val empty = emptyNdefMessage()
    var zeroedPages = 0
    if (ndef != null) {
        val (maxSize, ndefType) = ndef.use {
            it.connect()
            if (!it.isWritable) return BandReport("Read-only band. Cannot clear or format.")
            it.maxSize to it.type
        }
        if (!active()) throw BandProblem("Interrupted. Hold the band still and try again.")
        if (ndefType == Ndef.NFC_FORUM_TYPE_2) {
            MifareUltralight.get(tag)?.use { ul ->
                ul.connect()
                val lastPage = lastType2UserPage(maxSize, ul.type)
                if (lastPage >= 4) {
                    // Reset page 4 to an empty NDEF TLV so Ndef.writeNdefMessage succeeds even on damaged tags.
                    ul.writePage(4, byteArrayOf(0x03, 0x00, 0xFE.toByte(), 0x00))
                    zeroedPages++
                    val zeros = ByteArray(4)
                    for (page in 5..lastPage) {
                        if (!active()) throw BandProblem("Interrupted. Hold the band still and try again.")
                        ul.writePage(page, zeros)
                        zeroedPages++
                    }
                }
            }
        }
        if (!active()) throw BandProblem("Interrupted. Hold the band still and try again.")
        ndef.use {
            it.connect()
            it.writeNdefMessage(empty)
            if (!isBlankNdefMessage(it.ndefMessage)) {
                return BandReport("Verification failed. Card still contains NDEF data. Try again.")
            }
        }
    } else {
        requireNotNull(formatter).use {
            it.connect()
            if (!active()) throw BandProblem("Interrupted. Hold the band still and try again.")
            it.format(empty)
        }
    }

    val zeroSummary = if (zeroedPages > 0) {
        "Cleared $zeroedPages pages (${zeroedPages * 4} bytes) to 0 and formatted blank."
    } else {
        "Formatted with an empty NDEF message."
    }
    return when (val serverResult = clearBandOnServer(server, uid)) {
        is ClearServerResult.Cleared -> BandReport(
            "$zeroSummary\nReleased previous binding (${serverResult.previousPassId ?: uid}). Ready to encode with a new ID.",
            verified = true
        )
        ClearServerResult.AlreadyUnbound -> BandReport(
            "$zeroSummary\nNo active server binding found. Ready to encode with a new ID.",
            verified = true
        )
        is ClearServerResult.Failed -> BandReport(
            "$zeroSummary\nCard NFC is blank, but server binding could not be cleared: ${serverResult.message}",
            verified = false
        )
    }
}
