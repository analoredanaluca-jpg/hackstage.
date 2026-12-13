package com.example.memelcscanare

import com.example.scannermemelc.R
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.example.scannermemelc.ui.theme.ScannerMemelcTheme
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class FaceUiTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    @get:Rule val ui = createComposeRule()
    private val server = "https://127.0.0.1:18443"

    private fun waitFor(text: String) {
        ui.waitUntil(15000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun scoreAndThresholdAreVisible() {
        ui.setContent { ScannerMemelcTheme { MatchMeter(FaceMatch(true, 0.76, 0.45)) } }
        ui.onNodeWithText("0.76").assertExists()
        ui.onNodeWithText(context.getString(R.string.score_threshold, "0.45")).assertExists()
    }

    @Test fun chipPhotoReviewOptIn() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("faceFixture") == "true")
        val photo = InstrumentationRegistry.getInstrumentation().context.assets.open("sample1.jpg").use { it.readBytes() }
        val validate = runBlocking { GateApiClient.validate(server, "PASS-0004") }
        assertTrue(validate.allowed && validate.supportsFace)
        val state = CheckInUiState(state = CheckInState.PHOTO_REVIEW, apiBaseUrl = server,
            ceiReadResult = CeiReadResult("", validate.ticket!!.ceiRef, "Guest", "", "", photo, chipRead = true),
            validateResult = validate)
        val result = AtomicReference<ByteArray?>()
        ui.setContent { ScannerMemelcTheme { PortraitReview(state, { template, _ -> result.set(template) }, {}) } }
        val action = "Match confirmed · Enroll and issue band"
        waitFor(action)
        assertNull(result.get())
        ui.onNodeWithText(action).performScrollTo().performClick()
        ui.waitUntil(15000) { result.get()?.size == 320 }
    }

    // Only opt in with an emulated back camera showing an empty scene.
    @Test fun emulatedCameraRejectsEmptyScene() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("emptyCamera") == "true")
        val check = FaceCheck(server, "PASS-0004", "04010203", ByteArray(SEALED_SIZE))
        ActivityScenario.launch<FaceVerificationActivity>(check.intent(context)).use {
            waitFor(context.getString(R.string.face_frame))
            ui.onNodeWithText("Compară cu brățara").assertDoesNotExist()
            ui.onNodeWithText(context.getString(R.string.close)).performScrollTo().performClick()
        }
    }
}
