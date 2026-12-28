package com.radiokaki;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Hears how an update went, and clears its notification once this app has been replaced. */
public class Installed extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) {
            Notice.removeUpdate(context);
        } else {
            Updater.of(context).result(intent);
        }
    }
}
