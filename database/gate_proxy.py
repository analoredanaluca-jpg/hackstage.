"""HTTPS front door for the Android gate. Use the same SQLite file as api.py."""
import argparse
import ipaddress
import json
import os
from pathlib import Path
import re
import subprocess

import httpx
import uvicorn
from fastapi import FastAPI, HTTPException, Request, Response

from version import GATEWAY_VERSION

LOCAL = Path(__file__).resolve().parent / ".proxy"
UPSTREAM = "http://127.0.0.1:8000"
PHOTO = re.compile(r"/api/tickets/[a-zA-Z0-9._-]{1,128}/photo")


def prepare(ip, hostname=None):
    LOCAL.mkdir(mode=0o700, exist_ok=True)
    host = hostname or ip
    cert = LOCAL / f"{host}.pem"
    private = LOCAL / f"{host}.key"
    if private.exists() != cert.exists():
        raise ValueError("Restore the missing certificate or private key before starting the gate")
    if not cert.exists():
        san = f"DNS:{hostname}" if hostname else f"IP:{ip}"
        subprocess.run([
            "openssl", "req", "-newkey", "ec", "-pkeyopt", "ec_paramgen_curve:prime256v1",
            "-nodes", "-x509", "-days", "90", "-subj", f"/CN={host}",
            "-addext", f"subjectAltName={san}", "-addext", "extendedKeyUsage=serverAuth",
            "-addext", "basicConstraints=critical,CA:FALSE", "-keyout", str(private),
            "-out", str(cert)
        ], check=True)
    configure_android(host, cert)
    return cert, private


def configure_android(host, cert):
    android = LOCAL / "android"
    for folder in ("raw", "xml"):
        (android / "res" / folder).mkdir(parents=True, exist_ok=True)
    (android / "res/raw/gate_server.pem").write_bytes(cert.read_bytes())
    (android / "res/xml/gate_network.xml").write_text(f"""<network-security-config>
    <base-config cleartextTrafficPermitted="true" />
    <domain-config>
        <domain includeSubdomains="false">{host}</domain>
        <trust-anchors><certificates src="@raw/gate_server" /></trust-anchors>
    </domain-config>
</network-security-config>
""")
    (android / "AndroidManifest.xml").write_text("""<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <application android:usesCleartextTraffic="true" android:networkSecurityConfig="@xml/gate_network" />
</manifest>
""")


def gateway(network):
    from api import app as photo_app

    gate = FastAPI(docs_url=None, redoc_url=None, openapi_url=None)

    @gate.api_route("/{path:path}", methods=["GET", "POST", "PUT"])
    async def proxy(request: Request, path: str):
        if ipaddress.ip_address(request.client.host) not in network or "origin" in request.headers:
            raise HTTPException(403)
        path = "/" + path
        method = request.method
        photo = method in ("GET", "PUT") and PHOTO.fullmatch(path)
        read = method == "GET" and (path in ("/health", "/api/version", "/api/tickets") or
                                    re.fullmatch(r"/api/band/[a-zA-Z0-9]{1,64}", path))
        write = method == "POST" and path in ("/api/validate", "/api/scans", "/api/bind", "/api/tickets/register",
                                               "/api/tickets/portrait-status", "/api/band/repair",
                                               "/api/band/raw-bind", "/api/band/raw-repair", "/api/band/clear")
        face = method == "POST" and path in ("/api/tickets/precheck-face", "/api/band/raw-face-bind", "/api/band/face-bind", "/api/band/face-verify")
        face = face or (method == "POST" and path in (
            "/api/face-jobs/queue", "/api/face-jobs/claim", "/api/face-jobs/finish",
            "/api/face-jobs/stage", "/api/face-jobs/confirm",
        ))
        if not (photo or read or write or (face and request.url.scheme == "https")):
            raise HTTPException(403)
        body = bytearray()
        limit = 2 * 1024 * 1024 if photo else 16384
        async for part in request.stream():
            if len(body) + len(part) > limit:
                raise HTTPException(413)
            body.extend(part)
        headers = {"Content-Type": request.headers.get("content-type", "application/json")}
        photos = path == "/api/tickets" and request.query_params.get("photos") == "1"
        if photos and request.url.scheme != "https":
            raise HTTPException(403)
        if path == "/api/tickets" and "since" in request.query_params:
            cursor = request.query_params["since"]
            if not re.fullmatch(r"0|[a-f0-9]{32}-[0-9]{1,19}", cursor):
                raise HTTPException(400, "Invalid sync cursor")
            path += "?since=" + cursor + ("&photos=1" if photos else "")
        transport = None
        target = UPSTREAM
        if photo or photos:
            # Keep the actual TLS scheme and expose only the gate's thumbnail handlers.
            transport = httpx.ASGITransport(app=photo_app)
            target = request.url.scheme + "://gate"
        try:
            async with httpx.AsyncClient(transport=transport, trust_env=False) as client:
                result = await client.request(method, target + path, headers=headers, content=bytes(body))
        except httpx.HTTPError:
            raise HTTPException(502, "Gate backend unavailable")
        content = result.content
        media_type = result.headers.get("content-type")
        if path == "/api/version" and result.status_code == 200:
            try:
                data = json.loads(content)
            except ValueError:
                raise HTTPException(502, "Invalid version payload from gate backend")
            if not isinstance(data, dict):
                raise HTTPException(502, "Invalid version payload from gate backend")
            data["via_gateway"] = True
            data["gateway_version"] = GATEWAY_VERSION
            content = json.dumps(data).encode("utf-8")
            media_type = "application/json"
        return Response(content, result.status_code, media_type=media_type,
                        headers={"Cache-Control": "no-store", "X-Gate-Proxy-Version": GATEWAY_VERSION})

    return gate


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--interface", required=True, type=ipaddress.IPv4Interface)
    parser.add_argument("--hostname", type=str.lower, help="Existing mDNS hostname, e.g. hackstage-gate.local")
    parser.add_argument("--db", required=True, type=Path)
    args = parser.parse_args()
    if args.hostname and not re.fullmatch(r"[a-z0-9][a-z0-9-]{0,61}[a-z0-9]\.local", args.hostname):
        parser.error("Expected a single host label under .local")
    if not args.db.is_file() or not args.interface.ip.is_private or args.interface.network.prefixlen < 16:
        parser.error("Provide the live database file and private LAN address with subnet prefix")
    os.umask(0o077)
    ip = str(args.interface.ip)
    cert, private = prepare(ip, args.hostname)
    os.environ["FESTIVAL_DB"] = str(args.db.resolve())
    uvicorn.run(gateway(args.interface.network), host=ip, port=8443, proxy_headers=False,
                ssl_certfile=str(cert), ssl_keyfile=str(private), access_log=False)
