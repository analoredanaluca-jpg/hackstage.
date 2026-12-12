"""Expose the loopback FastAPI server through Caddy on one LAN interface."""
import argparse
import os
from ipaddress import IPv4Address
from pathlib import Path
import secrets
import subprocess


ROOT = Path(__file__).resolve().parent
CADDY = ROOT / ".proxy" / "caddy.exe"
PASSWORD = ROOT / ".proxy" / "password.txt"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--ip", type=IPv4Address, required=True)
    parser.add_argument("--validate", action="store_true")
    args = parser.parse_args()
    if args.ip.is_loopback or args.ip.is_unspecified or args.ip.is_multicast:
        parser.error("Provide the computer's LAN IPv4 address.")
    if not CADDY.is_file():
        parser.error(f"Install Caddy at {CADDY} first.")
    if not PASSWORD.exists():
        with PASSWORD.open("x", encoding="ascii") as output:
            output.write(secrets.token_urlsafe(24))
    password = PASSWORD.read_text(encoding="ascii").strip()
    if not password:
        parser.error("Empty proxy password.")
    hashed = subprocess.check_output(
        [CADDY, "hash-password", "--algorithm", "argon2id"],
        input=password, text=True,
    ).strip()
    env = dict(os.environ, FESTIVAL_LAN_IP=str(args.ip), FESTIVAL_PASSWORD_HASH=hashed)
    command = "validate" if args.validate else "run"
    print(f"Dashboard: http://{args.ip}:8000/  |  Backend: http://127.0.0.1:8000/", flush=True)
    print(f"Remote login: admin  |  Password file: {PASSWORD}", flush=True)
    return subprocess.call([CADDY, command, "--config", "Caddyfile"], cwd=ROOT, env=env)


if __name__ == "__main__":
    raise SystemExit(main())
