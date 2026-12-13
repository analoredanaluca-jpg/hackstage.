package com.example.questsapp

import android.content.Intent
import android.nfc.NfcAdapter
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.util.Base64
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import com.example.questsapp.bracelet.*
import org.junit.Assert.*
import org.junit.Test
import ro.hackstage.band.*

class RawCustomizationTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun medicalOnlyTapDisplaysOffline() {
        val saved = WristbandRecords.merge("0401", ticket, MedicalProfile(allergies = "Synthetic allergy"), null)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = tap(saved).setPackage(context.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ActivityScenario.launch<MedicalTapActivity>(intent).use {
            compose.onNodeWithText("Allergies: Synthetic allergy").assertIsDisplayed()
        }
    }

    private val ticket = rawMessage(Base64.decode("SFMCAQYCUEFTUy0xR0GHEuqibtL28AAAAAAAAAAAWvFM5w==", 0))

    private fun tap(message: NdefMessage) = Intent(NfcAdapter.ACTION_NDEF_DISCOVERED)
        .setType("text/plain")
        .putExtra(NfcAdapter.EXTRA_ID, byteArrayOf(4, 1))
        .putExtra(NfcAdapter.EXTRA_NDEF_MESSAGES, arrayOf(message))

    @Test fun writeReadBackAndDispatch() {
        var tag = ticket
        fun save(medical: MedicalProfile, link: String?) {
            val result = WristbandWriter.store("0401", medical, link, 492, { tag }) {
                tag = NdefMessage(it.toByteArray())
            }
            assertEquals(WriteResult.Written, result)
            assertEquals("PASS-1", readRaw("0401", tag.records)!!.passId)
        }
        val medical = MedicalProfile("Test allergy", "Test condition", "Test treatment", "A+", "Test contact")
        save(MedicalProfile(), "@demo")
        assertEquals("https://www.instagram.com/demo", tag.records.first().toUri().toString())
        assertNull(medicalTapText(tap(tag)))
        save(medical, "@demo")
        assertEquals("https://www.instagram.com/demo", tag.records.first().toUri().toString())
        assertNull(medicalTapText(tap(tag)))
        save(medical, null)
        assertEquals("text/plain", tag.records.first().toMimeType())
        val content = requireNotNull(medicalTapText(tap(tag)))
        assertTrue(content.contains("Allergies: Test allergy"))
        assertTrue(content.contains("Emergency contact: Test contact"))
        assertFalse(content.contains("PASS-1"))
        assertNull(medicalTapText(tap(tag).putExtra(NfcAdapter.EXTRA_ID, byteArrayOf(4, 2))))
        assertNull(medicalTapText(tap(NdefMessage(NdefRecord.createTextRecord("en", "Other tag")))))
        save(MedicalProfile(), null)
        assertEquals(ticket, tag)
    }

    @Test fun customizeLegacyPointsAndBlankTagsWithoutGateUpgrade() {
        val ticketText = NdefRecord.createTextRecord("en", "PASS-1|A|GA|0401|abcdef123456")
        val points = NdefRecord.createMime(POINTS_MIME_TYPE, "1500".toByteArray())
        val sponsor = NdefRecord.createMime("application/vnd.hackstage.brands-v1", ByteArray(8))
        val medical = MedicalProfile(allergies = "Synthetic")
        for (original in listOf(NdefMessage(ticketText, points, sponsor), NdefMessage(points), null)) {
            var tag: NdefMessage? = original
            fun save(link: String?) {
                assertEquals(WriteResult.Written, WristbandWriter.store("0401", medical, link, 492,
                    { tag }, { tag = NdefMessage(it.toByteArray()) }))
            }
            save("@demo")
            assertEquals("https://www.instagram.com/demo", tag!!.records.first().toUri().toString())
            save(null)
            assertEquals("Allergies: Synthetic", medicalTapText(tap(tag!!)))
            assertEquals(medical, WristbandRecords.readCustomization(tag).medical)
            assertEquals(original?.records.orEmpty().toList(), tag!!.records.drop(1))
            assertEquals(BraceletParser.parsePoints(original), BraceletParser.parsePoints(tag))
        }
        assertTrue(runCatching {
            WristbandRecords.merge("0402", NdefMessage(ticketText), medical, null)
        }.isFailure)
        val damaged = NdefRecord(NdefRecord.TNF_UNKNOWN, null, null, byteArrayOf(72, 83, 2))
        assertTrue(runCatching { WristbandRecords.merge("0401", NdefMessage(damaged), medical, null) }.isFailure)
    }

    @Test fun capacityAndWriteVerification() {
        var writes = 0
        fun save(capacity: Int) = WristbandWriter.store("0401", MedicalProfile(), "@demo",
            capacity, { ticket }, { writes++ })
        assertTrue(save(30) is WriteResult.TooLarge)
        assertEquals(0, writes)
        assertTrue(save(492) is WriteResult.Failed)
        assertEquals(1, writes)
    }

    @Test fun editAndRemoveProfileWithoutChangingTicketPointsOrVisits() {
        val uid = "0401"
        val core = RawBand.decode(uid, Base64.decode("SFMCAQYCUEFTUy0xR0GHEuqibtL28AAAAAAAAAAAWvFM5w==", 0))
        val points = NdefRecord.createMime(POINTS_MIME_TYPE, "1500".toByteArray())
        val original = rawMessage(core.encode(uid, 7L, listOf(extraOf(points), RawBand.Extra(222, byteArrayOf(1)))))
        val medical = MedicalProfile(allergies = "test")
        val url = "https://www.instagram.com/demo"
        val edited = NdefMessage(WristbandRecords.merge(uid, original, medical, "@demo").toByteArray())
        val raw = readRaw(uid, edited.records)!!
        assertEquals(3, edited.records.size)
        assertEquals(NdefRecord.createUri(url), edited.records.first())
        assertTrue(isRaw(edited.records.last()))
        val stamped = profileMessage(raw, uid, 15L)
        assertEquals(url, stamped.records.first().toUri().toString())
        assertEquals(15L, readRaw(uid, stamped.records)!!.visits)
        val mixed = edited.records.copyOf()
        mixed[0] = NdefRecord.createUri("https://example.com")
        assertTrue(runCatching { readRaw(uid, mixed) }.isFailure)
        val medicalOnly = WristbandRecords.merge(uid, edited, medical, null)
        assertEquals("text/plain", medicalOnly.records.first().toMimeType())
        assertTrue(medicalOnly.records.first().payload.decodeToString().contains("Allergies: test"))
        val restored = readRaw(uid, NdefMessage(medicalOnly.toByteArray()).records)!!
        assertEquals(core.digest, restored.digest)
        assertEquals("A:test", restored.extras.single { it.type == RawBand.MEDICAL }.bytes.decodeToString())
        assertEquals(7L, raw.visits)
        assertEquals(core.digest, raw.digest)
        val records = WristbandRecords.details(raw, edited.records)
        assertEquals(1500, BraceletParser.parsePoints(records))
        assertEquals(WristbandCustomization(medical, url), WristbandRecords.readCustomization(records))
        val legacy = rawMessage(core.encode(uid, 7L, raw.extras + extraOf(NdefRecord.createUri(url))))
        assertEquals(edited, WristbandRecords.merge(uid, legacy, medical, url))
        val changed = WristbandRecords.merge(uid, edited, medical, "instagram.com/other/?igsh=x")
        assertEquals("https://www.instagram.com/other", changed.records.first().toUri().toString())
        assertEquals(3, changed.records.size)
        val privateLink = WristbandRecords.merge(uid, changed, medical, "https://linktr.ee/demo")
        assertEquals("https://linktr.ee/demo", privateLink.records.first().toUri().toString())
        assertTrue(runCatching { WristbandRecords.merge(uid, edited, medical, "https://evil.com/x") }.isFailure)
        assertEquals(original, WristbandRecords.merge(uid, edited, MedicalProfile(), null))
        assertTrue(runCatching { WristbandRecords.merge("0402", edited, medical, url) }.isFailure)
    }
}
