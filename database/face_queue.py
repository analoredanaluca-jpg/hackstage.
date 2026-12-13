"""Consent-based portrait jobs. Only a verified NFC write activates a staged face."""
import hashlib
import time
import uuid
from typing import Literal

from fastapi import APIRouter, HTTPException
from pydantic import BaseModel

import face
import identity
import raw_band
from init_central_db import transaction

router = APIRouter(prefix="/api/face-jobs")


class Consent(BaseModel):
    consent: Literal[True]


class QueueRequest(Consent):
    pass_id: str
    cei_ref: str
    photo_sha256: str


def photo_hash(data):
    return hashlib.sha256(identity.preview_png(data)).hexdigest()


def enqueue(pass_id, request=None):
    with transaction() as conn:
        row = conn.execute("""
            SELECT t.cei_ref, i.thumbnail_jxl, p.model, w.wristband_uid
            FROM tickets t JOIN ticket_identity i USING(pass_id)
            LEFT JOIN precheck_faces p USING(pass_id)
            LEFT JOIN wristbands w ON w.pass_id=t.pass_id AND w.state='ACTIVE' AND t.status='CHECKED_IN'
            WHERE t.pass_id=? AND t.status IN ('REGISTERED','PRECHECKED','CHECKED_IN')
              AND i.thumbnail_jxl IS NOT NULL
              AND NOT EXISTS (SELECT 1 FROM band_faces WHERE pass_id=t.pass_id)
        """, (pass_id,)).fetchone()
        if not row:
            raise HTTPException(409, "Check the ticket, portrait and existing enrollment.")
        if request and (not request.cei_ref.strip() or
                        request.cei_ref.strip().upper() != (row["cei_ref"] or "").upper() or
                        request.photo_sha256 != photo_hash(row["thumbnail_jxl"])):
            raise HTTPException(409, "Document or portrait changed. Review it again.")
        if row["model"] is not None:
            if row["model"] != face.MODEL or not row["wristband_uid"]:
                raise HTTPException(409, "Check the saved embedding and active wristband.")
            conn.execute("INSERT OR IGNORE INTO face_jobs(pass_id,state) VALUES (?, 'ready')", (pass_id,))
            return {"queued": True, "ready": True}
        conn.execute("""
            INSERT INTO face_jobs(pass_id, state) VALUES (?, 'queued')
            ON CONFLICT(pass_id) DO UPDATE SET state='queued' WHERE state='failed'
        """, (pass_id,))
        return {"queued": True}


@router.post("/queue")
def queue(req: QueueRequest):
    return enqueue(req.pass_id, req)


class Claim(BaseModel):
    model: Literal["buffalo_l-r50-int5-v1"]


@router.post("/claim")
def claim(req: Claim):
    now = int(time.time())
    with transaction() as conn:
        row = conn.execute("""
            SELECT j.pass_id FROM face_jobs j JOIN tickets t USING(pass_id)
            WHERE (j.state='queued' OR (j.state='processing' AND j.expires<=?))
              AND t.status IN ('REGISTERED','PRECHECKED','CHECKED_IN')
            ORDER BY j.expires, j.rowid LIMIT 1
        """, (now,)).fetchone()
        if not row:
            return {}
        lease = uuid.uuid4().hex
        conn.execute("UPDATE face_jobs SET state='processing', lease=?, expires=? WHERE pass_id=?",
                     (lease, now + 90, row["pass_id"]))
        return {"pass_id": row["pass_id"], "lease": lease}


class Finish(Claim):
    pass_id: str
    lease: str
    photo_sha256: str
    face_int5: str | None = None


@router.post("/finish")
def finish(req: Finish):
    packed = face.vector(req.face_int5) if req.face_int5 is not None else None
    with transaction() as conn:
        row = conn.execute("""
            SELECT i.thumbnail_jxl FROM face_jobs j JOIN ticket_identity i USING(pass_id)
            JOIN tickets t USING(pass_id)
            WHERE j.pass_id=? AND j.state='processing' AND j.lease=? AND j.expires>?
              AND t.status IN ('REGISTERED','PRECHECKED','CHECKED_IN')
        """, (req.pass_id, req.lease, int(time.time()))).fetchone()
        if not row or req.photo_sha256 != photo_hash(row["thumbnail_jxl"]):
            raise HTTPException(409, "Expired job or changed portrait.")
        if packed is None:
            conn.execute("UPDATE face_jobs SET state='failed', lease=NULL WHERE pass_id=?", (req.pass_id,))
            return {"ready": False}
        # Updating the reference invalidates previous jobs and revisions.
        conn.execute("UPDATE ticket_identity SET face_int5=? WHERE pass_id=?", (packed, req.pass_id))
        conn.execute("INSERT INTO precheck_faces VALUES (?, ?, ?)",
                     (req.pass_id, face.MODEL, uuid.uuid4().hex))
        conn.execute("INSERT OR REPLACE INTO face_jobs(pass_id,state) VALUES (?, 'ready')", (req.pass_id,))
        return {"ready": True}


class Band(BaseModel):
    wristband_uid: str


class Confirmation(Band):
    band_digest: str


def staged_payload(conn, uid, create):
    row = conn.execute("""
        SELECT t.*, i.face_int5, s.sealed, w.wristband_uid FROM wristbands w
        JOIN tickets t USING(pass_id) JOIN face_jobs j USING(pass_id)
        JOIN precheck_faces p USING(pass_id) JOIN ticket_identity i USING(pass_id)
        LEFT JOIN staged_faces s ON s.wristband_uid=w.wristband_uid AND s.pass_id=t.pass_id
        WHERE w.wristband_uid=? AND w.state='ACTIVE' AND t.status='CHECKED_IN'
          AND j.state='ready' AND p.model=?
    """, (uid, face.MODEL)).fetchone()
    if not row:
        return {}
    sealed = row["sealed"]
    if not sealed:
        if not create:
            return {}
        key, sealed = face.seal(row["pass_id"], uid, row["face_int5"])
        conn.execute("INSERT INTO staged_faces VALUES (?, ?, ?, ?)", (row["pass_id"], uid, key, sealed))
    return raw_band.response(raw_band.signing_key(conn), row, uid, sealed)


@router.post("/stage")
def stage(req: Band):
    with transaction() as conn:
        return staged_payload(conn, req.wristband_uid.upper(), True)


@router.post("/confirm")
def confirm(req: Confirmation):
    uid = req.wristband_uid.upper()
    with transaction() as conn:
        payload = staged_payload(conn, uid, False)
        if payload.get("band_digest") != req.band_digest:
            raise HTTPException(409, "Band changed. Inspect again.")
        conn.execute("""
            INSERT INTO band_faces(pass_id, wristband_uid, key_bytes, sealed)
            SELECT pass_id, wristband_uid, key_bytes, sealed FROM staged_faces WHERE wristband_uid=?
        """, (uid,))
        return {"confirmed": True}
