package com.example.memelcscanare

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.example.scannermemelc.ui.theme.ScannerMemelcTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class TicketLookupTest {
    @get:Rule val ui = createComposeRule()

    @Test fun searchFiltersNamesLocallyAndKeepsDirectServerLookup() {
        val first = TicketInfo("PASS-1", "CODE-1", "REF-1", "Sample One", "", "Adult", "GA", "PRECHECKED", 0)
        val second = first.copy(passId = "PASS-2", fullName = "Sample Two")
        var input by mutableStateOf("")
        val requests = mutableListOf<String>()
        ui.setContent {
            ScannerMemelcTheme {
                PrecheckedIdContent(input, listOf(first, second), false, null,
                    onInputChange = { input = it },
                    onSelectTicket = { requests.add(it.passId) },
                    onSubmit = { requests.add(input) },
                    onCancel = {})
            }
        }
        ui.onNode(hasSetTextAction()).performTextInput("tWo")
        ui.onNode(hasSetTextAction()).performImeAction()
        ui.onNodeWithText("Sample One (GA)").assertDoesNotExist()
        ui.onNodeWithText("Sample Two (GA)").performClick()
        ui.onNode(hasSetTextAction()).performTextReplacement("PASS-99")
        ui.onNodeWithText("Check code").performClick()
        ui.runOnIdle { assertEquals(listOf("PASS-2", "PASS-99"), requests) }
    }
}
