# Resume

**GhostNet · Offline Android mesh messenger**  
Java 17, Android SDK, Bluetooth RFCOMM, Room, Android Keystore, Gradle, GitHub Actions

- Implemented bounded store-and-forward routing with message inventory sync, UUID deduplication, TTLs and hop limits.
- Built a framed Bluetooth Classic transport with identity challenges, periodic resynchronization, connection deadlines and a user-controlled foreground service.
- Protected private message content with AES-GCM and RSA-OAEP, authenticated envelopes and receipts with ECDSA, and encrypted local chat text using an Android Keystore-backed vault.
- Verified framed messaging, relay restart, partitions and lossy delivery with a JVM simulator using the production routing engine. Cite its benchmark results as simulated results.

Describe any real-phone demonstration only after recording it in the physical test checklist.
