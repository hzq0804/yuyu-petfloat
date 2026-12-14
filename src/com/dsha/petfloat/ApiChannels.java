package com.dsha.petfloat;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 5.117：多通道 API 配置。每条都是「名字 + 接口地址 + 模型 + Key」，
 * 5.143：通道只影响“鱼鱼聊天走哪条”，不再写生图那套键。
 */
public class ApiChannels {

    private static final String PREFS = "petfloat";
    private static final String KEY_LIST = "wb_apis";
    private static final String KEY_CUR = "wb_api_cur";

    /** 预置的几条，第一次进来就有，不用自己敲地址 */
    public static final String[][] PRESETS = {
            {"DeepSeek", "https://api.deepseek.com/v1", "deepseek-chat"},
            {"火山方舟（豆包）", "https://ark.cn-beijing.volces.com/api/v3", ""},
            {"Kimi（月之暗面）", "https://api.moonshot.cn/v1", "moonshot-v1-8k"},
            {"通义千问", "https://dashscope.aliyuncs.com/compatible-mode/v1", "qwen-plus"},
            {"OpenAI", "https://api.openai.com/v1", "gpt-4o-mini"},
            {"自定义（OpenAI 兼容）", "", ""}
    };

    public static class Item {
        public String name = "";
        public String base = "";
        public String model = "";
        public String key = "";
        public String via = "";   // engine=从引擎同步来的；self=自己加的
        /** 来源：engine=引擎里有的；self=自己加的；空=旧预置 */
        public String src = "";
    }

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static java.util.ArrayList<Item> all(Context c) {
        java.util.ArrayList<Item> out = new java.util.ArrayList<Item>();
        String raw = sp(c).getString(KEY_LIST, "");
        // 5.130：完全用户自建，不铺任何预置
        if (raw == null || raw.length() < 2) return out;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                Item it = new Item();
                it.name = o.optString("n", "");
                it.base = o.optString("b", "");
                it.model = o.optString("m", "");
                it.key = o.optString("k", "");
                it.src = o.optString("s", "");
                if (it.via.length() == 0 && it.src.length() > 0) it.via = it.src;
                // 旧版预置（没有 via/src）一律清掉
                if (it.name.length() > 0 && it.via.length() > 0) out.add(it);
            }
        } catch (Throwable ignored) {}
        return out;
    }

    public static void save(Context c, java.util.ArrayList<Item> list) {
        try {
            JSONArray arr = new JSONArray();
            for (Item it : list) {
                JSONObject o = new JSONObject();
                o.put("n", it.name);
                o.put("b", it.base);
                o.put("m", it.model);
                o.put("k", it.key);
                o.put("v", it.via);
                o.put("s", it.src);
                arr.put(o);
            }
            sp(c).edit().putString(KEY_LIST, arr.toString()).apply();
        } catch (Throwable ignored) {}
    }

    public static String current(Context c) {
        return sp(c).getString(KEY_CUR, "");
    }

    public static Item find(Context c, String name) {
        for (Item it : all(c)) if (it.name.equals(name)) return it;
        return null;
    }

    /** 5.143：只记“当前聊天通道是哪条”，不再把地址/模型/Key 写进生图那套键
     *  （以前这里会把生图接口的模型名覆盖成聊天模型，导致叫它画图就报“模型名不对”） */
    public static void use(Context c, Item it) {
        sp(c).edit()
                .putString(KEY_CUR, it.name)
                .apply();
        // DeepSeek 那条同步给余额查询用
        try {
            if (it.name.startsWith("DeepSeek") && it.key.length() > 8) {
                DeepSeekBalance.saveKey(c, it.key);
            }
        } catch (Throwable ignored) {}
    }

    public static void upsert(Context c, Item it) {
        java.util.ArrayList<Item> list = all(c);
        boolean hit = false;
        for (Item x : list) {
            if (x.name.equals(it.name)) {
                x.base = it.base;
                x.model = it.model;
                x.key = it.key;
                x.via = it.via.length() > 0 ? it.via : x.via;
                x.src = it.src;
                hit = true;
                break;
            }
        }
        if (!hit) list.add(it);
        save(c, list);
    }
}
