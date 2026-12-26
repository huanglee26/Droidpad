package io.github.padlink;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHidDevice;
import android.bluetooth.BluetoothHidDeviceAppSdpSettings;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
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
    private boolean registered, stopped;
    private final boolean mouse;
    private final PadState state = new PadState(), mouseSent = new PadState(), padSent = new PadState();
    private final Runnable push = this::push;

    BluetoothLink(Context c, BluetoothAdapter adapter, BluetoothDevice target, boolean mouse) {
        this.mouse = mouse;
        context = c.getApplicationContext(); this.adapter = adapter; this.target = target;
    }

    @Override void start() {
        thread.start();
        handler = new Handler(thread.getLooper());
        boolean ok = adapter.getProfileProxy(context, new BluetoothProfile.ServiceListener() {
            @Override public void onServiceConnected(int profile, BluetoothProfile proxy) {
                handler.post(() -> {
                    hid = (BluetoothHidDevice) proxy;
                    if (stopped) release(); else register();
                });
            }
            @Override public void onServiceDisconnected(int profile) {
                handler.post(() -> {
                    hid = null; host = null; registered = false;
                    if (!stopped) report(Status.ERROR, "Bluetooth was turned off");
                });
            }
        }, BluetoothProfile.HID_DEVICE);
        if (!ok) report(Status.ERROR, "This phone can't act as a Bluetooth gamepad. Use Wi-Fi.");
        handler.postDelayed(() -> {
            if (!stopped && !registered)
                report(Status.ERROR, "Bluetooth gamepad mode didn't start. Try again, or use Wi-Fi.");
        }, 6000);
    }

    private void register() {
        BluetoothHidDeviceAppSdpSettings sdp = new BluetoothHidDeviceAppSdpSettings(
                "PadLink Gamepad", "Phone gamepad", "PadLink",
                BluetoothHidDevice.SUBCLASS2_GAMEPAD, HidReport.descriptor(mouse));
        if (!hid.registerApp(sdp, null, null, handler::post, callback))
            report(Status.ERROR, "Another app is using Bluetooth gamepad mode");
    }

    /** Android drops the gamepad role when the app leaves the screen, so take it back. */
    @Override void resume() {
        if (handler != null) handler.post(() -> { if (hid != null && !registered && !stopped) register(); });
    }

    private final BluetoothHidDevice.Callback callback = new BluetoothHidDevice.Callback() {
        @Override public void onAppStatusChanged(BluetoothDevice device, boolean isRegistered) {
            registered = isRegistered;
            if (stopped) return;
            if (!isRegistered) { host = null; report(Status.WAITING, "Bluetooth paused"); return; }
            BluetoothDevice to = target != null ? target : device != null ? device : lastHost;
            if (to != null) {
                report(Status.WAITING, "Connecting to " + label(to) + "…");
                hid.connect(to);
            } else report(Status.WAITING, "Ready: pair with this phone now");
        }

        @Override public void onConnectionStateChanged(BluetoothDevice device, int s) {
            if (stopped) return;
            if (s == BluetoothProfile.STATE_CONNECTED) {
                host = lastHost = device;
                mouseSent.set(copy());
                mouseSent.mouse = 0;
                report(Status.CONNECTED, "Bluetooth  " + label(device));
                sendFirst();
            } else if (s == BluetoothProfile.STATE_DISCONNECTED && (host == null || host.equals(device))) {
                boolean had = host != null;
                host = null;
                report(had ? Status.WAITING : Status.ERROR,
                        had ? "Disconnected" : "Couldn't connect to " + label(device));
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
        if (handler != null) { handler.removeCallbacks(push); handler.post(push); }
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
        handler.post(() -> { stopped = true; if (hid != null) release(); });
        handler.postDelayed(thread::quitSafely, 1500);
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
        hid = null; host = null; registered = false;
    }
}
