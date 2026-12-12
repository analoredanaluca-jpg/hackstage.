package com.example.scannermemelc

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue

@RunWith(AndroidJUnit4::class)
class FestivalApiTest {
    @Test fun serverAddresses() {
        assertTrue(validServer("http://10.59.92.224:8000"))
        assertTrue(validServer("https://festival.example"))
        assertFalse(validServer("http://"))
        assertFalse(validServer("http://user:pass@example.org"))
        assertFalse(validServer("http://example.org/api"))
    }

    // Opt in only on the seeded festival test server. No database changes.
    @Test fun seededTicketsAndBand() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("seeded") == "true")
        val api = FestivalApi(DEFAULT_SERVER)
        assertTrue(api.healthy())
        val valid = api.lookup(Lookup(query = "PASS-0001"))
        assertEquals(ScanStatus.Success, valid.status)
        assertEquals("PASS-0001", valid.holder?.passId)
        assertEquals("GA", valid.holder?.ticketType)
        assertEquals(ScanStatus.Guardian, api.lookup(Lookup(query = "CEI-880003")).status)
        assertEquals(ScanStatus.Denied, api.lookup(Lookup(query = "PASS-0007")).status)
        assertEquals(ScanStatus.Unknown, api.lookup(Lookup(query = "PASS-NONEXISTENT-TEST")).status)
        assertEquals(ScanStatus.Active, api.lookup(Lookup(uid = "04A1B2C3D4")).status)
    }
}
