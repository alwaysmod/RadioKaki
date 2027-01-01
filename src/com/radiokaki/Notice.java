package com.radiokaki;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Icon;

/** The notification that announces an update, and its "Later" button. */
public class Notice extends BroadcastReceiver {
    private static final int UPDATE_ID = 2;  // 1 is playback.
    private static final String UPDATES = "releases";
    private static final String LATER = "com.radiokaki.LATER";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (LATER.equals(intent.getAction())) Updater.of(context).later();
    }

    /** Pops up once, with a sound, and stays in the shade. False if it may not be shown. */
    static boolean postUpdate(Context context, String version) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (!manager.areNotificationsEnabled()) return false;
        // High importance is what makes it pop up.
        NotificationChannel channel = new NotificationChannel(UPDATES, "Updates",
                NotificationManager.IMPORTANCE_HIGH);
        // A channel's sound is fixed once it is made, so the silent one has to go.
        manager.deleteNotificationChannel("updates");
        manager.createNotificationChannel(channel);
        Icon icon = Icon.createWithResource(context, R.drawable.ic_radio);
        manager.notify(UPDATE_ID, new Notification.Builder(context, UPDATES)
                .setSmallIcon(R.drawable.ic_radio)
                .setContentTitle("RadioKaki " + version + " is available")
                .setContentText("Tap to see the update.")
                .setContentIntent(app(context, 0, null))
                .addAction(new Notification.Action.Builder(icon, "Update",
                        app(context, 1, MainActivity.UPDATE)).build())
                .addAction(new Notification.Action.Builder(icon, "Later",
                        broadcast(context, LATER)).build())
                .setAutoCancel(true)
                .build());
        return true;
    }

    static void removeUpdate(Context context) {
        context.getSystemService(NotificationManager.class).cancel(UPDATE_ID);
    }

    /** Opens the app. */
    private static PendingIntent app(Context context, int request, String action) {
        return PendingIntent.getActivity(context, request,
                new Intent(context, MainActivity.class).setAction(action)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                                | Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static PendingIntent broadcast(Context context, String action) {
        return PendingIntent.getBroadcast(context, 0,
                new Intent(context, Notice.class).setAction(action),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
}
