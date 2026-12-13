package com.example.scannermemelc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerVersionTest {

    @Test
    fun parseSemVerHandlesStandardAndPrefixedVersions() {
        assertEquals(SemVer(2, 0, 0), parseSemVer("2.0.0"))
        assertEquals(SemVer(2, 1, 0), parseSemVer("v2.1"))
        assertEquals(SemVer(2, 3, 4), parseSemVer(" V2.3.4-beta.1 "))
        assertNull(parseSemVer(""))
        assertNull(parseSemVer("2"))
        assertNull(parseSemVer("2.0.x"))
    }

    @Test
    fun compatibleServerAndGatewayPass() {
        val body = """
            {
              "ok": true,
              "service": "hackstage-api",
              "api_version": "2.0.0",
              "min_gate_version": "2.0.0",
              "gateway_version": "2.0.1",
              "via_gateway": true,
              "raw_format": 2,
              "capabilities": ["raw-v2", "directional-scans"]
            }
        """.trimIndent()
        val check = parseServerVersionResponse(
            statusCode = 200,
            body = body,
            appVersion = "2.0.0",
            requiredServerVersion = "2.0.0"
        )
        assertTrue(check.isCompatible)
        assertEquals(VersionCompatibility.Compatible, check.compatibility)
        assertEquals("Server v2.0.0 · GW v2.0.1", check.summary)
        assertEquals(listOf("raw-v2", "directional-scans"), check.info?.capabilities)
    }

    @Test
    fun outdatedGatewayOrLegacyServerAreFlagged() {
        val blockedGateway = parseServerVersionResponse(
            statusCode = 403,
            body = """{"detail":"Forbidden"}""",
            healthApiVersion = "2.0.0",
            appVersion = "2.0.0",
            requiredServerVersion = "2.0.0"
        )
        assertFalse(blockedGateway.isCompatible)
        assertEquals(VersionCompatibility.GatewayOutdated, blockedGateway.compatibility)

        val legacyServer = parseServerVersionResponse(
            statusCode = 404,
            body = """{"detail":"Not Found"}""",
            appVersion = "2.0.0",
            requiredServerVersion = "2.0.0"
        )
        assertFalse(legacyServer.isCompatible)
        assertEquals(VersionCompatibility.ServerOutdated, legacyServer.compatibility)
    }

    @Test
    fun versionMismatchesAreDetected() {
        val olderServer = parseServerVersionResponse(
            statusCode = 200,
            body = """{"api_version":"1.9.0","via_gateway":false}""",
            appVersion = "2.0.0",
            requiredServerVersion = "2.0.0"
        )
        assertFalse(olderServer.isCompatible)
        assertEquals(VersionCompatibility.ServerIncompatible, olderServer.compatibility)

        val olderMinor = parseServerVersionResponse(
            statusCode = 200,
            body = """{"api_version":"2.0.0","via_gateway":false}""",
            appVersion = "2.1.0",
            requiredServerVersion = "2.1.0"
        )
        assertFalse(olderMinor.isCompatible)
        assertEquals(VersionCompatibility.ServerOutdated, olderMinor.compatibility)

        val appTooOld = parseServerVersionResponse(
            statusCode = 200,
            body = """{"api_version":"2.1.0","min_gate_version":"2.1.0","via_gateway":false}""",
            appVersion = "2.0.0",
            requiredServerVersion = "2.0.0"
        )
        assertFalse(appTooOld.isCompatible)
        assertEquals(VersionCompatibility.AppUpdateRequired, appTooOld.compatibility)
    }

    @Test
    fun buildConfigVersionMetadataIsSet() {
        assertEquals("2.2.0", GateAppVersion.appVersion)
        assertEquals("2.1.0", GateAppVersion.requiredServerVersion)
        assertTrue(GateAppVersion.appCode >= 4)
    }
}
