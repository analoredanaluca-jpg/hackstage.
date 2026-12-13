"""Server API and HTTPS gateway version metadata."""

API_VERSION = "2.1.0"
GATEWAY_VERSION = "2.1.0"
MIN_GATE_VERSION = "2.0.0"

CAPABILITIES = (
    "raw-v2",
    "directional-scans",
    "incremental-sync",
    "document-first",
    "printed-portraits",
    "face-verify",
    "band-clear",
)


def server_version_payload(*, face_model: str, via_gateway: bool = False, gateway_version: str | None = None) -> dict:
    """Build the canonical /api/version JSON response."""
    payload = {
        "ok": True,
        "service": "hackstage-api",
        "api_version": API_VERSION,
        "min_gate_version": MIN_GATE_VERSION,
        "raw_format": 2,
        "face_model": face_model,
        "capabilities": list(CAPABILITIES),
        "via_gateway": via_gateway,
    }
    if gateway_version is not None:
        payload["gateway_version"] = gateway_version
    return payload
