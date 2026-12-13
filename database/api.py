from contextlib import closing
import base64
import hashlib
import json
import time
import uuid
import unicodedata
from datetime import datetime
from pathlib import Path
from fastapi import Depends, FastAPI, HTTPException, Request
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import FileResponse
from fastapi.staticfiles import StaticFiles
from pydantic import BaseModel, Field
from typing import Literal
import face
import face_queue
import identity
import raw_band

from admin import router
from admission import bind_band, check_identifier, create_ticket, record_event
from init_central_db import (EVENT_ZONE, calc_age_band, festival_day, get_connection, mark_sponsor,
                             migrate, transaction)
from version import API_VERSION, server_version_payload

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


class RepairRequest(BaseModel):
    format: Literal[2]
    wristband_uid: str


class ClearBandRequest(BaseModel):
    wristband_uid: str
    device_id: str = "SCANNER-1"


class ValidateRequest(BaseModel):
    query: str
    document_only: bool = False


class ScanAction(BaseModel):
    pass_id: str
    direction: Literal["IN", "OUT"]
    scan_id: uuid.UUID
    scanned_at: int | None = None


class BindRequest(BaseModel):
    format: Literal[2]
    capacity: int = Field(ge=1, le=65535)
    pass_id: str
    wristband_uid: str
    device_id: str = "SCANNER-1"
    guardian_override: bool = False


class FaceBindRequest(BindRequest):
    model: Literal["buffalo_l-r50-int5-v1"]
    face_int5: str | None = None
    precheck_revision: str | None = None


class PrecheckFaceRequest(BaseModel):
    pass_id: str
    cei_ref: str
    model: Literal["buffalo_l-r50-int5-v1"]
    photo_sha256: str
    face_int5: str


class FaceVerifyRequest(BaseModel):
    model: Literal["buffalo_l-r50-int5-v1"]
    pass_id: str
    wristband_uid: str
    face_record: str
    probe: str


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
    return {"ok": True, "api_version": API_VERSION}


@app.get("/api/version")
def version_info():
    return server_version_payload(face_model=face.MODEL)


# Restarting the API invalidates old cursors, including after a database restore.
SYNC_EPOCH = uuid.uuid4().hex


def scanner_changes(since: str, include_photos: bool = False):
    epoch, _, value = since.partition("-")
    with closing(get_connection()) as conn:
        conn.execute("BEGIN")
        latest = conn.execute("SELECT COALESCE(MAX(revision), 0) FROM scanner_changes").fetchone()[0]
        cursor = f"{SYNC_EPOCH}-{latest}"
        start = int(value) if epoch == SYNC_EPOCH and value.isascii() and value.isdigit() and len(value) <= 19 else -1
        full = not 0 <= start <= latest
        photo_col = ", i.thumbnail_jxl AS _thumbnail_jxl" if include_photos else ""
        photo_join = "LEFT JOIN ticket_identity i ON i.pass_id=t.pass_id" if include_photos else ""
        fields = f"""
            t.pass_id, t.ticket_code, t.cei_ref, t.full_name, t.tier, t.status, t.age_band,
            t.guardian_verified, w.wristband_uid, w.state AS band_state,
            (SELECT sealed FROM band_faces f WHERE f.pass_id=t.pass_id
             AND f.wristband_uid=w.wristband_uid) AS _sealed{photo_col}
        """
        if full:
            rows = conn.execute(f"""
                SELECT {fields} FROM tickets t LEFT JOIN wristbands w USING(pass_id) {photo_join}
            """)
        else:
            rows = conn.execute(f"""
                SELECT c.pass_id AS changed_id, {fields}
                FROM scanner_changes c LEFT JOIN tickets t ON t.pass_id=c.pass_id
                LEFT JOIN wristbands w ON w.pass_id=t.pass_id {photo_join} WHERE c.revision>?
            """, (start,))
        tickets, deleted = [], []
        key = raw_band.signing_key(conn)
        for row in rows:
            if row["pass_id"] is None:
                deleted.append(row["changed_id"])
            else:
                ticket = raw_band.profile(key, row)
                ticket.pop("changed_id", None)
                if include_photos:
                    thumb = ticket.pop("_thumbnail_jxl", None)
                    if thumb is not None:
                        ticket["thumbnail"] = base64.b64encode(identity.sync_thumbnail(thumb)).decode("ascii")
                tickets.append(ticket)
        return {"cursor": cursor, "full": full, "tickets": tickets, "deleted": deleted}


@app.get("/api/tickets")
def list_tickets(request: Request, since: str | None = None, photos: bool = False):
    if photos and request.url.scheme != "https":
        raise HTTPException(403, "Use HTTPS for photos")
    if since is not None:
        return scanner_changes(since, include_photos=photos)
    conn = get_connection()
    rows = conn.execute(
        """
        SELECT t.*, f.sealed AS _sealed, printf('%X', t.sponsor_bitmap) AS sponsor_hex,
               w.wristband_uid, w.state AS band_state, w.insta_handle, w.bio_tag,
               COALESCE(s.scan_count, 0) AS scans_today,
               (SELECT count(*) FROM scan_actions a WHERE a.pass_id=t.pass_id
                AND a.scan_date=s.scan_date AND direction='IN') AS scans_in_today,
               (SELECT count(*) FROM scan_actions a WHERE a.pass_id=t.pass_id
                AND a.scan_date=s.scan_date AND direction='OUT') AS scans_out_today,
               i.thumbnail_jxl IS NOT NULL AS has_thumbnail,
               i.face_int5 IS NOT NULL AS has_fingerprint,
               EXISTS(SELECT 1 FROM precheck_faces p WHERE p.pass_id=t.pass_id
                      AND p.model=?) AS face_prechecked,
               (SELECT state FROM face_jobs WHERE pass_id=t.pass_id) AS face_job,
               f.sealed IS NOT NULL AS face_bound
        FROM tickets t
        LEFT JOIN wristbands w ON w.pass_id = t.pass_id
        LEFT JOIN ticket_identity i ON i.pass_id = t.pass_id
        LEFT JOIN band_faces f ON f.pass_id=t.pass_id AND f.wristband_uid=w.wristband_uid
        LEFT JOIN ticket_scans s ON s.pass_id = t.pass_id AND s.scan_date = ?
        ORDER BY t.pass_id
        """, (face.MODEL, festival_day(),)
    ).fetchall()
    key = raw_band.signing_key(conn)
    conn.close()
    return [raw_band.profile(key, r) for r in rows]


def name_parts(name: str) -> list[str]:
    # MRZ transliteration, surname order and hyphenated given names can differ.
    decomposed = unicodedata.normalize("NFD", name.casefold())
    plain = "".join(c for c in decomposed if not unicodedata.combining(c))
    return sorted(plain.replace("-", " ").replace("<", " ").split())


class PortraitStatusRequest(BaseModel):
    cei_ref: str
    full_name: str = ""
    dob: str = ""


@app.post("/api/tickets/portrait-status")
def portrait_status(req: PortraitStatusRequest):
    conn = get_connection()
    try:
        found = conn.execute("""
            SELECT 1 FROM tickets t JOIN ticket_identity i USING(pass_id)
            WHERE UPPER(t.cei_ref) = ? AND i.thumbnail_jxl IS NOT NULL
        """, (req.cei_ref.strip().upper(),)).fetchone()
        # A possible unlinked portrait only suppresses DG2. It grants no ticket access.
        if not found and req.dob and req.full_name:
            parts = name_parts(req.full_name)
            candidates = conn.execute("""
                SELECT t.full_name FROM tickets t JOIN ticket_identity i USING(pass_id)
                WHERE t.status='PRECHECKED' AND t.dob=? AND COALESCE(t.cei_ref,'')=''
                  AND i.thumbnail_jxl IS NOT NULL
                  AND NOT EXISTS (SELECT 1 FROM wristbands WHERE pass_id=t.pass_id)
                  AND NOT EXISTS (SELECT 1 FROM tickets WHERE UPPER(cei_ref)=?)
            """, (req.dob, req.cei_ref.strip().upper()))
            found = parts and any(name_parts(row[0]) == parts for row in candidates)
        return {"has_thumbnail": bool(found)}
    finally:
        conn.close()


def scan_counts(conn, pass_id, day):
    counts = dict(conn.execute("""
        SELECT direction, count(*) FROM scan_actions
        WHERE pass_id=? AND scan_date=? GROUP BY direction
    """, (pass_id, day)))
    total = conn.execute("SELECT scan_count FROM ticket_scans WHERE pass_id=? AND scan_date=?",
                         (pass_id, day)).fetchone()
    return {"scans_today": total[0] if total else 0,
            "scans_in_today": counts.get("IN", 0), "scans_out_today": counts.get("OUT", 0)}


@app.post("/api/scans")
def record_scan(req: ScanAction):
    day = festival_day()
    with transaction() as conn:
        prior = conn.execute("SELECT pass_id, direction FROM scan_actions WHERE scan_id=?",
                             (str(req.scan_id),)).fetchone()
        if prior:
            if tuple(prior) != (req.pass_id, req.direction):
                raise HTTPException(409, "Receipt already used for a different action")
        else:
            ticket = conn.execute("""
                SELECT t.status, w.state FROM tickets t LEFT JOIN wristbands w USING(pass_id)
                WHERE t.pass_id=?
            """, (req.pass_id,)).fetchone()
            if not ticket:
                raise HTTPException(404, "Unknown ticket")
            if tuple(ticket) != ("CHECKED_IN", "ACTIVE"):
                raise HTTPException(409, "Scan requires an active wristband")
            scan_day = day
            if req.scanned_at is not None:
                now = int(time.time())
                if not now - 7 * 86400 <= req.scanned_at <= now + 300:
                    raise HTTPException(422, "Offline scan time outside the seven-day sync window")
                scan_day = min(day, datetime.fromtimestamp(req.scanned_at, EVENT_ZONE).date().isoformat())
            conn.execute("INSERT INTO scan_actions VALUES (?, ?, ?, ?)",
                         (str(req.scan_id), req.pass_id, scan_day, req.direction))
            conn.execute("""
                INSERT INTO ticket_scans VALUES (?, ?, 1)
                ON CONFLICT(pass_id, scan_date) DO UPDATE SET scan_count = scan_count + 1
            """, (req.pass_id, scan_day))
        return {"ticket": {"pass_id": req.pass_id, **scan_counts(conn, req.pass_id, day)}}


@app.post("/api/validate")
def validate_ticket(req: ValidateRequest):
    q = req.query.strip().upper()
    if not q:
        raise HTTPException(400, "Enter a ticket code, pass ID or CEI")
    with transaction() as conn:
        row = conn.execute(
            """
            SELECT t.*, w.wristband_uid, w.state AS band_state
            FROM tickets t
            LEFT JOIN wristbands w ON w.pass_id = t.pass_id
            WHERE UPPER(t.cei_ref) = ? OR
                (? = 0 AND (UPPER(t.pass_id) = ? OR UPPER(t.ticket_code) = ?))
            """, (q, req.document_only, q, q),
        ).fetchone()
        if not row:
            raise HTTPException(404, "Ticket, pass_id, or CEI not found")
        t = dict(row)
        t.update(scan_counts(conn, t["pass_id"], festival_day()))
        t["face_model"] = face.MODEL
        if t["status"] == "PRECHECKED":
            saved = conn.execute(
                "SELECT revision FROM precheck_faces WHERE pass_id=? AND model=?",
                (t["pass_id"], face.MODEL),
            ).fetchone()
            job = conn.execute("SELECT state FROM face_jobs WHERE pass_id=?", (t["pass_id"],)).fetchone()
            t["face_job"] = job["state"] if job else None
            t["precheck_revision"] = saved["revision"] if saved else None
    if t["status"] == "REFUNDED" or t["status"] == "BLOCKED":
        return {"allowed": False, "needs_guardian": False, "reason": f"Ticket status is {t['status']}", "ticket": t}

    if t["wristband_uid"]:
        return {"allowed": False, "needs_guardian": False, "reason": f"Already bound to wristband {t['wristband_uid']}", "ticket": t}

    if t["status"] != "PRECHECKED":
        return {"allowed": False, "needs_guardian": False, "reason": f"Ticket status is {t['status']}", "ticket": t}

    if t["age_band"] == "UNDER_15":
        return {"allowed": False, "needs_guardian": False, "reason": "Attendee is under 15", "ticket": t}

    if t["age_band"] == "MINOR_15_17" and not t["guardian_verified"]:
        return {"allowed": False, "needs_guardian": True, "reason": "Minor requires guardian verification", "ticket": t}

    return {"allowed": True, "needs_guardian": False, "reason": "Valid for wristband binding", "ticket": t}


@app.post("/api/band/raw-bind")
@app.post("/api/bind")
def bind_wristband(req: BindRequest):
    return issue_wristband(req)


def require_local_gateway(request: Request):
    if not request.client or request.client.host not in ("127.0.0.1", "::1") or "origin" in request.headers:
        raise HTTPException(403, "Use the HTTPS gate gateway.")


app.include_router(face_queue.router, dependencies=[Depends(require_local_gateway)])


@app.post("/api/tickets/precheck-face", dependencies=[Depends(require_local_gateway)])
def precheck_face(req: PrecheckFaceRequest):
    packed = face.vector(req.face_int5)
    with transaction() as conn:
        row = conn.execute("""
            SELECT i.thumbnail_jxl FROM tickets t JOIN ticket_identity i USING(pass_id)
            WHERE t.pass_id=? AND UPPER(t.cei_ref)=? AND t.status='PRECHECKED'
              AND NOT EXISTS (SELECT 1 FROM wristbands WHERE pass_id=t.pass_id)
              AND NOT EXISTS (SELECT 1 FROM precheck_faces WHERE pass_id=t.pass_id)
        """, (req.pass_id, req.cei_ref.strip().upper())).fetchone()
        if not row or not row["thumbnail_jxl"]:
            raise HTTPException(409, "Check the document, photo and precheck status.")
        preview = identity.preview_png(row["thumbnail_jxl"])
        if hashlib.sha256(preview).hexdigest() != req.photo_sha256:
            raise HTTPException(409, "Photo changed. Review it again.")
        conn.execute("UPDATE ticket_identity SET face_int5=? WHERE pass_id=?", (packed, req.pass_id))
        conn.execute("DELETE FROM face_jobs WHERE pass_id=?", (req.pass_id,))
        conn.execute("INSERT INTO precheck_faces VALUES (?, ?, ?)",
                     (req.pass_id, face.MODEL, uuid.uuid4().hex))
    return {"prechecked": True}


@app.post("/api/band/raw-face-bind", dependencies=[Depends(require_local_gateway)])
@app.post("/api/band/face-bind", dependencies=[Depends(require_local_gateway)])
def bind_face(req: FaceBindRequest):
    # A separate route prevents old servers silently binding without a template.
    if (req.face_int5 is None) == (req.precheck_revision is None):
        raise HTTPException(422, "Select one face reference.")
    if req.precheck_revision is not None:
        return issue_wristband(req, revision=req.precheck_revision)
    return issue_wristband(req, face.vector(req.face_int5))


def issue_wristband(req, packed=None, revision=None):
    with transaction() as conn:
        t = conn.execute("SELECT * FROM tickets WHERE pass_id = ?", (req.pass_id,)).fetchone()
        if not t:
            raise HTTPException(status_code=404, detail="Pass not found")
        uid = req.wristband_uid.strip().upper()
        if not uid.isascii() or not uid.isalnum() or len(uid) > 64:
            raise HTTPException(422, "Invalid physical UID.")
        if revision is not None:
            saved = conn.execute("""
                SELECT i.face_int5 FROM precheck_faces p JOIN ticket_identity i USING(pass_id)
                WHERE p.pass_id=? AND p.model=? AND p.revision=? AND i.thumbnail_jxl IS NOT NULL
            """, (req.pass_id, face.MODEL, revision)).fetchone()
            if not saved or not saved["face_int5"]:
                raise HTTPException(409, "Precheck changed. Review the ID again.")
            packed = saved["face_int5"]
        bind_band(conn, t, uid, req.device_id, req.guardian_override)
        sealed = None
        if packed is not None:
            sealed = face.enroll(conn, t["pass_id"], uid, packed)
        result = raw_band.response(raw_band.signing_key(conn), t, uid, sealed)
        if result["ndef_bytes"] > req.capacity:
            raise HTTPException(409, "Not enough space. Use a larger wristband.")
        return result


@app.post("/api/band/face-verify", dependencies=[Depends(require_local_gateway)])
def verify_face(req: FaceVerifyRequest):
    conn = get_connection()
    try:
        return face.verify(conn, req.pass_id, req.wristband_uid, req.face_record, req.probe)
    finally:
        conn.close()


@app.post("/api/band/raw-repair")
@app.post("/api/band/repair")
def repair_band(req: RepairRequest):
    # Read only. Never accept a replacement pass, tier, or age from the scanner.
    conn = get_connection()
    try:
        key = raw_band.signing_key(conn)
        row = conn.execute("""
            SELECT w.wristband_uid, w.state, t.pass_id, t.tier, t.age_band, t.status, t.sponsor_bitmap, f.sealed
            FROM wristbands w JOIN tickets t ON t.pass_id = w.pass_id
            LEFT JOIN band_faces f ON f.pass_id=t.pass_id AND f.wristband_uid=w.wristband_uid
            WHERE UPPER(w.wristband_uid) = ?
        """, (req.wristband_uid.strip().upper(),)).fetchone()
    finally:
        conn.close()
    if not row:
        raise HTTPException(404, "No binding found for this wristband.")
    if row["state"] != "ACTIVE" or row["status"] != "CHECKED_IN":
        raise HTTPException(409, f"Band {row['state']}, ticket {row['status']}. Check the dashboard.")
    return raw_band.response(key, row, row["wristband_uid"], row["sealed"])


@app.post("/api/band/clear")
def clear_band(req: ClearBandRequest):
    uid = req.wristband_uid.strip().upper()
    if not uid.isascii() or not uid.isalnum() or len(uid) > 64:
        raise HTTPException(422, "Invalid physical UID.")
    with transaction() as conn:
        band = conn.execute(
            "SELECT wristband_uid, pass_id, state FROM wristbands WHERE UPPER(wristband_uid) = ?",
            (uid,),
        ).fetchone()
        if not band:
            return {"ok": True, "cleared": False, "wristband_uid": uid, "pass_id": None}
        pass_id = band["pass_id"]
        conn.execute("DELETE FROM wristbands WHERE wristband_uid = ?", (band["wristband_uid"],))
        conn.execute(
            "UPDATE tickets SET status='PRECHECKED', checked_in_at=NULL WHERE pass_id=? AND status='CHECKED_IN'",
            (pass_id,),
        )
        record_event(
            conn,
            "BAND_CLEARED",
            pass_id,
            req.device_id,
            {"wristband_uid": band["wristband_uid"], "previous_state": band["state"]},
            band["wristband_uid"],
        )
        return {"ok": True, "cleared": True, "wristband_uid": band["wristband_uid"], "pass_id": pass_id}


@app.get("/api/band/{wristband_uid}")
def get_band_profile(wristband_uid: str):
    conn = get_connection()
    row = conn.execute(
        """
        SELECT w.*, f.sealed AS _sealed, t.full_name, t.age_band, t.tier, t.status, t.sponsor_bitmap
        FROM wristbands w
        JOIN tickets t ON t.pass_id = w.pass_id
        LEFT JOIN band_faces f ON f.pass_id=t.pass_id AND f.wristband_uid=w.wristband_uid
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
    key = raw_band.signing_key(conn)
    conn.close()

    data = raw_band.profile(key, row)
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
    require_issued: bool = False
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

    with transaction() as conn:
        code = (req.ticket_code or "").strip().upper()
        if code:
            matched = conn.execute(
                "SELECT * FROM tickets WHERE UPPER(pass_id)=? OR UPPER(ticket_code)=?",
                (code, code),
            ).fetchone()
            if matched and matched["status"] == "FRESH":
                check_identifier(conn, cei_clean)
                claimed = conn.execute("""
                    UPDATE tickets SET cei_ref=?, full_name=?, dob=?, age_band=?, tier=?,
                        guardian_verified=?, status='PRECHECKED'
                    WHERE pass_id=? AND status='FRESH' AND cei_ref IS NULL
                      AND NOT EXISTS (SELECT 1 FROM wristbands WHERE pass_id=tickets.pass_id)
                    RETURNING *
                """, (cei_clean, name_clean, dob_clean, age_band, tier_clean,
                      req.guardian_verified, matched["pass_id"])).fetchone()
                if not claimed:
                    raise HTTPException(409, "Ticket is no longer available")
                record_event(conn, "TICKET_CLAIMED", claimed["pass_id"], req.device_id,
                             {"from": "FRESH", "to": "PRECHECKED"})
                return {"ok": True, "created": False, "claimed": True, "ticket": dict(claimed)}
            if matched and matched["status"] == "PRECHECKED" and not matched["cei_ref"]:
                parts = name_parts(name_clean)
                if not parts or parts != name_parts(matched["full_name"]) or dob_clean != matched["dob"]:
                    raise HTTPException(409, "Name or birth date differs from precheck. Verify the ID and ticket at the desk.")
                check_identifier(conn, cei_clean)
                linked = conn.execute("""
                    UPDATE tickets SET cei_ref=?
                    WHERE pass_id=? AND status='PRECHECKED' AND COALESCE(cei_ref,'')=''
                      AND NOT EXISTS (SELECT 1 FROM wristbands WHERE pass_id=tickets.pass_id)
                    RETURNING *
                """, (cei_clean, matched["pass_id"])).fetchone()
                if not linked:
                    raise HTTPException(409, "Ticket is no longer available for linking.")
                record_event(conn, "DOCUMENT_LINKED", linked["pass_id"], req.device_id, {})
                return {"ok": True, "created": False, "ticket": dict(linked)}
            if matched:
                if req.require_issued and matched["status"] == "REGISTERED" and not matched["cei_ref"]:
                    raise HTTPException(409, "Ticket matched. Complete precheck at the desk before continuing.")
                if (matched["cei_ref"] or "").upper() != cei_clean:
                    raise HTTPException(409, "This ticket belongs to a different document")
                if req.require_issued and matched["status"] == "REGISTERED":
                    raise HTTPException(409, "Ticket matched. Complete precheck at the desk before continuing.")
                return {"ok": True, "created": False, "ticket": dict(matched)}
        if req.require_issued:
            raise HTTPException(404, "Ticket not issued. Scan a valid ticket QR.")
        # Return existing ticket if this CEI is already registered
        existing = conn.execute(
            """
            SELECT t.*, w.wristband_uid, w.state AS band_state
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

        ticket = create_ticket(conn, name=name_clean, dob=dob_clean, age_band=age_band,
                               tier=tier_clean, guardian=req.guardian_verified, cei=cei_clean,
                               code=code, device=req.device_id)
        return {"ok": True, "created": True, "ticket": ticket}


# Gate devices only need thumbnails. Keep dashboard operations local.
from fastapi import Depends, Request
from admin import store_thumbnail, read_artifact


def require_photo_https(request: Request):
    if request.url.scheme != "https":
        raise HTTPException(403, "Use HTTPS for photos")


@app.get("/api/tickets/{pass_id}/photo", dependencies=[Depends(require_photo_https)])
def gate_photo(pass_id: str):
    return read_artifact(pass_id, "thumbnail", preview=True)


@app.put("/api/tickets/{pass_id}/photo", dependencies=[Depends(require_photo_https)])
async def store_gate_photo(pass_id: str, request: Request):
    return await store_thumbnail(pass_id, request, create_only=True)
