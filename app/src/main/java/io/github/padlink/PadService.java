package io.github.padlink;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

/**
 * Keeps the Bluetooth gamepad role while a pairing pop-up or Settings covers the app.
 * Without it, Android takes the role away the moment the app isn't in front.
 */
public class PadService extends Service {
    @Override public void onCreate() {
        super.onCreate();
        NotificationManager m = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        m.createNotificationChannel(new NotificationChannel("pad", "Controller", NotificationManager.IMPORTANCE_LOW));
        Notification n = new Notification.Builder(this, "pad")
                .setSmallIcon(R.drawable.ic_pad)
                .setContentTitle("PadLink controller is on")
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        else startForeground(1, n);
    }

    @Override public int onStartCommand(Intent intent, int flags, int id) { return START_NOT_STICKY; }

    @Override public void onTaskRemoved(Intent intent) {
        Link.replace(null);
        stopSelf();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
