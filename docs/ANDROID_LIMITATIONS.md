# Android limitations

Bluetooth Classic RFCOMM supplies a bidirectional byte stream and Android system pairing. This avoids GATT MTU management and works without a Wi-Fi router. Three-phone operation still depends on the hardware and OS maintaining the relevant Bluetooth links. Sequential encounters can carry messages even when two simultaneous links are unavailable.

Android 12 and later ask for Nearby devices permissions. On Android 8 through 11, discovery requires location permission and may require the system Location switch. Android controls discoverability duration and may show pairing prompts on both phones. Find devices actively from Nearby, or pick a previously paired device. Remembered paired devices can reconnect after a bounded retry delay.

The user starts a connected-device foreground service from the app. Its notification provides a stop action when notification permission allows display. Bluetooth shutdown or revoked permissions can stop networking. Manufacturer background policies and Android force-stop can end the service. Start networking again after the app process is force-stopped or the device restarts. Range and power consumption require physical measurement.

Reference the [Android Bluetooth connection guide](https://developer.android.com/develop/connectivity/bluetooth/connect-bluetooth-devices), [Bluetooth permission guide](https://developer.android.com/develop/connectivity/bluetooth/bt-permissions) and [foreground-service types](https://developer.android.com/develop/background-work/services/fgs/service-types).
