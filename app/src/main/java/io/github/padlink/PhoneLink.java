package io.github.padlink;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import rikka.shizuku.Shizuku;

/** Feeds a virtual Xbox 360 controller on this phone, through the helper that Shizuku starts. */
final class PhoneLink extends Link {
    /** Real controllers, read by the helper. Calls arrive on a background thread. */
    interface Controllers {
        void added(int id, String name, int[] info);
        void events(int id, int[] events);
        void removed(int id);
    }

    private final Context context;
    private final Controllers controllers;
    private final Shizuku.UserServiceArgs args;
    private volatile IBinder helper;
    private boolean stopped;

    PhoneLink(Context c, Controllers controllers) {
        context = c.getApplicationContext();
        this.controllers = controllers;
        args = new Shizuku.UserServiceArgs(new ComponentName(context.getPackageName(), PhoneHelper.class.getName()))
                .daemon(false).processNameSuffix("pad").debuggable(false).version(Updater.build(context));
    }

    private final Binder callback = new Binder() {
        @Override protected boolean onTransact(int code, Parcel d, Parcel reply, int flags) throws RemoteException {
            switch (code) {
                case PhoneHelper.ADDED: controllers.added(d.readInt(), d.readString(), d.createIntArray()); return true;
                case PhoneHelper.EVENTS: controllers.events(d.readInt(), d.createIntArray()); return true;
                case PhoneHelper.REMOVED: controllers.removed(d.readInt()); return true;
                default: return super.onTransact(code, d, reply, flags);
            }
        }
    };

    private final ServiceConnection connection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            if (stopped) return;
            Parcel data = Parcel.obtain(), reply = Parcel.obtain();
            try {
                data.writeStrongBinder(callback);
                binder.transact(PhoneHelper.START, data, reply, 0);
                int result = reply.readInt();
                log("Virtual controller: " + (result == 0 ? "created" : "error " + result));
                if (result != 0) { report(Status.ERROR, "This phone doesn't allow virtual controllers (" + result + ")"); return; }
                helper = binder;
                report(Status.CONNECTED, "Xbox controller is on");
            } catch (RemoteException e) {
                report(Status.ERROR, "The Shizuku helper stopped. Try again.");
            } finally { data.recycle(); reply.recycle(); }
        }

        @Override public void onServiceDisconnected(ComponentName name) {
            helper = null;
            if (!stopped) report(Status.ERROR, "Shizuku stopped. Start it again, then start PadLink.");
        }
    };

    @Override void start() {
        try {
            Shizuku.bindUserService(args, connection);
            log("Asked Shizuku for the helper");
        } catch (RuntimeException e) {
            log("Shizuku error: " + e);
            report(Status.ERROR, "Shizuku isn't ready. Open Shizuku and start it.");
        }
    }

    @Override void stop() {
        stopped = true;
        helper = null;
        try { Shizuku.unbindUserService(args, connection, true); } catch (RuntimeException alreadyGone) { }
        context.stopService(new Intent(context, GameService.class));
    }

    @Override void update(PadState s) {
        IBinder to = helper;
        if (to == null) return;
        Parcel p = Parcel.obtain();
        try {
            for (int v : new int[]{s.buttons, s.lt, s.rt, s.lx, s.ly, s.rx, s.ry}) p.writeInt(v);
            to.transact(PhoneHelper.STATE, p, null, IBinder.FLAG_ONEWAY);
        } catch (RemoteException gone) { helper = null; }
        finally { p.recycle(); }
    }
}
