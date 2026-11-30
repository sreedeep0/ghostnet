# GhostNet progress

The native Android text-messaging implementation is ready for physical-device validation. The app includes Bluetooth Classic discovery and links, verified contacts, encrypted private text, durable store-and-forward, signed delivery receipts, a foreground service and chat, nearby, settings and diagnostics screens.

## Verification

- The JDK and Gradle suites each passed all 32 core assertions. They cover framed messaging, relay restart, a partition, loops, duplicates, loss, hop limits and crypto checks.
- The hosted Android build passed lint and assembled a signed debug APK. The [Android 15 emulator run](https://github.com/sreedeep0/ghostnet/actions/runs/46422394329) passed all three Room and Keystore tests and launched the app. The APK and validation artifacts are attached to that run.
- The [benchmark report](docs/BENCHMARKS.md) records all measured cases, including the unreachable topology and the in-budget 50-node topology.
- Real-phone discovery, connection, relaying, screen lock, range, battery use and reconnect validation are pending.
- Groups, file transfers, QR contact exchange and other transports are future work.

## Continuation

Install the debug APK from the latest verified build and follow [the three-phone test](docs/PHYSICAL_DEVICE_TESTS.md). Use the Diagnostics connection log to verify the topology. For a local build, use JDK 17 and SDK platform 35 with build-tools 35.0.1, then run `./gradlew :core:verifyMesh :app:lintDebug :app:assembleDebug`.
