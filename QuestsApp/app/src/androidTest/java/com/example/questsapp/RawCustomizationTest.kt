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
        val url = "https://instagram.com/demo"
        val edited = WristbandRecords.merge(uid, original, medical, url)
        val raw = readRaw(uid, edited.records)!!
        assertEquals(1, edited.records.size)
        assertEquals(7L, raw.visits)
        assertEquals(core.digest, raw.digest)
        val records = NdefMessage(raw.extras.mapNotNull { it.record() }.toTypedArray())
        assertEquals(1500, BraceletParser.parsePoints(records))
        assertEquals(WristbandCustomization(medical, url), WristbandRecords.readCustomization(records))
        assertEquals(original, WristbandRecords.merge(uid, edited, MedicalProfile(), null))
        assertTrue(runCatching { WristbandRecords.merge("0402", edited, medical, url) }.isFailure)
    }
}
