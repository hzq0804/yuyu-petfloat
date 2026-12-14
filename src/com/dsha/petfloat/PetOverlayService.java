package com.dsha.petfloat;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.IBinder;

/** Foreground carrier for the pet window, used when the accessibility carrier is not enabled. */
public class PetOverlayService extends Service {

    public static final String ACTION_SHOW = "com.dsha.petfloat.SHOW";
    public static final String ACTION_HIDE = "com.dsha.petfloat.HIDE";
    public static final String ACTION_REFRESH = "com.dsha.petfloat.REFRESH";

    public static final String PREFS = "pet";
    public static final String KEY_WANTED = "wanted";
    public static final String KEY_ECO = "eco";

    private static final int NOTIF_ID = 4207;
    private static final String CHANNEL_ID = "pet_awake";

    /** 进程内标记：浮窗服务是否还活着（Activity 回来时用它判断要不要补拉一次） */
    public static volatile boolean alive = false;

    public static boolean isAlive() { return alive; }

    private PetOverlayController controller;
    private BroadcastReceiver screenReceiver;

    @Override
    public void onCreate() {
        super.onCreate();
        alive = true;
        ensureChannel();
    }

    /** 8.0 起没有通道的通知不显示；这里建一个安静的常驻通道 */
    private void ensureChannel() {
        if (Build.VERSION.SDK_INT < 26) return;
        try {
            Object nm = getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            android.app.NotificationChannel ch = new android.app.NotificationChannel(
                    CHANNEL_ID, "鱼鱼在陪你", android.app.NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            ch.setSound(null, null);
            ch.setDescription("鱼鱼浮窗的常驻通知，划掉后台也不会掉");
            android.app.NotificationManager m = (android.app.NotificationManager) nm;
            m.createNotificationChannel(ch);
        } catch (Throwable ignored) { }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private SharedPreferences prefs() {
        return getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_SHOW : intent.getAction();
        SharedPreferences prefs = prefs();

        if (ACTION_HIDE.equals(action)) {
            prefs.edit().putBoolean(KEY_WANTED, false).apply();
            hidePet();
            LocalA11yService.hideIfOwned();
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }

        prefs.edit().putBoolean(KEY_WANTED, true).apply();
        startForeground(NOTIF_ID, buildNotification());
        registerScreenReceiver();

        if (LocalA11yService.ownsOverlay()) {
            if (ACTION_REFRESH.equals(action)) LocalA11yService.applyEco();
            else LocalA11yService.showIfOwned();
            hideLocalPet();     // 窗口归系统托管的那个服务，这里只留常驻通知
        } else {
            if (ACTION_REFRESH.equals(action)) hideLocalPet();
            showLocalPet();
        }
        return START_STICKY;
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        // 用户从最近任务里划掉 App，也要把鱼鱼留在桌面上
        if (prefs().getBoolean(KEY_WANTED, false)) {
            try {
                new android.os.Handler(getMainLooper()).postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            if (prefs().getBoolean(KEY_WANTED, false)) {
                                if (LocalA11yService.ownsOverlay()) LocalA11yService.showIfOwned();
                                else showLocalPet();
                            }
                        } catch (Throwable ignored) {}
                    }
                }, 600);
                Intent again = new Intent(this, PetOverlayService.class).setAction(ACTION_SHOW);
                startForegroundService(again);
            } catch (Throwable ignored) {}
        }
        super.onTaskRemoved(rootIntent);
    }

    private Notification buildNotification() {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent openPi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent stop = new Intent(this, PetOverlayService.class);
        stop.setAction(ACTION_HIDE);
        PendingIntent stopPi = PendingIntent.getService(this, 1, stop,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = new Notification.Builder(this)
                .setSmallIcon(android.R.drawable.stat_notify_chat)
                .setContentTitle("鱼鱼在陪你")
                .setContentText("点这里回到鱼鱼；不想看了点「收起」")
                .setContentIntent(openPi)
                .setOngoing(true)
                .setShowWhen(false)
                .setCategory(Notification.CATEGORY_SERVICE)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, "收起", stopPi);
        if (Build.VERSION.SDK_INT >= 26) builder.setChannelId(CHANNEL_ID);
        return builder.build();
    }

    private void registerScreenReceiver() {
        if (screenReceiver != null) return;
        screenReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                String action = intent == null ? null : intent.getAction();
                boolean off = Intent.ACTION_SCREEN_OFF.equals(action);
                if (!off && !Intent.ACTION_SCREEN_ON.equals(action)) return;
                if (controller != null) {
                    if (off) controller.pauseVideo();
                    else controller.resumeVideo();
                }
                PetOverlayController a11y = LocalA11yService.controller;
                if (a11y != null) {
                    if (off) a11y.pauseVideo();
                    else a11y.resumeVideo();
                }
            }
        };
        try {
            IntentFilter filter = new IntentFilter();
            filter.addAction(Intent.ACTION_SCREEN_OFF);
            filter.addAction(Intent.ACTION_SCREEN_ON);
            registerReceiver(screenReceiver, filter);
        } catch (Throwable ignored) {
            screenReceiver = null;
        }
    }

    private void unregisterScreenReceiver() {
        if (screenReceiver == null) return;
        try {
            unregisterReceiver(screenReceiver);
        } catch (Throwable ignored) {
        }
        screenReceiver = null;
    }

    private void showLocalPet() {
        if (controller == null) {
            int type = Build.VERSION.SDK_INT >= 26 ? 2038 : 2002;
            controller = new PetOverlayController(this, type);
        }
        controller.show(prefs().getBoolean(KEY_ECO, false));
    }

    private void hideLocalPet() {
        if (controller != null) controller.hide();
    }

    private void hidePet() {
        hideLocalPet();
    }

    @Override
    public void onDestroy() {
        alive = false;
        unregisterScreenReceiver();
        hideLocalPet();
        super.onDestroy();
    }
}
