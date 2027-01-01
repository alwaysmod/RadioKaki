package com.radiokaki;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Hears how an update went, and when the device has started. Autoplay then begins without opening
 * the screen, unless starting on boot is switched off. After an update from inside the app, the
 * screen comes back and what was playing carries on.
 */
public class Installed extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) {
            Notice.removeUpdate(context);
            if (bySelf(context)) {
                // Android only allows this to an app that may display over others.
                context.startActivity(new Intent(context, MainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                resume(context);
            }
        } else if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            if (MainActivity.bootStation(context) >= 0) autoplay(context);
        } else {
            Updater.of(context).result(intent);
        }
    }

    /** Whether this app installed the update itself. */
    private static boolean bySelf(Context context) {
        return context.getPackageName().equals(context.getPackageManager()
                .getInstallerPackageName(context.getPackageName()));
    }

    /** Carries on with what was on before the update, and stays quiet if nothing was. */
    private static void resume(Context context) {
        String was = RadioService.wasPlaying(context);
        if (was == null) autoplay(context);  // Updated from a version that did not note it.
        else if (!was.isEmpty()) start(context, RadioService.ACTION_RESUME);
    }

    private static void autoplay(Context context) {
        if (MainActivity.autoplayStation(context) < 0) return;
        start(context, RadioService.ACTION_AUTOPLAY);
    }

    private static void start(Context context, String action) {
        context.startForegroundService(new Intent(context, RadioService.class).setAction(action));
    }
}
