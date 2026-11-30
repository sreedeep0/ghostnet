# GhostNet interview preparation

Start with the [architecture map](ARCHITECTURE.md). Follow a text from `MainActivity.send` to `Router.send`, `Envelope.message`, and `RoomStore.save`. Then follow a sync through `Link.request` and `Link.respond`. On the recipient, read `Router.receive` from the block check through decryption and receipt creation. Finish by stepping through `MeshChecks.deliveryAndRestart`.

## Networking and Android

| Question | Answer |
| --- | --- |
| 1. What problem does GhostNet solve? | It exchanges short private messages between participating Android devices when the internet is unavailable. |
| 2. What makes this a mesh? | A participant can carry an envelope for another device. Sender and recipient do not need a direct link. |
| 3. Why choose Bluetooth Classic? | Android provides a bidirectional RFCOMM stream and a system pairing flow, so framing can operate on streams. |
| 4. How does discovery start? | `BluetoothMesh.scan` calls Android discovery. The receiver handles device-found events. |
| 5. Does discovery prove GhostNet is running on a device? | It indicates a Bluetooth radio was found. A GhostNet handshake and challenge prove that the service and keys are present. |
| 6. What happens when Bluetooth is off? | The app prompts through Android when starting. Switching Bluetooth off stops the running mesh service. |
| 7. What does Android pairing do? | It approves and establishes the Bluetooth link. The GhostNet contact fingerprint separately binds the application identity. |
| 8. What establishes a connection? | One phone opens an RFCOMM listener and the other dials the app’s service UUID. |
| 9. Why stop scanning before connecting? | Classic discovery is a heavyweight radio operation that can slow a new connection. |
| 10. How does the app stay active? | `MeshService` uses a user-started connected-device foreground service that owns the Bluetooth workers. |
| 11. Why might a phone still lose a link? | Radio interference, distance, OS restrictions and device-specific limits can break connections. |
| 12. How are workers closed? | The service closes listening and connected sockets, unregisters its receiver and shuts down its executors. |

## Protocol, storage and reliability

| Question | Answer |
| --- | --- |
| 13. What is a packet in this project? | A framed protocol unit carries a type and a bounded byte body. `Wire` encodes and checks the framing. |
| 14. Why does a stream need framing? | A stream read can return part of a write. A declared length tells the receiver when it has a complete frame. |
| 15. Where does Bluetooth fragmentation happen? | RFCOMM and the platform handle packet segmentation under the stream abstraction. |
| 16. How are oversized packets handled? | The decoder checks sizes before allocating, with caps on frame, record, text and inventory size. |
| 17. Why alternate requests and responses? | It prevents two devices from filling both socket buffers while both try to write a large batch. |
| 18. What is an inventory? | The set of UUIDs a peer says it currently stores. A sender can skip known records. |
| 19. How are message IDs generated? | Each envelope gets a random UUID. Receipts include the ID of the corresponding text message. |
| 20. What causes forwarding loops? | Neighbors can encounter the same record from different paths. Repeated contacts amplify the problem. |
| 21. How do you prevent duplicates in the UI? | The routing store checks the UUID and Room uses it as the message primary key. |
| 22. What does a hop limit do? | Every link crossing reduces a budget. A relay cannot keep forwarding exhausted records. |
| 23. Why does a destination accept a zero-hop envelope? | Zero means it arrived on the last permitted transfer. The destination can consume it. |
| 24. What is store-and-forward? | A peer keeps a record after disconnecting and offers it when a later neighbor can carry it onward. |
| 25. Why avoid shortest-path routing as the default? | A delay-tolerant device rarely has an up-to-date graph or a complete path at the moment of sending. |
| 26. What is the routing cost? | Per sync it filters O(N + R) records and IDs and sorts up to N eligible records in O(N log N). |
| 27. Why keep both expiry and deduplication? | Deduplication handles a repeated live record. Expiry bounds how long it consumes storage. |
| 28. What does Delivered mean? | The author got a valid signed receipt from the intended recipient for the original message ID. |
| 29. What happens while a recipient is gone? | The author and eligible peers keep a copy until reconnecting, expiry or capacity limits apply. |
| 30. Why make receive transactional? | Storing the envelope, inserting the history entry and queuing the receipt must succeed together. |
| 31. What preserves data after an app restart? | Room keeps contacts, chat and packet tables. The vault retains an encrypted identity under an Android Keystore key. |

## Cryptography and evidence

| Question | Answer |
| --- | --- |
| 32. Which data is encrypted end to end? | The private text is encrypted with a fresh AES-GCM key. Recipient and author identities and routing fields remain visible. |
| 33. How does only the recipient obtain that AES key? | The sender wraps the key with the recipient’s RSA public key using OAEP. |
| 34. What prevents a relay from forging a message? | The author’s ECDSA signature covers the header and payload. Verified public keys are bound to contact fingerprints. |
| 35. How do you verify that a radio peer controls its identity? | `Link.handshake` exchanges random challenges and verifies a signed, role-ordered transcript. |
| 36. What happens if a contact changes keys? | Its fingerprint changes. The new identity must be verified independently and does not overwrite the previous contact. |
| 37. What does Keystore protect? | A symmetric storage key seals private key material and chat text. The app decrypts them in memory when needed. |
| 38. Does the design provide forward secrecy? | No. A later compromise of the recipient’s static RSA private key can expose previously collected ciphertext. |
| 39. What is tested on the JVM? | Real framing over streams and the production router under simulated edges, loss, duplication, expiry and restart. |
| 40. What remains to be tested on phones? | Bluetooth pairing, real direct and relayed delivery, Room and Keystore behavior after restart, screen locking and range. |
| 41. Which metric reveals the cost of flooding? | The number of transfers versus delivered application messages shows replication overhead. |
| 42. What would you improve next? | Signed delivery hints that reduce relay retention, a more compact inventory and physical test coverage across phone models. |

## Exercises

1. Run the suite and add a scenario where A reconnects before B has met C. Confirm it stays queued or relayed until a signed receipt arrives.
2. Change simulator loss while keeping its seed fixed. Compare delivery ratio and transfer count.
3. Trace which envelope fields the signature protects and explain why the hop budget is outside the signature.
4. Compare two diagnostic logs from the three-phone test and identify evidence that A and C never opened a direct GhostNet link.
