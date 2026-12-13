package com.example.memelcscanare

import android.nfc.tech.MifareUltralight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BandClearTest {

    @Test
    fun lastType2UserPageStaysWithinTagUserMemory() {
        // NTAG215 (maxSize 492 -> pages 4..126, well below dynamic lock page 130)
        assertEquals(126, lastType2UserPage(492, MifareUltralight.TYPE_UNKNOWN))
        // NTAG213 (maxSize 137 -> pages 4..37, below dynamic lock page 40)
        assertEquals(37, lastType2UserPage(137, MifareUltralight.TYPE_UNKNOWN))
        // Ultralight (hard limit page 15) and Ultralight C (hard limit page 39)
        assertEquals(15, lastType2UserPage(144, MifareUltralight.TYPE_ULTRALIGHT))
        assertEquals(39, lastType2UserPage(500, MifareUltralight.TYPE_ULTRALIGHT_C))
    }

    @Test
    fun parseClearBandResponseHandlesClearedUnboundAndErrors() {
        val cleared = parseClearBandResponse(
            200,
            """{"ok":true,"cleared":true,"wristband_uid":"04A1B2C3D4","pass_id":"PASS-0006"}"""
        )
        assertEquals(ClearServerResult.Cleared("PASS-0006"), cleared)

        val unbound = parseClearBandResponse(
            200,
            """{"ok":true,"cleared":false,"wristband_uid":"04A1B2C3D4","pass_id":null}"""
        )
        assertEquals(ClearServerResult.AlreadyUnbound, unbound)

        val unsupported = parseClearBandResponse(404, """{"detail":"Not Found"}""")
        assertTrue(unsupported is ClearServerResult.Failed)
    }
}
