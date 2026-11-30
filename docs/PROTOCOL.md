# Wire protocol v1

All multibyte integers are big-endian. A TCP-like byte stream is carried by a secure Bluetooth RFCOMM socket. RFCOMM and the OS segment the stream across Bluetooth packets. GhostNet frames complete protocol messages and reads the declared number of bytes, so partial stream reads need no application-level BLE fragment IDs.

A frame starts with four magic bytes `47 4e 45 54` (GNET), one version byte, one frame type, and a four-byte body length. The parser bounds the body to 32 KiB before allocating. In body fields, length-prefixed strings and arrays use unsigned 16-bit lengths. Text must be valid UTF-8. UUIDs are two 64-bit words.

| Type | Body |
| --- | --- |
| 1 HELLO | Contact card and 32-byte challenge |
| 2 PROOF | ECDSA signature over both role-ordered HELLO bodies and a domain label |
| 3 INVENTORY | 16-bit count followed by that many UUIDs |
| 4 RECORD | One-byte remaining hop budget followed by a length-prefixed envelope |
| 5 BATCH_END | Empty |

An empty batch terminator encodes as `47 4e 45 54 01 05 00 00 00 00`. An empty inventory encodes as `47 4e 45 54 01 03 00 00 00 02 00 00`.

Envelopes carry version, kind, UUID, creation time in milliseconds, author contact card, recipient fingerprint, payload and signature. A MESSAGE payload has a length-prefixed RSA-wrapped content key, a 12-byte AES-GCM nonce and ciphertext with tag. A RECEIPT payload is the UUID of the original message. Author signatures cover the header and payload. The remaining hop budget is outside that signature because relays modify it. Connections close on malformed frames, unexpected order or sync timeout.

The initiator requests a batch and then responds to the acceptor’s request. This order prevents both peers from trying to write a large batch before either reads. Each response sends up to 24 records and ends with BATCH_END.
