"""One-to-one comparison for a single presented buffalo_l wristband."""
import base64
import hmac
from math import floor, sqrt
import secrets

from cryptography.exceptions import InvalidTag
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
from fastapi import HTTPException

from identity import unpack_int5

MODEL = "buffalo_l-r50-int5-v1"
# Research starting point only. Calibrate on representative consenting pairs.
DEMO_THRESHOLD = 0.45


def decode(value: str, length: int) -> bytes:
    try:
        data = base64.b64decode(value, validate=True)
        if len(data) == length:
            return data
    except ValueError:
        pass
    raise HTTPException(422, "Invalid face record.")


def vector(value: str) -> bytes:
    packed = decode(value, 320)
    values = unpack_int5(packed)
    if max(map(abs, values)) != 15:
        raise HTTPException(422, "Expected a nonzero symmetric INT5 embedding.")
    return packed


def encode(data: bytes) -> str:
    return base64.b64encode(data).decode("ascii")


def aad(pass_id: str, uid: str) -> bytes:
    return f"{MODEL}\0{pass_id}\0{uid.upper()}".encode()


def seal(pass_id: str, uid: str, packed: bytes) -> tuple[bytes, bytes]:
    key = AESGCM.generate_key(bit_length=256)
    nonce = secrets.token_bytes(12)
    sealed = nonce + AESGCM(key).encrypt(nonce, packed, aad(pass_id, uid))
    return key, sealed


def enroll(conn, pass_id: str, uid: str, packed: bytes) -> bytes:
    key, sealed = seal(pass_id, uid, packed)
    conn.execute("""
        INSERT INTO ticket_identity(pass_id, face_int5) VALUES (?, ?)
        ON CONFLICT(pass_id) DO UPDATE SET face_int5 = excluded.face_int5
    """, (pass_id, packed))
    conn.execute("INSERT INTO band_faces VALUES (?, ?, ?, ?)", (pass_id, uid, key, sealed))
    return sealed


def verify(conn, pass_id: str, uid: str, record: str, probe: str) -> dict:
    row = conn.execute("""
        SELECT f.key_bytes, f.sealed, i.face_int5
        FROM band_faces f JOIN ticket_identity i USING(pass_id)
        JOIN wristbands w ON w.pass_id=f.pass_id AND w.wristband_uid=f.wristband_uid
        JOIN tickets t ON t.pass_id=f.pass_id
        WHERE f.pass_id=? AND UPPER(f.wristband_uid)=? AND w.state='ACTIVE'
          AND t.status='CHECKED_IN' AND i.face_int5 IS NOT NULL
    """, (pass_id, uid.upper())).fetchone()
    sealed = decode(record, 348)
    if not row or not hmac.compare_digest(row["sealed"], sealed):
        raise HTTPException(409, "Inactive or mismatched face record.")
    try:
        template = AESGCM(row["key_bytes"]).decrypt(sealed[:12], sealed[12:], aad(pass_id, uid))
    except InvalidTag:
        raise HTTPException(409, "Invalid wristband record.")
    if not hmac.compare_digest(template, row["face_int5"]):
        raise HTTPException(409, "Reference has changed.")
    a, b = unpack_int5(template), unpack_int5(vector(probe))
    similarity = sum(x*y for x, y in zip(a, b)) / sqrt(sum(x*x for x in a) * sum(y*y for y in b))
    # Decide at full precision. Keep the display value below the cutoff for near misses.
    return {"similar": similarity >= DEMO_THRESHOLD,
            "similarity": floor(similarity * 100) / 100, "threshold": DEMO_THRESHOLD}
