package com.example.memelcscanare

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import androidx.test.platform.app.InstrumentationRegistry
import com.example.scannermemelc.FestivalApi
import com.example.scannermemelc.ScanStatus
import com.example.scannermemelc.bandLookup
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import ro.hackstage.band.*

class FaceIntegrationTest {
    private val uid = "04AA11BB22CC33"
    private val server = "https://127.0.0.1:18443"
    private val pass = "PASS-0001"

    @Test fun onlyOneCorrectlyBoundEncryptedRecordIsUsable() {
        val text = "$pass|A|GA|$uid|abcdef123456"
        val face = faceRecord(ByteArray(SEALED_SIZE))
        val ticket = NdefRecord.createTextRecord("en", text)
        val card = NdefMessage(ticket, face)
        assertNull(bandLookup(uid, arrayOf(ticket)).face)
        assertNull(bandLookup(uid, arrayOf(ticket, face, face)).face)
        assertNull(bandLookup("04FFFF", card.records).face)
        assertNull(bandLookup(uid, arrayOf(ticket, NdefRecord.createExternal("hackstage", "face1", ByteArray(3)))).face)
        assertNotNull(bandLookup(uid, card.records).face)
    }

    // Synthetic images and disposable HTTPS fixture only.
    @Test fun syntheticPortraitThroughRealModelsAndGate() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("faceFixture") == "true")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        assertTrue(ArcFace.available(context))
        fun sample(n: Int) = instrumentation.context.assets.open("sample$n.jpg").use {
            requireNotNull(BitmapFactory.decodeStream(it))
        }
        val a = sample(1)
        val b = sample(2)
        val pair = Bitmap.createBitmap(a.width + b.width, a.height, Bitmap.Config.ARGB_8888)
        Canvas(pair).apply {
            drawBitmap(a, 0f, 0f, null)
            drawBitmap(b, a.width.toFloat(), 0f, null)
        }
        for (invalid in listOf(pair, Bitmap.createBitmap(320, 320, Bitmap.Config.ARGB_8888))) {
            assertTrue(runCatching { ArcFace.embed(context, invalid) }.exceptionOrNull() is FaceCaptureError)
        }
        val reference = ArcFace.embed(context, a)
        val thumbnail = ArcFace.embed(context, Bitmap.createScaledBitmap(a, 256, 256, true))
        val other = ArcFace.embed(context, b)
        assertEquals(320, reference.size)
        val response = GateApiClient.bindWristbandBlocking(server, pass, uid,
            faceTemplate = reference, capacity = 391)
        assertTrue(response.message, response.ok)
        val raw = response.rawBand(uid, pass)
        val message = rawMessage(raw.encode(uid))
        assertEquals(391, message.byteArrayLength)
        assertTrue(bandLookup("04FFFF", message.records).damaged)
        val binding = getRepairBinding(server, uid)
        val lost = NdefMessage(NdefRecord.createTextRecord("en", pass))
        assertEquals(message, planRepair(binding, lost, 391, true).plan!!.replacement)
        assertNull(planRepair(binding, lost, 390, true).plan)
        val linked = rawMessage(raw.encode(uid), NdefRecord.createUri("https://www.instagram.com/demo"))
        assertTrue(linked.byteArrayLength <= 492)
        assertTrue(planRepair(binding, linked, 492, true).verified)
        val input = bandLookup(uid, NdefMessage(linked.toByteArray()).records)
        assertEquals(binding.raw().digest, input.raw?.digest)
        val cache = java.io.File(context.cacheDir, "raw-fixture.zip")
        try {
            val api = FestivalApi(server, cache)
            assertTrue(api.sync())
            val offline = com.example.scannermemelc.TicketCache(cache, server).find(input)!!
            assertNotNull(input.faceCheck(server, offline))
        } finally {
            cache.delete()
        }
        val active = FestivalApi(server).lookup(input)
        assertEquals(ScanStatus.Active, active.status)
        assertNull(input.faceCheck(server, active.copy(status = ScanStatus.Denied)))
        val check = requireNotNull(input.faceCheck(server, active))
        // Simulate opening the camera long enough for Uvicorn to close the idle socket.
        Thread.sleep(6500)
        val same = check.compare(thumbnail)
        val different = check.compare(other)
        assertTrue(same.similar && same.score!! >= same.threshold!!)
        assertTrue(!different.similar && different.score!! < different.threshold!!)
    }
}
