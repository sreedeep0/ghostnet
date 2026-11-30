# Demo guide

## 30-second version

GhostNet is a native Android messenger that runs over nearby Bluetooth connections. A phone can send a private message even when the recipient is temporarily out of range. An intermediate phone keeps an encrypted copy, forwards it when it meets the recipient, and can carry a signed receipt back. The routing engine and wire protocol run in JVM tests, including three-node partitions and relay restarts.

## Two-minute version

Start with one example. A needs to reach C, and both can meet B at different times. A encrypts the message for C and signs the envelope. When A and B connect, B advertises its known message IDs and downloads the missing envelope. B has a bounded queue and can store the packet across a restart. On a later connection B forwards it to C. C verifies A’s identity and decrypts the content. C signs a receipt which can travel back the same way. Explain the difference between a peer having a copy and delivery at C. Mention UUID deduplication, expiration and a decreasing hop budget. Finish with the measured simulator results and the physical tests actually run.

## Five-minute live demo

1. Open Settings on each phone and show distinct fingerprints. Confirm A and C have verified each other.
2. Turn mobile data and internet Wi-Fi off. Open Nearby and connect A and B. Show that C’s networking is stopped.
3. Send one text from A to C. Inspect B’s diagnostics and A’s copy status.
4. Stop A’s service and connect B with C. Show C’s message and B’s chat list.
5. Reconnect B with A. Show Delivered after the authenticated receipt reaches A. Compare connection logs and explain what the simulator verifies. If phones are unavailable, run the JVM checks and describe the simulated topology.
