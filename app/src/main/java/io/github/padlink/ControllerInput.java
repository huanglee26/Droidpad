package io.github.padlink;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Reads a USB or Bluetooth controller that is connected to the phone. */
final class ControllerInput {
    interface Listener { void onController(PadState s); }

    private final SharedPreferences prefs;
    private final Listener listener;
    private final PadState state = new PadState();
    private final Set<Integer> keys = new HashSet<>();
    private final float[] axes = new float[ControllerMap.AXES], low = new float[ControllerMap.AXES];
    private final boolean[] has = new boolean[ControllerMap.AXES];
    private ControllerMap map = new ControllerMap();
    private int deviceId = -1;

    ControllerInput(Context c, Listener l) {
        prefs = c.getSharedPreferences("padlink", Context.MODE_PRIVATE);
        listener = l;
    }

    static boolean isController(InputDevice d) {
        if (d == null || d.isVirtual()) return false;
        int s = d.getSources();
        return (s & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
                || (s & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK;
    }

    static List<InputDevice> connected() {
        List<InputDevice> found = new ArrayList<>();
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice d = InputDevice.getDevice(id);
            if (isController(d)) found.add(d);
        }
        return found;
    }

    /** Same model, same button setup. */
    static String prefKey(InputDevice d) { return "map:" + d.getVendorId() + ":" + d.getProductId() + ":" + d.getName(); }

    /** The controller in use, for vibration. */
    InputDevice device() { return deviceId < 0 ? null : InputDevice.getDevice(deviceId); }

    private void use(InputDevice d) {
        if (d.getId() == deviceId) return;
        deviceId = d.getId();
        keys.clear();
        map = ControllerMap.parse(prefs.getString(prefKey(d), ""));
        for (int a = 0; a < ControllerMap.AXES; a++) {
            InputDevice.MotionRange r = d.getMotionRange(a);
            has[a] = r != null;
            low[a] = r == null ? 0 : r.getMin();
            axes[a] = 0;
        }
        // Until the first movement, triggers that rest at -1 must not read as half pressed.
        for (int a : new int[]{ControllerMap.Z, ControllerMap.RZ, ControllerMap.LTRIGGER, ControllerMap.RTRIGGER,
                ControllerMap.GAS, ControllerMap.BRAKE}) axes[a] = resting(a);
        for (ControllerMap.Source s : map.learned) if (s != null && s.axis >= 0) axes[s.axis] = s.rest;
        Link.log("Controller: " + d.getName() + (map.custom ? " (your button setup)" : ""));
    }

    private float resting(int a) {
        boolean stick = (a == ControllerMap.Z || a == ControllerMap.RZ)
                && !(has[ControllerMap.RX] && has[ControllerMap.RY] && !has[ControllerMap.LTRIGGER]
                && !has[ControllerMap.RTRIGGER] && !has[ControllerMap.GAS] && !has[ControllerMap.BRAKE]);
        return !stick && low[a] < -0.5f ? -1 : 0;
    }

    /** True when the event came from a controller, so the system must not treat it as Back or OK. */
    boolean key(KeyEvent e) {
        if (!isController(e.getDevice())) return false;
        int code = e.getKeyCode();
        if (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN) return false;
        use(e.getDevice());
        boolean changed = e.getAction() == KeyEvent.ACTION_DOWN ? keys.add(code)
                : e.getAction() == KeyEvent.ACTION_UP && keys.remove(code);
        if (changed) publish();
        return true;
    }

    boolean motion(MotionEvent e) {
        if ((e.getSource() & InputDevice.SOURCE_JOYSTICK) != InputDevice.SOURCE_JOYSTICK
                || e.getAction() != MotionEvent.ACTION_MOVE || e.getDevice() == null) return false;
        use(e.getDevice());
        for (int a = 0; a < ControllerMap.AXES; a++) if (has[a]) axes[a] = e.getAxisValue(a);
        publish();
        return true;
    }

    private void publish() {
        map.read(keys, axes, has, low, state);
        listener.onController(state);
    }

    /** Lets go of everything, for when the controller is unplugged or the app loses focus. */
    void reset() {
        deviceId = -1;
        keys.clear();
        state.clear();
        listener.onController(state);
    }

    boolean uses(int id) { return id == deviceId; }
}
