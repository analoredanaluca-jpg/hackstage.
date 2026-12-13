"""Run with python -m unittest -v test_management from the project directory."""
import base64
import os
import sqlite3
import tempfile
import unittest
from concurrent.futures import ThreadPoolExecutor
from contextlib import closing
from io import BytesIO
from pathlib import Path
from unittest.mock import patch

from fastapi.testclient import TestClient
from PIL import Image


class ManagementTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        tmp = tempfile.TemporaryDirectory()
        cls.addClassCleanup(tmp.cleanup)
        cls.path = str(Path(tmp.name) / "test.db")
        with patch.dict(os.environ, FESTIVAL_DB=cls.path):
            import init_central_db as db
            if db.DB_PATH != cls.path:
                raise RuntimeError("Run these tests in a fresh Python process.")
            import api
        cls.db = db
        cls.api = api
        cls.client = TestClient(api.app, base_url="http://127.0.0.1:8000",
                                client=("127.0.0.1", 50000),
                                headers={"X-Festival-Admin": "1"})
        cls.addClassCleanup(cls.client.close)

    def setUp(self):
        Path(self.path).unlink(missing_ok=True)
        self.db.init_and_seed()

    def ticket(self, key="PASS-0001"):
        return next(t for t in self.client.get("/api/tickets").json() if t["pass_id"] == key)

    def test_incremental_scanner_sync(self):
        def sync(cursor):
            result = self.client.get("/api/tickets", params={"since": cursor})
            self.assertEqual(result.status_code, 200, result.text)
            return result.json()

        initial = sync("0")
        self.assertTrue(initial["full"])
        self.assertEqual(len(initial["tickets"]), 7)
        self.assertNotIn("dob", initial["tickets"][0])
        self.assertEqual(sync(initial["cursor"])["tickets"], [])
        self.client.post("/api/validate", json={"query": "PASS-0001"})
        self.assertEqual(sync(initial["cursor"])["cursor"], initial["cursor"])
        self.assertEqual(self.client.post("/api/bind", json={
            "format": 2, "capacity": 492, "pass_id": "PASS-0001", "wristband_uid": "04DE1234"}).status_code, 200)
        bound = sync(initial["cursor"])
        self.assertEqual(len(bound["tickets"][0]["band_digest"]), 32)
        self.assertNotIn("_sealed", bound["tickets"][0])
        self.assertFalse(bound["full"])
        self.assertEqual([row["wristband_uid"] for row in bound["tickets"]], ["04DE1234"])
        with self.db.transaction() as conn:
            conn.execute("UPDATE wristbands SET state='LOST' WHERE pass_id='PASS-0001'")
            conn.execute("UPDATE tickets SET full_name='Edited' WHERE pass_id='PASS-0002'")
            conn.execute("DELETE FROM tickets WHERE pass_id='PASS-0003'")
        edits = sync(bound["cursor"])
        self.assertEqual(edits["deleted"], ["PASS-0003"])
        self.assertEqual({row["pass_id"] for row in edits["tickets"]}, {"PASS-0001", "PASS-0002"})
        self.assertTrue(any(row["band_state"] == "LOST" for row in edits["tickets"]))
        self.assertTrue(sync("0" * 32 + "-1")["full"])
        self.client.post("/admin/seed", json={"count": 1, "stage": "FRESH"})
        self.assertEqual([row["status"] for row in sync(edits["cursor"])["tickets"]], ["FRESH"])

    def test_ticket_qr(self):
        before = self.ticket()
        result = self.client.get("/admin/tickets/PASS-0001/qr.png")
        self.assertEqual(result.status_code, 200)
        self.assertEqual(result.headers["content-type"], "image/png")
        self.assertEqual(result.headers["cache-control"], "no-store")
        with Image.open(BytesIO(result.content)) as image:
            self.assertEqual(image.format, "PNG")
            image.verify()
        self.assertEqual(self.ticket(), before)
        self.assertEqual(self.client.get("/admin/tickets/missing/qr.png").status_code, 404)

    def test_dashboard_walk_up(self):
        c = self.client
        form = dict(full_name="  Alex Guest  ", dob="1999-01-02", status="REGISTERED")
        res = c.post("/admin/tickets", json=form)
        self.assertEqual(res.status_code, 201, res.text)
        t = res.json()["ticket"]
        self.assertEqual((t["full_name"], t["pass_id"], t["ticket_code"], t["cei_ref"]),
                         ("Alex Guest", "PASS-0008", "BP26-PRE-0008", None))
        route = "/admin/tickets/" + t["pass_id"]
        query = {"query": t["ticket_code"]}
        self.assertFalse(c.post("/api/validate", json=query).json()["allowed"])
        band = dict(pass_id=t["pass_id"], wristband_uid="04BBCCDD")
        self.assertEqual(c.post("/api/bind", json=dict(band, format=2, capacity=492)).status_code, 409)
        changes = dict(full_name=t["full_name"], tier="VIP", guardian_verified=False,
                       cei_ref=" doc-123 ", expected_status="REGISTERED", status="PRECHECKED")
        self.assertEqual(c.put(route, json=changes).status_code, 200)
        self.assertTrue(c.post("/api/validate", json={"query":"DOC-123"}).json()["allowed"])
        self.assertEqual(c.put(route, json=changes).status_code, 409)
        changes.update(expected_status="PRECHECKED", status="CHECKED_IN", wristband_uid="04:bb:cc:dd")
        self.assertEqual(c.put(route, json=changes).status_code, 200)
        self.assertEqual(c.put(route, json=changes).status_code, 409)
        self.assertEqual(c.get("/api/band/04BBCCDD").json()["tier"], "VIP")
        self.assertFalse(c.post("/api/validate", json=query).json()["allowed"])
        changes.update(expected_status="CHECKED_IN", status="PRECHECKED", wristband_uid="")
        self.assertEqual(c.put(route, json=changes).status_code, 409)
        self.assertEqual(self.ticket(t["pass_id"])["status"], "CHECKED_IN")
        events = c.get("/admin/events").json()
        self.assertEqual([e["event_type"] for e in events if e["pass_id"] == t["pass_id"]],
                         ["CHECKIN_BIND", "STATUS_CHANGED", "TICKET_CREATED"])

    def test_dashboard_create_at_gate(self):
        c = self.client
        form = dict(full_name="Guest", dob="2010-01-02", ticket_code=" test-qr ")
        pre = c.post("/admin/tickets", json=form).json()["ticket"]
        self.assertEqual((pre["status"], pre["ticket_code"], pre["checked_in_at"]),
                         ("PRECHECKED", "TEST-QR", None))
        self.assertTrue(c.post("/api/validate", json={"query":"test-qr"}).json()["needs_guardian"])
        self.assertEqual(c.post("/admin/tickets", json=form).status_code, 409)
        form.update(ticket_code="", status="CHECKED_IN", wristband_uid="04-a1-b2-c3")
        for overrides, expected in [
                ({}, 400), ({"guardian_verified":True, "dob":"2014-02-01"}, 409),
                ({"wristband_uid":"04a1b2c3d4", "guardian_verified":True}, 409),
                ({"wristband_uid":""}, 422), ({"wristband_uid":"wrong"}, 422),
                ({"status":"PRECHECKED"}, 422), ({"status":"BLOCKED"}, 422),
                ({"full_name":" "}, 422), ({"dob":"2999-01-01"}, 422),
                ({"cei_ref":"test-qr"}, 409), ({"ticket_code":"cei-880001"}, 409)]:
            with self.subTest(overrides=overrides):
                self.assertEqual(c.post("/admin/tickets", json=form | overrides).status_code, expected)
        self.assertEqual(len(c.get("/api/tickets").json()), 8)
        self.assertEqual(len(c.get("/admin/events").json()), 2)
        form.update(guardian_verified=True)
        self.assertEqual(c.post("/admin/tickets", json=form, headers={"X-Festival-Admin":""}).status_code, 403)
        new = c.post("/admin/tickets", json=form).json()["ticket"]
        self.assertEqual(new["pass_id"], "PASS-0009")
        self.assertIsNotNone(new["checked_in_at"])
        self.assertEqual(new["status"], "CHECKED_IN")
        t = self.ticket(new["pass_id"])
        self.assertEqual((t["wristband_uid"], t["band_state"], t["scans_today"]), ("04A1B2C3", "ACTIVE", 0))
        self.assertEqual(c.get("/api/band/04a1b2c3").json()["pass_id"], new["pass_id"])

    def test_dashboard_concurrent_binding(self):
        form = dict(full_name="Guest", dob="1999-01-01", status="CHECKED_IN", wristband_uid="04AA22BB")
        with ThreadPoolExecutor(2) as pool:
            results = list(pool.map(lambda name: self.client.post("/admin/tickets", json=form | {"full_name":name}),
                                    ["First", "Second"]))
        self.assertEqual(sorted(r.status_code for r in results), [201, 409])
        self.assertEqual(len(self.client.get("/api/tickets").json()), 8)
        self.assertEqual(len(self.client.get("/admin/events").json()), 3)

    def test_mixed_demo(self):
        c = self.client
        self.assertEqual(c.post("/admin/seed", json={"count":3, "stage":"MIXED"}).json()["added"], 3)
        self.assertEqual(c.post("/admin/seed", json={"count":3, "stage":"CHECKED_IN"}).json()["added"], 0)
        self.assertEqual(self.ticket("DEMO-0001")["status"], "REGISTERED")
        self.assertEqual(self.ticket("DEMO-0002")["status"], "PRECHECKED")
        t = self.ticket("DEMO-0003")
        self.assertEqual((t["status"], t["band_state"]), ("CHECKED_IN", "ACTIVE"))
        self.assertEqual(c.get("/api/band/"+t["wristband_uid"]).json()["pass_id"], "DEMO-0003")

    def test_scanner_keys_are_unambiguous(self):
        c = self.client
        form = dict(full_name="Guest", dob="1998-05-01", ticket_code="demo-0001", cei_ref="pass-0009")
        self.assertEqual(c.post("/admin/tickets", json=form).status_code, 201)
        self.assertEqual(c.post("/admin/seed", json={"count":1, "stage":"MIXED"}).json()["skipped"], 1)
        other = c.post("/admin/tickets", json=dict(full_name="Other", dob="1999-05-01")).json()["ticket"]
        self.assertEqual(other["pass_id"], "PASS-0010")
        for key in ("DEMO-0001", "PASS-0009"):
            result = c.post("/api/validate", json={"query":key}).json()
            self.assertEqual(result["ticket"]["pass_id"], "PASS-0008")

    def test_checkin_to_scanner(self):
        c = self.client
        form = dict(cei_ref="DEMO-ID", ticket_code="DEMO-QR", full_name="Demo Guest", dob="2000-01-02")
        ticket = c.post("/api/tickets/register", json=form).json()["ticket"]
        for query in ("DEMO-ID", "DEMO-QR", ticket["pass_id"]):
            self.assertTrue(c.post("/api/validate", json={"query": query}).json()["allowed"])
        form["ticket_code"] = ticket["pass_id"]
        self.assertFalse(c.post("/api/tickets/register", json=form).json()["created"])
        form["cei_ref"] = "OTHER"
        self.assertEqual(c.post("/api/tickets/register", json=form).status_code, 409)
        bind = dict(format=2, capacity=492, pass_id=ticket["pass_id"], wristband_uid="04AB1234")
        result = c.post("/api/bind", json=bind)
        self.assertEqual(result.status_code, 200, result.text)
        raw = base64.b64decode(result.json()["nfc_payload"])
        self.assertTrue(raw.startswith(b"HS\x02"))
        self.assertNotIn(b"04AB1234", raw)
        self.assertEqual(len(raw)+3, result.json()["ndef_bytes"])
        self.assertEqual(result.json()["band_digest"], self.ticket(ticket["pass_id"])["band_digest"])
        self.assertEqual(c.post("/api/bind", json=bind).status_code, 409)
        band = c.get("/api/band/04AB1234").json()
        self.assertEqual((band["state"], band["status"]), ("ACTIVE", "CHECKED_IN"))
        self.assertEqual(band["pass_id"], ticket["pass_id"])
        self.assertFalse(c.post("/api/validate", json={"query":"DEMO-ID"}).json()["allowed"])

    def test_repair_only_reissues_the_bound_payload(self):
        body = {"format": 2, "capacity": 492, "pass_id": "PASS-0001", "wristband_uid": "04DEADBE"}
        def repair():
            return self.client.post("/api/band/repair", json={
                "format": 2, "wristband_uid": "04deadbe", "pass_id": "PASS-0002", "tier": "VIP"})
        self.assertEqual(repair().status_code, 404)
        issued = self.client.post("/api/bind", json=body).json()
        self.assertTrue(issued["ok"])
        before = self.ticket()
        self.assertEqual(repair().json(), issued)
        self.assertEqual(repair().json(), issued)
        self.assertEqual(self.ticket(), before)
        with self.db.transaction() as conn:
            conn.execute("UPDATE wristbands SET state='LOST' WHERE pass_id='PASS-0001'")
        self.assertEqual(repair().status_code, 409)
        with self.db.transaction() as conn:
            conn.execute("UPDATE wristbands SET state='ACTIVE' WHERE pass_id='PASS-0001'")
            conn.execute("UPDATE tickets SET status='REFUNDED' WHERE pass_id='PASS-0001'")
        self.assertEqual(repair().status_code, 409)

    def test_gate_portrait(self):
        path = "/api/tickets/PASS-0001/photo"
        buf = BytesIO()
        Image.new("RGB", (20, 20), "blue").save(buf, "JPEG")
        self.assertEqual(self.client.get(path).status_code, 403)
        with TestClient(self.api.app, base_url="https://testserver") as gate:
            status = "/api/tickets/portrait-status"
            doc = {"cei_ref": "cei-880001"}
            self.assertFalse(gate.post(status, json=doc).json()["has_thumbnail"])
            def upload(_):
                return gate.put(path, content=buf.getvalue()).status_code
            with ThreadPoolExecutor(2) as pool:
                self.assertEqual(sorted(pool.map(upload, range(2))), [200, 412])
            self.assertTrue(gate.post(status, json=doc).json()["has_thumbnail"])
            self.assertFalse(gate.post(status, json={"cei_ref": "other"}).json()["has_thumbnail"])
            self.assertEqual(self.ticket()["scans_today"], 0)
            self.assertEqual(gate.get(path).headers["content-type"], "image/png")
            self.assertEqual(self.client.get("/admin/tickets/PASS-0001/thumbnail?preview=true").content,
                             gate.get(path).content)

    def test_thumbnail_sync(self):
        self.assertEqual(self.client.get("/api/tickets", params={"since": "0", "photos": "1"}).status_code, 403)
        buf = BytesIO()
        Image.new("RGB", (320, 240), "green").save(buf, "JPEG")
        with TestClient(self.api.app, base_url="https://testserver") as gate:
            initial = gate.get("/api/tickets", params={"since": "0", "photos": "1"}).json()
            self.assertTrue(all("thumbnail" not in t for t in initial["tickets"]))
            self.assertEqual(gate.put("/api/tickets/PASS-0001/photo", content=buf.getvalue()).status_code, 200)
            delta = gate.get("/api/tickets", params={"since": initial["cursor"], "photos": "1"}).json()
            self.assertFalse(delta["full"])
            self.assertEqual([t["pass_id"] for t in delta["tickets"]], ["PASS-0001"])
            raw_jpeg = base64.b64decode(delta["tickets"][0]["thumbnail"])
            with Image.open(BytesIO(raw_jpeg)) as thumb:
                self.assertEqual(thumb.format, "JPEG")
                self.assertLessEqual(max(thumb.size), 160)
            self.assertEqual(self.client.delete("/admin/tickets/PASS-0001/thumbnail").status_code, 200)
            cleared = gate.get("/api/tickets", params={"since": delta["cursor"], "photos": "1"}).json()
            self.assertEqual([t["pass_id"] for t in cleared["tickets"]], ["PASS-0001"])
            self.assertNotIn("thumbnail", cleared["tickets"][0])

    def test_existing_database_migration(self):
        with closing(sqlite3.connect(self.path)) as conn:
            conn.execute("ALTER TABLE tickets DROP COLUMN sponsor_bitmap")
            conn.execute("DROP TABLE sponsors")
        self.db.migrate()
        self.db.migrate()
        self.assertEqual(len(self.client.get("/api/tickets").json()), 7)
        self.assertEqual(self.ticket("PASS-0006")["sponsor_bitmap"], 2)
        self.assertEqual(self.ticket("PASS-0006")["wristband_uid"], "04A1B2C3D4")

    def test_raw_card_version_and_restart(self):
        uid = "04AA11BB22CC33"
        bind = {"pass_id": "PASS-0001", "wristband_uid": uid}
        post = self.client.post
        self.assertEqual(post("/api/bind", json=bind).status_code, 422)
        bind.update(format=2, capacity=39)
        self.assertEqual(post("/api/band/raw-bind", json=bind).status_code, 409)
        self.assertEqual(self.ticket()["status"], "PRECHECKED")
        bind["capacity"] = 40
        result = post("/api/band/raw-bind", json=bind).json()
        self.assertEqual(result["ndef_bytes"], 40)
        self.db.migrate()
        self.assertEqual(post("/api/band/raw-repair", json=bind).json(), result)
        self.assertNotIn("_sealed", self.ticket())
        self.assertNotIn("key_bytes", self.ticket())

    def queue_fixture(self):
        import hashlib
        from face import encode, MODEL
        from identity import pack_int5

        buf = BytesIO()
        Image.new("RGB", (22, 24), "green").save(buf, "JPEG")
        photo = "/admin/tickets/PASS-0001/thumbnail"
        self.assertEqual(self.client.put(photo, content=buf.getvalue()).status_code, 200)
        preview = self.client.get(photo + "?preview=true").content
        return dict(pass_id="PASS-0001", cei_ref="CEI-880001", consent=True,
                    photo_sha256=hashlib.sha256(preview).hexdigest(),
                    model=MODEL, face_int5=encode(pack_int5([15, -12] * 256)))

    def test_queue_and_sync_after_issuance(self):
        c = self.client
        form = self.queue_fixture()
        base = "/api/face-jobs/"
        admin = "/admin/tickets/PASS-0001/queue-face"
        self.assertEqual(c.post(admin, json={"consent": False}).status_code, 422)
        self.assertEqual(c.post(admin, json={"consent": True}).status_code, 200)
        job = c.post(base+"claim", json=form).json()
        self.assertEqual(job["pass_id"], form["pass_id"])
        self.assertEqual(c.post(base+"claim", json=form).json(), {})
        self.assertEqual(self.ticket()["face_job"], "processing")
        band = dict(wristband_uid="04ABCD", format=2)
        issued = c.post("/api/band/raw-bind", json=dict(band, pass_id=form["pass_id"], capacity=144)).json()
        result = dict(form, **job)
        self.assertEqual(c.post(base+"finish", json=dict(result, lease="old")).status_code, 409)
        self.assertTrue(c.post(base+"finish", json=result).json()["ready"])
        self.assertEqual(c.post(base+"finish", json=result).status_code, 409)
        self.assertEqual(self.ticket()["face_job"], "ready")
        self.assertTrue(c.post("/api/tickets/portrait-status", json=form).json()["has_thumbnail"])
        staged = c.post(base+"stage", json=band).json()
        self.assertEqual(staged["ndef_bytes"], 391)
        self.assertEqual(staged, c.post(base+"stage", json=band).json())
        self.assertEqual(self.ticket()["band_digest"], issued["band_digest"])
        self.assertEqual(c.post(base+"confirm", json=issued).status_code, 409)
        self.assertTrue(c.post(base+"confirm", json=staged).json()["confirmed"])
        self.assertEqual(self.ticket()["band_digest"], staged["band_digest"])
        self.assertIsNone(self.ticket()["face_job"])
        self.assertEqual(c.post("/api/band/raw-repair", json=band).json(), staged)
        self.assertEqual(c.post(base+"stage", json=band).json(), {})

    def test_sync_existing_precheck_without_reencoding(self):
        c = self.client
        form = self.queue_fixture()
        self.assertEqual(c.post("/api/tickets/precheck-face", json=form).status_code, 200)
        band = dict(wristband_uid="04ABCD", format=2)
        issued = c.post("/api/band/raw-bind", json=dict(band, pass_id=form["pass_id"], capacity=144))
        self.assertEqual(issued.status_code, 200)
        queued = c.post("/admin/tickets/PASS-0001/queue-face", json={"consent": True})
        self.assertTrue(queued.json()["ready"])
        self.assertEqual(c.post("/api/face-jobs/claim", json=form).json(), {})
        self.assertEqual(c.post("/api/face-jobs/stage", json=band).json()["ndef_bytes"], 391)

    def test_queued_face_ready_before_issuance(self):
        c = self.client
        form = self.queue_fixture()
        base = "/api/face-jobs/"
        self.assertTrue(c.post(base+"queue", json=form).json()["queued"])
        job = c.post(base+"claim", json=form).json()
        self.assertTrue(c.post(base+"finish", json=dict(form, **job)).json()["ready"])
        validated = c.post("/api/validate", json={"query": form["cei_ref"]}).json()["ticket"]
        self.assertEqual(validated["face_job"], "ready")
        self.assertNotIn("face_int5", validated)
        bind = dict(pass_id=form["pass_id"], wristband_uid="04ABCD", model=form["model"],
                    precheck_revision=validated["precheck_revision"], capacity=391, format=2)
        self.assertEqual(c.post("/api/band/raw-face-bind", json=bind).json()["ndef_bytes"], 391)
        self.assertIsNone(self.ticket()["face_job"])
        self.assertTrue(self.ticket()["face_bound"])

    def test_printed_queue_retry_and_invalidation(self):
        c = self.client
        form = self.queue_fixture()
        base = "/api/face-jobs/"
        for change in (dict(cei_ref="OTHER"), dict(photo_sha256="changed")):
            self.assertEqual(c.post(base+"queue", json=dict(form, **change)).status_code, 409)
        self.assertTrue(c.post(base+"queue", json=form).json()["queued"])
        job = c.post(base+"claim", json=form).json()
        with patch("face_queue.time.time", return_value=2**32):
            reclaimed = c.post(base+"claim", json=form).json()
        self.assertNotEqual(job["lease"], reclaimed["lease"])
        self.assertEqual(c.post(base+"finish", json=dict(form, **job)).status_code, 409)
        failure = dict(form, **reclaimed)
        failure.pop("face_int5")
        self.assertFalse(c.post(base+"finish", json=failure).json()["ready"])
        self.assertEqual(self.ticket()["face_job"], "failed")
        c.post(base+"queue", json=form)
        job = c.post(base+"claim", json=form).json()
        c.delete("/admin/tickets/PASS-0001/thumbnail")
        self.assertEqual(c.post(base+"finish", json=dict(form, **job)).status_code, 409)
        self.assertIsNone(self.ticket()["face_job"])

    def test_precheck_face(self):
        import hashlib
        from face import encode, MODEL
        from identity import pack_int5

        c = self.client
        path = "/api/tickets/precheck-face"
        photo = "/admin/tickets/PASS-0001/thumbnail"
        buf = BytesIO()
        Image.new("RGB", (20, 20), "blue").save(buf, "JPEG")
        self.assertEqual(c.put(photo, content=buf.getvalue()).status_code, 200)
        preview = c.get(photo + "?preview=true").content
        form = dict(pass_id="PASS-0001", cei_ref="CEI-880001", model=MODEL,
                    face_int5=encode(pack_int5([15, -12] * 256)),
                    photo_sha256=hashlib.sha256(preview).hexdigest())
        for wrong in (dict(cei_ref="OTHER"), dict(photo_sha256="changed")):
            self.assertEqual(c.post(path, json=dict(form, **wrong)).status_code, 409)
        self.assertEqual(c.post(path, json=form).status_code, 200)
        self.assertEqual(c.post(path, json=form).status_code, 409)
        ticket = self.ticket()
        self.assertTrue(ticket["has_thumbnail"] and ticket["face_prechecked"])
        self.assertEqual(ticket["status"], "PRECHECKED")
        self.assertIsNone(ticket["wristband_uid"])
        validated = c.post("/api/validate", json={"query": form["cei_ref"]}).json()["ticket"]
        self.assertNotIn("face_int5", validated)
        bind = dict(pass_id=form["pass_id"], wristband_uid="04ABCD", model=MODEL,
                    precheck_revision=validated["precheck_revision"], capacity=391, format=2)
        route = "/api/band/raw-face-bind"
        self.assertEqual(c.post(route, json=dict(bind, precheck_revision="stale")).status_code, 409)
        self.assertEqual(c.post(route, json=dict(bind, capacity=390)).status_code, 409)
        self.assertIsNone(self.ticket()["wristband_uid"])
        issued = c.post(route, json=bind).json()
        self.assertEqual(issued["ndef_bytes"], 391)
        self.assertEqual(self.ticket()["status"], "CHECKED_IN")
        self.assertEqual(c.post(path, json=form).status_code, 409)
        self.assertEqual(c.delete(photo).status_code, 200)
        self.assertFalse(self.ticket()["face_prechecked"])

    def test_face_band_round_trip(self):
        from face import encode, MODEL
        from identity import pack_int5
        bind = "/api/band/raw-face-bind"
        compare = "/api/band/face-verify"
        uid = "04AA11BB22CC33"
        common = dict(pass_id="PASS-0001", wristband_uid=uid, model=MODEL)
        vector = encode(pack_int5([15, -12] * 256))
        form = dict(common, face_int5=vector, format=2, capacity=391)
        c = self.client
        before = self.ticket()
        self.assertEqual(c.post(bind, json=form, headers={"Origin": "https://example.org"}).status_code, 403)
        for invalid in ("?", encode(bytes(320)), encode(bytes(319)), encode(pack_int5([-16]*512))):
            self.assertEqual(c.post(bind, json=dict(form, face_int5=invalid)).status_code, 422)
        self.assertEqual(c.post(bind, json=dict(form, capacity=390)).status_code, 409)
        self.assertEqual(self.ticket(), before)
        issued = c.post(bind, json=form).json()
        self.assertEqual(issued["ndef_bytes"], 391)
        raw = base64.b64decode(issued["nfc_payload"])
        self.assertNotIn(uid.encode(), raw)
        self.assertNotIn(bytes.fromhex(uid), raw)
        record = encode(raw[17:365])
        self.assertEqual(issued["band_digest"], c.get("/api/band/"+uid).json()["band_digest"])
        self.assertEqual(issued["band_digest"], self.ticket()["band_digest"])
        self.assertNotIn(vector, record)
        self.assertNotIn(record, c.get("/api/tickets").text)
        self.assertNotIn(vector, c.get("/admin/events").text)
        self.assertEqual(c.post(bind, json=form).status_code, 409)
        def repair():
            return c.post("/api/band/raw-repair", json=dict(common, format=2)).json()
        self.assertEqual(issued, repair())
        probe = dict(common, face_record=record, probe=vector)
        self.assertEqual(c.post(compare, json=probe).json(),
                         {"similar": True, "similarity": 1.0, "threshold": 0.45})
        orthogonal = encode(pack_int5([12, 15] * 256))
        self.assertEqual(c.post(compare, json=dict(probe, probe=orthogonal)).json(),
                         {"similar": False, "similarity": 0.0, "threshold": 0.45})
        opposite = encode(pack_int5([-15, 12] * 256))
        self.assertEqual(c.post(compare, json=dict(probe, probe=opposite)).json(),
                         {"similar": False, "similarity": -1.0, "threshold": 0.45})
        for invalid in (dict(wristband_uid="BAD"), dict(pass_id="PASS-0002"), dict(face_record=encode(bytes(348)))):
            self.assertEqual(c.post(compare, json=probe | invalid).status_code, 409)
        self.assertEqual(c.post(compare, json=dict(probe, probe="!")).status_code, 422)
        self.assertEqual(self.ticket()["scans_today"], before["scans_today"])
        with self.db.transaction() as conn:
            conn.execute("UPDATE wristbands SET state='LOST' WHERE pass_id='PASS-0001'")
        self.assertEqual(c.post(compare, json=probe).status_code, 409)
        with self.db.transaction() as conn:
            conn.execute("UPDATE wristbands SET state='ACTIVE' WHERE pass_id='PASS-0001'")
        self.assertEqual(c.delete("/admin/tickets/PASS-0001/fingerprint").status_code, 200)
        self.assertEqual(repair()["ndef_bytes"], 40)
        self.assertEqual(c.post(compare, json=probe).status_code, 409)

    def test_int5_round_trip(self):
        route = "/admin/tickets/PASS-0001/fingerprint"
        values = list(range(-16, 16)) * 16
        self.assertEqual(self.client.put(route, json={"values": values}).json(), {"stored_bytes": 320})
        for bad in [values[:-1], values+[1], [True]*512, [1.5]*512, [-17]*512, [16]*512]:
            self.assertEqual(self.client.put(route, json={"values": bad}).status_code, 422)
        self.assertEqual(self.client.get(route).json()["values"], values)
        self.assertNotIn("face_int5", self.ticket())
        self.assertEqual(self.ticket()["has_fingerprint"], 1)
        with closing(sqlite3.connect(self.path)) as conn:
            data = conn.execute("SELECT face_int5 FROM ticket_identity").fetchone()[0]
            self.assertEqual(len(data), 320)
            self.assertEqual(data[0], 16 | (1 << 5))
        self.assertEqual(self.client.delete(route).status_code, 200)
        self.assertEqual(self.client.get(route).status_code, 404)

    def test_thumbnail(self):
        route = "/admin/tickets/PASS-0001/thumbnail"
        for fmt in ("PNG", "JPEG", "WEBP", "JXL"):
            image = BytesIO()
            Image.new("RGB", (400, 800), "#00aa99").save(image, fmt)
            self.assertEqual(self.client.put(route, content=image.getvalue()).status_code, 200)
            result = self.client.get(route)
            self.assertEqual(result.headers["content-type"], "image/jxl")
            with Image.open(BytesIO(result.content)) as thumb:
                self.assertEqual((thumb.format, thumb.size), ("JXL", (128, 256)))
                thumb.load()
            self.assertTrue(self.client.get(route+"?preview=true").content.startswith(b"\x89PNG"))
        self.assertEqual(self.client.put(route, content=b"bad").status_code, 422)
        self.assertEqual(self.client.put(route, content=b"a"*8388609).status_code, 413)
        self.assertEqual(self.ticket()["has_thumbnail"], 1)
        self.assertEqual(self.client.delete(route).status_code, 200)
        self.assertEqual(self.ticket()["has_thumbnail"], 0)

    def test_explicit_scan_retry_counts_once(self):
        body = {"direction": "IN", "pass_id": "PASS-0006", "scan_id": "fba04f20-565d-4717-9e45-000000000001"}
        def scan(_):
            return self.client.post("/api/scans", json=body).json()["ticket"]["scans_today"]
        with ThreadPoolExecutor(4) as pool:
            self.assertEqual(list(pool.map(scan, range(8))), [1] * 8)
        body["pass_id"] = "PASS-0002"
        self.assertEqual(self.client.post("/api/scans", json=body).status_code, 409)
        body.update(pass_id="PASS-0006", direction="OUT")
        self.assertEqual(self.client.post("/api/scans", json=body).status_code, 409)
        body.update(scan_id="fba04f20-565d-4717-9e45-000000000002")
        self.assertEqual(scan(None), 2)
        row = self.ticket("PASS-0006")
        self.assertEqual((row["scans_in_today"], row["scans_out_today"]), (1, 1))
        body.pop("direction")
        self.assertEqual(self.client.post("/api/scans", json=body).status_code, 422)

    def test_offline_scan_replay_after_midnight(self):
        from datetime import datetime, timedelta
        yesterday = datetime.now(self.db.EVENT_ZONE) - timedelta(days=1)
        body = dict(direction="OUT", pass_id="PASS-0006", scan_id="fba04f20-565d-4717-9e45-000000000003",
                    scanned_at=int(yesterday.timestamp()))
        for _ in range(2):
            result = self.client.post("/api/scans", json=body)
            self.assertEqual(result.json()["ticket"]["scans_today"], 0)
        with closing(self.db.get_connection()) as conn:
            row = conn.execute("SELECT scan_count FROM ticket_scans WHERE pass_id=? AND scan_date=?",
                               (body["pass_id"], yesterday.date().isoformat())).fetchone()
            self.assertEqual(row[0], 1)

    def test_concurrent_confirmations_and_daily_reset(self):
        def confirm(i):
            response = self.client.post("/api/scans", json={
                "pass_id": "PASS-0006", "direction": "IN" if i % 2 else "OUT",
                "scan_id": f"fba04f20-565d-4717-9e45-{i:012d}"
            })
            return response.json()["ticket"]["scans_today"]

        with patch.object(self.api, "festival_day", return_value="2026-07-10"):
            with ThreadPoolExecutor(5) as pool:
                self.assertEqual(sorted(pool.map(confirm, range(12))), list(range(1, 13)))
            row = self.ticket("PASS-0006")
            self.assertEqual((row["scans_in_today"], row["scans_out_today"]), (6, 6))
        with patch.object(self.api, "festival_day", return_value="2026-07-11"):
            self.assertEqual(confirm(1), 0)
            self.assertEqual(confirm(13), 1)
            row = self.ticket("PASS-0006")
            self.assertEqual((row["scans_in_today"], row["scans_out_today"]), (1, 0))

    def test_lookups_never_count(self):
        self.assertEqual(self.client.post("/api/validate", json={"query": "missing"}).status_code, 404)
        self.assertEqual(self.client.get("/api/band/04A1B2C3D4").status_code, 200)
        for query in ("PASS-0006", "CEI-880001", "BP26-PRE-0001", "PASS-0007"):
            for _ in range(2):
                ticket = self.client.post("/api/validate", json={
                    "query": query, "scan_id": "fba04f20-565d-4717-9e45-000000000001"
                }).json()["ticket"]
                self.assertEqual(ticket["scans_today"], 0)
        self.assertEqual(self.client.post("/api/scans", json={
            "pass_id": "PASS-0007", "direction": "IN",
            "scan_id": "fba04f20-565d-4717-9e45-000000000001"
        }).status_code, 409)
        with closing(self.db.get_connection()) as conn:
            self.assertEqual(conn.execute("SELECT count(*) FROM scan_actions").fetchone()[0], 0)

    def test_sponsors(self):
        new = self.client.post("/admin/sponsors", json={"name":"Test"}).json()
        route = f"/admin/tickets/PASS-0001/sponsors/{new['bit']}"
        self.assertEqual(self.client.put(route, json={"visited": True}).status_code, 200)
        quest = {"pass_id": "PASS-0001", "quest_id": "Q_HYDRATION_HUB"}
        self.client.post("/api/quests/complete", json=quest)
        self.assertEqual(self.ticket()["sponsor_bitmap"], 9)
        self.client.put(route, json={"visited": False})
        self.assertEqual(self.ticket()["sponsor_bitmap"], 1)
        self.assertEqual(self.ticket("PASS-0002")["sponsor_bitmap"], 0)

    def test_first_document_link_preserves_prechecked_ticket(self):
        c = self.client
        original = dict(full_name="Șerban Ana-Maria", dob="2000-02-01", tier="VIP",
                        guardian_verified=False, status="PRECHECKED")
        ticket = c.post("/admin/tickets", json=original).json()["ticket"]
        pid = ticket["pass_id"]
        buf = BytesIO()
        Image.new("RGB", (22, 24), "green").save(buf, "JPEG")
        photo = f"/admin/tickets/{pid}/thumbnail"
        self.assertEqual(c.put(photo, content=buf.getvalue()).status_code, 200)
        before = c.get(photo).content
        c.post(f"/admin/tickets/{pid}/queue-face", json={"consent": True})
        data = dict(require_issued=True, ticket_code=ticket["ticket_code"], cei_ref="NEW-DOC",
                    full_name="ANA MARIA SERBAN", dob=original["dob"], tier="GA", guardian_verified=True)
        status = "/api/tickets/portrait-status"
        register = "/api/tickets/register"
        self.assertTrue(c.post(status, json=data).json()["has_thumbnail"])
        self.assertFalse(c.post(status, json=dict(data, dob="2001-02-01")).json()["has_thumbnail"])
        self.assertEqual(c.post("/api/validate", json={"query":"NEW-DOC"}).status_code, 404)
        for changes in (dict(full_name="ANA SERBAN"), dict(dob="2001-02-01"), dict(cei_ref="CEI-880001")):
            self.assertEqual(c.post(register, json=dict(data, **changes)).status_code, 409)
        self.assertIsNone(self.ticket(pid)["cei_ref"])
        for _ in range(2):
            linked = c.post(register, json=data)
            self.assertEqual(linked.status_code, 200, linked.text)
            self.assertEqual(linked.json()["ticket"]["pass_id"], pid)
        updated = self.ticket(pid)
        self.assertEqual(updated["cei_ref"], "NEW-DOC")
        for field in original:
            self.assertEqual(updated[field], ticket[field])
        self.assertEqual(updated["face_job"], "queued")
        self.assertEqual(c.get(photo).content, before)
        self.assertTrue(c.post(status, json={"cei_ref":"NEW-DOC"}).json()["has_thumbnail"])
        self.assertTrue(c.post("/api/validate", json={"query":"NEW-DOC","document_only":True}).json()["allowed"])
        self.assertEqual(c.post(register, json=dict(data, cei_ref="OTHER")).status_code, 409)

    def test_document_first_registration(self):
        def lookup(query):
            return self.client.post("/api/validate", json={"query": query, "document_only": True})
        self.assertTrue(lookup("cei-880001").json()["allowed"])
        for key in ("PASS-0001", "BP26-PRE-0001", "NEW-DOC"):
            self.assertEqual(lookup(key).status_code, 404)
        for key in ("CEI-880006", "CEI-880007"):
            self.assertFalse(lookup(key).json()["allowed"])
        self.assertTrue(lookup("CEI-880003").json()["needs_guardian"])
        data = dict(require_issued=True, cei_ref="NEW-DOC", full_name="Test Guest", dob="2000-02-01")
        for code in ("", "NO-SUCH-TICKET", "BP26-PRE-0001"):
            r = self.client.post("/api/tickets/register", json=dict(data, ticket_code=code))
            self.assertIn(r.status_code, (404, 409))
        self.assertEqual(lookup("NEW-DOC").status_code, 404)
        self.client.post("/admin/seed", json={"stage": "FRESH", "count": 1})
        fresh = next(t for t in self.client.get("/api/tickets").json() if t["status"] == "FRESH")
        data["ticket_code"] = fresh["ticket_code"]
        self.assertTrue(self.client.post("/api/tickets/register", json=data).json()["claimed"])
        self.assertTrue(lookup("NEW-DOC").json()["allowed"])

    def test_fresh_entry(self):
        c = self.client
        for _ in range(2):
            self.assertEqual(c.post("/admin/seed", json={"count": 1, "stage": "FRESH"}).json()["added"], 1)
        fresh = [t for t in c.get("/api/tickets").json() if t["status"] == "FRESH"]
        self.assertEqual(len(fresh), 2)
        t, other = fresh
        self.assertFalse(t["cei_ref"] or t["has_thumbnail"] or t["has_fingerprint"] or t["scans_today"])
        path = "/admin/tickets/" + t["pass_id"]
        self.assertEqual(c.get(path + "/qr.png").status_code, 200)
        self.assertFalse(c.post("/api/validate", json={"query": t["ticket_code"]}).json()["allowed"])
        def register(code, doc):
            return c.post("/api/tickets/register", json=dict(ticket_code=code, cei_ref=doc,
                          full_name="Fresh Guest", dob="2000-01-01", tier="VIP"))
        self.assertEqual(register(t["ticket_code"], "CEI-880001").status_code, 409)
        result = register(t["ticket_code"], "NEW-01")
        self.assertEqual(result.status_code, 200, result.text)
        self.assertTrue(result.json()["claimed"])
        self.assertEqual(result.json()["ticket"]["pass_id"], t["pass_id"])
        self.assertTrue(c.post("/api/validate", json={"query": t["pass_id"]}).json()["allowed"])
        self.assertTrue(register(t["ticket_code"], "NEW-01").json()["ok"])
        self.assertEqual(register(t["ticket_code"], "NEW-02").status_code, 409)
        self.assertEqual(c.delete(path + "?fresh_only=true").status_code, 409)
        self.assertEqual(register(other["pass_id"], "NEW-01").status_code, 409)
        self.assertEqual(self.ticket(other["pass_id"])["status"], "FRESH")

    def test_seed_and_edit(self):
        c = self.client
        self.assertEqual(c.get("/").status_code, 200)
        self.assertEqual(c.get("/assets/dashboard.js").status_code, 200)
        self.assertEqual(c.post("/admin/seed", json={"count": 3}).json()["added"], 3)
        data = {"full_name":"Updated", "tier":"GA", "status":"BLOCKED", "guardian_verified": False}
        self.assertEqual(c.put("/admin/tickets/DEMO-0001", json=data,
                               headers={"Origin":"http://127.0.0.1:8000"}).status_code, 200)
        self.assertEqual(c.post("/admin/seed", json={"count": 3}).json()["skipped"], 3)
        demo = self.ticket("DEMO-0001")
        self.assertEqual(demo["full_name"], "Updated")
        self.assertTrue(demo["has_thumbnail"] and demo["has_fingerprint"])
        created = c.post("/api/tickets/register", json={"cei_ref":"abc","full_name":"New","dob":"2002-02-02"})
        self.assertEqual(created.json()["ticket"]["pass_id"], "PASS-0008")
        self.assertEqual(self.ticket("PASS-0008")["sponsor_bitmap"], 0)

    def test_remove_user(self):
        c = self.client
        route = "/admin/tickets/PASS-0006"
        c.post("/api/validate", json={"query":"PASS-0006"})
        c.put(route+"/fingerprint", json={"values":[0]*512})
        other = self.ticket()
        self.assertEqual(c.delete(route, headers={"Origin":"https://example.net"}).status_code, 403)
        self.assertEqual(c.delete(route+"?expected_created_at=0").status_code, 409)
        created = self.ticket("PASS-0006")["created_at"]
        self.assertEqual(c.delete(route+f"?expected_created_at={created}").status_code, 200)
        self.assertEqual(c.delete(route).status_code, 404)
        self.assertEqual(c.post("/api/validate", json={"query":"PASS-0006"}).status_code, 404)
        self.assertEqual(self.ticket(), other)
        with closing(sqlite3.connect(self.path)) as conn:
            for table in ("tickets","wristbands","quest_completions","ticket_identity","ticket_scans"):
                self.assertIsNone(conn.execute(f"SELECT 1 FROM {table} WHERE pass_id='PASS-0006'").fetchone())
            self.assertEqual(conn.execute("SELECT seq, pass_id, wristband_uid, payload_json FROM events_log").fetchall(),
                             [(1, None, None, "{}")])
            self.assertEqual(conn.execute("PRAGMA foreign_key_check").fetchall(), [])

    def test_pass_number_is_not_recycled(self):
        c = self.client
        self.assertEqual(c.delete("/admin/tickets/PASS-0007").status_code, 200)
        self.db.migrate()
        result = c.post("/api/tickets/register", json={"cei_ref":"abc","full_name":"New","dob":"2002-02-02"})
        self.assertEqual(result.json()["ticket"]["pass_id"], "PASS-0008")

    def test_remove_sponsor(self):
        c = self.client
        route = "/admin/sponsors/1"
        c.put("/admin/tickets/PASS-0006/sponsors/2", json={"visited": True})
        c.put("/admin/tickets/PASS-0001/sponsors/1", json={"visited": True})
        self.assertEqual(c.delete(route, headers={"X-Festival-Admin":""}).status_code, 403)
        self.assertEqual(c.delete(route, params={"expected_name":"Beach, Please!"}).status_code, 200)
        self.assertEqual(c.delete(route).status_code, 404)
        self.db.migrate()
        c.post("/admin/seed", json={"count":1})
        self.assertEqual([s["bit"] for s in c.get("/admin/sponsors").json()], [0,2])
        self.assertEqual(self.ticket("PASS-0006")["sponsor_bitmap"], 4)
        self.assertEqual(self.ticket()["sponsor_bitmap"], 0)
        with closing(sqlite3.connect(self.path)) as conn:
            self.assertEqual(conn.execute("SELECT sponsor_name FROM quests WHERE quest_id='Q_SUNSET_STAGE'").fetchone(), (None,))
            self.assertEqual(conn.execute("SELECT COUNT(*) FROM quest_completions").fetchone(), (1,))
        self.assertEqual(c.post("/admin/sponsors", json={"name":"New sponsor"}).json()["bit"], 1)
        self.assertEqual(c.delete(route, params={"expected_name":"Beach, Please!"}).status_code, 409)
        self.assertEqual(c.put("/admin/tickets/PASS-0001/sponsors/1",
                              json={"visited":True,"expected_name":"Beach, Please!"}).status_code, 409)
        self.assertEqual(self.ticket()["sponsor_bitmap"], 0)

    def test_private_routes(self):
        self.assertEqual(self.client.get("/admin/sponsors", headers={"Origin": "https://example.net"}).status_code, 403)
        self.assertEqual(self.client.get("/admin/sponsors", headers={"X-Festival-Admin":""}).status_code, 403)
        self.assertEqual(self.client.get("/admin/sponsors", headers={"Host":"example.net"}).status_code, 403)

    def test_version_handler(self):
        health = self.client.get("/health")
        self.assertEqual(health.status_code, 200)
        self.assertEqual(health.json(), {"ok": True, "api_version": self.api.API_VERSION})

        version = self.client.get("/api/version")
        self.assertEqual(version.status_code, 200)
        body = version.json()
        self.assertTrue(body["ok"])
        self.assertEqual(body["service"], "hackstage-api")
        self.assertEqual(body["api_version"], self.api.API_VERSION)
        self.assertEqual(body["raw_format"], 2)
        self.assertFalse(body["via_gateway"])
        self.assertIn("raw-v2", body["capabilities"])
        self.assertIn("directional-scans", body["capabilities"])
        self.assertIn("printed-portraits", body["capabilities"])

    def test_dashboard_reset_checkin(self):
        c = self.client
        form = self.queue_fixture()
        pid = form["pass_id"]
        path = f"/admin/tickets/{pid}/reset-checkin"
        uid = "04AA11BB"
        bind = dict(form, wristband_uid=uid, format=2, capacity=492)
        self.assertEqual(c.post("/api/band/raw-face-bind", json=bind).status_code, 200)
        scan = dict(pass_id=pid, direction="IN", scan_id="fba04f20-565d-4717-9e45-000000000001")
        self.assertEqual(c.post("/api/scans", json=scan).status_code, 200)
        before = self.ticket(pid)
        reset = dict(expected_wristband_uid=uid, expected_checked_in_at=before["checked_in_at"])
        self.assertEqual(c.post(path, json=reset, headers={"X-Festival-Admin":"0"}).status_code, 403)
        for stale in (dict(expected_wristband_uid="OTHER"), dict(expected_checked_in_at=0)):
            self.assertEqual(c.post(path, json=dict(reset, **stale)).status_code, 409)
        self.assertEqual(self.ticket(pid), before)
        self.assertEqual(c.post(path, json=reset).status_code, 200)
        self.assertEqual(c.post(path, json=reset).status_code, 409)
        after = self.ticket(pid)
        self.assertEqual(after["status"], "PRECHECKED")
        self.assertIsNone(after["checked_in_at"])
        self.assertIsNone(after["wristband_uid"])
        self.assertFalse(after["face_bound"])
        self.assertTrue(after["has_thumbnail"] and after["has_fingerprint"])
        self.assertEqual(after["scans_today"], 1)
        self.assertEqual(after["cei_ref"], before["cei_ref"])
        self.assertEqual(c.get("/api/band/"+uid).status_code, 404)
        self.assertEqual(c.get("/admin/events").json()[0]["event_type"], "CHECKIN_RESET")
        self.assertEqual(c.post("/api/band/raw-face-bind", json=bind).status_code, 200)

    def test_clear_band_allows_reencoding_new_pass(self):
        c = self.client
        uid = "04A1B2C3D4"
        self.assertEqual(c.get(f"/api/band/{uid}").json()["pass_id"], "PASS-0006")
        # Clearing releases the bound wristband and reverts PASS-0006 to PRECHECKED.
        cleared = c.post("/api/band/clear", json={"wristband_uid": uid})
        self.assertEqual(cleared.status_code, 200, cleared.text)
        self.assertEqual(cleared.json(), {"ok": True, "cleared": True, "wristband_uid": uid, "pass_id": "PASS-0006"})
        self.assertEqual(c.get(f"/api/band/{uid}").status_code, 404)
        self.assertEqual(self.ticket("PASS-0006")["status"], "PRECHECKED")
        # Clearing an unbound UID is a safe no-op.
        again = c.post("/api/band/clear", json={"wristband_uid": uid})
        self.assertEqual(again.status_code, 200)
        self.assertFalse(again.json()["cleared"])
        # The same physical wristband can now be bound to a different pass ID.
        rebound = c.post("/api/band/raw-bind", json={
            "format": 2, "capacity": 492, "pass_id": "PASS-0001", "wristband_uid": uid,
        })
        self.assertEqual(rebound.status_code, 200, rebound.text)
        self.assertEqual(c.get(f"/api/band/{uid}").json()["pass_id"], "PASS-0001")
