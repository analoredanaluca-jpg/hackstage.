# Hackstage ticket management

This folder contains the SQLite schema, FastAPI service, dashboard and sample data generators.
The dashboard manages tickets, sponsor visits, ID thumbnails and precomputed fingerprints.

## Quick start

From the repository root in PowerShell, run these commands with Python 3.14.

```powershell
cd database
python -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r requirements.txt
.\.venv\Scripts\python.exe init_central_db.py
.\.venv\Scripts\python.exe -m uvicorn api:app --host 127.0.0.1 --port 8000 --no-proxy-headers
```

Open [the dashboard](http://127.0.0.1:8000/) or [the API reference](http://127.0.0.1:8000/docs).
Skip `init_central_db.py` to start empty. Otherwise it adds seven example tickets, three quests
and a sample wristband. Use **Seed data** in the dashboard for synthetic thumbnails and fingerprints.
For subsequent starts, run only the final command from this directory.

The server migrates the adjacent `central.db` on startup. Set the environment variable
`FESTIVAL_DB` to an alternate SQLite file before starting the process to use a separate sandbox.
Back up existing databases before migrating. Keep live data and credentials out of Git.
Set `FESTIVAL_SIGNING_KEY` to a private, persistent random secret shared by any wristband
verifiers. Without it, the demo server generates a temporary key that changes on restart.

## LAN access through Caddy

Leave the FastAPI terminal running on loopback. In a second terminal in this folder run

```powershell
.\.venv\Scripts\python.exe proxy.py --ip 192.168.1.20
```

Replace `192.168.1.20` with the server's LAN address, then open `http://<LAN-IP>:8000/`.
The proxy binds only to that interface address on port 8000 and forwards to `127.0.0.1:8000`.
Direct access from this machine to its own address skips login. Other clients use HTTP Basic
authentication with username `admin` and the generated password in `.proxy/password.txt`.
Keep this file private. The password persists across restarts. Stop the proxy with Ctrl+C to turn off LAN access.

The proxy uses plain HTTP, so only use it on a trusted network with demo data. For sensitive
data, configure HTTPS before using the network login. Remote clients have full administrative access
after login, including deletion and identity downloads. Browser requests must be same-origin.

Caddy is installed locally in `.proxy` and excluded from version control. To set up another
Windows x64 checkout, extract the [Caddy 2.11.9 Windows x64 release](https://github.com/caddyserver/caddy/releases/download/v2.11.9/caddy_2.11.9_windows_amd64.zip)
to `.proxy` so that `.proxy/caddy.exe` exists. Append `--validate` to the proxy command to check the configuration.

## Using the dashboard

### Fresh QR tickets

Choose **Seed data → Fresh · New attendee** to issue unassigned tickets. Each batch adds new codes. Open a Fresh ticket, generate its QR and scan it when prompted after checking the ID. The first registration keeps the pass ID and code, attaches the document and moves the ticket to Prechecked. Existing named demo passes remain assigned.

### Attendee desk

Open **Tickets → Add attendee**. Enter a full name and date of birth. GA is the default tier.
Leave the ticket code blank to generate one. The pass ID is always assigned automatically.
You can add a CEI reference now or link it later from the ticket. The Android document registration
flow requires a matching reference. For tickets without one, use manual lookup by pass ID or ticket code.

| Starting stage | What happens |
| --- | --- |
| Registered | Issues a ticket that still needs precheck. Gate validation denies binding. |
| Prechecked | Makes the ticket available for wristband binding, subject to age and guardian checks. |
| Checked in | Records the check-in time and links an active wristband in one transaction. Enter the physical UID or choose **Use demo UID** for synthetic data. |

Use **Add another** to keep the stage and tier while clearing the attendee’s details.
Select a count above the table to filter by stage. **Precheck** and **Check in** on a row open the
next step for review. Saving applies the change. Search also accepts a wristband UID.
Attendees must be at least 15 on 10 July 2026. Ages 15–17 require guardian verification for check-in.
The dashboard links a band in SQLite only. To write NFC data, create a prechecked ticket and bind
the physical band with the Android gate instead.

The dashboard uses `POST /admin/tickets` for new attendees and `PUT /admin/tickets/{pass_id}`
for edits. Duplicate identifiers and wristbands are rejected without saving a partial ticket.
Android sends `require_issued=true` to `POST /api/tickets/register`. Unknown codes are rejected. A Registered ticket still needs desk precheck.

### Other operations

- To repeat check-in on a test ticket, open a checked-in guest and confirm **Reset to Prechecked**. The local dashboard calls `POST /admin/tickets/{pass_id}/reset-checkin` with the displayed wristband UID and check-in time. It clears the time and unlinks the band, including band-specific keys and profile fields. Ticket identity, photo, embedding, scan counts and sponsor visits remain. Refresh offline scanners. The physical band still holds its data. Use a blank band or clear the old one in Gate before reuse.

- To delete a user, open their ticket and select **Remove user**. Confirming deletes their ticket, wristband link, ID files, scan totals, sponsor visits and quest completions. Linked event rows keep their sequence, type, device and timestamp. Their pass ID, wristband ID and payload are cleared. Automatic registration does not reuse deleted pass numbers.
- Under **Sponsors**, choose **Remove** on the sponsor's row. Confirming clears that bit from every ticket and detaches the sponsor from its quests. Quests, completions and other sponsor bits stay intact. The freed bit can be assigned again.
- Both actions are permanent in the working database. The corresponding local routes are `DELETE /admin/tickets/{pass_id}` and `DELETE /admin/sponsors/{bit}`. The dashboard sends `expected_created_at` and `expected_name` respectively to detect stale records.
- Select an attendee to edit their ticket. **Save ticket** applies the name, tier, status and guardian fields. Sponsor checkboxes, scans and file actions take effect individually. Visible tabs update every three seconds. The Live indicator shows the last successful refresh in Bucharest time. Open ticket forms keep unsaved edits while scan counts and sponsor visits update. Reopen the ticket if a change warning appears.
- Open a ticket and select **Generate QR** to preview its ticket code. Choose **Download PNG** to save it. Generating the image does not record a scan.
- Mission Control shows today’s separate entry and exit counts. Only volunteer confirmations on active wristbands through `POST /api/scans` change them. Deploy the API and gateway together. Startup adds the `scan_actions` table without resetting existing data.
- **Sponsors** assigns a stable bit from 0 to 62 per sponsor. One set bit means the attendee visited that sponsor. Sponsored quest completions set the bit. The migration imports past completions once. Tickets use `sponsor_bitmap` as a nonnegative SQLite integer. JavaScript clients should use `BigInt("0x" + ticket.sponsor_hex)` from the ticket list to preserve high bits.
- **Seed data** creates up to 500 deterministic demo passes starting at DEMO-0001. Choose a mix of all three stages or a single stage. Checked-in passes get active demo bands. Existing IDs, codes, CEIs and band UIDs are skipped. The avatars, fingerprints, visits and scan counts are synthetic. Demo passes appear in the same totals as other passes. For prechecked demo passes from PowerShell, use `.\.venv\Scripts\python.exe seed.py --count 10`. The original seven-example dataset and quests remain available separately via `init_central_db.py`.

## RAW v2 wristbands

Back up SQLite and keep the signing configuration consistent. Deploy the updated API and HTTPS proxy together, then update Gate and QuestsApp before resuming issuance. Startup adds a persistent random signing key in `band_signing` for installations without `FESTIVAL_SIGNING_KEY`. Protect the database and backups. Changing the signing key invalidates current signatures.

The server still keys bindings by physical UID. The card omits that field. Ticket snapshots and band profiles include a digest of the signed section for online and offline verification. Existing bands need a physical tap in Repair to migrate. See [the layout and API contract](../API_HANDOFF.md#raw-v2-card-layout).

## Identity data

The attendee key is the existing ticket's `pass_id`. Each field in `ticket_identity` is optional.
API clients must send `X-Festival-Admin: 1` for `/admin` requests in addition to any proxy credentials. Use GET, PUT or DELETE on the following resources.

- `/admin/tickets/{pass_id}/thumbnail` accepts a raw JPEG, PNG, WebP or JPEG XL body up to 8 MiB and 24 megapixels. Upload the portrait crop. The server applies orientation, fits it within 256 × 256 pixels, and stores JPEG XL bytes without the original file. GET returns JPEG XL. Add `?preview=true` to retrieve PNG.
- `/admin/tickets/{pass_id}/fingerprint` accepts a `values` array of 512 integers in −16…15. The dashboard accepts a JSON array or comma/space-separated integers. Packing uses five-bit two’s complement, least significant bit first across 320 bytes. Manual entry alone cannot enable wristband verification.

For the [optional research demo](../ANDROID.md), back up the database, install the updated requirements in the server virtual environment and restart both the API and HTTPS gateway. Startup creates `band_faces`, `precheck_faces`, `face_jobs` and `staged_faces` automatically. Follow the [advance enrollment steps](../ANDROID.md) on the phone. In Mission Control open a ticket with a portrait and choose **Queue face encoding** with guest consent. A model-equipped check-in phone processes the queue over HTTPS while check-in is open. Jobs survive restarts. Interrupted jobs become available after 90 seconds. Failed jobs can be retried from the ticket. For a standard band with an existing pre-check-in embedding, choose **Queue saved embedding for band** to skip inference. A ready job on an issued ticket shows **Sync band** until the phone verifies the write and confirms it to the API. Refresh scanner caches after syncing bands and before going offline. Existing thumbnail-only records still support skipping the chip portrait read. Changing the photo, embedding or document number invalidates reuse. The server keeps the packed reference, the encrypted wristband record and the per-band key in the same SQLite database. Restrict access to the database, its backups and the private gate network. The gate API has no device accounts. Never expose it publicly.

Changing or deleting the dashboard fingerprint invalidates the associated key and record. Delete demo fingerprints and thumbnails after the session and erase or retire the physical bands. Camera probes are processed in memory. The initial cosine threshold of 0.45 is uncalibrated. Use synthetic data for testing and keep staff responsible for decisions.

The development backend checks loopback, host and browser origin on management routes.
It has no individual user accounts or database encryption. Other local programs can access the data.
Keep FastAPI on loopback behind the proxy and protect the database and backups.

## Tests

```powershell
.\.venv\Scripts\python.exe -m pip install httpx
.\.venv\Scripts\python.exe -m unittest -v test_management
```

Tests create temporary SQLite databases and never seed the working database.

## Android HTTPS gate proxy

Start the loopback API first. Use the same SQLite path in both commands. For the demo, run these in two terminals from the database directory with the environment activated. Install requirements.txt and OpenSSL first.

```sh
FESTIVAL_DB="$PWD/demo.db" python -m uvicorn api:app --host 127.0.0.1 --port 8000 --no-proxy-headers
```

```sh
python gate_proxy.py --interface 10.59.92.224/24 --db demo.db
```

For an existing mDNS service, add `--hostname hackstage-gate.local`. Keep the existing mDNS responder running. Before starting the updated gateway, preserve the server's verified certificate and private key as `.proxy/hackstage-gate.local.pem` and `.proxy/hackstage-gate.local.key`. A new pair requires rebuilding the debug APK. Keep the existing database path, back it up before updating, and restart both the API and gateway. The API adds the scan receipt table on startup. Do not seed an existing event database.

Use the server's own Wi-Fi address and subnet. The proxy listens on HTTPS port 8443, forwards gate operations to loopback, and runs the thumbnail handlers against the same SQLite file. It does not expose the dashboard. Use only a trusted demo network with synthetic attendees. Standard gate operations do not require a login.

Build the Android debug APK **after** starting the proxy. The build uses the generated public certificate for this IP only. Release builds use platform trust. The app selects the generated URL the first time it sees that endpoint. Deploy the updated gateway and API together. No photo key is generated or required. The gate accepts only HTTPS for portraits. Anyone on the permitted network can read ticket thumbnails and create missing ones. Keep this service on a private scanner network. Gate uploads return HTTP 412 when a thumbnail already exists. The scanner reads the thumbnail back to verify storage. Dashboard operators can still replace or delete thumbnails.

Keep the TLS private key on the server and all keys out of Git. The generated certificate lasts 90 days. To rotate it, stop the proxy, move the IP-specific .pem and .key files outside the workspace into private storage, restart and rebuild the APK. For a new Wi-Fi IP rerun the command with the new interface and rebuild. Run `python -m unittest test_gate_proxy` in a fresh process for the isolated gate upload test.

## Persistent Linux gate

From the repository root, stop the old foreground API and run
`./database/start-gate central.db wlan0`. Use `demo.db` instead for sample data.
Requires the database virtualenv above, OpenSSL, curl, iproute2, systemd user services,
avahi-utils and a running Avahi daemon. The command installs and restarts two user
units, checks HTTPS and preserves the existing database. Open http://127.0.0.1:8000
locally. The units restart on failure and at login. To start at boot without login,
enable lingering with `loginctl enable-linger "$USER"`. Keep the machine awake.

Build and install the debug app after first startup. Both modes use
https://hackstage-gate.local:8443 via multicast DNS on the same trusted Wi-Fi.
Allow local network access. The network must allow client traffic and mDNS, and
the phone must support .local resolution. Use one gate per LAN. DHCP changes
restart the proxy automatically. The local certificate lasts 90 days. To renew,
stop the services, move the hackstage-gate.local certificate and key out of
.proxy, rerun setup and reinstall the rebuilt debug app. Release builds do not
include this certificate. The scanner endpoints are for private demo use only.

Check logs with `journalctl --user -u hackstage-api -u hackstage-proxy -n 40`.
Stop and disable with `systemctl --user disable --now hackstage-{proxy,api}.service`.


## Incremental scanner deployment

Back up the active SQLite database, then restart the API and HTTPS gate together. Startup installs the scanner_changes table and triggers for ticket and wristband edits. Each affected pass has one revision, including deleted pass IDs. The first request after API restart refreshes the full scanner snapshot. Unchanged requests return empty change lists. Never reseed a live event during an upgrade.
