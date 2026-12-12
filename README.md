# Hackstage Gate

One Android app handles attendee registration, wristband writing and read-only wristband scanning. The FastAPI dashboard and both Android modes share the same SQLite database. The separate QuestsApp archive is unchanged.

## Run a local demo

Use synthetic data and a spare writable NTAG215. The demo registration endpoint accepts new ticket codes without an external ticket issuer. Do not use this configuration for live admission.

1. From the repository root, start the API with a fresh demo database. The commands below use Python 3.14 on Linux or macOS. See [database setup](database/README.md) for Windows.

```sh
cd database
python3 -m venv .venv
. .venv/bin/activate
python -m pip install -r requirements-test.txt
export FESTIVAL_DB="$PWD/demo.db"
python init_central_db.py
python -m uvicorn api:app --host 127.0.0.1 --port 8000 --no-proxy-headers
```

2. Open http://127.0.0.1:8000 on the development computer. Open the repository root in Android Studio with SDK 37. Run the debug variant on a connected phone.
3. In a second terminal run `adb reverse tcp:8000 tcp:8000`. Set **API Base URL** to `http://127.0.0.1:8000` and tap **Ping**. The scanner shares this address. Remove the forwarding after the demo with `adb reverse --remove tcp:8000`.
4. Choose **Manual / Ticket Lookup** and enter PASS-0001. Confirm the photo check using a synthetic document, then hold a blank wristband against the phone until the write finishes.
5. Return home and select **Wristband scanner**. Wait for sync, then tap the same band. The scanner resolves its physical UID to the active pass. Use Android Back to return.
6. For a new registration choose **New attendee**, scan [PASS-9999](test-qr/PASS-9999.png), then choose manual document checking. Use a unique synthetic document number, name and adult date of birth. Review the details and register. New QR values are ticket codes and the database allocates the canonical pass ID. Existing pass IDs and ticket codes require the matching document.
7. Try PASS-0003 for guardian verification, PASS-0006 for an already bound pass and PASS-0007 for a refund.

## Portraits

For the LAN demo follow the [HTTPS gate proxy setup](database/README.md#android-https-gate-proxy) before building the APK. It generates a local photo key and a debug-only certificate for the server IP.

HTTP demo mode supports local chip review and manual comparison. Remote photo storage requires an HTTPS API endpoint and a server-side `FESTIVAL_PHOTO_KEY` supplied outside Git. Enter the key at photo review and tap **Load**. Confirm and save only with permission. The API reads and writes the dashboard's existing per-ticket JPEG XL thumbnail through GET and PUT on `/api/tickets/{pass_id}/photo`. A new ticket for the same person does not automatically inherit an earlier photo. The local dashboard can remove stored thumbnails.

## Verification

Run the Android checks at the repository root with `./gradlew testDebugUnitTest assembleDebug`. In database with the virtual environment active, run `python -m unittest -v test_management`. The latter creates an isolated database and tests registration through active wristband lookup.

The API binds the wristband before the device finishes the NFC write. If the write fails, check the dashboard before retrying. Keep the demo server private. The demo endpoints, offline cache and shared photo key need production access controls before using real attendee data.
