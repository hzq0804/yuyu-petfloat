package com.dsha.petfloat;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 5.22：工作台对话改走本机 dsh 引擎的会话通道。
 *
 * 走的是引擎自带的 Connection 一元 RPC（和原生页同一套）：
 *   POST http://127.0.0.1:<port>/api/<namespace>/<method>
 *   body: {"type":"client-request","rpcId":"...","method":"<namespace>/<method>","payload":{...}}
 *   回包: {"type":"server-response","rpcId":"...","result":{"ok":true,"value":{...}}}
 *
 * 鉴权：业务接口只认浏览器 cookie（dsh-auth-*），启动 token 只能用一次，
 * 先 GET "/?token=..." 换 cookie（303 + Set-Cookie），之后带着 cookie 调 /api。
 *
 * 流式：dsh 逐字增量只走 WebSocket mux（/api/remote.mux），这里不碰 WS；
 * 改用 session/wait 长轮询，每拿到一条 assistant 记录就把累计正文回灌到界面，
 * 观感与原来"逐字出字"一致，且可随时 session/cancel 中断。
 */
public class EngineClient {

    /** 界面的回调：正文增量、工具轨迹、用户是否按了停。 */
    public interface Sink {
        void onText(String partial);

        void onStep(String line);

        /** 引擎弹了批准请求（这一轮卡在等你点允许），toolName 可能是空串 */
        void onApproval(String toolName);

        boolean cancelled();
    }

    /** 最近一次请求的形态（不含 token/密钥），失败时随报错回传，方便一次定位 */
    public static volatile String lastShape = "";

    /** 5.87：这一轮模型的推理过程（引擎给了就收着，没给就是空） */
    public static volatile String reasoningAcc = "";

    /** 本地轨迹日志挂这里（工作台已经有一条"轨迹"页，不额外开文件） */
    public interface Log {
        void line(String s);
    }

    public static volatile Log log = null;

    private final String base;      // http://127.0.0.1:3080
    private final String token;     // 启动 token（只用于换 cookie）
    private String cookie;          // dsh-auth-....=....

    private EngineClient(String base, String token) {
        this.base = base;
        this.token = token;
    }

    /** 引擎没在跑就抛异常，调用方据此回落到直连模型。 */
    public static EngineClient open(Context c) throws IOException {
        LocalEngine e = LocalEngine.get(c);
        String u = e.url();
        if (!e.isRunning() || u == null || u.length() == 0) {
            throw new IOException("引擎没在跑");
        }
        try {
            URL url = new URL(u);
            int port = url.getPort();
            String b = url.getProtocol() + "://" + url.getHost() + (port > 0 ? ":" + port : "");
            String token = "";
            String q = url.getQuery();
            if (q != null) {
                for (String p : q.split("&")) {
                    if (p.startsWith("token=")) token = p.substring(6);
                }
            }
            return new EngineClient(b, token);
        } catch (IOException e2) {
            throw e2;
        } catch (Throwable t) {
            throw new IOException("引擎地址读不出来：" + t.getMessage());
        }
    }

    public String base() {
        return base;
    }

    /** 换 cookie；已有 cookie 且没被拒就复用。 */
    private void auth(boolean force) throws IOException {
        if (cookie != null && !force) return;
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(base + "/?token=" + token).openConnection();
            c.setRequestMethod("GET");
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(10000);
            c.setReadTimeout(10000);
            int code = c.getResponseCode();
            List<String> sc = c.getHeaderFields().get("Set-Cookie");
            if (sc == null) sc = c.getHeaderFields().get("set-cookie");
            String pair = null;
            if (sc != null) {
                for (String v : sc) {
                    if (v != null && v.startsWith("dsh-auth-")) {
                        int semi = v.indexOf(';');
                        pair = semi > 0 ? v.substring(0, semi) : v;
                        break;
                    }
                }
            }
            drain(c);
            if (pair == null) {
                throw new IOException("引擎拒绝鉴权（HTTP " + code + "），token 可能已过期，重启引擎再试");
            }
            cookie = pair;
        } catch (IOException e) {
            throw e;
        } catch (Throwable t) {
            throw new IOException("连不上引擎（" + base + "）：" + t.getMessage());
        } finally {
            try {
                if (c != null) c.disconnect();
            } catch (Throwable ignored) {
            }
        }
    }

    /** 调一个 RPC，返回 result.value（可能是 JSONObject / JSONArray / 其他）。 */
    private transient boolean pendingFlat = false;

    /** 5.124：字段平铺进 args 的调用（settings/describe、credentials/describe 这类） */
    public Object rpcFlat(String method, JSONObject args) throws Exception {
        pendingFlat = true;
        try {
            return rpc(method, args);
        } finally {
            pendingFlat = false;
        }
    }

    public Object rpc(String method, JSONObject payload) throws Exception {
        boolean flatArgs = pendingFlat;
        IOException last = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            auth(attempt > 0);
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(base + "/api/" + method).openConnection();
                c.setRequestMethod("POST");
                c.setDoOutput(true);
                c.setConnectTimeout(10000);
                c.setReadTimeout(readTimeoutMs(method));
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                c.setRequestProperty("Cookie", cookie);
                c.setRequestProperty("Accept", "application/json");

                JSONObject body = new JSONObject();
                body.put("type", "client-request");
                body.put("rpcId", "wb-" + UUID.randomUUID().toString());
                body.put("method", method);
                // 默认把 payload 塞在 args.request（session/* 就是这么用的）；
                // 5.124：设置/凭据类接口要求字段平铺，走 flatArgs 分支。
                JSONObject args = new JSONObject();
                if (flatArgs && payload != null) {
                    java.util.Iterator<String> kit = payload.keys();
                    while (kit.hasNext()) {
                        String k = kit.next();
                        try { args.put(k, payload.opt(k)); } catch (Throwable ignored) {}
                    }
                } else {
                    args.put("request", payload == null ? new JSONObject() : payload);
                }
                JSONObject envelope = new JSONObject();
                envelope.put("args", args);
                body.put("payload", envelope);
                lastShape = method + " " + cut(envelope.toString(), 900);
                Log lg = log;
                if (lg != null) lg.line("→ 引擎 " + method + " 请求：" + cut(envelope.toString(), 900));

                OutputStream os = c.getOutputStream();
                os.write(body.toString().getBytes("UTF-8"));
                os.flush();
                os.close();

                int code = c.getResponseCode();
                String text = readAll(code == 200 ? c.getInputStream() : c.getErrorStream());
                if (code == 401) {
                    throw new IOException("引擎不认这次登录（401），重启引擎再试");
                }
                if (code == 403) {
                    throw new IOException("引擎拒了这次请求（403，Host/Origin 围栏）");
                }
                if (code != 200) {
                    throw new IOException("引擎回了 HTTP " + code + "：" + cut(text, 200)
                            + "｜请求：" + cut(lastShape, 400));
                }
                JSONObject resp = new JSONObject(text);
                JSONObject result = resp.optJSONObject("result");
                if (result == null) {
                    throw new IOException("引擎回包看不懂：" + cut(text, 200)
                            + "｜请求：" + cut(lastShape, 400));
                }
                if (!result.optBoolean("ok", false)) {
                    JSONObject err = result.optJSONObject("error");
                    String m = err == null ? cut(text, 300)
                            : err.optString("message", "") + "（" + err.optString("code", "?") + "）";
                    throw new IOException("引擎报错：" + m + "｜请求：" + cut(lastShape, 400));
                }
                return result.opt("value");
            } catch (IOException e) {
                last = e;
                String msg = e.getMessage();
                if (msg != null && (msg.contains("401") || msg.contains("不认这次登录"))) continue;
                throw e;
            } finally {
                try {
                    if (c != null) c.disconnect();
                } catch (Throwable ignored) {
                }
            }
        }
        throw last == null ? new IOException("引擎没响应") : last;
    }

    private static int readTimeoutMs(String method) {
        if (method.equals("session/wait")) return 120000;
        return 30000;
    }

    // ---------- 会话 ----------

    /** 鱼鱼聊天专用的引擎预设：只有人设、没有任何工具（引擎里内置的 dsh-go-companion）。 */
    public static final String PET_PRESET = "dsh-go-companion";

    /** 建会话的结果：id + 引擎是否真的接受了这个预设 */
    public static class SessionInfo {
        public String id = "";
        public String preset = "";
        public boolean presetApplied() { return preset != null && preset.length() > 0; }
    }

    /**
     * 建一个“无工具”聊天会话。
     * 不挂工具就没有工具批准，模型不会半路被 engine 卡住，回答能稳定落地。
     */
    public SessionInfo createPetSession(String title) throws Exception {
        SessionInfo info = new SessionInfo();
        JSONObject req = new JSONObject();
        req.put("agentPreset", PET_PRESET);
        JSONObject v = null;
        try {
            v = (JSONObject) rpc("session/create", req);
        } catch (Exception badPreset) {
            // 这个运行时如果没有这个预设，退回普通会话（至少别把聊天拦死）
            Log lg = log;
            if (lg != null) lg.line("! 引擎不接受预设 " + PET_PRESET + "：" + cut(badPreset.getMessage(), 120));
            v = null;
        }
        if (v == null) v = (JSONObject) rpc("session/create", new JSONObject());
        info.id = v == null ? "" : v.optString("sessionId", "");
        info.preset = v == null ? "" : v.optString("agentPreset", "");
        if (info.id.length() == 0) throw new IOException("引擎没返回会话 id");
        if (title != null && title.length() > 0) {
            try {
                JSONObject r = new JSONObject();
                r.put("sessionId", info.id);
                r.put("title", title);
                rpc("session/rename", r);
            } catch (Throwable ignored) {
                // 改名只是好看，失败不影响聊天
            }
        }
        return info;
    }

    /** 建一个会话并命名；返回引擎给的 sessionId。 */
    public String createSession(String title) throws Exception {
        JSONObject v = (JSONObject) rpc("session/create", new JSONObject());
        String sid = v == null ? "" : v.optString("sessionId", "");
        if (sid.length() == 0) throw new IOException("引擎没返回会话 id");
        if (title != null && title.length() > 0) {
            try {
                JSONObject r = new JSONObject();
                r.put("sessionId", sid);
                r.put("title", title);
                rpc("session/rename", r);
            } catch (Throwable ignored) {
                // 改名只是好看，失败不影响聊天
            }
        }
        return sid;
    }

    public void cancel(String sessionId) {
        try {
            JSONObject r = new JSONObject();
            r.put("sessionId", sessionId);
            rpc("session/cancel", r);
        } catch (Throwable ignored) {
        }
    }

    /**
     * 发一条用户消息，长轮询等引擎把这一轮跑完，返回最终正文。
     * 中途每有新正文就回灌 sink.onText，工具调用回灌 sink.onStep。
     */
    public String runTurn(String sessionId, String text, Sink sink) throws Exception {
        return runTurn(sessionId, text, null, null, sink);
    }

    /** 带图片的一条：图片直接塞进 content，引擎自己就能让模型看图，不用另配视觉接口 */
    public String runTurn(String sessionId, String text, String imageBase64, String mediaType, Sink sink) throws Exception {
        return runTurn(sessionId, text, imageBase64, mediaType, null, null, sink);
    }

    /** 5.129：这一轮指定引擎里的某个 provider/model（鱼鱼专用免费档），不改原生页选择器 */
    public String runTurn(String sessionId, String text, String imageBase64, String mediaType,
                          String forceProvider, String forceModel, Sink sink) throws Exception {
        JSONObject p = new JSONObject();
        p.put("kind", "user");
        p.put("requestId", "wb-" + UUID.randomUUID().toString());
        p.put("sessionId", sessionId);
        p.put("mode", "queue");
        p.put("clientTimeZone", "Asia/Shanghai");
        JSONArray content = new JSONArray();
        JSONObject part = new JSONObject();
        part.put("type", "text");
        part.put("text", text);
        content.put(part);
        if (imageBase64 != null && imageBase64.length() > 100) {
            JSONObject img = new JSONObject();
            img.put("type", "image");
            img.put("mediaType", mediaType == null || mediaType.length() == 0 ? "image/jpeg" : mediaType);
            img.put("data", imageBase64);
            content.put(img);
        }
        p.put("content", content);
        // 先记下这一轮开始前的进度，免得把会话开头的旧话（比如"连上了"）当成新回答
        long cursor = headCursor(sessionId);

        // 5.129：发消息前把本会话模型切到鱼鱼专用档（引擎接口：session/selectModel）
        if (forceProvider != null && forceProvider.length() > 0
                && forceModel != null && forceModel.length() > 0) {
            try {
                JSONObject sel = new JSONObject();
                sel.put("sessionId", sessionId);
                sel.put("provider", forceProvider);
                sel.put("model", forceModel);
                rpc("session/selectModel", sel);
            } catch (Throwable se) {
                throw new IOException("引擎不接受这个模型（" + forceProvider + "/" + forceModel
                        + "）：" + (se.getMessage() == null ? se.getClass().getSimpleName() : se.getMessage()));
            }
        }

        rpc("session/prompt", p);

        StringBuilder acc = new StringBuilder();
        final long[] lastSeq = new long[]{cursor};
        reasoningAcc = "";
        long deadline = System.currentTimeMillis() + 300000L;
        long approvalAt = 0;
        final String[] approvalTool = new String[]{""};
        boolean approvedTold = false;
        for (int round = 0; round < 400; round++) {
            if (sink != null && sink.cancelled()) {
                cancel(sessionId);
                return acc.toString();
            }
            JSONObject req = new JSONObject();
            req.put("sessionId", sessionId);
            req.put("timeoutMs", 4000);
            req.put("maxMessages", 60);
            if (cursor >= 0) req.put("afterSeq", cursor);
            JSONObject v = (JSONObject) rpc("session/wait", req);
            if (v == null) throw new IOException("引擎没回会话状态");

            JSONObject state = v.optJSONObject("state");
            if (state != null) cursor = state.optLong("cursor", cursor);

            JSONObject output = v.optJSONObject("output");
            JSONArray records = output == null ? null : output.optJSONArray("records");
            boolean grew = consume(records, acc, sink, approvalTool, lastSeq);
            if (grew && sink != null) sink.onText(acc.toString());

            String reason = v.optString("reason", "");
            boolean running = state != null && state.optBoolean("running", false);
            boolean active = state != null && state.optBoolean("active", false);
            JSONArray pending = state == null ? null : state.optJSONArray("pendingInput");

            if (pending != null && pending.length() > 0) {
                String kind = pending.toString();
                if (kind.contains("approval")) {
                    if (!approvedTold && sink != null) {
                        approvedTold = true;
                        approvalAt = System.currentTimeMillis();
                        sink.onApproval(approvalTool[0]);
                    }
                    // 5.157：手机端没人批工具。等 3 秒还不批就主动收尾：
                    // 已经吐出来的文字原样当回答返回，绝不让整段文字凭空消失。
                    if (System.currentTimeMillis() - approvalAt > 3000L) {
                        cancel(sessionId);
                        if (acc.length() > 0) return acc.toString();
                        throw new IOException("这一轮卡在引擎的工具批准上（" + approvalTool[0] + "），手机上批不了");
                    }
                    continue;
                }
                cancel(sessionId);
                throw new IOException("引擎在等你确认（" + kind + "），这一轮没法继续");
            }
            if ("input-required".equals(reason) && approvalAt == 0) {
                cancel(sessionId);
                throw new IOException("引擎需要你的确认才能继续，这一轮没法继续");
            }
            if ("idle".equals(reason) && !running && !active) break;
            if (System.currentTimeMillis() > deadline) {
                cancel(sessionId);
                throw new IOException("等太久了（5 分钟没跑完），已经帮你停下");
            }
        }
        if (acc.length() == 0) {
            // 长轮询可能正好错过最后一条：再回头读一页历史兜底
            String last = lastAnswer(sessionId);
            if (last.length() > 0 && sink != null) sink.onText(last);
            return last;
        }
        return acc.toString();
    }

    /** 只读一下当前进度，不拿走记录 */
    private long headCursor(String sessionId) {
        try {
            JSONObject req = new JSONObject();
            req.put("sessionId", sessionId);
            req.put("timeoutMs", 1);
            req.put("maxMessages", 1);
            JSONObject v = (JSONObject) rpc("session/wait", req);
            JSONObject state = v == null ? null : v.optJSONObject("state");
            return state == null ? -1 : state.optLong("cursor", -1);
        } catch (Throwable ignored) {
            return -1;
        }
    }

    /** 兜底：直接读这个会话最后一页，取最后一条助手正文。 */
    private String lastAnswer(String sessionId) {
        try {
            JSONObject req = new JSONObject();
            JSONObject addr = new JSONObject();
            addr.put("kind", "session");
            addr.put("sessionId", sessionId);
            req.put("address", addr);
            req.put("maxMessages", 6);
            JSONObject v = (JSONObject) rpc("session/events", req);
            JSONArray records = v == null ? null : v.optJSONArray("records");
            if (records == null) return "";
            String best = "";
            long bestSeq = -1;
            for (int i = 0; i < records.length(); i++) {
                JSONObject rec = records.optJSONObject(i);
                JSONObject ev = rec == null ? null : rec.optJSONObject("event");
                if (ev == null || !"assistant/message".equals(ev.optString("type", ""))) continue;
                String t = textOf(ev.optJSONObject("data"));
                long sq = rec.optLong("seq", -1);
                if (t.trim().length() > 0 && sq > bestSeq) {
                    bestSeq = sq;
                    best = t;
                }
            }
            return best;
        } catch (Throwable ignored) {
            return "";
        }
    }

    /** 把这一页记录里的助手正文与工具调用吃掉；返回正文有没有变长。 */
    private static boolean consume(JSONArray records, StringBuilder acc, Sink sink,
                                   String[] approvalTool, long[] lastSeq) {
        if (records == null) return false;
        boolean grew = false;
        String newestText = null;
        long newestSeq = -1;
        for (int i = 0; i < records.length(); i++) {
            JSONObject rec = records.optJSONObject(i);
            JSONObject ev = rec == null ? null : rec.optJSONObject("event");
            if (ev == null) continue;
            long seq = rec.optLong("seq", -1);
            if (lastSeq != null && seq >= 0 && seq <= lastSeq[0]) continue;
            String type = ev.optString("type", "");
            String surfaceOp = ev.optString("surfaceOp", "");
            JSONObject data = ev.optJSONObject("data");

            if ("assistant/message".equals(type)) {
                String t = textOf(data);
                if (t.trim().length() > 0) {
                    if (seq < 0) {
                        // 没有序号时，倒序的第一条就是最新的
                        if (newestText == null) newestText = t;
                    } else if (seq > newestSeq) {
                        newestSeq = seq;
                        newestText = t;
                    }
                }
                if (sink != null) {
                    String call = callOf(data);
                    if (call.length() > 0) sink.onStep("⚙ 调用工具 " + call);
                }
            } else if ("approval/asked".equals(type)) {
                String tn = data == null ? "" : data.optString("toolName", "");
                if (tn.length() > 0) approvalTool[0] = tn;
                if (sink != null && tn.length() > 0) sink.onApproval(tn);
            } else if ("tool/call".equals(type) && sink != null) {
                String nm = nameOf(data);
                if (nm.length() > 0) sink.onStep("⚙ 调用工具 " + nm);
            } else if ("tool/result".equals(type) && sink != null) {
                String nm = nameOf(data);
                if (nm.length() > 0) sink.onStep("✓ " + nm + " 完成");
            } else if ("assistant/live-chunk".equals(type)) {
                String t = data == null ? "" : data.optString("text", "");
                if (t.length() > 0 && sink != null) sink.onText(t);
            }
        }
        if (newestText != null) {
            acc.setLength(0);
            acc.append(newestText);
            if (lastSeq != null && newestSeq >= 0) lastSeq[0] = newestSeq;
            grew = true;
        }
        return grew;
    }

    /** 助手消息正文：data.message.content 里 type=text 的块拼起来。 */
    private static String textOf(JSONObject data) {
        if (data == null) return "";
        JSONObject msg = data.optJSONObject("message");
        if (msg == null) return "";
        JSONArray blocks = msg.optJSONArray("content");
        if (blocks == null) {
            String s = msg.optString("text", "");
            return s == null ? "" : s;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < blocks.length(); i++) {
            JSONObject b = blocks.optJSONObject(i);
            if (b == null) continue;
            String k = b.optString("type", "");
            if ("reasoning".equals(k) || "thinking".equals(k) || "analysis".equals(k)
                    || "reasoning_text".equals(k)) {
                String rt = b.optString("text", "");
                if (rt.length() == 0) rt = b.optString("reasoning", "");
                if (rt.length() > 0) {
                    String prev = reasoningAcc;
                    if (prev == null) prev = "";
                    if (prev.length() < 20000) reasoningAcc = prev + rt;
                }
                continue;
            }
            if ("text".equals(k) || "output_text".equals(k)) {
                String t = b.optString("text", "");
                if (t.length() > 0) {
                    if (sb.length() > 0) sb.append('\n');
                    sb.append(t);
                }
            }
        }
        return sb.toString();
    }

    private static String callOf(JSONObject data) {
        if (data == null) return "";
        JSONObject msg = data.optJSONObject("message");
        JSONArray blocks = msg == null ? null : msg.optJSONArray("content");
        if (blocks == null) return "";
        for (int i = 0; i < blocks.length(); i++) {
            JSONObject b = blocks.optJSONObject(i);
            if (b == null) continue;
            String k = b.optString("type", "");
            if (k.contains("tool")) {
                String nm = b.optString("name", b.optString("toolName", ""));
                if (nm.length() > 0) return nm;
            }
        }
        return "";
    }

    private static String nameOf(JSONObject data) {
        if (data == null) return "";
        String nm = data.optString("name", "");
        if (nm.length() == 0) {
            JSONObject tool = data.optJSONObject("tool");
            nm = tool == null ? "" : tool.optString("name", "");
        }
        return nm;
    }

    // ---------- 小工具 ----------

    private static String readAll(InputStream in) throws IOException {
        if (in == null) return "";
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        try {
            while ((n = in.read(buf)) > 0) {
                bo.write(buf, 0, n);
                if (bo.size() > 4 * 1024 * 1024) break;
            }
        } finally {
            try {
                in.close();
            } catch (Throwable ignored) {
            }
        }
        return new String(bo.toByteArray(), "UTF-8");
    }

    private static void drain(HttpURLConnection c) {
        try {
            InputStream in = c.getResponseCode() == 200 ? c.getInputStream() : c.getErrorStream();
            readAll(in);
        } catch (Throwable ignored) {
        }
    }

    private static String cut(String s, int n) {
        if (s == null) return "";
        s = s.replace('\n', ' ').trim();
        return s.length() <= n ? s : s.substring(0, n) + "…";
    }

    /** 只读地把引擎记忆列出来（给"鱼鱼的记忆（引擎共用）"用）。 */
    public static List<String> readEngineMemory(Context c) {
        List<String> out = new ArrayList<String>();
        try {
            java.io.File f = new java.io.File(LocalEngine.get(c).dshHomeDir(), "memory/memories.json");
            if (!f.isFile()) return out;
            java.io.BufferedReader r = new java.io.BufferedReader(
                    new java.io.InputStreamReader(new java.io.FileInputStream(f), "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) sb.append(line);
            r.close();
            JSONObject o = new JSONObject(sb.toString());
            JSONArray arr = o.optJSONArray("entries");
            if (arr == null) return out;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject e = arr.optJSONObject(i);
                if (e == null) continue;
                String t = e.optString("content", e.optString("text", ""));
                if (t != null && t.trim().length() > 0) out.add(t.trim());
            }
        } catch (Throwable ignored) {
        }
        return out;
    }
}
