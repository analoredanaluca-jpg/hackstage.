package com.example.memelcscanare

import android.nfc.NdefMessage
import android.nfc.NdefRecord
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class BandRepairTest {
    private val binding = BandBinding("0401", "PASS-1", "PASS-1|A|GA|0401|abcdef123456")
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
        assertEquals(brand, plan.replacement.records[1])
        assertTrue(runCatching { getRepairBinding(server, "00FF00FF") }.exceptionOrNull() is BandProblem)
    }

    @Test fun diagnoseOfflineWithoutDisplayingRawPayloads() {
        assertEquals("No ticket record", localBandStatus(binding.uid, null))
        assertEquals("Legacy or incomplete ticket", localBandStatus(binding.uid, NdefMessage(text("PASS-1"))))
        assertEquals("Stored UID mismatch", localBandStatus("AAFF", NdefMessage(text(binding.payload))))
        assertEquals("Signed ticket present · Brand record present",
            localBandStatus(binding.uid, NdefMessage(text(binding.payload), brand)))
    }

    @Test fun legacyAndIncompleteTicketsKeepBrandAndQuestRecords() {
        val points = NdefRecord.createMime("application/vnd.hackstage.points", byteArrayOf(7))
        for (old in listOf("PASS-1", "PASS-1|A|", "PASS-1|A|VIP|0401", "PASS-1|A|GA|0401|bad")) {
            val card = NdefMessage(text(old), brand, points)
            val plan = requireNotNull(planRepair(binding, card, 500, true).plan)
            assertEquals(NdefMessage(text(binding.payload), brand, points), plan.replacement)
            assertTrue(planRepair(binding, plan.replacement, 500, true).verified)
            assertNull(planRepair(binding, plan.replacement, 500, true).plan)
            assertEquals(plan, planRepair(binding, NdefMessage(card.toByteArray()), 500, true).plan)
            assertNotEquals(plan, planRepair(binding, NdefMessage(text(old)), 500, true).plan)
        }
    }

    @Test fun restoreMissingTicketAndRequireConfirmationToFormat() {
        assertTrue(planRepair(binding, null, null, true).plan!!.format)
        assertFalse(planRepair(binding, null, 500, true).plan!!.format)
        assertEquals(NdefMessage(text(binding.payload), brand),
            planRepair(binding, NdefMessage(brand), 500, true).plan!!.replacement)
    }

    @Test fun protectOtherCardsAndUnwritableData() {
        assertNull(planRepair(binding, null, 8, true).plan)
        assertNull(planRepair(binding, null, 500, false).plan)
        for (record in listOf(text("PASS-2"), text("PASS-1|A|GA|1234"), NdefRecord.createUri("https://example.org"))) {
            assertNull(planRepair(binding, NdefMessage(record), 500, true).plan)
        }
    }
}
