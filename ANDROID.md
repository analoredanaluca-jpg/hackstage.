# Festival ticket scanner

Open the repository root in Android Studio. Check-in is the home screen. Choose **Wristband scanner** to enter read-only scanner mode. Android Back returns to check-in. Both screens share one API URL. The scanner checks a compressed local cache first and queries the API on a miss.

## Run

1. Install Android SDK 37 and use the included Gradle wrapper. The minimum device API level is 24.
2. Run the debug build on an Android device. Use **Cod manual** for testing without NFC hardware.
3. Tap the gear, set the festival API address, test the connection, and save. Use a trusted network for the debug HTTP endpoint. The release build expects HTTPS.
4. Confirm the local ticket count before going offline. The cache survives restarts. Clear it from the gear menu when the event ends.

From this directory on Windows, run ` .\gradlew.bat assembleDebug testDebugUnitTest`. On macOS or Linux, run `./gradlew assembleDebug testDebugUnitTest`.

See [API_HANDOFF.md](API_HANDOFF.md) for request examples, cache behavior, error codes, and seeded test cases.
