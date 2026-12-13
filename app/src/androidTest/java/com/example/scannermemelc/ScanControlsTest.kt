package com.example.scannermemelc

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.example.scannermemelc.ui.theme.ScannerMemelcTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ScanControlsTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    @get:Rule val compose = createComposeRule()

    @Test fun compactEntry() = exercise(480, ScanDirection.IN)

    @Test fun shortExit() = exercise(300, ScanDirection.OUT)

    @Test fun enlargedTextKeepsActionsReachable() {
        val actions = mutableListOf<ScanDirection>()
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 1.5f)) {
                ScannerMemelcTheme {
                    Box(Modifier.size(320.dp, 480.dp)) {
                        TicketScreen(
                            holder = TicketHolder("Sample Guest With A Long Name", "PASS-0006", "GA"),
                            status = ScanStatus.Active,
                            onNextTicket = {},
                            onVerify = {},
                            onConfirm = { _, direction -> actions.add(direction) }
                        )
                    }
                }
            }
        }
        for (label in listOf(R.string.face_check, R.string.scan_in, R.string.skip_guest)) {
            compose.onNodeWithText(context.getString(label)).performScrollTo().assertIsDisplayed()
        }
        compose.onNodeWithText(context.getString(R.string.scan_out)).performScrollTo().assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(listOf(ScanDirection.OUT), actions) }
    }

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
        val entry = context.getString(R.string.scan_in)
        val exit = context.getString(R.string.scan_out)
        val check = context.getString(R.string.face_check)
        for (text in listOf(entry, exit, check, context.getString(R.string.skip_guest), "Test Guest")) {
            compose.onNodeWithText(text).assertIsDisplayed()
        }
        compose.runOnIdle { assertEquals(0, actions.size) }
        compose.onNodeWithText(if (expected == ScanDirection.IN) entry else exit).performClick()
        compose.onNodeWithText(entry).assertDoesNotExist()
        compose.onNodeWithText(exit).assertDoesNotExist()
        compose.onNodeWithText(check).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.next_ticket)).assertIsDisplayed()
        compose.runOnIdle { assertEquals(listOf(expected), actions) }
    }
}
