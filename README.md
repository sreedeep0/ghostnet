# GhostNet

GhostNet is a native Android messenger for nearby devices when internet service is unavailable. Phones connect over Bluetooth Classic. An intermediate phone can store an encrypted message and forward it when it meets another peer. A recipient-signed receipt travels back through the mesh and updates the sender’s chat.

## Install and run

Download `ghostnet-debug` from a successful [Android build](https://github.com/sreedeep0/ghostnet/actions), extract `app-debug.apk`, and open it on an Android 8.0 (API 26) or newer phone. Android may ask you to allow installation from the app used to open the APK.

For a local build, install JDK 17 and the Android SDK with platform 35 and build-tools 35.0.1. The first build downloads free Gradle and AndroidX dependencies. The installed app uses Bluetooth for messaging and requires no internet permissions.

```powershell
.\gradlew.bat :core:verifyMesh :app:lintDebug :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

On Linux, use `./gradlew`. Debug builds use the standard Android debug signing key. To distribute your own signed release, use Android Studio’s **Generate Signed Bundle / APK** flow and keep the keystore and passwords outside the repository.

1. Set a display name on each phone.
2. Open **Nearby** and start networking. Grant the Bluetooth permissions. Make one phone discoverable, then scan and connect from the other. Accept the system pairing prompt on both phones when it appears.
3. Tap the connected peer, select **Verify contact**, and compare both devices’ fingerprints with the fingerprints shown in **Settings**. Each side adds the other.
4. Open **Chats** and send a short text. With a temporary disconnect, the message stays queued and can sync after reconnection. Follow the [three-phone test](docs/PHYSICAL_DEVICE_TESTS.md) for forwarding.

## Source map

| Area | Source |
| --- | --- |
| Wire protocol and cryptography | `core/src/main/java/net/ghostnet/core/{Wire,Link,Peer,Identity,Envelope}.java` |
| Routing and storage contract | `core/src/main/java/net/ghostnet/core/{Router,MeshStore}.java` |
| Wireless transport and service | `app/src/main/java/net/ghostnet/app/{BluetoothMesh,MeshService,GhostRuntime}.java` |
| Persistent storage and key protection | `app/src/main/java/net/ghostnet/app/{GhostDatabase,RoomStore,Vault}.java` |
| Screens | `app/src/main/java/net/ghostnet/app/{MainActivity,Screens}.java` |
| Tests and simulator | `core/src/test/java/net/ghostnet/core/` |

The app uses Java 17, native Android Material 3 views, Room, Android Keystore and the platform Bluetooth RFCOMM APIs. The interface supports system, light and dark themes. The JVM checks exercise the protocol and routing without Android hardware. See the [testing guide](docs/TESTING.md) and [benchmark report](docs/BENCHMARKS.md) for the verified results. Real phone discovery, range, background behavior and multi-hop delivery require [physical validation](docs/PHYSICAL_DEVICE_TESTS.md).

[Architecture](docs/ARCHITECTURE.md) · [Wire protocol](docs/PROTOCOL.md) · [Routing](docs/ROUTING.md) · [Security](docs/SECURITY.md) · [Android limits](docs/ANDROID_LIMITATIONS.md) · [Demo](docs/DEMO_GUIDE.md) · [Interview prep](docs/INTERVIEW_PREPARATION.md) · [Resume](docs/RESUME.md)

This text messaging build covers direct and relayed private conversations. Group chats, attachment transfers, QR scanning and additional transports are future work.

The Android 15 emulator run launched the app and captured its setup screen. [Download the screenshot and test report](https://github.com/sreedeep0/ghostnet/actions/runs/46422394329/artifacts/15380261802).
