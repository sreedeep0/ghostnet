# Architecture

The `core` Java library owns protocol framing, identities, authenticated envelopes and routing. Android supplies a `MeshStore` implementation and RFCOMM streams. The simulator gives the same `Router` an in-memory store, a virtual clock and synthetic connections. It runs only from the test source set.

```mermaid
flowchart TD
    UI["Chats, Nearby, Settings"] --> Router["Router"]
    Service["Android foreground service"] --> Bluetooth["Bluetooth RFCOMM transport"]
    Bluetooth --> Link["Framed link and sync"]
    Link --> Router
    Router --> Store["Room chat and packet store"]
    Store --> Vault["Android Keystore vault"]
```

The Android service owns the listener and live sockets. One worker per link reads and writes bounded rounds. `Router` serializes decision-making and uses a store transaction for accepting a local message and producing its receipt. The transport and Android screens never advance a message to Delivered on their own.

Room v1 has packets indexed by creation time, conversations represented by contacts and messages, and indexed history per contact. There is no older released schema to migrate. Preserve the v1 schema and use a tested Room migration for future revisions.
