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

from gate_proxy import gateway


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
            with TestClient(gate, base_url="https://gate", client=("192.168.9.3", 5500)) as outside:
                self.assertEqual(outside.get(path).status_code, 403)


if __name__ == "__main__":
    ProxyTest().verify_gate_photo()
