package com.example.scannermemelc

import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.Tag
import android.nfc.tech.Ndef
import java.nio.ByteBuffer

private const val MIME = "application/vnd.hackstage.brands-v1"

internal fun addVisit(payload: ByteArray?, bit: Int): ByteArray {
    require(bit in 0..62)
    require(payload == null || payload.size == 8) { "Invalid brand record" }
    val mask = payload?.let { ByteBuffer.wrap(it).long } ?: 0L
    require(mask >= 0) { "Reserved brand bit set" }
    return ByteBuffer.allocate(8).putLong(mask or (1L shl bit)).array()
}

internal fun isBrandRecord(record: NdefRecord) = record.toMimeType() == MIME

internal fun stamp(tag: Tag, bit: Int): String {
    val uid = tag.id.joinToString("") { "%02X".format(it) }
    val ndef = requireNotNull(Ndef.get(tag)) { "Use a registered NDEF band" }
    return ndef.use {
        it.connect()
        val records = requireNotNull(it.ndefMessage).records.toMutableList()
        val ticket = records.first()
        require(ticket.tnf == NdefRecord.TNF_WELL_KNOWN &&
            ticket.type.contentEquals(NdefRecord.RTD_TEXT)) { "Missing ticket" }
        val text = ticket.payload
        val start = 1 + (text.first().toInt() and 63)
        require(text.first() >= 0 && start < text.size)
        val fields = text.decodeToString(start).split('|')
        require(fields.size in 4..5 && fields.first().isNotBlank() &&
            uid.isNotEmpty() && fields[3].equals(uid, true)) { "Ticket does not match band" }
        val brands = records.filter(::isBrandRecord)
        require(brands.size <= 1) { "Duplicate brand records" }
        val old = brands.singleOrNull()
        val bytes = addVisit(old?.payload, bit)
        if (old != null && bytes.contentEquals(old.payload)) return@use "Already stamped"
        require(it.isWritable) { "Read-only band" }
        val updated = NdefRecord(NdefRecord.TNF_MIME_MEDIA, MIME.toByteArray(), old?.id, bytes)
        if (old == null) records.add(updated) else records[records.indexOf(old)] = updated
        val message = NdefMessage(records.toTypedArray())
        require(message.byteArrayLength <= it.maxSize) { "Band full" }
        it.writeNdefMessage(message)
        check(it.ndefMessage == message) { "Could not verify, tap again" }
        "Saved and verified"
    }
}
