package io.github.padlink;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Encrypted connection to a paired PC. Tries every address it knows, so it works at home and away. */
final class WifiLink extends Link {
    interface Saver { void save(SavedPc pc); }

    private static final int TICK_MS = 8, SILENT_MS = 1500;

    /** One accepted greeting: where the PC answered, and the keys for that link. */
    private static final class Peer {
        final InetAddress address; final Secure.Channel channel;
        Peer(InetAddress a, Secure.Channel c) { address = a; channel = c; }
    }

    private final byte[] phoneId;
    private final boolean playStation;
    private final Saver saver;
    private final PadState state = new PadState();
    private final long[] sentAt = new long[64];
    private volatile SavedPc pc;
    private volatile Peer peer;
    private volatile byte[] greeting;   // the open question we are waiting for
    private volatile boolean running, unknown;
    private volatile long lastReply;
    private volatile int refused;
    private volatile float ping = -1;
    private DatagramSocket socket;

    WifiLink(SavedPc pc, byte[] phoneId, boolean playStation, Saver saver) {
        this.pc = pc; this.phoneId = phoneId; this.playStation = playStation; this.saver = saver;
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
            socket.setBroadcast(true);
            new Thread(this::receive, "pad-receive").start();
            PadState last = new PadState(), now = new PadState();
            int seq = 0;
            long lastSend = 0, lastChange = 0, lastHello = 0, started = System.nanoTime();
            while (running) {
                synchronized (state) {
                    if (state.same(last)) state.wait(TICK_MS);
                    now.set(state);
                }
                long t = System.nanoTime();
                Peer to = peer;
                boolean silent = to == null || ms(t - lastReply) > SILENT_MS;
                if (silent && (lastHello == 0 || ms(t - lastHello) >= 400)) { greet(); lastHello = t; }
                boolean changed = !now.same(last);
                if (changed) lastChange = t;
                // Repeat for a moment after each change so one lost packet can't leave a button stuck.
                boolean due = changed || ms(t - lastChange) < 60 || ms(t - lastSend) >= 50;
                if (due) {
                    last.set(now);
                    lastSend = t;
                    if (to != null) {
                        sentAt[++seq & 63] = t;
                        transmit(to.channel.seal(inner(Proto.input(now, seq, playStation))), to.address);
                    }
                }
                showStatus(t, started);
            }
            Peer to = peer;
            if (to != null) transmit(to.channel.seal(inner(Proto.simple(Proto.BYE))), to.address);
        } catch (Exception e) {
            if (running) report(Status.ERROR, "Wi-Fi error: " + e.getMessage());
        } finally {
            running = false;
            if (socket != null) socket.close();
        }
    }

    /** Type and body, without the outer header that the encrypted packet has anyway. */
    private static byte[] inner(byte[] packet) { return Arrays.copyOfRange(packet, 3, packet.length); }

    private void transmit(byte[] data, InetAddress to) {
        try { socket.send(new DatagramPacket(data, data.length, to, Proto.PORT)); }
        catch (java.io.IOException offline) { /* the next one may get through */ }
    }

    /** Asks at every known address and on the local network. The first answer decides which way to use. */
    private void greet() throws java.security.GeneralSecurityException {
        byte[] nonce = greeting;
        if (nonce == null) greeting = nonce = Secure.random(16);
        byte[] tag = Arrays.copyOf(Secure.derive(nonce, pc.secret, "hello"), 16);
        byte[] hello = Proto.packet(Proto.HELLO, phoneId, nonce, tag);
        for (String a : pc.addresses) {
            try { transmit(hello, InetAddress.getByName(a)); }
            catch (java.net.UnknownHostException offline) { /* try the others */ }
        }
        try { transmit(hello, InetAddress.getByName("255.255.255.255")); }
        catch (java.net.UnknownHostException never) { }
    }

    /** body: status, our nonce, the PC's nonce, link id, then the encrypted part. */
    private void welcomed(byte[] body, InetAddress from) throws java.security.GeneralSecurityException {
        byte[] nonce = greeting;
        if (nonce == null || body.length < 17 || !Arrays.equals(nonce, Arrays.copyOfRange(body, 1, 17))) return;
        if (body[0] == Proto.UNKNOWN) { unknown = true; return; }
        if (body[0] != Proto.OK || body.length < 53) return;
        byte[] head = Arrays.copyOfRange(body, 1, 37), salt = Arrays.copyOf(head, 32), id = Arrays.copyOfRange(head, 32, 36);
        byte[] toPhone = Secure.derive(salt, pc.secret, "to phone");
        ByteBuffer b = ByteBuffer.wrap(Secure.open(toPhone, 0, Arrays.copyOfRange(body, 37, body.length), head));
        greeting = null;
        unknown = false;
        lastReply = System.nanoTime();
        peer = new Peer(from, new Secure.Channel(Secure.derive(salt, pc.secret, "to pc"), toPhone, id));
        log("PC answered at " + from.getHostAddress());
        boolean guest = b.get() == 1;
        List<String> addresses = new ArrayList<>(List.of(from.getHostAddress()));
        addresses.addAll(SavedPc.readAddresses(b));
        SavedPc now = pc.seen(guest, SavedPc.readText(b), addresses);
        if (!now.same(pc)) { pc = now; saver.save(now); }
    }

    private void showStatus(long now, long started) {
        boolean live = peer != null && ms(now - lastReply) < SILENT_MS;
        if (refused == Proto.FULL) report(Status.ERROR, "PC already has 4 controllers");
        else if (refused == Proto.NO_DRIVER) report(Status.ERROR, "PC can't create a controller");
        else if (refused == Proto.OTHER_VERSION) report(Status.ERROR, "Get the newest PadLink-PC.exe for your PC");
        else if (live && ping >= 0) report(Status.CONNECTED,
                "Wi-Fi  " + Math.max(1, Math.round(ping)) + " ms" + (pc.guest ? "  guest" : ""));
        else if (unknown) report(Status.ERROR, pc.guest ? "Guest access ended. Add the PC again with a new guest PIN."
                : "The PC forgot this phone. Add it again with the PIN.");
        else if (peer != null) report(Status.WAITING, "Reconnecting…");
        else if (ms(now - started) > 3000) {
            boolean away = false;
            for (String a : pc.addresses) away |= overTailscale(a);
            report(Status.ERROR, away ? "No reply. Is PadLink-PC open? Away from home, turn on Tailscale."
                    : "No reply. Is PadLink-PC open?");
        }
    }

    private void receive() {
        byte[] buf = new byte[512];
        while (running) {
            try {
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                socket.receive(p);
                if (Proto.otherVersion(buf, p.getLength()) && peer == null) refused = Proto.OTHER_VERSION;
                ByteBuffer b = Proto.read(buf, p.getLength());
                if (b == null) continue;
                int type = b.get();
                byte[] body = Arrays.copyOfRange(buf, 4, p.getLength());
                if (type == Proto.WELCOME) welcomed(body, p.getAddress());
                Peer from = peer;
                byte[] plain = type == Proto.DATA && from != null ? from.channel.open(body) : null;
                if (plain != null) message(ByteBuffer.wrap(plain).order(ByteOrder.LITTLE_ENDIAN));
            } catch (Exception e) {
                if (socket.isClosed()) return;
                // "Port unreachable" arrives here while the PC app is not running.
                try { Thread.sleep(50); } catch (InterruptedException stop) { return; }
            }
        }
    }

    private void message(ByteBuffer b) {
        int type = b.get();
        if (type == Proto.ACK && b.remaining() >= 5) {
            int seq = b.getInt();
            refused = b.get();
            long t = System.nanoTime();
            lastReply = t;
            if (refused != Proto.OK) return;
            float rtt = (t - sentAt[seq & 63]) / 1e6f;
            ping = ping < 0 ? rtt : ping * 0.95f + rtt * 0.05f;
        } else if (type == Proto.RUMBLE && b.remaining() >= 2) {
            rumble(Math.max(b.get() & 255, b.get() & 255));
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

    /** Looks for PCs on this network and at the typed address. Blocks for about a second. Returns address to name. */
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
                    if (b != null && b.get() == Proto.FOUND && b.remaining() >= 8)
                        found.put(p.getAddress().getHostAddress(),
                                new String(buf, 12, p.getLength() - 12, StandardCharsets.UTF_8));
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
