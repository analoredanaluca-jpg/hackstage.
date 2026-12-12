# Repository Guidelines

## Project Structure

Hackstage Gate has one Android module, `:app`. Under `app/src/main/java/com/example/`, `memelcscanare/` handles registration, electronic ID reads and wristband writing. `scannermemelc/` handles wristband scanning, ticket caching and the shared Compose theme. Android resources live in `app/src/main/res/`. Use `test-qr/` for sample ticket codes.

The FastAPI service lives in `database/api.py`. SQLite schema and migrations live in `database/init_central_db.py`. Dashboard HTML, CSS and JavaScript live in `database/app/`.

## Build and Local Development

Install Android SDK 37. Run the Gradle wrapper from the repository root in PowerShell. On macOS or Linux, use `./gradlew`.

- `.\gradlew.bat assembleDebug` builds the debug APK.
- `.\gradlew.bat installDebug` installs it on a connected device.
- `.\gradlew.bat testDebugUnitTest lintDebug` runs JVM tests and Android Lint.
- `.\gradlew.bat connectedDebugAndroidTest` runs instrumented tests on a device or emulator.

For a local dashboard, use Python 3.14 and a fresh demo database. Run these commands from the repository root.

```powershell
Set-Location database
python -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r requirements-test.txt
$env:FESTIVAL_DB = "$PWD/demo.db"
.\.venv\Scripts\python.exe init_central_db.py
.\.venv\Scripts\python.exe -m uvicorn api:app --host 127.0.0.1 --port 8000 --no-proxy-headers
```

## Coding Style

Use four spaces for Kotlin and Python. Follow Kotlin’s official style. Use PascalCase for classes and composables, camelCase for other Kotlin functions, and snake_case for Python functions and Android resource names.

## Testing

Place JUnit tests in `app/src/test/` and AndroidX device tests in `app/src/androidTest/`. Mirror the source package and name files `<Feature>Test.kt`. For scanner changes, cover cache hits, retries and duplicate counts. Verify physical NFC behavior on a phone.

From `database/`, run `.\.venv\Scripts\python.exe -m unittest -v test_management test_gate_proxy`. Name Python tests `test_*.py`. Use synthetic attendees and isolated databases. No minimum coverage percentage is configured.

## Commits and Pull Requests

Follow recent commits with an imperative subject such as `Prevent duplicate scans on retry`. In pull requests, describe the affected workflows, link relevant issues and list checks run. Include redacted screenshots for UI changes and deployment notes for API or schema changes.

## Security

Keep live databases, signing keys and `database/.proxy/` out of Git. Restrict the HTTPS gateway to a trusted scanner network because photo endpoints accept requests without credentials.
