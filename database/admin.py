"""Local management endpoints. Biometric bytes stay out of the public ticket API."""
import re
import sqlite3
from contextlib import closing
from datetime import date
from io import BytesIO
from typing import Literal

import qrcode
from fastapi import APIRouter, Depends, HTTPException, Request, Response
from pydantic import BaseModel, Field, StrictInt
from starlette.concurrency import run_in_threadpool

from admission import bind_band, check_identifier, create_ticket, record_event, verify_admission
import face_queue
from identity import make_thumbnail, pack_int5, preview_png, unpack_int5
from init_central_db import calc_age_band, festival_day, free_sponsor_bit, get_connection, transaction
from seed import seed_demo


def local_only(request: Request, response: Response):
    host = request.url.hostname
    origin = request.headers.get("origin")
    if (not request.client or request.client.host not in ("127.0.0.1", "::1")
            or host not in ("127.0.0.1", "localhost", "::1")
            or (origin and origin != str(request.base_url).rstrip("/"))
            or request.headers.get("x-festival-admin") != "1"):
        raise HTTPException(403, "Use the local dashboard.")
    response.headers["Cache-Control"] = "no-store"


router = APIRouter(prefix="/admin", dependencies=[Depends(local_only)])
Artifact = Literal["thumbnail", "fingerprint"]
COLUMNS = {"thumbnail": "thumbnail_jxl", "fingerprint": "face_int5"}


@router.post("/tickets/{pass_id}/queue-face")
def queue_portrait(pass_id: str, data: face_queue.Consent):
    return face_queue.enqueue(pass_id)


class Demo(BaseModel):
    count: int = Field(ge=1, le=500)
    stage: Literal["FRESH", "MIXED", "REGISTERED", "PRECHECKED", "CHECKED_IN"] = "PRECHECKED"


@router.post("/seed")
def seed(data: Demo):
    return seed_demo(data.count, stage=data.stage)


@router.get("/events")
def events():
    with closing(get_connection()) as conn:
        return [dict(row) for row in conn.execute("""
            SELECT seq, event_type, pass_id, device_id, created_at
            FROM events_log ORDER BY seq DESC LIMIT 100
        """)]


@router.get("/sponsors")
def sponsors():
    with closing(get_connection()) as conn:
        return [dict(row) for row in conn.execute("SELECT * FROM sponsors ORDER BY bit")]


class Sponsor(BaseModel):
    name: str = Field(max_length=80)


@router.post("/sponsors")
def add_sponsor(data: Sponsor):
    name = data.name.strip()
    if not name:
        raise HTTPException(422, "Enter a sponsor name.")
    with transaction() as conn:
        bit = free_sponsor_bit(conn)
        if bit is None:
            raise HTTPException(409, "All 63 sponsor bits are assigned.")
        try:
            conn.execute("INSERT INTO sponsors VALUES (?, ?)", (bit, name))
        except sqlite3.IntegrityError:
            raise HTTPException(409, "That sponsor already exists.")
    return {"name": name, "bit": bit}


def sponsor_at(conn, bit, expected_name):
    if not 0 <= bit <= 62:
        raise HTTPException(404, "Unknown sponsor.")
    row = conn.execute("SELECT name FROM sponsors WHERE bit=?", (bit,)).fetchone()
    if not row:
        raise HTTPException(404, "Unknown sponsor.")
    if expected_name is not None and row["name"] != expected_name:
        raise HTTPException(409, "Sponsor changed. Refresh the dashboard and try again.")
    return row["name"]


@router.delete("/sponsors/{bit}")
def delete_sponsor(bit: int, expected_name: str | None = None):
    with transaction() as conn:
        name = sponsor_at(conn, bit, expected_name)
        mask = 1 << bit
        conn.execute("UPDATE tickets SET sponsor_bitmap = sponsor_bitmap & ? WHERE sponsor_bitmap & ?",
                     (~mask, mask))
        conn.execute("UPDATE quests SET sponsor_name = NULL WHERE sponsor_name = ? COLLATE NOCASE",
                     (name,))
        conn.execute("DELETE FROM sponsors WHERE bit = ?", (bit,))
    return {"ok": True, "bit": bit}


class Visit(BaseModel):
    visited: bool
    expected_name: str | None = None


@router.put("/tickets/{pass_id}/sponsors/{bit}")
def visit(pass_id: str, bit: int, data: Visit):
    with transaction() as conn:
        sponsor_at(conn, bit, data.expected_name)
        mask = 1 << bit
        row = conn.execute("""
            UPDATE tickets SET sponsor_bitmap = (sponsor_bitmap & ?) | ?
            WHERE pass_id = ? RETURNING sponsor_bitmap
        """, (~mask, mask if data.visited else 0, pass_id)).fetchone()
        if not row:
            raise HTTPException(404, "Unknown pass.")
        return {"sponsor_hex": f"{row[0]:X}"}


class Attendee(BaseModel):
    full_name: str = Field(min_length=1, max_length=128)
    tier: Literal["GA", "VIP", "BACKSTAGE"] = "GA"
    guardian_verified: bool = False
    wristband_uid: str = Field(default="", max_length=64)
    cei_ref: str = Field(default="", max_length=128)

    def clean_name(self):
        if not self.full_name.strip():
            raise HTTPException(422, "Enter a name.")
        return self.full_name.strip()

    def band_uid(self):
        uid = re.sub(r"[ :\-]", "", self.wristband_uid).upper()
        if not re.fullmatch(r"(?:[A-F0-9]{2}){4,10}", uid):
            raise HTTPException(422, "Enter a wristband UID with 4 to 10 pairs of hex digits.")
        return uid


class TicketCreate(Attendee):
    dob: date
    ticket_code: str = Field(default="", max_length=128)
    status: Literal["REGISTERED", "PRECHECKED", "CHECKED_IN"] = "PRECHECKED"


@router.post("/tickets", status_code=201)
def add_ticket(data: TicketCreate):
    dob = data.dob.isoformat()
    if dob > festival_day():
        raise HTTPException(422, "Date of birth cannot be in the future.")
    if data.status != "CHECKED_IN" and data.wristband_uid.strip():
        raise HTTPException(422, "Only checked-in attendees can have a wristband.")
    with transaction() as conn:
        ticket = create_ticket(
            conn, name=data.clean_name(), dob=dob, age_band=calc_age_band(dob),
            tier=data.tier, guardian=data.guardian_verified, cei=data.cei_ref.strip().upper() or None,
            code=data.ticket_code.strip().upper(), device="DASHBOARD",
            status="REGISTERED" if data.status == "REGISTERED" else "PRECHECKED",
        )
        uid = None
        if data.status == "CHECKED_IN":
            uid = data.band_uid()
            bind_band(conn, ticket, uid, "DASHBOARD")
            ticket = dict(conn.execute("SELECT * FROM tickets WHERE pass_id=?", (ticket["pass_id"],)).fetchone())
        return {"ticket": ticket, "wristband_uid": uid}


class TicketEdit(Attendee):
    tier: Literal["GA", "VIP", "BACKSTAGE"]
    status: Literal["REGISTERED", "PRECHECKED", "CHECKED_IN", "BLOCKED", "REFUNDED"]
    guardian_verified: bool
    expected_status: str | None = None


@router.put("/tickets/{pass_id}")
def edit_ticket(pass_id: str, data: TicketEdit):
    with transaction() as conn:
        current = conn.execute("""
            SELECT t.*, w.state AS band_state FROM tickets t
            LEFT JOIN wristbands w ON w.pass_id=t.pass_id WHERE t.pass_id=?
        """, (pass_id,)).fetchone()
        if not current:
            raise HTTPException(404, "Unknown pass.")
        if current["status"] == "FRESH":
            raise HTTPException(409, "Register this fresh ticket through New attendee first.")
        if data.expected_status and data.expected_status != current["status"]:
            raise HTTPException(409, "Ticket status changed. Refresh and try again.")
        bound = current["band_state"] is not None
        if bound and data.status in ("REGISTERED", "PRECHECKED"):
            raise HTTPException(409, "This attendee already has a wristband.")
        binding = data.status == "CHECKED_IN" and not bound
        if binding and current["status"] not in ("PRECHECKED", "CHECKED_IN"):
            raise HTTPException(409, "Precheck this attendee before assigning a wristband.")
        if not binding and data.wristband_uid.strip():
            raise HTTPException(409, "Cannot assign a wristband in this status.")
        cei = data.cei_ref.strip().upper() or current["cei_ref"]
        if cei != current["cei_ref"]:
            if current["cei_ref"]:
                raise HTTPException(409, "A document is already linked to this ticket.")
            check_identifier(conn, cei)
        ticket = conn.execute("""
            UPDATE tickets SET full_name=?, tier=?, status=?, guardian_verified=?, cei_ref=?
            WHERE pass_id=? RETURNING *
        """, (data.clean_name(), data.tier, "PRECHECKED" if binding else data.status,
              data.guardian_verified, cei, pass_id)).fetchone()
        if binding:
            bind_band(conn, ticket, data.band_uid(), "DASHBOARD")
        else:
            if data.status == "CHECKED_IN":
                verify_admission(ticket)
                if current["band_state"] != "ACTIVE":
                    raise HTTPException(409, "This wristband is not active.")
            if current["status"] != data.status:
                record_event(conn, "STATUS_CHANGED", pass_id, "DASHBOARD",
                             {"from": current["status"], "to": data.status})
    return {"ok": True}


class CheckInReset(BaseModel):
    expected_wristband_uid: str | None
    expected_checked_in_at: int | None


@router.post("/tickets/{pass_id}/reset-checkin")
def reset_checkin(pass_id: str, data: CheckInReset):
    with transaction() as conn:
        row = conn.execute("""
            SELECT t.status, t.checked_in_at, w.wristband_uid FROM tickets t
            LEFT JOIN wristbands w USING(pass_id) WHERE t.pass_id=?
        """, (pass_id,)).fetchone()
        if not row:
            raise HTTPException(404, "Unknown pass.")
        if (row["status"] != "CHECKED_IN" or row["checked_in_at"] != data.expected_checked_in_at
                or row["wristband_uid"] != data.expected_wristband_uid):
            raise HTTPException(409, "Check-in changed. Reopen the ticket before resetting.")
        # Cascades remove the band keys and staged payload. Keep ticket identity and history.
        conn.execute("DELETE FROM wristbands WHERE pass_id=?", (pass_id,))
        conn.execute("UPDATE tickets SET status='PRECHECKED', checked_in_at=NULL WHERE pass_id=?",
                     (pass_id,))
        record_event(conn, "CHECKIN_RESET", pass_id, "DASHBOARD",
                     {"from": "CHECKED_IN", "to": "PRECHECKED"}, row["wristband_uid"])
    return {"ok": True, "status": "PRECHECKED"}


@router.delete("/tickets/{pass_id}")
def delete_ticket(pass_id: str, expected_created_at: int | None = None, fresh_only: bool = False):
    with transaction() as conn:
        row = conn.execute("SELECT created_at, status FROM tickets WHERE pass_id=?", (pass_id,)).fetchone()
        if not row:
            raise HTTPException(404, "Unknown pass.")
        if fresh_only and row["status"] != "FRESH":
            raise HTTPException(409, "This ticket has already been claimed.")
        if expected_created_at is not None and row["created_at"] != expected_created_at:
            raise HTTPException(409, "Ticket changed. Refresh the dashboard and try again.")
        # Retain event ordering without retaining the linked profile or payload.
        conn.execute("""
            UPDATE events_log SET pass_id=NULL, wristband_uid=NULL, payload_json='{}'
            WHERE pass_id=?
        """, (pass_id,))
        # Foreign keys cascade to wristbands, scans, identity and quest completions.
        conn.execute("DELETE FROM tickets WHERE pass_id=?", (pass_id,))
    return {"ok": True, "pass_id": pass_id}


def save_artifact(pass_id: str, artifact: Artifact, data: bytes | None, create_only=False):
    column = COLUMNS[artifact]
    with transaction() as conn:
        if not conn.execute("SELECT 1 FROM tickets WHERE pass_id=?", (pass_id,)).fetchone():
            raise HTTPException(404, "Unknown pass.")
        if create_only and conn.execute(
            f"SELECT 1 FROM ticket_identity WHERE pass_id=? AND {column} IS NOT NULL", (pass_id,)
        ).fetchone():
            raise HTTPException(412, "Already stored.")
        conn.execute(f"""
            INSERT INTO ticket_identity(pass_id, {column}) VALUES (?, ?)
            ON CONFLICT(pass_id) DO UPDATE SET {column}=excluded.{column}
        """, (pass_id, data))
    return {"stored_bytes": len(data) if data else 0}


@router.put("/tickets/{pass_id}/thumbnail")
async def upload_thumbnail(pass_id: str, request: Request):
    return await store_thumbnail(pass_id, request, request.headers.get("if-none-match") == "*")


async def store_thumbnail(pass_id: str, request: Request, create_only: bool):
    body = bytearray()
    async for chunk in request.stream():
        if len(body) + len(chunk) > 8 * 1024 * 1024:
            raise HTTPException(413, "Maximum upload size is 8 MiB.")
        body.extend(chunk)
    try:
        data = await run_in_threadpool(make_thumbnail, bytes(body))
    except ValueError as exc:
        raise HTTPException(422, str(exc))
    return await run_in_threadpool(save_artifact, pass_id, "thumbnail", data, create_only)


class Fingerprint(BaseModel):
    values: list[StrictInt] = Field(min_length=512, max_length=512)


@router.put("/tickets/{pass_id}/fingerprint")
def upload_fingerprint(pass_id: str, data: Fingerprint):
    try:
        packed = pack_int5(data.values)
    except ValueError as exc:
        raise HTTPException(422, str(exc))
    return save_artifact(pass_id, "fingerprint", packed)


@router.get("/tickets/{pass_id}/qr.png", response_class=Response)
def ticket_qr(pass_id: str):
    with closing(get_connection()) as conn:
        row = conn.execute("SELECT ticket_code FROM tickets WHERE pass_id=?", (pass_id,)).fetchone()
    if row is None:
        raise HTTPException(404, "Ticket not found")
    image = BytesIO()
    qrcode.make(row["ticket_code"]).save(image, format="PNG")
    return Response(image.getvalue(), media_type="image/png", headers={"Cache-Control": "no-store"})


@router.get("/tickets/{pass_id}/{artifact}")
def read_artifact(pass_id: str, artifact: Artifact, preview: bool = False):
    with closing(get_connection()) as conn:
        row = conn.execute(f"SELECT {COLUMNS[artifact]} FROM ticket_identity WHERE pass_id=?",
                           (pass_id,)).fetchone()
    if not row or row[0] is None:
        raise HTTPException(404, "No stored data.")
    if artifact == "fingerprint":
        return {"values": unpack_int5(row[0])}
    return Response(preview_png(row[0]) if preview else row[0],
                    media_type="image/png" if preview else "image/jxl",
                    headers={"Cache-Control": "no-store"})


@router.delete("/tickets/{pass_id}/{artifact}")
def remove_artifact(pass_id: str, artifact: Artifact):
    return save_artifact(pass_id, artifact, None)
