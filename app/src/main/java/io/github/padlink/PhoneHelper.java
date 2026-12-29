package io.github.padlink;

import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import java.io.File;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Runs as the shell user, started by Shizuku. Owns the virtual controller, or touches the screen, and reads the real ones. */
public class PhoneHelper extends Binder {
    static final int START = 1, STATE = 2, FINGERS = 3, DESTROY = 16777115;   // DESTROY is fixed by Shizuku
    static final int ADDED = 1, EVENTS = 2, REMOVED = 3;

    private volatile int pad = -1;
    private volatile TouchInjector touch;
    private volatile IBinder app;

    @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
        switch (code) {
            case START:
                IBinder caller = data.readStrongBinder();
                int result = start(caller, data.readInt() != 0);
                if (reply != null) reply.writeInt(result);
                return true;
            case STATE:
                int fd = pad;
                int[] s = new int[7];
                for (int i = 0; i < 7; i++) s[i] = data.readInt();
                if (fd >= 0) Native.writePad(fd, s[0], s[1], s[2], s[3], s[4], s[5], s[6]);
                return true;
            case FINGERS:
                TouchInjector t = touch;
                if (t != null) t.frame(data.createIntArray());
                return true;
            case DESTROY:
                quit();
                return true;
            default:
                return super.onTransact(code, data, reply, flags);
        }
    }

    /** Closing the files removes the virtual controller and gives real ones back. No finger may stay down either. */
    private void quit() {
        TouchInjector t = touch;
        if (t != null) t.cancel();
        System.exit(0);
    }

    private synchronized int start(IBinder caller, boolean taps) {
        if (pad >= 0 || touch != null) return -16;   // already in use
        try { caller.linkToDeath(this::quit, 0); }
        catch (RemoteException gone) { return -32; }
        app = caller;
        if (taps) {
            try { touch = new TouchInjector(); }
            catch (ReflectiveOperationException | RuntimeException e) {
                android.util.Log.w("PadLink", "no way to touch the screen", e);
                return -38;
            }
        } else {
            int fd = Native.openPad();
            if (fd < 0) return fd;
            pad = fd;
        }
        new Thread(this::scan, "scan").start();
        return 0;
    }

    /** Looks for controllers now and as they are plugged in. */
    private void scan() {
        Set<String> skip = new HashSet<>();
        Map<String, Integer> open = new HashMap<>();
        while (true) {
            String[] files = new File("/dev/input").list();
            List<String> now = files == null ? List.of() : Arrays.asList(files);
            skip.retainAll(now);
            for (String f : now) {
                synchronized (open) {
                    if (!f.startsWith("event") || skip.contains(f) || open.containsKey(f)) continue;
                    int[] info = new int[Native.INFO];
                    int fd = Native.openController("/dev/input/" + f, info);
                    if (fd < 0) { skip.add(f); continue; }
                    open.put(f, fd);
                    new Thread(() -> {
                        follow(fd, info);
                        synchronized (open) { Native.close(fd); open.remove(f); }
                    }, f).start();
                }
            }
            try { Thread.sleep(1500); } catch (InterruptedException e) { return; }
        }
    }

    private void follow(int fd, int[] info) {
        send(ADDED, p -> { p.writeInt(fd); p.writeString(Native.name(fd)); p.writeIntArray(info); });
        int[] events = new int[Native.EVENTS];
        int n;
        while ((n = Native.read(fd, events)) >= 0) {
            if (n == 0) continue;
            int[] some = Arrays.copyOf(events, n * 3);
            send(EVENTS, p -> { p.writeInt(fd); p.writeIntArray(some); });
        }
        send(REMOVED, p -> p.writeInt(fd));
    }

    private interface Fill { void in(Parcel p); }

    private void send(int code, Fill fill) {
        Parcel p = Parcel.obtain();
        try { fill.in(p); app.transact(code, p, null, IBinder.FLAG_ONEWAY); }
        catch (RemoteException gone) { quit(); }
        finally { p.recycle(); }
    }
}
