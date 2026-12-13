package com.example.scannermemelc

import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.example.scannermemelc.ui.theme.ScannerMemelcTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class DeveloperToolsTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    @get:Rule val ui = createComposeRule()

    @Test fun serverEditingIsSeparateFromCacheAndRequiresSave() {
        val saved = mutableListOf<String>()
        ui.setContent {
            ScannerMemelcTheme {
                DeveloperTools(DEFAULT_SERVER, null, onSave = { saved.add(it) },
                    onCache = {}, onRepair = {}, onBack = {})
            }
        }
        ui.onNodeWithText("Server settings").performClick()
        ui.onNodeWithText(context.getString(R.string.clear_cache)).assertDoesNotExist()
        ui.onNode(hasSetTextAction()).performTextReplacement("http://host/path")
        ui.onNodeWithText(context.getString(R.string.save)).assertIsNotEnabled()
        ui.onNodeWithText(context.getString(R.string.cancel)).performClick()
        ui.runOnIdle { assertEquals(emptyList<String>(), saved) }
        ui.onNodeWithText("Server settings").performClick()
        ui.onNode(hasSetTextAction()).performTextReplacement("127.0.0.1")
        ui.onNodeWithText(context.getString(R.string.save)).performClick()
        ui.runOnIdle { assertEquals(listOf("http://127.0.0.1:8000"), saved) }
    }

    @Test fun clearNeedsConfirmationAndResumeIsAvailable() {
        var paused by mutableStateOf(false)
        var actions = 0
        ui.setContent {
            ScannerMemelcTheme {
                CacheScreen(paused, clearing = false, clearFailed = false, refreshing = false,
                    onCacheAction = { actions++; paused = !paused }, onRefresh = {}, onBack = {}) {
                    SyncDetails("Offline", null, 2, 1, null)
                }
            }
        }
        ui.onNodeWithText(context.getString(R.string.clear_cache)).performScrollTo().performClick()
        ui.onNodeWithText(context.getString(R.string.cancel)).performClick()
        ui.runOnIdle { assertEquals(0, actions) }
        ui.onNodeWithText(context.getString(R.string.clear_cache)).performClick()
        ui.onNodeWithText(context.getString(R.string.clear_confirm)).performClick()
        ui.onNodeWithText(context.getString(R.string.sync_queue, 2, 1)).assertExists()
        ui.onNodeWithText(context.getString(R.string.cache_resume)).performScrollTo().performClick()
        ui.runOnIdle { assertEquals(2, actions) }
    }

    @Test fun noNfcOffersManualEntryAndDamagedBandsOfferRepair() {
        var status by mutableStateOf(ScanStatus.Unavailable)
        val actions = mutableListOf<String>()
        ui.setContent {
            ScannerMemelcTheme {
                TicketScreen(null, onNextTicket = { error("Unexpected NFC scan") },
                    status = status, onQuery = { actions.add(it) }, onRepair = { actions.add("repair") })
            }
        }
        ui.onNodeWithText("Repair wristband").assertDoesNotExist()
        ui.onNodeWithText(context.getString(R.string.next_ticket)).assertDoesNotExist()
        ui.onNodeWithText(context.getString(R.string.manual)).performClick()
        ui.onNode(hasSetTextAction()).performTextInput("PASS-99")
        ui.onNodeWithText(context.getString(R.string.check)).performClick()
        ui.runOnIdle { status = ScanStatus.DamagedBand }
        ui.onNodeWithText("Repair wristband").performScrollTo().performClick()
        ui.runOnIdle { assertEquals(listOf("PASS-99", "repair"), actions) }
    }

    @Test fun openingSyncPausesActiveReaderAndLeavesCountsAlone() {
        var pauses = 0
        ui.setContent {
            ScannerMemelcTheme {
                TicketScreen(null, onNextTicket = {}, onPauseScanner = { pauses++ },
                    onConfirm = { _, _ -> error("Unexpected confirmation") }, syncLabel = "Online")
            }
        }
        ui.onNodeWithText("Online").performClick()
        ui.onNodeWithText(context.getString(R.string.close)).performClick()
        ui.runOnIdle { assertEquals(1, pauses) }
    }
}
