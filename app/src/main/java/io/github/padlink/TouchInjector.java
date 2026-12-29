package io.github.padlink;

import android.os.IBinder;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.MotionEvent;
import java.lang.reflect.Method;

/** Touches the screen as the shell user, the way "adb shell input" does. Only works in the Shizuku helper process. */
final class TouchInjector {
    private static final int ASYNC = 0;

    private final Object target;
    private final Method inject;
    private final Fingers fingers = new Fingers(this::event);
    private long downAt;

    /** Throws when this phone offers none of the known ways. */
    TouchInjector() throws ReflectiveOperationException {
        Object found = null;
        // The first is Android 14 and later, the second is older.
        for (String name : new String[]{"android.hardware.input.InputManagerGlobal", "android.hardware.input.InputManager"}) {
            try { found = Class.forName(name).getMethod("getInstance").invoke(null); }
            catch (ReflectiveOperationException next) { continue; }
            if (found != null) break;
        }
        if (found == null) {   // straight to the system service
            Object binder = Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, "input");
            found = Class.forName("android.hardware.input.IInputManager$Stub").getMethod("asInterface", IBinder.class).invoke(null, binder);
        }
        if (found == null) throw new ReflectiveOperationException("no input service");
        target = found;
        inject = found.getClass().getMethod("injectInputEvent", InputEvent.class, int.class);
        inject.setAccessible(true);
    }

    /** For tools/checks/emulator.sh: taps x y once, with a second finger joining in when given another x y. */
    public static void main(String[] at) throws Exception {
        TouchInjector t = new TouchInjector();
        int[] all = new int[at.length / 2 * 3];
        for (int i = 0; i < all.length; i += 3) { all[i] = i / 3; all[i + 1] = Integer.parseInt(at[i / 3 * 2]); all[i + 2] = Integer.parseInt(at[i / 3 * 2 + 1]); }
        t.frame(java.util.Arrays.copyOf(all, 3));
        Thread.sleep(60);
        if (all.length > 3) { t.frame(all); Thread.sleep(60); t.frame(java.util.Arrays.copyOf(all, 3)); Thread.sleep(60); }
        t.frame(new int[0]);
        Thread.sleep(200);
        System.out.println("tapped through " + t.target.getClass().getName());
    }

    synchronized void frame(int[] all) { fingers.frame(all); }
    synchronized void cancel() { fingers.cancel(); }

    private void event(int action, int at, int[] ids, float[] points) {
        long now = SystemClock.uptimeMillis();
        if (action == Fingers.DOWN) downAt = now;
        MotionEvent.PointerProperties[] who = new MotionEvent.PointerProperties[ids.length];
        MotionEvent.PointerCoords[] where = new MotionEvent.PointerCoords[ids.length];
        for (int i = 0; i < ids.length; i++) {
            who[i] = new MotionEvent.PointerProperties();
            who[i].id = ids[i]; who[i].toolType = MotionEvent.TOOL_TYPE_FINGER;
            where[i] = new MotionEvent.PointerCoords();
            where[i].x = points[2 * i]; where[i].y = points[2 * i + 1];
            where[i].pressure = 1; where[i].size = 1;
        }
        boolean one = action == Fingers.POINTER_DOWN || action == Fingers.POINTER_UP;
        MotionEvent e = MotionEvent.obtain(downAt, now, one ? action | at << MotionEvent.ACTION_POINTER_INDEX_SHIFT : action,
                ids.length, who, where, 0, 0, 1, 1, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0);
        try { inject.invoke(target, e, ASYNC); }
        catch (ReflectiveOperationException refused) { android.util.Log.w("PadLink", "touch refused", refused); }
        finally { e.recycle(); }
    }
}
