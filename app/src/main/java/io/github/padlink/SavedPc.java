package io.github.padlink;

import android.content.SharedPreferences;
import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** A PC this phone has paired with, and every address it was last known at. */
final class SavedPc {
    private static final int MOST = 6;

    final byte[] id, secret;
    final boolean guest;
    final String name;
    final List<String> addresses;

    SavedPc(byte[] id, byte[] secret, boolean guest, String name, List<String> addresses) {
        this.id = id; this.secret = secret; this.guest = guest; this.name = name; this.addresses = addresses;
    }

    /** Newest addresses first, so a PC is found at home and away. */
    SavedPc seen(boolean guest, String name, List<String> fresh) {
        Set<String> all = new LinkedHashSet<>(fresh);
        all.addAll(addresses);
        return new SavedPc(id, secret, guest, name, new ArrayList<>(all).subList(0, Math.min(MOST, all.size())));
    }

    boolean same(SavedPc o) { return format().equals(o.format()); }

    /** Reads the list the PC app sends: a count, four bytes each, then the PC's name in the rest. */
    static List<String> readAddresses(ByteBuffer b) {
        List<String> found = new ArrayList<>();
        for (int n = b.get(); n > 0; n--)
            found.add((b.get() & 255) + "." + (b.get() & 255) + "." + (b.get() & 255) + "." + (b.get() & 255));
        return found;
    }

    static String readText(ByteBuffer b) {
        byte[] t = new byte[b.remaining()];
        b.get(t);
        return new String(t, StandardCharsets.UTF_8);
    }

    String format() {
        try {
            return hex(id) + "|" + hex(secret) + "|" + (guest ? 1 : 0) + "|" + URLEncoder.encode(name, "UTF-8")
                    + "|" + String.join(",", addresses);
        } catch (UnsupportedEncodingException never) { throw new AssertionError(never); }
    }

    static List<SavedPc> parse(String text) {
        List<SavedPc> all = new ArrayList<>();
        for (String line : text.split("\n")) {
            try {
                String[] p = line.split("\\|", -1);
                all.add(new SavedPc(bytes(p[0]), bytes(p[1]), p[2].equals("1"), URLDecoder.decode(p[3], "UTF-8"),
                        new ArrayList<>(Arrays.asList(p[4].split(",")))));
            } catch (RuntimeException | UnsupportedEncodingException damaged) { /* skip that one */ }
        }
        return all;
    }

    static List<SavedPc> load(SharedPreferences prefs) { return parse(prefs.getString("pcs", "")); }

    static synchronized void store(SharedPreferences prefs, SavedPc pc, boolean keep) {
        List<SavedPc> all = load(prefs);
        int at = 0;
        while (at < all.size() && !Arrays.equals(all.get(at).id, pc.id)) at++;
        if (at < all.size()) all.remove(at);
        else at = all.size();
        if (keep) all.add(at, pc);
        StringBuilder s = new StringBuilder();
        for (SavedPc p : all) s.append(p.format()).append('\n');
        prefs.edit().putString("pcs", s.toString()).apply();
    }

    static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(String.format("%02x", x));
        return s.toString();
    }

    static byte[] bytes(String hex) {
        if (hex.isEmpty() || hex.length() % 2 != 0) throw new IllegalArgumentException();
        byte[] b = new byte[hex.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(hex.substring(2 * i, 2 * i + 2), 16);
        return b;
    }
}
