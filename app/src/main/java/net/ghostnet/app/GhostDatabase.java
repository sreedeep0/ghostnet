package net.ghostnet.app;

import androidx.annotation.NonNull;
import androidx.room.Dao;
import androidx.room.Database;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.PrimaryKey;
import androidx.room.Query;
import androidx.room.RoomDatabase;
import java.util.List;

@Database(entities = {GhostDatabase.Packet.class, GhostDatabase.Message.class,
        GhostDatabase.Contact.class}, version = 1, exportSchema = true)
public abstract class GhostDatabase extends RoomDatabase {
    public abstract Data data();

    @Entity(tableName = "packets", indices = @Index("created"))
    public static class Packet {
        @PrimaryKey @NonNull public String id = "";
        @NonNull public byte[] data = new byte[0];
        public int hops;
        public long created;
    }

    @Entity(tableName = "messages", indices = {@Index({"contact", "created"}), @Index("created")})
    public static class Message {
        @PrimaryKey @NonNull public String id = "";
        @NonNull public String contact = "";
        @NonNull public byte[] text = new byte[0];
        @NonNull public String state = "";
        public long created;
        public boolean outgoing;
        public boolean seen;
    }

    @Entity(tableName = "contacts")
    public static class Contact {
        @PrimaryKey @NonNull public String id = "";
        @NonNull public String name = "";
        @NonNull public byte[] card = new byte[0];
        public boolean blocked;
    }

    @Dao
    public interface Data {
        @Query("SELECT * FROM packets") List<Packet> packets();
        @Query("SELECT * FROM packets WHERE id = :id") Packet packet(String id);
        @Insert void insert(Packet packet);
        @Query("DELETE FROM packets WHERE created <= :before") void prunePackets(long before);
        @Query("SELECT * FROM messages WHERE id = :id") Message message(String id);
        @Query("SELECT * FROM messages WHERE contact = :id ORDER BY created") List<Message> history(String id);
        @Query("SELECT * FROM messages WHERE contact = :id ORDER BY created DESC LIMIT 1") Message latest(String id);
        @Query("SELECT COUNT(*) FROM messages WHERE contact = :id AND seen = 0 AND outgoing = 0") int unread(String id);
        @Query("UPDATE messages SET seen = 1 WHERE contact = :id AND outgoing = 0") void markRead(String id);
        @Query("SELECT COUNT(*) FROM messages") int messageCount();
        @Insert void insert(Message message);
        @Query("UPDATE messages SET state = :state WHERE id = :id") void status(String id, String state);
        @Query("UPDATE messages SET state = 'EXPIRED' WHERE outgoing = 1 AND created <= :before"
                + " AND state IN ('QUEUED','TRANSFERRED','RELAYED')") void expire(long before);
        @Query("DELETE FROM messages WHERE created <= :before") void deleteHistory(long before);
        @Query("SELECT * FROM contacts ORDER BY name COLLATE NOCASE") List<Contact> contacts();
        @Query("SELECT * FROM contacts WHERE id = :id") Contact contact(String id);
        @Query("SELECT COUNT(*) FROM contacts") int contactCount();
        @Insert(onConflict = OnConflictStrategy.REPLACE) void put(Contact contact);
        @Query("UPDATE contacts SET blocked = :blocked WHERE id = :id") void block(String id, boolean blocked);
    }
}
