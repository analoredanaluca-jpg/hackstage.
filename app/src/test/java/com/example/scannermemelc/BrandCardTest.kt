package com.example.scannermemelc

import org.junit.Assert.*
import org.junit.Test
import ro.hackstage.band.Booth

class BrandCardTest {
    @Test fun onlySelectedBoothsAreMarked() {
        val mask = addVisit(addVisit(1L shl 62, Booth.AQUA_ZERO.bit), Booth.SPONSOR_X.bit)
        assertEquals(listOf(Booth.AQUA_ZERO, Booth.SPONSOR_X), Booth.entries.filter { it.visited(mask) })
        assertEquals(mask, addVisit(mask, Booth.AQUA_ZERO.bit))
        assertEquals(5L or (1L shl 62), mask)
    }

    @Test fun visitsAreBigEndianAndIdempotent() {
        val mask = addVisit(addVisit(addVisit(0L, 0), 5), 62)
        assertArrayEquals(byteArrayOf(64, 0, 0, 0, 0, 0, 0, 33), java.nio.ByteBuffer.allocate(8).putLong(mask).array())
        assertEquals(mask, addVisit(mask, 5))
    }

    @Test fun rejectsInvalidRecordsAndBits() {
        assertTrue(runCatching { addVisit(-1L, 0) }.isFailure)
        assertTrue(runCatching { addVisit(0L, 63) }.isFailure)
        assertTrue(runCatching { addVisit(0L, -1) }.isFailure)
    }

    @Test fun formatsVisitedBoothsAndCustomBits() {
        val mask = addVisit(addVisit(0L, Booth.AQUA_ZERO.bit), 5)
        assertEquals(listOf(0, 5), visitedBits(mask))
        assertEquals("Booth 1 · AquaZero, Sponsor bit 5", formatBooths(mask))
        assertEquals("", formatBooths(0L))
    }
}
