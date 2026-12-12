package com.example.memelcscanare

import android.graphics.Bitmap
import androidx.test.platform.app.InstrumentationRegistry
import com.example.scannermemelc.FestivalApi
import com.example.scannermemelc.Lookup
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File

// Only run against the disposable loopback fixture on an emulator.
class ThumbnailIntegrationTest {
    @Test fun uploadThenReadFromWristband() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("photoFixture") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val server = "https://127.0.0.1:18443"
        val cache = File(context.cacheDir, "fixture.zip")
        try {
            runBlocking {
                val api = FestivalApi(server, cache)
                assertTrue(api.healthy())
                assertTrue(api.sync())
                val band = api.scan(Lookup(uid = "04A1B2C3D4")) {}
                val pass = requireNotNull(band.holder).passId
                val doc = GateApiClient.fetchTickets(server).getOrThrow().first { it.passId == pass }.ceiRef
                assertFalse(GateApiClient.hasPortrait(server, doc))
                val jpeg = ByteArrayOutputStream().apply {
                    Bitmap.createBitmap(320, 400, Bitmap.Config.ARGB_8888)
                        .compress(Bitmap.CompressFormat.JPEG, 90, this)
                }.toByteArray()
                val saved = loadPhotos(context, server, pass, jpeg, mayStore = true)
                assertEquals("Thumbnail saved", saved.message)
                assertTrue(GateApiClient.hasPortrait(server, doc))
                val next = api.scan(Lookup(uid = "04A1B2C3D4")) {}
                assertEquals(band.scansToday!! + 1, next.scansToday)
                val read = loadPhotos(context, server, next.holder!!.passId)
                assertEquals("Photo on file", read.message)
                assertEquals(256, read.ticket?.height)
                assertEquals("Photo on file", loadPhotos(context, server, pass, jpeg, true).message)
            }
        } finally {
            cache.delete()
        }
    }
}
