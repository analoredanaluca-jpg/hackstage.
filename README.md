# Gate and Quests

Two Android apps share one NFC wristband. **Gate** is for festival staff. **Quests** is for attendees.

| App | What you can do | Get started |
| --- | --- | --- |
| [Gate](app/) | Check in guests, issue wristbands, record entry and exit, and stamp booth visits. | [Start the API](#1-start-the-dashboard-and-api) and [try the scanner without NFC](#check-a-ticket-without-nfc). |
| [Quests](QuestsApp/) | Complete challenges, collect booth XP, claim rewards and customize a wristband. | [Build the app](#2-build-the-android-apps) and [explore quests without a band](#explore-quests-without-a-band). |

To see both apps working together, [follow one wristband](#follow-one-wristband) from check-in through a booth visit. Gate writes the stamp and Quests reads it to award credit.

[Quick start](#quick-start) · [Try the demo](#try-the-demo) · [How it works](#how-it-works) · [Repository map](#repository-map) · [Tests](#tests) · [Troubleshooting](#troubleshooting)

For a browser-only demo, [start the dashboard](#1-start-the-dashboard-and-api) with Python 3.14. For physical testing, use an NFC phone and a spare writable NTAG215 or larger. Stored portraits require the [HTTPS gateway](database/README.md#android-https-gate-proxy).

> [!IMPORTANT]
> Use synthetic guests, disposable data and spare bands. The demo can register codes without an external issuer. The scanner gateway has no device accounts and allows thumbnail access without credentials. Keep it off public networks.

## Quick start

For **Gate**, follow all three steps. For **Quests** alone, skip to [step 2](#2-build-the-android-apps). The dashboard and API support Gate. Quests can run without either service.

### 1. Start the dashboard and API

Run **one** of the following from the repository root. Choose an unused database filename. The initializer adds seven sample tickets, three quests and a bound demo wristband. FastAPI serves the dashboard directly.

**Windows PowerShell**

```powershell
Set-Location database
python -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r requirements-test.txt
$env:FESTIVAL_DB = "$PWD/demo.db"
.\.venv\Scripts\python.exe init_central_db.py
.\.venv\Scripts\python.exe -m uvicorn api:app --host 127.0.0.1 --port 8000 --no-proxy-headers
```

**macOS or Linux**

```sh
cd database
python3 -m venv .venv
. .venv/bin/activate
python -m pip install -r requirements-test.txt
export FESTIVAL_DB="$PWD/demo.db"
python init_central_db.py
python -m uvicorn api:app --host 127.0.0.1 --port 8000 --no-proxy-headers
```

Open the [dashboard](http://127.0.0.1:8000/) and find `PASS-0001` under **Tickets**. Check [health](http://127.0.0.1:8000/health), [API capabilities](http://127.0.0.1:8000/api/version) or the [interactive API reference](http://127.0.0.1:8000/docs).

Leave this terminal running. On later starts, set `FESTIVAL_DB` to the same file and run the Uvicorn command using the virtual environment. Without that variable the service opens `database/central.db` and runs migrations automatically.

### 2. Build the Android apps

Install Android Studio, Android SDK 37 and Platform Tools. Gate and Quests are separate Gradle projects. Open the repository root for Gate or [QuestsApp/](QuestsApp/) for the attendee app. Both builds need access to [shared/](shared/).

| App | Minimum Android API | Application ID | Debug APK |
| --- | --- | --- | --- |
| Gate | 24 | `ro.hackstage.checkin` | `app/build/outputs/apk/debug/app-debug.apk` |
| Quests | 26 | `com.example.questsapp` | `QuestsApp/app/build/outputs/apk/debug/app-debug.apk` |

For command-line builds, set `ANDROID_HOME` to the installed SDK or configure `sdk.dir` in each project's own `local.properties`. Quests does not inherit the root project's SDK setting. For a standard Windows SDK install, set `$env:ANDROID_HOME = Join-Path $env:LOCALAPPDATA 'Android\Sdk'` in the build terminal. Use a compatible JDK such as Android Studio's bundled runtime.

In a **second terminal at the repository root**, run the commands for the app you want. On macOS or Linux use `./gradlew` in place of `.\gradlew.bat`.

```powershell
# Gate
.\gradlew.bat assembleDebug
# Quests
.\gradlew.bat -p QuestsApp assembleDebug
```

Run the debug variant from Android Studio or use the following with one connected test device. For multiple devices, use `adb -s SERIAL install -r APK_PATH` with the path above.

```powershell
adb devices -l
.\gradlew.bat installDebug
.\gradlew.bat -p QuestsApp installDebug
```

The optional **Bag Check** in Quests sends a photo to Google's Gemini API. To try it, set `GEMINI_API_KEY` in `QuestsApp/local.properties` before building. Use a disposable test key and a synthetic image. The key is embedded in the APK.

### 3. Connect Gate to the local API

1. With the API running and one test device connected, run `adb reverse tcp:8000 tcp:8000`. This forwards the device's loopback port to the development computer.
2. Open **Gate → Tools → Server settings**. Enter `http://127.0.0.1:8000`, tap **Test connection**, then **Save**. Both check-in and scanning use this address. Allow local network access if prompted.
3. Return home and choose **Scan wristband → Enter code**. Enter `PASS-0006` and tap **Check ticket**. An active wristband should appear. Use **Skip guest** to leave the counts unchanged.
4. After the demo, restore the previous server address and run `adb reverse --remove tcp:8000`.

This HTTP setup is for debug builds. For stored portraits and face comparison, [configure the HTTPS gateway](database/README.md#android-https-gate-proxy) before building Gate.

## Try the demo

### Check a ticket without NFC

These steps use the English labels. The scanner shows Romanian labels on phones set to Romanian.

On the Gate home screen, choose **Ticket lookup**, enter an identifier and tap **Check code** to check eligibility. Use **Scan wristband → Enter code** to check an existing band. These examples assume a fresh seed.

| Input | Expected result |
| --- | --- |
| `PASS-0001`, `BP26-PRE-0001` or `CEI-880001` | Same prechecked GA guest, eligible for a band |
| `PASS-0003` | Guardian verification required |
| `PASS-0004` | Prechecked VIP guest |
| `PASS-0006` | Already checked in with an active demo band. Use this guest for entry and exit. |
| `PASS-0007` | Refunded, admission denied |
| `PASS-NONEXISTENT-TEST` | Unknown ticket |

With `PASS-0006` open in the scanner, choose **Scan in** once, then **Next guest**. Look it up again and check today's count. Choose **Scan out** to record an exit. Looking up the guest alone never changes a count.

### Explore Quests without a band

In Quests, open **Quests** and select **Scavenger Hunt: Palm Trees** to see a photo challenge. It asks for three distinct photos. The demo checks for duplicate images locally. It does not verify the subject of each photo. Open **Rewards** to see what the current balance can buy and **My vouchers & claims** to review saved vouchers.

The [app's quest catalog](QuestsApp/app/src/main/java/com/example/questsapp/data/Models.kt) is defined in Kotlin. Seeding the API's sample quests does not replace this list.

### Follow one wristband

1. **Find a guest.** For the shortest path, use **Ticket lookup** with `PASS-0001`. To test registration from scratch, choose **Seed data → Fresh · New attendee** in the dashboard, open the new ticket and generate its QR. In Gate choose **Enter ID manually**, enter a unique synthetic document number, name and adult date of birth, and scan that QR when prompted. A matching prechecked document goes straight to review.
2. **Issue the band.** Compare the synthetic ID with the guest details. For the HTTP demo, choose **Match confirmed · Continue without sync** because portrait sync requires HTTPS. With a successful photo check, choose **Match confirmed · Issue wristband**. Hold a blank band still against the phone. Wait for **Wristband verified** before handing it over.
3. **Record admission.** Open **Scan wristband**, tap the band, check the guest and choose **Scan in**. Use **Scan out** when the guest leaves. Normal entry and exit scans leave the band unchanged.
4. **Visit a booth.** In Gate open **Scan wristband → Brand scans**, choose a named booth and tap the band to stamp it. Leave stamp mode before returning to admission.
5. **Collect credit.** Open **My wristband** in Quests and scan the same band. A recognized booth visit completes its quest. Scan again to check that the same booth earns no extra XP. **Add points** is a separate option for bands that carry points.
6. **Customize and recheck.** Choose **Customize**, add a test social link or synthetic emergency details, then **Save to wristband**. Lift and present the same band again. Return to Gate and verify that the guest and booth stamps still appear.

> [!NOTE]
> **Tap the same band to verify** is normal on a first write to an unformatted band. The server may already have linked the ticket. Lift and re-tap the original band so Gate can check its physical ID and full contents without writing or binding again. If verification remains unresolved, inspect the original band under **Tools → Repair wristband** and check the dashboard before issuing another. [Issuance and recovery](ANDROID.md#issue-a-wristband)

## How it works

```mermaid
flowchart LR
    Desk["Staff dashboard"] <-->|"HTTP on loopback"| API["FastAPI"]
    Gate["Gate Android app"] <-->|"HTTPS on the gate LAN"| Proxy["Gate gateway"]
    Proxy <--> API
    API <--> DB[("SQLite")]
    Proxy <-->|"Thumbnails"| DB
    Gate <-->|"Issue, verify, stamp"| Band["NFC wristband"]
    Band <-->|"Read visits, edit profile"| Quests["Quests"]
    Quests <--> Room[("Room on device")]
    Quests -->|"Optional bag photo"| Gemini["Gemini API"]
```

The diagram shows the LAN setup. The USB demo connects Gate directly to FastAPI. The band carries data between the apps even when they run on different phones.

### Gate tickets and admission

The dashboard can issue Fresh QR codes, add named attendees, search by pass or band, precheck guests and inspect admission records. A **Registered** ticket still needs precheck. A **Prechecked** ticket can be bound once eligibility checks pass. **Checked in** links the guest to an active physical band ID. A dashboard binding updates SQLite only. Use Gate to write a physical band.

The demo calculates age on **10 July 2026**. Guests under 15 are ineligible and ages 15–17 require guardian verification. Review the [event configuration and seed data](database/init_central_db.py) before adapting the project to another event.

### Gate offline scans and receipts

Gate saves a compressed ticket snapshot for the selected server. Check **Tools → Ticket cache & sync** before going offline. A cache miss triggers a server lookup. A disconnected phone may miss recent refunds, blocks or new check-ins.

Each confirmed direction creates a unique receipt. Gate retries the same receipt through WorkManager so a retry does not add another count. Daily totals use Europe/Bucharest time. After reconnecting, use **Sync now** and review pending and rejected scans. Clearing the ticket snapshot leaves unsent receipts intact. [Scanner sync and API contract](API_HANDOFF.md#incremental-scanner-sync)

### Gate identity and optional face comparison

Gate can read the printed machine-readable zone (MRZ), then use NFC to read an electronic ID. Manual ID entry is also available. A matching server thumbnail can skip the chip portrait download. With permission, Gate can upload and verify a missing chip portrait. For printed IDs, the operator reviews the crop before saving it. The scanner fetches stored photos on demand over HTTPS.

The optional research build supports consent-based advance enrollment. The ticket stays prechecked until issuance. At entry, staff can reuse a matching saved embedding, enroll for the first time or issue a band without face enrollment. Comparison requires the server and has no liveness detection. Staff must still check the original ID. The InsightFace models are for the non-commercial research demo and are excluded from release builds. See [model setup and enrollment](ANDROID.md#optional-one-to-one-face-comparison) and [identity storage](database/README.md#identity-data).

### Quests wristbands and rewards

- Both apps compile the [RAW v2 codec](shared/RawBand.kt) and [NDEF record handling](shared/BandNdef.kt). The signed ticket is the final record. The physical chip UID ties it to the band. Booth stamps and supported profile edits preserve that ticket.
- [Booth assignments](shared/Booth.kt) connect Gate stamps to Quests missions. Keep assignments stable while bands circulate. Stamping changes the band. The guest must read it in Quests to collect credit.
- Guests can complete quests, submit photo proof and exchange XP for vouchers. Room stores the local balance and rewards. The [rewards integration](QuestsApp/app/src/main/java/com/example/questsapp/di/AppModule.kt) uses `FakeRewardsRemote`. Voucher redemption is simulated. Unlocking the social link also uses a demo payment and makes no charge.
- **Public fields are readable by nearby NFC readers.** A published Instagram, TikTok or Linktree link takes priority on a normal phone tap. Without a link, emergency text can open in the offline medical viewer in Quests. Medical details stay out of the URL. [Profile formats and tap behavior](ANDROID.md#raw-v2-rollout)

## Repository map

| Path | What lives here |
| --- | --- |
| [Gate check-in](app/src/main/java/com/example/memelcscanare/) | Kotlin, Jetpack Compose, CameraX, ML Kit, JMRTD, Scuba, ONNX Runtime, registration, writing and repair |
| [Gate scanner](app/src/main/java/com/example/scannermemelc/) | Entry and exit, booth stamps, OkHttp, ticket cache, WorkManager, developer tools and shared UI |
| [Quests](QuestsApp/app/src/main/java/com/example/questsapp/) | Compose navigation, quests, wristband editor, bag check, Koin, Room, ZXing and Media3 |
| [Shared Kotlin](shared/) | Band encoding, public records and booth definitions |
| [API](database/api.py) and [schema](database/init_central_db.py) | Python, FastAPI, Uvicorn, SQLite, admission, scanner sync and migrations |
| [Dashboard](database/app/) | HTML, CSS and JavaScript served by the API |
| [Networking](database/README.md#lan-access-through-caddy) | Optional Caddy dashboard proxy, separate [HTTPS scanner gateway](database/gate_proxy.py) and [Linux startup script](database/start-gate) |
| [Tools](tools/) and [sample QR codes](test-qr/) | Research model setup and manual test inputs. Check the selected database for matching passes. |

## Tests

From the repository root, run the Android checks for the affected projects. Run both when changing shared wristband code.

```powershell
.\gradlew.bat assembleDebug testDebugUnitTest lintDebug
.\gradlew.bat -p QuestsApp assembleDebug testDebugUnitTest
```

With a test device or emulator connected, run `.\gradlew.bat connectedDebugAndroidTest` or `.\gradlew.bat -p QuestsApp connectedDebugAndroidTest`. Some Gate tests require an isolated seeded gateway, synthetic portraits or an emulated camera. Check the [fixture instructions](ANDROID.md#optional-one-to-one-face-comparison) before enabling them. Verify real reads, writes, contact loss and repair with a phone and spare bands.

Run the server and gateway tests from `database/` using the environment created above. These tests use isolated databases.

```powershell
.\.venv\Scripts\python.exe -B -m unittest -v test_management test_gate_proxy
```

On macOS or Linux with the environment activated, use `python -B -m unittest -v test_management test_gate_proxy`.

## Troubleshooting

| Symptom | What to check |
| --- | --- |
| Gate builds but Quests cannot find the SDK | Set `ANDROID_HOME` for the terminal or open `QuestsApp/` in Android Studio to configure its SDK. |
| Dashboard loads but Gate cannot connect | Verify the saved URL, port forwarding and selected device. On a LAN, check the firewall, local network permission and mDNS resolution. Testing an address does not save it. |
| Health check passes but photos fail | Check that the API and gateway use the same SQLite file and compatible versions. Use HTTPS and rebuild the debug APK after changing its trusted certificate. |
| The band is already linked after a write interruption | Inspect the band and current binding before retrying. Repair needs an existing eligible binding. Clearing a band is destructive. |
| An older reader rejects a customized band | Update both apps from the same checkout. Check the record layout and free space before attempting another write. |

## Deployment and further reading

Back up SQLite before upgrades. Keep `FESTIVAL_SIGNING_KEY` stable if configured. Otherwise the RAW signer uses the persistent key in the database. Changing keys invalidates existing signatures. Protect databases, backups, credentials, portraits, models and `database/.proxy/` outside version control.

Deploy the API and scanner gateway together, check `/api/version`, update both Android apps and refresh Gate's snapshot before offline use. The default LAN address is `https://hackstage-gate.local:8443`. Release builds use platform certificate trust.

- [Gate operator guide](ANDROID.md) covers ID reads, issuance, repair and face workflows.
- [API handoff](API_HANDOFF.md) describes requests, validation, receipts and the binary format.
- [Backend guide](database/README.md) covers dashboard operations, gateways and persistent Linux deployment.
- [Repository guide](AGENTS.md) maps implementation files, conventions and change-specific tests.
