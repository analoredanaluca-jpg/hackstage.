package com.example.scannermemelc

import org.junit.Assert.*
import org.junit.Test

class BrandCardTest {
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
}
