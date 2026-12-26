package io.github.padlink;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.json.JSONArray;
import org.json.JSONObject;

/** Finds newer builds in the project's GitHub releases and installs them. */
final class Updater {
    static final String REPO = "huanglee26/Droidpad";
    private static final String INSTALLED = "io.github.padlink.INSTALL_RESULT";
    private static final int MAX_SIZE = 100_000_000;

    static final class Release {
        final int build; final String url, sha256; final int size;
        Release(int build, String url, String sha256, int size) {
            this.build = build; this.url = url; this.sha256 = sha256; this.size = size;
        }
    }

    /** All calls arrive on the main thread. */
    interface Listener {
        void onFound(Release r);                      // null = already up to date
        void onProgress(String text);
        void onProblem(String text);
    }

    private final Activity activity;
    private final Listener listener;
    private boolean busy;

    Updater(Activity a, Listener l) { activity = a; listener = l; listen(); }

    /** Build number of this install; the workflow sets it from the GitHub run number. */
    static int build(Context c) {
        try { return (int) c.getPackageManager().getPackageInfo(c.getPackageName(), 0).getLongVersionCode(); }
        catch (PackageManager.NameNotFoundException e) { return 0; }
    }

    void check() {
        if (busy) return;
        busy = true;
        new Thread(() -> {
            try {
                Release r = parse(new String(read(open("https://api.github.com/repos/" + REPO
                        + "/releases/latest"), 2_000_000), StandardCharsets.UTF_8));
                boolean newer = r != null && r.build > build(activity);
                post(() -> listener.onFound(newer ? r : null));
            } catch (Exception e) {
                post(() -> listener.onProblem("Couldn't check for updates. Check your internet connection."));
            }
        }).start();
    }

    static Release parse(String json) throws org.json.JSONException {
        JSONObject o = new JSONObject(json);
        String tag = o.getString("tag_name");
        if (!tag.matches("build-\\d{1,8}")) return null;
        JSONArray assets = o.getJSONArray("assets");
        for (int i = 0; i < assets.length(); i++) {
            JSONObject a = assets.getJSONObject(i);
            String url = a.getString("browser_download_url");
            if (!a.getString("name").equals("PadLink.apk")
                    || !url.startsWith("https://github.com/" + REPO + "/releases/download/")) continue;
            String digest = a.optString("digest", "");
            return new Release(Integer.parseInt(tag.substring(6)), url,
                    digest.startsWith("sha256:") ? digest.substring(7) : "", a.getInt("size"));
        }
        return null;
    }

    void install(Release r) {
        if (busy) return;
        if (!activity.getPackageManager().canRequestPackageInstalls()) {
            listener.onProblem("Allow PadLink to install apps, then come back and tap Update again.");
            activity.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + activity.getPackageName())));
            return;
        }
        busy = true;
        listener.onProgress("Downloading…");
        new Thread(() -> {
            try {
                byte[] apk = read(open(r.url), MAX_SIZE);
                if (apk.length != r.size || !r.sha256.isEmpty() && !r.sha256.equalsIgnoreCase(sha256(apk)))
                    throw new IOException("incomplete download");
                activity.runOnUiThread(() -> listener.onProgress("Installing…"));
                commit(apk);
            } catch (Exception e) {
                Link.log("Update failed: " + e);
                post(() -> listener.onProblem("The update didn't finish. Try again."));
            }
        }).start();
    }

    private void commit(byte[] apk) throws IOException {
        PackageInstaller installer = activity.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams p =
                new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        p.setAppPackageName(activity.getPackageName());
        // Lets Android skip its own question once PadLink has installed itself before.
        if (Build.VERSION.SDK_INT >= 31)
            p.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        int id = installer.createSession(p);
        try (PackageInstaller.Session s = installer.openSession(id)) {
            try (OutputStream out = s.openWrite("PadLink.apk", 0, apk.length)) {
                out.write(apk);
                s.fsync(out);
            }
            int flags = PendingIntent.FLAG_UPDATE_CURRENT
                    | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            Intent done = new Intent(INSTALLED).setPackage(activity.getPackageName());
            s.commit(PendingIntent.getBroadcast(activity, id, done, flags).getIntentSender());
        }
    }

    private final BroadcastReceiver result = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            int status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            busy = false;
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent ask = i.getParcelableExtra(Intent.EXTRA_INTENT);
                if (ask != null) activity.startActivity(ask);
            } else if (status == PackageInstaller.STATUS_FAILURE_ABORTED) {
                listener.onProblem("Update cancelled.");
            } else if (status != PackageInstaller.STATUS_SUCCESS) {
                Link.log("Update refused: " + i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE));
                listener.onProblem("Android refused the update. Uninstall PadLink, then install the newest APK.");
            }
        }
    };

    private void listen() {
        IntentFilter f = new IntentFilter(INSTALLED);
        if (Build.VERSION.SDK_INT >= 33) activity.registerReceiver(result, f, Context.RECEIVER_NOT_EXPORTED);
        else activity.registerReceiver(result, f);
    }

    void close() { activity.unregisterReceiver(result); }

    private void post(Runnable r) {
        activity.runOnUiThread(() -> { busy = false; if (!activity.isDestroyed()) r.run(); });
    }

    private static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10_000);
        c.setReadTimeout(20_000);
        c.setRequestProperty("User-Agent", "PadLink");
        if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
        return c;
    }

    private static byte[] read(HttpURLConnection c, int limit) throws IOException {
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        try (InputStream in = c.getInputStream()) {
            byte[] part = new byte[16384];
            for (int n; (n = in.read(part)) > 0; ) {
                all.write(part, 0, n);
                if (all.size() > limit) throw new IOException("too large");
            }
        } finally { c.disconnect(); }
        return all.toByteArray();
    }

    private static String sha256(byte[] data) throws java.security.NoSuchAlgorithmException {
        StringBuilder s = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-256").digest(data)) s.append(String.format("%02x", b));
        return s.toString();
    }
}
