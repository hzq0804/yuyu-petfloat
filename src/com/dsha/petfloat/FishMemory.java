package com.dsha.petfloat;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;

/**
 * 鱼鱼的长期记忆（第三版）。
 *
 * 分两类：
 *  - 事实卡（slot）：称呼、生日、喜欢、讨厌、工作、住处、宠物……同一类只留最新一条，互相覆盖。
 *  - 事件（event）：最近在忙什么、发生的事，按时间存，超过 120 天自动淡出，最多 60 条。
 *
 * 每条额外保存来源 src：manual（★/手动新增）、auto（关键词自动识别）、
 * tag（模型回答中的记住标签）、summary（近况压缩）、import（导入）。
 */
public class FishMemory {

    private static final String FILE = "fish_memory.json";
    private static final int MAX_EVENTS = 60;
    private static final long EVENT_TTL = 120L * 24 * 60 * 60 * 1000;
    private static final int EXPORT_VERSION = 1;

    /** 关键词 → 事实卡槽位；命中就覆盖同一槽位 */
    private static final String[][] SLOTS = {
            {"我叫", "name"}, {"我的名字", "name"}, {"叫我", "name"},
            {"生日", "birthday"},
            {"我喜欢", "like"}, {"我爱", "like"}, {"我迷上了", "like"},
            {"我不喜欢", "dislike"}, {"我讨厌", "dislike"}, {"我受不了", "dislike"},
            {"我的工作", "work"}, {"我上班", "work"}, {"我是做", "work"}, {"我在做", "work"},
            {"我在学", "study"}, {"我在准备", "study"}, {"我考试", "study"},
            {"我住在", "home"}, {"我家在", "home"},
            {"我养了", "pet"}, {"我的猫", "pet"}, {"我的狗", "pet"},
            {"我最近", "event"}, {"我打算", "event"}, {"我想去", "event"},
            {"我要", "event"}, {"我加班", "event"}
    };

    private static JSONArray load(Context c) {
        try {
            File f = new File(c.getFilesDir(), FILE);
            if (!f.exists()) return new JSONArray();
            BufferedReader br = new BufferedReader(new InputStreamReader(
                    new FileInputStream(f), "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String l;
            while ((l = br.readLine()) != null) sb.append(l);
            br.close();
            String raw = sb.toString().trim();
            if (raw.length() == 0) return new JSONArray();
            // 兼容以后可能出现的对象包壳格式
            if (raw.startsWith("{")) {
                JSONObject wrap = new JSONObject(raw);
                JSONArray arr = wrap.optJSONArray("items");
                return arr == null ? new JSONArray() : arr;
            }
            return new JSONArray(raw);
        } catch (Throwable t) {
            return new JSONArray();
        }
    }

    private static void save(Context c, JSONArray arr) {
        try {
            File tmp = new File(c.getFilesDir(), FILE + ".tmp");
            FileOutputStream out = new FileOutputStream(tmp);
            out.write(arr.toString().getBytes("UTF-8"));
            out.flush();
            out.getFD().sync();
            out.close();
            File dst = new File(c.getFilesDir(), FILE);
            if (dst.exists()) dst.delete();
            tmp.renameTo(dst);
            // 5.163：本地写成功后，顺手和电脑 D 盘记忆库对齐（没配地址/没网就静默跳过）
            try { PcMemory.pushAsync(c); } catch (Throwable ignored) {}
        } catch (Throwable ignored) {}
    }

    private static String slotOf(String text) {
        for (String[] p : SLOTS) if (text.contains(p[0])) return p[1];
        return null;
    }

    private static boolean sameText(JSONObject o, String text) {
        return o != null && text.equals(o.optString("text"));
    }

    /** 用户主动点「记住这个」，无条件存成一条 note 事实 */
    public static void remember(Context c, String text) {
        remember(c, text, "manual");
    }

    /** 保存一条重要的话，并标记来源 */
    public static void remember(Context c, String text, String src) {
        if (text == null) return;
        text = text.trim();
        if (text.length() < 2) return;
        if (text.length() > 160) text = text.substring(0, 160);
        try {
            JSONArray arr = load(c);
            for (int i = 0; i < arr.length(); i++) {
                if (sameText(arr.optJSONObject(i), text)) return;
            }
            JSONObject o = new JSONObject();
            o.put("slot", "note");
            o.put("text", text);
            o.put("src", src == null ? "manual" : src);
            o.put("t", System.currentTimeMillis());
            arr.put(o);
            save(c, arr);
        } catch (Throwable ignored) {}
    }

    /** 学一句；只有像「关于你」的句子才会被记下 */
    public static void learn(Context c, String text) {
        learn(c, text, "auto");
    }

    public static void learn(Context c, String text, String src) {
        if (text == null) return;
        text = text.trim();
        if (text.length() < 4 || text.length() > 120) return;
        String slot = slotOf(text);
        if (slot == null) return;

        try {
            JSONArray arr = load(c);
            long now = System.currentTimeMillis();

            if (!"event".equals(slot)) {
                // 事实卡：同一槽位覆盖
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o != null && slot.equals(o.optString("slot"))) {
                        arr.remove(i);
                        break;
                    }
                }
            } else {
                // 事件：同一句不重复
                for (int i = 0; i < arr.length(); i++) {
                    if (sameText(arr.optJSONObject(i), text)) return;
                }
            }

            JSONObject o = new JSONObject();
            o.put("slot", slot);
            o.put("text", text);
            o.put("src", src == null ? "auto" : src);
            o.put("t", now);
            arr.put(o);

            prune(arr, now);
            save(c, arr);
        } catch (Throwable ignored) {}
    }

    /** 事件太旧就淡出，条数太多就丢最老的；事实卡永远保留 */
    private static void prune(JSONArray arr, long now) {
        int events = 0;
        for (int i = arr.length() - 1; i >= 0; i--) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) { arr.remove(i); continue; }
            if (!"event".equals(o.optString("slot"))) continue;
            long t = o.optLong("t", now);
            events++;
            if (now - t > EVENT_TTL || events > MAX_EVENTS) arr.remove(i);
        }
    }

    public static String[] list(Context c) {
        JSONArray arr = load(c);
        String[] out = new String[arr.length()];
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            out[i] = (o == null) ? "" : o.optString("text", "");
        }
        return out;
    }

    /** 给记忆管理页使用的原始记录（已按时间从新到旧排序） */
    public static JSONArray all(Context c) {
        JSONArray src = load(c);
        JSONArray out = new JSONArray();
        try {
            for (int i = src.length() - 1; i >= 0; i--) {
                JSONObject o = src.optJSONObject(i);
                if (o != null && o.optString("text", "").trim().length() > 0) out.put(o);
            }
        } catch (Throwable ignored) {}
        return out;
    }

    /** 按管理页排序后的位置删除 */
    public static void removeAt(Context c, int sortedIndex) {
        try {
            JSONArray arr = load(c);
            if (sortedIndex < 0 || sortedIndex >= arr.length()) return;
            // all() 是倒序展示：展示位 i 对应原始位 length-1-i
            int raw = arr.length() - 1 - sortedIndex;
            if (raw >= 0 && raw < arr.length()) {
                arr.remove(raw);
                save(c, arr);
            }
        } catch (Throwable ignored) {}
    }

    /** 最近记住的一件事（优先取事件，其次取任意事实卡） */
    public static String latest(Context c) {
        JSONArray arr = load(c);
        String event = null;
        for (int i = arr.length() - 1; i >= 0; i--) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String s = o.optString("text", "");
            if (s.length() == 0) continue;
            if ("event".equals(o.optString("slot"))) return s;
            if (event == null) event = s;
        }
        return event;
    }

    /** 直接写入/覆盖某个槽位（摘要这类由模型生成的内容走这里） */
    public static void setFact(Context c, String slot, String text) {
        setFact(c, slot, text, "summary");
    }

    public static void setFact(Context c, String slot, String text, String src) {
        try {
            JSONArray arr = load(c);
            for (int i = arr.length() - 1; i >= 0; i--) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null && slot.equals(o.optString("slot"))) arr.remove(i);
            }
            if (text != null && text.trim().length() > 0) {
                JSONObject o = new JSONObject();
                o.put("slot", slot);
                o.put("text", text.trim());
                o.put("src", src == null ? "summary" : src);
                o.put("t", System.currentTimeMillis());
                arr.put(o);
            }
            save(c, arr);
        } catch (Throwable ignored) {}
    }

    /** 模型压出来的近况摘要（一段话），没有就返回 null */
    public static String summary(Context c) {
        JSONArray arr = load(c);
        for (int i = arr.length() - 1; i >= 0; i--) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && "summary".equals(o.optString("slot"))) return o.optString("text", null);
        }
        return null;
    }

    // ---------- 待跟进的事：到点主动问一句 ----------

    private static final String[] TODO_KEYS = {"面试", "考试", "出差", "体检", "答辩",
            "汇报", "见客户", "搬家", "旅行", "复诊", "上台", "比赛"};

    /** 若这句话里像“有件事要发生”，就记一条待跟进 */
    public static void maybeTodo(Context c, String text) {
        if (text == null) return;
        text = text.trim();
        if (text.length() < 5 || text.length() > 100) return;
        boolean hit = false;
        for (String k : TODO_KEYS) if (text.contains(k)) { hit = true; break; }
        if (!hit) return;

        long due;
        long now = System.currentTimeMillis();
        if (text.contains("明天")) due = now + 24L * 3600 * 1000;
        else if (text.contains("后天")) due = now + 2 * 24L * 3600 * 1000;
        else if (text.contains("下周")) due = now + 7 * 24L * 3600 * 1000;
        else if (text.contains("周末")) due = now + 3 * 24L * 3600 * 1000;
        else due = now + 24L * 3600 * 1000;

        try {
            JSONArray arr = load(c);
            for (int i = 0; i < arr.length(); i++) {
                if (sameText(arr.optJSONObject(i), text)) return;
            }
            JSONObject o = new JSONObject();
            o.put("slot", "todo");
            o.put("text", text);
            o.put("src", "auto");
            o.put("due", due);
            o.put("asked", false);
            o.put("t", now);
            arr.put(o);
            save(c, arr);
        } catch (Throwable ignored) {}
    }

    /** 到点且还没问过的那件事；返回后即标记为已问 */
    public static String takePendingAsk(Context c) {
        try {
            JSONArray arr = load(c);
            long now = System.currentTimeMillis();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null || !"todo".equals(o.optString("slot"))) continue;
                if (o.optBoolean("asked", false)) continue;
                if (o.optLong("due", 0) > now) continue;
                o.put("asked", true);
                save(c, arr);
                return o.optString("text", null);
            }
        } catch (Throwable ignored) {}
        return null;
    }

    /** 按相关度取记忆：只挑跟当前话题有字面重叠的，最多 n 条 */
    public static String[] relevant(Context c, String query, int n) {
        JSONArray arr = load(c);
        String q = query == null ? "" : query;
        long now = System.currentTimeMillis();
        String[] best = new String[n + 4];
        int[] bestScore = new int[n + 4];
        int filled = 0;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null || "summary".equals(o.optString("slot"))) continue;
            String t = o.optString("text", "");
            if (t.length() == 0) continue;
            int score = 0;
            // 双字组合命中（比单字准，少踩「的/在/我」这种虚字）
            for (int k = 0; k + 1 < t.length(); k++) {
                String bi = t.substring(k, k + 2);
                if (bi.trim().length() < 2) continue;
                if (q.contains(bi)) score += 3;
            }
            String[] hot = {"考试", "面试", "工作", "学习", "猫", "狗", "生日", "喜欢",
                    "讨厌", "累", "忙", "搬", "病", "加班", "朋友", "家"};
            for (String h : hot) if (t.contains(h) && q.contains(h)) score += 5;
            // 时间权重：越新越容易被想起
            long age = now - o.optLong("t", now);
            long days = age / (24L * 3600 * 1000);
            if (days < 2) score += 4;
            else if (days < 7) score += 2;
            else if (days > 90) score -= 2;
            // 事实卡优先于事件，事件优先于手记
            String slot = o.optString("slot");
            if ("event".equals(slot)) score += 1;
            if ("note".equals(slot)) score += 2;
            else if (!"event".equals(slot)) score += 3;

            // 插到前 n 名
            int pos = filled < n ? filled : -1;
            if (pos < 0) {
                for (int j = 0; j < n; j++) if (score > bestScore[j]) { pos = j; break; }
            }
            if (pos < 0) continue;
            for (int j = Math.min(n - 1, Math.max(filled, 1)); j > pos; j--) {
                best[j] = best[j - 1];
                bestScore[j] = bestScore[j - 1];
            }
            best[pos] = t;
            bestScore[pos] = score;
            if (filled < n) filled++;
        }
        int cnt = 0;
        for (int i = 0; i < n; i++) if (best[i] != null && bestScore[i] >= 6) cnt++;
        String[] out = new String[cnt];
        int k2 = 0;
        for (int i = 0; i < n; i++) if (best[i] != null && bestScore[i] >= 6) out[k2++] = best[i];
        return out;
    }

    public static void remove(Context c, String text) {
        try {
            JSONArray arr = load(c);
            for (int i = arr.length() - 1; i >= 0; i--) {
                if (sameText(arr.optJSONObject(i), text)) arr.remove(i);
            }
            save(c, arr);
        } catch (Throwable ignored) {}
    }

    public static void forget(Context c) {
        try {
            new File(c.getFilesDir(), FILE).delete();
            new File(c.getFilesDir(), FILE + ".tmp").delete();
        } catch (Throwable ignored) {}
    }

    // ---------- 导出 / 导入 ----------

    public static String exportJson(Context c) {
        try {
            JSONObject wrap = new JSONObject();
            wrap.put("app", "com.dsha.petfloat");
            wrap.put("type", "fish_memory");
            wrap.put("version", EXPORT_VERSION);
            wrap.put("exported_at", System.currentTimeMillis());
            wrap.put("items", load(c));
            return wrap.toString(2);
        } catch (Throwable t) {
            return "{\"app\":\"com.dsha.petfloat\",\"type\":\"fish_memory\",\"items\":[]}";
        }
    }

    /**
     * 导入记忆。
     * @param replace true=覆盖现有；false=合并（事实槽位按时间新者覆盖，其余按原文去重）
     * @return 实际写入条数；格式不对返回 -1
     */
    public static int importJson(Context c, String raw, boolean replace) {
        if (raw == null) return -1;
        try {
            raw = raw.trim();
            JSONArray incoming;
            if (raw.startsWith("[")) {
                incoming = new JSONArray(raw);
            } else {
                JSONObject wrap = new JSONObject(raw);
                incoming = wrap.optJSONArray("items");
                if (incoming == null) incoming = wrap.optJSONArray("memories");
                if (incoming == null) return -1;
            }

            JSONArray out = replace ? new JSONArray() : load(c);
            int added = 0;
            long now = System.currentTimeMillis();

            for (int i = 0; i < incoming.length(); i++) {
                JSONObject o = incoming.optJSONObject(i);
                if (o == null) continue;
                String text = o.optString("text", "").trim();
                if (text.length() < 2) continue;
                if (text.length() > 160) text = text.substring(0, 160);

                String slot = o.optString("slot", "note");
                if (slot.length() == 0) slot = "note";
                String src = o.optString("src", "import");
                if (src.length() == 0) src = "import";
                long t = o.optLong("t", now);

                boolean factSlot = !"event".equals(slot) && !"note".equals(slot) && !"todo".equals(slot);
                int existingPos = -1;
                for (int j = 0; j < out.length(); j++) {
                    JSONObject cur = out.optJSONObject(j);
                    if (cur == null) continue;
                    if (factSlot && slot.equals(cur.optString("slot"))) {
                        existingPos = j;
                        break;
                    }
                    if (!factSlot && text.equals(cur.optString("text"))) {
                        existingPos = j;
                        break;
                    }
                }

                if (existingPos >= 0) {
                    JSONObject cur = out.optJSONObject(existingPos);
                    long oldT = cur == null ? 0 : cur.optLong("t", 0);
                    // 合并时旧记录更新就保留旧的；覆盖模式由空数组开始，不会走到这里
                    if (!replace && t < oldT) continue;
                    out.remove(existingPos);
                }

                JSONObject item = new JSONObject();
                item.put("slot", slot);
                item.put("text", text);
                item.put("src", "import".equals(src) ? "import" : src);
                item.put("t", t);
                if ("todo".equals(slot)) {
                    item.put("due", o.optLong("due", now + 24L * 3600 * 1000));
                    item.put("asked", o.optBoolean("asked", false));
                }
                out.put(item);
                added++;
            }

            prune(out, now);
            save(c, out);
            return added;
        } catch (Throwable t) {
            return -1;
        }
    }
}
