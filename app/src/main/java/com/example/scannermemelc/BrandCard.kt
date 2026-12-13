package com.example.scannermemelc

import android.nfc.NdefRecord
import android.nfc.Tag
import android.nfc.tech.Ndef
import ro.hackstage.band.Booth
import ro.hackstage.band.rewriteMessage
import ro.hackstage.band.readRaw

private const val MIME = "application/vnd.hackstage.brands-v1"

internal fun addVisit(mask: Long, bit: Int): Long {
    require(mask >= 0 && bit in 0..62)
    return mask or (1L shl bit)
}

internal fun visitedBits(mask: Long): List<Int> {
    if (mask <= 0L) return emptyList()
    return (0..62).filter { (mask and (1L shl it)) != 0L }
}

internal fun formatBooths(mask: Long): String =
    visitedBits(mask).joinToString(", ") { Booth.labelFor(it) }

internal fun isBrandRecord(record: NdefRecord) = record.toMimeType() == MIME

internal fun stamp(tag: Tag, bit: Int, api: FestivalApi): String {
    val uid = tag.id.joinToString("") { "%02X".format(it) }
    val ndef = requireNotNull(Ndef.get(tag)) { "Use a registered NDEF band" }
    return ndef.use {
        it.connect()
        val records = requireNotNull(it.ndefMessage).records
        val raw = requireNotNull(readRaw(uid, records)) { "Legacy band. Convert it in Repair before stamping." }
        require(api.lookup(Lookup(uid = uid, raw = raw)).status == ScanStatus.Active) {
            "Cannot confirm this RAW band. Sync tickets or inspect it in Repair."
        }
        val mask = addVisit(raw.visits, bit)
        if (mask == raw.visits) return@use "Already stamped"
        require(it.isWritable) { "Read-only band" }
        val message = rewriteMessage(records, raw, uid, mask, raw.extras)
        require(message.byteArrayLength <= it.maxSize) { "Band full" }
        it.writeNdefMessage(message)
        check(it.ndefMessage == message) { "Could not verify, tap again" }
        "Saved and verified"
    }
}
