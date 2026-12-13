package com.example.memelcscanare

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GateCheckInUnitTest {

    @Test
    fun parseMrz_extractsTd1IdCardFields() {
        val td1 = """
            IDROUAB123456<4<<<<<<<<<<<<<<<
            0304122M3005154ROU<<<<<<<<<<<8
            POPESCU<<ANDREI<<<<<<<<<<<<<<<
        """.trimIndent()

        val parsed = parseMrz(td1)
        assertNotNull(parsed)
        assertEquals("AB123456", parsed?.documentNumber)
        assertEquals("030412", parsed?.birthDate)
        assertEquals("300515", parsed?.expiryDate)
        assertEquals("POPESCU ANDREI", parsed?.fullName)
    }

    @Test
    fun parseMrz_extractsTd3PassportFields() {
        val td3 = """
            P<ROUPOPESCU<<ANDREI<<<<<<<<<<<<<<<<<<<<<<<<
            0598765437ROU9805150M3005154<<<<<<<<<<<<<<04
        """.trimIndent()

        val parsed = parseMrz(td3)
        assertNotNull(parsed)
        assertEquals("059876543", parsed?.documentNumber)
        assertEquals("980515", parsed?.birthDate)
        assertEquals("300515", parsed?.expiryDate)
        assertEquals("POPESCU ANDREI", parsed?.fullName)
    }

    @Test
    fun twoLineIdPrefillsNonChipRegistration() {
        val mrz = requireNotNull(parseMrz("IDROUPOPESCU<<ANA<MARIA<<<<<<<<<\nAB123456<4ROU0304122F3005154"))
        val vm = CheckInViewModel()
        vm.startRegisterTicket()
        vm.onTicketQrScanned("PASS-99")
        vm.onMrzCaptured(mrz)
        vm.proceedNonNfcId()
        assertEquals(CheckInState.REGISTER_TICKET, vm.uiState.value.state)
        assertEquals("POPESCU ANA MARIA", vm.uiState.value.regFullName)
    }

    @Test
    fun threeLineIdPrefillsManualCheck() {
        val mrz = requireNotNull(parseMrz("IDROUAB123456<4\n0304122F3005154ROU\nPOP<<ANA"))
        val vm = CheckInViewModel()
        vm.startIdMrzScan()
        vm.onMrzCaptured(mrz)
        vm.startDocumentCheck()
        assertEquals("POP ANA", vm.uiState.value.documentCheck?.name)
    }

    @Test
    fun capturePrefersNameButAllowsCroppedDocuments() {
        val capture = MrzCapture()
        val key = MrzData("AB123456", "030412", "300515")
        assertTrue(!capture.ready(key, 0))
        assertTrue(capture.ready(key.copy(fullName = "POP ANA"), 100))
        val other = key.copy(documentNumber = "AB123457")
        assertTrue(!capture.ready(other, 900))
        assertTrue(capture.ready(other, 1700))
    }

    @Test
    fun parseMrz_checksAllThreeFieldsBeforeStartingNfc() {
        val td1 = "IDROU AB123456<4\n0304122M3005154ROU"
        assertEquals(MrzData("AB123456", "030412", "300515"), parseMrz(td1))
        assertNull(parseMrz(td1.replace("AB1", "AB7")))
        assertNull(parseMrz(td1.replace("030412", "030413")))
        assertNull(parseMrz(td1.replace("300515", "300516")))
        assertNull(parseMrz("0598765437ROU9805150M3005152<<<<<<<<<<<<<<04"))
    }

    @Test
    fun parseMrz_returnsNullForNonMrzText() {
        assertNull(parseMrz("HELLO WORLD\nFESTIVAL TICKET"))
    }

    @Test
    fun ticketInfo_ageCodeMatchesApiSpec() {
        val adult = TicketInfo(
            passId = "PASS-0001",
            ticketCode = "BP26-PRE-0001",
            ceiRef = "CEI-880001",
            fullName = "Popescu Andrei",
            dob = "2003-04-12",
            ageBand = "ADULT_18_PLUS",
            tier = "GA",
            status = "PRECHECKED",
            guardianVerified = 1
        )
        val minor = adult.copy(passId = "PASS-0003", ageBand = "MINOR_15_17", guardianVerified = 0)

        assertEquals("A", adult.ageCode)
        assertEquals("M", minor.ageCode)
    }

    @Test
    fun viewModel_idFirstAndResetTransitions() {
        val vm = CheckInViewModel()
        assertEquals(CheckInState.IDLE, vm.uiState.value.state)

        vm.updateApiBaseUrl("http://192.168.1.50:8000")
        vm.startIdMrzScan()
        assertEquals(CheckInState.ID_MRZ_SCAN, vm.uiState.value.state)

        vm.fillTestMrzAndProceed()
        assertEquals(CheckInState.ID_CHIP_READ, vm.uiState.value.state)
        assertNotNull(vm.uiState.value.mrzData)
        assertTrue(vm.uiState.value.mrzData!!.documentNumber.isNotBlank())

        vm.resetToIdle()
        assertEquals(CheckInState.IDLE, vm.uiState.value.state)
        assertEquals("http://192.168.1.50:8000", vm.uiState.value.apiBaseUrl)
    }

    @Test
    fun viewModel_nonNfcProceedQueriesDataAndTransitionsToDbCheck() {
        val vm = CheckInViewModel()
        vm.startIdMrzScan()
        vm.onMrzCaptured(MrzData("PASS-0001", "900115", "300101"))
        vm.proceedNonNfcId()
        assertEquals("PASS-0001", vm.uiState.value.scannedQuery)
        assertNotNull(vm.uiState.value.ceiReadResult)
        assertEquals("PASS-0001", vm.uiState.value.ceiReadResult?.documentNumber)
        assertEquals(CheckInState.DB_CHECK, vm.uiState.value.state)
    }
}
