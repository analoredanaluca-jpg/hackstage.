# Gate and Quests

## Start here

This repository contains two Android apps with independent Gradle builds. Use **Gate** and **Quests** as their names in documentation and user-facing explanations. Keep the existing directory names, application IDs, package names and gateway hostnames in technical instructions.

| Working on | Start in | Verify |
| --- | --- | --- |
| [Gate](#gate-workflows) for festival staff | `app/` at the repository root | Check-in, issuance, scanning and the relevant API behavior |
| [Quests](#quests-workflows) for attendees | `QuestsApp/` | Missions, booth XP, rewards and wristband customization |
| [Shared wristband behavior](#shared-wristband-contract) | `shared/` and `database/raw_band.py` | Read and rewrite the same test band in both apps |
| [Gate services and dashboard](#api-storage-and-deployment) | `database/` | API contracts, migrations, gateway and browser workflows |

Gate writes booth visits to the band. Quests reads them and credits XP locally. The dashboard manages admission records. Quests uses a separate local rewards store and a simulated rewards service.

- Check `git status -sb` and the current branch before editing. Preserve existing changes. Fetch origin when reconciling branches. Treat hashes, device installs and past test counts in [HANDOVER.MD](HANDOVER.MD) as historical observations.
- Read [README.md](README.md) for the demo, [ANDROID.md](ANDROID.md) for volunteer workflows, [API_HANDOFF.md](API_HANDOFF.md) for protocol details and [database/README.md](database/README.md) for administration, networking and deployment.
- Check current source and tests when documents disagree. In particular, older examples describe only a single Instagram record before the ticket. Current readers support an optional public URL and medical text together.
- Keep changes scoped to the requested workflow. Update the relevant guides when labels, routes, formats, prerequisites or operating steps change. Never assume a local build has been installed or a remote server has been updated.

## Repository map

| Location | Responsibility |
| --- | --- |
| `app/` | Gate, the root Gradle build's single Android module `:app`. Application ID `ro.hackstage.checkin`, minimum SDK 24. |
| `app/src/main/java/com/example/memelcscanare/` | Check-in launcher, document reads, portrait review, ticket registration, band issuance, repair and face verification. |
| `app/src/main/java/com/example/scannermemelc/` | Entry and exit scanner, sponsor stamps, networking, offline cache, scan receipts, developer tools and shared UI. |
| `QuestsApp/` | Quests, an independent Gradle project with its own `:app`, application ID `com.example.questsapp`, minimum SDK 26. Source starts at `QuestsApp/app/src/main/java/com/example/questsapp/`. |
| `shared/` | Kotlin package `ro.hackstage.band`. Both app builds include this directory through their main source sets. |
| `database/` | FastAPI, SQLite, dashboard, API gateway, seeding, migrations and Python tests. |
| `tools/prepare_face_models.py` | Optional local research model preparation. |
| `test-qr/` | Sample ticket codes for manual testing. |

The two Gate packages each contain a `MainActivity.kt`. Check the package before editing. Use the source directories above even when local archives or extra copies exist. Avoid editing generated code in build outputs, Gradle caches, virtual environments or proxy configuration.

## Build and run

Use Android Studio with SDK 37. Both apps target API 37 and compile Java source at level 11. Use a Gradle-compatible JDK such as Android Studio's bundled runtime. Each project has its own settings, build scripts and `gradle/libs.versions.toml`. At this revision the projects use Android Gradle Plugin 9.5.3 and Kotlin 2.2.10. Check version catalogs and module dependencies before changing versions.

Run from the repository root in PowerShell. On macOS or Linux substitute `./gradlew` for `.\gradlew.bat`. The root wrapper accepts `-p QuestsApp` to select the Quests build. Set `ANDROID_HOME` or configure `sdk.dir` separately in each project's `local.properties`.

```powershell
# Gate
.\gradlew.bat assembleDebug testDebugUnitTest lintDebug
.\gradlew.bat assembleDebugAndroidTest
.\gradlew.bat connectedDebugAndroidTest

# Quests
.\gradlew.bat -p QuestsApp assembleDebug testDebugUnitTest lintDebug
.\gradlew.bat -p QuestsApp connectedDebugAndroidTest
```

Connected tests need a device or emulator. Check `adb devices -l` before installing. With one intended target use `.\gradlew.bat installDebug` or add `-p QuestsApp`. With multiple devices select one explicitly using `adb -s SERIAL install -r APK_PATH`. Each debug APK is under its project root at `app/build/outputs/apk/debug/app-debug.apk`. Unit reports live under `app/build/reports/tests/` and lint results under `app/build/reports/`.

### Local API and dashboard for Gate

Use Python 3.14 and a fresh disposable database. Check that the selected filename is unused before initializing. Run from the repository root in a dedicated PowerShell terminal.

```powershell
Set-Location database
python -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r requirements-test.txt
$env:FESTIVAL_DB = "$PWD/demo.db"
.\.venv\Scripts\python.exe init_central_db.py
.\.venv\Scripts\python.exe -m uvicorn api:app --host 127.0.0.1 --port 8000 --no-proxy-headers
```

- Open [the dashboard](http://127.0.0.1:8000/) or [interactive API docs](http://127.0.0.1:8000/docs). Check `/health` and `/api/version`. The dashboard uses plain HTML, CSS and JavaScript served by FastAPI without a separate frontend build.
- For a USB or emulator debug demo, run `adb reverse tcp:8000 tcp:8000` in a second terminal. In Gate choose **Tools → Server settings**, enter `http://127.0.0.1:8000`, test and save. Remove forwarding with `adb reverse --remove tcp:8000` and restore previous settings after testing. Phone loopback otherwise refers to the phone.
- Seeded examples include `PASS-0001` for eligible GA, `PASS-0003` for guardian review, `PASS-0004` for VIP, `PASS-0007` for refunded and `PASS-NONEXISTENT-TEST` for unknown. Confirm the fixture state before asserting outcomes. Issuing a band changes eligibility.
- Use the HTTPS gateway for photo and face workflows. A working health check alone does not establish access to those routes.

## Gate workflows

### Registration and identity

- Follow `memelcscanare/MainActivity.kt` for lifecycle and NFC routing, `CheckInModels.kt` for states, `CheckInViewModel.kt` for transitions, `CheckInScreen.kt` for rendering and `GateApiClient.kt` for requests.
- **Scan ID** starts document-first check-in. **Enter ID manually** supports visual checks. **Ticket lookup** searches by guest or identifier. A matching eligible prechecked ticket goes to review. A new guest needs an issued Fresh QR. Preserve age, guardian, duplicate binding and ticket status checks on the server.
- `CameraScanners.kt` uses CameraX and ML Kit for barcode and text recognition. Validate MRZ check digits locally. **Quick Test MRZ** uses fictitious data. Electronic chip access uses Android NFC, JMRTD, Scuba and a JPEG 2000 decoder. On contact loss retain the MRZ for the supported retry. A failed network lookup can be retried independently of the chip read.
- `PortraitReview.kt` and `PrintedIdPortrait.kt` handle visual review and optional printed photo capture. Obtain consent, crop to the portrait and avoid retaining full document images. A CEI reference is a lookup key, distinct from a CNP.
- Face enrollment is optional and requires consent and a formatted band with space. Normal issuance skips enrollment. Review `ArcFace.kt`, `FaceTemplate.kt`, `FaceVerificationActivity.kt` and `database/face.py` together. ML Kit detects faces and ONNX Runtime runs the local model. One-to-one comparison uses the server and provides no liveness detection. Keep manual identity review available.
- For the agreed non-commercial research demo only, run `python tools/prepare_face_models.py --non-commercial-research`. The InsightFace buffalo_l weights in `app/face-models/` are debug-only. Keep weights and test portraits out of Git and release artifacts.

### Issuance and repair

1. After identity review, start issuance with one blank writable band. `FestivalNfcController.kt` coordinates the tag connection. `BandWrite.kt` owns write and verification states. `BandWriteContent.kt` renders the next action.
2. Check capacity before binding. The ordinary RAW bind sends format 2, the hardware UID and available capacity. The unformatted path uses a conservative 48-byte allowance. The server may finish binding before the physical write completes.
3. A normal formatted write attempts live readback. A first format or uncertain write can require **Tap the same band to verify**. Lift and present the original band again. This step compares the UID and complete expected NDEF bytes locally. Never repeat the bind or write on a verification tap.
4. Only show **Wristband verified** after matching readback. Preserve verification on wrong-band, unreadable and mismatch cases. If the process or server response is lost, inspect the original band and dashboard before attempting another issue.
5. **Tools → Repair wristband** opens `BandRepairActivity.kt`. Check `BandRepair.kt` for inspection, migration, repair and clear behavior. Repair uses the current active binding, confirms the original band again and preserves supported extensions and sponsor visits. Never force migration over unreadable user data. Clearing a band is destructive and separate from clearing a phone's cache.

### Entry, exit and offline operation

- **Scan wristband** opens `scannermemelc/MainActivity.kt`. Reading and manual lookup are read-only. Require an active band and checked-in ticket for counting. **Scan in** or **Scan out** records one direction. **Skip guest** records none. **Next guest** rearms after confirmation. Sponsor stamps have separate confirmation.
- Keep NFC idle on the home screen, in settings, during manual input and on results. The scanner arms for one scan with a 30-second window. Preserve pause, restart, Back and missing/disabled NFC handling. See `NfcStandby.kt` and `ScannerControls.kt`.
- `FestivalApi.kt`, `GateHttp.kt`, `ScannerRoutes.kt` and `ServerVersion.kt` handle requests, network selection and compatibility. Check both the registration and scanner clients when changing server contracts.
- `TicketCache.kt` stores a server-specific ZIP snapshot in private no-backup storage. Index by pass ID, ticket code, CEI reference and chip UID. Compression provides no confidentiality. RAW matches require the physical UID, pass and signed prefix digest. Missing or stale digests require a live lookup.
- Honor cached denials. A miss can query the API during refresh. Retry transient failures, avoid retrying definitive denials or unknown tickets. Use the opaque cursor from `GET /api/tickets?since=0`. Apply updates and deleted IDs, replace on a full response and publish the cursor with the complete snapshot. Retain the previous snapshot on failure.
- `ScanQueue.kt` and `ScanUploadWorker.kt` persist and retry confirmed receipts via WorkManager. Generate one UUID per confirmation. Retry the identical pass, direction, timestamp and UUID. Reusing an ID for a different action returns 409. Preserve server separation and pending receipts across cache deletion. Rejected receipts need review and explicit retry.
- Counts follow Europe/Bucharest. Keep historical aggregate counts distinct from daily IN and OUT totals. Offline decisions can be stale. Check pending and rejected counts before switching servers or closing an event.

### Gate UI conventions

Keep guest tasks on the home screen and maintenance under **Tools**. `DeveloperTools.kt` and `SyncControls.kt` expose server settings, cache, sync and repair. Keep contextual recovery links near failures. Distinguish reading, linking, writing, verifying, saved locally, recorded and rejected states. Avoid signaling success through color alone.

Use Compose, Material 3, ViewModel and coroutines. Check both packages' `ui/theme/` directories for the shared palette, typography and buttons. Preserve contrast in light and dark themes, readable labels, large touch targets and scrolling on compact displays. Scanner strings use English defaults in `app/src/main/res/values/strings.xml` and Romanian overrides in `values-ro/strings.xml`. Use resource IDs in localized UI tests.

## Quests workflows

| Area | Entry points and behavior |
| --- | --- |
| App startup | `QuestsApplication.kt`, `MainActivity.kt` and `di/AppModule.kt` configure Koin, Compose navigation and dependencies. |
| Quests | `QuestsViewModel.kt`, `QuestPointsConfig.kt`, `QuestsScreen.kt` and `ProofScreen.kt` handle missions, proof and XP. Check `syncBoothVisits` when changing stamp behavior. |
| Bracelet | `bracelet/BraceletNfc.kt`, `BraceletScreen.kt` and `WristbandCustomization.kt` read, edit and save profiles. Check capacity and confirm the same band. Preserve signed bytes and unrelated data. |
| Medical tap | `bracelet/MedicalTapActivity.kt`, the manifest and API-specific NFC resources handle validated medical-first messages offline. Never launch arbitrary tag URLs or render unvalidated tag text in this viewer. |
| Rewards | `rewards/` contains the catalog, repository, Room entities, DAOs, database, voucher codes and screens. KSP generates Room code. Koin currently supplies `FakeRewardsRemote`. Do not assume real server redemption or cross-device synchronization. |
| Bag check | `bagcheck/BagChecker.kt` calls Google's Gemini API via OkHttp. `QuestsApp/local.properties` supplies `GEMINI_API_KEY` to BuildConfig. The key is recoverable from a built APK. Use synthetic inputs for testing and keep credentials private. |
| Media and codes | Media3 ExoPlayer supports video. ZXing supplies barcode functionality. Check `HeroVideoBackground.kt`, `RewardsUiKit.kt` and `VoucherCodes.kt` for current usage. |

## Shared wristband contract

- Check `shared/RawBand.kt`, `shared/BandNdef.kt`, `shared/Booth.kt` and `database/raw_band.py` together. Use the physical chip UID in uppercase hexadecimal without separators. Never substitute a pass ID for the UID.
- RAW v2 uses big-endian fields and magic/version bytes `48 53 02`. The last NDEF record is the binary ticket with TNF_UNKNOWN. See [the layout](API_HANDOFF.md#raw-v2-card-layout) for lengths, flags, optional encrypted face data, signature, visit mask, extensions and checksum.
- The server signs the ticket prefix. Preserve it when modifying public fields or visits. CRC32 detects corruption and does not authenticate data. Keep signing and encryption secrets stable and server-side. Check the full encoded NDEF message against tag capacity.
- Use `readRaw` and the shared rewrite helpers for current envelopes. A plain band has one RAW record. A published HTTPS social URI precedes optional medical text, both before RAW. With medical text alone, medical dispatch comes first. The OS uses the first record. Validate record order, allowed destinations, public checksum and legacy variants. Keep public data outside the signed ticket and scanner cache. Never include medical details in a URL.
- Upgrade readers before publishing newer formats. Test plain, legacy, social-only, medical-only and combined profiles through both apps. Re-saving older embedded fields can publish them. Verify that removing public fields leaves a readable ticket. Treat public and unencrypted fields as readable by anyone nearby.
- `BrandCard.kt` stamps sponsor visits. Bits 0–62 are available and bit 63 is reserved. Current `Booth.kt` assigns 0 to AquaZero, 1 to Beach, Please! and 2 to Sponsor X. Keep assignments aligned with the dashboard while bands circulate. Quest IDs are `1000 + bit` and credit keys are `booth:<bit>`. Repeated scans must not award duplicate XP. Preserve the union of valid visits during repair.

## API, storage and deployment

- `database/api.py` serves FastAPI routes. Check `admin.py`, `admission.py`, `identity.py`, `face.py`, `raw_band.py` and `seed.py` for supporting logic. Schema and migrations belong in `init_central_db.py`. Exercise both clean initialization and upgrade paths on disposable data. Keep migrations compatible with existing tickets and receipts.
- `database/app/index.html`, `dashboard.css` and `dashboard.js` implement the dashboard. Test changed actions against an isolated API and reload to verify persistence. Keep dashboard field names and validation consistent with the server.
- See `requirements.txt` and `requirements-test.txt` for dependency pins. The stack includes FastAPI, Uvicorn, Pillow, JPEG XL support, tzdata, HTTPX, qrcode and cryptography.

| Operation | Routes and expectations |
| --- | --- |
| Compatibility | `GET /health` and `GET /api/version`. Compare `database/version.py` with Gate's Gradle constants and `ServerVersion.kt`. |
| Ticket lookup | `POST /api/validate` and `GET /api/band/{wristband_uid}` never count a scan. |
| Registration | `POST /api/tickets/register`, `POST /api/band/raw-bind` and the optional `raw-face-bind` route. Check ticket eligibility, UID, capacity and server response. |
| Scan confirmation | `POST /api/scans` accepts pass ID, IN or OUT, scan UUID and optional Unix time in seconds. No binding or check-in mutation. |
| Repair | `POST /api/band/raw-repair` restores the current eligible binding. `POST /api/band/clear` is a separate operation. Check legacy endpoints before changing compatibility. |
| Photos and faces | `POST /api/tickets/portrait-status`, `GET` and `PUT /api/tickets/{pass_id}/photo`, `POST /api/band/face-verify`. Preserve gateway restrictions. |
| Other API features | `POST /api/customize` and `POST /api/quests/complete` exist on the server. Check actual client wiring before assuming a screen calls them. |

At this revision Gate 2.2.0 requires server 2.1.0. API and gateway declare 2.1.0 and minimum Gate 2.0.0. Check deployed values separately. When changing a contract, review capability flags, version checks, gateway forwarding, both clients, dashboard, fixtures and rollout order. Deploy compatible API and gateway builds before rolling out dependent readers.

### Network troubleshooting

1. Check the saved address first. Both Gate modes use SharedPreferences file `scanner`, key `server`. A saved override takes precedence over the compiled default. **Test connection** checks the edited address. **Save** persists it.
2. The documented LAN address is `https://hackstage-gate.local:8443`. Verify mDNS, local network permission on API 37+, Wi-Fi or Ethernet routing, firewall rules and certificate trust from the phone.
3. `database/gate_proxy.py` is the Android HTTPS gateway. See `database/start-gate` for Linux operation. `database/proxy.py` and `Caddyfile` support Caddy LAN access. Follow [the deployment guide](database/README.md) for the chosen setup.
4. Debug builds can consume generated configuration under `database/.proxy/android` or a Gradle `gateConfigDir` override. Check the generated manifest, certificate and host before rebuilding. Debug HTTP and local trust settings must stay out of release builds.

## Testing checklist

Use four spaces in Kotlin and Python. Follow Kotlin official style. Use PascalCase for classes and composables, camelCase for other Kotlin functions and snake_case for Python functions and Android resources.

Place JUnit tests under each project's `app/src/test/` and AndroidX device tests under `app/src/androidTest/`. Mirror the package and name files `<Feature>Test.kt`. Use Compose UI tests or Espresso as appropriate. Python tests use `test_*.py` and isolated databases. No minimum coverage percentage is configured.

```powershell
Push-Location database
.\.venv\Scripts\python.exe -B -m unittest -v test_management test_gate_proxy
Pop-Location
```

Choose checks matching the changed behavior.

- **Gate UI** — Verify light and dark themes, long names, small screens, 150% font scale, Back, permission denial and absent NFC. Check English and Romanian scanner labels. Confirm that lookup, skip and opening Tools never increment counts.
- **Scanner** — Cover cache hits and misses, stale digests, offline decisions, interrupted refresh, server changes, retries, duplicate UUIDs, rejected receipts and daily direction totals.
- **NFC** — Run both Android suites for shared code changes and Python tests for codec changes. Cover unformatted first write, immediate readback, transport errors, wrong UID, mismatch, insufficient space, read-only tags, repair and preservation of extensions. Use a phone and spare writable bands with synthetic data for physical verification. Emulator tests alone cannot establish NFC behavior.
- **Quests** — Verify repeated booth taps, XP idempotency, voucher state, medical-first dispatch, URL priority and compatibility with Gate after edits and stamps.
- **Integration** — Inspect instrumentation assumptions before enabling `seeded`, `photoFixture`, `faceFixture` or `emptyCamera`. The seeded test targets the compiled default. Use a disposable service. Report skipped tests separately from passes. Document any missing device, server or fixture coverage.

## Privacy and delivery

- Keep live databases, personal data, IDs, photos, medical data, biometric material, signing keys, credentials, local properties, certificates, model weights and `database/.proxy/` out of Git. Avoid sensitive logs and use synthetic or redacted screenshots.
- Restrict the HTTPS gateway to a trusted scanner network. Photo endpoints accept requests without credentials. Keep administration and demo seeding private. Use an isolated database for experiments and never clear live tickets or wristbands as a test.
- Before committing, inspect the diff, staged paths and whitespace checks. Use imperative subjects such as `Prevent duplicate scans on retry`. Preserve unrelated work during merges. When publishing, verify the remote branch and commit.
- In pull requests describe affected workflows, link relevant issues and list checks run. Include redacted screenshots for UI changes and deployment, migration and compatibility notes for API, schema or band format changes.
