package io.github.padlink;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Setup: pick a layout, pick a connection, start. */
public class MainActivity extends Activity {
    private static final int ASK_PERMISSION = 1, ASK_ENABLE = 2, ASK_VISIBLE = 3;
    private static final int INK = Color.parseColor("#F4F6FA"), SOFT = Color.parseColor("#B9C2D3");
    private static final int CARD = Color.parseColor("#262C38"), EDGE = Color.parseColor("#59647A");
    private static final int ACCENT = Color.parseColor("#F2B84B"), DARK = Color.parseColor("#12151C");
    private static final int WARN = Color.parseColor("#FF9A90");

    private static final String[] GAME_HELP = {
            "Every button, placed like the real controller.",
            "Bigger sticks, with a large fire button beside your aiming thumb.",
            "Tall gas and brake pedals: press high for full power, slide down to ease off. No right stick.",
            "Big D-pad and eight arcade buttons you can press in pairs. No sticks.",
            "Extra-large D-pad and buttons for 2D and classic games. No sticks."};

    private SharedPreferences prefs;
    private final TextView[] layouts = new TextView[3], links = new TextView[2], games = new TextView[5];
    private int layout, link, game;
    private CheckBox tilt;
    private TextView gameHelp, update, updateNote;
    private Updater updater;
    private Updater.Release newest;
    private boolean askedByHand;
    private EditText host, pin;
    private LinearLayout wifiBox;
    private TextView help, message, find, controllers;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = getSharedPreferences("padlink", MODE_PRIVATE);
        layout = prefs.getInt("layout", 0);
        link = prefs.getInt("link", 0);
        game = prefs.getInt("game", 0);

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(20), dp(20), dp(20), dp(28));
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(page);

        page.addView(label("PadLink", 28, INK, true));
        page.addView(label("Your phone as a game controller", 15, SOFT, false));

        update = button("", ACCENT, DARK);
        update.setVisibility(View.GONE);
        update.setOnClickListener(v -> { if (newest != null) updater.install(newest); });
        page.addView(update, below(16));
        updateNote = label("", 14, SOFT, false);
        updateNote.setVisibility(View.GONE);
        page.addView(updateNote, below(8));

        page.addView(heading("Layout"));
        page.addView(choices(layouts, 0, new String[]{"Xbox", "PlayStation", "Switch"}, i -> { layout = i; refresh(); }));
        page.addView(heading("Game type"));
        page.addView(choices(games, 0, new String[]{"Standard", "Shooter", "Racing"}, i -> { game = i; refresh(); }));
        page.addView(choices(games, 3, new String[]{"Fighting", "Retro"}, i -> { game = i; refresh(); }), below(8));
        gameHelp = label("", 14, SOFT, false);
        page.addView(gameHelp, below(10));
        tilt = option("Tilt the phone to steer", "tilt", false);
        page.addView(tilt);
        page.addView(heading("Connect with"));
        page.addView(choices(links, 0, new String[]{"Wi-Fi", "Bluetooth"}, i -> { link = i; refresh(); }));
        help = label("", 14, SOFT, false);
        page.addView(help, below(10));

        wifiBox = new LinearLayout(this);
        wifiBox.setOrientation(LinearLayout.VERTICAL);
        host = field("PC address, such as 192.168.1.20", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        host.setText(prefs.getString("host", ""));
        pin = field("PIN shown on the PC", InputType.TYPE_CLASS_NUMBER);
        pin.setText(prefs.getString("pin", ""));
        find = button("Find my PC", CARD, INK);
        find.setOnClickListener(v -> findPc());
        wifiBox.addView(find, below(12));
        wifiBox.addView(host, below(10));
        wifiBox.addView(pin, below(10));
        page.addView(wifiBox);

        page.addView(heading("Controller connected to this phone"));
        controllers = label("", 14, SOFT, false);
        page.addView(controllers);
        TextView setup = button("Set up controller buttons", CARD, INK);
        setup.setOnClickListener(v -> startActivity(new Intent(this, ControllerSetupActivity.class)));
        page.addView(setup, below(10));

        page.addView(heading("Options"));
        page.addView(option("Vibration", "haptics", true));
        page.addView(option("Analog triggers (slide down to press harder)", "analog", false));

        page.addView(option("Mouse touchpad and keyboard", "mouse", true));
        page.addView(option("Pinch and three-finger gestures", "gestures", true));
        page.addView(label("Touchpad: tap to click, two fingers to right-click or scroll, tap then drag to select, "
                + "three-finger tap to middle-click. On the PlayStation layout, hold still for the PAD button.\n\n"
                + "Gestures: pinch to zoom. Swipe three fingers up for all windows, down for the desktop, "
                + "sideways to switch apps. Swipe four fingers sideways to switch desktops.\n\n"
                + "The keyboard button opens a PC keyboard, and from there a full-screen touchpad.\n\n"
                + "If you change the mouse and keyboard option, unpair and pair Bluetooth devices again.", 14, SOFT, false));

        message = label("", 15, WARN, false);
        page.addView(message, below(12));
        TextView start = button("Start controller", ACCENT, DARK);
        start.setOnClickListener(v -> start());
        page.addView(start, below(8));

        TextView details = button("Connection details", CARD, INK);
        details.setOnClickListener(v -> showDetails());
        page.addView(details, below(12));

        page.addView(option("Check for updates when the app opens", "updates", true), below(12));
        TextView check = button("Check for updates (this is build " + Updater.build(this) + ")", CARD, INK);
        check.setOnClickListener(v -> { askedByHand = true; note("Checking…"); updater.check(); scroll.smoothScrollTo(0, 0); });
        page.addView(check, below(8));

        setContentView(scroll);
        refresh();
        updater = new Updater(this, updates);
        if (prefs.getBoolean("updates", true)) updater.check();
    }

    private void refresh() {
        for (int i = 0; i < layouts.length; i++) mark(layouts[i], i == layout);
        for (int i = 0; i < links.length; i++) mark(links[i], i == link);
        for (int i = 0; i < games.length; i++) mark(games[i], i == game);
        gameHelp.setText(GAME_HELP[game]);
        tilt.setVisibility(game == PadLayout.RACING ? View.VISIBLE : View.GONE);
        wifiBox.setVisibility(link == 0 ? View.VISIBLE : View.GONE);
        help.setText(link == 0
                ? "For Windows PCs. Run padlink_server.py on the PC first, on the same network."
                : "For PCs, Android phones and Android TV. If the two were paired before, unpair on both first, then choose Pair a new device.");
        showControllers();
        message.setText("");
        prefs.edit().putInt("layout", layout).putInt("link", link).putInt("game", game).apply();
    }

    @Override protected void onResume() {
        super.onResume();
        showControllers();
    }

    @Override public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (focus) showControllers();
    }

    private void showControllers() {
        StringBuilder names = new StringBuilder();
        for (InputDevice d : ControllerInput.connected()) names.append(names.length() == 0 ? "Found: " : ", ").append(d.getName());
        controllers.setText((names.length() == 0
                ? "None found. Plug in a USB-C controller, or pair one in Android's Bluetooth settings."
                : names + ". Its buttons work as soon as you start.")
                + (link == 0 ? " For games that only accept Xbox controllers, choose the Xbox layout."
                : " In Bluetooth mode only a USB-C controller works. Use Wi-Fi mode for a Bluetooth one."));
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        if (updater != null) updater.close();
    }

    private final Updater.Listener updates = new Updater.Listener() {
        @Override public void onFound(Updater.Release r) {
            newest = r;
            update.setVisibility(r == null ? View.GONE : View.VISIBLE);
            if (r != null) {
                update.setText("Update to build " + r.build);
                note("PadLink closes to finish the update. Then open it again.");
            } else note(askedByHand ? "You have the newest build." : "");
            askedByHand = false;
        }
        @Override public void onProgress(String text) { note(text); }
        @Override public void onProblem(String text) {
            // Being offline when the app opens isn't worth a message.
            if (newest != null || askedByHand) note(text);
            askedByHand = false;
        }
    };

    private void note(String text) {
        updateNote.setText(text);
        updateNote.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
    }

    /** Plain log the user can copy when something doesn't connect. */
    private void showDetails() {
        String text = Link.history();
        new AlertDialog.Builder(this).setTitle("Connection details").setMessage(text)
                .setPositiveButton("Copy", (d, i) -> {
                    ClipboardManager c = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    if (c != null) c.setPrimaryClip(ClipData.newPlainText("PadLink", text));
                })
                .setNegativeButton("Close", null).show();
    }

    private void findPc() {
        find.setEnabled(false);
        find.setText("Searching…");
        message.setText("");
        new Thread(() -> {
            Map<String, String> found = WifiLink.find();
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                find.setEnabled(true);
                find.setText("Find my PC");
                List<String> addresses = new ArrayList<>(found.keySet());
                if (addresses.isEmpty())
                    message.setText("No PC found. Check that the server is running and allowed through the firewall, or type its address.");
                else if (addresses.size() == 1) host.setText(addresses.get(0));
                else {
                    String[] names = new String[addresses.size()];
                    for (int i = 0; i < names.length; i++)
                        names[i] = found.get(addresses.get(i)) + "  (" + addresses.get(i) + ")";
                    new AlertDialog.Builder(this).setTitle("Choose your PC")
                            .setItems(names, (d, i) -> host.setText(addresses.get(i))).show();
                }
            });
        }).start();
    }

    private void start() {
        message.setText("");
        if (link == 1) { startBluetooth(); return; }
        String h = host.getText().toString().trim(), p = pin.getText().toString().trim();
        if (h.isEmpty()) { message.setText("Tap Find my PC, or type the PC's address."); return; }
        if (!p.matches("\\d{6}")) { message.setText("Enter the 6-digit PIN shown on the PC."); return; }
        prefs.edit().putString("host", h).putString("pin", p).apply();
        open(new WifiLink(h, Integer.parseInt(p), layout == PadLayout.PLAYSTATION));
    }

    private BluetoothAdapter adapter() {
        BluetoothManager m = (BluetoothManager) getSystemService(BLUETOOTH_SERVICE);
        return m == null ? null : m.getAdapter();
    }

    @SuppressLint("MissingPermission")
    private void startBluetooth() {
        BluetoothAdapter a = adapter();
        if (a == null) { message.setText("This device has no Bluetooth."); return; }
        if (Build.VERSION.SDK_INT >= 31 && (denied(Manifest.permission.BLUETOOTH_CONNECT)
                || denied(Manifest.permission.BLUETOOTH_ADVERTISE))) {
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT,
                    Manifest.permission.BLUETOOTH_ADVERTISE}, ASK_PERMISSION);
            return;
        }
        if (!a.isEnabled()) {
            startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE), ASK_ENABLE);
            return;
        }
        List<BluetoothDevice> paired = new ArrayList<>(a.getBondedDevices());
        String[] names = new String[paired.size() + 1];
        names[0] = "Pair a new device";
        for (int i = 0; i < paired.size(); i++) {
            String n = paired.get(i).getName();
            names[i + 1] = n == null ? paired.get(i).getAddress() : n;
        }
        new AlertDialog.Builder(this).setTitle("Control which device?").setItems(names, (d, i) -> {
            if (i > 0) open(new BluetoothLink(this, a, paired.get(i - 1), mouse()));
            else startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
                    .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 180), ASK_VISIBLE);
        }).show();
    }

    private boolean mouse() { return prefs.getBoolean("mouse", true); }

    private boolean denied(String permission) {
        return checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED;
    }

    @Override public void onRequestPermissionsResult(int code, String[] names, int[] results) {
        super.onRequestPermissionsResult(code, names, results);
        if (code != ASK_PERMISSION || results.length == 0) return;
        for (int r : results) if (r != PackageManager.PERMISSION_GRANTED) {
            message.setText("Allow Nearby devices for PadLink in Settings to use Bluetooth.");
            return;
        }
        startBluetooth();
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code == ASK_ENABLE) {
            if (result == RESULT_OK) startBluetooth(); else message.setText("Turn on Bluetooth to continue.");
        } else if (code == ASK_VISIBLE) {
            if (result == RESULT_CANCELED) message.setText("The other device can't see this phone unless you allow it.");
            else open(new BluetoothLink(this, adapter(), null, mouse()));
        }
    }

    private void open(Link next) {
        Link.replace(next);
        startActivity(new Intent(this, PadActivity.class));
    }

    // ---- small view helpers ----

    private interface Pick { void at(int index); }

    private LinearLayout choices(TextView[] into, int first, String[] names, Pick pick) {
        LinearLayout row = new LinearLayout(this);
        for (int i = 0; i < names.length; i++) {
            int index = first + i;
            TextView t = button(names[i], CARD, INK);
            t.setPadding(dp(4), dp(8), dp(4), dp(8));
            t.setSingleLine(true);
            t.setAutoSizeTextTypeUniformWithConfiguration(11, 16, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
            t.setOnClickListener(v -> pick.at(index));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(52), 1);
            if (i > 0) p.setMarginStart(dp(8));
            row.addView(t, p);
            into[index] = t;
        }
        return row;
    }

    private void mark(TextView t, boolean on) {
        t.setBackground(box(on ? ACCENT : CARD, on ? ACCENT : EDGE));
        t.setTextColor(on ? DARK : INK);
        t.setSelected(on);
    }

    private TextView label(String text, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(text); t.setTextSize(size); t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private TextView heading(String text) {
        TextView t = label(text, 16, INK, true);
        t.setPadding(0, dp(24), 0, dp(10));
        return t;
    }

    private TextView button(String text, int color, int ink) {
        TextView t = label(text, 16, ink, true);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(52));
        t.setBackground(box(color, color == CARD ? EDGE : color));
        t.setClickable(true); t.setFocusable(true);
        return t;
    }

    private EditText field(String hint, int type) {
        EditText e = new EditText(this);
        e.setHint(hint); e.setInputType(type); e.setSingleLine(true);
        e.setTextColor(INK); e.setHintTextColor(SOFT); e.setTextSize(16);
        e.setMinHeight(dp(52));
        e.setPadding(dp(14), dp(8), dp(14), dp(8));
        e.setBackground(box(DARK, EDGE));
        return e;
    }

    private CheckBox option(String text, String key, boolean preset) {
        CheckBox c = new CheckBox(this);
        c.setText(text); c.setTextSize(16); c.setTextColor(INK);
        c.setMinHeight(dp(48));
        c.setChecked(prefs.getBoolean(key, preset));
        c.setOnCheckedChangeListener((v, on) -> prefs.edit().putBoolean(key, on).apply());
        return c;
    }

    private GradientDrawable box(int color, int edge) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color); g.setCornerRadius(dp(12)); g.setStroke(dp(1), edge);
        return g;
    }

    private LinearLayout.LayoutParams below(int gap) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(gap);
        return p;
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
