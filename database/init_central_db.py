import os
import sqlite3
from contextlib import closing, contextmanager
from pathlib import Path
import time
import json
from datetime import date, datetime
from zoneinfo import ZoneInfo

DB_PATH = os.environ.get("FESTIVAL_DB", str(Path(__file__).with_name("central.db")))
EVENT_ZONE = ZoneInfo("Europe/Bucharest")


def festival_day() -> str:
    return datetime.now(EVENT_ZONE).date().isoformat()

SCHEMA_SQL = """
PRAGMA journal_mode = WAL;
PRAGMA foreign_keys = ON;

CREATE TABLE IF NOT EXISTS tickets (
    pass_id           TEXT PRIMARY KEY,
    ticket_code       TEXT NOT NULL UNIQUE,
    cei_ref           TEXT UNIQUE,
    full_name         TEXT NOT NULL,
    dob               TEXT NOT NULL,
    age_band          TEXT NOT NULL CHECK (age_band IN ('ADULT_18_PLUS', 'MINOR_15_17', 'UNDER_15')),
    tier              TEXT NOT NULL DEFAULT 'GA',
    status            TEXT NOT NULL DEFAULT 'PRECHECKED',
    guardian_verified INTEGER NOT NULL DEFAULT 0 CHECK (guardian_verified IN (0, 1)),
    checked_in_at     INTEGER,
    created_at        INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS band_signing (
    id INTEGER PRIMARY KEY CHECK(id = 1),
    key_bytes BLOB NOT NULL CHECK(length(key_bytes) = 32)
);
INSERT OR IGNORE INTO band_signing VALUES (1, randomblob(32));

CREATE TABLE IF NOT EXISTS wristbands (
    wristband_uid     TEXT PRIMARY KEY,
    pass_id           TEXT NOT NULL UNIQUE REFERENCES tickets(pass_id) ON DELETE CASCADE,
    state             TEXT NOT NULL DEFAULT 'ACTIVE' CHECK (state IN ('ACTIVE', 'LOST', 'REVOKED')),
    insta_handle      TEXT,
    bio_tag           TEXT,
    payload_version   INTEGER NOT NULL DEFAULT 1,
    bound_at          INTEGER NOT NULL,
    updated_at        INTEGER NOT NULL
);

-- Keep one revision per affected pass, including tombstones for deleted tickets.
CREATE TABLE IF NOT EXISTS scanner_changes (
    revision INTEGER PRIMARY KEY AUTOINCREMENT,
    pass_id TEXT NOT NULL UNIQUE
);

CREATE TABLE IF NOT EXISTS quests (
    quest_id          TEXT PRIMARY KEY,
    title             TEXT NOT NULL,
    sponsor_name      TEXT,
    points            INTEGER NOT NULL DEFAULT 10,
    is_active         INTEGER NOT NULL DEFAULT 1 CHECK (is_active IN (0, 1))
);

CREATE TABLE IF NOT EXISTS quest_completions (
    pass_id           TEXT NOT NULL REFERENCES tickets(pass_id) ON DELETE CASCADE,
    quest_id          TEXT NOT NULL REFERENCES quests(quest_id) ON DELETE CASCADE,
    source_device     TEXT,
    completed_at      INTEGER NOT NULL,
    PRIMARY KEY (pass_id, quest_id)
);

CREATE TABLE IF NOT EXISTS events_log (
    event_id          TEXT PRIMARY KEY,
    seq               INTEGER UNIQUE,
    event_type        TEXT NOT NULL,
    pass_id           TEXT REFERENCES tickets(pass_id),
    wristband_uid     TEXT,
    device_id         TEXT NOT NULL,
    payload_json      TEXT NOT NULL,
    created_at        INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_tickets_code ON tickets(ticket_code);
CREATE INDEX IF NOT EXISTS idx_tickets_cei ON tickets(cei_ref);
CREATE INDEX IF NOT EXISTS idx_wristbands_pass ON wristbands(pass_id);
CREATE INDEX IF NOT EXISTS idx_events_seq ON events_log(seq);

CREATE TABLE IF NOT EXISTS ticket_identity (
    pass_id TEXT PRIMARY KEY REFERENCES tickets(pass_id) ON DELETE CASCADE,
    thumbnail_jxl BLOB CHECK (thumbnail_jxl IS NULL OR
        (typeof(thumbnail_jxl) = 'blob' AND length(thumbnail_jxl) BETWEEN 2 AND 1048576
         AND substr(thumbnail_jxl, 1, 2) = X'FF0A')),
    face_int5 BLOB CHECK (face_int5 IS NULL OR
        (typeof(face_int5) = 'blob' AND length(face_int5) = 320))
);

-- Only explicit pre-check-in enrollments are eligible for reuse.
CREATE TABLE IF NOT EXISTS precheck_faces (
    pass_id TEXT PRIMARY KEY REFERENCES ticket_identity(pass_id) ON DELETE CASCADE,
    model TEXT NOT NULL,
    revision TEXT NOT NULL
);

CREATE TRIGGER IF NOT EXISTS invalidate_precheck_face
AFTER UPDATE OF thumbnail_jxl, face_int5 ON ticket_identity
WHEN NEW.thumbnail_jxl IS NOT OLD.thumbnail_jxl OR NEW.face_int5 IS NOT OLD.face_int5
BEGIN
    DELETE FROM precheck_faces WHERE pass_id = OLD.pass_id;
END;

CREATE TRIGGER IF NOT EXISTS invalidate_precheck_document
AFTER UPDATE OF cei_ref ON tickets
WHEN COALESCE(OLD.cei_ref,'') != '' AND NEW.cei_ref IS NOT OLD.cei_ref
BEGIN
    DELETE FROM precheck_faces WHERE pass_id = OLD.pass_id;
END;

CREATE TABLE IF NOT EXISTS band_faces (
    pass_id TEXT PRIMARY KEY REFERENCES ticket_identity(pass_id) ON DELETE CASCADE,
    wristband_uid TEXT NOT NULL UNIQUE REFERENCES wristbands(wristband_uid) ON DELETE CASCADE,
    key_bytes BLOB NOT NULL CHECK(length(key_bytes) = 32),
    sealed BLOB NOT NULL CHECK(length(sealed) = 348)
);

CREATE TRIGGER IF NOT EXISTS invalidate_band_face
AFTER UPDATE OF face_int5 ON ticket_identity
WHEN NEW.face_int5 IS NOT OLD.face_int5
BEGIN
    DELETE FROM band_faces WHERE pass_id = OLD.pass_id;
END;

CREATE TABLE IF NOT EXISTS face_jobs (
    pass_id TEXT PRIMARY KEY REFERENCES ticket_identity(pass_id) ON DELETE CASCADE,
    state TEXT NOT NULL CHECK(state IN ('queued','processing','failed','ready')),
    lease TEXT,
    expires INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS staged_faces (
    pass_id TEXT PRIMARY KEY REFERENCES face_jobs(pass_id) ON DELETE CASCADE,
    wristband_uid TEXT NOT NULL UNIQUE REFERENCES wristbands(wristband_uid) ON DELETE CASCADE,
    key_bytes BLOB NOT NULL,
    sealed BLOB NOT NULL
);

CREATE TRIGGER IF NOT EXISTS discard_face_job
AFTER UPDATE OF thumbnail_jxl, face_int5 ON ticket_identity
WHEN NEW.thumbnail_jxl IS NOT OLD.thumbnail_jxl OR NEW.face_int5 IS NOT OLD.face_int5
BEGIN
    DELETE FROM face_jobs WHERE pass_id=OLD.pass_id;
END;

CREATE TRIGGER IF NOT EXISTS discard_document_job
AFTER UPDATE OF cei_ref ON tickets
WHEN COALESCE(OLD.cei_ref,'') != '' AND NEW.cei_ref IS NOT OLD.cei_ref
BEGIN
    DELETE FROM face_jobs WHERE pass_id=OLD.pass_id;
END;

CREATE TRIGGER IF NOT EXISTS finish_face_job
AFTER INSERT ON band_faces
BEGIN
    DELETE FROM face_jobs WHERE pass_id=NEW.pass_id;
END;

CREATE TABLE IF NOT EXISTS ticket_scans (
    pass_id TEXT NOT NULL REFERENCES tickets(pass_id) ON DELETE CASCADE,
    scan_date TEXT NOT NULL,
    scan_count INTEGER NOT NULL CHECK (scan_count >= 0),
    PRIMARY KEY (pass_id, scan_date)
);

CREATE TABLE IF NOT EXISTS scan_actions (
    scan_id TEXT PRIMARY KEY,
    pass_id TEXT NOT NULL REFERENCES tickets(pass_id) ON DELETE CASCADE,
    scan_date TEXT NOT NULL,
    direction TEXT NOT NULL CHECK(direction IN ('IN','OUT'))
);
CREATE INDEX IF NOT EXISTS scan_actions_day ON scan_actions(pass_id, scan_date, direction);

CREATE TABLE IF NOT EXISTS scan_receipts (
    scan_id TEXT PRIMARY KEY,
    pass_id TEXT NOT NULL REFERENCES tickets(pass_id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS sponsors (
    bit INTEGER PRIMARY KEY CHECK (bit BETWEEN 0 AND 62),
    name TEXT UNIQUE NOT NULL COLLATE NOCASE CHECK (length(trim(name)) > 0)
);

CREATE TABLE IF NOT EXISTS pass_sequence (
    singleton INTEGER PRIMARY KEY CHECK (singleton = 1),
    last_number INTEGER NOT NULL
);
INSERT OR IGNORE INTO pass_sequence VALUES (1, 0);
"""

def calc_age_band(dob_str: str, ref_date: date = date(2026, 7, 10)) -> str:
    y, m, d = map(int, dob_str.split("-"))
    born = date(y, m, d)
    age = ref_date.year - born.year - ((ref_date.month, ref_date.day) < (born.month, born.day))
    if age >= 18:
        return "ADULT_18_PLUS"
    if age >= 15:
        return "MINOR_15_17"
    return "UNDER_15"

def get_connection(db_path: str = DB_PATH) -> sqlite3.Connection:
    conn = sqlite3.connect(db_path, timeout=10.0)
    conn.row_factory = sqlite3.Row
    conn.execute("PRAGMA journal_mode = WAL;")
    conn.execute("PRAGMA foreign_keys = ON;")
    return conn

@contextmanager
def transaction(db_path: str = DB_PATH):
    with closing(get_connection(db_path)) as conn, conn:
        conn.execute("BEGIN IMMEDIATE")
        yield conn


def free_sponsor_bit(conn):
    used = {row[0] for row in conn.execute("SELECT bit FROM sponsors")}
    return next((bit for bit in range(63) if bit not in used), None)


def register_quest_sponsors(conn):
    names = conn.execute("""
        SELECT DISTINCT sponsor_name FROM quests
        WHERE trim(sponsor_name) <> '' ORDER BY sponsor_name
    """).fetchall()
    for (name,) in names:
        if conn.execute("SELECT 1 FROM sponsors WHERE name = ?", (name,)).fetchone():
            continue
        bit = free_sponsor_bit(conn)
        if bit is None:
            raise ValueError("All 63 sponsor bits are assigned.")
        conn.execute("INSERT INTO sponsors VALUES (?, ?)", (bit, name))


def mark_sponsor(conn, pass_id, quest_id):
    conn.execute("""
        UPDATE tickets SET sponsor_bitmap = sponsor_bitmap | COALESCE((
            SELECT 1 << s.bit FROM sponsors s JOIN quests q ON s.name = q.sponsor_name
            WHERE q.quest_id = ?
        ), 0) WHERE pass_id = ?
    """, (quest_id, pass_id))


def install_scanner_triggers(conn):
    for table, fields in (
        ("tickets", "ticket_code, cei_ref, full_name, tier, status, age_band, guardian_verified"),
        ("wristbands", "wristband_uid, state"),
        ("band_faces", "wristband_uid, sealed"),
        ("ticket_identity", "thumbnail_jxl"),
    ):
        for action in ("INSERT", "DELETE", "UPDATE"):
            event = f"UPDATE OF pass_id, {fields}" if action == "UPDATE" else action
            refs = {"INSERT": ["NEW"], "DELETE": ["OLD"], "UPDATE": ["OLD", "NEW"]}[action]
            changes = ""
            for ref in refs:
                # The outer statement's conflict policy can override INSERT OR REPLACE.
                changes += f"""
                    DELETE FROM scanner_changes WHERE pass_id={ref}.pass_id;
                    INSERT INTO scanner_changes(pass_id) VALUES ({ref}.pass_id);
                """
            conn.execute(f"""
                CREATE TRIGGER IF NOT EXISTS scanner_{table}_{action}
                AFTER {event} ON {table} BEGIN {changes} END
            """)


def migrate(db_path: str = DB_PATH):
    with closing(get_connection(db_path)) as conn, conn:
        # Replace legacy triggers that discarded prepared faces on the first ID link.
        conn.executescript("""
            BEGIN IMMEDIATE;
            DROP TRIGGER IF EXISTS invalidate_precheck_document;
            DROP TRIGGER IF EXISTS discard_document_job;
        """ + SCHEMA_SQL + "COMMIT;")
        conn.execute("BEGIN IMMEDIATE")
        columns = {row["name"] for row in conn.execute("PRAGMA table_info(tickets)")}
        install_scanner_triggers(conn)
        sync_pass_sequence(conn)
        register_quest_sponsors(conn)
        if "sponsor_bitmap" not in columns:
            conn.execute("""ALTER TABLE tickets ADD COLUMN sponsor_bitmap INTEGER
                NOT NULL DEFAULT 0 CHECK(typeof(sponsor_bitmap) = 'integer' AND sponsor_bitmap >= 0)""")
            for row in conn.execute("SELECT pass_id, quest_id FROM quest_completions"):
                mark_sponsor(conn, *row)


def sync_pass_sequence(conn):
    # Keep automatic pass IDs and ticket codes unique even after the last pass is deleted.
    conn.execute("""
        UPDATE pass_sequence SET last_number = MAX(last_number, COALESCE((
            SELECT MAX(CAST(SUBSTR(pass_id, 6) AS INTEGER))
            FROM tickets WHERE pass_id LIKE 'PASS-%'
        ), 0))
    """)


def init_and_seed(db_path: str = DB_PATH) -> None:
    migrate(db_path)
    with transaction(db_path) as conn:
        seed_original(conn)
        sync_pass_sequence(conn)


def seed_original(conn):
    now = int(time.time())

    # Pre-checked tickets ready for gate wristband binding + a few test states
    raw_tickets = [
        # (pass_id, ticket_code, cei_ref, full_name, dob, tier, status, guardian_verified, checked_in_at)
        ("PASS-0001", "BP26-PRE-0001", "CEI-880001", "Sample User 1",    "2003-04-12", "GA",        "PRECHECKED", 1, None),
        ("PASS-0002", "BP26-PRE-0002", "CEI-880002", "Sample User 2",      "2010-02-19", "GA",        "PRECHECKED", 1, None),
        ("PASS-0003", "BP26-PRE-0003", "CEI-880003", "Sample User 3",        "2010-09-25", "GA",        "PRECHECKED", 0, None),
        ("PASS-0004", "BP26-PRE-0004", "CEI-880004", "Sample User 4",       "2000-11-03", "VIP",       "PRECHECKED", 1, None),
        ("PASS-0005", "BP26-PRE-0005", "CEI-880005", "Sample User 5",        "2004-07-21", "BACKSTAGE", "PRECHECKED", 1, None),
        ("PASS-0006", "BP26-PRE-0006", "CEI-880006", "Sample User 6",        "2002-01-15", "GA",        "CHECKED_IN", 1, now - 1800),
        ("PASS-0007", "BP26-PRE-0007", "CEI-880007", "Sample User 7",       "2001-06-30", "GA",        "REFUNDED",   1, None),
    ]

    for pass_id, code, cei, name, dob, tier, status, g_ok, checked_at in raw_tickets:
        age_band = calc_age_band(dob)
        conn.execute(
            """
            INSERT OR IGNORE INTO tickets
            (pass_id, ticket_code, cei_ref, full_name, dob, age_band, tier, status, guardian_verified, checked_in_at, created_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            (pass_id, code, cei, name, dob, age_band, tier, status, g_ok, checked_at, now),
        )

    # Pre-bind PASS-0006 so teammates already have a live wristband + customization + quest example to test against
    conn.execute(
        """
        INSERT OR IGNORE INTO wristbands
        (wristband_uid, pass_id, state, insta_handle, bio_tag, payload_version, bound_at, updated_at)
        VALUES (?, ?, 'ACTIVE', ?, ?, 1, ?, ?)
        """,
        ("04A1B2C3D4", "PASS-0006", "@demo_guest", "Mainstage Squad", now - 1800, now - 1800),
    )

    # Sample quests for the festivaleer app
    quests = [
        ("Q_SUNSET_STAGE",  "Sunset Stage Check-In",    "Beach, Please!", 25, 1),
        ("Q_HYDRATION_HUB", "Hydration Station Tap",    "AquaZero",       15, 1),
        ("Q_VIP_LOUNGE",    "Booth Challenge Winner",   "Sponsor X",      50, 1),
    ]
    conn.executemany(
        """
        INSERT OR IGNORE INTO quests (quest_id, title, sponsor_name, points, is_active)
        VALUES (?, ?, ?, ?, ?)
        """,
        quests,
    )

    register_quest_sponsors(conn)
    completion = conn.execute(
        """
        INSERT OR IGNORE INTO quest_completions (pass_id, quest_id, source_device, completed_at)
        VALUES (?, ?, ?, ?)
        """,
        ("PASS-0006", "Q_SUNSET_STAGE", "SEED_SCRIPT", now - 900),
    )
    if completion.rowcount:
        mark_sponsor(conn, "PASS-0006", "Q_SUNSET_STAGE")

    # Seed initial event if log is empty
    existing_events = conn.execute("SELECT COUNT(*) AS cnt FROM events_log").fetchone()["cnt"]
    if existing_events == 0:
        conn.execute(
            """
            INSERT INTO events_log
            (event_id, seq, event_type, pass_id, wristband_uid, device_id, payload_json, created_at)
            VALUES (?, 1, 'CHECKIN_BIND', 'PASS-0006', '04A1B2C3D4', 'SEED_SCRIPT', ?, ?)
            """,
            (
                "evt-seed-0001",
                json.dumps({"pass_id": "PASS-0006", "wristband_uid": "04A1B2C3D4", "insta_handle": "@demo_guest"}),
                now - 1800,
            ),
        )

if __name__ == "__main__":
    init_and_seed()
    print(f"Initialized and seeded {DB_PATH} successfully.")
