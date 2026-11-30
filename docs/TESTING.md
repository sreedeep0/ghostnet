# Testing

Run `./gradlew :core:verifyMesh :app:lintDebug :app:assembleDebug` from the repository root. On Windows use `.\gradlew.bat`. The Actions build runs the same checks and uploads the debug APK after a successful build.

The JVM suite tests bounded framing and partial reads, actual bidirectional wire sessions over test streams, contact cards, encryption, signature tampering, wrong-recipient rejection, relay privacy, end-to-end receipts, duplicate suppression, loops, hop limits, expiration, blocked identities, queue bounds and recovery after a simulated relay restart.

To run the core without Gradle on Windows PowerShell:

```powershell
New-Item out/core -ItemType Directory -Force | Out-Null
$sources = @(Get-ChildItem core/src -Recurse -Filter *.java | ForEach-Object FullName)
javac --release 17 -d out/core @sources
java -cp out/core net.ghostnet.core.MeshChecks
java -cp out/core net.ghostnet.core.MeshChecks benchmark
```

The simulated restart keeps its test store when recreating the router. Run `./gradlew :app:connectedDebugAndroidTest` with an emulator or phone connected to exercise the Android Room and Keystore implementation. The test suite opens a temporary database, checks persistence after reconnecting to that database, verifies rollback, and tests vault encryption against the wrong associated-data scope.

Use the [physical-device checklist](PHYSICAL_DEVICE_TESTS.md) to measure radio behavior and validate Android permissions, relaying and service behavior on real phones.

The [Android 15 emulator run](https://github.com/sreedeep0/ghostnet/actions/runs/46422394329) completed all three storage tests and launched the signed APK. The [validation artifact](https://github.com/sreedeep0/ghostnet/actions/runs/46422394329/artifacts/15380261802) contains the test report and a screenshot of the setup screen.
