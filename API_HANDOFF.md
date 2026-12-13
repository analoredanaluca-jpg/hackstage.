# Festival Central DB API handoff for the Android scanner

The default gate is `https://hackstage-gate.local:8443`. Deploy the API and gateway before updating all scanners. `POST /api/validate` and band lookups are read-only even when a legacy client sends a scan ID. Old apps cannot record directional counts.

Only an explicit **Scan in** or **Scan out** on an active, checked-in ticket sends `POST /api/scans`. Send `{"pass_id":"PASS-0006","direction":"IN","scan_id":"c44a5852-71bb-41bc-8cb7-89af022455c5"}` with a new UUID per tap, direction `IN` or `OUT` and optional `scanned_at` in Unix seconds. Retry with the identical receipt. A different direction or pass for an existing UUID returns 409. This never binds a band or changes check-in status.

The response contains `ticket.pass_id`, `ticket.scans_in_today`, `ticket.scans_out_today` and the compatibility aggregate `ticket.scans_today`. Historical automatic counts remain in the aggregate only. The day follows Europe/Bucharest. Offline actions up to seven days old count on their original date. Future clock skew is limited to five minutes.

WorkManager retries confirmed receipts for the configured server. The queue survives snapshot clearing. Undirected receipts from old versions stay separate. HTTP 404, 409 and 422 move a receipt to the rejected list. Open sync status and choose **Sync now** to retry rejected receipts.

## Connect from another client

Use a seeded local demo server for the following PowerShell examples. Validation leaves counts unchanged.

```powershell
$base = 'http://127.0.0.1:8000'
Invoke-RestMethod "$base/health" -TimeoutSec 5

$body = @{ query = 'PASS-0001' } | ConvertTo-Json
$result = Invoke-RestMethod "$base/api/validate" -Method Post -ContentType 'application/json' -Body $body -TimeoutSec 5
$result | Select-Object allowed, needs_guardian, reason
$result.ticket | Select-Object pass_id, tier, status

$uid = '04A1B2C3D4'
Invoke-RestMethod "$base/api/band/$uid" -TimeoutSec 5 | Select-Object pass_id, tier, state, status
```

The health check returns `{"ok":true,"api_version":"2.1.0"}`. `GET /api/version` returns `api_version`, `min_gate_version`, `raw_format`, `face_model`, `capabilities`, and `via_gateway` (plus `gateway_version` when served through `gate_proxy.py`). Gate displays its own version (`2.2.0`), the required server version (`>= 2.1.0`), and the detected server/gateway version in **Developer tools**, the sync dialog and **Server settings**. Open `http://127.0.0.1:8000/docs` for the live Swagger interface.

## Change the server on the phone

1. Open **Tools → Server settings** and edit **Server address**. A bare IP uses HTTP and port 8000. An explicit URL must include the port if it differs from the protocol default. Omit endpoint paths, credentials and query parameters.
2. Tap **Test connection**. This sends `GET /health` and `GET /api/version` to the edited address and checks server/gateway compatibility.
3. Tap **Save** to persist the address. Testing alone does not save it. **Use default address** restores the default in the editor.
4. In **Scan wristband**, open **Enter code**, enter `PASS-0001` and tap **Check ticket** to test without an NFC tag.

The saved address in Android SharedPreferences (file `scanner`, key `server`) takes precedence over `DEFAULT_SERVER`. Changing the code default does not replace a saved address.

## Wristband repair

`POST /api/band/raw-repair` accepts `{"format":2,"wristband_uid":"04A1B2C3D4"}`. It returns the signed payload in the same format as a successful bind. It only uses the current active binding for a checked-in ticket. Unknown UIDs return 404. Inactive bands and ineligible tickets return 409. This route never binds a band or counts a scan.

The gateway forwards this request to the same API process that signs initial bindings. Keep the signing secret stable across restarts. Limit gateway access to trusted gate devices. Test repairs with synthetic tickets and spare writable bands.

## Incremental scanner sync

Request `GET /api/tickets?since=0` for the first snapshot. Pass the returned opaque cursor as `since` on subsequent requests. A response contains `cursor`, `full`, `tickets` and `deleted` pass IDs. Replace the snapshot on full responses, including after API restarts. Otherwise remove deleted IDs and replace each changed pass before rebuilding the lookup index. Publish the cursor and data together. The server omits photos, birth dates and scan totals from this feed. Unversioned requests still return the dashboard array, which older gateways may also return to a sync request.

## Compressed device storage

[TicketCache.kt](app/src/main/java/com/example/scannermemelc/TicketCache.kt) indexes the merged ticket snapshot by pass ID, ticket code, CEI reference and physical wristband UID. The v2 snapshot also stores the server’s `band_digest` on band entries. RAW scans must match the hardware UID, pass and signed prefix digest. Older snapshots still serve legacy reads while a missing or stale digest causes a live lookup. The app stores lookup keys, display fields and decisions in a compressed ZIP file under the private Android no-backup directory. Each lookup reads the compressed bucket for the requested key. A temporary file replaces the previous snapshot only after a complete refresh. The snapshot survives app restarts and is ignored if the configured server differs from the one in the file. Compression does not provide encryption.

Open **Tools → Ticket cache & sync** from check-in or scanning and select **Clear ticket cache** to delete the local snapshot after confirmation. This leaves the server and settings untouched. Direct server lookups stay available. Automatic downloads pause until **Resume sync**, a server change or app restart.

The scanner checks GET /health roughly every five seconds while visible. If the default route fails, it probes the same HTTPS host through available Wi-Fi and Ethernet interfaces. A successful alternative carries scanner traffic until it fails or disconnects. A separate task refreshes tickets on foreground entry, Wi-Fi or Ethernet availability, server recovery and every 60 seconds. Scheduled downloads yield to an active lookup. A cache miss immediately contacts the server even when health is unknown or offline and a download is running. Transient network or server failures trigger up to three automatic retries of that scan. Reconnection can wake a waiting retry immediately. A definitive denial or 404 is not retried. This also covers a phone hosting a hotspot. A failed refresh retains the last complete snapshot and retries after 15 seconds. Refunds or new check-ins may be missing until the next successful refresh.

A matching local record returns immediately, including when denied. Only unbound PRECHECKED adults and verified 15–17-year-olds are eligible. An unverified minor gets the guardian warning. A wristband lookup requires CHECKED_IN and an ACTIVE band_state. Unknown identifiers fall through to the API calls below.

The scanner displays local error codes. E101–E103 cover NFC read, disabled and unavailable errors. E403 requires guardian verification, E409 means denied, E404 means unknown, E500 means an unexpected HTTP status, E501 means refresh failed, E502 means invalid response and E503 means unreachable.

## How a cache miss becomes a request

1. Read the physical NFC UID as uppercase hexadecimal without separators. First use `readRaw` on the entire message. Only for legacy bands without RAW, read the first usable cached NDEF text record. The parser supports NDEF Text, plain text MIME and unknown records decoded as UTF-8. It skips payloads over 512 bytes.
2. If the trimmed text matches `[A-Za-z0-9._-]{1,128}`, send it to `POST /api/validate`. Manual entry uses the same endpoint with a trimmed query of 1–128 characters and no UID. The server accepts a pass ID, ticket code or CEI reference, case-insensitively.
3. If there is no usable ticket text, look up the physical UID with `GET /api/band/{uid}`. A validation HTTP 404 also falls back to this lookup when a UID exists. An explicit denial, guardian requirement or network error ends the lookup.
4. A signed payload such as `PASS-0001|A|GA|04A1B2C3D4|<signature>` contains pipes and follows the UID path. The app does not verify its signature. UID lookup alone does not prove a band is authentic.

### Ticket validation

Send `Content-Type: application/json` with `{"query":"PASS-0001"}`. A successful HTTP response can still deny the ticket. An abbreviated example follows.

```json
{
  "allowed": true,
  "needs_guardian": false,
  "reason": "Valid for wristband binding",
  "ticket": {
    "pass_id": "PASS-0001",
    "full_name": "Popescu Andrei",
    "tier": "GA",
    "status": "PRECHECKED"
  }
}
```

Evaluate `needs_guardian` first. If true, show the guardian warning. Otherwise `allowed: true` requires a ticket object and shows green. A false decision shows red. The app currently shows a generic denial even when the API supplies a detailed `reason`.

### Wristband lookup

The response fields are at the JSON root. Check that `wristband_uid` matches the physical UID case-insensitively. Show green only when both `state == "ACTIVE"` and `status == "CHECKED_IN"`. A UID mismatch is an invalid response.

Both flows show the guest’s name (`full_name`), pass ID (`pass_id`) and ticket type (`tier`). Scanners fetch the thumbnail with `GET /api/tickets/{pass_id}/photo` over HTTPS without credentials. A 404 means no photo. A 403 can indicate an outdated gate service, a disallowed network or a non-HTTPS request. The read-only `POST /api/tickets/portrait-status` accepts `cei_ref` and returns `has_thumbnail`. Older gateways use the flag in the ticket snapshot. A CEI reference is a lookup key and must not be presented as a CNP.

## Seeded test cases

| Input | Expected result on the original seed data |
| --- | --- |
| `PASS-0001`, `BP26-PRE-0001` or `CEI-880001` | Eligible GA ticket |
| `PASS-0003` | Guardian verification required |
| `PASS-0004` | Eligible VIP ticket |
| `PASS-0007` | Refunded, denied |
| `PASS-NONEXISTENT-TEST` | HTTP 404, unknown ticket |
| Physical UID `04A1B2C3D4` | Active band for `PASS-0006` via the band endpoint |

Manual entry always validates a ticket. Test a UID with the band request above or an actual wristband. Seeded results can change after check-in.

## Implementation and troubleshooting

- [FestivalApi.kt](app/src/main/java/com/example/scannermemelc/FestivalApi.kt) contains the default address, NFC decoding, HTTP client and response mapping. It uses shared OkHttp transport, a 2.5-second connect timeout and a 3.5-second deadline for validation. Redirects and HTTP response caching are disabled. The ticket list uses a 10-second deadline.
- [MainActivity.kt](app/src/main/java/com/example/scannermemelc/MainActivity.kt) runs lookups on Dispatchers.IO. A new scan, manual reset or pause cancels the previous UI lookup. The ten-second reset starts when the result appears. Sound and vibration signal tag detection before the server decides.
- [ScannerControls.kt](app/src/main/java/com/example/scannermemelc/ScannerControls.kt) implements server settings, health testing and manual entry.
- [AndroidManifest.xml](app/src/main/AndroidManifest.xml) declares internet and local network access. On Android API 37 and above, grant local network access when prompted. The [debug manifest](app/src/debug/AndroidManifest.xml) allows cleartext HTTP. Use HTTPS for release and avoid logging attendee data.
- If the PC connects but the phone fails, test from the phone, check the saved address, network routing, firewall and local network permission. Loopback on the phone points to the phone itself unless port forwarding is configured.
- HTTP 404 means unknown after any fallback. Other non-200 responses, connection failures and permission errors map to Offline. JSON parsing failures map to InvalidResponse. Inspect the HTTP status directly if the app reports an unavailable server.
- [FestivalApiTest.kt](app/src/androidTest/java/com/example/scannermemelc/FestivalApiTest.kt) includes an opt-in live test. With a connected test device and seeded server, run the following from the project root. It targets the compiled default address regardless of saved app settings.

```powershell
.\gradlew.bat connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.seeded=true"
```

## RAW v2 card layout

Gate and QuestsApp compile [the same codec](shared/RawBand.kt). The **last** NDEF record is always the RAW ticket (TNF_UNKNOWN without ID or type). A plain ticket has just this record. All integers use big-endian byte order. The hardware UID is never a field in the payload. For checksums and API lookups use uppercase hexadecimal without separators.

| Field | Bytes | Contents |
| --- | ---: | --- |
| Magic and version | 3 | `48 53 02` in hex |
| Flags | 1 | Bit 0 adult, bit 1 encrypted face, other bits zero |
| Lengths | 2 | Pass length then tier length, each 1–255 UTF-8 bytes |
| Pass and tier | variable | UTF-8, no separators |
| Optional face | 348 | 12-byte nonce, 320-byte ciphertext, 16-byte AES-GCM tag |
| Signature | 8 | First 8 bytes of HMAC-SHA256 over ASCII UID, a zero byte and preceding payload |
| Visits | 8 | Sponsor bits 0–62, bit 63 reserved |
| Optional extensions | variable | One-byte type, two-byte length, value, repeated to checksum |
| Checksum | 4 | CRC32 over ASCII UID then all preceding payload bytes |

`band_digest` is the first 16 bytes of SHA-256 through the signature in lowercase hex. The server and offline snapshot use it to check the immutable section. A checksum detects accidental damage. Visits and extensions are editable and must never authorize admission or rewards. The NDEF wrapper adds three bytes for payloads up to 255 bytes and six above that. PASS-0001 with GA takes 40 bytes, or 391 with a face.

[Extension conversion](shared/BandNdef.kt) uses type 1 for URI payload bytes, 2 for the UTF-8 medical fields after `MED `, 3 for the original QuestsApp points bytes and 4 for one preserved NDEF record. Preserve unknown extension types across edits. These fields are public. Use `profileMessage` for profile edits and `rewriteMessage` for stamps and repairs. Preserve previously published Instagram URI + RAW bands without a marker. Keep unpublished profiles embedded until the guest saves them. It places the public HTTPS URI first when present, then the optional English NFC Text medical record, then RAW. The corresponding fields are removed from the RAW tail to save space. A final type 5 extension contains the four-byte big-endian CRC32 of the public records serialized as their own NDEF message. This detects accidental damage, not malicious edits. `readRaw` verifies the marker and converts the profile back into logical fields. Old single-record inline profiles still decode. Never treat public records as a ticket identifier.

## Issue and verify

- POST `/api/band/raw-bind` with `format` 2, `capacity` equal to Android Ndef.maxSize, `pass_id`, `wristband_uid`, `device_id` and `guardian_override`. The API rolls back on insufficient capacity. The response includes `format`, `band_digest`, `ndef_bytes` and `nfc_payload`. Decode Base64 once before writing. The top-level UID confirms which tag was bound. For an unformatted band, Gate sends a conservative 48-byte capacity and does not enroll a face.
- A successful bind confirms the server record. Gate also requires a live read of the complete expected NDEF message. After first formatting or an uncertain write, the next tap checks the original physical UID and ticket bytes locally. This tap makes no bind request, writes no data and records no scan.
- POST `/api/band/raw-face-bind` over HTTPS adds `model` and Base64 `face_int5` to the binding fields. Use the model advertised by validation. Pack signed five-bit values LSB first after scaling to ±15.
- POST `/api/band/face-verify` with `model`, `pass_id`, physical `wristband_uid`, Base64 encrypted `face_record` from the card and packed camera `probe`. The result includes `similar`, cosine `similarity` and `threshold`. A 409 indicates stale or invalid data. Verification does not count a scan.
- New paths keep old servers from accidentally accepting a bind. The old binding and repair URLs require the v2 fields too. Deploy both services and both apps together. The server can restore a signed ticket and any previously enrolled face after an interrupted write.

## Stamps and migration

Use **Brand scans** with a provisioned sponsor bit. Each stamp checks the active binding via snapshot or API, sets the bit and verifies the new card. Stamps remain local to the band. Repair combines stored and on-card visit bits and never clears a valid stamp. Freeze the sponsor mapping while bands circulate.

Upgrade old cards through **Tools → Repair wristband** before editing or stamping. Repair confirms the physical UID, pass and original records on the second tap. It preserves profile, points and other supported records. Never overwrite unreadable user data to force migration.


## Document-first check-in

Deploy the updated API before the gate app. For ID scans send `document_only: true` to `POST /api/validate` to match only the document reference. A miss prompts for a ticket. Manual ticket searches retain the combined lookup. The gate sends `require_issued: true` on registration to reject unknown codes. Fresh tickets can be claimed once. Registration does not override admission restrictions.
