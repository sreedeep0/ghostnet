package net.ghostnet.app;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;

import android.content.Context;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.UUID;
import net.ghostnet.core.Envelope;
import net.ghostnet.core.Identity;
import net.ghostnet.core.MeshStore;
import net.ghostnet.core.Router;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class StorageTest {
    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();

    @Test public void reopensContactCiphertextAndPendingChat() throws Exception {
        String database = "ghostnet-test-" + UUID.randomUUID() + ".db";
        Identity author = Identity.generate("Test author");
        Identity recipient = Identity.generate("Test recipient");
        long now = System.currentTimeMillis();
        RoomStore store = new RoomStore(context, new Vault(context), database);
        try {
            store.add(recipient.peer);
            Router router = new Router(author, store, () -> now);
            UUID id = router.send(recipient.peer, "Persist me across reopen");
            store.close();

            store = new RoomStore(context, new Vault(context), database);
            assertEquals(recipient.peer.id, store.contacts().get(0).id);
            assertEquals(MeshStore.Status.QUEUED, store.chat(id).status);
            assertEquals("Persist me across reopen", store.chat(id).text);
            assertEquals("Persist me across reopen", store.record(id).envelope.open(recipient));
        } finally {
            store.close();
            context.deleteDatabase(database);
        }
    }

    @Test public void rollsBackPacketWhenTransactionFails() throws Exception {
        String database = "ghostnet-test-" + UUID.randomUUID() + ".db";
        RoomStore store = new RoomStore(context, new Vault(context), database);
        try {
            Identity author = Identity.generate("Test author");
            Identity recipient = Identity.generate("Test recipient");
            Envelope packet = Envelope.message(author, recipient.peer, "Rollback", System.currentTimeMillis());
            try {
                store.transaction(() -> {
                    store.put(new MeshStore.Record(packet, Envelope.MAX_HOPS));
                    assertNotNull(store.record(packet.id));
                    throw new IOException("Deliberate test failure");
                });
                fail("Exception should escape the transaction");
            } catch (IOException expected) {
                assertNull(store.record(packet.id));
            }
        } finally {
            store.close();
            context.deleteDatabase(database);
        }
    }

    @Test public void keystoreVaultBindsCiphertextToItsScope() throws Exception {
        byte[] plain = "Stored locally".getBytes(StandardCharsets.UTF_8);
        byte[] sealed = new Vault(context).seal("test:message", plain);
        Vault reopened = new Vault(context);
        assertArrayEquals(plain, reopened.open("test:message", sealed));
        try {
            reopened.open("test:other-message", sealed);
            fail("Ciphertext should only open in its original scope");
        } catch (GeneralSecurityException expected) {
            // Authentication rejects the wrong context.
        }
    }
}
