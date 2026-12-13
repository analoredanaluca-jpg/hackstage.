package com.example.questsapp.bracelet

import android.app.Activity
import android.nfc.FormatException
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.TagLostException
import android.nfc.tech.Ndef
import ro.hackstage.band.readRaw
import java.io.IOException
import java.nio.charset.Charset

/**
 * Formatul punctelor pe brățară (NDEF, ex. cip NTAG213/215/216). Se acceptă oricare dintre:
 *  - un record Text (well-known "T") cu numărul, ex. `1500` sau `puncte:1500`;
 *  - un record MIME de tip [POINTS_MIME_TYPE] cu numărul în ASCII, ex. `1500`.
 * Primul record din care se poate citi un număr câștigă.
 */
const val POINTS_MIME_TYPE = "application/vnd.questsapp.points"

sealed interface BraceletRead {
    /** Brățara a fost citită. [points] e null dacă pe ea nu sunt puncte (se poate totuși personaliza). */
    data class Scanned(
        val tagId: String,
        val points: Int?,
        val customization: WristbandCustomization,
        val visits: Long = 0L,
    ) : BraceletRead
    data class Error(val message: String) : BraceletRead
}

object BraceletParser {
    // "1500", "puncte:1500", "points = 1500"
    private val NUMBER = Regex("""^\s*(?:[\p{L}_]+\s*[:=]\s*)?(\d{1,9})\s*$""")

    fun parsePoints(message: NdefMessage?): Int? =
        message?.records?.firstNotNullOfOrNull(::pointsFrom)

    private fun pointsFrom(record: NdefRecord): Int? {
        val text = when {
            record.tnf == NdefRecord.TNF_WELL_KNOWN && record.type.contentEquals(NdefRecord.RTD_TEXT) ->
                decodeText(record.payload)
            record.tnf == NdefRecord.TNF_MIME_MEDIA &&
                String(record.type, Charsets.US_ASCII).equals(POINTS_MIME_TYPE, ignoreCase = true) ->
                String(record.payload, Charsets.US_ASCII)
            else -> null
        } ?: return null
        return NUMBER.matchEntire(text)?.groupValues?.get(1)?.toIntOrNull()
    }

    /** Payload record Text: [status][cod limbă][text]. Bitul 7 din status = UTF-16, biții 0–5 = lungimea codului de limbă. */
    private fun decodeText(payload: ByteArray): String? {
        if (payload.isEmpty()) return null
        val status = payload[0].toInt()
        val langLength = status and 0x3F
        val start = 1 + langLength
        if (start > payload.size) return null
        val charset: Charset = if (status and 0x80 != 0) Charsets.UTF_16 else Charsets.UTF_8
        return String(payload, start, payload.size - start, charset)
    }
}

enum class NfcAvailability { AVAILABLE, DISABLED, UNSUPPORTED }

/**
 * Citește brățara în "reader mode": cât timp e activ, aplicația primește direct tag-urile NFC
 * (fără să se deschidă altă aplicație). Se pornește în onResume și se oprește în onPause.
 */
class BraceletReader(private val activity: Activity, private val onTag: (Tag) -> Unit) {
    private val adapter: NfcAdapter? = NfcAdapter.getDefaultAdapter(activity)

    fun availability(): NfcAvailability = when {
        adapter == null -> NfcAvailability.UNSUPPORTED
        !adapter.isEnabled -> NfcAvailability.DISABLED
        else -> NfcAvailability.AVAILABLE
    }

    fun start() {
        val a = adapter ?: return
        if (!a.isEnabled) return
        val flags = NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or
            NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V
        // onTag rulează pe un thread NFC (nu pe UI): acolo se citește / scrie brățara.
        a.enableReaderMode(activity, { tag -> onTag(tag) }, flags, null)
    }

    fun stop() {
        adapter?.disableReaderMode(activity)
    }
}

/** Citește brățara: punctele (dacă sunt) și personalizarea existentă. Apelează de pe thread-ul NFC. */
fun readWristband(tag: Tag): BraceletRead {
    val tagId = tag.id.joinToString(":") { "%02X".format(it) }
    val ndef = Ndef.get(tag)
        ?: return BraceletRead.Error("This chip isn't a valid wristband (no NDEF data).")
    return try {
        ndef.connect()
        val message = ndef.ndefMessage ?: ndef.cachedNdefMessage
        val raw = readRaw(tagId.replace(":", ""), message?.records.orEmpty())
        val details = if (raw == null) message else WristbandRecords.details(raw, message?.records.orEmpty())
        BraceletRead.Scanned(
            tagId,
            BraceletParser.parsePoints(details),
            WristbandRecords.readCustomization(details),
            raw?.visits ?: 0L,
        )
    } catch (_: IllegalArgumentException) {
        BraceletRead.Error("Damaged or mismatched RAW band. Ask Gate to inspect it.")
    } catch (e: TagLostException) {
        BraceletRead.Error("Hold your phone against the wristband until the read finishes.")
    } catch (e: IOException) {
        BraceletRead.Error("Couldn't read the wristband. Please try again.")
    } catch (e: FormatException) {
        BraceletRead.Error("The data on the wristband is corrupted.")
    } finally {
        runCatching { ndef.close() }
    }
}
