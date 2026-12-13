# Hackstage Gate handover

Continue from `main` at `6b64d3b`. Read `AGENTS.md`, `ANDROID.md` and `API_HANDOFF.md` first. Check `git status -sb` and fetch origin before editing. Preserve any newer work.

## Installed build

On December 13, 2026, Gate debug (`ro.hackstage.checkin`) was installed and launched on the connected Xiaomi. The installed APK matched the local build by SHA-256. The packaged certificate and both face model files were verified. QuestsApp was not installed during this update. No live server changes or physical wristband writes were made.

Gate uses `https://hackstage-gate.local:8443` on the festival LAN. The server is a separate machine. Confirm its deployed API version before live testing. Keep certificates, model weights, databases and guest data out of Git. Use the bundled buffalo_l models only for the agreed non-commercial research demo.

## Code and behavior

- Gate lives in `app/`. Registration, MRZ-based electronic ID reading and repair are in `memelcscanare`. Wristband scans, offline caching and sponsor stamps are in `scannermemelc`. Entry and exit counts require volunteer confirmation.
- QuestsApp is a separate Gradle project under `QuestsApp/`. Its bracelet editor publishes an Instagram profile as the first NDEF URI record. The second record holds binary RAW v2. Without a published link, only the binary record is written.
- Both apps compile `shared/BandNdef.kt` and `shared/RawBand.kt`. Use the chip UID. Keep the public link outside the signed ticket, API and offline cache. Preserve it through stamps and repairs. NFC tools can extract unencrypted fields, including medical data.
- The server codec is in `database/raw_band.py`. The Instagram change requires no schema migration. Older Gate readers reject two-record bands, so update all readers before publishing links.

## Next physical test

Use a spare test band with synthetic data. With permission, install the matching QuestsApp build. Scan the band, open customization, unlock the demo social field if needed, save an Instagram handle and tap the same band again. Re-save an older embedded link to publish it.

Leave both readers and tap with an unlocked NFC phone. Check the profile URL or OS prompt. Verify Gate lookup, stamping, Repair inspection and QuestsApp points. Clear the handle, save and confirm the ticket still works. Physical tap behavior remains unverified.

## Reproduce checks

Run from the repository root in PowerShell with Android SDK 37 configured.

```powershell
.\gradlew.bat assembleDebug testDebugUnitTest lintDebug
.\gradlew.bat -p QuestsApp assembleDebug testDebugUnitTest
Push-Location database
.\.venv\Scripts\python.exe -B -m unittest -v test_management test_gate_proxy
Pop-Location
```

Previous checks passed 65 JVM tests, 23 emulator tests and 28 server tests. Gate lint reported 42 warnings and no errors. Emulator integration tests used a disposable loopback gateway and synthetic database. Restore the normal Gate server configuration before installing on a phone.
