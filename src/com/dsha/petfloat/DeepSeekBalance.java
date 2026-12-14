package com.dsha.petfloat;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * 查 DeepSeek 开放平台的账户余额：GET https://api.deepseek.com/user/balance
 * API Key 存在本地 SharedPreferences，只在本机使用，不上传别处。
 */
public class DeepSeekBalance {

    public interface Callback {
        void onResult(String text, boolean ok);
    }

    private static final String PREF = "petfloat";
    private static final String KEY_API = "ds_api_key";

    public static String getKey(Context c) {
        try {
            SharedPreferences sp = c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
            return sp.getString(KEY_API, "");
        } catch (Throwable t) {
            return "";
        }
    }

    public static void saveKey(Context c, String key) {
        try {
            c.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                    .edit().putString(KEY_API, key == null ? "" : key.trim()).apply();
        } catch (Throwable ignored) {
        }
    }

    /** 子线程请求，回到调用处自己切主线程 */
    public static void fetch(final Context context, final Callback cb) {
        final String key = getKey(context);
        if (key.length() < 8) {
            cb.onResult("还没填 API Key 呢，先点「API Key」把 sk- 那串贴进去～", false);
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                String text;
                boolean ok = false;
                try {
                    HttpURLConnection conn = (HttpURLConnection) new URL(
                            "https://api.deepseek.com/user/balance").openConnection();
                    conn.setRequestMethod("GET");
                    conn.setRequestProperty("Authorization", "Bearer " + key);
                    conn.setRequestProperty("Accept", "application/json");
                    conn.setConnectTimeout(12000);
                    conn.setReadTimeout(12000);
                    int code = conn.getResponseCode();
                    if (code == 200) {
                        text = parse(readAll(conn));
                        ok = true;
                    } else if (code == 401) {
                        text = "这个 API Key 好像不对，被拒绝了～";
                    } else if (code == 403) {
                        text = "这个 Key 没有查余额的权限呢";
                    } else {
                        text = "查询失败了（HTTP " + code + "）";
                    }
                    conn.disconnect();
                } catch (Throwable e) {
                    String m = e.getMessage();
                    text = "连不上 DeepSeek 呀" + (m == null ? "" : "：" + m);
                }
                cb.onResult(text, ok);
            }
        }, "ds-balance").start();
    }

    private static String readAll(HttpURLConnection conn) throws Exception {
        BufferedReader r = new BufferedReader(new InputStreamReader(conn.getInputStream(), "UTF-8"));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = r.readLine()) != null) sb.append(line);
        r.close();
        return sb.toString();
    }

    /** 把接口返回整理成一句能直接弹气泡的话 */
    private static String parse(String json) {
        try {
            JSONObject o = new JSONObject(json);
            boolean available = o.optBoolean("is_available", true);
            JSONArray arr = o.optJSONArray("balance_infos");
            if (arr == null || arr.length() == 0) return "查到账户了，但没看到余额信息～";
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject b = arr.getJSONObject(i);
                String cur = b.optString("currency", "CNY");
                String total = b.optString("total_balance", "");
                if (i > 0) sb.append(" + ");
                sb.append(cur.equals("USD") ? "$" : "¥").append(total);
            }
            String msg = "我的钱包还有 " + sb + " 呀";
            if (!available) msg = "钱包见底啦，" + sb + "，该充值咯";
            return msg;
        } catch (Throwable e) {
            return "余额拿到了但没看懂，原始内容：" + (json.length() > 60 ? json.substring(0, 60) : json);
        }
    }
}
