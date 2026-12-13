package com.example.questsapp.bracelet

import android.nfc.FormatException
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.Tag
import android.nfc.TagLostException
import android.nfc.tech.Ndef
import ro.hackstage.band.RawBand
import ro.hackstage.band.extraOf
import ro.hackstage.band.legacyTicket
import ro.hackstage.band.validLegacyTicket
import ro.hackstage.band.publishedField
import ro.hackstage.band.publicRecord
import ro.hackstage.band.isInstagramProfile
import ro.hackstage.band.publicProfile
import ro.hackstage.band.profileMessage
import ro.hackstage.band.readRaw
import ro.hackstage.band.record
import java.io.IOException
import java.net.URI
import java.text.Normalizer
import java.util.Locale

// RAW v2 stores public profile fields separately from the signed ticket and sponsor mask.

/** Profilul medical, public: oricine apropie un telefon de brățară îl poate citi. */
data class MedicalProfile(
    val allergies: String = "",
    val conditions: String = "",
    val treatment: String = "",
    val bloodGroup: String = "",
    val emergencyContact: String = "",
) {
    val isEmpty: Boolean
        get() = listOf(allergies, conditions, treatment, bloodGroup, emergencyContact).all(String::isBlank)
}

/** Ce e scris acum pe brățară de către noi (pentru a precompleta formularul). */
data class WristbandCustomization(
    val medical: MedicalProfile = MedicalProfile(),
    val socialLink: String = "",
)

/** Recordul medical: "MED A:...;C:...;T:...;B:...;I:..." (etichete de o literă, ca în pachetul original). */
private const val MEDICAL_PREFIX = "MED "

object WristbandRecords {

    internal fun details(raw: RawBand, records: Array<out NdefRecord>): NdefMessage? {
        val embedded = raw.extras.mapNotNull { it.record() }
        val fields = listOfNotNull(publicProfile(records)?.takeUnless { it in embedded }) + embedded
        return fields.takeIf { it.isNotEmpty() }?.let { NdefMessage(it.toTypedArray()) }
    }

    /** Citește personalizarea noastră existentă de pe brățară, dacă există. */
    fun readCustomization(message: NdefMessage?): WristbandCustomization {
        val records = message?.records.orEmpty()
        val social = records.firstOrNull(::isOurUri)?.toUri()?.toString().orEmpty()
        val medicalText = records.firstNotNullOfOrNull { r ->
            decodeText(r)?.takeIf { it.startsWith(MEDICAL_PREFIX) }
                ?: publishedField(r)?.takeIf { it.type == RawBand.MEDICAL }?.let { MEDICAL_PREFIX + it.bytes.decodeToString() }
        }
        val fields = medicalText?.removePrefix(MEDICAL_PREFIX)?.split(';')?.mapNotNull {
            val i = it.indexOf(':')
            if (i <= 0) null else it.substring(0, i) to it.substring(i + 1)
        }?.toMap().orEmpty()
        return WristbandCustomization(
            medical = MedicalProfile(
                allergies = fields["A"].orEmpty(),
                conditions = fields["C"].orEmpty(),
                treatment = fields["T"].orEmpty(),
                bloodGroup = fields["B"].orEmpty(),
                emergencyContact = fields["I"].orEmpty(),
            ),
            socialLink = social,
        )
    }

    fun merge(uid: String, existing: NdefMessage?, medical: MedicalProfile, socialUrl: String?): NdefMessage {
        val records = existing?.records.orEmpty()
        val raw = readRaw(uid, records)
        val fields = mutableListOf<RawBand.Extra>()
        socialUrl?.takeIf { it.isNotBlank() }?.let {
            val result = ContentSanitizer.sanitizeSocialLink(it, SocialPlatform.INSTAGRAM)
            require(result is SanitizationResult.Accepted) { "Invalid social profile" }
            val uri = NdefRecord.createUri(result.httpsUrl)
            fields.add(extraOf(uri))
        }
        if (!medical.isEmpty) fields.add(RawBand.Extra(RawBand.MEDICAL, medicalPayload(medical).toByteArray()))
        if (raw != null) {
            val preserved = raw.extras.filterNot { field ->
                val record = field.record()
                record != null && (isOurUri(record) || isOurMedical(record))
            }
            return profileMessage(raw, uid, fields = preserved + fields)
        }

        // Do not mint a ticket or convert an older ticket. Preserve its bytes and all unrelated records.
        val retained = records.filterNot {
            it.tnf == NdefRecord.TNF_EMPTY || isOurUri(it) || isOurMedical(it) ||
                publishedField(it)?.type == RawBand.MEDICAL
        }
        val tickets = retained.mapNotNull(::legacyTicket).filter {
            '|' in it || it.startsWith("PASS-", true) || it.startsWith("BP26-", true)
        }
        require(tickets.size <= 1 && tickets.all { validLegacyTicket(it, uid) }) {
            "Conflicting ticket or wristband ID. Inspect this band at Gate."
        }
        require(retained.none { it.tnf == NdefRecord.TNF_UNKNOWN && legacyTicket(it) == null }) {
            "Unrecognized binary ticket. Inspect this band at Gate."
        }
        if (retained.isNotEmpty()) {
            val first = retained.first()
            require(legacyTicket(first) in tickets || BraceletParser.parsePoints(NdefMessage(first)) != null) {
                "Unrecognized wristband format. No data was changed."
            }
        }
        val output = fields.map { requireNotNull(publicRecord(it)) } + retained
        return if (output.isEmpty()) NdefMessage(NdefRecord(NdefRecord.TNF_EMPTY, null, null, null))
        else NdefMessage(output.toTypedArray())
    }

    private fun medicalPayload(m: MedicalProfile): String = listOf(
        "A" to m.allergies, "C" to m.conditions, "T" to m.treatment, "B" to m.bloodGroup, "I" to m.emergencyContact,
    ).filter { (_, v) -> v.isNotBlank() }.joinToString(";") { (k, v) -> "$k:${compact(v)}" }

    private fun compact(value: String): String = value
        .filterNot(Char::isISOControl).trim()
        .replace(Regex("\\s+"), " ")
        .replace(';', ',')

    // Leave unrelated legacy links untouched when the guest changes their profile.
    private fun isOurUri(r: NdefRecord): Boolean {
        if (r.tnf != NdefRecord.TNF_ABSOLUTE_URI &&
            !(r.tnf == NdefRecord.TNF_WELL_KNOWN && r.type.contentEquals(NdefRecord.RTD_URI))) return false
        val url = r.toUri()?.toString() ?: return false
        return ContentSanitizer.sanitizeSocialLink(url) is SanitizationResult.Accepted
    }

    private fun isOurMedical(r: NdefRecord): Boolean = decodeText(r)?.startsWith(MEDICAL_PREFIX) == true

    private fun decodeText(r: NdefRecord): String? {
        if (r.tnf != NdefRecord.TNF_WELL_KNOWN || !r.type.contentEquals(NdefRecord.RTD_TEXT)) return null
        val p = r.payload
        if (p.isEmpty()) return null
        val start = 1 + (p[0].toInt() and 0x3F)
        if (start > p.size) return null
        val charset = if (p[0].toInt() and 0x80 != 0) Charsets.UTF_16 else Charsets.UTF_8
        return String(p, start, p.size - start, charset)
    }
}

sealed interface WriteResult {
    data object Written : WriteResult
    data object DifferentWristband : WriteResult
    data object Unsupported : WriteResult
    data object ReadOnly : WriteResult
    data class TooLarge(val required: Int, val available: Int) : WriteResult
    data class Failed(val message: String) : WriteResult

    fun userMessage(): String = when (this) {
        Written -> "Saved to your wristband."
        DifferentWristband -> "That's a different wristband. Tap the one you scanned first."
        Unsupported -> "This chip has no standard NDEF area, so nothing was written."
        ReadOnly -> "This wristband is locked (read-only)."
        is TooLarge -> "Too much data: it needs $required bytes but the wristband only has $available. Shorten the text."
        is Failed -> "Writing failed: $message"
    }
}

object WristbandWriter {
    internal fun store(
        uid: String,
        medical: MedicalProfile,
        socialUrl: String?,
        capacity: Int,
        read: () -> NdefMessage?,
        write: (NdefMessage) -> Unit
    ): WriteResult {
        val message = WristbandRecords.merge(uid, read(), medical, socialUrl)
        val size = message.byteArrayLength
        if (size > capacity) return WriteResult.TooLarge(size, capacity)
        val records = message.records
        val first = records.first()
        if (!socialUrl.isNullOrBlank() && first.toUri() == null) {
            return WriteResult.Failed("Could not publish the link. Check for duplicate links.")
        }
        if (socialUrl.isNullOrBlank() && !medical.isEmpty && first.toMimeType() != "text/plain") {
            return WriteResult.Failed("Could not publish the medical text.")
        }
        // Verify the exact bytes and the ticket/profile checksum before reporting success.
        readRaw(uid, records)
        write(message)
        if (read() != message) return WriteResult.Failed("Could not verify the write. Scan again.")
        return WriteResult.Written
    }

    /**
     * Scrie personalizarea pe brățara [tag]. Recitește conținutul chiar înainte de scriere (nu din cache),
     * ca să nu pierdem date scrise între timp de Gate. Doar pe aceeași brățară care a fost scanată.
     */
    fun write(tag: Tag, expectedTagId: String, medical: MedicalProfile, socialUrl: String?): WriteResult {
        if (tag.id.joinToString(":") { "%02X".format(it) } != expectedTagId) return WriteResult.DifferentWristband
        val ndef = Ndef.get(tag) ?: return WriteResult.Unsupported
        return try {
            ndef.connect()
            if (!ndef.isWritable) return WriteResult.ReadOnly
            store(expectedTagId.replace(":", ""), medical, socialUrl, ndef.maxSize,
                read = {
                    val live = ndef.ndefMessage
                    require(live != null || ndef.cachedNdefMessage == null) { "Could not reread band. Lift and retry." }
                    live
                }, write = { ndef.writeNdefMessage(it) })
        } catch (e: IllegalArgumentException) {
            WriteResult.Failed(e.message ?: "Invalid RAW band")
        } catch (e: TagLostException) {
            WriteResult.Failed("keep the wristband against the phone until it's done.")
        } catch (e: IOException) {
            WriteResult.Failed(e.message ?: "I/O error")
        } catch (e: FormatException) {
            WriteResult.Failed(e.message ?: "invalid NDEF format")
        } finally {
            runCatching { ndef.close() }
        }
    }
}

// ---------- Link social (din pachetul original, mesaje traduse) ----------

enum class SocialPlatform(val label: String, val domain: String) {
    INSTAGRAM("Instagram", "instagram.com"),
    TIKTOK("TikTok", "tiktok.com"),
    LINKTREE("Linktree", "linktr.ee"),
}

sealed interface SanitizationResult {
    data class Accepted(val httpsUrl: String) : SanitizationResult
    data class Rejected(val reason: String) : SanitizationResult
}

object ContentSanitizer {
    private val disallowedWords = setOf(
        "fuck", "shit", "bitch", "bastard",
        "pula", "pizda", "muie", "cacat", "rahat",
    )
    private val usernamePattern = Regex("[A-Za-z0-9._]{1,30}")

    fun sanitizeSocialLink(input: String, platform: SocialPlatform? = null): SanitizationResult {
        var normalized = Normalizer.normalize(input.trim(), Normalizer.Form.NFKC).filterNot(Char::isISOControl)

        if (normalized.isBlank()) return SanitizationResult.Rejected("Enter a link or a username.")
        if (normalized.any(Char::isWhitespace)) return SanitizationResult.Rejected("The link can't contain spaces.")

        val isUrl = normalized.startsWith("https://", ignoreCase = true) || normalized.startsWith("http://", ignoreCase = true) ||
            SocialPlatform.entries.any { p -> listOf("", "www.", "m.").any { normalized.startsWith(it + p.domain + "/", ignoreCase = true) } }
        if (isUrl) {
            // Linkurile copiate din aplicații vin cu parametri de urmărire (?igsh=…, ?avpt=…, ?utm_…) și uneori fără https.
            // Îi scoatem: nu identifică profilul, iar pe brățară lăsăm doar adresa curată.
            normalized = normalized.substringBefore('#').substringBefore('?')
            if (normalized.startsWith("http://", ignoreCase = true)) normalized = "https://" + normalized.substring(7)
            if (!normalized.startsWith("https://", ignoreCase = true)) normalized = "https://$normalized"
            normalized = normalized.trimEnd('/')
        }
        if (containsDisallowedWord(normalized)) return SanitizationResult.Rejected("The link or username contains a word that isn't allowed.")

        val candidate = if (isUrl) {
            normalized
        } else {
            val selected = platform ?: return SanitizationResult.Rejected("Pick a platform for the username.")
            val username = normalized.removePrefix("@")
            if (!usernamePattern.matches(username)) return SanitizationResult.Rejected("The username contains characters that aren't allowed.")
            "https://${selected.domain}/$username"
        }

        val uri = try {
            URI(candidate)
        } catch (_: Exception) {
            return SanitizationResult.Rejected("That link isn't valid.")
        }
        val host = uri.host?.lowercase(Locale.ROOT) ?: return SanitizationResult.Rejected("The link needs a valid domain.")
        val platformOfHost = SocialPlatform.entries.firstOrNull { p -> host == p.domain || host == "www.${p.domain}" || host == "m.${p.domain}" }
        val path = uri.rawPath.orEmpty()

        if (!uri.scheme.equals("https", ignoreCase = true) ||
            uri.rawUserInfo != null ||
            (uri.port != -1 && uri.port != 443) ||
            platformOfHost == null ||
            path.contains("%")
        ) {
            return SanitizationResult.Rejected("Only Instagram, TikTok or Linktree links are allowed.")
        }
        val segments = path.split('/').filter(String::isNotEmpty)
        if (segments.isEmpty()) return SanitizationResult.Rejected("The link must point to your profile, e.g. instagram.com/yourname.")
        if (segments.any { !Regex("[A-Za-z0-9._@-]{1,64}").matches(it) }) {
            return SanitizationResult.Rejected("The link contains characters that aren't allowed.")
        }
        // Formă unică, sigură la deschidere: https://www.instagram.com/handle (fără slash final sau parametri).
        val canonicalHost = if (platformOfHost == SocialPlatform.LINKTREE) platformOfHost.domain else "www.${platformOfHost.domain}"
        val url = "https://$canonicalHost/${segments.joinToString("/")}"
        if (platformOfHost == SocialPlatform.INSTAGRAM && !isInstagramProfile(url)) {
            return SanitizationResult.Rejected("Enter an Instagram handle or a profile link, without a post or reel.")
        }
        return SanitizationResult.Accepted(url)
    }

    private fun containsDisallowedWord(value: String): Boolean =
        Normalizer.normalize(value, Normalizer.Form.NFKD).lowercase(Locale.ROOT)
            .split(Regex("[^a-z0-9]+")).filter(String::isNotBlank).any(disallowedWords::contains)
}
