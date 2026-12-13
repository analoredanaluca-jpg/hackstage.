# Festival Central DB API handoff for the Android scanner

The default gate is `https://hackstage-gate.local:8443`. Each recognized ticket or band scan uses `POST /api/validate`, including cache hits. This changes **Scans Today** on the ticket. Only binding changes check-in status. Retries reuse a UUID in `scan_id` for deduplication on the updated API. A cached match remains visible offline with an unconfirmed count. For cached matches and band lookups, the scanner persists a receipt before showing a result. It retries unconfirmed counts while the scanner is open, including after app restart. Binding and check-in are never replayed.

Receipts are private to the configured server URL and contain a UUID, pass ID and Unix timestamp in seconds. Clearing the ticket snapshot leaves receipts intact. Deploy the updated API before the APK so replay uses the original Europe/Bucharest date. Older servers may count on the upload date. The new API accepts `scanned_at` with `scan_id` up to seven days back or five minutes ahead. Keep device clocks synchronized. HTTP 404, 409 and 422 move a receipt to the rejected list. **Sincronizează acum** retries rejected receipts with the same IDs. Successful responses report today's total, even for an earlier scan.

## Connect from another client

Use a seeded local demo server for the following PowerShell examples. Validation changes the counter.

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

The health check should return `{"ok":true}`. Open `http://127.0.0.1:8000/docs` for the live Swagger interface.

## Change the server on the phone

1. Open **Setări scanner** and edit **Adresă API**. A bare IP uses HTTP and port 8000. An explicit URL must include the port if it differs from the protocol default. Omit endpoint paths, credentials and query parameters.
2. Tap **Testează conexiunea**. This sends `GET /health` to the edited address.
3. Tap **Salvează** to persist the address. Testing alone does not save it. **Adresă implicită** restores the default in the editor.
4. Open **Cod manual**, enter `PASS-0001` and tap **Verifică** to test without an NFC tag.

The saved address in Android SharedPreferences (file `scanner`, key `server`) takes precedence over `DEFAULT_SERVER`. Changing the code default does not replace a saved address.

## Wristband repair

`POST /api/band/repair` accepts `{"wristband_uid":"04A1B2C3D4"}`. It returns the signed payload in the same format as a successful bind. It only uses the current active binding for a checked-in ticket. Unknown UIDs return 404. Inactive bands and ineligible tickets return 409. This route never binds a band or counts a scan.

The gateway forwards this request to the same API process that signs initial bindings. Keep the signing secret stable across restarts. Limit gateway access to trusted gate devices. Test repairs with synthetic tickets and spare writable bands.

## Compressed device storage

[TicketCache.kt](app/src/main/java/com/example/scannermemelc/TicketCache.kt) indexes the full `GET /api/tickets` response by pass ID, ticket code, CEI reference and physical wristband UID. The app stores lookup keys, display fields and decisions in a compressed ZIP file under the private Android no-backup directory. Each lookup reads the compressed bucket for the requested key. A temporary file replaces the previous snapshot only after a complete refresh. The snapshot survives app restarts and is ignored if the configured server differs from the one in the file. Compression does not provide encryption.

Open the gear and select **Șterge cache-ul de bilete** to delete the local snapshot after confirmation. This leaves the server and settings untouched. Direct server lookups stay available. Automatic downloads pause until **Reia sincronizarea**, a server change or app restart.

The scanner checks GET /health roughly every five seconds while visible. If the default route fails, it probes the same HTTPS host through available Wi-Fi and Ethernet interfaces. A successful alternative carries scanner traffic until it fails or disconnects. A separate task refreshes tickets on foreground entry, Wi-Fi or Ethernet availability, server recovery and every 60 seconds. Scheduled downloads yield to an active lookup. A cache miss immediately contacts the server even when health is unknown or offline and a download is running. Transient network or server failures trigger up to three automatic retries of that scan. Reconnection can wake a waiting retry immediately. A definitive denial or 404 is not retried. This also covers a phone hosting a hotspot. A failed refresh retains the last complete snapshot and retries after 15 seconds. Refunds or new check-ins may be missing until the next successful refresh.

A matching local record returns immediately, including when denied. Only unbound PRECHECKED adults and verified 15–17-year-olds are eligible. An unverified minor gets the guardian warning. A wristband lookup requires CHECKED_IN and an ACTIVE band_state. Unknown identifiers fall through to the API calls below.

The scanner displays local error codes. E101–E103 cover NFC read, disabled and unavailable errors. E403 requires guardian verification, E409 means denied, E404 means unknown, E500 means an unexpected HTTP status, E501 means refresh failed, E502 means invalid response and E503 means unreachable.

## How a cache miss becomes a request

1. Read the physical NFC UID as uppercase hexadecimal without separators. Read the first usable cached NDEF text record. The parser supports NDEF Text, plain text MIME and unknown records decoded as UTF-8. It skips payloads over 512 bytes.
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

Both flows map `full_name` to **Nume**, `pass_id` to **ID**, and `tier` to **Bilet**. Scanners fetch the thumbnail with `GET /api/tickets/{pass_id}/photo` over HTTPS without credentials. A 404 means no photo. A 403 can indicate an outdated gate service, a disallowed network or a non-HTTPS request. The read-only `POST /api/tickets/portrait-status` accepts `cei_ref` and returns `has_thumbnail`. Older gateways use the flag in the ticket snapshot. A CEI reference is a lookup key and must not be presented as a CNP.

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

## Boundary for future check-in work

Guest check-in calls `POST /api/bind` to bind a physical wristband UID to a pass and receive the signed `nfc_payload`. The wristband scanner only looks up the binding. Use repair after a successful bind followed by an interrupted write.

## Optional face records

On the updated API, `/api/validate` supplies `ticket.face_model` as `buffalo_l-r50-int5-v1`. Both new routes require POST through the HTTPS gateway. Binary fields use standard Base64.

- `/api/band/face-bind` takes the normal binding fields plus `model`, `face_int5` and `ticket_capacity` in UTF-8 bytes after reserving NDEF overhead, the face record and a future brand stamp. Scale each 512-vector by its maximum absolute value to ±15 and pack signed five-bit values LSB first. A successful transaction stores the 320-byte vector and returns the signed ticket and `face_record`. Write the ticket first and the external type `hackstage:face1` second. Its 348-byte payload combines a 12-byte nonce, AES-GCM ciphertext and a 16-byte tag. Repair returns the same encrypted record.
- `/api/band/face-verify` accepts `model`, `pass_id`, `wristband_uid`, `face_record` and a packed camera `probe`. It checks the active binding and returns a boolean `similar`, the cosine `similarity` in [−1, +1] rounded down to hundredths, and the decision `threshold`. The server compares at full precision. Older responses containing just `similar` display the verdict alone. A 409 means the reference or binding is stale or invalid. Neither verification nor repair counts a scan.

## AI handoff — read brand visits from NFC (v1)

In QuestsApp, read the whole NDEF message on a physical tap. Use Android
Ndef.get(tag), connect and read ndefMessage on Dispatchers.IO, then close.
Keep the existing first Text ticket record and its signature unchanged.
Verify the ticket and physical UID separately. A failed read is unknown, never
a reason to clear existing visits. Inspect every record for the exact MIME below.

```kotlin
fun visitedBits(message: android.nfc.NdefMessage): Set<Int> {
    val matches = message.records.filter {
        it.toMimeType() == "application/vnd.hackstage.brands-v1"
    }
    require(matches.size <= 1)
    val bytes = matches.firstOrNull()?.payload ?: return emptySet()
    require(bytes.size == 8)
    val mask = java.nio.ByteBuffer.wrap(bytes).long
    require(mask >= 0)
    return (0..62).filterTo(mutableSetOf()) { mask and (1L shl it) != 0L }
}
```

The payload is exactly eight binary bytes, big endian. Bit 63 is reserved.
Hex 0000000000000021 means sponsor bits 0 and 5. No record on a valid
legacy ticket means no on-card stamps. Reject duplicate or malformed records.
Use the event's sponsor bit mapping from the dashboard (local GET /admin/sponsors,
fields bit and name). Provision this mapping separately for phones. Never use
list position or quest ID. Freeze the mapping while cards circulate because
deleted sponsor bits can be reassigned. Deduplicate by event, pass and bit.
There is no timestamp or repeat count. Treat these unsigned, editable bits
as hints only. Verify rewards against trusted server data before granting them.

To stamp a card, open Wristband scanner → Brand scans, enter the sponsor bit,
enable writing, then hold each bound band until verification. Close to return
to read-only scanning. This is offline and does not update the database.
Issuing a ticket writes a fresh NDEF message, so stamp after issuance.
