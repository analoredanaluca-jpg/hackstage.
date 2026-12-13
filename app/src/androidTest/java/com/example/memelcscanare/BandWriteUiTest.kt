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
import java.io.IOException

class BandWriteUiTest {
    @get:Rule val ui = createComposeRule()

    private val ticket = TicketInfo("PASS-1", "T1", "D1", "Sample Guest", "", "ADULT_18_PLUS", "GA", "PRECHECKED", 0)
    private val binding = BindResult(true, ticket.passId, "04AB", "", "Linked")
    private val payload = byteArrayOf(1, 2, 3)
    private val band = PendingBand(binding, payload)

    @Test fun firstWriteShowsOnlyActionsForTheCurrentStep() {
        var step by mutableStateOf<BandWrite>(BandWrite.Ready)
        var repairs = 0
        ui.setContent {
            ScannerMemelcTheme {
                BandWriteContent(
                    CheckInUiState(
                        state = CheckInState.BRACELET_WRITE, bandWrite = step,
                        validateResult = ValidateResult(true, false, "", ticket)
                    ),
                    onRepair = { repairs++ }, onRetry = { error("Unexpected retry") }, onClose = {}
                )
            }
        }
        ui.onNodeWithText("Tap a blank wristband").assertIsDisplayed()
        ui.onNodeWithText("Sample Guest").assertIsDisplayed()
        ui.runOnIdle { step = BandWrite.Linking }
        ui.onNodeWithText("Linking ticket…").assertIsDisplayed()
        ui.onNodeWithText("Cancel").assertDoesNotExist()
        ui.runOnIdle { step = BandWrite.Writing(band) }
        ui.onNodeWithText("Writing and checking…").assertIsDisplayed()
        ui.runOnIdle { step = band.writeOnce({ throw IOException() }, null) }
        ui.onNodeWithText("Tap the same band to verify").assertIsDisplayed()
        ui.onNodeWithText("Band ID · 04AB").assertExists()
        ui.onNodeWithText("Wristband verified").assertDoesNotExist()
        ui.onNodeWithText("Try again").assertDoesNotExist()
        ui.runOnIdle { step = band.verify("04AC") { null } }
        ui.onNodeWithText("different band", substring = true).assertExists()
        ui.runOnIdle { step = band.verify("04AB") { byteArrayOf(9) } }
        ui.onNodeWithText("Ticket mismatch").assertIsDisplayed()
        ui.onNodeWithText("Inspect or repair wristband").performScrollTo().performClick()
        ui.runOnIdle {
            assertEquals(1, repairs)
            step = band.verify("04AB") { payload }
        }
        ui.onNodeWithText("Wristband verified").assertIsDisplayed()
        ui.onNodeWithText("Next guest").assertExists()
        ui.onNodeWithText("Inspect or repair wristband").assertDoesNotExist()
    }
}
