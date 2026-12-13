package ro.hackstage.band

import android.nfc.NdefMessage
import android.nfc.NdefRecord

internal fun isRaw(record: NdefRecord) =
    record.tnf == NdefRecord.TNF_UNKNOWN && RawBand.hasMagic(record.payload)

internal fun rawMessage(bytes: ByteArray) =
    NdefMessage(NdefRecord(NdefRecord.TNF_UNKNOWN, null, null, bytes))

internal fun readRaw(uid: String, records: Array<out NdefRecord>): RawBand? {
    if (records.none(::isRaw)) return null
    require(records.size == 1 && records[0].id.isEmpty()) { "Mixed RAW records. Inspect the band." }
    return RawBand.decode(uid, records.single().payload)
}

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
