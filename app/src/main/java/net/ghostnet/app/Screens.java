package net.ghostnet.app;

import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.text.InputFilter;
import android.text.InputType;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.materialswitch.MaterialSwitch;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.ghostnet.core.MeshStore.Chat;
import net.ghostnet.core.Peer;
import net.ghostnet.core.Router;
import static net.ghostnet.app.MainActivity.CHAT;
import static net.ghostnet.app.MainActivity.CHATS;
import static net.ghostnet.app.MainActivity.DIAGNOSTICS;
import static net.ghostnet.app.MainActivity.NEARBY;
import static net.ghostnet.app.MainActivity.SETTINGS;

final class Screens {
    private static final int FILL = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    private final MainActivity activity;
    private final int ink, quiet, line, received, sent, onSent;
    private LinearLayout root, content, composer, navigation;
    private TextView subtitle;
    private ScrollView scroll;
    private int page;
    private GhostDatabase.Contact contact;
    private String current = "";
    private boolean configured;
    private boolean firstDraw;

    private static final class Conversation {
        final GhostDatabase.Contact contact;
        final Chat latest;
        final int unread;

        Conversation(GhostDatabase.Contact contact, Chat latest, int unread) {
            this.contact = contact;
            this.latest = latest;
            this.unread = unread;
        }
    }

    static final class Model {
        final Peer local;
        final BluetoothMesh.Snapshot network;
        final List<Conversation> conversations = new ArrayList<>();
        final List<Chat> history;
        final long[] counters;
        final int relays;
        final boolean starting, relay, reconnect, restrictLinks, direct;
        final String error;

        Model(GhostRuntime runtime, int page, String contact) throws IOException {
            Router router = runtime.router;
            BluetoothMesh mesh = runtime.mesh;
            local = router == null ? null : router.identity().peer;
            starting = runtime.starting;
            error = runtime.serviceError;
            network = mesh == null ? null : mesh.snapshot();
            relay = runtime.prefs.getBoolean("relay", true);
            reconnect = runtime.prefs.getBoolean("autoReconnect", true);
            restrictLinks = runtime.prefs.getBoolean("restrictLinks", false);
            boolean connected = false;
            if (network != null && contact != null) {
                for (BluetoothMesh.Device device : network.devices) {
                    if (device.peer != null && device.peer.id.equals(contact)) connected = true;
                }
            }
            direct = connected;

            RoomStore store = runtime.store;
            if (local != null) store.prune(System.currentTimeMillis() - net.ghostnet.core.Envelope.LIFETIME);
            if (local != null && page == CHATS) {
                for (GhostDatabase.Contact row : store.contacts()) {
                    conversations.add(new Conversation(row, store.latest(row.id), store.unread(row.id)));
                }
                conversations.sort((a, b) -> Long.compare(b.latest == null ? 0 : b.latest.time,
                        a.latest == null ? 0 : a.latest.time));
            }
            history = page == CHAT && contact != null ? store.history(contact) : Collections.emptyList();
            counters = page == DIAGNOSTICS && router != null ? router.counters() : new long[3];
            relays = page == DIAGNOSTICS && router != null ? router.relayCount() : 0;
        }

        String key(int page) {
            StringBuilder value = new StringBuilder(local == null ? "" : local.name);
            value.append('|').append(starting).append('|').append(error).append('|').append(direct);
            if (network != null) value.append('|').append(network.peers).append('|').append(network.error);
            if (page == CHATS) {
                for (Conversation row : conversations) {
                    value.append('|').append(row.contact.id).append(row.contact.name).append(row.contact.blocked)
                            .append(row.unread);
                    if (row.latest != null) value.append(row.latest.id).append(row.latest.status);
                }
            } else if (page == CHAT) {
                for (Chat chat : history) value.append('|').append(chat.id).append(chat.status);
            } else if (page == NEARBY && network != null) {
                value.append('|').append(network.scanning);
                for (BluetoothMesh.Device device : network.devices) {
                    value.append('|').append(device.address).append(device.connecting)
                            .append(device.peer == null ? "" : device.peer.id).append(device.paired);
                }
            } else if (page == DIAGNOSTICS) {
                value.append('|').append(relays).append(java.util.Arrays.toString(counters));
                if (network != null) value.append(network.syncedAt).append(network.failures).append(network.events);
            } else if (page == SETTINGS) {
                value.append(relay).append(reconnect).append(restrictLinks);
            }
            return value.toString();
        }
    }

    Screens(MainActivity activity) {
        this.activity = activity;
        ink = color(com.google.android.material.R.attr.colorOnSurface);
        quiet = color(com.google.android.material.R.attr.colorOnSurfaceVariant);
        line = color(com.google.android.material.R.attr.colorOutlineVariant);
        received = color(com.google.android.material.R.attr.colorSurfaceVariant);
        sent = color(com.google.android.material.R.attr.colorSecondaryContainer);
        onSent = color(com.google.android.material.R.attr.colorOnSecondaryContainer);
    }

    void layout(int page, GhostDatabase.Contact contact) {
        this.page = page;
        this.contact = contact;
        current = "";
        firstDraw = true;
        root = column();
        root.setBackgroundColor(color(com.google.android.material.R.attr.colorSurface));
        LinearLayout top = row();
        top.setPadding(dp(12), dp(4), dp(12), dp(4));
        if (page == CHAT || page == DIAGNOSTICS) {
            top.addView(button("Back", activity::onBackPressed));
        }
        LinearLayout titles = column();
        titles.setPadding(dp(8), dp(4), dp(8), dp(4));
        String title = page == CHAT ? contact.name : page == NEARBY ? "Nearby"
                : page == SETTINGS ? "Settings" : page == DIAGNOSTICS ? "Diagnostics" : "GhostNet";
        titles.addView(text(title, 22, ink, true));
        subtitle = text("", 13, quiet, false);
        titles.addView(subtitle);
        top.addView(titles, new LinearLayout.LayoutParams(0, WRAP, 1));
        if (page == CHAT) top.addView(button("Contact", () -> activity.contactInfo(contact)));
        if (page == CHATS) top.addView(button("Add contact", activity::importContact));
        root.addView(top, FILL, WRAP);
        divider(root);

        scroll = new ScrollView(activity);
        scroll.setFillViewport(true);
        content = column();
        scroll.addView(content, new ScrollView.LayoutParams(FILL, WRAP));
        root.addView(scroll, new LinearLayout.LayoutParams(FILL, 0, 1));
        composer = row();
        navigation = row();
        if (page == CHAT && !contact.blocked) {
            divider(root);
            composer.setPadding(dp(12), dp(4), dp(12), dp(4));
            EditText draft = new EditText(activity);
            draft.setTextSize(16);
            draft.setHint("Message");
            draft.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            draft.setMaxLines(4);
            draft.setFilters(new InputFilter[] {new InputFilter.LengthFilter(4096)});
            composer.addView(draft, new LinearLayout.LayoutParams(0, WRAP, 1));
            composer.addView(button("Send", () -> activity.send(draft)));
            root.addView(composer, FILL, WRAP);
        } else if (page != CHAT && page != DIAGNOSTICS) {
            divider(root);
            tab("Chats", CHATS);
            tab("Nearby", NEARBY);
            tab("Settings", SETTINGS);
            root.addView(navigation, FILL, WRAP);
            navigation.setVisibility(configured ? View.VISIBLE : View.GONE);
        }
        activity.setContentView(root);
    }

    void update(Model model) {
        configured = model.local != null;
        navigation.setVisibility(configured ? View.VISIBLE : View.GONE);
        View top = ((LinearLayout) root.getChildAt(0)).getChildAt(1);
        if (page == CHATS && top != null) top.setVisibility(configured ? View.VISIBLE : View.INVISIBLE);
        if (page == CHAT) {
            subtitle.setText(model.direct ? "Connected directly" : "Messages queue until a peer connects");
        } else {
            subtitle.setText(model.network != null ? "Mesh active · " + model.network.peers + " connected"
                    : model.starting ? "Starting Bluetooth…" : "Mesh off");
        }
        String key = model.key(page);
        if (!firstDraw && key.equals(current)) return;
        current = key;
        int previousScroll = scroll.getScrollY();
        boolean bottom = firstDraw || !scroll.canScrollVertically(1);
        firstDraw = false;
        content.removeAllViews();
        if (!configured) {
            note("Choose a name to create your local identity.");
            item("Set up GhostNet", null, () -> activity.name(""));
        } else if (page == CHATS) {
            chats(model);
        } else if (page == CHAT) {
            for (Chat chat : model.history) bubble(chat);
            if (model.history.isEmpty()) note(contact.blocked ? "Contact blocked." : "No messages yet.");
        } else if (page == NEARBY) {
            nearby(model);
        } else if (page == SETTINGS) {
            settings(model);
        } else if (page == DIAGNOSTICS) {
            diagnostics(model);
        }
        if (page == CHAT && bottom) scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
        else if (previousScroll > 0) scroll.post(() -> scroll.scrollTo(0, previousScroll));
    }

    private void chats(Model model) {
        if (model.conversations.isEmpty()) {
            note("No conversations yet.");
            item("Find nearby devices", null, () -> activity.page(NEARBY, null));
            return;
        }
        for (Conversation entry : model.conversations) {
            Chat last = entry.latest;
            String detail = last == null ? "Verified contact" : last.text.replace('\n', ' ');
            if (detail.length() > 100) detail = detail.substring(0, 99) + "…";
            if (entry.contact.blocked) detail = "Blocked";
            String caption = last == null ? "" : time(last.time);
            if (entry.unread > 0) caption += " · " + entry.unread + " new";
            String row = caption.isEmpty() ? detail : caption + "\n" + detail;
            item(entry.contact.name, row, () -> activity.page(CHAT, entry.contact));
        }
    }

    private void nearby(Model model) {
        if (model.network == null) {
            if (!model.error.isEmpty()) note(model.error);
            note("Bluetooth connects GhostNet devices nearby. Allow Nearby devices when Android asks.");
            item(model.starting ? "Starting…" : "Start networking", null, activity::startMesh);
            return;
        }
        LinearLayout actions = row();
        actions.setPadding(dp(12), dp(4), dp(12), dp(4));
        actions.addView(button(model.network.scanning ? "Scanning…" : "Scan", activity::scan));
        actions.addView(button("Make discoverable", activity::discoverable));
        content.addView(actions);
        divider(content);
        if (!model.network.error.isEmpty()) note(model.network.error);
        if (model.network.devices.isEmpty()) note("Make one phone discoverable, then scan from the other.");
        for (BluetoothMesh.Device device : model.network.devices) {
            String name = device.peer == null ? device.radioName : device.peer.name;
            String detail = device.peer != null ? "Connected · Tap to verify or disconnect"
                    : device.connecting ? "Connecting…"
                    : device.paired ? "Paired in Android · Tap to connect"
                    : "Bluetooth device · Tap to connect";
            item(name, detail, () -> activity.device(device));
        }
    }

    private void settings(Model model) {
        if (!model.error.isEmpty()) note(model.error);
        item(model.network != null ? "Stop networking" : model.starting ? "Starting…" : "Start networking",
                "Bluetooth Classic", activity::startMesh);
        item("Display name", model.local.name, () -> activity.name(model.local.name));
        item("Your fingerprint", fingerprint(model.local.id), null);
        item("Share contact card", null, activity::shareCard);
        item("Copy contact card", null, activity::copyCard);
        toggle("Forward encrypted messages", model.relay, activity::relay);
        toggle("Reconnect to paired peers", model.reconnect, enabled -> activity.preference("autoReconnect", enabled));
        toggle("Restrict incoming links to remembered peers", model.restrictLinks,
                enabled -> activity.preference("restrictLinks", enabled));
        item("Theme", null, activity::theme);
        item("Diagnostics", null, () -> activity.page(DIAGNOSTICS, null));
        item("Clear older chat history", null, activity::clearOldHistory);
    }

    private void diagnostics(Model model) {
        BluetoothMesh.Snapshot network = model.network;
        int discovered = 0;
        if (network != null) {
            for (BluetoothMesh.Device device : network.devices) if (device.seen > 0) discovered++;
        }
        item("Transport", "Bluetooth Classic RFCOMM", null);
        item("Connected peers", Integer.toString(network == null ? 0 : network.peers), null);
        item("Recently discovered devices", Integer.toString(discovered), null);
        item("Relay queue", Integer.toString(model.relays), null);
        item("Relay transfers", Long.toString(model.counters[0]), null);
        item("Duplicates / rejected envelopes", model.counters[1] + " / " + model.counters[2], null);
        item("Link failures this session", Integer.toString(network == null ? 0 : network.failures), null);
        item("Last sync", network == null || network.syncedAt == 0 ? "No synchronization yet" : time(network.syncedAt), null);
        if (network != null && !network.events.isEmpty()) {
            item("Direct Bluetooth connection log", String.join("\n", network.events), null);
        }
    }

    private void bubble(Chat chat) {
        LinearLayout lane = row();
        lane.setGravity(chat.outgoing ? Gravity.END : Gravity.START);
        lane.setPadding(dp(12), dp(4), dp(12), dp(4));
        LinearLayout bubble = column();
        bubble.setPadding(dp(12), dp(7), dp(12), dp(7));
        android.graphics.drawable.GradientDrawable background = new android.graphics.drawable.GradientDrawable();
        background.setColor(chat.outgoing ? sent : received);
        background.setCornerRadius(dp(12));
        bubble.setBackground(background);
        int color = chat.outgoing ? onSent : ink;
        TextView message = text(chat.text, 16, color, false);
        int width = activity.getResources().getDisplayMetrics().widthPixels;
        message.setMaxWidth(Math.max(dp(120), width - dp(96)));
        bubble.addView(message);
        String meta = time(chat.time);
        if (chat.outgoing) meta += " · " + status(chat);
        bubble.addView(text(meta, 12, color, false));
        lane.addView(bubble);
        content.addView(lane);
    }

    private String status(Chat chat) {
        switch (chat.status) {
            case TRANSFERRED: return "Peer has a copy";
            case RELAYED: return "Relay has a copy";
            case DELIVERED: return "Delivered";
            case EXPIRED: return "Expired";
            default: return "Queued";
        }
    }

    private void tab(String label, int target) {
        MaterialButton tab = button(label, () -> activity.page(target, null));
        tab.setSelected(page == target);
        if (tab.isSelected()) tab.setBackgroundTintList(ColorStateList.valueOf(sent));
        navigation.addView(tab, new LinearLayout.LayoutParams(0, WRAP, 1));
    }

    private void item(String title, String detail, Runnable action) {
        LinearLayout item = column();
        item.setPadding(dp(20), dp(10), dp(20), dp(10));
        item.setMinimumHeight(dp(52));
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.addView(text(title, 16, ink, action != null));
        if (detail != null) item.addView(text(detail, 14, quiet, false));
        if (action != null) {
            android.util.TypedValue background = new android.util.TypedValue();
            activity.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, background, true);
            item.setBackgroundResource(background.resourceId);
            item.setFocusable(true);
            item.setOnClickListener(view -> action.run());
        }
        content.addView(item);
        divider(content);
    }

    private void toggle(String title, boolean value, java.util.function.Consumer<Boolean> action) {
        MaterialSwitch widget = new MaterialSwitch(activity);
        widget.setText(title);
        widget.setPadding(dp(20), 0, dp(20), 0);
        widget.setMinHeight(dp(52));
        widget.setChecked(value);
        widget.setOnCheckedChangeListener((view, checked) -> action.accept(checked));
        content.addView(widget);
        divider(content);
    }

    private void note(String message) {
        TextView note = text(message, 15, quiet, false);
        note.setPadding(dp(20), dp(16), dp(20), dp(16));
        content.addView(note);
    }

    private MaterialButton button(String name, Runnable action) {
        MaterialButton button = new MaterialButton(activity, null,
                android.R.attr.borderlessButtonStyle);
        button.setText(name);
        button.setTextColor(color(com.google.android.material.R.attr.colorOnSurface));
        button.setMinHeight(dp(48));
        button.setOnClickListener(view -> action.run());
        return button;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(activity);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private void divider(LinearLayout parent) {
        View view = new View(activity);
        view.setBackgroundColor(line);
        parent.addView(view, FILL, dp(1));
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout row() {
        LinearLayout layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.HORIZONTAL);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    private int color(int attr) { return MaterialColors.getColor(activity, attr, 0xff222222); }
    private int dp(int amount) { return Math.round(amount * activity.getResources().getDisplayMetrics().density); }

    private String time(long epoch) { return DateFormat.getTimeFormat(activity).format(new java.util.Date(epoch)); }

    static String fingerprint(String id) {
        StringBuilder formatted = new StringBuilder();
        for (int i = 0; i < id.length(); i += 4) {
            if (i != 0) formatted.append(i % 16 == 0 ? '\n' : ' ');
            formatted.append(id, i, Math.min(i + 4, id.length()));
        }
        return formatted.toString();
    }
}
