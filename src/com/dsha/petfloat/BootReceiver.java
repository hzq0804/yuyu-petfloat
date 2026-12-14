package com.dsha.petfloat;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

/** Brings the pet back after a reboot or an app update, when the user left it switched on. */
public class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        SharedPreferences prefs = context.getSharedPreferences(PetOverlayService.PREFS, Context.MODE_PRIVATE);
        if (!prefs.getBoolean(PetOverlayService.KEY_WANTED, false)) return;
        Intent service = new Intent(context, PetOverlayService.class);
        service.setAction(PetOverlayService.ACTION_SHOW);
        if (!startForegroundServiceCompat(context, service)) {
            try {
                context.startService(service);
            } catch (Throwable ignored) {
            }
        }
    }

    /** Android 8+ needs startForegroundService from the background; called by reflection because of minSdk. */
    static boolean startForegroundServiceCompat(Context context, Intent intent) {
        if (Build.VERSION.SDK_INT < 26) return false;
        try {
            Context.class.getMethod("startForegroundService", Intent.class).invoke(context, intent);
            return true;
        } catch (Throwable error) {
            return false;
        }
    }
}
