package com.example.scannermemelc

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.example.scannermemelc.ui.theme.ScannerMemelcTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ScanControlsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun compactEntry() = exercise(480, ScanDirection.IN)

    @Test fun shortExit() = exercise(300, ScanDirection.OUT)

    private fun exercise(height: Int, expected: ScanDirection) {
        val actions = mutableListOf<ScanDirection>()
        var confirmed by mutableStateOf<ScanDirection?>(null)
        compose.setContent {
            ScannerMemelcTheme {
                Box(Modifier.size(320.dp, height.dp)) {
                    TicketScreen(
                        holder = TicketHolder("Test Guest", "PASS-0006", "GA"),
                        onNextTicket = {},
                        onVerify = {},
                        status = ScanStatus.Active,
                        confirmed = confirmed,
                        onConfirm = { _, direction ->
                            actions.add(direction)
                            confirmed = direction
                        }
                    )
                }
            }
        }
        for (text in listOf("Scan in", "Scan out", "Verifică fața", "Bilet următor", "Test Guest")) {
            compose.onNodeWithText(text).assertIsDisplayed()
        }
        compose.runOnIdle { assertEquals(0, actions.size) }
        compose.onNodeWithText(if (expected == ScanDirection.IN) "Scan in" else "Scan out").performClick()
        compose.onNodeWithText("Scan in").assertDoesNotExist()
        compose.onNodeWithText("Scan out").assertDoesNotExist()
        compose.onNodeWithText("Verifică fața").assertIsDisplayed()
        compose.runOnIdle { assertEquals(listOf(expected), actions) }
    }
}
