"""Ticket and wristband operations shared by the gate and the dashboard.

Callers own the write transaction so a failed binding can roll back a new ticket.
"""
import json
import time
import uuid

from fastapi import HTTPException


def record_event(conn, kind, pass_id, device, payload, uid=None):
    conn.execute("""
        INSERT INTO events_log(event_id, seq, event_type, pass_id, wristband_uid,
                               device_id, payload_json, created_at)
        VALUES (?, (SELECT COALESCE(MAX(seq), 0) + 1 FROM events_log), ?, ?, ?, ?, ?, unixepoch())
    """, (f"evt-{uuid.uuid4()}", kind, pass_id, uid, device, json.dumps(payload)))


def identifier_owner(conn, *keys):
    # The scanner uses one lookup namespace for all three kinds of ticket key.
    params = ",".join("?" for _ in keys)
    return conn.execute(f"""
        SELECT pass_id FROM tickets WHERE upper(pass_id) IN ({params})
        OR upper(ticket_code) IN ({params}) OR upper(cei_ref) IN ({params})
    """, keys * 3).fetchone()


def check_identifier(conn, key):
    row = key and identifier_owner(conn, key)
    if row:
        raise HTTPException(409, f"{key} already belongs to {row['pass_id']}.")


def create_ticket(conn, *, name, dob, age_band, tier, guardian, cei, code, device,
                  status="PRECHECKED"):
    check_identifier(conn, code)
    check_identifier(conn, cei)
    while True:
        number = conn.execute("""
            UPDATE pass_sequence SET last_number = last_number + 1 RETURNING last_number
        """).fetchone()[0]
        pass_id = f"PASS-{number:04d}"
        ticket_code = code or f"BP26-PRE-{number:04d}"
        # A previous attendee may have provided an identifier ahead of the sequence.
        if not identifier_owner(conn, pass_id, ticket_code):
            break
    ticket = conn.execute("""
        INSERT INTO tickets(pass_id, ticket_code, cei_ref, full_name, dob, age_band,
                            tier, status, guardian_verified, created_at)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, unixepoch()) RETURNING *
    """, (pass_id, ticket_code, cei, name, dob, age_band, tier, status, guardian)).fetchone()
    record_event(conn, "TICKET_CREATED", pass_id, device,
                 dict(pass_id=pass_id, ticket_code=ticket_code, cei_ref=cei, tier=tier, status=status))
    return dict(ticket)


def verify_admission(ticket, guardian_override=False):
    if ticket["age_band"] == "UNDER_15":
        raise HTTPException(409, "Attendees under 15 cannot check in.")
    if ticket["age_band"] == "MINOR_15_17" and not (ticket["guardian_verified"] or guardian_override):
        raise HTTPException(400, "Guardian verification required for minor")


def bind_band(conn, ticket, uid, device, guardian_override=False):
    pass_id = ticket["pass_id"]
    if ticket["status"] != "PRECHECKED":
        raise HTTPException(409, "Ticket is not eligible for binding")
    verify_admission(ticket, guardian_override)
    if not uid.strip():
        raise HTTPException(422, "Enter a wristband UID.")
    if conn.execute("SELECT 1 FROM wristbands WHERE pass_id=? OR upper(wristband_uid)=upper(?)",
                    (pass_id, uid)).fetchone():
        raise HTTPException(409, "Ticket or wristband already bound")
    now = int(time.time())
    conn.execute("""
        INSERT INTO wristbands(wristband_uid, pass_id, state, payload_version, bound_at, updated_at)
        VALUES (?, ?, 'ACTIVE', 1, ?, ?)
    """, (uid, pass_id, now, now))
    conn.execute("""
        UPDATE tickets SET status='CHECKED_IN', checked_in_at=COALESCE(checked_in_at, ?),
            guardian_verified=? WHERE pass_id=?
    """, (now, guardian_override or ticket["guardian_verified"], pass_id))
    record_event(conn, "CHECKIN_BIND", pass_id, device,
                 dict(pass_id=pass_id, wristband_uid=uid, tier=ticket["tier"], age_band=ticket["age_band"]), uid)
