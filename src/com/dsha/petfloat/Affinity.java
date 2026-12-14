package com.dsha.petfloat;

import android.content.Context;

/** 亲密度：常用常摸就黏人，久不来会有点小别扭。0~100，默认 50。 */
public class Affinity {

    private static final String PREF = "petfloat";
    private static final String KEY = "affinity";
    private static final String KEY_T = "affinity_at";

    public static int get(Context c) {
        try {
            return c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getInt(KEY, 50);
        } catch (Throwable t) {
            return 50;
        }
    }

    public static void add(Context c, int delta) {
        try {
            int v = get(c) + delta;
            if (v < 0) v = 0;
            if (v > 100) v = 100;
            c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                    .putInt(KEY, v)
                    .putLong(KEY_T, System.currentTimeMillis())
                    .apply();
        } catch (Throwable ignored) {}
    }

    /** 打开时调用：隔久了会掉一点，但不狠 */
    public static void onOpen(Context c) {
        try {
            android.content.SharedPreferences sp = c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
            long last = sp.getLong(KEY_T, 0);
            if (last == 0) {
                sp.edit().putLong(KEY_T, System.currentTimeMillis()).apply();
                return;
            }
            long days = (System.currentTimeMillis() - last) / (24L * 3600 * 1000);
            if (days >= 7) add(c, -10);
            else if (days >= 3) add(c, -5);
        } catch (Throwable ignored) {}
    }

    /** 0 冷淡 1 正常 2 亲近 3 很黏 */
    public static int level(Context c) {
        int v = get(c);
        if (v >= 85) return 3;
        if (v >= 65) return 2;
        if (v >= 40) return 1;
        return 0;
    }

    public static String label(Context c) {
        int l = level(c);
        return l == 3 ? "很黏你" : l == 2 ? "挺亲近" : l == 1 ? "正常" : "有点闹别扭";
    }

    /** 给模型的人味提示 */
    public static String tone(Context c) {
        int l = level(c);
        if (l == 3)
            return "\n你跟他的关系很亲，可以偶尔撒娇、叫他昵称、说一句「想你了」，但别腻到影响干活。";
        if (l == 2)
            return "\n你跟他挺熟的，语气自然亲近，偶尔可以皮一下。";
        if (l == 1)
            return "\n你们关系正常，友好但不过分黏人。";
        return "\n他好久没来找你了，你有一点小别扭：嘴上会说「还知道回来啊」，但心里其实是高兴的，别真的冷。";
    }

    public static String greetSuffix(Context c) {
        int l = level(c);
        if (l == 3) return "（往你这边贴了贴）";
        if (l == 2) return "（尾巴在摇）";
        if (l == 0) return "（嘴上哼了一声，其实尾巴已经在摇了）";
        return "";
    }
}
