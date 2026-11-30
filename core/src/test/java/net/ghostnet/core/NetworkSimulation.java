package net.ghostnet.core;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import net.ghostnet.core.MeshStore.Chat;
import net.ghostnet.core.MeshStore.Record;
import net.ghostnet.core.MeshStore.Status;

final class NetworkSimulation {
    long now = 1_800_000_000_000L;
    long transfers, bytes, dropped, duplicates;
    int queuePeak;
    final List<Node> nodes = new ArrayList<>();
    private final List<Edge> edges = new ArrayList<>();
    private final List<InFlight> flight = new ArrayList<>();
    private final Random random;
    private int delayMs;
    private double loss;
    private boolean repeat;

    NetworkSimulation(long seed) { random = new Random(seed); }

    static final class Memory implements MeshStore {
        final Map<UUID, Record> packets = new LinkedHashMap<>();
        final Map<UUID, Chat> chats = new HashMap<>();
        final Set<String> contacts = new HashSet<>();
        final Set<String> blocked = new HashSet<>();

        @Override public void transaction(Transaction operation) throws IOException {
            Map<UUID, Record> previous = new LinkedHashMap<>(packets);
            Map<UUID, Chat> history = new HashMap<>(chats);
            try {
                operation.run();
            } catch (IOException | RuntimeException ex) {
                packets.clear();
                packets.putAll(previous);
                chats.clear();
                chats.putAll(history);
                throw ex;
            }
        }
        @Override public List<Record> records() { return new ArrayList<>(packets.values()); }
        @Override public Record record(UUID id) { return packets.get(id); }
        @Override public void put(Record record) { packets.putIfAbsent(record.envelope.id, record); }
        @Override public void prune(long limit) {
            packets.values().removeIf(record -> record.envelope.created <= limit);
            chats.replaceAll((id, chat) -> chat.outgoing && chat.time <= limit
                    && chat.status != Status.DELIVERED ? status(chat, Status.EXPIRED) : chat);
        }
        @Override public Chat chat(UUID id) { return chats.get(id); }
        @Override public void save(Chat chat) { chats.putIfAbsent(chat.id, chat); }
        @Override public void status(UUID id, Status state) { chats.computeIfPresent(id, (key, chat) -> status(chat, state)); }
        @Override public boolean trusted(String peerId) { return contacts.contains(peerId); }
        @Override public boolean blocked(String peerId) { return blocked.contains(peerId); }

        private Chat status(Chat chat, Status state) {
            return new Chat(chat.id, chat.contact, chat.text, chat.time, chat.outgoing, state);
        }
    }

    static final class Node {
        final Identity identity;
        final Memory store = new Memory();
        Router router;

        Node(Identity identity) { this.identity = identity; }
    }

    private static final class Edge {
        final Node a, b;
        final long available;
        Edge(Node a, Node b, long available) { this.a = a; this.b = b; this.available = available; }
    }

    private static final class InFlight {
        final Node from, to;
        final Record record;
        final long arrives;
        InFlight(Node from, Node to, Record record, long arrives) {
            this.from = from;
            this.to = to;
            this.record = record;
            this.arrives = arrives;
        }
    }

    Node node(String name) throws IOException, GeneralSecurityException {
        Node node = new Node(Identity.generate(name));
        restart(node);
        nodes.add(node);
        return node;
    }

    void restart(Node node) { node.router = new Router(node.identity, node.store, () -> now); }

    void trust(Node a, Node b) {
        a.store.contacts.add(b.identity.peer.id);
        b.store.contacts.add(a.identity.peer.id);
    }

    void connect(Node a, Node b) { edges.add(new Edge(a, b, now)); }

    void disconnect(Node a, Node b) {
        edges.removeIf(edge -> edge.a == a && edge.b == b || edge.a == b && edge.b == a);
        flight.removeIf(packet -> packet.from == a && packet.to == b || packet.from == b && packet.to == a);
    }

    void conditions(double loss, int delayMs, boolean repeat) {
        this.loss = loss;
        this.delayMs = delayMs;
        this.repeat = repeat;
    }

    void round(long elapsed) throws IOException, GeneralSecurityException {
        now += elapsed;
        for (Edge edge : edges) {
            if (now >= edge.available) {
                offer(edge.a, edge.b);
                offer(edge.b, edge.a);
            }
        }
        List<InFlight> arrived = new ArrayList<>();
        for (InFlight packet : flight) if (packet.arrives <= now) arrived.add(packet);
        flight.removeAll(arrived);
        for (InFlight packet : arrived) {
            if (!packet.to.router.receive(packet.from.identity.peer.id, packet.record)) duplicates++;
            if (repeat && !packet.to.router.receive(packet.from.identity.peer.id, packet.record)) duplicates++;
        }
        for (Node node : nodes) queuePeak = Math.max(queuePeak, node.store.packets.size());
    }

    private void offer(Node from, Node to) throws IOException, GeneralSecurityException {
        Set<UUID> inventory = to.router.inventory();
        from.router.confirmInventory(to.identity.peer.id, inventory);
        for (Record offered : from.router.offers(to.identity.peer.id, inventory)) {
            transfers++;
            byte[] encoded = offered.envelope.encode();
            bytes += encoded.length + 13;
            if (random.nextDouble() < loss) {
                dropped++;
            } else {
                Record copy = new Record(Envelope.decode(encoded), offered.hopsLeft - 1);
                flight.add(new InFlight(from, to, copy, now + delayMs));
            }
        }
    }
}
