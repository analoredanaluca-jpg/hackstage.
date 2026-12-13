package com.example.memelcscanare

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TicketQrTest {
    @Test
    fun newGuestRequiresQrThenId() {
        val vm = CheckInViewModel()
        vm.onTicketQrScanned("ignored")
        vm.startRegisterTicket()
        vm.onTicketQrScanned("  ")
        vm.submitRegisterTicket()
        assertEquals(CheckInState.TICKET_QR_SCAN, vm.uiState.value.state)
        assertEquals("", vm.uiState.value.regTicketCode)

        vm.onTicketQrScanned(" BP26-TKT-9001 ")
        vm.onTicketQrScanned("duplicate")
        assertEquals(CheckInState.ID_MRZ_SCAN, vm.uiState.value.state)
        vm.onMrzCaptured(MrzData("AB123456", "030412", "300515"))
        vm.onCeiNfcSuccess(CeiReadResult("", "AB123456", "Test Guest", "030412", "ROU"))
        val form = vm.uiState.value
        assertEquals(CheckInState.REGISTER_TICKET, form.state)
        assertEquals("BP26-TKT-9001", form.regTicketCode)
        assertEquals("AB123456", form.regCeiRef)
        assertEquals("Test Guest", form.regFullName)

        vm.resetToIdle()
        vm.onTicketQrScanned("late")
        assertEquals("", vm.uiState.value.regTicketCode)
        assertEquals(CheckInState.IDLE, vm.uiState.value.state)
    }

    @Test
    fun onlyDocumentMissOrPendingRegistrationRequiresTicket() {
        val id = CeiReadResult("", "ID1", "Test Guest", "900101", "")
        val state = CheckInUiState(state = CheckInState.DB_CHECK, ceiReadResult = id)
        val missing = ValidateResult(false, false, "Missing", isHttpError = true, httpStatus = 404)
        assertTrue(state.needsTicketQr(missing))
        assertFalse(state.copy(ceiReadResult = null).needsTicketQr(missing))
        assertFalse(state.copy(regTicketCode = "ABC").needsTicketQr(missing))
        assertFalse(state.needsTicketQr(missing.copy(httpStatus = 503)))
        val ticket = TicketInfo("P", "QR", "ID1", "Test", "1990-01-01", "ADULT_18_PLUS", "GA", "REGISTERED", 0)
        val pending = ValidateResult(false, false, "Registered", ticket)
        assertTrue(state.needsTicketQr(pending))
        for (status in listOf("BLOCKED", "REFUNDED", "CHECKED_IN", "PRECHECKED")) {
            assertFalse(state.needsTicketQr(pending.copy(ticket = ticket.copy(status = status))))
        }
        assertFalse(state.needsTicketQr(pending.copy(allowed = true)))
        assertFalse(state.needsTicketQr(pending.copy(needsGuardian = true)))
    }

    @Test
    fun onlyUnmatchedLookupsOfferRegistration() {
        val missing = ValidateResult(false, false, "Ticket not found")
        assertTrue(missing.canRegister)
        assertTrue(missing.copy(isHttpError = true, httpStatus = 404).canRegister)
        assertFalse(missing.copy(isHttpError = true, httpStatus = 503).canRegister)
        assertFalse(missing.copy(needsGuardian = true).canRegister)
        assertFalse(missing.copy(allowed = true).canRegister)
        assertFalse(missing.copy(reason = "Already bound").canRegister)
    }
}
