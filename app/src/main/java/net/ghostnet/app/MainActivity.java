package net.ghostnet.app;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.widget.EditText;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import java.io.IOException;
import java.security.GeneralSecurityException;
import net.ghostnet.core.Peer;
import net.ghostnet.core.Router;

@SuppressLint("MissingPermission")
public final class MainActivity extends AppCompatActivity {
    static final int CHATS = 0, NEARBY = 1, SETTINGS = 2, CHAT = 3, DIAGNOSTICS = 4;
    private static final int BLUETOOTH_PERMISSIONS = 10, ENABLE = 11, NOTIFICATIONS = 12;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private GhostRuntime runtime;
    private Screens screens;
    private int page = CHATS;
    private GhostDatabase.Contact conversation;
    private boolean loading;
    private boolean foreground;
    private boolean failedSetup;
    private final Runnable poll = new Runnable() {
        @Override public void run() {
            refresh();
            ui.postDelayed(this, 1200);
        }
    };

    @FunctionalInterface
    interface Operation { void run() throws IOException, GeneralSecurityException; }

    @Override public void onCreate(Bundle state) {
        runtime = GhostRuntime.from(this);
        getDelegate().setLocalNightMode(runtime.prefs.getInt("theme", AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM));
        super.onCreate(state);
        screens = new Screens(this);
        page = state != null && state.getInt("page") == SETTINGS ? SETTINGS : CHATS;
        screens.layout(page, null);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putInt("page", page);
        super.onSaveInstanceState(state);
    }

    void theme() {
        int[] options = {AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM,
                AppCompatDelegate.MODE_NIGHT_NO, AppCompatDelegate.MODE_NIGHT_YES};
        int saved = runtime.prefs.getInt("theme", options[0]);
        int selected = saved == options[1] ? 1 : saved == options[2] ? 2 : 0;
        new MaterialAlertDialogBuilder(this).setTitle("Theme")
                .setSingleChoiceItems(new String[] {"System", "Light", "Dark"}, selected, (dialog, which) -> {
                    runtime.prefs.edit().putInt("theme", options[which]).apply();
                    dialog.dismiss();
                    getDelegate().setLocalNightMode(options[which]);
                })
                .setNegativeButton("Cancel", null).show();
    }

    @Override public void onStart() {
        super.onStart();
        foreground = true;
        ui.post(poll);
    }

    @Override public void onStop() {
        foreground = false;
        ui.removeCallbacks(poll);
        super.onStop();
    }

    void page(int screen, GhostDatabase.Contact contact) {
        page = screen;
        conversation = contact;
        screens.layout(page, conversation);
        refresh();
    }

    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        if (page == CHAT) page(CHATS, null);
        else if (page == DIAGNOSTICS) page(SETTINGS, null);
        else if (page != CHATS) page(CHATS, null);
        else super.onBackPressed();
    }

    private void refresh() {
        if (loading || !foreground) return;
        loading = true;
        int requested = page;
        String contact = conversation == null ? null : conversation.id;
        runtime.local.execute(() -> {
            try {
                runtime.load();
                Screens.Model model = new Screens.Model(runtime, requested, contact);
                ui.post(() -> {
                    loading = false;
                    String selected = conversation == null ? null : conversation.id;
                    if (foreground && requested == page && java.util.Objects.equals(contact, selected)) {
                        screens.update(model);
                    }
                });
            } catch (IOException | GeneralSecurityException | RuntimeException ex) {
                ui.post(() -> {
                    loading = false;
                    if (!failedSetup && foreground) message("Could not open local GhostNet data.");
                    failedSetup = true;
                });
            }
        });
    }

    void work(Operation operation) {
        runtime.local.execute(() -> {
            try {
                operation.run();
                ui.post(this::refresh);
            } catch (IOException ex) {
                ui.post(() -> message(ex.getMessage()));
            } catch (GeneralSecurityException | RuntimeException ex) {
                ui.post(() -> message("GhostNet could not complete that operation."));
            }
        });
    }

    void send(EditText draft) {
        if (conversation == null || draft.length() == 0) return;
        GhostDatabase.Contact to = conversation;
        String text = draft.getText().toString();
        work(() -> {
            runtime.router.send(Peer.decode(to.card), text);
            ui.post(() -> {
                if (draft.getText().toString().equals(text)) draft.setText("");
            });
        });
    }

    void name(String current) {
        EditText input = input("Display name", 40);
        input.setSingleLine(true);
        input.setText(current);
        new MaterialAlertDialogBuilder(this)
                .setTitle(current.isEmpty() ? "Set up GhostNet" : "Display name")
                .setView(input).setNegativeButton("Cancel", null)
                .setPositiveButton("Save", (dialog, which) ->
                        work(() -> runtime.changeName(input.getText().toString()))).show();
    }

    void importContact() {
        EditText input = input("Paste contact card", Peer.CARD_LIMIT * 2);
        input.setMinLines(2);
        new MaterialAlertDialogBuilder(this).setTitle("Import contact")
                .setView(input).setNegativeButton("Cancel", null)
                .setPositiveButton("Continue", (dialog, which) -> work(() -> {
                    Peer peer = Peer.fromCard(input.getText().toString());
                    ui.post(() -> verify(peer));
                })).show();
    }

    void verify(Peer peer) {
        if (runtime.router == null || peer.id.equals(runtime.router.identity().peer.id)) {
            message("Choose another device's contact card.");
            return;
        }
        new MaterialAlertDialogBuilder(this).setTitle("Verify " + peer.name)
                .setMessage("Compare this full fingerprint with the one on their device or through a trusted channel.\n\n"
                        + Screens.fingerprint(peer.id))
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Fingerprint matches", (dialog, which) -> work(() -> runtime.store.add(peer)))
                .show();
    }

    void copyCard() {
        if (runtime.router == null) return;
        work(() -> {
            String card = runtime.router.identity().peer.card();
            ui.post(() -> {
                getSystemService(ClipboardManager.class).setPrimaryClip(
                        ClipData.newPlainText("GhostNet contact card", card));
                if (Build.VERSION.SDK_INT < 33) message("Contact card copied.");
            });
        });
    }

    void shareCard() {
        if (runtime.router == null) return;
        work(() -> {
            String card = runtime.router.identity().peer.card();
            ui.post(() -> {
                Intent share = new Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, card);
                startActivity(Intent.createChooser(share, "Share GhostNet contact card"));
            });
        });
    }

    void contactInfo(GhostDatabase.Contact contact) {
        new MaterialAlertDialogBuilder(this).setTitle(contact.name)
                .setMessage("Verified fingerprint\n\n" + Screens.fingerprint(contact.id))
                .setNegativeButton("Close", null)
                .setPositiveButton(contact.blocked ? "Unblock" : "Block", (dialog, which) ->
                        work(() -> {
                            runtime.store.block(contact.id, !contact.blocked);
                            ui.post(() -> page(CHATS, null));
                        })).show();
    }

    void clearOldHistory() {
        new MaterialAlertDialogBuilder(this).setTitle("Clear older messages?")
                .setMessage("This removes chat history older than 24 hours from this device.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Clear", (dialog, which) ->
                        work(() -> runtime.store.clearOldHistory(System.currentTimeMillis()))).show();
    }

    private EditText input(String hint, int limit) {
        EditText field = new EditText(this);
        field.setHint(hint);
        field.setFilters(new InputFilter[] {new InputFilter.LengthFilter(limit)});
        return field;
    }

    void relay(boolean enabled) {
        runtime.prefs.edit().putBoolean("relay", enabled).apply();
        Router router = runtime.router;
        if (router != null) work(() -> router.setRelay(enabled));
    }

    void preference(String key, boolean enabled) {
        runtime.prefs.edit().putBoolean(key, enabled).apply();
    }

    void startMesh() {
        if (runtime.mesh != null) {
            MeshService.requestStop(this);
            return;
        }
        if (runtime.starting) return;
        String[] missing = MeshService.permissions(this);
        if (missing.length > 0) {
            requestPermissions(missing, BLUETOOTH_PERMISSIONS);
            return;
        }
        BluetoothAdapter adapter = MeshService.adapter(this);
        if (adapter == null) {
            message("This device has no Bluetooth adapter.");
            return;
        }
        if (!adapter.isEnabled()) {
            startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE), ENABLE);
            return;
        }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED && !runtime.prefs.getBoolean("notificationAsked", false)) {
            preference("notificationAsked", true);
            requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, NOTIFICATIONS);
            return;
        }
        launchMesh();
    }

    private void launchMesh() {
        try {
            startForegroundService(new Intent(this, MeshService.class));
        } catch (IllegalStateException | SecurityException ex) {
            message("Android could not start networking. Try again from the app.");
        }
        refresh();
    }

    void scan() {
        BluetoothMesh mesh = runtime.mesh;
        if (mesh != null) work(() -> mesh.scan());
    }

    void discoverable() {
        if (runtime.mesh == null) return;
        try {
            startActivity(new Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
                    .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 120));
        } catch (SecurityException ex) {
            message("Allow Nearby devices permission first.");
        }
    }

    void device(BluetoothMesh.Device device) {
        BluetoothMesh mesh = runtime.mesh;
        if (mesh == null) return;
        if (device.peer == null && !device.connecting) {
            work(() -> mesh.connect(device.address));
        } else if (device.peer != null) {
            new MaterialAlertDialogBuilder(this).setTitle(device.peer.name)
                    .setItems(new String[] {"Verify contact", "Disconnect"}, (dialog, which) -> {
                        if (which == 0) verify(device.peer);
                        else work(() -> mesh.disconnect(device.address));
                    }).show();
        }
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == BLUETOOTH_PERMISSIONS) {
            if (MeshService.permissions(this).length == 0) startMesh();
            else message("Allow Nearby devices in Android Settings to use Bluetooth.");
        } else if (requestCode == NOTIFICATIONS) {
            launchMesh();
        }
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code == ENABLE && result == Activity.RESULT_OK) startMesh();
    }

    private void message(String text) {
        if (foreground && text != null) Toast.makeText(this, text, Toast.LENGTH_LONG).show();
    }
}
