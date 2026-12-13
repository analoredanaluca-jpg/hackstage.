"""RAW v2. Only the transport uses Base64. See shared/RawBand.kt for the reader."""
import base64
import hashlib
import hmac
import os
import struct
import zlib

from fastapi import HTTPException


def signing_key(conn):
    # The local API and gateway must agree across process restarts.
    return os.environ.get("FESTIVAL_SIGNING_KEY", "").encode() or conn.execute(
        "SELECT key_bytes FROM band_signing WHERE id=1").fetchone()[0]


def core(key, ticket, uid, sealed=None):
    pid, tier = ticket["pass_id"].encode(), ticket["tier"].encode()
    if not (0 < len(pid) <= 255 and 0 < len(tier) <= 255):
        raise HTTPException(422, "Invalid pass or tier length for RAW v2.")
    flags = int(ticket["age_band"] == "ADULT_18_PLUS") | (2 if sealed else 0)
    body = b"HS\x02" + bytes([flags, len(pid), len(tier)]) + pid + tier + (sealed or b"")
    mac = hmac.digest(key, uid.upper().encode() + b"\0" + body, "sha256")[:8]
    return body + mac


def digest(data):
    return hashlib.sha256(data).hexdigest()[:32]


def response(key, ticket, uid, sealed=None):
    signed = core(key, ticket, uid, sealed)
    body = signed + struct.pack(">Q", ticket["sponsor_bitmap"])
    payload = body + struct.pack(">I", zlib.crc32(uid.upper().encode() + body))
    return {"ok": True, "format": 2, "pass_id": ticket["pass_id"], "wristband_uid": uid,
            "band_digest": digest(signed), "ndef_bytes": len(payload) + (3 if len(payload) < 256 else 6),
            "nfc_payload": base64.b64encode(payload).decode("ascii")}


def profile(key, row):
    data = dict(row)
    sealed = data.pop("_sealed", None)
    uid = data.get("wristband_uid")
    if uid:
        data["band_digest"] = digest(core(key, data, uid, sealed))
    return data
