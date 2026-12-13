package com.example.memelcscanare

import java.util.Base64
import org.junit.Assert.*
import org.junit.Test
import ro.hackstage.band.RawBand

class RawBandTest {
    private val fixture = Base64.getDecoder().decode("SFMCAQYCUEFTUy0xR0GHEuqibtL28AAAAAAAAAAAWvFM5w==")

    @Test fun pythonVectorRoundTripsAndStampPreservesSignature() {
        val raw = RawBand.decode("0401", fixture)
        assertEquals("PASS-1", raw.passId)
        assertEquals("GA", raw.tier)
        assertEquals("464b5c85453ed65e644f45b9e7c29668", raw.digest)
        assertArrayEquals(fixture, raw.encode("0401"))
        val stamped = RawBand.decode("0401", raw.encode("0401", 1L shl 62,
            listOf(RawBand.Extra(221, byteArrayOf(4, 5)))))
        assertEquals(raw.digest, stamped.digest)
        assertEquals(1L shl 62, stamped.visits)
        assertArrayEquals(byteArrayOf(4, 5), stamped.extras.single().bytes)
    }

    @Test fun rejectCopiedTruncatedAndModifiedData() {
        assertTrue(runCatching { RawBand.decode("0402", fixture) }.isFailure)
        for (i in fixture.indices) {
            assertTrue(runCatching { RawBand.decode("0401", fixture.copyOf(i)) }.isFailure)
            val bad = fixture.clone()
            bad[i] = (bad[i].toInt() xor 1).toByte()
            assertTrue(runCatching { RawBand.decode("0401", bad) }.isFailure)
        }
    }
}
