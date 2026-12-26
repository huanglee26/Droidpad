package io.github.padlink;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Sends the controller state to the PC helper over UDP. */
final class WifiLink extends Link {
    private static final int TICK_MS = 8;

    private final String host;
    private final int pin;
    private final boolean playStation;
    private final PadState state = new PadState();
    private final long[] sentAt = new long[64];
    private volatile boolean running;
    private volatile long lastReply;
    private volatile int refused;
    private volatile float ping = -1;
    private DatagramSocket socket;

    WifiLink(String host, int pin, boolean playStation) {
        this.host = host; this.pin = pin; this.playStation = playStation;
    }

    @Override void start() {
        running = true;
        new Thread(this::send, "pad-send").start();
    }

    @Override void stop() {
        synchronized (state) { state.clear(); running = false; state.notifyAll(); }
    }

    @Override void update(PadState s) {
        synchronized (state) { state.set(s); state.notifyAll(); }
    }

    private void send() {
        try {
            socket = new DatagramSocket();
            InetAddress address = InetAddress.getByName(host);
            new Thread(this::receive, "pad-receive").start();
            PadState last = new PadState(), now = new PadState();
            int seq = 0;
            long lastSend = 0, lastChange = 0, started = System.nanoTime();
            while (running) {
                synchronized (state) {
                    if (state.same(last)) state.wait(TICK_MS);
                    now.set(state);
                }
                long t = System.nanoTime();
                boolean changed = !now.same(last);
                if (changed) lastChange = t;
                // Repeat for a moment after each change so one lost packet can't leave a button stuck.
                boolean due = changed || ms(t - lastChange) < 60 || ms(t - lastSend) >= 50;
                if (due) {
                    byte[] p = Proto.input(now, pin, ++seq, playStation);
                    sentAt[seq & 63] = t;
                    try { socket.send(new DatagramPacket(p, p.length, address, Proto.PORT)); }
                    catch (java.io.IOException offline) { Thread.sleep(100); }
                    last.set(now);
                    lastSend = t;
                }
                showStatus(t, started);
            }
            byte[] bye = Proto.bye(pin);
            socket.send(new DatagramPacket(bye, bye.length, address, Proto.PORT));
        } catch (java.net.UnknownHostException e) {
            report(Status.ERROR, "Can't find that PC address");
        } catch (Exception e) {
            if (running) report(Status.ERROR, "Wi-Fi error: " + e.getMessage());
        } finally {
            running = false;
            if (socket != null) socket.close();
        }
    }

    private void showStatus(long now, long started) {
        if (refused == Proto.BAD_PIN) report(Status.ERROR, "Wrong PIN");
        else if (refused == Proto.FULL) report(Status.ERROR, "PC already has 4 controllers");
        else if (refused == Proto.NO_DRIVER) report(Status.ERROR, "PC can't create a controller");
        else if (refused == Proto.OTHER_VERSION) report(Status.ERROR, "Get the newest PadLink-PC.exe for your PC");
        else if (lastReply != 0 && ms(now - lastReply) < 1500)
            report(Status.CONNECTED, "Wi-Fi  " + Math.max(1, Math.round(ping)) + " ms");
        else if (lastReply != 0) report(Status.WAITING, "Reconnecting…");
        else if (ms(now - started) > 3000) report(Status.ERROR, overTailscale(host)
                ? "No reply. Is Tailscale on, on both devices?" : "No reply from PC");
    }

    private void receive() {
        byte[] buf = new byte[64];
        while (running) {
            try {
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                socket.receive(p);
                ByteBuffer b = Proto.read(buf, p.getLength());
                if (Proto.otherVersion(buf, p.getLength())) refused = Proto.OTHER_VERSION;
                if (b == null) continue;
                int type = b.get();
                if (type == Proto.ACK && b.remaining() >= 5) {
                    int seq = b.getInt();
                    refused = b.get();
                    long t = System.nanoTime();
                    if (refused == Proto.OK) {
                        float rtt = (t - sentAt[seq & 63]) / 1e6f;
                        ping = ping < 0 ? rtt : ping * 0.95f + rtt * 0.05f;
                        lastReply = t;
                    }
                } else if (type == Proto.RUMBLE && b.remaining() >= 2) {
                    rumble(Math.max(b.get() & 255, b.get() & 255));
                }
            } catch (Exception e) {
                if (socket.isClosed()) return;
                // "Port unreachable" arrives here while the PC helper is not running.
                try { Thread.sleep(50); } catch (InterruptedException stop) { return; }
            }
        }
    }

    /** Tailscale gives every device an address from 100.64 to 100.127, or a name ending in ts.net. */
    static boolean overTailscale(String host) {
        if (host.endsWith(".ts.net")) return true;
        String[] p = host.split("\\.");
        if (p.length != 4 || !p[0].equals("100")) return false;
        try { int second = Integer.parseInt(p[1]); return second >= 64 && second <= 127; }
        catch (NumberFormatException e) { return false; }
    }

    private static long ms(long nanos) { return nanos / 1_000_000; }

    /** Looks for PC helpers on this network and at the last used address, which may be far away. Blocks for about a second. Returns address to name. */
    static Map<String, String> find(String known) {
        Map<String, String> found = new LinkedHashMap<>();
        try (DatagramSocket s = new DatagramSocket()) {
            s.setBroadcast(true);
            s.setSoTimeout(150);
            byte[] ask = Proto.simple(Proto.FIND);
            byte[] buf = new byte[128];
            InetAddress last = null;
            try { if (!known.isEmpty()) last = InetAddress.getByName(known); }
            catch (java.net.UnknownHostException gone) { }
            for (int round = 0; round < 3; round++) {
                if (last != null) ask(s, ask, last);
                ask(s, ask, InetAddress.getByName("255.255.255.255"));
                for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                    if (!n.isUp() || n.isLoopback()) continue;
                    for (InterfaceAddress a : n.getInterfaceAddresses())
                        if (a.getBroadcast() != null) ask(s, ask, a.getBroadcast());
                }
                long end = System.nanoTime() + 350_000_000L;
                while (System.nanoTime() < end) {
                    DatagramPacket p = new DatagramPacket(buf, buf.length);
                    try { s.receive(p); } catch (SocketTimeoutException quiet) { continue; }
                    ByteBuffer b = Proto.read(buf, p.getLength());
                    if (b != null && b.get() == Proto.FOUND)
                        found.put(p.getAddress().getHostAddress(),
                                new String(buf, 4, p.getLength() - 4, StandardCharsets.UTF_8));
                }
            }
        } catch (Exception ignored) { }
        return found;
    }

    private static void ask(DatagramSocket s, byte[] data, InetAddress to) {
        try { s.send(new DatagramPacket(data, data.length, to, Proto.PORT)); }
        catch (java.io.IOException ignored) { }
    }
}
