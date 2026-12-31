package com.radiokaki;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Hears how an update went, and when the device has started. Autoplay then begins without opening
 * the screen, unless starting on boot is switched off; after an update from inside the app, the
 * screen comes back too.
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
                autoplay(context);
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

    private static void autoplay(Context context) {
        if (MainActivity.autoplayStation(context) < 0) return;
        context.startForegroundService(new Intent(context, RadioService.class)
                .setAction(RadioService.ACTION_AUTOPLAY));
    }
}
