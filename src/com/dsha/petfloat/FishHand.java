package com.dsha.petfloat;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;

/**
 * 与独立小应用「鱼鱼的手」通信的桥。
 *
 * 无障碍服务放在另一个安装包里，那个包基本不更新，所以开关一次之后，鱼鱼本体怎么升级都
 * 不会把无障碍开关弄丢（安卓 11 起，App 一被覆盖安装系统就会把它的无障碍重置掉）。
 * 两边靠一个只有同一签名的应用才能调用的 ContentProvider 做同步通信。
 */
public class FishHand {

    public static final String PKG = "com.dsha.fishhand";
    public static final String AUTH = "content://com.dsha.fishhand.provider";
    public static final String SERVICE = PKG + "/com.dsha.fishhand.HandService";

    private static long lastCheck = 0;
    private static boolean installedCache = false;

    /** 小应用装没装（结果缓存 5 秒，避免每条消息都去查一遍） */
    static boolean installed(Context c) {
        long now = System.currentTimeMillis();
        if (now - lastCheck < 5000) return installedCache;
        lastCheck = now;
        try {
            c.getPackageManager().getPackageInfo(PKG, 0);
            installedCache = true;
        } catch (Throwable t) {
            installedCache = false;
        }
        return installedCache;
    }

    static Bundle ask(Context c, String method, String arg, Bundle extra) {
        if (!installed(c)) return null;
        try {
            return c.getContentResolver().call(Uri.parse(AUTH), method, arg, extra);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 有没有可用的动手能力：先看内置（大众版），再看小应用（分包装） */
    static boolean ready(Context c) {
        if (LocalA11yService.ready()) return true;
        Bundle b = ask(c, "ready", null, null);
        return b != null && b.getBoolean("ok", false);
    }

    /** 这个包是不是「内置无障碍」的大众版（看清单里有没有登记那个服务） */
    static boolean localDeclared(Context c) {
        try {
            c.getPackageManager().getServiceInfo(
                    new android.content.ComponentName(c, "com.dsha.petfloat.LocalA11yService"), 0);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 系统里到底登记了哪一种（给主界面状态判断用） */
    static boolean anyEnabled(Context c) {
        if (LocalA11yService.ready()) return true;
        try {
            String enabled = android.provider.Settings.Secure.getString(c.getContentResolver(),
                    android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (enabled == null) return false;
            return enabled.contains(c.getPackageName() + "/com.dsha.petfloat.LocalA11yService")
                    || enabled.contains(SERVICE);
        } catch (Throwable t) {
            return false;
        }
    }

    static String readScreen(Context c) {
        if (LocalA11yService.ready()) return LocalA11yService.readScreen();
        Bundle b = ask(c, "read", null, null);
        return b == null ? null : b.getString("text");
    }

    static boolean tapText(Context c, String text) {
        if (LocalA11yService.ready()) return LocalA11yService.tapText(text);
        Bundle b = ask(c, "tapText", text, null);
        return b != null && b.getBoolean("ok", false);
    }

    static boolean tapXY(Context c, int x, int y) {
        if (LocalA11yService.ready()) return LocalA11yService.tapXY(x, y);
        Bundle ex = new Bundle();
        ex.putInt("x", x);
        ex.putInt("y", y);
        Bundle b = ask(c, "tapXY", null, ex);
        return b != null && b.getBoolean("ok", false);
    }

    static boolean typeText(Context c, String text) {
        if (LocalA11yService.ready()) return LocalA11yService.typeText(text);
        Bundle b = ask(c, "type", text, null);
        return b != null && b.getBoolean("ok", false);
    }

    /** 打开「鱼鱼的手」，里面有一个引导按钮 */
    static void open(Context c) {
        try {
            Intent i = c.getPackageManager().getLaunchIntentForPackage(PKG);
            if (i == null) {
                // 图标被自动收起来时没有启动入口，直接点名 Activity
                i = new Intent();
                i.setClassName(PKG, "com.dsha.fishhand.HandActivity");
            }
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
        } catch (Throwable ignored) {
        }
    }
}
