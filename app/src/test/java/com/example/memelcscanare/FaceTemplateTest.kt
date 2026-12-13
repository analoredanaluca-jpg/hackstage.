package com.example.memelcscanare

import org.junit.Assert.*
import org.junit.Test

class FaceTemplateTest {
    @Test fun packsSignedValuesLikeServerAcrossByteBoundaries() {
        val pattern = floatArrayOf(15f, -15f, -1f, 0f, 1f, 7f, 8f, -8f)
        val expected = byteArrayOf(0x2f, 0x7e, 0x10, 0x0e, 0xc2.toByte())
        val packed = packFace(FloatArray(512) { pattern[it % 8] * 0.125f })
        assertArrayEquals(ByteArray(320) { expected[it % 5] }, packed)
        for (invalid in listOf(FloatArray(512), FloatArray(511), FloatArray(512) { Float.NaN })) {
            assertTrue(runCatching { packFace(invalid) }.isFailure)
        }
    }

    @Test fun requiresLiveMatchingChipAndExplicitOptIn() {
        val chip = CeiReadResult("", "ID1", "Guest", "", "", chipRead = true)
        val ticket = TicketInfo("PASS-1", "", "ID1", "Guest", "", "", "GA", "PRECHECKED", 0)
        val valid = ValidateResult(true, false, "", ticket, supportsFace = true, precheckRevision = "saved")
        val state = CheckInUiState(state = CheckInState.PHOTO_REVIEW, apiBaseUrl = "https://gate",
            ceiReadResult = chip, validateResult = valid)
        val packed = ByteArray(320) { 15 }
        assertSame(packed, state.afterPhotoMatch(packed).faceTemplate)
        assertNull(state.afterPhotoMatch().faceTemplate)
        assertNull(state.afterPhotoMatch().selectedRevision)
        assertEquals("saved", state.afterPhotoMatch(reuse = true).selectedRevision)
        for (invalid in listOf(state.copy(ceiReadResult = chip.copy(chipRead = false)),
            state.copy(ceiReadResult = chip.copy(documentNumber = "ID2")),
            state.copy(validateResult = valid.copy(supportsFace = false)),
            state.copy(validateResult = valid.copy(fromCache = true)), state.copy(apiBaseUrl = "http://gate"))) {
            assertNull(invalid.afterPhotoMatch(packed).faceTemplate)
            assertNull(invalid.afterPhotoMatch(reuse = true).selectedRevision)
        }
    }
}
