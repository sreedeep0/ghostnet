package net.ghostnet.core;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import net.ghostnet.core.MeshStore.Record;
import net.ghostnet.core.MeshStore.Status;
import net.ghostnet.core.NetworkSimulation.Node;

public final class MeshChecks {
    private static int checks;
    private static final long NOW = 1_800_000_000_000L;

    public static void main(String[] args) throws Exception {
        if (args.length == 1 && "benchmark".equals(args[0])) {
            benchmark();
            return;
        }
        final Identity alice = Identity.generate("Alice");
        final Identity bob = Identity.generate("Bob");
        final Identity relay = Identity.generate("Relay");
        framing();
        encryption(alice, bob, relay);
        directLink();
        deliveryAndRestart();
        bounds();
        System.out.println(checks + " GhostNet core assertions passed");
    }

    private static void framing() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] body = Identity.random(13_000);
        Wire.writeFrame(out, Wire.RECORD, body);
        ByteArrayInputStream bytes = new ByteArrayInputStream(out.toByteArray()) {
            @Override public synchronized int read(byte[] target, int off, int count) {
                return super.read(target, off, Math.min(count, 17));
            }
        };
        Wire.Frame frame = Wire.readFrame(bytes);
        check(frame.type == Wire.RECORD && java.util.Arrays.equals(body, frame.body), "Partial reads preserve frame");
        fails(() -> Wire.readFrame(new ByteArrayInputStream(new byte[9])));
        byte[] oversized = out.toByteArray();
        oversized[6] = 1;
        fails(() -> Wire.readFrame(new ByteArrayInputStream(oversized)));
        fails(() -> Wire.writeFrame(out, Wire.RECORD, new byte[Wire.FRAME_LIMIT + 1]));
    }

    private static void encryption(Identity alice, Identity bob, Identity relay) throws Exception {
        Envelope created = Envelope.message(alice, bob.peer, "A private campus message", NOW);
        Envelope decoded = Envelope.decode(created.encode());
        check(decoded.valid(NOW), "Envelope signature verifies");
        check(decoded.open(bob).equals("A private campus message"), "Recipient decrypts");
        fails(() -> decoded.open(relay));
        check(!new String(created.encode(), java.nio.charset.StandardCharsets.ISO_8859_1)
                .contains("A private campus message"), "Envelope carries ciphertext");
        byte[] forged = created.encode();
        forged[forged.length - 1] ^= 1;
        check(!Envelope.decode(forged).valid(NOW), "Tampered signature is rejected");
        forged = created.encode();
        forged[forged.length - 90] ^= 1;
        Envelope altered = Envelope.decode(forged);
        fails(() -> altered.open(bob));
        check(!created.valid(NOW + Envelope.LIFETIME), "Expiration enforced");
        check(Peer.fromCard(bob.peer.card()).id.equals(bob.peer.id), "Contact card round trip");
        check(!Peer.fromCard(relay.peer.card()).id.equals(bob.peer.id), "Key change yields distinct fingerprint");
        fails(() -> Envelope.receipt(relay, created, NOW));
    }

    private static void directLink() throws Exception {
        NetworkSimulation network = new NetworkSimulation(3);
        Node a = network.node("A");
        Node b = network.node("B");
        network.trust(a, b);
        UUID id = a.router.send(b.identity.peer, "Over a framed link");
        ExecutorService actor = Executors.newSingleThreadExecutor();
        try (PipedInputStream inA = new PipedInputStream(64 * 1024);
             PipedInputStream inB = new PipedInputStream(64 * 1024);
             PipedOutputStream outB = new PipedOutputStream(inA);
             PipedOutputStream outA = new PipedOutputStream(inB)) {
            Link aLink = new Link(a.router, inA, outA, true);
            Link bLink = new Link(b.router, inB, outB, false);
            Future<?> runner = actor.submit(() -> {
                check(bLink.handshake().id.equals(a.identity.peer.id), "Responder verifies handshake");
                for (int i = 0; i < 3; i++) bLink.sync();
                return null;
            });
            check(aLink.handshake().id.equals(b.identity.peer.id), "Initiator verifies handshake");
            for (int i = 0; i < 3; i++) aLink.sync();
            runner.get(5, TimeUnit.SECONDS);
            check(b.store.chat(id).text.equals("Over a framed link"), "Message via actual wire sessions");
            check(a.store.chat(id).status == Status.DELIVERED, "Receipt via actual wire sessions");
        } finally {
            actor.shutdownNow();
        }
    }

    private static void deliveryAndRestart() throws Exception {
        NetworkSimulation mesh = new NetworkSimulation(42);
        Node a = mesh.node("A"), b = mesh.node("B"), c = mesh.node("C"), loop = mesh.node("Loop");
        mesh.trust(a, c);
        mesh.conditions(0, 0, true);
        UUID id = a.router.send(c.identity.peer, "Store, carry, forward");
        mesh.connect(a, b);
        mesh.round(100);
        mesh.round(100);
        check(a.store.chat(id).status == Status.RELAYED, "Relay possession does not mark delivery");
        check(b.store.record(id) != null && b.store.chat(id) == null, "Relay stores an envelope without plaintext history");
        mesh.disconnect(a, b);
        mesh.restart(b);
        mesh.connect(b, loop);
        mesh.connect(b, c);
        mesh.connect(loop, c);
        mesh.conditions(0.25, 100, true);
        for (int i = 0; i < 12; i++) mesh.round(100);
        check(c.store.chat(id).text.equals("Store, carry, forward"), "Delivered through a restarted relay");
        check(c.store.chats.size() == 1 && mesh.duplicates > 0, "Duplicate frames and loops produce one visible message");
        check(a.store.chat(id).status != Status.DELIVERED, "Partition holds the delivery receipt");
        mesh.disconnect(b, c);
        mesh.connect(a, b);
        for (int i = 0; i < 15; i++) mesh.round(100);
        check(a.store.chat(id).status == Status.DELIVERED, "Signed receipt returns through relay");
    }

    private static void bounds() throws Exception {
        NetworkSimulation mesh = new NetworkSimulation(51);
        Node a = mesh.node("A"), b = mesh.node("B"), c = mesh.node("C");
        mesh.trust(a, c);
        Envelope envelope = Envelope.message(a.identity, c.identity.peer, "Limit", mesh.now);
        check(!b.router.receive(a.identity.peer.id, new Record(envelope, 0)), "Relay refuses exhausted hop count");
        b.router.setRelay(false);
        check(!b.router.receive(a.identity.peer.id, new Record(envelope, 2)), "Relay preference is enforced");
        c.store.blocked.add(a.identity.peer.id);
        check(!c.router.receive(b.identity.peer.id, new Record(envelope, 0)), "Blocked author cannot send through a relay");
        c.store.blocked.clear();
        check(c.router.receive(b.identity.peer.id, new Record(envelope, 0)), "Destination accepts final hop");
        fails(() -> a.router.send(b.identity.peer, "Unverified contact"));
        fails(() -> a.router.send(c.identity.peer, "x".repeat(Envelope.MAX_TEXT + 1)));

        b.router.setRelay(true);
        for (int i = 0; i < Router.CAPACITY; i++) {
            Envelope item = Envelope.message(a.identity, c.identity.peer, "Queued " + i, mesh.now);
            b.router.receive(a.identity.peer.id, new Record(item, 2));
        }
        check(b.store.records().size() == Router.CAPACITY - 64, "Relay cannot consume reserved queue capacity");
        mesh.now += Envelope.LIFETIME;
        check(b.router.inventory().isEmpty(), "Expired stored packets are pruned");
    }

    private static void benchmark() throws Exception {
        System.out.println("scenario,nodes,sent,delivered,ratio,mean_virtual_latency_ms,mean_hops,transfers,drops,repeat_or_rejections,peak_queue,envelope_frame_bytes");
        benchmarkCase("opposite", 10, 5);
        benchmarkCase("opposite", 25, 12);
        benchmarkCase("opposite", 50, 25);
        benchmarkCase("within_hop_budget", 50, 12);
    }

    private static void benchmarkCase(String scenario, int size, int offset) throws Exception {
        NetworkSimulation mesh = new NetworkSimulation(20261130L);
        for (int i = 0; i < size; i++) mesh.node("Node " + i);
        for (int i = 0; i < size; i++) {
            for (int step : new int[] {1, 3}) mesh.connect(mesh.nodes.get(i), mesh.nodes.get((i + step) % size));
        }
        List<UUID> ids = new ArrayList<>();
        List<Node> recipients = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            Node from = mesh.nodes.get(i);
            Node to = mesh.nodes.get((i + offset) % size);
            mesh.trust(from, to);
            ids.add(from.router.send(to.identity.peer, "Sample message " + i));
            recipients.add(to);
        }
        mesh.conditions(0.12, 100, false);
        long started = mesh.now, totalLatency = 0;
        int delivered = 0, totalHops = 0;
        boolean[] recorded = new boolean[size];
        for (int round = 0; round < 25; round++) {
            mesh.round(100);
            for (int i = 0; i < size; i++) {
                Record record = recipients.get(i).store.record(ids.get(i));
                if (!recorded[i] && record != null) {
                    recorded[i] = true;
                    delivered++;
                    totalLatency += mesh.now - started;
                    totalHops += Envelope.MAX_HOPS - record.hopsLeft;
                }
            }
        }
        System.out.printf(java.util.Locale.ROOT, "%s,%d,%d,%d,%.3f,%.1f,%.2f,%d,%d,%d,%d,%d%n",
                scenario, size, size, delivered, delivered / (double) size,
                delivered == 0 ? 0 : totalLatency / (double) delivered,
                delivered == 0 ? 0 : totalHops / (double) delivered,
                mesh.transfers, mesh.dropped, mesh.duplicates, mesh.queuePeak, mesh.bytes);
    }

    private interface Operation { void run() throws Exception; }

    private static void fails(Operation operation) throws Exception {
        try {
            operation.run();
            throw new AssertionError("Expected malformed or unauthorized operation to fail");
        } catch (IOException | GeneralSecurityException expected) {
            checks++;
        }
    }

    private static synchronized void check(boolean condition, String detail) {
        if (!condition) throw new AssertionError(detail);
        checks++;
    }
}
