"""Local management endpoints. Biometric bytes stay out of the public ticket API."""
import sqlite3
from contextlib import closing
from typing import Literal

from fastapi import APIRouter, Depends, HTTPException, Request, Response
from pydantic import BaseModel, Field, StrictInt
from starlette.concurrency import run_in_threadpool

from identity import make_thumbnail, pack_int5, preview_png, unpack_int5
from init_central_db import free_sponsor_bit, get_connection, transaction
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


class Demo(BaseModel):
    count: int = Field(ge=1, le=500)


@router.post("/seed")
def seed(data: Demo):
    return seed_demo(data.count)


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


class TicketEdit(BaseModel):
    full_name: str = Field(min_length=1, max_length=128)
    tier: Literal["GA", "VIP", "BACKSTAGE"]
    status: Literal["PRECHECKED", "CHECKED_IN", "BLOCKED", "REFUNDED"]
    guardian_verified: bool


@router.put("/tickets/{pass_id}")
def edit_ticket(pass_id: str, data: TicketEdit):
    if not data.full_name.strip():
        raise HTTPException(422, "Enter a name.")
    with transaction() as conn:
        if not conn.execute("""
            UPDATE tickets SET full_name=?, tier=?, status=?, guardian_verified=?,
                checked_in_at=CASE WHEN ?='CHECKED_IN'
                THEN COALESCE(checked_in_at, unixepoch()) ELSE checked_in_at END
            WHERE pass_id=?
        """, (data.full_name.strip(), data.tier, data.status, data.guardian_verified,
              data.status, pass_id)).rowcount:
            raise HTTPException(404, "Unknown pass.")
    return {"ok": True}


@router.delete("/tickets/{pass_id}")
def delete_ticket(pass_id: str, expected_created_at: int | None = None):
    with transaction() as conn:
        row = conn.execute("SELECT created_at FROM tickets WHERE pass_id=?", (pass_id,)).fetchone()
        if not row:
            raise HTTPException(404, "Unknown pass.")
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


def save_artifact(pass_id: str, artifact: Artifact, data: bytes | None):
    column = COLUMNS[artifact]
    with transaction() as conn:
        if not conn.execute("SELECT 1 FROM tickets WHERE pass_id=?", (pass_id,)).fetchone():
            raise HTTPException(404, "Unknown pass.")
        conn.execute(f"""
            INSERT INTO ticket_identity(pass_id, {column}) VALUES (?, ?)
            ON CONFLICT(pass_id) DO UPDATE SET {column}=excluded.{column}
        """, (pass_id, data))
    return {"stored_bytes": len(data) if data else 0}


@router.put("/tickets/{pass_id}/thumbnail")
async def upload_thumbnail(pass_id: str, request: Request):
    body = bytearray()
    async for chunk in request.stream():
        if len(body) + len(chunk) > 8 * 1024 * 1024:
            raise HTTPException(413, "Maximum upload size is 8 MiB.")
        body.extend(chunk)
    try:
        data = await run_in_threadpool(make_thumbnail, bytes(body))
    except ValueError as exc:
        raise HTTPException(422, str(exc))
    return await run_in_threadpool(save_artifact, pass_id, "thumbnail", data)


class Fingerprint(BaseModel):
    values: list[StrictInt] = Field(min_length=512, max_length=512)


@router.put("/tickets/{pass_id}/fingerprint")
def upload_fingerprint(pass_id: str, data: Fingerprint):
    try:
        packed = pack_int5(data.values)
    except ValueError as exc:
        raise HTTPException(422, str(exc))
    return save_artifact(pass_id, "fingerprint", packed)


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
