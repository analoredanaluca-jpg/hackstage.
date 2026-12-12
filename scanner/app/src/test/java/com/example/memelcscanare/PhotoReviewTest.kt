package com.example.memelcscanare

import org.junit.Assert.*
import org.junit.Test

class PhotoReviewTest {
    @Test fun confirmationRequiresReviewAndClearsPortrait() {
        val id = CeiReadResult("", "ID1", "Guest", "900101", "", byteArrayOf(1))
        val pending = CheckInUiState(state = CheckInState.DB_CHECK, ceiReadResult = id)
        assertSame(pending, pending.afterPhotoMatch())
        val result = pending.copy(state = CheckInState.PHOTO_REVIEW).afterPhotoMatch()
        assertEquals(CheckInState.BRACELET_WRITE, result.state)
        assertNull(result.ceiReadResult?.portrait)
        assertEquals("ID1", result.ceiReadResult?.documentNumber)
    }

    @Test fun resetDropsCapturedPortrait() {
        val vm = CheckInViewModel()
        vm.startRegisterTicket()
        vm.onTicketQrScanned("PASS-0004")
        vm.onMrzCaptured(MrzData("ID1", "900101", "300101"))
        vm.onCeiNfcSuccess(CeiReadResult("", "ID1", "Guest", "900101", "", byteArrayOf(1)))
        assertNotNull(vm.uiState.value.ceiReadResult?.portrait)
        vm.resetToIdle()
        assertNull(vm.uiState.value.ceiReadResult)
    }
}
