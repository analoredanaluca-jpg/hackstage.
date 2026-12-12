import hmac
import hashlib
import json
import os
import secrets
import sqlite3
import time
import uuid
from pathlib import Path
from fastapi import FastAPI, HTTPException
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import FileResponse
from fastapi.staticfiles import StaticFiles
from pydantic import BaseModel

from admin import router
from init_central_db import (calc_age_band, festival_day, get_connection, mark_sponsor,
                             migrate, transaction)

SECRET = os.environ.get("FESTIVAL_SIGNING_KEY", "").encode() or secrets.token_bytes(32)

app = FastAPI(title="Festival Central DB API")
app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_methods=["*"],
    allow_headers=["*"],
)

migrate()
app.include_router(router)
WEB = Path(__file__).with_name("app")
app.mount("/assets", StaticFiles(directory=WEB), name="assets")


@app.get("/", include_in_schema=False)
def dashboard():
    return FileResponse(WEB / "index.html", headers={
        "Content-Security-Policy": "default-src 'self'; img-src 'self' blob:; frame-ancestors 'none'; base-uri 'none'",
    })


def sign_payload(raw: str) -> str:
    return hmac.new(SECRET, raw.encode(), hashlib.sha256).hexdigest()[:12]


def age_code_for_band(age_band: str) -> str:
    return "A" if age_band == "ADULT_18_PLUS" else "M"


class ValidateRequest(BaseModel):
    query: str


class BindRequest(BaseModel):
    pass_id: str
    wristband_uid: str
    device_id: str = "SCANNER-1"
    guardian_override: bool = False


class CustomizeRequest(BaseModel):
    wristband_uid: str
    insta_handle: str | None = None
    bio_tag: str | None = None
    device_id: str = "FESTIVALEER-APP"


class QuestCompleteRequest(BaseModel):
    pass_id: str
    quest_id: str
    source_device: str = "FESTIVALEER-APP"


@app.get("/health")
def health():
    return {"ok": True}


@app.get("/api/tickets")
def list_tickets():
    conn = get_connection()
    rows = conn.execute(
        """
        SELECT t.*, printf('%X', t.sponsor_bitmap) AS sponsor_hex,
               w.wristband_uid, w.state AS band_state, w.insta_handle, w.bio_tag,
               COALESCE(s.scan_count, 0) AS scans_today,
               i.thumbnail_jxl IS NOT NULL AS has_thumbnail,
               i.face_int5 IS NOT NULL AS has_fingerprint
        FROM tickets t
        LEFT JOIN wristbands w ON w.pass_id = t.pass_id
        LEFT JOIN ticket_identity i ON i.pass_id = t.pass_id
        LEFT JOIN ticket_scans s ON s.pass_id = t.pass_id AND s.scan_date = ?
        ORDER BY t.pass_id
        """, (festival_day(),)
    ).fetchall()
    conn.close()
    return [dict(r) for r in rows]


@app.post("/api/validate")
def validate_ticket(req: ValidateRequest):
    q = req.query.strip().upper()
    if not q:
        raise HTTPException(400, "Enter a ticket code, pass ID or CEI")
    with transaction() as conn:
        row = conn.execute(
            """
            SELECT t.*, w.wristband_uid
            FROM tickets t
            LEFT JOIN wristbands w ON w.pass_id = t.pass_id
            WHERE UPPER(t.pass_id) = ? OR UPPER(t.ticket_code) = ? OR UPPER(t.cei_ref) = ?
            """, (q, q, q),
        ).fetchone()
        if not row:
            raise HTTPException(404, "Ticket, pass_id, or CEI not found")
        t = dict(row)
        t["scans_today"] = conn.execute("""
            INSERT INTO ticket_scans VALUES (?, ?, 1)
            ON CONFLICT(pass_id, scan_date) DO UPDATE SET scan_count = scan_count + 1
            RETURNING scan_count
        """, (t["pass_id"], festival_day())).fetchone()[0]
    if t["status"] == "REFUNDED" or t["status"] == "BLOCKED":
        return {"allowed": False, "needs_guardian": False, "reason": f"Ticket status is {t['status']}", "ticket": t}

    if t["wristband_uid"]:
        return {"allowed": False, "needs_guardian": False, "reason": f"Already bound to wristband {t['wristband_uid']}", "ticket": t}

    if t["age_band"] == "UNDER_15":
        return {"allowed": False, "needs_guardian": False, "reason": "Attendee is under 15", "ticket": t}

    if t["age_band"] == "MINOR_15_17" and not t["guardian_verified"]:
        return {"allowed": False, "needs_guardian": True, "reason": "Minor requires guardian verification", "ticket": t}

    return {"allowed": True, "needs_guardian": False, "reason": "Valid for wristband binding", "ticket": t}


@app.post("/api/bind")
def bind_wristband(req: BindRequest):
    now = int(time.time())
    with transaction() as conn:
        row = conn.execute("SELECT * FROM tickets WHERE pass_id = ?", (req.pass_id,)).fetchone()
        if not row:
            raise HTTPException(status_code=404, detail="Pass not found")

        t = dict(row)
        if t["status"] != "PRECHECKED" or t["age_band"] == "UNDER_15":
            raise HTTPException(409, "Ticket is not eligible for binding")
        if conn.execute("SELECT 1 FROM wristbands WHERE pass_id=? OR UPPER(wristband_uid)=UPPER(?)",
                        (req.pass_id, req.wristband_uid)).fetchone():
            raise HTTPException(409, "Ticket or wristband already bound")
        if t["age_band"] == "MINOR_15_17" and not (t["guardian_verified"] or req.guardian_override):
            raise HTTPException(status_code=400, detail="Guardian verification required for minor")

        if req.guardian_override:
            conn.execute("UPDATE tickets SET guardian_verified = 1 WHERE pass_id = ?", (req.pass_id,))

        conn.execute(
            """
            INSERT INTO wristbands (wristband_uid, pass_id, state, payload_version, bound_at, updated_at)
            VALUES (?, ?, 'ACTIVE', 1, ?, ?)
            """,
            (req.wristband_uid, req.pass_id, now, now),
        )
        conn.execute(
            """
            UPDATE tickets
            SET status = 'CHECKED_IN', checked_in_at = COALESCE(checked_in_at, ?)
            WHERE pass_id = ?
            """,
            (now, req.pass_id),
        )

        next_seq = conn.execute("SELECT COALESCE(MAX(seq), 0) + 1 AS s FROM events_log").fetchone()["s"]
        event_id = f"evt-{uuid.uuid4()}"
        payload = {"pass_id": req.pass_id, "wristband_uid": req.wristband_uid, "tier": t["tier"], "age_band": t["age_band"]}
        conn.execute(
            """
            INSERT INTO events_log (event_id, seq, event_type, pass_id, wristband_uid, device_id, payload_json, created_at)
            VALUES (?, ?, 'CHECKIN_BIND', ?, ?, ?, ?, ?)
            """,
            (event_id, next_seq, req.pass_id, req.wristband_uid, req.device_id, json.dumps(payload), now),
        )


    age_code = age_code_for_band(t["age_band"])
    core = f"{req.pass_id}|{age_code}|{t['tier']}|{req.wristband_uid}"
    nfc_payload = f"{core}|{sign_payload(core)}"
    return {"ok": True, "pass_id": req.pass_id, "wristband_uid": req.wristband_uid, "nfc_payload": nfc_payload}


@app.get("/api/band/{wristband_uid}")
def get_band_profile(wristband_uid: str):
    conn = get_connection()
    row = conn.execute(
        """
        SELECT w.*, t.full_name, t.age_band, t.tier, t.status, t.sponsor_bitmap
        FROM wristbands w
        JOIN tickets t ON t.pass_id = w.pass_id
        WHERE UPPER(w.wristband_uid) = UPPER(?)
        """,
        (wristband_uid,),
    ).fetchone()
    if not row:
        conn.close()
        raise HTTPException(status_code=404, detail="Wristband not found")

    quests = conn.execute(
        """
        SELECT q.*, CASE WHEN qc.pass_id IS NOT NULL THEN 1 ELSE 0 END AS completed, qc.completed_at
        FROM quests q
        LEFT JOIN quest_completions qc ON qc.quest_id = q.quest_id AND qc.pass_id = ?
        WHERE q.is_active = 1
        """,
        (row["pass_id"],),
    ).fetchall()
    conn.close()

    data = dict(row)
    data["quests"] = [dict(q) for q in quests]
    return data


@app.post("/api/customize")
def customize_band(req: CustomizeRequest):
    now = int(time.time())
    conn = get_connection()
    band = conn.execute("SELECT * FROM wristbands WHERE UPPER(wristband_uid) = UPPER(?)", (req.wristband_uid,)).fetchone()
    if not band:
        conn.close()
        raise HTTPException(status_code=404, detail="Wristband not found")

    conn.execute(
        """
        UPDATE wristbands
        SET insta_handle = COALESCE(?, insta_handle),
            bio_tag = COALESCE(?, bio_tag),
            payload_version = payload_version + 1,
            updated_at = ?
        WHERE wristband_uid = ?
        """,
        (req.insta_handle, req.bio_tag, now, band["wristband_uid"]),
    )
    next_seq = conn.execute("SELECT COALESCE(MAX(seq), 0) + 1 AS s FROM events_log").fetchone()["s"]
    conn.execute(
        """
        INSERT INTO events_log (event_id, seq, event_type, pass_id, wristband_uid, device_id, payload_json, created_at)
        VALUES (?, ?, 'PROFILE_UPDATE', ?, ?, ?, ?, ?)
        """,
        (
            f"evt-{uuid.uuid4()}",
            next_seq,
            band["pass_id"],
            band["wristband_uid"],
            req.device_id,
            json.dumps({"insta_handle": req.insta_handle, "bio_tag": req.bio_tag}),
            now,
        ),
    )
    conn.commit()
    conn.close()
    return {"ok": True, "wristband_uid": band["wristband_uid"], "pass_id": band["pass_id"]}


@app.post("/api/quests/complete")
def complete_quest(req: QuestCompleteRequest):
    now = int(time.time())
    conn = get_connection()
    ticket = conn.execute("SELECT pass_id FROM tickets WHERE pass_id = ?", (req.pass_id,)).fetchone()
    quest = conn.execute("SELECT quest_id FROM quests WHERE quest_id = ? AND is_active = 1", (req.quest_id,)).fetchone()
    if not ticket or not quest:
        conn.close()
        raise HTTPException(status_code=404, detail="Ticket or active quest not found")

    cur = conn.execute(
        """
        INSERT OR IGNORE INTO quest_completions (pass_id, quest_id, source_device, completed_at)
        VALUES (?, ?, ?, ?)
        """,
        (req.pass_id, req.quest_id, req.source_device, now),
    )
    already_done = cur.rowcount == 0
    if not already_done:
        mark_sponsor(conn, req.pass_id, req.quest_id)
        band = conn.execute("SELECT wristband_uid FROM wristbands WHERE pass_id = ?", (req.pass_id,)).fetchone()
        next_seq = conn.execute("SELECT COALESCE(MAX(seq), 0) + 1 AS s FROM events_log").fetchone()["s"]
        conn.execute(
            """
            INSERT INTO events_log (event_id, seq, event_type, pass_id, wristband_uid, device_id, payload_json, created_at)
            VALUES (?, ?, 'QUEST_COMPLETE', ?, ?, ?, ?, ?)
            """,
            (
                f"evt-{uuid.uuid4()}",
                next_seq,
                req.pass_id,
                band["wristband_uid"] if band else None,
                req.source_device,
                json.dumps({"quest_id": req.quest_id}),
                now,
            ),
        )
    conn.commit()
    conn.close()
    return {"ok": True, "pass_id": req.pass_id, "quest_id": req.quest_id, "already_completed": already_done}

class RegisterMockTicketRequest(BaseModel):
    cei_ref: str
    full_name: str
    dob: str  # YYYY-MM-DD
    tier: str = "GA"  # GA | VIP | BACKSTAGE
    guardian_verified: bool = True
    ticket_code: str | None = None
    device_id: str = "ONBOARDING-DESK"


@app.post("/api/tickets/register")
def register_mock_ticket(req: RegisterMockTicketRequest):
    now = int(time.time())
    cei_clean = req.cei_ref.strip().upper()
    name_clean = req.full_name.strip()
    dob_clean = req.dob.strip()
    tier_clean = req.tier.strip().upper()

    if not cei_clean or not name_clean:
        raise HTTPException(status_code=400, detail="cei_ref and full_name are required")

    try:
        age_band = calc_age_band(dob_clean)
    except Exception:
        raise HTTPException(status_code=400, detail="dob must be formatted as YYYY-MM-DD")

    conn = get_connection()
    try:
        conn.execute("BEGIN IMMEDIATE")
        code = (req.ticket_code or "").strip().upper()
        if code:
            matched = conn.execute(
                "SELECT * FROM tickets WHERE UPPER(pass_id)=? OR UPPER(ticket_code)=?",
                (code, code),
            ).fetchone()
            if matched:
                if (matched["cei_ref"] or "").upper() != cei_clean:
                    raise HTTPException(409, "This ticket belongs to a different document")
                return {"ok": True, "created": False, "ticket": dict(matched)}
        # Return existing ticket if this CEI is already registered
        existing = conn.execute(
            """
            SELECT t.*, w.wristband_uid
            FROM tickets t
            LEFT JOIN wristbands w ON w.pass_id = t.pass_id
            WHERE UPPER(COALESCE(t.cei_ref, '')) = ?
            """,
            (cei_clean,),
        ).fetchone()
        if existing:
            if code:
                raise HTTPException(409, "This document already has another ticket")
            return {
                "ok": True,
                "created": False,
                "reason": "CEI already registered",
                "ticket": dict(existing),
            }

        # Auto-increment PASS-0008, PASS-0009, ...
        next_num = conn.execute("""
            UPDATE pass_sequence SET last_number = last_number + 1 RETURNING last_number
        """).fetchone()[0]
        pass_id = f"PASS-{next_num:04d}"
        # Never allocate a pass ID already used as a scanned ticket code.
        while conn.execute("SELECT 1 FROM tickets WHERE UPPER(ticket_code)=?", (pass_id,)).fetchone():
            next_num = conn.execute("""
                UPDATE pass_sequence SET last_number = last_number + 1 RETURNING last_number
            """).fetchone()[0]
            pass_id = f"PASS-{next_num:04d}"
        ticket_code = req.ticket_code.strip().upper() if req.ticket_code else f"BP26-PRE-{next_num:04d}"
        guardian_flag = 1 if req.guardian_verified else 0

        conn.execute(
            """
            INSERT INTO tickets
            (pass_id, ticket_code, cei_ref, full_name, dob, age_band, tier, status, guardian_verified, checked_in_at, created_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, 'PRECHECKED', ?, NULL, ?)
            """,
            (pass_id, ticket_code, cei_clean, name_clean, dob_clean, age_band, tier_clean, guardian_flag, now),
        )

        next_seq = conn.execute("SELECT COALESCE(MAX(seq), 0) + 1 AS s FROM events_log").fetchone()["s"]
        conn.execute(
            """
            INSERT INTO events_log (event_id, seq, event_type, pass_id, wristband_uid, device_id, payload_json, created_at)
            VALUES (?, ?, 'TICKET_CREATED', ?, NULL, ?, ?, ?)
            """,
            (
                f"evt-{uuid.uuid4()}",
                next_seq,
                pass_id,
                req.device_id,
                json.dumps({"pass_id": pass_id, "ticket_code": ticket_code, "cei_ref": cei_clean, "tier": tier_clean}),
                now,
            ),
        )
        conn.commit()

        created_row = conn.execute("SELECT * FROM tickets WHERE pass_id = ?", (pass_id,)).fetchone()
        return {
            "ok": True,
            "created": True,
            "ticket": dict(created_row),
        }
    except sqlite3.IntegrityError as e:
        conn.rollback()
        raise HTTPException(status_code=409, detail=f"Duplicate ticket_code or cei_ref: {e}")
    finally:
        conn.close()


# Gate devices only need thumbnails. Keep dashboard operations local.
from fastapi import Depends, Request
from admin import upload_thumbnail, read_artifact


def require_photo_access(request: Request):
    key = os.environ.get("FESTIVAL_PHOTO_KEY", "")
    if request.url.scheme != "https" or not key or not hmac.compare_digest(
        request.headers.get("X-Gate-Photo-Key", "").encode(), key.encode()
    ):
        raise HTTPException(403, "Use HTTPS and a configured photo key")


@app.get("/api/tickets/{pass_id}/photo", dependencies=[Depends(require_photo_access)])
def gate_photo(pass_id: str):
    return read_artifact(pass_id, "thumbnail", preview=True)


@app.put("/api/tickets/{pass_id}/photo", dependencies=[Depends(require_photo_access)])
async def store_gate_photo(pass_id: str, request: Request):
    return await upload_thumbnail(pass_id, request)
