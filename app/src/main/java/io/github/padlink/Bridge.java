package io.github.padlink;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothServerSocket;
import android.bluetooth.BluetoothSocket;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.util.UUID;

/**
 * Second Bluetooth channel, for the PC app. Windows only offers a plain Bluetooth gamepad to games as a
 * generic device; the PC app turns this stream into an Xbox controller instead. Only paired devices can connect.
 */
@SuppressLint("MissingPermission")
final class Bridge {
    static final UUID SERVICE = UUID.fromString("7d0c5f2e-3b1a-4c57-9a64-50414c4e4b01");

    interface Listener {
        void onBridge(boolean connected);
        void onRumble(int strength);
    }

    private final BluetoothAdapter adapter;
    private final boolean playStation;
    private final Listener listener;
    private final PadState state = new PadState();
    private volatile BluetoothServerSocket server;
    private volatile BluetoothSocket socket;
    private volatile boolean stopped;
    private String lastNote = "";

    Bridge(BluetoothAdapter a, boolean playStation, Listener l) { adapter = a; this.playStation = playStation; listener = l; }

    void start() { new Thread(this::accept, "bridge").start(); }

    void stop() {
        stopped = true;
        close(server);
        close(socket);
        synchronized (state) { state.notifyAll(); }
    }

    void update(PadState s) {
        synchronized (state) {
            if (state.sameController(s)) return;
            state.set(s);
            state.notifyAll();
        }
    }

    private void accept() {
        while (!stopped) {
            try (BluetoothServerSocket s = adapter.listenUsingRfcommWithServiceRecord("PadLink", SERVICE)) {
                server = s;
                Link.log("Waiting for the PC app");
                BluetoothSocket c = s.accept();
                close(s);   // one PC at a time
                socket = c;
                talk(c);
            } catch (IOException e) {
                if (!stopped) Link.log("PC app channel: " + e.getMessage());
            }
            if (stopped) return;
            try { Thread.sleep(1000); } catch (InterruptedException e) { return; }
        }
    }

    private void talk(BluetoothSocket c) throws IOException {
        Link.log("PC app connected");
        listener.onBridge(true);
        new Thread(() -> listen(c), "bridge-read").start();
        PadState now = new PadState();
        int seq = 0;
        try {
            OutputStream out = c.getOutputStream();
            while (!stopped) {
                synchronized (state) { now.set(state); }
                now.mx = now.my = now.wheel = now.pan = now.mouse = now.mods = 0;   // these go over the normal link
                now.keys = 0;
                byte[] p = Proto.input(now, 0, ++seq, playStation), framed = new byte[p.length + 1];
                framed[0] = (byte) p.length;
                System.arraycopy(p, 0, framed, 1, p.length);
                out.write(framed);
                synchronized (state) {
                    // Also repeats while nothing changes, so the PC knows the phone is still there.
                    if (state.sameController(now)) state.wait(100);
                }
            }
        } catch (InterruptedException e) {
            stopped = true;
        } finally {
            close(c);
            Link.log("PC app disconnected");
            listener.onBridge(false);
        }
    }

    private void listen(BluetoothSocket c) {
        try {
            DataInputStream in = new DataInputStream(c.getInputStream());
            while (true) {
                byte[] p = new byte[in.readUnsignedByte()];
                in.readFully(p);
                if (Proto.otherVersion(p, p.length)) note("The PC app is a different version. Download the newest one.");
                ByteBuffer b = Proto.read(p, p.length);
                if (b == null) continue;
                int type = b.get();
                if (type == Proto.RUMBLE && b.remaining() >= 2) listener.onRumble(Math.max(b.get() & 255, b.get() & 255));
                else if (type == Proto.ACK && b.remaining() >= 5) {
                    b.getInt();
                    if (b.get() == Proto.NO_DRIVER) note("The PC app couldn't create a controller");
                }
            }
        } catch (IOException closed) { close(c); }
    }

    /** The same answer arrives with every packet; one line is enough. */
    private void note(String text) {
        if (text.equals(lastNote)) return;
        lastNote = text;
        Link.log(text);
    }

    private static void close(java.io.Closeable c) {
        try { if (c != null) c.close(); } catch (IOException ignored) { }
    }
}
