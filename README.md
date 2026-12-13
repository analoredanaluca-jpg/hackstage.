# Hackstage Gate

One Android app handles attendee registration, wristband writing and wristband scanning. The FastAPI dashboard and both Android modes share the same SQLite database. The separate QuestsApp archive is unchanged.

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
3. In a second terminal run `adb reverse tcp:8000 tcp:8000`. Open **Tools → Server settings**, set **Server address** to `http://127.0.0.1:8000` and tap **Test connection**, then **Save**. The scanner shares this address. Remove the forwarding after the demo with `adb reverse --remove tcp:8000`.
4. Choose **Ticket lookup** and enter PASS-0001, then choose **Check code**. Confirm the photo check using a synthetic document, then hold a blank wristband against the phone. If prompted, lift and re-tap the same band. Wait for **Wristband verified**.
5. Return home and select **Scan wristband**. Wait for sync, then tap the same band. The scanner resolves its physical UID to the active pass. Use Android Back to return.
6. In the dashboard choose **Seed data → Fresh**, open the new ticket and generate its QR. In the gate choose **Enter ID manually** and enter a unique synthetic document number, name and adult date of birth. When prompted, scan the issued QR and confirm the details. A matching prechecked document goes straight to review.
7. Try PASS-0003 for guardian verification, PASS-0006 for an already bound pass and PASS-0007 for a refund.

## Portraits

For the LAN demo follow the [HTTPS gate proxy setup](database/README.md#android-https-gate-proxy) before building the APK. It generates a debug-only certificate for the server IP.

Both scanners share the HTTPS address under **Tools → Server settings**. The gate photo endpoints require no credentials. Keep this gateway on a restricted scanner network. Anyone who can reach it can view a thumbnail or add one to a ticket without a photo.

The app checks for a thumbnail during ID authentication. A matching record with a thumbnail skips the chip photo read. If the check fails, the app reads the chip portrait and checks the server again before storing anything. A matching ticket and a missing thumbnail trigger automatic upload and verification. Use this flow only with permission to store the portrait. The operator must still confirm the visual match before binding a band. The wristband scanner fetches the saved photo on demand. HTTP demo mode permits local comparison only.

## Verification

Run the Android checks at the repository root with `./gradlew testDebugUnitTest assembleDebug`. In database with the virtual environment active, run `python -m unittest -v test_management`. The latter creates an isolated database and tests registration through active wristband lookup.

The API binds the wristband before the device finishes the NFC write. A [verification tap](ANDROID.md#issue-a-wristband) only reads the same band. If verification remains unresolved, inspect it and check the dashboard before retrying. Keep the demo server private. The demo endpoints, offline cache and photo routes need production access controls before using real attendee data.
