package io.github.padlink;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHidDevice;
import android.bluetooth.BluetoothHidDeviceAppSdpSettings;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;

/** Makes the phone appear as a standard Bluetooth gamepad. No software needed on the other side. */
@SuppressLint("MissingPermission") // MainActivity asks before creating this link
final class BluetoothLink extends Link {
    private final Context context;
    private final BluetoothAdapter adapter;
    private final BluetoothDevice target;   // null = wait for a new device to pair
    private final HandlerThread thread = new HandlerThread("pad-bluetooth");
    private Handler handler;
    private BluetoothHidDevice hid;
    private BluetoothDevice host, lastHost;
    private BluetoothDevice connecting;
    private boolean registered, registering;
    private volatile boolean stopped;
    private int triesLeft;
    private final boolean mouse;
    private final Bridge bridge;
    private boolean bridged;   // the PC app is receiving the controller, so the plain gamepad rests
    private final PadState state = new PadState(), mouseSent = new PadState(), padSent = new PadState();
    private final Runnable push = this::push;

    BluetoothLink(Context c, BluetoothAdapter adapter, BluetoothDevice target, boolean mouse, boolean playStation) {
        this.mouse = mouse;
        bridge = new Bridge(adapter, playStation, new Bridge.Listener() {
            @Override public void onBridge(boolean on) { handler.post(() -> { bridged = on; showConnected(); sendFirst(); }); }
            @Override public void onRumble(int strength) { rumble(strength); }
        });
        context = c.getApplicationContext(); this.adapter = adapter; this.target = target;
    }

    @Override void start() {
        thread.start();
        handler = new Handler(thread.getLooper());
        log("Starting on " + Build.MODEL + ", Android " + Build.VERSION.RELEASE
                + ", " + (target == null ? "pairing a new device" : "device: " + label(target)));
        try { context.startForegroundService(new Intent(context, PadService.class)); }
        catch (RuntimeException e) { log("Background service refused: " + e); }
        context.registerReceiver(bonding, new IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED), null, handler);
        bridge.start();
        boolean ok = adapter.getProfileProxy(context, new BluetoothProfile.ServiceListener() {
            @Override public void onServiceConnected(int profile, BluetoothProfile proxy) {
                handler.post(() -> {
                    log("Bluetooth gamepad service found");
                    hid = (BluetoothHidDevice) proxy;
                    if (stopped) release(); else register(8);
                });
            }
            @Override public void onServiceDisconnected(int profile) {
                handler.post(() -> {
                    hid = null; host = null; registered = registering = false;
                    if (!stopped) report(Status.ERROR, "Bluetooth was turned off");
                });
            }
        }, BluetoothProfile.HID_DEVICE);
        if (!ok) report(Status.ERROR, "This phone can't act as a Bluetooth gamepad. Use Wi-Fi.");
        handler.postDelayed(() -> {
            if (!stopped && hid == null) report(Status.ERROR, "This phone can't act as a Bluetooth gamepad. Use Wi-Fi.");
        }, 8000);
    }

    private void register(int tries) {
        if (stopped || hid == null || registered || registering) return;
        BluetoothHidDeviceAppSdpSettings sdp = new BluetoothHidDeviceAppSdpSettings(
                "PadLink Gamepad", "Phone gamepad", "PadLink",
                BluetoothHidDevice.SUBCLASS2_GAMEPAD, HidReport.descriptor(mouse));
        registering = hid.registerApp(sdp, null, null, handler::post, callback);
        log("Ask for gamepad role: " + (registering ? "accepted" : "refused"));
        // Refused while the last session is still closing, or while another app holds the role.
        if (registering) return;
        if (tries > 0) handler.postDelayed(() -> register(tries - 1), 700);
        else report(Status.ERROR, "Another app is using Bluetooth gamepad mode");
    }

    @Override void resume() {
        if (handler != null) handler.post(() -> {
            if (!registered) register(3);
            else if (host == null && lastHost != null) connect(lastHost, 2);
        });
    }

    /** Pairing alone doesn't open the gamepad link on every computer, so the phone asks for it too. */
    private final BroadcastReceiver bonding = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            BluetoothDevice device = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
            int bond = i.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, 0);
            if (stopped || device == null) return;
            log("Pairing with " + label(device) + ": " + (bond == BluetoothDevice.BOND_BONDED ? "done"
                    : bond == BluetoothDevice.BOND_BONDING ? "in progress" : "not paired"));
            if (bond != BluetoothDevice.BOND_BONDED || host != null) return;
            report(Status.WAITING, "Paired. Connecting…");
            handler.postDelayed(() -> connect(device, 3), 2500);
        }
    };

    private void connect(BluetoothDevice device, int tries) {
        if (stopped || hid == null || !registered || host != null) return;
        connecting = device;
        triesLeft = tries;
        boolean sent = hid.connect(device);
        log("Ask " + label(device) + " to connect: " + (sent ? "sent" : "refused"));
        report(Status.WAITING, "Connecting to " + label(device) + "…");
        if (!sent) failed(device);
    }

    private void failed(BluetoothDevice device) {
        if (triesLeft > 0) {
            int left = triesLeft - 1;
            handler.postDelayed(() -> connect(device, left), 2000);
        } else {
            connecting = null;
            report(Status.ERROR, "Couldn't connect. Unpair on both devices, then pair again.");
        }
    }

    private final BluetoothHidDevice.Callback callback = new BluetoothHidDevice.Callback() {
        @Override public void onAppStatusChanged(BluetoothDevice device, boolean isRegistered) {
            log("Gamepad role: " + (isRegistered ? "on" : "off"));
            registered = isRegistered;
            registering = false;
            if (stopped) return;
            if (!isRegistered) {
                host = null;
                report(Status.WAITING, "Bluetooth paused");
                handler.postDelayed(() -> register(3), 1000);
                return;
            }
            BluetoothDevice to = lastHost != null ? lastHost : target;
            if (to != null) connect(to, 3);
            else report(Status.WAITING, "Ready. Pair with this phone from the other device.");
        }

        @Override public void onConnectionStateChanged(BluetoothDevice device, int s) {
            log("Link to " + label(device) + ": " + (s == BluetoothProfile.STATE_CONNECTED ? "connected"
                    : s == BluetoothProfile.STATE_DISCONNECTED ? "closed" : "changing"));
            if (stopped) return;
            if (s == BluetoothProfile.STATE_CONNECTED) {
                host = lastHost = device;
                connecting = null;
                mouseSent.set(copy());
                mouseSent.mouse = 0;
                showConnected();
                sendFirst();
            } else if (s == BluetoothProfile.STATE_DISCONNECTED) {
                if (device.equals(host)) {
                    host = null;
                    report(Status.WAITING, "Disconnected");
                } else if (host == null && device.equals(connecting)) failed(device);
            }
        }

        @Override public void onGetReport(BluetoothDevice device, byte type, byte id, int size) {
            if (type == BluetoothHidDevice.REPORT_TYPE_INPUT && id == HidReport.MOUSE_ID)
                hid.replyReport(device, type, id, new byte[HidReport.MOUSE_SIZE]);
            else if (type == BluetoothHidDevice.REPORT_TYPE_INPUT && id == HidReport.KEYS_ID)
                hid.replyReport(device, type, id, HidReport.keys(copy()));
            else if (type == BluetoothHidDevice.REPORT_TYPE_INPUT)
                hid.replyReport(device, type, id, HidReport.pack(copy()));
            else hid.reportError(device, BluetoothHidDevice.ERROR_RSP_UNSUPPORTED_REQ);
        }

        @Override public void onSetReport(BluetoothDevice device, byte type, byte id, byte[] data) {
            hid.reportError(device, BluetoothHidDevice.ERROR_RSP_SUCCESS);
        }
    };

    @Override void update(PadState s) {
        synchronized (state) { state.set(s); }
        bridge.update(s);
        if (handler != null) { handler.removeCallbacks(push); handler.post(push); }
    }

    private void showConnected() {
        if (stopped) return;
        if (bridged) report(Status.CONNECTED, host == null ? "Xbox controller on PC" : "Xbox on " + label(host));
        else if (host != null) report(Status.CONNECTED, "Bluetooth  " + label(host));
    }

    private void sendFirst() {
        padSent.keys = -1;
        padSent.buttons = -1;   // differs from any real state, so the first report always goes out
        push();
    }

    private void push() {
        if (hid == null || host == null) return;
        // The radio queue can be full; retry so a button release is never lost.
        PadState now = copy();
        if (bridged) {
            // Games would otherwise see every press twice, from two controllers.
            now.buttons = now.lt = now.rt = now.lx = now.ly = now.rx = now.ry = 0;
        }
        boolean ok = now.sameController(padSent) || hid.sendReport(host, HidReport.ID, HidReport.pack(now));
        if (ok && mouse && !now.sameKeys(padSent)) ok = hid.sendReport(host, HidReport.KEYS_ID, HidReport.keys(now));
        if (ok) padSent.set(now);
        boolean more = false;
        if (ok && mouse) {
            PadState next = new PadState();
            next.set(mouseSent);
            byte[] report = HidReport.mouse(now, next);
            if (report != null) {
                ok = hid.sendReport(host, HidReport.MOUSE_ID, report);
                if (ok) mouseSent.set(next);
                more = true;   // a fast swipe can need several reports
            }
        }
        if (!ok || more) {
            handler.removeCallbacks(push);
            handler.postDelayed(push, ok ? 4 : 10);
        }
    }

    private PadState copy() {
        PadState c = new PadState();
        synchronized (state) { c.set(state); }
        return c;
    }

    private static String label(BluetoothDevice d) {
        String n = d.getName();
        return n == null ? d.getAddress() : n;
    }

    @Override void stop() {
        if (handler == null) return;
        handler.post(() -> {
            stopped = true;
            bridge.stop();
            try { context.unregisterReceiver(bonding); } catch (IllegalArgumentException alreadyGone) { }
            if (hid != null) release();
        });
        handler.postDelayed(() -> {
            if (!(Link.current instanceof BluetoothLink)) context.stopService(new Intent(context, PadService.class));
            thread.quitSafely();
        }, 1500);
    }

    private void release() {
        if (host != null) {
            hid.sendReport(host, HidReport.ID, HidReport.pack(new PadState()));
            if (mouse) {
                hid.sendReport(host, HidReport.MOUSE_ID, new byte[HidReport.MOUSE_SIZE]);
                hid.sendReport(host, HidReport.KEYS_ID, new byte[8]);
            }
            hid.disconnect(host);
        }
        hid.unregisterApp();
        adapter.closeProfileProxy(BluetoothProfile.HID_DEVICE, hid);
        hid = null; host = null; registered = registering = false;
        log("Stopped");
    }
}
