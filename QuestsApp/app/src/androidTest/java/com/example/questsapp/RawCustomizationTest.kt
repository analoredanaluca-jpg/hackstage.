package com.example.questsapp

import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.util.Base64
import com.example.questsapp.bracelet.*
import org.junit.Assert.*
import org.junit.Test
import ro.hackstage.band.*

class RawCustomizationTest {
    @Test fun editAndRemoveProfileWithoutChangingTicketPointsOrVisits() {
        val uid = "0401"
        val core = RawBand.decode(uid, Base64.decode("SFMCAQYCUEFTUy0xR0GHEuqibtL28AAAAAAAAAAAWvFM5w==", 0))
        val points = NdefRecord.createMime(POINTS_MIME_TYPE, "1500".toByteArray())
        val original = rawMessage(core.encode(uid, 7L, listOf(extraOf(points), RawBand.Extra(222, byteArrayOf(1)))))
        val medical = MedicalProfile(allergies = "test")
        val url = "https://www.instagram.com/demo"
        val edited = NdefMessage(WristbandRecords.merge(uid, original, medical, "@demo").toByteArray())
        val raw = readRaw(uid, edited.records)!!
        assertEquals(2, edited.records.size)
        assertEquals(NdefRecord.createUri(url), edited.records.first())
        assertTrue(isRaw(edited.records.last()))
        assertFalse(raw.extras.any { it.type == RawBand.URI })
        assertEquals(7L, raw.visits)
        assertEquals(core.digest, raw.digest)
        val records = WristbandRecords.details(raw, edited.records)
        assertEquals(1500, BraceletParser.parsePoints(records))
        assertEquals(WristbandCustomization(medical, url), WristbandRecords.readCustomization(records))
        val legacy = rawMessage(core.encode(uid, 7L, raw.extras + extraOf(NdefRecord.createUri(url))))
        assertEquals(edited, WristbandRecords.merge(uid, legacy, medical, url))
        val changed = WristbandRecords.merge(uid, edited, medical, "instagram.com/other/?igsh=x")
        assertEquals("https://www.instagram.com/other", changed.records.first().toUri().toString())
        assertEquals(2, changed.records.size)
        val privateLink = WristbandRecords.merge(uid, changed, medical, "https://linktr.ee/demo")
        assertTrue(isRaw(privateLink.records.single()))
        assertTrue(runCatching { WristbandRecords.merge(uid, edited, medical, "https://evil.com/x") }.isFailure)
        assertEquals(original, WristbandRecords.merge(uid, edited, MedicalProfile(), null))
        assertTrue(runCatching { WristbandRecords.merge("0402", edited, medical, url) }.isFailure)
    }
}
