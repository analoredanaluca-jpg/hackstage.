package com.example.memelcscanare

import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.Tag
import android.nfc.tech.IsoDep
import android.nfc.tech.Ndef
import android.nfc.tech.NdefFormatable
import com.example.scannermemelc.isBrandRecord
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

internal fun getRepairBinding(server: String, uid: String): BandBinding {
    try {
        gateJson("$server/api/band/repair", JSONObject().put("wristband_uid", uid)).use { response ->
            val json = JSONObject(response.body?.string().orEmpty())
            when (response.code) {
                403, 405 -> throw BandProblem("Repair unavailable. Check the gate API and gateway version.")
                404 -> throw BandProblem(if (json.optString("detail") == "Not Found")
                    "Update the gate API to enable repairs." else
                    "No wristband binding. Check the dashboard or use normal check-in for a new band.")
                409 -> throw BandProblem(json.optString("detail", "Inactive wristband. Check the dashboard."))
                200 -> {
                    val binding = BandBinding(json.getString("wristband_uid"), json.getString("pass_id"),
                        json.getString("nfc_payload"), decodeRecord(json.optString("face_record", "")))
                    if (json.optBoolean("ok") && binding.matches(uid)) return binding
                }
            }
            throw BandProblem("The server could not confirm this binding. No data written.")
        }
    } catch (_: IOException) {
        throw BandProblem("Cannot reach the gate server. Check the connection and inspect again.")
    } catch (_: org.json.JSONException) {
        throw BandProblem("Unexpected server response. Check the gate API version.")
    }
}

internal data class RepairPlan(
    val binding: BandBinding,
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
    val first = records.firstOrNull()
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

internal fun planRepair(binding: BandBinding, message: NdefMessage?, capacity: Int?, writable: Boolean): BandReport {
    val records = message?.records.orEmpty().toMutableList()
    val first = records.firstOrNull()
    val old = when {
        first == null || isBrandRecord(first) || isFaceRecord(first) -> ""
        else -> ticketText(first) ?: return BandReport("Unrecognized first record. Inspect the band at the desk.")
    }
    val fields = old.split('|')
    if (old.isNotBlank() && !fields.first().equals(binding.passId, true)) {
        return BandReport("The ticket on the card differs from the server. Check the binding at the desk.")
    }
    if (fields.size >= 4 && fields[3].isNotBlank() && !fields[3].equals(binding.uid, true)) {
        return BandReport("The stored UID belongs to another card. Check the binding at the desk.")
    }
    val faces = records.filter(::isFaceRecord)
    val restoreFace = binding.face != null && faces.singleOrNull() != binding.face
    if (!restoreFace && old == binding.payload && first?.tnf == NdefRecord.TNF_WELL_KNOWN && first.payload[0] >= 0) {
        return BandReport("Ticket matches the server. " + if (writable) "No repair needed." else
            "Read-only band. Replace it if more writes are needed.", verified = true)
    }
    if (!writable) return BandReport("Read-only band. Request a replacement at the desk.")
    val ticket = NdefRecord.createTextRecord("en", binding.payload)
    if (first == null || isBrandRecord(first) || isFaceRecord(first)) records.add(0, ticket) else records[0] = ticket
    if (restoreFace) {
        records.removeAll(::isFaceRecord)
        records.add(requireNotNull(binding.face))
    }
    val updated = NdefMessage(records.toTypedArray())
    if (capacity != null && updated.byteArrayLength > capacity) {
        return BandReport("Too small. Repair needs ${updated.byteArrayLength} bytes. Use a larger wristband.")
    }
    val diagnosis = when {
        capacity == null -> "Unformatted band. Repair will format it and write the ticket."
        old.isBlank() -> "Missing ticket. Repair will restore it."
        fields.size < 5 -> "Incomplete or legacy ticket. Repair will restore the signed ticket."
        else -> "Outdated ticket. Repair will refresh the signed ticket."
    }
    val summary = if (restoreFace) "Restore the signed ticket and encrypted face record." else diagnosis
    return BandReport(summary + if (records.size > 1) " Other records will be kept." else "",
        RepairPlan(binding, message, updated, capacity == null))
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
        requireNotNull(formatter).use {
            it.connect()
            if (!active()) throw BandProblem("Interrupted. Inspect again.")
            it.format(approved.replacement)
        }
        // Android exposes Ndef only after rediscovering a freshly formatted tag.
        return BandReport("Formatted. Lift the band and inspect it again to verify the ticket.")
    }
    return ndef.use {
        it.connect()
        val current = it.ndefMessage
        val report = planRepair(binding, current, it.maxSize, it.isWritable)
        if (approved == null || report.plan == null) return@use report
        if (approved != report.plan || !active()) return@use BandReport("Card data changed. Inspect again.")
        it.writeNdefMessage(approved.replacement)
        if (it.ndefMessage != approved.replacement) return@use BandReport("Verification failed. Inspect again before use.")
        BandReport("Ticket restored and verified. Other records were preserved.", verified = true)
    }
}
