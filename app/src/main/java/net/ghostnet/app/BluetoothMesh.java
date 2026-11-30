package net.ghostnet.app;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothServerSocket;
import android.bluetooth.BluetoothSocket;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.SystemClock;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import net.ghostnet.core.Link;
import net.ghostnet.core.Peer;
import net.ghostnet.core.Router;

@SuppressLint("MissingPermission")
final class BluetoothMesh implements AutoCloseable {
    private static final UUID CHANNEL = UUID.fromString("47686f73-744e-4574-9f46-a8114b439629");
    private static final int MAX_LINKS = 4, MAX_DEVICES = 64;
    private static final long SEEN_FOR = 120_000, RETRY_AFTER = 30_000;
    private final Context context;
    private final BluetoothAdapter adapter;
    private final Router router;
    private final RoomStore store;
    private final SharedPreferences prefs;
    private final ThreadPoolExecutor workers = new ThreadPoolExecutor(
            0, MAX_LINKS + 1, 30, TimeUnit.SECONDS, new SynchronousQueue<>());
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor();
    private final Map<String, Device> nearby = new HashMap<>();
    private final Map<String, Connection> links = new HashMap<>();
    private final Map<String, Long> retryAfter = new HashMap<>();
    private final List<String> events = new ArrayList<>();
    private BluetoothServerSocket server;
    private boolean receiverRegistered;
    private boolean closed;
    private int failures;
    private long syncedAt;
    private String error = "";

    static final class Device {
        final String address;
        final String radioName;
        final long seen;
        final boolean paired;
        final boolean connecting;
        final Peer peer;

        Device(String address, String radioName, long seen, boolean paired, boolean connecting, Peer peer) {
            this.address = address;
            this.radioName = radioName;
            this.seen = seen;
            this.paired = paired;
            this.connecting = connecting;
            this.peer = peer;
        }
    }

    static final class Snapshot {
        final List<Device> devices;
        final List<String> events;
        final String error;
        final int peers;
        final int failures;
        final long syncedAt;
        final boolean scanning;

        Snapshot(List<Device> devices, List<String> events, String error,
                 int peers, int failures, long syncedAt, boolean scanning) {
            this.devices = devices;
            this.events = events;
            this.error = error;
            this.peers = peers;
            this.failures = failures;
            this.syncedAt = syncedAt;
            this.scanning = scanning;
        }
    }

    private static final class Connection {
        final BluetoothSocket socket;
        Peer peer;

        Connection(BluetoothSocket socket) { this.socket = socket; }
    }

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context ignored, Intent intent) {
            if (BluetoothDevice.ACTION_FOUND.equals(intent.getAction())) {
                @SuppressWarnings("deprecation")
                BluetoothDevice device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                if (device != null) remember(device);
            } else if (BluetoothAdapter.ACTION_STATE_CHANGED.equals(intent.getAction())) {
                int state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR);
                if (state == BluetoothAdapter.STATE_OFF) MeshService.requestStop(context);
            }
        }
    };

    BluetoothMesh(Context context, BluetoothAdapter adapter, Router router, RoomStore store) {
        this.context = context;
        this.adapter = adapter;
        this.router = router;
        this.store = store;
        prefs = context.getSharedPreferences("ghostnet", Context.MODE_PRIVATE);
    }

    synchronized void start() throws IOException {
        if (!adapter.isEnabled()) throw new IOException("Turn on Bluetooth first.");
        server = adapter.listenUsingRfcommWithServiceRecord("GhostNet", CHANNEL);
        IntentFilter filter = new IntentFilter(BluetoothDevice.ACTION_FOUND);
        filter.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
        if (Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
        } else {
            context.registerReceiver(receiver, filter);
        }
        receiverRegistered = true;
        workers.execute(this::listen);
        timer.scheduleWithFixedDelay(this::reconnect, 2, 5, TimeUnit.SECONDS);
    }

    private void listen() {
        while (!isClosed()) {
            try {
                BluetoothSocket socket = server.accept();
                attach(socket, false);
            } catch (IOException | SecurityException ex) {
                if (!isClosed()) {
                    fault("Bluetooth listener stopped.");
                    MeshService.requestStop(context);
                }
                return;
            }
        }
    }

    synchronized boolean scan() {
        if (closed) return false;
        try {
            if (adapter.isDiscovering()) return true;
            if (adapter.startDiscovery()) {
                error = "";
                return true;
            }
            fault("Bluetooth discovery did not start.");
        } catch (SecurityException ex) {
            fault("Nearby devices permission is needed.");
        }
        return false;
    }

    synchronized void connect(String address) {
        if (closed || links.containsKey(address) || links.size() >= MAX_LINKS) return;
        try {
            BluetoothDevice device = adapter.getRemoteDevice(address);
            BluetoothSocket socket = device.createRfcommSocketToServiceRecord(CHANNEL);
            attach(socket, true);
        } catch (IOException | SecurityException | IllegalArgumentException ex) {
            fault("Bluetooth could not open a connection.");
        }
    }

    synchronized void disconnect(String address) {
        Set<String> allowed = remembered();
        allowed.remove(address);
        prefs.edit().putStringSet("reconnect", allowed).remove("linkIdentity:" + address).apply();
        Connection current = links.get(address);
        if (current != null) closeSocket(current.socket);
    }

    private synchronized void attach(BluetoothSocket socket, boolean initiator) {
        String address = socket.getRemoteDevice().getAddress();
        if (closed || links.size() >= MAX_LINKS || links.containsKey(address)) {
            closeSocket(socket);
            return;
        }
        if (!initiator && prefs.getBoolean("restrictLinks", false) && !remembered().contains(address)) {
            closeSocket(socket);
            return;
        }
        Connection connection = new Connection(socket);
        remember(socket.getRemoteDevice());
        if (initiator) retryAfter.put(address, SystemClock.elapsedRealtime() + RETRY_AFTER);
        links.put(address, connection);
        try {
            workers.execute(() -> runLink(address, connection, initiator));
        } catch (java.util.concurrent.RejectedExecutionException ex) {
            links.remove(address);
            closeSocket(socket);
        }
    }

    private void runLink(String address, Connection connection, boolean initiator) {
        BluetoothSocket socket = connection.socket;
        Peer peer = null;
        try {
            ScheduledFuture<?> deadline = timer.schedule(() -> closeSocket(socket), 25, TimeUnit.SECONDS);
            Link link;
            try {
                if (initiator) {
                    adapter.cancelDiscovery();
                    socket.connect();
                }
                link = new Link(router, socket.getInputStream(), socket.getOutputStream(), initiator);
                peer = link.handshake();
                if (store.blocked(peer.id)) throw new IOException("Blocked identity");
            } finally {
                deadline.cancel(false);
            }
            synchronized (this) {
                if (closed || links.get(address) != connection) return;
                for (Connection other : links.values()) {
                    if (other.peer != null && peer.id.equals(other.peer.id)) return;
                }
                connection.peer = peer;
                String known = prefs.getString("linkIdentity:" + address, "");
                boolean changed = !known.isEmpty() && !known.equals(peer.id);
                if (initiator && !changed) {
                    Set<String> allowed = remembered();
                    if (allowed.size() < MAX_DEVICES || allowed.contains(address)) {
                        allowed.add(address);
                        prefs.edit().putStringSet("reconnect", allowed)
                                .putString("linkIdentity:" + address, peer.id).apply();
                    }
                }
                error = changed ? "A remembered Bluetooth device presented a new GhostNet identity. "
                        + "Compare the new fingerprint before adding it." : "";
                if (changed) event("Identity changed", peer.id);
                event("Connected", peer.id);
            }
            while (!isClosed() && socket.isConnected()) {
                ScheduledFuture<?> round = timer.schedule(() -> closeSocket(socket), 20, TimeUnit.SECONDS);
                try {
                    link.sync();
                    synchronized (this) { syncedAt = System.currentTimeMillis(); }
                } finally {
                    round.cancel(false);
                }
                Thread.sleep(1800);
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (IOException | GeneralSecurityException | RuntimeException ex) {
            if (!isClosed()) fault(peer == null ? "Could not connect to a GhostNet peer."
                    : "A Bluetooth link disconnected or could not sync.");
        } finally {
            closeSocket(socket);
            synchronized (this) {
                if (links.get(address) == connection) links.remove(address);
                if (connection.peer != null) event("Disconnected", connection.peer.id);
            }
        }
    }

    private synchronized void reconnect() {
        if (closed || !prefs.getBoolean("autoReconnect", true)) return;
        try {
            if (!adapter.isEnabled() || adapter.isDiscovering() || links.size() >= MAX_LINKS) return;
            Set<String> allowed = remembered();
            long now = SystemClock.elapsedRealtime();
            retryAfter.values().removeIf(until -> until <= now);
            for (BluetoothDevice device : adapter.getBondedDevices()) {
                String address = device.getAddress();
                if (allowed.contains(address) && !links.containsKey(address)
                        && retryAfter.getOrDefault(address, 0L) <= now) {
                    connect(address);
                    return;
                }
            }
        } catch (SecurityException ex) {
            fault("Bluetooth permission was revoked.");
            MeshService.requestStop(context);
        }
    }

    private synchronized void remember(BluetoothDevice device) {
        try {
            String address = device.getAddress();
            if (nearby.size() >= MAX_DEVICES && !nearby.containsKey(address)) return;
            String name = device.getName();
            nearby.put(address, new Device(address, name == null ? "Bluetooth device" : name,
                    System.currentTimeMillis(), device.getBondState() == BluetoothDevice.BOND_BONDED,
                    false, null));
        } catch (SecurityException ignored) {
            // Permission may have been revoked while a discovery event was in flight.
        }
    }

    synchronized Snapshot snapshot() {
        long now = System.currentTimeMillis();
        Iterator<Device> it = nearby.values().iterator();
        while (it.hasNext()) {
            Device device = it.next();
            if (!links.containsKey(device.address) && now - device.seen >= SEEN_FOR) it.remove();
        }
        Map<String, Device> devices = new HashMap<>(nearby);
        boolean scanning = false;
        try {
            scanning = adapter.isDiscovering();
            for (BluetoothDevice device : adapter.getBondedDevices()) {
                String address = device.getAddress();
                String name = device.getName();
                devices.putIfAbsent(address, new Device(address, name == null ? "Bluetooth device" : name,
                        0, true, false, null));
            }
        } catch (SecurityException ignored) {
            // The next service state change supplies the permission error.
        }
        int connected = 0;
        List<Device> view = new ArrayList<>();
        for (Device device : devices.values()) {
            Connection link = links.get(device.address);
            Peer peer = link == null ? null : link.peer;
            if (peer != null) connected++;
            view.add(new Device(device.address, device.radioName, device.seen, device.paired,
                    link != null && peer == null, peer));
        }
        view.sort((a, b) -> {
            int priority = Boolean.compare(b.peer != null, a.peer != null);
            return priority == 0 ? a.radioName.compareToIgnoreCase(b.radioName) : priority;
        });
        return new Snapshot(view, new ArrayList<>(events), error, connected, failures, syncedAt, scanning);
    }

    private Set<String> remembered() {
        return new HashSet<>(prefs.getStringSet("reconnect", Collections.emptySet()));
    }

    private synchronized void fault(String message) {
        if (!closed) {
            failures++;
            error = message;
        }
    }

    private synchronized void event(String action, String id) {
        if (events.size() == 30) events.remove(0);
        events.add(android.text.format.DateFormat.format("HH:mm:ss", System.currentTimeMillis())
                + "  " + action + "  " + id.substring(0, 12));
    }

    private synchronized boolean isClosed() { return closed; }

    @Override public synchronized void close() {
        if (closed) return;
        closed = true;
        if (receiverRegistered) context.unregisterReceiver(receiver);
        if (server != null) {
            try { server.close(); } catch (IOException ignored) {}
        }
        try { adapter.cancelDiscovery(); } catch (SecurityException ignored) {}
        for (Connection connection : links.values()) closeSocket(connection.socket);
        links.clear();
        workers.shutdownNow();
        timer.shutdownNow();
    }

    private static void closeSocket(BluetoothSocket socket) {
        try { socket.close(); } catch (IOException ignored) {}
    }
}
