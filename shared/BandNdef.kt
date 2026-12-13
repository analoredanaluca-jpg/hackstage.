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

// Keep the signed ticket intact. Store a checksum instead of duplicating the profile
// on small tags. Old single-record tickets still carry their fields inline.
private const val PUBLIC_PROFILE = 5

internal fun RawBand.hasPublicMarker() =
    extras.lastOrNull()?.let { it.type == PUBLIC_PROFILE && it.bytes.size == 4 } == true

private val medicalLabels = mapOf(
    "A" to "Allergies", "C" to "Conditions", "T" to "Treatment",
    "B" to "Blood group", "I" to "Emergency contact"
)
private const val MEDICAL_HEADER = "Medical info\n"

private fun publicChecksum(records: List<NdefRecord>): ByteArray {
    val crc = java.util.zip.CRC32()
    crc.update(NdefMessage(records.toTypedArray()).toByteArray())
    return java.nio.ByteBuffer.allocate(4).putInt(crc.value.toInt()).array()
}

internal fun publicRecord(field: RawBand.Extra): NdefRecord? {
    if (field.type == RawBand.URI) {
        return field.record()?.takeIf {
            val uri = it.toUri()
            uri?.scheme == "https" && uri.userInfo == null &&
                uri.host in setOf("www.instagram.com", "instagram.com", "www.tiktok.com", "tiktok.com", "linktr.ee")
        }
    }
    if (field.type != RawBand.MEDICAL) return null
    val text = field.bytes.decodeToString()
    if (!text.toByteArray().contentEquals(field.bytes) || text.any { it.isISOControl() }) return null
    val lines = text.split(';').map {
        val label = medicalLabels[it.substringBefore(':')] ?: return null
        if (':' !in it) return null
        label + ": " + it.substringAfter(':')
    }
    return NdefRecord.createTextRecord("en", MEDICAL_HEADER + lines.joinToString("\n"))
}

internal fun profileMessage(
    raw: RawBand,
    uid: String,
    mask: Long = raw.visits,
    fields: List<RawBand.Extra> = raw.extras
): NdefMessage {
    val selected = listOf(RawBand.URI, RawBand.MEDICAL).mapNotNull { type ->
        fields.singleOrNull { it.type == type }?.let { field ->
            publicRecord(field)?.let { field to it }
        }
    }
    if (selected.isEmpty()) return rawMessage(raw.encode(uid, mask, fields))
    val public = selected.map { it.second }
    val tail = fields - selected.map { it.first }.toSet()
    val marker = RawBand.Extra(PUBLIC_PROFILE, publicChecksum(public))
    val ticket = rawMessage(raw.encode(uid, mask, tail + marker)).records.single()
    return NdefMessage((public + ticket).toTypedArray())
}

private fun publicField(record: NdefRecord): RawBand.Extra {
    if (record.type.contentEquals(NdefRecord.RTD_URI)) return extraOf(record)
    require(record.type.contentEquals(NdefRecord.RTD_TEXT) && record.payload.size > 3)
    val text = record.payload.decodeToString(3)
    require(text.startsWith(MEDICAL_HEADER))
    val fields = text.removePrefix(MEDICAL_HEADER).lines().joinToString(";") { line ->
        val key = requireNotNull(medicalLabels.entries.singleOrNull { it.value == line.substringBefore(": ") }).key
        key + ":" + line.substringAfter(": ")
    }
    return RawBand.Extra(RawBand.MEDICAL, fields.toByteArray())
}

// Recognize only the canonical public fields that the writer can reproduce.
internal fun publishedField(record: NdefRecord): RawBand.Extra? = runCatching {
    publicField(record).takeIf { publicRecord(it) == record }
}.getOrNull()

internal fun legacyPrefix(records: Array<out NdefRecord>): Int {
    val first = records.firstOrNull()?.let(::publishedField) ?: return 0
    return if (first.type == RawBand.URI && records.getOrNull(1)?.let(::publishedField)?.type == RawBand.MEDICAL) 2 else 1
}

internal fun legacyTicket(record: NdefRecord): String? {
    val data = record.payload
    val value = when {
        record.tnf == NdefRecord.TNF_WELL_KNOWN && record.type.contentEquals(NdefRecord.RTD_TEXT) -> {
            if (data.isEmpty()) return null
            val offset = 1 + (data[0].toInt() and 63)
            if (offset >= data.size) return null
            String(data, offset, data.size - offset, if (data[0] < 0) Charsets.UTF_16 else Charsets.UTF_8)
        }
        record.tnf == NdefRecord.TNF_MIME_MEDIA && record.toMimeType() == "text/plain" -> data.decodeToString()
        record.tnf == NdefRecord.TNF_UNKNOWN && data.all { it.toInt() in 32..126 } -> data.decodeToString()
        else -> return null
    }.trim()
    return value.takeIf { it.matches(Regex("[A-Za-z0-9._-]{1,128}([|].*)?")) }
}

internal fun validLegacyTicket(text: String, uid: String): Boolean {
    val fields = text.split('|')
    if (fields.size == 1) return text.startsWith("PASS-", true) || text.startsWith("BP26-", true)
    return fields.size == 5 && fields[1] in listOf("A", "M") && fields[2].isNotBlank() &&
        uid.isNotBlank() && fields[3].equals(uid, true) && fields[4].matches(Regex("[0-9a-fA-F]{12}"))
}

internal fun readRaw(uid: String, records: Array<out NdefRecord>): RawBand? {
    if (records.none(::isRaw)) return null
    require(records.size in 1..3 && isRaw(records.last()) && records.last().id.isEmpty()) {
        "Mixed RAW records. Inspect the band."
    }
    val raw = RawBand.decode(uid, records.last().payload)
    val marker = raw.extras.lastOrNull()?.takeIf { raw.hasPublicMarker() }
    if (records.size == 1) {
        require(marker == null) { "Missing public profile" }
        return raw
    }
    // Previously published Instagram bands use an external URI without a marker.
    if (marker == null) {
        require(publicProfile(records) != null) { "Invalid public record" }
        return raw
    }
    val public = records.dropLast(1)
    require(marker.bytes.contentEquals(publicChecksum(public))) { "Damaged public profile" }
    val fields = public.map(::publicField)
    require(fields.zipWithNext().all { (a, b) -> a.type < b.type })
    require(fields.map(::publicRecord) == public)
    return RawBand.decode(uid, raw.encode(uid, fields = raw.extras.dropLast(1) + fields))
}

// Only customization publishes a previously embedded profile.
internal fun rewriteMessage(
    records: Array<out NdefRecord>, raw: RawBand, uid: String, visits: Long, fields: List<RawBand.Extra>
): NdefMessage {
    if (records.size > 1 && isRaw(records.last())) {
        val instagram = publicProfile(records)
        if (instagram == null || fields.any { it.type == RawBand.URI && it.record() == instagram }) {
            return profileMessage(raw, uid, visits, fields)
        }
        return rawMessage(raw.encode(uid, visits, fields), instagram)
    }
    return rawMessage(raw.encode(uid, visits, fields))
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
