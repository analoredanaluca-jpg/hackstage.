package com.example.scannermemelc

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class TicketCacheTest {
    private val ticket = """{"pass_id":"PASS-1","ticket_code":"GA-1","cei_ref":"CEI-1","full_name":"Test Guest","tier":"GA","age_band":"ADULT_18_PLUS","guardian_verified":0,"status":"PRECHECKED","wristband_uid":null}"""
    @Volatile private var rows = "[$ticket]"
    @Volatile private var reply = 404
    private val cursors = CopyOnWriteArrayList<String>()
    private val calls = CopyOnWriteArrayList<String>()
    private val scans = CopyOnWriteArrayList<org.json.JSONObject>()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val cacheFile = java.io.File.createTempFile("test-tickets", ".zip")
    private val api = FestivalApi("http://127.0.0.1:${server.address.port}", cacheFile)

    private val executor = Executors.newCachedThreadPool()
    private val listStarted = CountDownLatch(1)
    private val releaseList = CountDownLatch(1)
    @Volatile private var holdList = false

    @Before fun start() {
        server.executor = executor
        server.createContext("/") { exchange ->
            val route = exchange.requestURI.path
            calls.add(route)
            val payload = exchange.requestBody.use { it.readBytes() }
            if (route == "/api/scans") scans.add(org.json.JSONObject(payload.decodeToString()))
            val list = route == "/api/tickets"
            if (list) cursors.add(exchange.requestURI.query.orEmpty())
            if (list && holdList) {
                listStarted.countDown()
                releaseList.await(5, TimeUnit.SECONDS)
            }
            val body = when {
                list -> rows
                route == "/api/band/A1" -> """{"pass_id":"PASS-1","full_name":"Test Guest","tier":"GA","wristband_uid":"A1","state":"ACTIVE","status":"CHECKED_IN"}"""
                else -> """{"allowed":true,"needs_guardian":false,"ticket":${ticket.dropLast(1)},"scans_today":${scans.size}}}"""
            }
            val bytes = body.toByteArray()
            exchange.sendResponseHeaders(if (list) 200 else reply, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
    }

    @After fun close() {
        releaseList.countDown()
        server.stop(0)
        executor.shutdownNow()
        cacheFile.delete()
        java.io.File(cacheFile.path + ".pending").deleteRecursively()
    }

    @Test fun firstScanCompletesWhileEmptyCacheIsStillDownloading() = runBlocking {
        holdList = true
        reply = 200
        val refresh = executor.submit<Boolean> { api.sync() }
        try {
            assertTrue(listStarted.await(2, TimeUnit.SECONDS))
            val result = api.scan(Lookup("PASS-1")) { fail("Unexpected retry") }
            assertEquals(ScanStatus.Success, result.status)
            assertNull(api.ticketCount)
            assertEquals(listOf("/api/tickets", "/api/validate"), calls.toList())
        } finally {
            releaseList.countDown()
        }
        assertTrue(refresh.get(2, TimeUnit.SECONDS))
    }

    @Test fun reconnectRetriesSameScanWithoutWaitingForSnapshot() = runBlocking {
        reply = 503
        var waits = 0
        val result = api.scan(Lookup("PASS-1")) {
            waits++
            reply = 200
        }
        assertEquals(1, waits)
        assertEquals(ScanStatus.Success, result.status)
        assertEquals(listOf("/api/validate", "/api/validate"), calls.toList())
        assertTrue(scans.isEmpty())
        assertNull(api.ticketCount)
        reply = 404
        assertEquals(ScanStatus.Unknown, api.scan(Lookup("unknown")) { fail("Retried a 404") }.status)
    }

    @Test fun cachedAndLiveLookupsOnlyCountExplicitActions() = runBlocking {
        rows = rows.replace("\"wristband_uid\":null", "\"wristband_uid\":\"A1\",\"band_state\":\"ACTIVE\"")
            .replace("PRECHECKED", "CHECKED_IN")
        reply = 200
        assertTrue(api.sync())
        val band = api.scan(Lookup(uid = "A1")) {}
        assertEquals(ScanStatus.Active, band.status)
        assertNull(band.scansToday)
        api.scan(Lookup("GA-1")) {}
        assertTrue(api.clearCache())
        api.scan(Lookup(uid = "A1")) {}
        api.scan(Lookup("PASS-1")) {}
        assertTrue(scans.isEmpty())
        assertEquals(0, api.pendingCount)
        assertEquals(1, api.confirm("PASS-1", ScanDirection.IN, false).scansToday)
        assertEquals(2, api.confirm("PASS-1", ScanDirection.OUT, false).scansToday)
        assertEquals(listOf("IN", "OUT"), scans.map { it.getString("direction") })
        assertEquals(2, scans.map { it.getString("scan_id") }.distinct().size)
    }

    @Test fun offlineBandSurvivesRestartAndReplaysOnlyToOriginalServer() = runBlocking {
        rows = rows.replace("\"wristband_uid\":null", "\"wristband_uid\":\"A1\",\"band_state\":\"ACTIVE\"")
            .replace("PRECHECKED", "CHECKED_IN")
        assertTrue(api.sync())
        val result = api.scan(Lookup(uid = "A1")) { fail("Unexpected retry") }
        assertEquals(ScanStatus.Active, result.status)
        assertEquals(0, api.pendingCount)
        assertTrue(api.confirm("PASS-1", ScanDirection.OUT, true).queued)
        assertTrue(scans.isEmpty())
        assertTrue(api.clearCache())
        assertEquals(0, FestivalApi("https://other.local", cacheFile).pendingCount)
        val restarted = FestivalApi(api.server, cacheFile)
        assertEquals(1, restarted.pendingCount)
        reply = 503
        restarted.flushPending()
        assertEquals(1, restarted.pendingCount)
        reply = 200
        restarted.flushPending()
        restarted.flushPending()
        assertEquals(0, restarted.pendingCount)
        assertEquals(listOf("OUT", "OUT"), scans.map { it.getString("direction") })
        assertEquals(1, scans.map { it.getString("scan_id") }.distinct().size)
        assertEquals(1, scans.map { it.getLong("scanned_at") }.distinct().size)
    }

    @Test fun rejectedReceiptsWaitForExplicitRetry() = runBlocking {
        assertTrue(api.sync())
        api.confirm("PASS-1", ScanDirection.IN, true)
        reply = 404
        api.flushPending()
        api.flushPending()
        assertEquals(1, scans.size)
        assertEquals(1, api.rejectedCount)
        assertEquals(0, api.pendingCount)
        api.retryRejected()
        reply = 200
        api.flushPending()
        assertEquals(0, api.rejectedCount)
        assertEquals(0, api.pendingCount)
        assertEquals(scans.first().getString("scan_id"), scans.last().getString("scan_id"))
    }

    @Test fun failedCachedCountRetriesWithOriginalId() = runBlocking {
        assertTrue(api.sync())
        reply = 503
        assertTrue(api.confirm("PASS-1", ScanDirection.IN, false).queued)
        assertEquals(1, api.pendingCount)
        reply = 200
        api.flushPending()
        assertEquals(0, api.pendingCount)
        assertEquals(scans.first().getString("scan_id"), scans.last().getString("scan_id"))
    }

    @Test fun connectionFailureRetriesAreBounded() = runBlocking {
        server.stop(0)
        val waits = mutableListOf<Long>()
        val result = api.scan(Lookup(uid = "A1")) { waits += it }
        assertEquals(ScanStatus.Offline, result.status)
        assertEquals(3, waits.size)
    }

    @Test fun restartOfflineAndClear() {
        assertTrue(api.sync())
        server.stop(0)
        val restarted = FestivalApi(api.server, cacheFile)
        assertEquals(1, restarted.ticketCount)
        assertEquals(ScanStatus.Success, restarted.lookup(Lookup("cei-1")).status)
        assertNull(FestivalApi("http://another-host", cacheFile).ticketCount)
        assertTrue(restarted.clearCache())
        assertFalse(cacheFile.exists())
        assertEquals(ScanStatus.Offline, api.lookup(Lookup("PASS-1")).status)
    }

    @Test fun clearInvalidatesInFlightDownload() {
        holdList = true
        val refresh = executor.submit<Boolean> { api.sync() }
        assertTrue(listStarted.await(2, TimeUnit.SECONDS))
        assertTrue(api.clearCache())
        releaseList.countDown()
        assertFalse(refresh.get(2, TimeUnit.SECONDS))
        assertFalse(cacheFile.exists())
    }

    @Test fun compressedBucketsSupportLargeLists() {
        rows = (1..2000).joinToString(",", "[", "]") { ticket.replace("-1", "-$it") }
        assertTrue(api.sync())
        assertTrue(cacheFile.length() < rows.toByteArray().size / 2)
        assertEquals(2000, api.ticketCount)
        for (i in 1..2000 step 19) {
            assertEquals("PASS-$i", api.lookup(Lookup("cei-$i")).holder?.passId)
        }
        assertEquals(listOf("/api/tickets"), calls.toList())
    }

    @Test fun deltaSurvivesRestartAndDropsOldLookupKeys() {
        val epoch = "a".repeat(32)
        val second = ticket.replace("-1", "-2")
        rows = """{"full":true,"cursor":"$epoch-1","tickets":[$ticket,$second],"deleted":[]}"""
        assertTrue(api.sync())
        val restarted = FestivalApi(api.server, cacheFile)
        rows = """{"full":false,"cursor":"$epoch-1","tickets":[],"deleted":[]}"""
        val original = cacheFile.readBytes()
        assertTrue(restarted.sync())
        assertArrayEquals(original, cacheFile.readBytes())
        val replacement = ticket.replace("GA-1", "NEW").replace("PRECHECKED", "REFUNDED")
        rows = """{"full":false,"cursor":"$epoch-2","tickets":[$replacement],"deleted":["PASS-2"]}"""
        assertTrue(restarted.sync())
        assertEquals(1, api.ticketCount)
        assertEquals(ScanStatus.Denied, api.lookup(Lookup("NEW")).status)
        assertEquals(ScanStatus.Unknown, api.lookup(Lookup("GA-1")).status)
        assertEquals(ScanStatus.Unknown, api.lookup(Lookup("PASS-2")).status)
        rows = """{"full":false,"cursor":"$epoch-3","tickets":[{}],"deleted":[]}"""
        assertFalse(api.sync())
        assertFalse(api.sync())
        assertEquals(1, api.ticketCount)
        assertEquals(listOf("since=0", "since=$epoch-1", "since=$epoch-1", "since=$epoch-2", "since=$epoch-2"), cursors)
    }

    @Test fun savedReceiptSchedulesUploadBeforeDisplayAndRespectsServerSwitch() = runBlocking {
        var scheduled = false
        val scanner = FestivalApi(api.server, cacheFile, onQueued = { scheduled = true })
        assertTrue(scanner.sync())
        scanner.scan(Lookup("GA-1")) {}
        assertFalse(scheduled)
        scanner.confirm("PASS-1", ScanDirection.IN, true)
        assertTrue(scheduled)
        scanner.flushPending { false }
        assertEquals(1, scanner.pendingCount)
        assertTrue(scans.isEmpty())
        reply = 200
        scanner.flushPending()
        assertEquals(0, scanner.pendingCount)
        assertEquals(1, scans.size)
    }

    @Test fun hitsDoNotContactServer() {
        assertTrue(api.sync())
        for (q in listOf("pass-1","GA-1","cei-1")) {
            assertEquals(ScanStatus.Success, api.lookup(Lookup(q)).status)
        }
        assertEquals(listOf("/api/tickets"), calls.toList())
        reply = 200
        assertEquals(ScanStatus.Success, api.lookup(Lookup("new")).status)
        assertEquals("/api/validate", calls.last())
        reply = 404
        assertEquals(ScanStatus.Unknown, api.lookup(Lookup("unknown")).status)
        reply = 500
        assertEquals(ScanStatus.ServerError, api.lookup(Lookup(uid = "A1")).status)
    }

    @Test fun outageAndMalformedRefreshKeepLastGoodList() {
        assertTrue(api.sync())
        rows = "[{}]"
        assertFalse(api.sync())
        server.stop(0)
        assertFalse(api.sync())
        assertEquals(1, api.ticketCount)
        assertEquals(ScanStatus.Success, api.lookup(Lookup("PASS-1")).status)
        assertEquals(ScanStatus.Offline, api.lookup(Lookup("missing")).status)
    }

    @Test fun cachedDecisionsFollowTicketAndBandRules() {
        fun checkRow(row: String, expected: ScanStatus) {
            rows = "[$row]"
            assertTrue(api.sync())
            assertEquals(expected, api.lookup(Lookup("PASS-1")).status)
        }
        for (blocked in listOf("BLOCKED","REFUNDED","CHECKED_IN")) {
            checkRow(ticket.replace("PRECHECKED",blocked),ScanStatus.Denied)
        }
        checkRow(ticket.replace("ADULT_18_PLUS","UNDER_15"),ScanStatus.Denied)
        val minor = ticket.replace("ADULT_18_PLUS","MINOR_15_17")
        checkRow(minor,ScanStatus.Guardian)
        checkRow(minor.replace(":0,",":1,"),ScanStatus.Success)
        val band = ticket.replace("PRECHECKED","CHECKED_IN")
            .replace("null","\"A1\",\"band_state\":\"ACTIVE\"")
        checkRow(band,ScanStatus.Active)
        assertEquals(ScanStatus.Active, api.lookup(Lookup(uid="a1")).status)
        checkRow(band.replace("ACTIVE","BLOCKED"),ScanStatus.Denied)
        assertEquals(ScanStatus.Denied, api.lookup(Lookup(uid="a1")).status)
        assertTrue(calls.all { it == "/api/tickets" })
    }

    @Test fun syncStoresAndUpdatesThumbnailsForInstantOfflineLookup() {
        val sampleBytes = byteArrayOf(1, 2, 3, 4, 5, 6)
        val sampleB64 = java.util.Base64.getEncoder().encodeToString(sampleBytes)
        val epoch = "b".repeat(32)
        val withThumb = ticket.dropLast(1) + ""","thumbnail":"$sampleB64"}"""
        rows = """{"full":true,"cursor":"$epoch-1","tickets":[$withThumb],"deleted":[]}"""
        assertTrue(api.sync())
        server.stop(0)

        val hit = api.lookup(Lookup("PASS-1"))
        assertEquals(ScanStatus.Success, hit.status)
        assertArrayEquals(sampleBytes, hit.thumbnail)
        assertArrayEquals(sampleBytes, api.lookup(Lookup("GA-1")).thumbnail)
    }

    @Test fun deltaSyncClearsRemovedThumbnail() {
        val sampleB64 = java.util.Base64.getEncoder().encodeToString(byteArrayOf(9, 8, 7))
        val epoch = "c".repeat(32)
        val withThumb = ticket.dropLast(1) + ""","thumbnail":"$sampleB64"}"""
        rows = """{"full":true,"cursor":"$epoch-1","tickets":[$withThumb],"deleted":[]}"""
        assertTrue(api.sync())
        assertNotNull(api.lookup(Lookup("PASS-1")).thumbnail)

        rows = """{"full":false,"cursor":"$epoch-2","tickets":[$ticket],"deleted":[]}"""
        assertTrue(api.sync())
        assertNull(api.lookup(Lookup("PASS-1")).thumbnail)
    }
}


