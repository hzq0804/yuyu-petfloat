package com.dsha.petfloat;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * 5.163：电脑 D 盘记忆库（局域网同步）。
 * 电脑上跑一个很小的小服务（D:\AppData\fishmem），手机在家用 Wi-Fi 下与它对齐：
 * 每条记忆自带时间戳，合并时“新的覆盖旧的、同文去重”，所以两边都能改不会互相吃。
 */
public class PcMemory {

    private static final String PREFS = "petfloat";
    private static final String K_URL = "wb_pc_url";
    private static final String K_AUTO = "wb_pc_auto";
    private static final String K_LAST = "wb_pc_last";
    private static final String K_RESULT = "wb_pc_result";

    private static volatile boolean busy = false;

    public static String url(Context c) {
        String u = sp(c).getString(K_URL, "");
        return u == null ? "" : u.trim();
    }

    public static void setUrl(Context c, String u) {
        sp(c).edit().putString(K_URL, u == null ? "" : u.trim()).apply();
    }

    public static boolean auto(Context c) {
        return sp(c).getBoolean(K_AUTO, true);
    }

    public static void setAuto(Context c, boolean on) {
        sp(c).edit().putBoolean(K_AUTO, on).apply();
    }

    public static long lastAt(Context c) {
        return sp(c).getLong(K_LAST, 0);
    }

    public static String lastResult(Context c) {
        return sp(c).getString(K_RESULT, "");
    }

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static String base(Context c) {
        String u = url(c);
        if (u.length() == 0) return "";
        if (!u.startsWith("http://") && !u.startsWith("https://")) u = "http://" + u;
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        return u;
    }

    /** 只测通不通，不动数据 */
    public static String ping(Context c) {
        String b = base(c);
        if (b.length() == 0) return "还没填电脑地址";
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(b + "/ping").openConnection();
            conn.setConnectTimeout(4000);
            conn.setReadTimeout(6000);
            int code = conn.getResponseCode();
            if (code == 200) return "连上了";
            return "连不上（HTTP " + code + "）";
        } catch (Throwable t) {
            String m = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
            return "连不上：" + m;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /**
     * 上传 + 下载一次（先传本地，电脑合并后再拉回来）。
     * 调用必须放在后台线程。
     */
    public static String sync(Context c) {
        String b = base(c);
        if (b.length() == 0) return "还没填电脑地址";
        String pushed = "上传：" + postJson(c, b + "/memory", FishMemory.exportJson(c));
        String pulled = "拉回：" + getJson(c, b + "/memory");
        String all = pushed + "；" + pulled;
        sp(c).edit().putLong(K_LAST, System.currentTimeMillis())
                .putString(K_RESULT, all).apply();
        return all;
    }

    /** 记忆有变化后悄悄推一次，不打扰聊天 */
    public static void pushAsync(final Context c) {
        if (!auto(c) || busy) return;
        if (base(c).length() == 0) return;
        new Thread(new Runnable() {
            @Override
            public void run() {
                if (busy) return;
                busy = true;
                try {
                    String b = base(c);
                    postJson(c, b + "/memory", FishMemory.exportJson(c));
                    // 顺手拉回来，别的地方改的也能收到（比如电脑上手动改过）
                    getJson(c, b + "/memory");
                    sp(c).edit().putLong(K_LAST, System.currentTimeMillis()).apply();
                } catch (Throwable ignored) {
                } finally {
                    busy = false;
                }
            }
        }).start();
    }

    private static String postJson(Context c, String addr, String body) {
        HttpURLConnection conn = null;
        try {
            byte[] data = body.getBytes("UTF-8");
            conn = (HttpURLConnection) new URL(addr).openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(4000);
            conn.setReadTimeout(12000);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            OutputStream out = conn.getOutputStream();
            out.write(data);
            out.flush();
            out.close();
            int code = conn.getResponseCode();
            String resp = readAll(conn.getInputStream());
            if (code == 200) {
                int n = FishMemory.importJson(c, resp, false);
                return "成功" + (n > 0 ? "（新记下 " + n + " 条）" : "");
            }
            return "HTTP " + code;
        } catch (Throwable t) {
            String m = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
            return "没成：" + m;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String getJson(Context c, String addr) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(addr).openConnection();
            conn.setConnectTimeout(4000);
            conn.setReadTimeout(12000);
            int code = conn.getResponseCode();
            String resp = readAll(conn.getInputStream());
            if (code == 200) {
                int n = FishMemory.importJson(c, resp, false);
                return "成功" + (n > 0 ? "（新收到 " + n + " 条）" : "");
            }
            return "HTTP " + code;
        } catch (Throwable t) {
            String m = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
            return "没成：" + m;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String readAll(InputStream in) throws Exception {
        if (in == null) return "";
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        in.close();
        return new String(bos.toByteArray(), "UTF-8");
    }
}
