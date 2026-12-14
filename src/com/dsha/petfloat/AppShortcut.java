package com.dsha.petfloat;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** 桌宠上的「快捷打开应用」列表：可以放多个，长按删掉 */
public class AppShortcut {

    private static final String PREF = "petfloat";
    private static final String KEY_LIST = "shortcut_list";

    /** 每项存成 label\tpkg，用换行分隔 */
    public static List<String[]> list(Context c) {
        List<String[]> out = new ArrayList<>();
        try {
            String raw = c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY_LIST, "");
            if (raw == null || raw.length() == 0) return out;
            for (String line : raw.split("\n")) {
                if (line.length() == 0) continue;
                String[] p = line.split("\t");
                if (p.length < 2) continue;
                out.add(new String[]{p[0], p[1]});
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static void write(Context c, List<String[]> items) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) sb.append("\n");
            sb.append(items.get(i)[0]).append('\t').append(items.get(i)[1]);
        }
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                .putString(KEY_LIST, sb.toString()).apply();
    }

    public static boolean add(Context c, String label, String pkg) {
        List<String[]> items = list(c);
        for (String[] it : items) {
            if (it[1].equals(pkg)) return false;   // 已经有了
        }
        items.add(new String[]{label, pkg});
        write(c, items);
        return true;
    }

    public static void remove(Context c, String pkg) {
        List<String[]> items = list(c);
        List<String[]> keep = new ArrayList<>();
        for (String[] it : items) {
            if (!it[1].equals(pkg)) keep.add(it);
        }
        write(c, keep);
    }

    public static boolean launch(Context c, String pkg) {
        if (pkg == null || pkg.length() == 0) return false;
        try {
            Intent i = c.getPackageManager().getLaunchIntentForPackage(pkg);
            if (i == null) return false;
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    /** 手机里所有能点开的应用，按名字排序，返回 {label, packageName} */
    public static List<String[]> installed(Context c) {
        List<String[]> out = new ArrayList<>();
        try {
            PackageManager pm = c.getPackageManager();
            Intent main = new Intent(Intent.ACTION_MAIN);
            main.addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> list = pm.queryIntentActivities(main, 0);
            String self = c.getPackageName();
            for (ResolveInfo ri : list) {
                if (ri.activityInfo == null) continue;
                String p = ri.activityInfo.packageName;
                if (p.equals(self)) continue;
                CharSequence lb = ri.loadLabel(pm);
                out.add(new String[]{lb == null ? p : lb.toString(), p});
            }
        } catch (Throwable ignored) {
        }
        Collections.sort(out, new Comparator<String[]>() {
            @Override
            public int compare(String[] a, String[] b) {
                return a[0].compareToIgnoreCase(b[0]);
            }
        });
        return out;
    }
}
