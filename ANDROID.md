# Festival ticket scanner

Open the repository root in Android Studio. Check-in is the home screen. Choose **Wristband scanner** to enter scanner mode. Android Back returns to check-in. Both screens share one API URL. Reading a wristband or looking up a ticket only displays details. For an active wristband, check the guest and choose **Scan in** or **Scan out** once. Choose **Bilet următor** to skip. Offline confirmations sync later. Tap the sync label for details. The scanner leaves the NFC payload unchanged. The scanner checks a compressed local cache first and queries the API on a miss.

## Run

1. Install Android SDK 37 and use the included Gradle wrapper. The minimum device API level is 24.
2. Run the debug build on an Android device. Use **Cod manual** for testing without NFC hardware.
3. Tap the gear, set the festival API address, test the connection, and save. Use a trusted network for the debug HTTP endpoint. The release build expects HTTPS.
4. Confirm the local ticket count before going offline. The cache survives restarts. Pending counts retry through WorkManager after leaving the scanner. Android may defer background jobs. Reopen the scanner for immediate recovery and check pending counts before clearing the snapshot at the end of the event. Check the last sync time and use **Sincronizează acum** to refresh and retry rejected receipts. Clearing the snapshot does not discard unsent receipts. Offline decisions can be stale and cannot confirm newly blocked or refunded tickets.

From this directory on Windows, run ` .\gradlew.bat assembleDebug testDebugUnitTest`. On macOS or Linux, run `./gradlew assembleDebug testDebugUnitTest`.

## RAW v2 rollout

Deploy the updated API and HTTPS gateway before issuing or repairing bands. Build both Android projects from this checkout so they share the codec in `shared/`. Build QuestsApp with `.\gradlew.bat -p QuestsApp assembleDebug`. Refresh the scanner snapshot before offline use.

Gate issues one binary RAW v2 record. The chip supplies the UID. Update all Gate readers and QuestsApp before enabling Instagram taps. Old readers reject the new two-record layout. Use Repair to upgrade legacy text tickets before editing.

In QuestsApp, scan the wristband, choose customization, unlock the demo social field if needed, select Instagram and enter an `@handle` or profile URL. Save and tap the same band again. Save an existing embedded Instagram link again to publish it. Clear the field and save to remove it. Gate stamping and Repair preserve the existing publication choice.

To test, leave both readers and tap the band against an unlocked NFC phone. Check that the phone offers the correct Instagram profile, then verify the ticket, points and visits in the apps. Phone settings can require confirmation. Medical fields, TikTok and Linktree stay inside the binary record. NFC tools can still extract unencrypted data.

## NFC standby and wristband repair

The gate ignores NFC on its home screen, in settings, during manual entry and while displaying a scan result. Opening the wristband scanner enables one scan for 30 seconds. Tap **Pauză NFC** to stop early. Lift the band and tap **Bilet următor** or **Scanează brățara** to arm it again. Each brand stamp also needs explicit confirmation.

1. Choose **Repair wristband** and **Inspect**. Hold one band still. Inspection reports the UID, NDEF support, capacity and ticket structure where available. It does not check the guest in or increment the scan count.
2. Verify the pass shown against the dashboard. Lift the band, select **Confirm repair** and tap the same band again. Review the byte count, visits, extra fields and face status. The app checks the binding and original data again before writing and verifying. It can recover a damaged signature if the restored bytes validate the original checksum. Conflicting tickets, uncertain data or insufficient storage stop the write. Repair can restore an enrolled face but cannot create one from a thumbnail.
3. Wait for verification. After formatting, inspect again to verify the new ticket. If a band is read-only, too small or physically damaged, take it to the desk for replacement. Resolve conflicting or inactive bindings in the dashboard.

Deploy the updated API and HTTPS gateway together. Without the repair endpoint, local diagnostics remain available and writes are blocked.

## Read an electronic ID

1. Choose **Scan ID**. The app looks up the document before asking for a ticket. A matching eligible prechecked ticket goes to review. For a new guest, scan an issued Fresh QR when prompted. Frame the printed MRZ lines in the camera. The app checks the document number, birth date and expiry date against their check digits on the phone. **Quick Test MRZ** uses fictitious data and cannot unlock a real card.
2. When the NFC prompt appears, rest the phone’s NFC antenna over the ID and hold both still. The first authentication reply can take up to a minute. When no thumbnail is on file, keep the card in place while the portrait percentage advances. A saved thumbnail lets the app skip this step.
3. If contact breaks, the reader starts one fresh NFC session using the same MRZ. Lift and replace the card if the phone is waiting for it. After a second interruption, choose **Retry NFC** to start again without the camera. If the printed values differ from the ones on screen, use **Rescan MRZ**. Ticket lookup runs after the chip read. A lookup error can be retried without reading the chip again.

## Optional one-to-one face comparison

The debug build supports the [InsightFace buffalo_l models](https://github.com/deepinsight/insightface/blob/master/server/docs/user-guide.md) for non-commercial research. From the repository root, run these commands with Python 3.11 or newer.

```powershell
python tools/prepare_face_models.py --non-commercial-research
.\gradlew.bat assembleDebug
```

The script checks the archive SHA-256 and extracts SCRFD and ArcFace R50 into the ignored `app/face-models/` directory. Release builds exclude these models. Install the updated [API and gateway](database/README.md) together on a trusted isolated network.

1. Read the electronic ID and compare the person with the displayed portrait. With the guest’s consent, select **Match confirmed · Enroll face with consent**. The app uses the chip photo when available, otherwise the saved ticket thumbnail after a matching chip read. The ordinary **Continue** action skips enrollment.
2. Hold a formatted, writable NTAG215 or larger still until verified. If contact breaks after binding, inspect and repair that same band.
3. Scan the enrolled band, choose **Verifică fața** and frame one consenting guest in the rear camera. The camera compares automatically as soon as it detects one face. It stops after one comparison or 30 seconds without a usable frame. The phone sends a quantized vector over HTTPS and discards the frame. The comparison requires the server. It provides no liveness detection. Always review the ID manually.

For emulator tests, place two different synthetic portraits at `app/face-test-assets/sample1.jpg` and `sample2.jpg`. Use the `faceFixture=true` instrumentation argument only with a fresh seeded test gateway at `https://127.0.0.1:18443`. This binds PASS-0001. Use `emptyCamera=true` only with an empty emulated camera and camera permission granted.

## Use the mDNS gate

The default endpoint is `https://hackstage-gate.local:8443`. If Android cannot resolve this hostname on the hotspot, the client tries 10.59.92.224 with the same hostname and certificate checks. For a self-signed debug server, verify the SHA-256 fingerprint with the operator and copy **only** the public certificate to the workstation. In the database directory with its virtual environment active, generate the ignored debug configuration before building.

```sh
python -c "from gate_proxy import configure_android, Path; configure_android('hackstage-gate.local', Path('gate-public.pem'))"
```

Open the gear, confirm the HTTPS address and tap **Salvează**. The app does not send a photo key. Deploy the updated API and HTTPS gateway together. An older gateway may reject photo requests even when its health check succeeds. Release builds use platform trust.

See [API_HANDOFF.md](API_HANDOFF.md) for request examples, cache behavior, error codes, and seeded test cases.

## Printed portraits for non-CEI check-in

After scanning the MRZ or confirming a document manually, validate the ticket online. If the matching ticket has no photo, ask for consent and choose **Capture ID portrait**. Flip the ID if needed, frame only the printed photo and tap **Capture portrait**. Check the crop for glare, other faces and visible document text. Choose **Retake**, **Cancel** or **Save with consent**.

The app detects the face locally and sends only the approved crop to the HTTPS ticket photo endpoint. It leaves existing photos intact. This step is optional and does not enroll a face template. Compare the guest with the original ID before continuing.
