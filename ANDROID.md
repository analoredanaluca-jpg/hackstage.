# Festival ticket scanner

Open the repository root in Android Studio. Check-in is the home screen. Choose **Scan wristband** to enter scanner mode. Android Back returns to check-in. Both screens share one API URL. Reading a wristband or looking up a ticket only displays details. For an active wristband, check the guest and choose **Scan in** or **Scan out** once. Choose **Skip guest** to move on without recording a direction. Offline confirmations sync later. Tap the sync label for details. The scanner leaves the NFC payload unchanged. The scanner checks a compressed local cache first and queries the API on a miss.

## Gate controls

This guide uses the English labels. The scanner uses Romanian labels on phones set to Romanian.

- **Scan ID** starts check-in. **Enter ID manually** is below it for visual checks.
- **Ticket lookup** filters the prechecked guest list by name, code, pass ID or CEI reference. Tap a matching guest or enter an identifier and choose **Check code** to query the server directly.
- **Scan wristband** handles entry, exit, **Enter code** and **Brand scans**. On a device without NFC, use **Enter code**. If NFC is switched off, **Open NFC settings** opens device settings.
- **Tools** opens **Developer tools** from check-in or scanning. Choose **Server settings**, **Ticket cache & sync** or **Repair wristband**. The check-in menu also has **Quick Test MRZ**. Back returns to the screen you came from. After leaving Tools, restart NFC explicitly.
- **Ticket cache & sync** shows saved tickets, last sync, pending scans and rejected receipts. Clearing the cache requires confirmation. Use **Resume sync** to restart downloads. The scanner’s sync label is a shortcut to status and retry without cache deletion.

## Run

1. Install Android SDK 37 and use the included Gradle wrapper. The minimum device API level is 24.
2. Run the debug build on an Android device. Use **Enter code** for testing without NFC hardware.
3. Open **Tools → Server settings**, set the festival API address, test the connection, and save. Use a trusted network for the debug HTTP endpoint. The release build expects HTTPS.
4. Confirm the local ticket count before going offline. The cache survives restarts. Pending counts retry through WorkManager after leaving the scanner. Android may defer background jobs. Reopen the scanner for immediate recovery and check pending counts before clearing the snapshot at the end of the event. Check the last sync time and use **Sync now** to refresh and retry rejected receipts. Clearing the snapshot does not discard unsent receipts. Offline decisions can be stale and cannot confirm newly blocked or refunded tickets.

From this directory on Windows, run ` .\gradlew.bat assembleDebug testDebugUnitTest`. On macOS or Linux, run `./gradlew assembleDebug testDebugUnitTest`.

## RAW v2 rollout

Deploy the updated API and HTTPS gateway before issuing or repairing bands. Build both Android projects from this checkout so they share the codec in `shared/`. Build QuestsApp with `.\gradlew.bat -p QuestsApp assembleDebug`. Refresh the scanner snapshot before offline use.

Update **both** Gate and QuestsApp before rewriting profiles. Older readers reject the new multi-record layout. A plain ticket has no public destination. In QuestsApp, write the social link or emergency fields to the wristband. For a previously customized RAW band, re-save its profile in QuestsApp to publish it. Check free space first. Large profiles may require a larger tag.

QuestsApp can customize a formatted empty NDEF band, a points band, an older PASS or BP26 ticket, a signed legacy ticket matching its physical UID, or a RAW v2 band. Customization does not issue a ticket. Damaged RAW data, conflicting tickets, unrecognized formats and mismatched UIDs stop the write. Only use **Repair wristband** for a ticket already bound to that band.

In QuestsApp, open **Your wristband**, scan the band and choose **Customize**. Add emergency fields or a supported social profile. Tap **Save to wristband**, lift the band and hold the same band to the phone until the saved screen appears. The app verifies the write and releases NFC reader mode on that screen.

Lift the band and tap again against an unlocked NFC phone. A saved HTTPS link takes priority. The phone may ask before opening it. Clear the social field and save again to show medical text first. On Android with QuestsApp installed and launched at least once, choose QuestsApp if prompted to open NFC text. The offline viewer displays medical-first Hackstage bands only. Other phones may need an NFC text reader. Anyone nearby can read public fields. Medical details are never added to the URL.

## Issue a wristband

1. After checking the guest’s identity, choose **Match confirmed · Issue wristband**. Hold one blank band still during linking and writing. A formatted band can usually be verified in the same tap.
2. On **Tap the same band to verify**, lift the band away from the antenna, then tap it again. This is normal on the first write to an unformatted band. It can also happen if contact breaks. The phone checks the physical band ID and reads the full ticket without writing or binding again.
3. Hand the band to the guest only after **Wristband verified**. A different band leaves verification open. If the original band remains unreadable or shows a mismatch, use **Inspect or repair wristband** and return to check-in to verify the same band.
4. If the app closes or the server response is lost, check the dashboard and inspect the original band before issuing another. The server may have completed check-in even when the phone could not verify the write.

## NFC standby and wristband repair

The gate ignores NFC on its home screen, in settings, during manual entry and while displaying a scan result. Opening the wristband scanner enables one scan for 30 seconds. Tap **Pause scanning** to stop early. Lift the band and tap **Next guest** or **Start scanning** to arm it again. Each brand stamp also needs explicit confirmation.

1. Choose **Tools → Repair wristband → Inspect**. A damaged read or interrupted write also offers a direct shortcut. Hold one band still. Inspection reports the UID, NDEF support, capacity and ticket structure where available. It does not check the guest in or increment the scan count.
2. Verify the pass shown against the dashboard. Lift the band, select **Confirm repair** and tap the same band again. Review the byte count, visits, extra fields and face status. The app checks the binding and original data again before writing and verifying. It can recover a damaged signature if the restored bytes validate the original checksum. Conflicting tickets, uncertain data or insufficient storage stop the write. Repair can restore an enrolled face but cannot create one from a thumbnail.
3. Wait for verification. After formatting, inspect again to verify the new ticket. If a band is read-only, too small or physically damaged, take it to the desk for replacement. Resolve conflicting or inactive bindings in the dashboard.

Deploy the updated API and HTTPS gateway together. Without the repair endpoint, local diagnostics remain available and writes are blocked.

## Read an electronic ID

1. Choose **Scan ID**. The app looks up the document before asking for a ticket. A matching eligible prechecked ticket goes to review. For a new guest, scan an issued Fresh QR when prompted. Frame the printed MRZ lines in the camera. The app checks the document number, birth date and expiry date against their check digits on the phone. **Tools → Quick Test MRZ** uses fictitious data and cannot unlock a real card.
2. When the NFC prompt appears, rest the phone’s NFC antenna over the ID and hold both still. The first authentication reply can take up to a minute. When no thumbnail is on file, keep the card in place while the portrait percentage advances. The app checks the document number read from the chip and skips the portrait when a thumbnail exists. If the lookup still fails after retrying, the app reads only the text. Recheck connectivity and rescan if the guest needs a first portrait.
3. If contact breaks, the reader starts one fresh NFC session using the same MRZ. Lift and replace the card if the phone is waiting for it. After a second interruption, choose **Retry NFC** to start again without the camera. If the printed values differ from the ones on screen, use **Rescan MRZ**. Ticket lookup runs after the chip read. A lookup error can be retried without reading the chip again.

## Optional one-to-one face comparison

The debug build supports the [InsightFace buffalo_l models](https://github.com/deepinsight/insightface/blob/master/server/docs/user-guide.md) for non-commercial research. From the repository root, run these commands with Python 3.11 or newer.

```powershell
python tools/prepare_face_models.py --non-commercial-research
.\gradlew.bat assembleDebug
```

The script checks the archive SHA-256 and extracts SCRFD and ArcFace R50 into the ignored `app/face-models/` directory. Release builds exclude these models. Install the updated [API and gateway](database/README.md) together on a trusted isolated network.

For advance enrollment, use an unbound PRECHECKED ticket and the HTTPS gateway. Read the electronic ID and compare the guest with the saved portrait. With consent, select **Match confirmed · Pre-check in with consent**. Wait for confirmation and tap **Done**. The phone generates the embedding from the displayed server thumbnail. The ticket stays PRECHECKED without a wristband.

1. At entry, read the electronic ID again. When the document matches and the server confirms the photo, the reader skips downloading the portrait from the chip. Compare the guest with the displayed photo. With consent, choose **Match confirmed · Use saved embedding**. The server encrypts the saved reference for this band. For first-time enrollment choose **Match confirmed · Enroll and issue band**. The ordinary **Match confirmed · Issue wristband** action skips enrollment.
2. Hold a formatted, writable NTAG215 or larger still until verified. If prompted, lift and re-tap that same band to verify it.
3. Scan the enrolled band, choose **Check face** and frame one consenting guest in the rear camera. The camera compares automatically as soon as it detects one face. It stops after one comparison or 30 seconds without a usable frame. The phone sends a quantized vector over HTTPS and discards the frame. The comparison requires the server. It provides no liveness detection. Always review the ID manually.

For emulator tests, place two different synthetic portraits at `app/face-test-assets/sample1.jpg` and `sample2.jpg`. Use the `faceFixture=true` instrumentation argument only with a fresh seeded test gateway at `https://127.0.0.1:18443`. This binds PASS-0001. Use `emptyCamera=true` only with an empty emulated camera and camera permission granted.

## Use the mDNS gate

The default endpoint is `https://hackstage-gate.local:8443`. If Android cannot resolve this hostname on the hotspot, the client tries 10.59.92.224 with the same hostname and certificate checks. For a self-signed debug server, verify the SHA-256 fingerprint with the operator and copy **only** the public certificate to the workstation. In the database directory with its virtual environment active, generate the ignored debug configuration before building.

```sh
python -c "from gate_proxy import configure_android, Path; configure_android('hackstage-gate.local', Path('gate-public.pem'))"
```

Open **Tools → Server settings**, confirm the HTTPS address and tap **Save**. The app does not send a photo key. Deploy the updated API and HTTPS gateway together. An older gateway may reject photo requests even when its health check succeeds. Release builds use platform trust.

See [API_HANDOFF.md](API_HANDOFF.md) for request examples, cache behavior, error codes, and seeded test cases.

## Printed portraits for non-CEI check-in

After scanning the MRZ or confirming a document manually, validate the ticket online. If the matching ticket has no photo, ask for consent and choose **Capture ID portrait**. Flip the ID if needed, frame only the printed photo and tap **Capture portrait**. Check the crop for glare, other faces and visible document text. Choose **Retake**, **Cancel** or **Save with consent**.

The app detects the face locally and sends only the approved crop to the HTTPS ticket photo endpoint. It leaves existing photos intact. Compare the guest with the original ID before continuing.

## Queued face encoding

With consent, select **Queue face encoding with consent** after saving a printed portrait, or **Queue face encoding** on the ticket in Mission Control. Leave check-in open on a debug phone with the research models installed. Jobs are held on the server until a phone is available.

- Before issuance, wait on photo review for **Use saved embedding**. Alternatively issue a standard band immediately and sync it later.
- After issuance, wait for **Sync band** in Mission Control. Open **Inspect or repair wristband**, inspect the physical band and check the pass. Lift it, select **Confirm face sync** and tap the same writable band again. The encrypted record needs a formatted NTAG215 or larger with enough space for existing extras.
- If server confirmation is interrupted after writing, inspect the same band again while online. The server keeps the previous digest active until the phone confirms the new one. Refresh scanner caches before offline use.
