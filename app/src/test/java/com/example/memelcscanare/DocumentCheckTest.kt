package com.example.memelcscanare

import org.junit.Assert.*
import org.junit.Test

class DocumentCheckTest {
    @Test
    fun requiresValidDateAndConfirmation() {
        val doc = DocumentCheck(DocumentKind.ID, "AB123456", "Test Guest", "2000-02-29", true)
        assertTrue(doc.isValid())
        assertFalse(doc.copy(confirmed = false).isValid())
        assertFalse(doc.copy(number = " ").isValid())
        assertFalse(doc.copy(name = "").isValid())
        assertFalse(doc.copy(dob = "2001-02-29").isValid())
        assertFalse(doc.copy(dob = "2999-01-01").isValid())
    }

    @Test
    fun visualCheckPreservesScannedTicketAndRequiresReconfirmation() {
        for (kind in DocumentKind.values()) {
            val vm = CheckInViewModel()
            vm.startRegisterTicket()
            vm.startDocumentCheck()
            assertEquals(CheckInState.TICKET_QR_SCAN, vm.uiState.value.state)
            vm.onTicketQrScanned("PASS-0004")
            vm.startDocumentCheck()
            val doc = DocumentCheck(kind, "AB123456", "Test Guest", "1981-12-01")
            vm.updateDocumentCheck(doc)
            vm.updateDocumentCheck(doc.copy(confirmed = true))
            vm.updateDocumentCheck(doc.copy(name = "Updated", confirmed = true))
            vm.confirmDocument()
            assertEquals(CheckInState.DOCUMENT_CHECK, vm.uiState.value.state)
            vm.updateDocumentCheck(doc.copy(name = "Updated", confirmed = true))
            vm.confirmDocument()
            val state = vm.uiState.value
            assertEquals(CheckInState.REGISTER_TICKET, state.state)
            assertEquals("PASS-0004", state.regTicketCode)
            assertEquals("1981-12-01", state.regDob)
            assertEquals("Updated", state.regFullName)
            vm.resetToIdle()
            assertNull(vm.uiState.value.documentCheck)
        }
    }

    @Test
    fun switchingFromNfcPrefillsManualFields() {
        val vm = CheckInViewModel()
        vm.startIdMrzScan()
        vm.onMrzCaptured(MrzData("AB123456", "950612", "300515"))
        vm.startDocumentCheck()
        val doc = requireNotNull(vm.uiState.value.documentCheck)
        assertEquals("AB123456", doc.number)
        assertEquals("1995-06-12", doc.dob)
        assertFalse(doc.confirmed)
    }
}
