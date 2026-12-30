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
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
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
import rikka.shizuku.Shizuku;

/** Setup: pick a layout, pick a connection, start. */
public class MainActivity extends Activity {
    private static final int ASK_PERMISSION = 1, ASK_ENABLE = 2, ASK_VISIBLE = 3, ASK_SHIZUKU = 4, ASK_NOTIFY = 5;
    private static final int INK = Color.parseColor("#F4F6FA"), SOFT = Color.parseColor("#B9C2D3");
    private static final int CARD = Color.parseColor("#262C38"), EDGE = Color.parseColor("#59647A");
    private static final int ACCENT = Color.parseColor("#F2B84B"), DARK = Color.parseColor("#12151C");
    private static final int WARN = Color.parseColor("#FF9A90");

    private static final String[] GAME_HELP = {
            "Every button, placed like the real controller.",
            "Bigger sticks, with a large fire button beside your aiming thumb.",
            "Tall gas and brake pedals: press high for full power, slide down to ease off. No right stick.",
            "Big D-pad and eight arcade buttons you can press in pairs. No sticks.",
            "Extra-large D-pad and buttons for 2D and classic games. No sticks.",
            "Like a phone game: the left half moves and the right half aims, wherever your thumbs land. Slide off the big fire button to aim while shooting.",
            "For AR glasses, or eyes on another screen. Index fingers rest on the four large top buttons and thumbs land anywhere. Press below a stick to click it, or double-tap and hold the stick. Slide on to steer. Hold Home, the keyboard or the slider button for half a second.",
            "For music games. Each lane is a full-height column, so tap anywhere in it, or slide across. The small buttons on top are for the game's menus. Hold the slider button for half a second."};

    private SharedPreferences prefs;
    private final TextView[] layouts = new TextView[3], links = new TextView[3], acts = new TextView[2], ways = new TextView[2], games = new TextView[PadLayout.GAMES],
            gyros = new TextView[3], speeds = new TextView[3];
    private boolean asKeys, taps;
    private LinearLayout tapsBox, laneBox;
    private final TextView[] laneViews = new TextView[3];
    private TextView tapsHelp;
    private LinearLayout keysBox;
    private TextView keysHelp, editKeys;
    private int layout, link, game, gyro, gyroSpeed;
    private CheckBox overlay, aimOnly, swipe;
    private TextView start, gyroHelp, speedTitle;
    private LinearLayout speedRow;
    private CheckBox tilt;
    private TextView gameHelp, update, updateNote;
    private Updater updater;
    private Updater.Release newest;
    private boolean askedByHand, askedNotify;
    private EditText host, pin;
    private LinearLayout wifiBox, pcBox, addBox;
    private TextView forget;
    private String chosen;       // id of the saved PC to use; empty = add a new one
    private boolean pairing;
    private TextView help, message, find, controllers;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = getSharedPreferences("padlink", MODE_PRIVATE);
        layout = prefs.getInt("layout", 0);
        link = prefs.getInt("link", 0);
        game = prefs.getInt("game", 0);
        asKeys = prefs.getBoolean("asKeys", false);
        taps = prefs.getBoolean("taps", false);
        gyro = prefs.getInt("gyro", 0);
        gyroSpeed = prefs.getInt("gyroSpeed", 1);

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

        TextView about = button("What PadLink does", CARD, INK);
        about.setOnClickListener(v -> startActivity(new Intent(this, WelcomeActivity.class)));
        page.addView(about, below(16));

        page.addView(heading("Layout"));
        page.addView(choices(layouts, 0, new String[]{"Xbox", "PlayStation", "Switch"}, i -> { layout = i; refresh(); }));
        page.addView(heading("Game type"));
        page.addView(choices(games, 0, new String[]{"Standard", "Shooter", "Racing"}, i -> { game = i; refresh(); }));
        page.addView(choices(games, 3, new String[]{"Fighting", "Retro", "Mobile"}, i -> { game = i; refresh(); }), below(8));
        page.addView(choices(games, 6, new String[]{"No-look (AR glasses)", "Rhythm"}, i -> { game = i; refresh(); }), below(8));
        gameHelp = label("", 14, SOFT, false);
        page.addView(gameHelp, below(10));
        tilt = option("Tilt the phone to steer", "tilt", false);
        page.addView(tilt);
        laneBox = choices(laneViews, 0, new String[]{"2 lanes", "4 lanes", "6 lanes"}, i -> {
            prefs.edit().putInt("lanes", 2 + 2 * i).apply();
            refresh();
        });
        page.addView(laneBox, below(10));
        swipe = option("Swipe to aim, instead of a stick on the right", "swipe", false);
        page.addView(swipe);
        TextView move = button("Move and resize controls", CARD, INK);
        move.setOnClickListener(v -> startActivity(new Intent(this, LayoutEditActivity.class)));
        page.addView(move, below(10));
        keysBox = new LinearLayout(this);
        keysBox.setOrientation(LinearLayout.VERTICAL);
        keysBox.addView(heading("Buttons act as"));
        keysBox.addView(choices(acts, 0, new String[]{"Controller", "Keyboard keys"}, i -> { asKeys = i == 1; refresh(); }));
        keysHelp = label("", 14, SOFT, false);
        keysBox.addView(keysHelp, below(10));
        editKeys = button("Choose keys", CARD, INK);
        editKeys.setOnClickListener(v -> startActivity(new Intent(this, KeyBindActivity.class)));
        keysBox.addView(editKeys, below(10));
        page.addView(keysBox);
        page.addView(heading("Connect with"));
        page.addView(choices(links, 0, new String[]{"Wi-Fi", "Bluetooth", "This phone"}, i -> { link = i; refresh(); }));
        help = label("", 14, SOFT, false);
        page.addView(help, below(10));

        wifiBox = new LinearLayout(this);
        wifiBox.setOrientation(LinearLayout.VERTICAL);
        chosen = prefs.getString("pc", "");
        pcBox = new LinearLayout(this);
        pcBox.setOrientation(LinearLayout.VERTICAL);
        wifiBox.addView(pcBox, below(12));
        addBox = new LinearLayout(this);
        addBox.setOrientation(LinearLayout.VERTICAL);
        find = button("Find my PC", CARD, INK);
        find.setOnClickListener(v -> findPc());
        host = field("PC address, such as 192.168.1.20", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        pin = field("PIN shown on the PC", InputType.TYPE_CLASS_NUMBER);
        addBox.addView(find, below(10));
        addBox.addView(host, below(10));
        addBox.addView(pin, below(10));
        addBox.addView(label("Needed once. The PC remembers this phone afterwards. A guest PIN only allows the controller, "
                + "until PadLink-PC closes.", 14, SOFT, false), below(8));
        wifiBox.addView(addBox);
        forget = button("Forget this PC", CARD, INK);
        forget.setOnClickListener(v -> forgetPc());
        wifiBox.addView(forget, below(10));
        TextView away = button("Play from another network", CARD, INK);
        away.setOnClickListener(v -> showAway());
        wifiBox.addView(away, below(10));
        page.addView(wifiBox);
        tapsBox = new LinearLayout(this);
        tapsBox.setOrientation(LinearLayout.VERTICAL);
        tapsBox.addView(heading("Buttons act as"));
        tapsBox.addView(choices(ways, 0, new String[]{"Xbox controller", "Screen taps"}, i -> {
            if (GameService.running) stopService(new Intent(this, GameService.class));   // it starts in one way or the other
            taps = i == 1;
            refresh();
            showRunning(false);
        }));
        tapsHelp = label("", 14, SOFT, false);
        tapsBox.addView(tapsHelp, below(10));
        TextView guide = button("Set up Shizuku, step by step", CARD, INK);
        guide.setOnClickListener(v -> startActivity(new Intent(this, ShizukuGuideActivity.class)));
        tapsBox.addView(guide, below(10));
        page.addView(tapsBox);
        overlay = option("Touch controls over games", "overlay", true);
        page.addView(overlay);

        page.addView(heading("Gyro aiming"));
        page.addView(choices(gyros, 0, new String[]{"Off", "Right stick", "Mouse"}, i -> { gyro = i; refresh(); }));
        gyroHelp = label("", 14, SOFT, false);
        page.addView(gyroHelp, below(10));
        speedTitle = label("Sensitivity", 14, INK, true);
        page.addView(speedTitle, below(12));
        speedRow = choices(speeds, 0, new String[]{"Low", "Medium", "High"}, i -> { gyroSpeed = i; refresh(); });
        page.addView(speedRow, below(8));
        aimOnly = option("Only while the left trigger is held", "aimOnly", false);
        page.addView(aimOnly);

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
        start = button("Start controller", ACCENT, DARK);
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
        Shizuku.addRequestPermissionResultListener(shizukuAnswer);
        updater = new Updater(this, updates);
        if (prefs.getBoolean("updates", true)) updater.check();
        if (!prefs.getBoolean("welcomed", false)) {
            // Marked here already: Android may create this screen again before the welcome screen gets going.
            prefs.edit().putBoolean("welcomed", true).apply();
            startActivity(new Intent(this, WelcomeActivity.class));
        }
    }

    private void refresh() {
        prefs.edit().putInt("game", game).apply();   // the keys shown below depend on it
        for (int i = 0; i < layouts.length; i++) mark(layouts[i], i == layout);
        for (int i = 0; i < links.length; i++) mark(links[i], i == link);
        for (int i = 0; i < games.length; i++) mark(games[i], i == game);
        gameHelp.setText(GAME_HELP[game]);
        tilt.setVisibility(game == PadLayout.RACING ? View.VISIBLE : View.GONE);
        laneBox.setVisibility(game == PadLayout.RHYTHM ? View.VISIBLE : View.GONE);
        for (int i = 0; i < 3; i++) mark(laneViews[i], prefs.getInt("lanes", 4) == 2 + 2 * i);
        swipe.setVisibility(game == PadLayout.MOBILE || game == PadLayout.NO_LOOK ? View.VISIBLE : View.GONE);
        keysBox.setVisibility(link == 2 ? View.GONE : View.VISIBLE);
        for (int i = 0; i < acts.length; i++) mark(acts[i], asKeys == (i == 1));
        editKeys.setVisibility(asKeys ? View.VISIBLE : View.GONE);
        keysHelp.setText(asKeys ? "For PC games without controller support. Using: " + KeyBinds.current(prefs).name + "."
                : "Games see a real controller. For games that don't support one, choose Keyboard keys.");
        wifiBox.setVisibility(link == 0 ? View.VISIBLE : View.GONE);
        showPcs();
        tapsBox.setVisibility(link == 2 ? View.VISIBLE : View.GONE);
        for (int i = 0; i < ways.length; i++) mark(ways[i], taps == (i == 1));
        tapsHelp.setText(taps
                ? "For games without controller support. Needs a real controller connected to this phone. Tap Start, open your game, "
                + "then tap the small PadLink button to place each control. There are five sets, one per game if you like.\n\n"
                + "Some online games don't allow this and may ban accounts. Check the game's rules first."
                : "For games that support controllers.");
        overlay.setVisibility(link == 2 && !taps ? View.VISIBLE : View.GONE);
        for (int i = 0; i < gyros.length; i++) mark(gyros[i], i == gyro);
        for (int i = 0; i < speeds.length; i++) mark(speeds[i], i == gyroSpeed);
        int more = gyro == Gyro.OFF ? View.GONE : View.VISIBLE;
        speedTitle.setVisibility(more);
        speedRow.setVisibility(more);
        aimOnly.setVisibility(more);
        gyroHelp.setText(!Motion.hasGyro(this) ? "This phone has no gyroscope, so this won't do anything."
                : gyro == Gyro.OFF ? "Turn and tilt the phone to aim."
                : gyro == Gyro.STICK ? "Turning the phone moves the right stick. Works in every game with a controller."
                : link == 2 ? "The mouse only exists on a PC, so this mode uses the right stick instead."
                : "Turning the phone moves the mouse. Most precise, for games that accept mouse and controller together.");
        help.setText(link == 2
                ? "For games on this phone. Needs the free Shizuku app, no root."
                : link == 0
                ? "For Windows PCs. Run PadLink-PC.exe on the PC first. Works on the same network, or from anywhere with Tailscale."
                : "For PCs, Android phones and Android TV. On a Windows PC, also run PadLink-PC.exe so games see an Xbox controller. If the two were paired before, unpair on both first, then choose Pair a new device.");
        showControllers();
        message.setText("");
        showRunning(link == 2 && GameService.running);
        prefs.edit().putInt("layout", layout).putInt("link", link).putInt("game", game).putInt("gyro", gyro).putInt("gyroSpeed", gyroSpeed).putBoolean("asKeys", asKeys).putBoolean("taps", taps).apply();
    }

    @Override protected void onResume() {
        super.onResume();
        swipe.setChecked(prefs.getBoolean("swipe", false));   // this and the next two can change on the controller screen
        int picked = prefs.getInt("link", link);   // on the welcome screen
        if (picked != link) { link = picked; refresh(); }
        int played = prefs.getInt("game", 0);
        boolean keysNow = prefs.getBoolean("asKeys", false);
        if (played != game || game == PadLayout.RHYTHM || keysNow != asKeys || asKeys) { game = played; asKeys = keysNow; refresh(); }
        showPcs();
        showControllers();
        showRunning(link == 2 && GameService.running);
    }

    @Override public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (focus) showControllers();
    }

    /** One button per paired PC, plus one to add another. */
    private void showPcs() {
        List<SavedPc> all = SavedPc.load(prefs);
        boolean known = false;
        for (SavedPc p : all) known |= SavedPc.hex(p.id).equals(chosen);
        if (!known) chosen = "";
        pcBox.removeAllViews();
        for (SavedPc p : all) addPcButton(p.name + (p.guest ? "  (guest)" : ""), SavedPc.hex(p.id));
        if (!all.isEmpty()) addPcButton("Add a PC", "");
        addBox.setVisibility(chosen.isEmpty() ? View.VISIBLE : View.GONE);
        forget.setVisibility(chosen.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void addPcButton(String text, String id) {
        TextView t = button(text, CARD, INK);
        t.setPadding(dp(12), dp(8), dp(12), dp(8));
        mark(t, id.equals(chosen));
        t.setOnClickListener(v -> { choosePc(id); refresh(); });
        pcBox.addView(t, below(pcBox.getChildCount() == 0 ? 0 : 8));
    }

    private void choosePc(String id) {
        chosen = id;
        prefs.edit().putString("pc", id).apply();
    }

    private SavedPc chosenPc() {
        for (SavedPc p : SavedPc.load(prefs)) if (SavedPc.hex(p.id).equals(chosen)) return p;
        return null;
    }

    private void forgetPc() {
        SavedPc p = chosenPc();
        if (p == null) return;
        new AlertDialog.Builder(this).setTitle("Forget " + p.name + "?")
                .setMessage("You will need its PIN to connect again.")
                .setPositiveButton("Forget", (d, i) -> { SavedPc.store(prefs, p, false); choosePc(""); refresh(); })
                .setNegativeButton("Cancel", null).show();
    }

    /** Stays the same for this install, so pairing again replaces the old entry on the PC. */
    private byte[] phoneId() {
        String id = prefs.getString("phoneId", "");
        if (id.isEmpty()) {
            id = SavedPc.hex(Secure.random(8));
            prefs.edit().putString("phoneId", id).apply();
        }
        return SavedPc.bytes(id);
    }

    private void openPc(SavedPc p) {
        SharedPreferences store = prefs;   // the link outlives this screen
        open(new WifiLink(p, phoneId(), layout == PadLayout.PLAYSTATION, now -> SavedPc.store(store, now, true)));
    }

    private void showControllers() {
        StringBuilder names = new StringBuilder();
        for (InputDevice d : ControllerInput.connected()) names.append(names.length() == 0 ? "Found: " : ", ").append(d.getName());
        controllers.setText((names.length() == 0
                ? "None found. Plug in a USB-C controller, or pair one in Android's Bluetooth settings."
                : names + ". Its buttons work as soon as you start.")
                + (link == 0 ? " For games that only accept Xbox controllers, choose the Xbox layout."
                : link == 2 ? " It is hidden from games while PadLink runs, so they only see " + (taps ? "taps." : "the Xbox one.")
                : " In Bluetooth mode only a USB-C controller works. Use Wi-Fi mode for a Bluetooth one."));
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        if (updater != null) updater.close();
        Shizuku.removeRequestPermissionResultListener(shizukuAnswer);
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

    /** The internet has no safe direct way in, so the private network app does the connecting and encrypting. */
    private void showAway() {
        new AlertDialog.Builder(this).setTitle("Play from another network")
                .setMessage("Use the free Tailscale app. It links your phone and PC privately, on any Wi-Fi or mobile data.\n\n"
                        + "1. Install Tailscale on this phone and on the PC. Sign in to the same account on both and turn it on.\n"
                        + "2. At home, connect to the PC once with PadLink. It then remembers both its home and Tailscale address.\n"
                        + "3. From anywhere, choose the PC here and start.\n\n"
                        + "Not at home now? Add the PC with the address starting with 100 that PadLink-PC shows. "
                        + "The PC must stay awake with PadLink-PC open.")
                .setPositiveButton("Get Tailscale", (d, i) -> startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://play.google.com/store/apps/details?id=com.tailscale.ipn"))))
                .setNegativeButton("Close", null).show();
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
        String known = host.getText().toString().trim();
        new Thread(() -> {
            Map<String, String> found = WifiLink.find(known);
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
        if (asKeys && link != 2) {
            SavedPc to = link == 0 ? chosenPc() : null;
            if (!mouse()) { message.setText("Turn on Mouse touchpad and keyboard above to use keyboard keys."); return; }
            if (to != null && to.guest) { message.setText("A guest PIN only allows the controller. Pair with the owner's PIN to use keyboard keys."); return; }
        }
        if (link == 1) { startBluetooth(); return; }
        if (link == 2) { startPhone(); return; }
        SavedPc known = chosenPc();
        if (known != null) { openPc(known); return; }
        String h = host.getText().toString().trim(), p = pin.getText().toString().trim();
        if (h.isEmpty()) { message.setText("Tap Find my PC, or type the PC's address."); return; }
        if (!p.matches("\\d{6}")) { message.setText("Enter the 6-digit PIN shown on the PC."); return; }
        if (pairing) return;
        pairing = true;
        start.setText("Pairing…");
        byte[] id = phoneId();
        new Thread(() -> {
            SavedPc made = null;
            String problem = "";
            try { made = Pairing.run(h, p, id, Build.MODEL); }
            catch (Pairing.Problem e) { problem = e.getMessage(); }
            SavedPc done = made;
            String why = problem;
            if (done != null) SavedPc.store(prefs, done, true);
            runOnUiThread(() -> {
                pairing = false;
                if (isFinishing() || isDestroyed()) return;
                start.setText("Start controller");
                if (done == null) { message.setText(why); return; }
                pin.setText("");
                choosePc(SavedPc.hex(done.id));
                refresh();
                openPc(done);
            });
        }).start();
    }

    /** Asks for each thing the phone mode needs, one at a time; the user taps Start again after each. */
    private void startPhone() {
        message.setText("");
        message.setTextColor(WARN);
        if (GameService.running) {
            stopService(new Intent(this, GameService.class));
            showRunning(false);
            return;
        }
        if (!Shizuku.pingBinder() || Shizuku.isPreV11()) {
            startActivity(new Intent(this, ShizukuGuideActivity.class));
            return;
        }
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            if (Shizuku.shouldShowRequestPermissionRationale()) message.setText("Open Shizuku and allow PadLink there.");
            else Shizuku.requestPermission(ASK_SHIZUKU);
            return;
        }
        if ((taps || prefs.getBoolean("overlay", true)) && !Settings.canDrawOverlays(this)) {
            message.setText("Allow PadLink to appear on top, then tap Start again.");
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
            return;
        }
        if (Build.VERSION.SDK_INT >= 33 && denied(Manifest.permission.POST_NOTIFICATIONS) && !askedNotify) {
            askedNotify = true;   // only for the Stop button in the notification, so carry on either way
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, ASK_NOTIFY);
            return;
        }
        startForegroundService(new Intent(this, GameService.class));
        showRunning(true);
    }

    private void showRunning(boolean on) {
        start.setText(on ? "Stop controller" : "Start controller");
        if (on) message.setText("On. Open your game now.");
        message.setTextColor(on ? Color.parseColor("#7BE0A0") : WARN);
    }

    private final Shizuku.OnRequestPermissionResultListener shizukuAnswer = (code, result) -> {
        if (code == ASK_SHIZUKU && result == PackageManager.PERMISSION_GRANTED) startPhone();
    };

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
            if (i > 0) open(new BluetoothLink(this, a, paired.get(i - 1), mouse(), layout == PadLayout.PLAYSTATION));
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
        if (code == ASK_NOTIFY) { startPhone(); return; }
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
            else open(new BluetoothLink(this, adapter(), null, mouse(), layout == PadLayout.PLAYSTATION));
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
