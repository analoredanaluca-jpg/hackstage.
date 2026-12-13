package com.example.memelcscanare

import org.junit.Assert.*
import org.junit.Test

class PrintedIdPortraitTest {
    @Test fun cropKeepsMarginsInsideFrame() {
        assertEquals(PortraitCrop(0, 10, 95, 110), portraitCrop(200, 120, 5, 20, 85, 115))
        assertNull(portraitCrop(200, 120, 0, 20, 85, 115))
        assertNull(portraitCrop(200, 120, 5, 20, 75, 115))
    }

    @Test fun requiresValidatedDocumentAndKeepsChipEnrollmentSeparate() {
        val ticket = TicketInfo("PASS-1", "TEST", "ABC", "Test", "", "", "GA", "PRECHECKED", 1)
        val result = ValidateResult(true, false, "Valid", ticket)
        val id = CeiReadResult("", "abc", "", "", "")
        val state = CheckInUiState(
            state = CheckInState.PHOTO_REVIEW,
            documentCheck = DocumentCheck(number = "abc", confirmed = true),
            ceiReadResult = id,
            validateResult = result
        )
        assertTrue(state.canCapturePrintedPortrait())
        assertFalse(state.canEnrollFace())
        val online = state.copy(apiBaseUrl = "https://gate",
            validateResult = result.copy(supportsFace = true, precheckRevision = "prepared"))
        assertTrue(online.canUseSavedFace())
        assertEquals("prepared", online.afterPhotoMatch(reuse = true).selectedRevision)
        assertFalse(online.copy(documentCheck = null).canUseSavedFace())
        assertFalse(online.copy(apiBaseUrl = "http://gate").canUseSavedFace())
        assertFalse(online.copy(validateResult = online.validateResult!!.copy(fromCache = true)).canUseSavedFace())
        assertFalse(state.copy(documentCheck = null).canCapturePrintedPortrait())
        assertFalse(state.copy(ceiReadResult = id.copy(chipRead = true)).canCapturePrintedPortrait())
        assertFalse(state.copy(ceiReadResult = id.copy(documentNumber = "other")).canCapturePrintedPortrait())
        assertFalse(state.copy(validateResult = result.copy(allowed = false)).canCapturePrintedPortrait())
        assertFalse(state.copy(validateResult = result.copy(fromCache = true)).canCapturePrintedPortrait())
    }
}
