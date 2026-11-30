package net.ghostnet.app;

import android.content.Context;
import androidx.room.Room;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.ghostnet.core.Envelope;
import net.ghostnet.core.MeshStore;
import net.ghostnet.core.Peer;

final class RoomStore implements MeshStore {
    private static final int HISTORY_CAPACITY = 2000;
    private final GhostDatabase database;
    private final GhostDatabase.Data data;
    private final Vault vault;

    RoomStore(Context context, Vault vault) { this(context, vault, "ghostnet.db"); }

    RoomStore(Context context, Vault vault, String databaseName) {
        this.vault = vault;
        database = Room.databaseBuilder(context, GhostDatabase.class, databaseName).build();
        data = database.data();
    }

    void close() { database.close(); }

    @Override public void transaction(Transaction operation) throws IOException {
        database.beginTransaction();
        try {
            operation.run();
            database.setTransactionSuccessful();
        } finally {
            database.endTransaction();
        }
    }

    @Override public List<Record> records() throws IOException {
        List<Record> result = new ArrayList<>();
        for (GhostDatabase.Packet packet : data.packets()) result.add(read(packet));
        return result;
    }

    @Override public Record record(UUID id) throws IOException { return read(data.packet(id.toString())); }

    private Record read(GhostDatabase.Packet row) throws IOException {
        if (row == null) return null;
        try {
            return new Record(Envelope.decode(row.data), row.hops);
        } catch (GeneralSecurityException ex) {
            throw new IOException("Stored envelope is invalid", ex);
        }
    }

    @Override public void put(Record record) throws IOException {
        GhostDatabase.Packet row = new GhostDatabase.Packet();
        row.id = record.envelope.id.toString();
        row.created = record.envelope.created;
        row.data = record.envelope.encode();
        row.hops = record.hopsLeft;
        data.insert(row);
    }

    @Override public void prune(long before) {
        data.prunePackets(before);
        data.expire(before);
    }

    @Override public Chat chat(UUID id) throws IOException { return read(data.message(id.toString())); }

    private Chat read(GhostDatabase.Message row) throws IOException {
        if (row == null) return null;
        try {
            String text = new String(vault.open("chat:" + row.id, row.text), StandardCharsets.UTF_8);
            return new Chat(UUID.fromString(row.id), row.contact, text, row.created,
                    row.outgoing, Status.valueOf(row.state));
        } catch (GeneralSecurityException ex) {
            throw new IOException("Could not decrypt chat history", ex);
        }
    }

    @Override public void save(Chat chat) throws IOException {
        if (data.messageCount() >= HISTORY_CAPACITY) {
            throw new IOException("Chat storage is full. Clear older history in Settings.");
        }
        GhostDatabase.Message row = new GhostDatabase.Message();
        row.id = chat.id.toString();
        row.contact = chat.contact;
        row.created = chat.time;
        row.outgoing = chat.outgoing;
        row.seen = chat.outgoing;
        row.state = chat.status.name();
        try {
            row.text = vault.seal("chat:" + row.id, chat.text.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException ex) {
            throw new IOException("Could not encrypt chat history", ex);
        }
        data.insert(row);
    }

    @Override public void status(UUID id, Status state) { data.status(id.toString(), state.name()); }
    @Override public boolean trusted(String id) { return data.contact(id) != null; }

    @Override public boolean blocked(String id) {
        GhostDatabase.Contact contact = data.contact(id);
        return contact != null && contact.blocked;
    }

    List<GhostDatabase.Contact> contacts() { return data.contacts(); }

    void add(Peer peer) throws IOException {
        GhostDatabase.Contact existing = data.contact(peer.id);
        if (existing == null && data.contactCount() >= 128) throw new IOException("Contact list is full");
        GhostDatabase.Contact contact = new GhostDatabase.Contact();
        contact.id = peer.id;
        contact.name = peer.name;
        contact.card = peer.encode();
        contact.blocked = existing != null && existing.blocked;
        data.put(contact);
    }

    void block(String id, boolean block) { data.block(id, block); }
    void clearOldHistory(long now) { data.deleteHistory(now - Envelope.LIFETIME); }
    int unread(String id) { return data.unread(id); }

    Chat latest(String id) throws IOException { return read(data.latest(id)); }

    List<Chat> history(String id) throws IOException {
        data.markRead(id);
        List<Chat> result = new ArrayList<>();
        for (GhostDatabase.Message row : data.history(id)) result.add(read(row));
        return result;
    }
}
