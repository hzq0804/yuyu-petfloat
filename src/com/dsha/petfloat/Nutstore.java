package com.dsha.petfloat;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 坚果云 WebDAV 备份。
 * 坚果云不同账号的根目录结构不完全一样（有的根目录下就是文件，有的会多一层「我的坚果云」），
 * 所以这里先用 PROPFIND 探一下真实结构，再决定往哪层写。
 */
public class Nutstore {

    private static final String HOST = "https://dav.jianguoyun.com/dav/";
    private static final String REMOTE = "petfloat-backup.json";
    private static final String PREF = "petfloat";
    private static final String MY_DIR = "petfloat";

    public static String email(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString("nut_email", "");
    }

    public static String pass(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString("nut_pass", "");
    }

    public static void save(Context c, String email, String password) {
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                .putString("nut_email", email == null ? "" : email.trim())
                .putString("nut_pass", password == null ? "" : password.trim())
                .apply();
    }

    public static boolean ready(Context c) {
        return email(c).length() > 3 && pass(c).length() > 3;
    }

    public static String lastBackup(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString("nut_last", "");
    }

    public static boolean autoBackup(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean("nut_auto_backup", false);
    }

    public static boolean autoRestore(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean("nut_auto_restore", false);
    }

    /** 只传变化的（默认开） */
    public static boolean onlyChanged(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean("nut_only_changed", true);
    }

    /** 备份里含背景图（默认开） */
    public static boolean includeBg(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean("nut_include_bg", true);
    }

    public static void setFlags(Context c, boolean auto, boolean restore, boolean onlyChanged, boolean bg) {
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                .putBoolean("nut_auto_backup", auto)
                .putBoolean("nut_auto_restore", restore)
                .putBoolean("nut_only_changed", onlyChanged)
                .putBoolean("nut_include_bg", bg)
                .apply();
    }

    public static String flagsSummary(Context c) {
        if (!autoBackup(c) && !autoRestore(c)) return "关闭（只手动）";
        StringBuilder sb = new StringBuilder();
        sb.append(autoBackup(c) ? "自动备份" : "");
        if (autoRestore(c)) sb.append(sb.length() > 0 ? " + 自动恢复" : "自动恢复");
        sb.append(onlyChanged(c) ? " · 只传变化" : " · 每次整包传");
        sb.append(includeBg(c) ? " · 含背景图" : " · 不含背景图");
        return sb.toString();
    }

    /** 把会影响备份内容的东西逐项列出来（顺序固定，不靠 JSON 依赖） */
    private static java.util.TreeMap<String, String> parts(Context c) {
        java.util.TreeMap<String, String> m = new java.util.TreeMap<String, String>();
        SharedPreferences sp = c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
        String key = DeepSeekBalance.getKey(c);
        m.put("api", key == null ? "" : String.valueOf(key.hashCode()));
        m.put("alpha", String.valueOf(Background.alpha(c)));
        m.put("eco", String.valueOf(sp.getBoolean(PetOverlayService.KEY_ECO, false)));
        m.put("flags", sp.getBoolean("dou_open", true) + "," + sp.getBoolean("apps_open", true) + ","
                + sp.getBoolean("dabaifan_open", true) + "," + sp.getBoolean("bg_section_open", false));

        StringBuilder apps = new StringBuilder();
        for (String[] a : AppShortcut.list(c)) apps.append(a[0]).append('#').append(a[1]).append(';');
        m.put("apps", apps.toString());

        if (includeBg(c)) {
            File a = Background.file(c, Background.MAIN);
            File b = Background.file(c, Background.SETTINGS);
            m.put("bg_main", a.exists() ? a.length() + ":" + a.lastModified() : "0");
            m.put("bg_settings", b.exists() ? b.length() + ":" + b.lastModified() : "0");
        }
        return m;
    }

    private static String sigOf(java.util.TreeMap<String, String> m) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : m.entrySet()) {
            sb.append(e.getKey()).append('=').append(e.getValue()).append('|');
        }
        return Integer.toHexString(sb.toString().hashCode()) + "-" + sb.length();
    }

    private static String signature(Context c) {
        return sigOf(parts(c));
    }

    private static final String[] PART_NAMES = {
            "api", "alpha", "eco", "flags", "apps", "bg_main", "bg_settings"
    };

    /** 找出哪几项变了，给个中文说法 */
    private static String changedLabels(Context c) {
        SharedPreferences sp = c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
        String prev = sp.getString("nut_fp_detail", "");
        java.util.TreeMap<String, String> cur = parts(c);
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : cur.entrySet()) {
            String pair = e.getKey() + "\u0001" + e.getValue();
            if (prev.length() > 0 && prev.contains(pair + "\u0002")) continue;
            if (sb.length() > 0) sb.append("、");
            sb.append(label(e.getKey()));
        }
        return sb.length() == 0 ? "" : sb.toString();
    }

    private static String label(String k) {
        if ("api".equals(k)) return "API Key";
        if ("alpha".equals(k)) return "透明度";
        if ("eco".equals(k)) return "省电模式";
        if ("flags".equals(k)) return "折叠菜单状态";
        if ("apps".equals(k)) return "快捷应用";
        if ("bg_main".equals(k)) return "主页面背景";
        if ("bg_settings".equals(k)) return "设置页背景";
        return k;
    }

    private static void rememberFp(Context c) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : parts(c).entrySet()) {
            sb.append(e.getKey()).append('\u0001').append(e.getValue()).append('\u0002');
        }
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                .putString("nut_fp", signature(c))
                .putString("nut_fp_detail", sb.toString())
                .putLong("nut_sync_at", System.currentTimeMillis()).apply();
    }

    /** 打开 App 时跑一次，后台线程，不挡界面 */
    public static void autoOnOpen(final android.app.Activity act) {
        final Context c = act.getApplicationContext();
        if (!ready(c) || (!autoBackup(c) && !autoRestore(c))) return;
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String[] out = new String[1];
                final boolean[] restored = new boolean[1];
                try {
                    SharedPreferences sp = c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
                    boolean first = sp.getString("nut_fp", "").length() == 0;
                    String changed = changedLabels(c);
                    String msg = null;

                    if (autoBackup(c) && (first || !onlyChanged(c) || changed.length() > 0)) {
                        msg = backup(c);
                        if (msg.startsWith("备份好了") && changed.length() > 0) {
                            msg = msg + " · 改动：" + changed;
                        }
                    } else if (autoRestore(c)) {
                        long cloud = remoteSavedAt(c);
                        if (cloud > sp.getLong("nut_sync_at", 0L)) {
                            msg = restore(c);
                            restored[0] = msg.startsWith("恢复好了");
                        }
                    }
                    out[0] = msg;
                } catch (Throwable ignored) {
                }
                if (out[0] == null) return;
                final String text = out[0];
                act.runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        android.widget.Toast.makeText(act, "坚果云：" + text, android.widget.Toast.LENGTH_SHORT).show();
                        if (restored[0]) act.recreate();
                    }
                });
            }
        }).start();
    }

    /** 云端那份的时间戳，没有就 -1 */
    private static long remoteSavedAt(Context c) {
        String saved = c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString("nut_dir", "");
        List<String> paths = new ArrayList<String>();
        if (saved != null && saved.length() > 0) paths.add(saved);
        for (String p : CANDIDATES) if (!paths.contains(p)) paths.add(p);
        for (String p : paths) {
            try {
                Res r = call(c, "GET", p, null, null, null);
                if (r.code == 200) {
                    JSONObject o = new JSONObject(r.body);
                    return o.optLong("saved_at", 0L);
                }
            } catch (Throwable ignored) {
            }
        }
        return -1L;
    }

    /** 候选路径：坚果云根目录下常常还有一层「我的坚果云」，挨个试 */
    private static final String[] CANDIDATES = {
            "我的坚果云/petfloat/petfloat-backup.json",
            "我的坚果云/petfloat-backup.json",
            "petfloat/petfloat-backup.json",
            "petfloat-backup.json"
    };

    /** 备份（子线程调用），返回给人看的文案 */
    public static String backup(Context c) {
        if (!ready(c)) return "先去设置里填坚果云账号";
        try {
            String core = packCore(c);
            JSONObject full = new JSONObject(core);
            full.put("saved_at", System.currentTimeMillis());
            byte[] data = full.toString().getBytes("UTF-8");
            StringBuilder trace = new StringBuilder();
            for (String path : CANDIDATES) {
                int code = call(c, "PUT", path, data, null, null).code;
                trace.append(tag(path)).append("=").append(code).append("  ");
                if (code == 409 || code == 404) {
                    int dirCode = call(c, "MKCOL", parent(path), null, null, null).code;
                    trace.append("建目录=").append(dirCode).append("  ");
                    if (dirCode == 201 || dirCode == 405 || dirCode == 200) {
                        code = call(c, "PUT", path, data, null, null).code;
                        trace.append(tag(path)).append("=").append(code).append("  ");
                    }
                }
                if (code >= 200 && code < 300) {
                    String when = new SimpleDateFormat("MM-dd HH:mm").format(new Date());
                    c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                            .putString("nut_last", when).putString("nut_dir", path).apply();
                    rememberFp(c);
                    return "备份好了（" + when + "）";
                }
            }
            return "备份失败：" + trace;
        } catch (Throwable e) {
            return "备份失败：" + e.getMessage();
        }
    }

    private static String tag(String path) {
        String[] segs = path.split("/");
        if (segs.length >= 2) return segs[segs.length - 2];
        return path;
    }

    private static String parent(String path) {
        int i = path.lastIndexOf('/');
        return i <= 0 ? "" : path.substring(0, i);
    }

    /** 恢复（子线程调用） */
    public static String restore(Context c) {
        if (!ready(c)) return "先去设置里填坚果云账号";
        try {
            String saved = c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString("nut_dir", "");
            List<String> paths = new ArrayList<String>();
            if (saved != null && saved.length() > 0) paths.add(saved);
            for (String p : CANDIDATES) if (!paths.contains(p)) paths.add(p);

            String body = null;
            StringBuilder trace = new StringBuilder();
            for (String p : paths) {
                Res r = call(c, "GET", p, null, null, null);
                if (r.code == 200) {
                    body = r.body;
                    break;
                }
                if (r.code == 401 || r.code == 403) {
                    return "账号被拒（" + r.code + "）：邮箱要填坚果云登录邮箱，密码要填「应用密码」";
                }
                trace.append(tag(p)).append("=").append(r.code).append("  ");
            }
            if (body == null) return "网盘上没找到备份文件：" + trace;

            JSONObject root = new JSONObject(body);
            SharedPreferences.Editor ed = c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit();
            if (root.has("api_key")) ed.putString("ds_api_key", root.optString("api_key", ""));
            if (root.has("alpha")) ed.putInt("page_alpha", root.optInt("alpha", 78));
            if (root.has("eco")) ed.putBoolean(PetOverlayService.KEY_ECO, root.optBoolean("eco", false));
            JSONObject flags = root.optJSONObject("flags");
            if (flags != null) {
                ed.putBoolean("dou_open", flags.optBoolean("dou_open", true));
                ed.putBoolean("apps_open", flags.optBoolean("apps_open", true));
                ed.putBoolean("dabaifan_open", flags.optBoolean("dabaifan_open", true));
                ed.putBoolean("bg_section_open", flags.optBoolean("bg_section_open", false));
            }
            ed.apply();

            JSONArray apps = root.optJSONArray("shortcuts");
            if (apps != null) {
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < apps.length(); i++) {
                    JSONObject o = apps.getJSONObject(i);
                    if (i > 0) sb.append('\n');
                    sb.append(o.optString("label")).append('\t').append(o.optString("pkg"));
                }
                c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                        .putString("shortcut_list", sb.toString()).apply();
            }

            try {
                if (root.has("fish_memory")) {
                    decode(root.getString("fish_memory"), new File(c.getFilesDir(), "fish_memory.json"));
                }
            } catch (Throwable ignored) {}
            if (root.has("bg_main")) decode(root.getString("bg_main"), Background.file(c, Background.MAIN));
            if (root.has("bg_settings")) decode(root.getString("bg_settings"), Background.file(c, Background.SETTINGS));
            int ver = Background.version(c) + 1;
            c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putInt("bg_ver", ver).apply();
            rememberFp(c);
            return "恢复好了，重开一下鱼鱼就生效";
        } catch (Throwable e) {
            return "恢复失败：" + e.getMessage();
        }
    }

    // ---------------- 打包 ----------------

    private static String packCore(Context c) throws Exception {
        JSONObject root = new JSONObject();
        SharedPreferences sp = c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
        root.put("api_key", DeepSeekBalance.getKey(c));
        root.put("alpha", Background.alpha(c));
        root.put("eco", sp.getBoolean(PetOverlayService.KEY_ECO, false));

        JSONObject flags = new JSONObject();
        flags.put("dou_open", sp.getBoolean("dou_open", true));
        flags.put("apps_open", sp.getBoolean("apps_open", true));
        flags.put("dabaifan_open", sp.getBoolean("dabaifan_open", true));
        flags.put("bg_section_open", sp.getBoolean("bg_section_open", false));
        root.put("flags", flags);

        JSONArray apps = new JSONArray();
        for (String[] a : AppShortcut.list(c)) {
            JSONObject o = new JSONObject();
            o.put("label", a[0]);
            o.put("pkg", a[1]);
            apps.put(o);
        }
        root.put("shortcuts", apps);

        if (includeBg(c)) {
            File main = Background.file(c, Background.MAIN);
            if (main.exists()) root.put("bg_main", encode(main));
            File sets = Background.file(c, Background.SETTINGS);
            if (sets.exists()) root.put("bg_settings", encode(sets));
        }
        try {   // 记忆也一起备份，换手机还能认得你
            File mem = new File(c.getFilesDir(), "fish_memory.json");
            if (mem.exists() && mem.length() < 300000) root.put("fish_memory", encode(mem));
        } catch (Throwable ignored) {}
        root.put("saved_at", System.currentTimeMillis());
        return root.toString();
    }

    private static String encode(File f) throws Exception {
        java.io.FileInputStream in = new java.io.FileInputStream(f);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        in.close();
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
    }

    private static void decode(String b64, File dest) throws Exception {
        byte[] data = Base64.decode(b64, Base64.NO_WRAP);
        FileOutputStream out = new FileOutputStream(dest);
        out.write(data);
        out.flush();
        out.close();
    }

    // ---------------- HTTP ----------------

    private static class Res {
        int code;
        String body = "";
    }

    private static Res call(Context c, String m, String path, byte[] body, String depth,
                            String contentType) throws Exception {
        Res res = new Res();
        HttpURLConnection conn = (HttpURLConnection) new URL(HOST + encodePath(path)).openConnection();
        method(conn, m);
        conn.setRequestProperty("Authorization", auth(c));
        if (depth != null) conn.setRequestProperty("Depth", depth);
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(25000);
        if (body != null) {
            conn.setDoOutput(true);
            conn.setFixedLengthStreamingMode(body.length);
            conn.setRequestProperty("Content-Type",
                    contentType == null ? "application/json; charset=utf-8" : contentType);
            OutputStream os = conn.getOutputStream();
            os.write(body);
            os.flush();
            os.close();
        }
        res.code = conn.getResponseCode();
        InputStream in = null;
        try {
            in = res.code >= 400 ? conn.getErrorStream() : conn.getInputStream();
        } catch (Throwable ignored) {
        }
        if (in != null) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            in.close();
            res.body = new String(out.toByteArray(), "UTF-8");
        }
        conn.disconnect();
        return res;
    }

    private static String encodePath(String path) {
        StringBuilder sb = new StringBuilder();
        String[] segs = path.split("/", -1);
        for (int i = 0; i < segs.length; i++) {
            if (i > 0) sb.append('/');
            try {
                sb.append(URLEncoder.encode(segs[i], "UTF-8").replace("+", "%20"));
            } catch (Exception e) {
                sb.append(segs[i]);
            }
        }
        return sb.toString();
    }

    private static void method(HttpURLConnection conn, String m) throws Exception {
        try {
            conn.setRequestMethod(m);
            return;
        } catch (Throwable ignored) {
        }
        java.lang.reflect.Field f = null;
        Class<?> k = conn.getClass();
        while (k != null) {
            try {
                f = k.getDeclaredField("method");
                break;
            } catch (NoSuchFieldException e) {
                k = k.getSuperclass();
            }
        }
        if (f == null) throw new Exception("这台手机不支持 " + m + " 请求");
        f.setAccessible(true);
        f.set(conn, m);
    }

    private static String auth(Context c) {
        String raw = email(c) + ":" + pass(c);
        return "Basic " + Base64.encodeToString(raw.getBytes(), Base64.NO_WRAP);
    }

    private static final String PROPFIND_BODY =
            "<?xml version=\"1.0\" encoding=\"utf-8\"?>"
                    + "<d:propfind xmlns:d=\"DAV:\"><d:prop>"
                    + "<d:displayname/><d:resourcetype/></d:prop></d:propfind>";

    /** 探一下根目录下有哪些文件夹，返回可以放东西的那层（没有额外层就返回空串） */
    private static String probeBase(Context c) {
        try {
            Res r = call(c, "PROPFIND", "", PROPFIND_BODY.getBytes("UTF-8"), "1",
                    "application/xml; charset=utf-8");
            if (r.code != 207 && r.code != 200) return null;
            Matcher m = Pattern.compile("<[^>]*displayname[^>]*>([^<]+)</").matcher(r.body);
            while (m.find()) {
                String name = m.group(1).trim();
                if (name.length() > 0 && !name.equalsIgnoreCase("dav")) return name;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static String propfindDump(Context c) {
        try {
            Res r = call(c, "PROPFIND", "", PROPFIND_BODY.getBytes("UTF-8"), "1",
                    "application/xml; charset=utf-8");
            String body = r.body == null ? "" : r.body;
            if (body.length() > 260) body = body.substring(0, 260);
            return "诊断 PROPFIND=" + r.code + " " + body.replace("\n", " ");
        } catch (Throwable e) {
            return "诊断失败：" + e.getMessage();
        }
    }
}
