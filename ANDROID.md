# Festival ticket scanner

Open the repository root in Android Studio. Check-in is the home screen. Choose **Wristband scanner** to enter read-only scanner mode. Android Back returns to check-in. Both screens share one API URL. The scanner checks a compressed local cache first and queries the API on a miss.

## Run

1. Install Android SDK 37 and use the included Gradle wrapper. The minimum device API level is 24.
2. Run the debug build on an Android device. Use **Cod manual** for testing without NFC hardware.
3. Tap the gear, set the festival API address, test the connection, and save. Use a trusted network for the debug HTTP endpoint. The release build expects HTTPS.
4. Confirm the local ticket count before going offline. The cache survives restarts. Clear it from the gear menu when the event ends.

From this directory on Windows, run ` .\gradlew.bat assembleDebug testDebugUnitTest`. On macOS or Linux, run `./gradlew assembleDebug testDebugUnitTest`.

## Read an electronic ID

1. Choose **Scan ID** or scan a ticket QR during registration. Frame the printed MRZ lines in the camera. The app checks the document number, birth date and expiry date against their check digits on the phone. **Quick Test MRZ** uses fictitious data and cannot unlock a real card.
2. When the NFC prompt appears, rest the phone’s NFC antenna over the ID and hold both still. The first authentication reply can take up to a minute. Keep the card in place while the portrait percentage advances.
3. If contact breaks, the reader starts one fresh NFC session using the same MRZ. Lift and replace the card if the phone is waiting for it. After a second interruption, choose **Retry NFC** to start again without the camera. If the printed values differ from the ones on screen, use **Rescan MRZ**. Ticket lookup runs after the chip read. A lookup error can be retried without reading the chip again.

See [API_HANDOFF.md](API_HANDOFF.md) for request examples, cache behavior, error codes, and seeded test cases.
