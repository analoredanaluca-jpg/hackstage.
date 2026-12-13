package com.example.scannermemelc

import org.json.JSONArray
import org.json.JSONObject

/** Current Gate app version metadata and minimum compatible server version. */
object GateAppVersion {
    val appVersion: String = BuildConfig.VERSION_NAME
    val appCode: Int = BuildConfig.VERSION_CODE
    val requiredServerVersion: String = BuildConfig.REQUIRED_SERVER_VERSION
}

data class SemVer(val major: Int, val minor: Int, val patch: Int) : Comparable<SemVer> {
    override fun compareTo(other: SemVer): Int =
        compareValuesBy(this, other, SemVer::major, SemVer::minor, SemVer::patch)

    override fun toString(): String = "$major.$minor.$patch"
}

fun parseSemVer(raw: String?): SemVer? {
    val cleaned = raw?.trim()
        ?.removePrefix("v")
        ?.removePrefix("V")
        ?.substringBefore('-')
        ?.substringBefore('+')
        ?.takeIf { it.isNotEmpty() }
        ?: return null
    val parts = cleaned.split('.')
    if (parts.size !in 2..3 || parts.any { it.isEmpty() || !it.all(Char::isDigit) }) return null
    val major = parts[0].toIntOrNull() ?: return null
    val minor = parts[1].toIntOrNull() ?: return null
    val patch = parts.getOrNull(2)?.toIntOrNull() ?: 0
    return SemVer(major, minor, patch)
}

enum class VersionCompatibility {
    Compatible,
    ServerOutdated,
    GatewayOutdated,
    ServerIncompatible,
    AppUpdateRequired,
    InvalidResponse
}

data class ServerVersionInfo(
    val apiVersion: String,
    val minGateVersion: String? = null,
    val gatewayVersion: String? = null,
    val viaGateway: Boolean = false,
    val rawFormat: Int? = null,
    val faceModel: String? = null,
    val capabilities: List<String> = emptyList()
)

data class ServerVersionCheck(
    val compatibility: VersionCompatibility,
    val info: ServerVersionInfo? = null,
    val summary: String,
    val detail: String
) {
    val isCompatible: Boolean
        get() = compatibility == VersionCompatibility.Compatible
}

fun evaluateServerVersion(
    info: ServerVersionInfo,
    appVersion: String = GateAppVersion.appVersion,
    requiredServerVersion: String = GateAppVersion.requiredServerVersion
): ServerVersionCheck {
    val reqServer = parseSemVer(requiredServerVersion)
    val appVer = parseSemVer(appVersion)
    val apiVer = parseSemVer(info.apiVersion)
        ?: return ServerVersionCheck(
            compatibility = VersionCompatibility.InvalidResponse,
            info = info,
            summary = "Invalid server version",
            detail = "Server returned invalid API version '${info.apiVersion}'."
        )

    if (reqServer != null && apiVer.major != reqServer.major) {
        return ServerVersionCheck(
            compatibility = VersionCompatibility.ServerIncompatible,
            info = info,
            summary = "Server v${info.apiVersion} incompatible",
            detail = "Server v${info.apiVersion} is incompatible (Gate requires v$requiredServerVersion)."
        )
    }
    if (reqServer != null && apiVer < reqServer) {
        return ServerVersionCheck(
            compatibility = VersionCompatibility.ServerOutdated,
            info = info,
            summary = "Server v${info.apiVersion} outdated",
            detail = "Server v${info.apiVersion} is older than required v$requiredServerVersion."
        )
    }

    if (info.viaGateway) {
        val gwVer = parseSemVer(info.gatewayVersion)
        if (gwVer == null || (reqServer != null && gwVer.major != reqServer.major)) {
            return ServerVersionCheck(
                compatibility = VersionCompatibility.GatewayOutdated,
                info = info,
                summary = "Gateway incompatible",
                detail = "HTTPS gateway version '${info.gatewayVersion ?: "unknown"}' is incompatible (requires >= v$requiredServerVersion)."
            )
        }
        if (reqServer != null && gwVer < reqServer) {
            return ServerVersionCheck(
                compatibility = VersionCompatibility.GatewayOutdated,
                info = info,
                summary = "Gateway v${info.gatewayVersion} outdated",
                detail = "HTTPS gateway v${info.gatewayVersion} is older than required v$requiredServerVersion."
            )
        }
    }

    if (!info.minGateVersion.isNullOrBlank()) {
        val minGate = parseSemVer(info.minGateVersion)
        if (minGate != null && appVer != null && (appVer.major < minGate.major || appVer < minGate)) {
            return ServerVersionCheck(
                compatibility = VersionCompatibility.AppUpdateRequired,
                info = info,
                summary = "Update Gate app",
                detail = "Gate v$appVersion is older than server minimum v${info.minGateVersion}."
            )
        }
    }

    val summary = buildString {
        append("Server v${info.apiVersion}")
        if (info.viaGateway && !info.gatewayVersion.isNullOrBlank()) {
            append(" · GW v${info.gatewayVersion}")
        }
    }
    val detail = buildString {
        append("Compatible · API v${info.apiVersion}")
        if (info.viaGateway && !info.gatewayVersion.isNullOrBlank()) {
            append(" · Gateway v${info.gatewayVersion}")
        } else {
            append(" · Direct API")
        }
    }
    return ServerVersionCheck(
        compatibility = VersionCompatibility.Compatible,
        info = info,
        summary = summary,
        detail = detail
    )
}

fun parseServerVersionResponse(
    statusCode: Int,
    body: String?,
    healthApiVersion: String? = null,
    appVersion: String = GateAppVersion.appVersion,
    requiredServerVersion: String = GateAppVersion.requiredServerVersion
): ServerVersionCheck {
    if (statusCode == 403) {
        val apiNote = healthApiVersion?.let { " (API v$it)" }.orEmpty()
        return ServerVersionCheck(
            compatibility = VersionCompatibility.GatewayOutdated,
            summary = "Gateway outdated",
            detail = "HTTPS gateway blocked /api/version$apiNote. Update the gateway to >= v$requiredServerVersion."
        )
    }
    if (statusCode == 404 || statusCode == 405) {
        return ServerVersionCheck(
            compatibility = VersionCompatibility.ServerOutdated,
            summary = "Legacy server",
            detail = "Server does not expose /api/version. Update server to >= v$requiredServerVersion."
        )
    }
    if (statusCode != 200) {
        return ServerVersionCheck(
            compatibility = VersionCompatibility.InvalidResponse,
            summary = "Version check HTTP $statusCode",
            detail = "Version endpoint returned HTTP $statusCode."
        )
    }

    return runCatching {
        val json = JSONObject(body.orEmpty())
        val apiVersion = json.optString("api_version").ifBlank { json.optString("version") }.trim()
        if (apiVersion.isEmpty()) {
            return ServerVersionCheck(
                compatibility = VersionCompatibility.InvalidResponse,
                summary = "Missing api_version",
                detail = "Server version response did not include api_version."
            )
        }
        val minGate = json.optString("min_gate_version").trim().ifEmpty { null }
        val viaGateway = json.optBoolean("via_gateway", false)
        val gatewayVersion = json.optString("gateway_version").trim().ifEmpty { null }
        val rawFormat = json.optInt("raw_format", -1).takeIf { it > 0 }
        val faceModel = json.optString("face_model").trim().ifEmpty { null }
        val capabilities = json.optJSONArray("capabilities")?.toStringList().orEmpty()
        evaluateServerVersion(
            info = ServerVersionInfo(
                apiVersion = apiVersion,
                minGateVersion = minGate,
                gatewayVersion = gatewayVersion,
                viaGateway = viaGateway,
                rawFormat = rawFormat,
                faceModel = faceModel,
                capabilities = capabilities
            ),
            appVersion = appVersion,
            requiredServerVersion = requiredServerVersion
        )
    }.getOrElse {
        ServerVersionCheck(
            compatibility = VersionCompatibility.InvalidResponse,
            summary = "Invalid version JSON",
            detail = "Server returned unreadable /api/version data."
        )
    }
}

private fun JSONArray.toStringList(): List<String> = buildList {
    for (i in 0 until length()) {
        optString(i).takeIf { it.isNotBlank() }?.let(::add)
    }
}
