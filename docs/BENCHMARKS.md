# Benchmarks

Measured on the JVM with the production router, a virtual clock and a synthetic graph. See the [build log](https://github.com/sreedeep0/ghostnet/actions/runs/46416219921) and [raw CSV](benchmark-results.csv).

| Topology | Sent | Delivered | Mean virtual latency | Mean hops | Envelope transfers | Peak queue per node |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| 10 nodes, opposite recipients | 10 | 10 | 600 ms | 3 | 780 | 20 |
| 25 nodes, near-opposite recipients | 25 | 25 | 848 ms | 4 | 4,440 | 50 |
| 50 nodes, opposite recipients | 50 | 0 | — | — | 13,802 | 29 |
| 50 nodes, recipient 12 positions away | 50 | 50 | 858 ms | 4 | 18,883 | 56 |

Nodes form a ring with bidirectional links at offsets 1 and 3. Each node starts with one message. The simulator applies a seeded 12% loss probability to envelopes, a 100 ms virtual edge delay and 25 rounds. The first three cases use near-opposite recipients. The 50-node opposite case forces a minimum of nine hops because the farthest one-hop step advances three positions. The configured budget permits six. The second 50-node case places the destinations four shortest-path hops away.

Transfers include copies and receipts, including transfers subsequently dropped. The CSV counts frame bytes for envelope traffic only. It excludes handshake and inventory bytes. Randomly generated ECDSA signature encodings can slightly change the byte totals. The simulation illustrates the cost of replication. If large deployments become a priority, compare tighter targeting and signed delivery hints against this baseline.

Discovery, physical radio throughput, elapsed Bluetooth latency, range, memory and battery measurements are pending. Virtual milliseconds describe event order in the test and should be reported as simulated latency.
