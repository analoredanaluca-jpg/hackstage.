package com.example.scannermemelc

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
        ui.onNodeWithText("Șterge cache-ul de bilete").assertDoesNotExist()
        ui.onNode(hasSetTextAction()).performTextReplacement("http://host/path")
        ui.onNodeWithText("Salvează").assertIsNotEnabled()
        ui.onNodeWithText("Anulează").performClick()
        ui.runOnIdle { assertEquals(emptyList<String>(), saved) }
        ui.onNodeWithText("Server settings").performClick()
        ui.onNode(hasSetTextAction()).performTextReplacement("127.0.0.1")
        ui.onNodeWithText("Salvează").performClick()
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
        ui.onNodeWithText("Șterge cache-ul de bilete").performScrollTo().performClick()
        ui.onNodeWithText("Anulează").performClick()
        ui.runOnIdle { assertEquals(0, actions) }
        ui.onNodeWithText("Șterge cache-ul de bilete").performClick()
        ui.onNodeWithText("Șterge").performClick()
        ui.onNodeWithText("În așteptare: 2 · Respinse: 1").assertExists()
        ui.onNodeWithText("Reia sincronizarea").performScrollTo().performClick()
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
        ui.onNodeWithText("Bilet următor").assertDoesNotExist()
        ui.onNodeWithText("Cod manual").performClick()
        ui.onNode(hasSetTextAction()).performTextInput("PASS-99")
        ui.onNodeWithText("Verifică").performClick()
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
        ui.onNodeWithText("Închide").performClick()
        ui.runOnIdle { assertEquals(1, pauses) }
    }
}
