package com.example.memelcscanare

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CheckInBackTest {
    @Test fun developerSampleSkipsTheCameraInBothDirections() {
        val vm = CheckInViewModel()
        vm.fillTestMrzAndProceed()
        assertEquals(CheckInState.ID_CHIP_READ, vm.uiState.value.state)
        assertEquals("AB123456", vm.uiState.value.mrzData?.documentNumber)
        vm.goBack()
        assertEquals(CheckInState.IDLE, vm.uiState.value.state)
        assertNull(vm.uiState.value.mrzData)
    }

    @Test fun registrationBacktracksWithoutRescanningOrSubmitting() {
        val vm = CheckInViewModel()
        vm.startRegisterTicket()
        vm.onTicketQrScanned("PASS-99")
        vm.fillTestMrzAndProceed()
        vm.startDocumentCheck()
        vm.goBack()
        assertEquals(CheckInState.ID_CHIP_READ, vm.uiState.value.state)
        assertEquals("AB123456", vm.uiState.value.mrzData?.documentNumber)
        vm.goBack()
        assertEquals(CheckInState.ID_MRZ_SCAN, vm.uiState.value.state)
        assertNull(vm.uiState.value.mrzData)
        assertEquals("PASS-99", vm.uiState.value.regTicketCode)
        vm.goBack()
        assertEquals(CheckInState.TICKET_QR_SCAN, vm.uiState.value.state)
        assertEquals("", vm.uiState.value.regTicketCode)
        vm.goBack()
        assertEquals(CheckInState.IDLE, vm.uiState.value.state)
    }

    @Test fun resetClearsPreviousGuestHistory() {
        val vm = CheckInViewModel()
        vm.startRegisterTicket()
        vm.onTicketQrScanned("PASS-99")
        vm.fillTestMrzAndProceed()
        vm.resetToIdle()
        vm.startDocumentCheck()
        vm.goBack()
        assertEquals(CheckInState.IDLE, vm.uiState.value.state)
        assertNull(vm.uiState.value.mrzData)
        assertEquals("", vm.uiState.value.regTicketCode)
    }
}
