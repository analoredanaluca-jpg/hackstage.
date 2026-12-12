package com.example.scannermemelc

import org.junit.Assert.*
import org.junit.Test

class BrandCardTest {
    @Test fun visitsAreBigEndianAndIdempotent() {
        val mask = addVisit(addVisit(addVisit(null, 0), 5), 62)
        assertArrayEquals(byteArrayOf(64, 0, 0, 0, 0, 0, 0, 33), mask)
        assertArrayEquals(mask, addVisit(mask, 5))
    }

    @Test fun rejectsInvalidRecordsAndBits() {
        assertTrue(runCatching { addVisit(ByteArray(7), 0) }.isFailure)
        assertTrue(runCatching { addVisit(ByteArray(8) { -1 }, 0) }.isFailure)
        assertTrue(runCatching { addVisit(null, 63) }.isFailure)
        assertTrue(runCatching { addVisit(null, -1) }.isFailure)
    }
}
