package com.example.memelcscanare

import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class PortraitTest {
    @Test fun onlySkipChipForMatchingDocumentWithPhoto() {
        val tickets = JSONArray("""[{"cei_ref":"AB123","has_thumbnail":1},
            {"cei_ref":"AB456","has_thumbnail":0},{"cei_ref":null,"has_thumbnail":1}]""")
        assertTrue(GateApiClient.snapshotHasPortrait(tickets, "ab123"))
        assertFalse(GateApiClient.snapshotHasPortrait(tickets, "AB456"))
        assertFalse(GateApiClient.snapshotHasPortrait(tickets, "AB999"))
        assertFalse(GateApiClient.snapshotHasPortrait(tickets, ""))
    }

    @Test fun onlySaveToTheTicketMatchingTheChip() {
        val ticket = TicketInfo("PASS-1", "TEST", "ABC", "Test", "", "", "GA", "PRECHECKED", 1)
        val result = ValidateResult(true, false, "Valid", ticket)
        val state = CheckInUiState(ceiReadResult = CeiReadResult("", "abc", "", "", ""),
            validateResult = result)
        assertTrue(state.canStorePortrait())
        assertFalse(state.copy(validateResult = result.copy(ticket = ticket.copy(ceiRef = "other"))).canStorePortrait())
        assertFalse(state.copy(validateResult = result.copy(fromCache = true)).canStorePortrait())
        assertFalse(state.copy(validateResult = result.copy(isHttpError = true)).canStorePortrait())
    }
}
