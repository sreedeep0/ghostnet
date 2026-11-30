# Store-and-forward routing

Each peer keeps at most 512 active records for 24 hours. Relayed records stop consuming capacity at 448, reserving space for addressed traffic and receipts. The app accepts short messages up to 4,096 UTF-8 bytes. A new message has a six-hop budget. Each transmission reduces the remaining value by one. A destination can accept the final hop with zero remaining.

In a sync round, the receiver advertises the UUIDs it has. The sender filters records already present on the receiver, blocked identities, locally delivered messages and exhausted hop budgets. Eligible records are ordered by direct destination, receipt priority and then creation time. Relays keep a copy while a viable route is unavailable. Timers, bounded batches and retries limit per-link traffic.

```mermaid
sequenceDiagram
    participant A as Sender
    participant B as Relay
    participant C as Recipient
    A->>B: Store encrypted envelope
    B->>C: Forward when a link is available
    C->>C: Verify sender and decrypt
    C->>B: Return recipient-signed receipt
    B->>A: Forward receipt on next contact
```

UUID checks make processing idempotent. An inventory only indicates that a peer reports possession. Delivered requires a signed receipt tied to an original local message and its intended recipient. A copy can still be forwarded to other nodes before they learn about delivery. After expiry it is pruned.

With `N` local records and `R` remote inventory IDs, a round uses expected O(N + R) time to filter and O(N log N) worst-case time to sort. Memory is O(N + R) with concrete limits on both. Replicating records through overlapping paths increases traffic, but helps when there is no current end-to-end route. Signed timestamps expire records even though a relay can change the unauthenticated hop count.
