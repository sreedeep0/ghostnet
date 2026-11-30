package net.ghostnet.core;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.LongSupplier;
import net.ghostnet.core.MeshStore.Chat;
import net.ghostnet.core.MeshStore.Record;
import net.ghostnet.core.MeshStore.Status;

public final class Router {
    public static final int CAPACITY = Wire.INVENTORY_LIMIT;
    private static final int RELAY_CAPACITY = CAPACITY - 64;
    private static final int BATCH_LIMIT = 24;
    private final Identity local;
    private final MeshStore store;
    private final LongSupplier clock;
    private boolean relay = true;
    private long forwarded, duplicates, rejected;

    public Router(Identity local, MeshStore store, LongSupplier clock) {
        this.local = local;
        this.store = store;
        this.clock = clock;
    }

    public Identity identity() { return local; }
    public synchronized void setRelay(boolean relay) { this.relay = relay; }

    public synchronized UUID send(Peer contact, String text) throws IOException, GeneralSecurityException {
        if (!store.trusted(contact.id) || store.blocked(contact.id)) {
            throw new IOException("Verify the contact fingerprint before sending");
        }
        long now = clock.getAsLong();
        store.prune(now - Envelope.LIFETIME);
        if (store.records().size() >= RELAY_CAPACITY) throw new IOException("Outbox storage is full");
        Envelope envelope = Envelope.message(local, contact, text, now);
        store.transaction(() -> {
            store.put(new Record(envelope, Envelope.MAX_HOPS));
            store.save(new Chat(envelope.id, contact.id, text, now, true, Status.QUEUED));
        });
        return envelope.id;
    }

    public synchronized Set<UUID> inventory() throws IOException {
        store.prune(clock.getAsLong() - Envelope.LIFETIME);
        Set<UUID> ids = new LinkedHashSet<>();
        for (Record record : store.records()) ids.add(record.envelope.id);
        return ids;
    }

    public synchronized List<Record> offers(String neighbor, Set<UUID> known) throws IOException {
        long now = clock.getAsLong();
        store.prune(now - Envelope.LIFETIME);
        List<Record> eligible = new ArrayList<>();
        if (store.blocked(neighbor)) return eligible;
        for (Record record : store.records()) {
            Envelope env = record.envelope;
            if (record.hopsLeft == 0 || known.contains(env.id) || env.sender.id.equals(neighbor)
                    || env.recipient.equals(local.peer.id) || store.blocked(env.sender.id)
                    || store.blocked(env.recipient)) continue;
            if (!env.sender.id.equals(local.peer.id) && !relay) continue;
            if (env.sender.id.equals(local.peer.id) && env.kind == Envelope.MESSAGE) {
                Chat chat = store.chat(env.id);
                if (chat != null && chat.status == Status.DELIVERED) continue;
            }
            eligible.add(record);
        }
        eligible.sort(Comparator.comparingInt((Record r) -> r.envelope.recipient.equals(neighbor) ? 0 : 1)
                .thenComparingInt(r -> r.envelope.kind == Envelope.RECEIPT ? 0 : 1)
                .thenComparingLong(r -> r.envelope.created));
        return new ArrayList<>(eligible.subList(0, Math.min(BATCH_LIMIT, eligible.size())));
    }

    public synchronized void confirmInventory(String neighbor, Set<UUID> known) throws IOException {
        if (store.blocked(neighbor)) return;
        for (UUID id : known) {
            Chat chat = store.chat(id);
            if (chat != null && chat.outgoing && chat.status == Status.QUEUED) {
                store.status(id, chat.contact.equals(neighbor) ? Status.TRANSFERRED : Status.RELAYED);
            }
        }
    }

    public synchronized void recordForward(Record record) {
        if (!record.envelope.sender.id.equals(local.peer.id)) forwarded++;
    }

    public synchronized boolean receive(String neighbor, Record record)
            throws IOException, GeneralSecurityException {
        Envelope env = record.envelope;
        long now = clock.getAsLong();
        if (env.sender.id.equals(local.peer.id) || store.blocked(neighbor)
                || store.blocked(env.sender.id) || store.blocked(env.recipient) || !env.valid(now)) {
            rejected++;
            return false;
        }
        store.prune(now - Envelope.LIFETIME);
        if (store.record(env.id) != null || (env.kind == Envelope.MESSAGE && store.chat(env.id) != null)) {
            duplicates++;
            return false;
        }
        int used = store.records().size();
        if (!env.recipient.equals(local.peer.id)) {
            if (!relay || record.hopsLeft == 0 || used >= RELAY_CAPACITY) {
                rejected++;
                return false;
            }
            store.put(record);
            return true;
        }
        if (env.kind == Envelope.RECEIPT) {
            Chat original = store.chat(env.receiptFor());
            if (original == null || !original.outgoing || !original.contact.equals(env.sender.id)) {
                rejected++;
                return false;
            }
            if (original.status == Status.DELIVERED) {
                duplicates++;
                return false;
            }
            store.transaction(() -> {
                store.status(original.id, Status.DELIVERED);
                if (used < CAPACITY) store.put(record);
            });
            return true;
        }
        if (!store.trusted(env.sender.id) || used > CAPACITY - 2) {
            rejected++;
            return false;
        }
        String message = env.open(local);
        Envelope receipt = Envelope.receipt(local, env, now);
        store.transaction(() -> {
            store.put(record);
            store.save(new Chat(env.id, env.sender.id, message, env.created, false, Status.RECEIVED));
            store.put(new Record(receipt, Envelope.MAX_HOPS));
        });
        return true;
    }

    public synchronized long[] counters() { return new long[] {forwarded, duplicates, rejected}; }

    public synchronized int relayCount() throws IOException {
        int count = 0;
        for (Record record : store.records()) {
            if (!record.envelope.sender.id.equals(local.peer.id)
                    && !record.envelope.recipient.equals(local.peer.id)) count++;
        }
        return count;
    }
}
