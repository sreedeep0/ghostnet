# Physical Android tests

Status pending. Record each device model, Android version, build SHA, test time and the result. Use three real phones labeled A, B and C. Give each a distinct display name in GhostNet. Set automatic date/time and disable mobile data and internet-providing Wi-Fi, leaving Bluetooth enabled.

| Test | Procedure | Expected result |
| --- | --- | --- |
| Install | Install the same debug APK on A, B and C | All three launch and create distinct fingerprints |
| Discovery | Make B discoverable, scan from A, then connect and accept pairing | A and B appear in each other’s connected list |
| Direct text | Verify the full fingerprints on A and B, then send in both directions | Each chat shows one message and the author eventually sees Delivered |
| Reconnect | Stop networking on B, send from A, start B again and reconnect | The message queues during disconnection and arrives after reconnection |
| History | Close the app, then reopen it on both phones | Contact, text and delivery state persist |
| Three active phones | Connect A to B and B to C, without establishing an A–C link | C receives the message and A sees a receipt relayed through B |
| Sequential encounters | Sync A–B with C off. Stop A networking, force-stop and relaunch B, then connect B–C. Later rejoin A–B | B carries an encrypted envelope across restart and later returns the receipt |
| Relay privacy | Open B’s chats and compare diagnostics during the A–C send | B shows forwarding activity and no A–C plaintext conversation |
| Screen lock | Leave the service active, then lock a phone during a link and repeat after unlocking | Record disconnects, reconnections and actual vendor behavior |
| Permissions | Deny or revoke Nearby devices, turn Bluetooth off, then restore them | UI reports the problem and manual restart functions |

For A–C messaging, first exchange contact cards through a trusted method and compare fingerprints on both ends. During the test, avoid pairing A and C or establish the setup in a prior run and clear the A–C remembered link using **Nearby → Disconnect** at both ends. Disable automatic reconnection if needed. Save the direct-connection logs from A and C and verify their only GhostNet neighbor during the test was B. For the sequential run, leave C’s service stopped during A–B and A’s service stopped during B–C. Take screenshots only after demonstrating the real flow.

Record discovery time, connection time, direct latency, elapsed time for the multi-hop run and any errors. File and group tests belong to future feature milestones.
