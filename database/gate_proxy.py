"""HTTPS front door for the Android gate. Use the same SQLite file as api.py."""
import argparse
import ipaddress
import os
from pathlib import Path
import re
import secrets
import subprocess

import httpx
import uvicorn
from fastapi import FastAPI, HTTPException, Request, Response

LOCAL = Path(__file__).resolve().parent / ".proxy"
UPSTREAM = "http://127.0.0.1:8000"
PHOTO = re.compile(r"/api/tickets/[a-zA-Z0-9._-]{1,128}/photo")


def prepare(ip):
    LOCAL.mkdir(mode=0o700, exist_ok=True)
    key = LOCAL / "photo-key.txt"
    if not key.exists():
        with key.open("x") as f:
            f.write(secrets.token_urlsafe(18))
    cert = LOCAL / f"{ip}.pem"
    private = LOCAL / f"{ip}.key"
    san = "DNS" if ip.endswith(".local") else "IP"
    if not cert.exists():
        subprocess.run([
            "openssl", "req", "-newkey", "ec", "-pkeyopt", "ec_paramgen_curve:prime256v1",
            "-nodes", "-x509", "-days", "90", "-subj", f"/CN={ip}",
            "-addext", f"subjectAltName={san}:{ip}", "-addext", "extendedKeyUsage=serverAuth",
            "-addext", "basicConstraints=critical,CA:FALSE", "-keyout", str(private),
            "-out", str(cert)
        ], check=True)
    android = LOCAL / "android"
    for folder in ("raw", "xml"):
        (android / "res" / folder).mkdir(parents=True, exist_ok=True)
    (android / "res/raw/gate_server.pem").write_bytes(cert.read_bytes())
    (android / "res/xml/gate_network.xml").write_text(f"""<network-security-config>
    <base-config cleartextTrafficPermitted="true" />
    <domain-config>
        <domain>{ip}</domain>
        <trust-anchors><certificates src="@raw/gate_server" /></trust-anchors>
    </domain-config>
</network-security-config>
""")
    (android / "AndroidManifest.xml").write_text("""<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <application android:usesCleartextTraffic="true" android:networkSecurityConfig="@xml/gate_network" />
</manifest>
""")
    return cert, private, key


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
        read = method == "GET" and (path in ("/health", "/api/tickets") or
                                    re.fullmatch(r"/api/band/[a-zA-Z0-9]{1,64}", path))
        write = method == "POST" and path in ("/api/validate", "/api/bind", "/api/tickets/register")
        if not (photo or read or write):
            raise HTTPException(403)
        body = bytearray()
        limit = 2 * 1024 * 1024 if photo else 16384
        async for part in request.stream():
            if len(body) + len(part) > limit:
                raise HTTPException(413)
            body.extend(part)
        headers = {"Content-Type": request.headers.get("content-type", "application/json")}
        transport = None
        target = UPSTREAM
        if photo:
            # The loopback service runs without photo credentials. Use the existing
            # authenticated handlers in-process, with the actual TLS request scheme.
            transport = httpx.ASGITransport(app=photo_app)
            target = request.url.scheme + "://gate"
            headers["X-Gate-Photo-Key"] = request.headers.get("X-Gate-Photo-Key", "")
        try:
            async with httpx.AsyncClient(transport=transport, trust_env=False) as client:
                result = await client.request(method, target + path, headers=headers, content=bytes(body))
        except httpx.HTTPError:
            raise HTTPException(502, "Gate backend unavailable")
        return Response(result.content, result.status_code, media_type=result.headers.get("content-type"),
                        headers={"Cache-Control": "no-store"})

    return gate


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--interface", required=True, type=ipaddress.IPv4Interface)
    parser.add_argument("--db", required=True, type=Path)
    parser.add_argument("--hostname", type=lambda name: name.lower())
    args = parser.parse_args()
    if args.hostname and not re.fullmatch(r"[a-z0-9][a-z0-9-]{0,61}[a-z0-9]\.local", args.hostname):
        parser.error("Expected a single host label under .local")
    if not args.db.is_file() or not args.interface.ip.is_private or args.interface.network.prefixlen < 16:
        parser.error("Provide the live database file and private LAN address with subnet prefix")
    os.umask(0o077)
    ip = str(args.interface.ip)
    cert, private, key = prepare(args.hostname or ip)
    os.environ["FESTIVAL_DB"] = str(args.db.resolve())
    os.environ["FESTIVAL_PHOTO_KEY"] = key.read_text().strip()
    uvicorn.run(gateway(args.interface.network), host=ip, port=8443, proxy_headers=False,
                ssl_certfile=str(cert), ssl_keyfile=str(private), access_log=False)
