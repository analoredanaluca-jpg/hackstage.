package ro.hackstage.band

import android.nfc.NdefMessage
import android.nfc.NdefRecord

internal fun isRaw(record: NdefRecord) =
    record.tnf == NdefRecord.TNF_UNKNOWN && RawBand.hasMagic(record.payload)

private val instagram = Regex("""https://www\.instagram\.com/([A-Za-z0-9._]{1,30})""")

internal fun isInstagramProfile(url: String): Boolean {
    val handle = instagram.matchEntire(url)?.groupValues?.get(1) ?: return false
    return !handle.startsWith('.') && !handle.endsWith('.') && ".." !in handle
}

private fun validProfile(record: NdefRecord): Boolean {
    if (record.tnf != NdefRecord.TNF_WELL_KNOWN || !record.type.contentEquals(NdefRecord.RTD_URI)) return false
    val url = record.toUri()?.toString() ?: return false
    return isInstagramProfile(url) && record == NdefRecord.createUri(url)
}

// The OS dispatches the first record. Only a deliberately published profile goes there.
internal fun rawMessage(bytes: ByteArray, profile: NdefRecord? = null): NdefMessage {
    val binary = NdefRecord(NdefRecord.TNF_UNKNOWN, null, null, bytes)
    if (profile == null) return NdefMessage(binary)
    require(validProfile(profile)) { "Invalid Instagram profile" }
    return NdefMessage(profile, binary)
}

internal fun rawRecord(records: Array<out NdefRecord>): NdefRecord? {
    if (records.none(::isRaw)) return null
    require((records.size == 1 || records.size == 2 && validProfile(records.first())) &&
        isRaw(records.last()) && records.last().id.isEmpty()) { "Mixed RAW records. Inspect the band." }
    return records.last()
}

// Call after validating the envelope with rawRecord or readRaw.
internal fun publicProfile(records: Array<out NdefRecord>): NdefRecord? =
    records.firstOrNull()?.takeIf { records.size == 2 && isRaw(records.last()) && validProfile(it) }

internal fun readRaw(uid: String, records: Array<out NdefRecord>): RawBand? =
    rawRecord(records)?.let { RawBand.decode(uid, it.payload) }

private const val POINTS_TYPE = "application/vnd.questsapp.points"

internal fun extraOf(record: NdefRecord): RawBand.Extra {
    val data = record.payload
    if (record.id.isEmpty() && data.isNotEmpty()) {
        if (record.tnf == NdefRecord.TNF_WELL_KNOWN) {
            if (record.type.contentEquals(NdefRecord.RTD_URI)) return RawBand.Extra(RawBand.URI, data)
            if (record.type.contentEquals(NdefRecord.RTD_TEXT) && data.size > 7 &&
                data.copyOf(7).contentEquals("\u0002enMED ".toByteArray())) {
                return RawBand.Extra(RawBand.MEDICAL, data.copyOfRange(7, data.size))
            }
        }
        if (record.tnf == NdefRecord.TNF_MIME_MEDIA && record.type.contentEquals(POINTS_TYPE.toByteArray())) {
            return RawBand.Extra(RawBand.POINTS, data)
        }
    }
    return RawBand.Extra(RawBand.OTHER, NdefMessage(record).toByteArray())
}

internal fun RawBand.Extra.record(): NdefRecord? = when (type) {
    RawBand.URI -> NdefRecord(NdefRecord.TNF_WELL_KNOWN, NdefRecord.RTD_URI, null, bytes)
    RawBand.MEDICAL -> NdefRecord(NdefRecord.TNF_WELL_KNOWN, NdefRecord.RTD_TEXT, null, "\u0002enMED ".toByteArray() + bytes)
    RawBand.POINTS -> NdefRecord.createMime(POINTS_TYPE, bytes)
    RawBand.OTHER -> NdefMessage(bytes).records.single()
    else -> null
}
