package net.ghostnet.app;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.IBinder;
import android.os.Handler;
import android.os.Looper;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.List;

@SuppressLint("MissingPermission")
public final class MeshService extends Service {
    private static final String CHANNEL = "ghostnet_mesh";
    private static final String STOP = "net.ghostnet.app.STOP";
    private GhostRuntime runtime;
    private BluetoothMesh owned;
    private boolean destroyed;
    private boolean launching;

    static BluetoothAdapter adapter(Context context) {
        BluetoothManager manager = context.getSystemService(BluetoothManager.class);
        return manager == null ? null : manager.getAdapter();
    }

    static String[] permissions(Context context) {
        List<String> missing = new ArrayList<>();
        String[] required = Build.VERSION.SDK_INT >= 31
                ? new String[] {Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT,
                    Manifest.permission.BLUETOOTH_ADVERTISE}
                : new String[] {Manifest.permission.ACCESS_FINE_LOCATION};
        for (String permission : required) {
            if (context.checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
                missing.add(permission);
            }
        }
        return missing.toArray(new String[0]);
    }

    static void requestStop(Context context) {
        context.stopService(new Intent(context, MeshService.class));
    }

    @Override public void onCreate() {
        super.onCreate();
        runtime = GhostRuntime.from(this);
    }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        if (intent == null || STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (owned != null || launching) return START_NOT_STICKY;
        launching = true;
        runtime.starting = true;
        BluetoothAdapter adapter = adapter(this);
        if (permissions(this).length > 0 || adapter == null || !adapter.isEnabled()) {
            runtime.serviceError = "Enable Bluetooth and grant Nearby devices permissions to start.";
            runtime.starting = false;
            stopSelf();
            return START_NOT_STICKY;
        }
        try {
            startForeground(1, notification());
        } catch (SecurityException ex) {
            runtime.serviceError = "Android denied permission to start the networking service.";
            runtime.starting = false;
            stopSelf();
            return START_NOT_STICKY;
        }
        runtime.local.execute(() -> {
            BluetoothMesh pending = null;
            String error = "";
            try {
                runtime.load();
                if (runtime.router == null) throw new IOException("Set up your identity first.");
                pending = new BluetoothMesh(this, adapter, runtime.router, runtime.store);
                pending.start();
            } catch (IOException | GeneralSecurityException | RuntimeException ex) {
                if (pending != null) pending.close();
                pending = null;
                error = "Could not start the Bluetooth listener. Check Bluetooth and permissions.";
            }
            BluetoothMesh ready = pending;
            String failure = error;
            new Handler(Looper.getMainLooper()).post(() -> {
                if (!runtime.starting || destroyed) {
                    if (ready != null) ready.close();
                    return;
                }
                launching = false;
                runtime.starting = false;
                runtime.serviceError = failure;
                owned = ready;
                runtime.mesh = ready;
                if (ready == null) stopSelf();
            });
        });
        return START_NOT_STICKY;
    }

    private Notification notification() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL,
                "GhostNet networking", NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, MeshService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentTitle("GhostNet networking")
                .setContentText("Listening for Bluetooth peers")
                .setContentIntent(open)
                .addAction(new Notification.Action.Builder(null, "Stop", stop).build())
                .setOngoing(true)
                .build();
    }

    @Override public void onDestroy() {
        destroyed = true;
        runtime.starting = false;
        if (owned != null) {
            owned.close();
            if (runtime.mesh == owned) runtime.mesh = null;
        }
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
