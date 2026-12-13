package com.example.memelcscanare

import android.nfc.NdefMessage
import android.nfc.NdefRecord
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import ro.hackstage.band.*

class BandRepairTest {
    private val binding = RepairBinding("0401", "PASS-1", "SFMCAQYCUEFTUy0xR0GHEuqibtL28AAAAAAAAAAAWvFM5w==")
    private val legacy = "PASS-1|A|GA|0401|abcdef123456"
    private val brand = NdefRecord.createMime("application/vnd.hackstage.brands-v1", byteArrayOf(0,0,0,0,0,0,0,5))
    private fun text(body: String) = NdefRecord.createTextRecord("en", body)

    @Test fun recoverBoundTicketThroughTestGateway() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("photoFixture") == "true")
        val server = "https://127.0.0.1:18443"
        val active = getRepairBinding(server, "04A1B2C3D4")
        assertEquals("PASS-0006", active.passId)
        val original = NdefMessage(text(active.passId), brand)
        val plan = requireNotNull(planRepair(active, original, 500, true).plan)
        assertEquals(active, getRepairBinding(server, active.uid))
        assertTrue(planRepair(active, NdefMessage(plan.replacement.toByteArray()), 500, true).verified)
        assertEquals(7L, readRaw(active.uid, plan.replacement.records)!!.visits)
        assertTrue(runCatching { getRepairBinding(server, "00FF00FF") }.exceptionOrNull() is BandProblem)
    }

    @Test fun issuePlainBandThroughGateway() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("photoFixture") == "true")
        val server = "https://127.0.0.1:18443"
        val uid = "04ABCDEF110022"
        val pass = "PASS-0005"
        val result = GateApiClient.bindWristbandBlocking(server, pass, uid, capacity = 144)
        val raw = result.rawBand(uid, pass)
        assertNull(raw.face)
        assertEquals(getRepairBinding(server, uid).raw().digest, raw.digest)
        val card = rawMessage(raw.encode(uid, 1L shl 62))
        assertTrue(planRepair(getRepairBinding(server, uid), card, 144, true).verified)
        val wrong = com.example.scannermemelc.bandLookup("04000000", card.records)
        assertTrue(wrong.damaged)
    }

    @Test fun diagnoseOfflineWithoutDisplayingRawPayloads() {
        assertEquals("No ticket record", localBandStatus(binding.uid, null))
        assertEquals("Legacy or incomplete ticket", localBandStatus(binding.uid, NdefMessage(text("PASS-1"))))
        assertEquals("Stored UID mismatch", localBandStatus("AAFF", NdefMessage(text(legacy))))
        assertEquals("Signed ticket present · Brand record present",
            localBandStatus(binding.uid, NdefMessage(text(legacy), brand)))
    }

    @Test fun legacyAndIncompleteTicketsKeepBrandAndQuestRecords() {
        val points = NdefRecord.createMime("application/vnd.hackstage.points", byteArrayOf(7))
        for (old in listOf("PASS-1", "PASS-1|A|", "PASS-1|A|VIP|0401", "PASS-1|A|GA|0401|bad")) {
            val card = NdefMessage(text(old), brand, points)
            val plan = requireNotNull(planRepair(binding, card, 500, true).plan)
            val raw = readRaw(binding.uid, plan.replacement.records)!!
            assertEquals(5L, raw.visits)
            assertEquals(points, raw.extras.single().record())
            assertEquals(1, plan.replacement.records.size)
            assertTrue(planRepair(binding, plan.replacement, 500, true).verified)
            assertNull(planRepair(binding, plan.replacement, 500, true).plan)
            assertEquals(plan, planRepair(binding, NdefMessage(card.toByteArray()), 500, true).plan)
            assertNotEquals(plan, planRepair(binding, NdefMessage(text(old)), 500, true).plan)
        }
    }

    @Test fun restoreMissingTicketAndRequireConfirmationToFormat() {
        assertTrue(planRepair(binding, null, null, true).plan!!.format)
        assertFalse(planRepair(binding, null, 500, true).plan!!.format)
        val restored = planRepair(binding, NdefMessage(brand), 500, true).plan!!.replacement
        assertEquals(5L, readRaw(binding.uid, restored.records)!!.visits)
    }

    @Test fun convertSignedCardAndKeepCustomization() {
        val uri = NdefRecord.createUri("https://instagram.com/demo")
        val medical = text("MED A:test")
        val old = NdefMessage(text(legacy), uri, medical, brand)
        val message = planRepair(binding, old, 492, true).plan!!.replacement
        assertTrue(message.byteArrayLength < old.byteArrayLength)
        val raw = readRaw(binding.uid, message.records)!!
        assertEquals(listOf(uri, medical), raw.extras.map { it.record() })
        assertNull(planRepair(binding, message, 492, true).plan)
        assertNull(planRepair(binding, NdefMessage(message.records.first(), brand), 492, true).plan)
        assertNull(planRepair(binding, old, 40, true).plan)
    }

    @Test fun readAndUpgradeCustomizedLegacyBand() {
        val uri = NdefRecord.createUri("https://www.instagram.com/demo")
        val tag = NdefMessage(uri, text(legacy), brand)
        val lookup = com.example.scannermemelc.bandLookup(binding.uid, tag.records)
        assertFalse(lookup.damaged)
        assertEquals(binding.uid, lookup.uid)
        assertTrue(com.example.scannermemelc.bandLookup("0402", tag.records).damaged)
        val updated = planRepair(binding, tag, 492, true).plan!!.replacement
        assertEquals(uri, updated.records.first())
        assertEquals(5L, readRaw(binding.uid, updated.records)!!.visits)
    }

    @Test fun preservePublishedMedicalProfileThroughRepair() {
        val uid = binding.uid
        val raw = binding.raw()
        val message = profileMessage(raw, uid, 5, listOf(extraOf(text("MED A:test"))))
        assertEquals("text/plain", message.records.first().toMimeType())
        assertTrue(planRepair(binding, message, 492, true).verified)
        assertNull(planRepair(binding, NdefMessage(message.records.last()), 492, true).plan)
    }

    @Test fun preserveInstagramThroughStampAndRepair() {
        val uid = binding.uid
        val profile = NdefRecord.createUri("https://www.instagram.com/demo")
        val bytes = binding.raw().encode(uid, 5)
        val card = NdefMessage(rawMessage(bytes, profile).toByteArray())
        val raw = com.example.scannermemelc.bandLookup(uid, card.records).raw!!
        assertEquals(binding.raw().digest, raw.digest)
        assertTrue(planRepair(binding, card, 492, true).verified)
        val stamped = rewriteMessage(card.records, raw, uid, 7, raw.extras)
        assertEquals(profile, stamped.records.first())
        assertEquals(7L, readRaw(uid, stamped.records)!!.visits)
        val damaged = bytes.clone()
        damaged[15] = (damaged[15].toInt() xor 1).toByte()
        val broken = rawMessage(damaged, profile)
        assertEquals(card, planRepair(binding, broken, card.byteArrayLength, true).plan!!.replacement)
        assertNull(planRepair(binding, broken, card.byteArrayLength - 1, true).plan)
        val binary = card.records.last()
        for (invalid in listOf(NdefMessage(profile), NdefMessage(binary, profile),
            NdefMessage(profile, profile, binary), NdefMessage(profile, binary, binary),
            NdefMessage(NdefRecord.createUri("https://example.org/demo"), binary))) {
            assertTrue(com.example.scannermemelc.bandLookup(uid, invalid.records).damaged)
            assertNull(planRepair(binding, invalid, 492, true).plan)
        }
    }

    @Test fun recoverDamagedSignatureButNeverInventMissingVisits() {
        val bytes = binding.raw().encode(binding.uid, 5)
        val damaged = bytes.clone()
        damaged[19] = (damaged[19].toInt() xor 1).toByte()
        val plan = planRepair(binding, rawMessage(damaged), 492, true).plan!!
        assertEquals(rawMessage(bytes), plan.replacement)
        damaged[29] = 0
        assertNull(planRepair(binding, rawMessage(damaged), 492, true).plan)
        val interrupted = rawMessage(bytes.copyOf(20))
        assertNotNull(planRepair(binding, interrupted, 492, true).plan)
    }

    @Test fun protectOtherCardsAndUnwritableData() {
        assertNull(planRepair(binding, null, 8, true).plan)
        assertNull(planRepair(binding, null, 500, false).plan)
        for (record in listOf(text("PASS-2"), text("PASS-1|A|GA|1234"), NdefRecord.createUri("https://example.org"))) {
            assertNull(planRepair(binding, NdefMessage(record), 500, true).plan)
        }
    }
}
