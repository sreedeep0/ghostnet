package net.ghostnet.app;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import net.ghostnet.core.Identity;
import net.ghostnet.core.Router;

final class GhostRuntime {
    private static GhostRuntime instance;
    final ExecutorService local = Executors.newSingleThreadExecutor();
    final SharedPreferences prefs;
    private final Context context;
    private Vault vault;
    RoomStore store;
    volatile Router router;
    volatile BluetoothMesh mesh;
    volatile String serviceError = "";
    volatile boolean starting;

    private GhostRuntime(Context context) {
        this.context = context.getApplicationContext();
        prefs = context.getSharedPreferences("ghostnet", Context.MODE_PRIVATE);
    }

    static synchronized GhostRuntime from(Context context) {
        if (instance == null) instance = new GhostRuntime(context);
        return instance;
    }

    synchronized void load() throws IOException, GeneralSecurityException {
        if (vault != null) return;
        Vault candidate = new Vault(context);
        Identity identity = candidate.identity(null);
        store = new RoomStore(context, candidate);
        vault = candidate;
        if (identity != null) configure(identity);
    }

    synchronized void changeName(String name) throws IOException, GeneralSecurityException {
        load();
        if (mesh != null || starting) throw new IOException("Stop networking before editing your name.");
        configure(vault.identity(name));
    }

    private void configure(Identity identity) {
        Router next = new Router(identity, store, System::currentTimeMillis);
        next.setRelay(prefs.getBoolean("relay", true));
        router = next;
    }
}
