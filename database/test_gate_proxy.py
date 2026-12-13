"""Run in a separate process to isolate the FastAPI database configuration."""
from io import BytesIO
from pathlib import Path
import ipaddress
import os
import tempfile
import subprocess
import sys
import unittest
from unittest.mock import patch

from fastapi.testclient import TestClient
from PIL import Image
import httpx

import gate_proxy
from gate_proxy import gateway
from version import API_VERSION, GATEWAY_VERSION


class ProxyTest(unittest.TestCase):
    def test_gate_photo(self):
        # The API captures FESTIVAL_DB at import time. Isolate it from other suites.
        subprocess.run([sys.executable, "-B", str(Path(__file__).resolve())], check=True)

    def verify_gate_photo(self):
        with tempfile.TemporaryDirectory() as folder, patch.dict(
            os.environ, FESTIVAL_DB=str(Path(folder) / "fixture.db")
        ):
            import init_central_db as db
            self.assertEqual(db.DB_PATH, os.environ["FESTIVAL_DB"])
            db.init_and_seed()
            from api import app as api_app
            gate = gateway(ipaddress.ip_network("192.168.1.0/24"))
            path = "/api/tickets/PASS-0001/photo"
            with TestClient(gate, base_url="https://gate", client=("192.168.1.3", 5500)) as client:
                self.assertEqual(client.get("/admin/tickets").status_code, 403)
                self.assertEqual(client.get(path).status_code, 404)
                data = BytesIO()
                Image.new("RGB", (400, 500), "purple").save(data, "JPEG")
                self.assertEqual(client.put(path, content=data.getvalue()).status_code, 200)
                self.assertEqual(client.put(path, content=data.getvalue(),
                                            headers={"If-None-Match": "*"}).status_code, 412)
                response = client.get(path)
                self.assertEqual(response.status_code, 200)
                self.assertEqual(response.headers["cache-control"], "no-store")
                self.assertEqual(Image.open(BytesIO(response.content)).size, (205, 256))
                self.assertEqual(client.delete(path).status_code, 405)

                real_async_client = httpx.AsyncClient
                with patch.object(
                    gate_proxy.httpx,
                    "AsyncClient",
                    side_effect=lambda **kw: real_async_client(
                        transport=httpx.ASGITransport(app=api_app),
                        trust_env=False,
                    ),
                ):
                    import hashlib
                    from face import MODEL
                    queued = client.post("/api/face-jobs/queue", json={
                        "pass_id": "PASS-0001", "cei_ref": "CEI-880001", "consent": True,
                        "photo_sha256": hashlib.sha256(response.content).hexdigest(),
                    })
                    self.assertEqual(queued.status_code, 200, queued.text)
                    claim = client.post("/api/face-jobs/claim", json={"model": MODEL})
                    self.assertEqual(claim.json()["pass_id"], "PASS-0001")
                    self.assertEqual(client.post("http://gate/api/face-jobs/claim",
                                                 json={"model": MODEL}).status_code, 403)
                    ver = client.get("/api/version")
                    cleared = client.post("/api/band/clear", json={"wristband_uid": "04A1B2C3D4"})
                self.assertEqual(ver.status_code, 200)
                self.assertEqual(ver.headers["x-gate-proxy-version"], GATEWAY_VERSION)
                payload = ver.json()
                self.assertEqual(payload["api_version"], API_VERSION)
                self.assertEqual(payload["gateway_version"], GATEWAY_VERSION)
                self.assertTrue(payload["via_gateway"])
                self.assertEqual(cleared.status_code, 200)
                self.assertTrue(cleared.json()["cleared"])
            with TestClient(gate, base_url="https://gate", client=("192.168.9.3", 5500)) as outside:
                self.assertEqual(outside.get(path).status_code, 403)
                self.assertEqual(outside.get("/api/version").status_code, 403)
                self.assertEqual(outside.post("/api/band/clear", json={"wristband_uid": "04A1B2C3D4"}).status_code, 403)


if __name__ == "__main__":
    ProxyTest().verify_gate_photo()
