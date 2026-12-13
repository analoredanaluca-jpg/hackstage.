"""Create repeatable, synthetic demo passes without editing existing passes."""
import argparse
import random
import secrets
import time

from PIL import Image, ImageDraw

from admission import bind_band, create_ticket, identifier_owner
from identity import encode_thumbnail, pack_int5
from init_central_db import DB_PATH, calc_age_band, festival_day, migrate, transaction

NAMES = ["Alex Marin", "Daria Pop", "Matei Stoica", "Ana Radu", "Ioana Ene", "David Stan"]
COLORS = ["#845aba", "#007667", "#295ab1", "#af4d30", "#953957", "#44546d"]


def demo_avatar(index):
    image = Image.new("RGB", (96, 112), COLORS[index % len(COLORS)])
    draw = ImageDraw.Draw(image)
    draw.ellipse((30, 18, 66, 54), fill="white")
    draw.ellipse((11, 62, 85, 136), fill="white")
    return encode_thumbnail(image)


def seed_demo(count=10, db_path=DB_PATH, *, stage="PRECHECKED"):
    if not 1 <= count <= 500:
        raise ValueError("Choose between 1 and 500 tickets.")
    if stage == "FRESH":
        with transaction(db_path) as conn:
            for _ in range(count):
                # Empty DOB and conservative age band until registration supplies an identity.
                create_ticket(conn, name="Unassigned", dob="", age_band="UNDER_15",
                              tier="GA", guardian=False, cei=None, status="FRESH",
                              code="BP26-NEW-" + secrets.token_hex(8).upper(), device="SEED_SCRIPT")
        return {"added": count, "skipped": 0}
    avatars = [demo_avatar(i) for i in range(min(count, len(COLORS)))]
    day = festival_day()
    added = 0
    with transaction(db_path) as conn:
        # Only bootstrap sponsors on a blank database. Respect removals in a live festival.
        if not conn.execute("SELECT 1 FROM sponsors UNION ALL SELECT 1 FROM quests LIMIT 1").fetchone():
            conn.executemany("INSERT INTO sponsors VALUES (?, ?)",
                             enumerate(("Beach, Please!", "AquaZero", "Sponsor X")))
        bits = [r[0] for r in conn.execute("SELECT bit FROM sponsors ORDER BY bit LIMIT 3")]
        for i in range(count):
            key = f"DEMO-{i+1:04d}"
            code, cei = f"BP26-{key}", f"CEI-{key}"
            if identifier_owner(conn, key, code, cei):
                continue
            status = ("REGISTERED", "PRECHECKED", "CHECKED_IN")[i % 3] if stage == "MIXED" else stage
            uid = f"04DE00{i+1:08X}"
            if status == "CHECKED_IN" and conn.execute(
                    "SELECT 1 FROM wristbands WHERE upper(wristband_uid)=?", (uid,)).fetchone():
                continue
            dob = f"{1990+i%15}-03-18"
            visits = sum(1 << bit for bit in bits[:(i+1) % 4])
            scans = (i+1) % 5
            if status == "REGISTERED" or (stage == "MIXED" and status == "PRECHECKED"):
                visits = scans = 0
            ticket = conn.execute("""
                INSERT INTO tickets(pass_id, ticket_code, cei_ref, full_name, dob, age_band,
                    tier, created_at, sponsor_bitmap, status)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING *
            """, (key, code, cei, NAMES[i % len(NAMES)], dob,
                  calc_age_band(dob), ("GA", "VIP", "GA", "BACKSTAGE")[i % 4],
                  int(time.time()), visits,
                  "REGISTERED" if status == "REGISTERED" else "PRECHECKED")).fetchone()
            if status == "CHECKED_IN":
                bind_band(conn, ticket, uid, "SEED_SCRIPT")
            rng = random.Random(key)
            fingerprint = pack_int5([rng.randrange(-16, 16) for _ in range(512)])
            conn.execute("INSERT INTO ticket_identity VALUES (?, ?, ?)",
                         (key, avatars[i % len(avatars)], fingerprint))
            conn.execute("INSERT INTO ticket_scans VALUES (?, ?, ?)", (key, day, scans))
            added += 1
    return {"added": added, "skipped": count - added}


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--count", type=int, default=10, choices=range(1, 501), metavar="1-500")
    args = parser.parse_args()
    migrate()
    print(seed_demo(args.count))
