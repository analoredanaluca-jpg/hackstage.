package com.example.questsapp.bracelet

import android.nfc.FormatException
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.Tag
import android.nfc.TagLostException
import android.nfc.tech.Ndef
import java.io.IOException
import java.net.URI
import java.text.Normalizer
import java.util.Locale

/*
 * Personalizarea brățării, adaptată din pachetul "nfc-extension".
 *
 * Diferența importantă față de pachetul original: NU se rescrie toată brățara.
 * Pe brățară sunt deja date de la Gate (primul record = biletul, apoi brand-uri / față) și punctele.
 * Păstrăm toate recordurile existente, în aceeași ordine, și doar adăugăm / înlocuim recordurile noastre
 * la final: linkul social (record URI) și profilul medical (record Text care începe cu [MEDICAL_PREFIX]).
 */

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

    /** Citește personalizarea noastră existentă de pe brățară, dacă există. */
    fun readCustomization(message: NdefMessage?): WristbandCustomization {
        val records = message?.records.orEmpty()
        val social = records.firstOrNull(::isOurUri)?.toUri()?.toString().orEmpty()
        val medicalText = records.firstNotNullOfOrNull { r -> decodeText(r)?.takeIf { it.startsWith(MEDICAL_PREFIX) } }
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

    /**
     * Mesajul nou: toate recordurile existente care nu sunt ale noastre, în ordinea lor (biletul rămâne primul),
     * urmate de linkul social și de profilul medical. Câmpurile goale nu se scriu.
     */
    fun merge(existing: NdefMessage?, medical: MedicalProfile, socialUrl: String?): NdefMessage {
        val kept = existing?.records.orEmpty().filterNot { isOurUri(it) || isOurMedical(it) || it.tnf == NdefRecord.TNF_EMPTY }
        val ours = buildList {
            if (!socialUrl.isNullOrBlank()) add(NdefRecord.createUri(socialUrl))
            if (!medical.isEmpty) add(NdefRecord.createTextRecord("en", MEDICAL_PREFIX + medicalPayload(medical)))
        }
        val all = kept + ours
        // Un mesaj NDEF nu poate fi gol: dacă nu rămâne nimic, scriem un record gol.
        return NdefMessage((all.ifEmpty { listOf(NdefRecord(NdefRecord.TNF_EMPTY, null, null, null)) }).toTypedArray())
    }

    private fun medicalPayload(m: MedicalProfile): String = listOf(
        "A" to m.allergies, "C" to m.conditions, "T" to m.treatment, "B" to m.bloodGroup, "I" to m.emergencyContact,
    ).filter { (_, v) -> v.isNotBlank() }.joinToString(";") { (k, v) -> "$k:${compact(v)}" }

    private fun compact(value: String): String = value
        .filterNot(Char::isISOControl).trim()
        .replace(Regex("\\s+"), " ")
        .replace(';', ',')

    // Gate nu scrie niciodată recorduri URI, deci orice URI de pe brățară e linkul nostru social.
    private fun isOurUri(r: NdefRecord): Boolean =
        (r.tnf == NdefRecord.TNF_WELL_KNOWN && r.type.contentEquals(NdefRecord.RTD_URI)) || r.tnf == NdefRecord.TNF_ABSOLUTE_URI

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
            val current = ndef.ndefMessage
            val message = WristbandRecords.merge(current, medical, socialUrl)
            val size = message.toByteArray().size
            if (size > ndef.maxSize) return WriteResult.TooLarge(size, ndef.maxSize)
            ndef.writeNdefMessage(message)
            WriteResult.Written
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
        val normalized = Normalizer.normalize(input.trim(), Normalizer.Form.NFKC).filterNot(Char::isISOControl)

        if (normalized.isBlank()) return SanitizationResult.Rejected("Enter a link or a username.")
        if (normalized.any(Char::isWhitespace)) return SanitizationResult.Rejected("The link can't contain spaces.")
        if (containsDisallowedWord(normalized)) return SanitizationResult.Rejected("The link or username contains a word that isn't allowed.")

        val candidate = if (normalized.startsWith("https://", ignoreCase = true) || normalized.startsWith("http://", ignoreCase = true)) {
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
        val allowedHosts = SocialPlatform.entries.flatMap { listOf(it.domain, "www.${it.domain}") }

        if (!uri.scheme.equals("https", ignoreCase = true) ||
            uri.rawUserInfo != null ||
            (uri.port != -1 && uri.port != 443) ||
            host !in allowedHosts ||
            uri.rawQuery != null ||
            uri.rawFragment != null ||
            uri.rawPath.orEmpty().contains("%")
        ) {
            return SanitizationResult.Rejected("Only HTTPS Instagram, TikTok or Linktree links are allowed, without parameters.")
        }
        return SanitizationResult.Accepted(uri.toASCIIString())
    }

    private fun containsDisallowedWord(value: String): Boolean =
        Normalizer.normalize(value, Normalizer.Form.NFKD).lowercase(Locale.ROOT)
            .split(Regex("[^a-z0-9]+")).filter(String::isNotBlank).any(disallowedWords::contains)
}
