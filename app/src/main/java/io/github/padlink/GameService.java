package io.github.padlink;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.Toast;
import java.util.LinkedHashMap;
import java.util.Map;

/** Keeps the virtual controller running while a game on this phone is in front. */
public class GameService extends Service implements Link.Listener, PhoneLink.Controllers {
    private static final String TOGGLE = "toggle", STOP = "stop";
    static boolean running;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<Integer, RawPad> controllers = new LinkedHashMap<>();
    private final PadState merged = new PadState();
    private SharedPreferences prefs;
    private WindowManager windows;
    private PadView pad;
    private ImageView bubble;
    private View shown;
    private Motion motion;
    private PhoneLink link;
    private boolean touch, taps;   // taps: buttons touch the screen instead of being a controller
    private TapPlayer player;
    private TapEditView editor;
    private String text = "Starting…";

    @Override public void onCreate() {
        super.onCreate();
        running = true;
        prefs = getSharedPreferences("padlink", MODE_PRIVATE);
        windows = (WindowManager) getSystemService(WINDOW_SERVICE);
        NotificationManager m = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        m.createNotificationChannel(new NotificationChannel("pad", "Controller", NotificationManager.IMPORTANCE_LOW));
        taps = prefs.getBoolean("taps", false);
        touch = (taps || prefs.getBoolean("overlay", true)) && Settings.canDrawOverlays(this);
        if (Build.VERSION.SDK_INT >= 29)
            startForeground(2, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        else startForeground(2, notification());

        // The view also combines real buttons, gyro and touch, so it exists even when it isn't shown.
        pad = new PadView(this, prefs.getInt("layout", 0), prefs.getInt("game", 0), prefs.getBoolean("analog", false),
                prefs.getBoolean("haptics", true), false, false, s -> { if (!taps) link.update(s); else if (shown != editor) player.update(s); });
        player = new TapPlayer(all -> link.fingers(all));
        editor = new TapEditView(this, prefs, () -> showControls(false));
        useScreen();
        player.setMap(TapEditView.load(prefs));
        pad.setOverlay(() -> showControls(false));
        pad.setStore(new LayoutStore(prefs));
        pad.setOnGame(() -> motion.setGame(prefs.getInt("game", 0)));
        bubble = new ImageView(this);
        bubble.setImageResource(R.drawable.ic_pad);
        bubble.setContentDescription(taps ? "Place controls" : "Show controls");
        bubble.setAlpha(0.7f);
        bubble.setOnClickListener(v -> showControls(true));
        motion = new Motion(this, pad, false);
        link = new PhoneLink(this, this, taps);
        Link.replace(link);
        link.setListener(this);
        motion.start();
        if (touch) showControls(!taps && ControllerInput.connected().isEmpty());
    }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        String what = i == null ? null : i.getAction();
        if (STOP.equals(what)) stopSelf();
        else if (TOGGLE.equals(what) && touch) showControls(shown == bubble || shown == null);
        return START_NOT_STICKY;
    }

    @Override public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        useScreen();   // the phone was turned
    }

    private void useScreen() {
        Point size = new Point();
        windows.getDefaultDisplay().getRealSize(size);
        player.setScreen(size.x, size.y);
        editor.setScreen(size.x, size.y);
    }

    /** Full controls, or only the small button that brings them back. */
    private void showControls(boolean full) {
        View next = !full ? bubble : taps ? editor : pad;
        if (shown == next) return;
        hide();
        if (full && taps) { useScreen(); player.release(); editor.open(merged); }
        else if (full) pad.reload();   // controls may have been moved in the app meanwhile
        int size = Math.round(56 * getResources().getDisplayMetrics().density);
        int fill = WindowManager.LayoutParams.MATCH_PARENT;
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(full ? fill : size, full ? fill : size,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                // Not focusable, so controller buttons still reach the game.
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | (full ? 0 : WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL),
                PixelFormat.TRANSLUCENT);
        if (full && taps) p.layoutInDisplayCutoutMode = Build.VERSION.SDK_INT >= 30
                ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        p.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        try { windows.addView(next, p); shown = next; }
        catch (RuntimeException e) { Link.log("Can't draw over games: " + e); }
    }

    private void hide() {
        if (shown == null) return;
        pad.releaseAll();
        windows.removeView(shown);
        if (shown == editor) player.setMap(TapEditView.load(prefs));
        shown = null;
    }

    private Notification notification() {
        Notification.Builder b = new Notification.Builder(this, "pad")
                .setSmallIcon(R.drawable.ic_pad)
                .setContentTitle("PadLink on this phone")
                .setContentText(text)
                .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                        PendingIntent.FLAG_IMMUTABLE))
                .setOngoing(true);
        if (touch) b.addAction(action(taps ? "Place controls" : "Show or hide controls", TOGGLE, 1));
        return b.addAction(action("Stop", STOP, 2)).build();
    }

    private Notification.Action action(String label, String what, int id) {
        PendingIntent i = PendingIntent.getService(this, id, new Intent(this, GameService.class).setAction(what),
                PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Action.Builder(null, label, i).build();
    }

    @Override public void onStatus(Link.Status status, String t) {
        text = t;
        ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).notify(2, notification());
        if (status != Link.Status.WAITING) Toast.makeText(this, t, Toast.LENGTH_LONG).show();
        if (status == Link.Status.ERROR) stopSelf();
    }

    @Override public void onRumble(int strength) { }

    // ---- real controllers ----

    @Override public void added(int id, String name, int[] info) {
        main.post(() -> {
            if (!running) return;
            controllers.put(id, new RawPad(info, prefs.getString(RawPad.prefKey(info, name), "")));
            Link.log("Controller: " + name);
            Toast.makeText(this, "Using " + name, Toast.LENGTH_SHORT).show();
        });
    }

    @Override public void events(int id, int[] events) {
        main.post(() -> {
            RawPad p = controllers.get(id);
            if (p == null) return;
            p.events(events);
            p.read(merged);
            // While placing controls, the controller only picks what to place.
            if (shown == editor) editor.controller(merged);
            else pad.setController(merged);
        });
    }

    @Override public void removed(int id) {
        main.post(() -> {
            controllers.remove(id);
            pad.setController(new PadState());
        });
    }

    @Override public void onDestroy() {
        super.onDestroy();
        running = false;
        motion.stop();
        hide();
        player.release();
        link.setListener(null);
        if (Link.current == link) Link.replace(null);
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
