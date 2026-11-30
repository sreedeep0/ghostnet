package net.ghostnet.core;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

public interface MeshStore {
    enum Status { QUEUED, TRANSFERRED, RELAYED, DELIVERED, RECEIVED, EXPIRED }

    final class Record {
        public final Envelope envelope;
        public final int hopsLeft;

        public Record(Envelope envelope, int hopsLeft) {
            if (hopsLeft < 0 || hopsLeft > Envelope.MAX_HOPS) {
                throw new IllegalArgumentException("Invalid hop limit");
            }
            this.envelope = envelope;
            this.hopsLeft = hopsLeft;
        }
    }

    final class Chat {
        public final UUID id;
        public final String contact;
        public final String text;
        public final long time;
        public final boolean outgoing;
        public final Status status;

        public Chat(UUID id, String contact, String text, long time, boolean outgoing, Status status) {
            this.id = id;
            this.contact = contact;
            this.text = text;
            this.time = time;
            this.outgoing = outgoing;
            this.status = status;
        }
    }

    @FunctionalInterface
    interface Transaction { void run() throws IOException; }

    void transaction(Transaction transaction) throws IOException;
    List<Record> records() throws IOException;
    Record record(UUID id) throws IOException;
    void put(Record record) throws IOException;
    void prune(long before) throws IOException;
    Chat chat(UUID id) throws IOException;
    void save(Chat chat) throws IOException;
    void status(UUID id, Status status) throws IOException;
    boolean trusted(String peerId);
    boolean blocked(String peerId);
}
