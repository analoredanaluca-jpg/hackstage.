package com.example.memelcscanare

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.*
import org.junit.Test

class LiveFaceTest {
    @Test fun oldResponsesKeepTheVerdictWithoutInventingAScore() {
        val json = org.json.JSONObject().put("similar", true)
        assertEquals(FaceMatch(true, null, null), FaceMatch.parse(json))
        assertNull(FaceMatch.parse(json.put("similarity", 5)).score)
    }

    @Test fun retriesMissesAndStopsOnFirstUsableFrame() = runBlocking {
        var frames = 0
        var misses = 0
        val probe = ByteArray(320)
        val result = liveFaceProbe({
            if (++frames < 3) throw FaceCaptureError()
            probe
        }, { misses++ })
        assertSame(probe, result)
        assertEquals(2, misses)
        assertEquals(3, frames)
    }

    @Test fun timeoutStopsScanningWithoutAProbe() = runBlocking {
        val result = withTimeoutOrNull(100) {
            liveFaceProbe({ throw FaceCaptureError() }, {})
        }
        assertNull(result)
    }
}
