package com.dsha.petfloat;

import android.content.Context;
import android.content.SharedPreferences;

/** 你和鱼鱼的称呼约定：称呼 + 关系，用来让鱼鱼怎么叫你 */
public class Bond {

    public static final String KEY_NAME = "bond_name";
    public static final String KEY_REL = "bond_rel";

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(PetOverlayService.PREFS, Context.MODE_PRIVATE);
    }

    public static String name(Context c) {
        String v = sp(c).getString(KEY_NAME, "");
        return v == null ? "" : v.trim();
    }

    public static String rel(Context c) {
        String v = sp(c).getString(KEY_REL, "");
        return v == null ? "" : v.trim();
    }

    public static void saveName(Context c, String v) {
        sp(c).edit().putString(KEY_NAME, v == null ? "" : v.trim()).apply();
    }

    public static void saveRel(Context c, String v) {
        sp(c).edit().putString(KEY_REL, v == null ? "" : v.trim()).apply();
    }

    /** 称呼 + 关系，比如「阿泽」+「男朋友」→ 阿泽男朋友 */
    public static String call(Context c) {
        return name(c) + rel(c);
    }

    /** 进人物界面时的问候语：没设置就「你回来啦。」，设置了就「称呼+关系，你回来啦。」 */
    public static String greeting(Context c) {
        String who = call(c);
        if (who.length() == 0) return "你回来啦。";
        return who + "，你回来啦。";
    }
}
