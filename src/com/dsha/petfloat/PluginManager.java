package com.dsha.petfloat;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;

import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * dsh 插件安装/管理核心。
 *
 * 安装落点：<rootfs>/opt/dsh/node_modules/<pkg>（与 5.17 已验证路径一致，绝对路径方案）。
 * patch 文件：<rootfs>/root/.dsh/cordis.patch.yml（home 级层，对 web profile 生效）。
 * 所有下载/解压/复制/patch 改写/引擎重启均在后台线程；回调在后台线程，UI 自行 runOnUiThread。
 *
 * 本轮不实现 profile 正规路径、不调用 pnpm、不写 profile package.json。
 */
public class PluginManager {

    public interface Listener {
        /** 进度回调；percent < 0 表示不确定。 */
        void onStage(String text, int percent);
        /** patch 已写入、变更已生效（此时可立即刷新列表）。 */
        void onCommitted();
        /** 结束回调；ok=true 成功，message 为可读中文，detail 为日志尾部/补充。 */
        void onFinished(boolean ok, String message, String detail);
    }

    /** 内置推荐插件 id。 */
    public static final String BUILTIN_ID = "pet-memory";

    private static final String PREFS = "petfloat";
    private static final String KEY_API = "wb_h_key";
    private static final String SOURCE_FILE = "plugin-sources.json";
    private static final String MEMORY_DIR = "memory";
    /** 用户层 patch（可管理插件都在这里）。 */
    private static final String PATCH_NAME = "cordis.patch.yml";
    /** 运行时内置 patch（只读，展示系统内置插件）。 */
    private static final String SYSTEM_PATCH_PATH = "etc/dsh-app/dsh-web.patch.yml";

    private final Context app;

    public PluginManager(Context c) {
        this.app = c.getApplicationContext();
    }

    public static PluginManager get(Context c) {
        return new PluginManager(c);
    }

    /** 已安装插件条目。唯一权威来源是 patch 文件里的 insert / override / inline 条目。 */
    public static class Entry {
        public String id;
        /** patch 里声明的 name：guest 绝对路径、包名或 cordis:group。 */
        public String name;
        /** 从 package.json 读到的真实版本；读不到显示 "—"。 */
        public String version = "—";
        /** 从 package.json 读到的描述；可能为空。 */
        public String description = "";
        public String main = "lib/index.js";
        /** 解析出的包目录（宿主侧 File）；无法解析时为空。 */
        public File dir;
        /** patch 中存在 insert 条目。 */
        public boolean inserted;
        /** 存在 disabled: true（override 或 inline）。 */
        public boolean disabled;
        /** disabled 是否可判定（!!js 表达式等视为不可判定）。 */
        public boolean disabledKnown = true;
        /** 由 /etc/dsh-app/dsh-web.patch.yml 提供，只读、不可卸载。 */
        public boolean systemBuiltin;
        /** 来源：内置 / 本地文件 / URL / 手动 / 系统内置。 */
        public String source = "手动";
        /** 是否存在该插件的 dsh home 数据目录（仅记忆类判定）。 */
        public boolean hasMemoryData;
    }

    // ==================== 路径 ====================

    private LocalEngine engine() {
        return LocalEngine.get(app);
    }

    private File nodeModulesDir() {
        return engine().nodeModulesDir();
    }

    private File dshHomeDir() {
        return engine().dshHomeDir();
    }

    private File patchFile() {
        return new File(dshHomeDir(), "cordis.patch.yml");
    }

    private File sourceFile() {
        return new File(dshHomeDir(), SOURCE_FILE);
    }

    private File memoryDataDir() {
        return new File(dshHomeDir(), MEMORY_DIR);
    }

    /** 包目标目录（scoped 名 @scope/pkg 保留两级）。 */
    private File targetDir(String id) {
        return new File(nodeModulesDir(), id);
    }

    /** patch name 用 guest 内绝对路径（proot rootfs 为根），沿用 5.17 已验证写法。 */
    private String guestAbsName(String id, String main) {
        return "/opt/dsh/node_modules/" + id + "/" + main;
    }

    /** 插件在设备内（guest，proot 内可见）的包目录路径；用于详情展示与原生页粘贴。 */
    public String guestPathOf(Entry e) {
        return guestPathOf(e, engine().rootfsDir());
    }

    static String guestPathOf(Entry e, File rootfs) {
        if (e == null) return "-";
        if (e.dir != null && rootfs != null) {
            String base = rootfs.getAbsolutePath() + File.separator;
            String abs = e.dir.getAbsolutePath();
            if (abs.startsWith(base)) return "/" + abs.substring(base.length());
        }
        String n = e.name == null ? "" : e.name.trim();
        if (n.startsWith("/")) {
            // 挂载名通常是入口文件路径，去掉最后一段回到包目录
            if (n.endsWith(".js") || n.endsWith(".mjs") || n.endsWith(".cjs")) {
                int s = n.lastIndexOf('/');
                if (s > 0) return n.substring(0, s);
            }
            return n;
        }
        return "/opt/dsh/node_modules/" + e.id;
    }

    // ==================== 列表（patch 驱动） ====================

    /**
     * 用户层插件列表：唯一数据源是 <dshHome>/cordis.patch.yml 里的 insert/override 条目。
     * node_modules 只用来读 package.json 补版本/描述，绝不反过来枚举目录。
     */
    public List<Entry> listInstalled() {
        return scanUserPlugins(nodeModulesDir(), dshHomeDir(), engine().rootfsDir());
    }

    /** 运行时内置插件（/etc/dsh-app/dsh-web.patch.yml），只读展示、不可卸载。 */
    public List<Entry> listSystemPlugins() {
        return scanSystemPlugins(engine().rootfsDir());
    }

    /** 纯函数版本，便于脱离 Android 环境自检（不依赖 Context）。 */
    static List<Entry> scanUserPlugins(File nodeModules, File dshHome, File rootfs) {
        List<Entry> out = new ArrayList<Entry>();
        Map<String, String> sources = readSources(dshHome == null ? null : new File(dshHome, SOURCE_FILE));
        List<PatchItem> items = parsePatchItems(readPatchLines(
                dshHome == null ? null : new File(dshHome, PATCH_NAME)));
        for (PatchItem it : items) {
            Entry e = buildEntry(it, rootfs, nodeModules);
            if (e == null) continue;
            String src = sources.get(e.id);
            e.source = src != null ? src : (BUILTIN_ID.equals(e.id) ? "内置" : "手动");
            e.hasMemoryData = BUILTIN_ID.equals(e.id) && dshHome != null
                    && new File(dshHome, MEMORY_DIR).isDirectory();
            out.add(e);
        }
        return out;
    }

    /** 纯函数版本：系统内置 patch（只读）。 */
    static List<Entry> scanSystemPlugins(File rootfs) {
        List<Entry> out = new ArrayList<Entry>();
        if (rootfs == null) return out;
        List<PatchItem> items = parsePatchItems(readPatchLines(new File(rootfs, SYSTEM_PATCH_PATH)));
        for (PatchItem it : items) {
            Entry e = buildEntry(it, rootfs, new File(rootfs, "opt/dsh/node_modules"));
            if (e == null) continue;
            e.source = "系统内置";
            e.systemBuiltin = true;
            out.add(e);
        }
        return out;
    }

    private static Entry buildEntry(PatchItem it, File rootfs, File nodeModules) {
        if (it == null || !plausiblePluginId(it.id)) return null;
        Entry e = new Entry();
        e.id = it.id;
        e.name = it.name;
        e.inserted = it.inserted;
        e.disabled = it.disabled;
        e.disabledKnown = it.disabledKnown;
        resolvePkgMeta(e, rootfs, nodeModules);
        return e;
    }

    /**
     * 过滤：.bin、隐藏目录、非法 id 一律不进列表。调用方只喂 patch 条目，
     * 所以 node_modules 里未被 patch 引用的依赖天然不会出现。
     */
    static boolean plausiblePluginId(String id) {
        if (id == null) return false;
        String s = id.trim();
        if (s.length() == 0 || s.length() > 96) return false;
        if (s.startsWith(".") || s.equals("bin") || s.equals("node_modules")) return false;
        if (s.contains("..") || s.contains("\\") || s.contains(":")) return false;
        return s.indexOf(' ') < 0;
    }

    /** 用 patch 里的 name 反查包目录 → package.json → 版本 / 描述 / main。 */
    private static void resolvePkgMeta(Entry e, File rootfs, File nodeModules) {
        String n = e.name == null ? "" : e.name.trim();
        File dir = null;
        if (n.length() > 0 && !n.startsWith("cordis:")) {
            if (n.startsWith("/") && rootfs != null) {
                dir = findPkgDir(new File(rootfs, n.substring(1)), rootfs);
            } else if (!n.contains("..") && !n.startsWith("-") && nodeModules != null) {
                File cand = new File(nodeModules, n);
                if (cand.isDirectory()) dir = cand;
            }
        }
        e.dir = dir;
        if (dir == null) return;
        File pj = new File(dir, "package.json");
        if (!pj.isFile()) return;
        try {
            Meta m = readMeta(pj);
            if (m.version != null && m.version.length() > 0 && !"未知版本".equals(m.version)) {
                e.version = m.version;
            }
            if (m.description != null) e.description = m.description;
            if (m.main != null && m.main.length() > 0) e.main = m.main;
        } catch (IOException ignored) { }
    }

    /** 从入口文件/目录向上找最近的 package.json 所在目录（最多 4 层，且必须仍在 rootfs 内）。 */
    private static File findPkgDir(File start, File rootfs) {
        File cur = start;
        for (int i = 0; i < 4 && cur != null; i++) {
            if (!lexicallyUnder(cur, rootfs)) return null;
            if (new File(cur, "package.json").isFile()) return cur;
            cur = cur.getParentFile();
        }
        return null;
    }

    private static boolean lexicallyUnder(File child, File rootfs) {
        if (child == null || rootfs == null) return false;
        String p = rootfs.getAbsolutePath();
        String c = child.getAbsolutePath();
        return c.equals(p) || c.startsWith(p + File.separator);
    }

    // ==================== 安装入口（后台线程） ====================

    /** 安装内置 pet-memory 包。 */
    public void installBuiltin(final Listener cb) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    // 5.17 时代自动铺进去的旧单文件版会挡住 dsh 的包解析（not-bundle），
                    // 装之前先识别并备份清理，避免"装不进去"。
                    String backupNote = cleanupLegacyBuiltin(cb);
                    File stage = new File(app.getCacheDir(), "plugins/builtin-" + UUID.randomUUID());
                    stage.mkdirs();
                    copyAsset("plugins/pet-memory/package.json", new File(stage, "package.json"));
                    File lib = new File(stage, "lib");
                    lib.mkdirs();
                    copyAsset("plugins/pet-memory/lib/index.js", new File(lib, "index.js"));
                    copyAsset("plugins/pet-memory/lib/memory-core.js", new File(lib, "memory-core.js"));
                    installPkg(stage, "内置", backupNote, cb);
                } catch (Throwable t) {
                    fail(cb, "内置插件铺设失败", t);
                }
            }
        }).start();
    }

    /** 兜底修复：把 pet-draw 的加载条目和目录彻底清掉（装坏了也能救回引擎）。 */
    public void removeDraw(final Listener cb) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    File patch = patchFile();
                    if (patch.exists()) {
                        List<String> lines = readPatchLines(patch);
                        removeInsertBlock(lines, "pet-draw");
                        removeOverrideRow(lines, "pet-draw");
                        cleanupInsertHeader(lines);
                        writePatchLines(patch, lines);
                    }
                    File dir = targetDir("pet-draw");
                    if (dir.isDirectory() && isWithin(nodeModulesDir(), dir)) deleteRec(dir);
                    try { if (cb != null) cb.onFinished(true, "生图插件已清理", null); } catch (Throwable ignored) {}
                } catch (Throwable t) {
                    if (cb != null) fail(cb, "清理生图插件失败", t);
                }
            }
        }).start();
    }

    /** 安装内置 pet-draw（生图插件，原生和桌宠共用）。 */
    public void installDraw(final Listener cb) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    File stage = new File(app.getCacheDir(), "plugins/draw-" + UUID.randomUUID());
                    File lib = new File(stage, "lib");
                    lib.mkdirs();
                    copyAsset("plugins/pet-draw/package.json", new File(stage, "package.json"));
                    copyAsset("plugins/pet-draw/lib/index.js", new File(lib, "index.js"));
                    installPkg(stage, "内置", null, cb);
                } catch (Throwable t) {
                    fail(cb, "生图插件铺设失败", t);
                }
            }
        }).start();
    }

    /** 从 SAF 选取的本地文件安装。 */
    public void installFromUri(final Uri uri, final Listener cb) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                File tmp = null;
                try {
                    cb.onStage("正在读取本地文件…", -1);
                    tmp = new File(app.getCacheDir(), "plugins/uri-" + UUID.randomUUID() + ".bin");
                    tmp.getParentFile().mkdirs();
                    copyUriToFile(uri, tmp);
                    File root = stageFromArchive(tmp, cb);
                    installPkg(root, "本地文件", null, cb);
                } catch (Throwable t) {
                    fail(cb, "本地文件安装失败", t);
                } finally {
                    if (tmp != null) tmp.delete();
                }
            }
        }).start();
    }

    /** 从 URL 下载并安装。 */
    public void installFromUrl(final String urlStr, final Listener cb) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                File tmp = null;
                try {
                    String u = urlStr == null ? "" : urlStr.trim();
                    if (u.length() == 0) throw new IOException("请输入插件包地址");
                    cb.onStage("正在下载…", 0);
                    tmp = new File(app.getCacheDir(), "plugins/url-" + UUID.randomUUID() + ".bin");
                    tmp.getParentFile().mkdirs();
                    String contentType = downloadToFile(u, tmp, cb);
                    File root = stageFromArchive(tmp, contentType, cb);
                    installPkg(root, "URL", null, cb);
                } catch (Throwable t) {
                    fail(cb, "URL 安装失败", t);
                } finally {
                    if (tmp != null) tmp.delete();
                }
            }
        }).start();
    }

    // ==================== 启停 / 卸载 ====================

    /** 启用/禁用；变更后若引擎在跑则重启。 */
    public void setEnabled(final String id, final boolean enabled, final Listener cb) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    File patch = patchFile();
                    List<String> lines = readPatchLines(patch);
                    if (!hasPatchRecord(lines, id)) {
                        throw new IOException("cordis.patch.yml 里没有「" + id + "」的加载条目，无法切换状态");
                    }
                    if (enabled) {
                        removeOverrideRow(lines, id);
                        removeInlineDisabled(lines, id);
                    } else {
                        addOverrideDisabled(lines, id);
                    }
                    writePatchLines(patch, lines);
                    cb.onCommitted();
                    restartIfNeeded(cb, enabled ? "已启用，插件将在引擎重启后加载" : "已禁用，插件将在引擎重启后停止");
                } catch (Throwable t) {
                    fail(cb, "切换状态失败", t);
                }
            }
        }).start();
    }

    /** 卸载；keepData=false 时同时删除该插件 dsh home 数据目录（仅限 .dsh 之下）。 */
    public void uninstall(final String id, final boolean keepData, final Listener cb) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    // 安全闸 1：id 必须是合法包名（挡住 .bin / ../ 之类）
                    if (!validPkgName(id)) throw new IOException("插件 id 非法，已拒绝卸载：" + id);
                    // 安全闸 2：只允许卸载 patch 里有记录的条目（共享依赖永远进不来）
                    File patch = patchFile();
                    List<String> lines = readPatchLines(patch);
                    if (!hasPatchRecord(lines, id)) {
                        throw new IOException("cordis.patch.yml 里没有「" + id
                                + "」的加载条目，已拒绝卸载（不会动 node_modules 里的共享依赖）");
                    }
                    removeInsertBlock(lines, id);
                    removeOverrideRow(lines, id);
                    cleanupInsertHeader(lines);
                    writePatchLines(patch, lines);

                    // 只删该插件自己的目录，且必须在 node_modules 之内
                    File dir = targetDir(id);
                    if (dir.isDirectory() && isWithin(nodeModulesDir(), dir)) {
                        deleteRec(dir);
                        // scoped 包卸载后若父目录已空，顺手清掉空壳（不影响共享依赖）
                        File parent = dir.getParentFile();
                        if (parent != null && parent.getName().startsWith("@")
                                && isWithin(nodeModulesDir(), parent)) {
                            File[] kids = parent.listFiles();
                            if (kids == null || kids.length == 0) parent.delete();
                        }
                    }

                    if (!keepData) {
                        File mem = memoryDataDir();
                        File home = dshHomeDir();
                        if (mem.isDirectory() && isWithin(home, mem)) {
                            deleteRec(mem);
                        }
                    }
                    removeSource(id);
                    restartIfNeeded(cb, "已卸载" + (keepData ? "，记忆数据已保留" : "，记忆数据已一并删除"));
                } catch (Throwable t) {
                    fail(cb, "卸载失败", t);
                }
            }
        }).start();
    }

    // ==================== 安装管线 ====================

    private void installPkg(File pkgRoot, String source, String note, Listener cb) throws Exception {
        cb.onStage("正在校验插件包…", -1);
        File pkgJson = new File(pkgRoot, "package.json");
        if (!pkgJson.isFile()) throw new IOException("包内缺少 package.json");
        Meta m = readMeta(pkgJson);
        if (!validPkgName(m.id)) throw new IOException("package.json 的 name 非法：" + m.id);
        File entry = new File(pkgRoot, m.main);
        if (!entry.isFile()) throw new IOException("入口文件缺失：" + m.main);

        // dsh 0.2.2-rc.1 的工具 schema 只接受 required: true（或不写），
        // required: false 会让插件挂载直接失败，装进去也没用，所以先拦住。
        String badSchema = findIllegalSchemaIn(pkgRoot, m.main);
        if (badSchema != null) {
            throw new IOException("插件参数 schema 不合规，已在 dsh 0.2.2 上会导致挂载失败：\n" + badSchema
                    + "\n（JsonSchemaError: unsupported JSON schema: parameters.kind.required must be true when present）"
                    + "\n请让插件作者删掉 required: false（可选参数直接省略该字段），本页没有安装它。");
        }

        File target = targetDir(m.id);
        cb.onStage("正在复制插件文件…", -1);
        deleteRec(target);
        target.mkdirs();
        copyDir(pkgRoot, target);

        File entryAfter = new File(target, m.main);
        if (!entryAfter.isFile()) throw new IOException("复制后入口文件缺失：" + m.main);

        // 写 patch insert 条目
        File patch = patchFile();
        List<String> lines = readPatchLines(patch);
        removeInsertBlock(lines, m.id);
        removeOverrideRow(lines, m.id);
        addInsertEntry(lines, m.id, guestAbsName(m.id, m.main), builtinConfig(m.id));
        writePatchLines(patch, lines);
        putSource(m.id, source);
        cb.onStage("加载条目已写入，正在重启引擎…", -1);
        cb.onCommitted();   // 列表立刻刷新，此时已可显示"已启用"

        String okMsg = "插件「" + m.id + "」安装成功";
        if (note != null && note.length() > 0) okMsg += "；" + note;
        restartIfNeeded(cb, okMsg);
    }

    /** 内置 pet-memory 固定 config；通用插件不写 config。 */
    private Map<String, Object> builtinConfig(String id) {
        if (BUILTIN_ID.equals(id)) {
            Map<String, Object> cfg = new HashMap<String, Object>();
            cfg.put("injectLimit", 8);
            cfg.put("injectChars", 1200);
            cfg.put("injectEnabled", true);
            return cfg;
        }
        return null;
    }

    // ==================== 旧版残留清理 ====================

    /**
     * 安装内置 pet-memory 前，识别 5.17 时代自动铺进去的旧版残留
     * （单文件、无 package.json，或有 package.json 但没有 dsh.bundle）。
     * 命中则：整目录备份到 <dshHome>/pet-memory-install/backup/<时间戳>/，
     * patch 原文一起备份，并从 home 级 patch 里摘掉指向它的条目。
     *
     * @return 备份目录的 guest 路径（用于结果区告知用户）；没有残留返回 null。
     */
    private String cleanupLegacyBuiltin(Listener cb) throws IOException {
        File dir = targetDir(BUILTIN_ID);
        if (!isLegacyBuiltinDir(dir)) return null;
        cb.onStage("发现旧版残留，正在备份并清理…", -1);
        String ts = new java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US)
                .format(new java.util.Date());
        File backup = prepareLegacyBackup(nodeModulesDir(), dshHomeDir(), ts);
        if (backup == null) return null;
        return "旧版残留已备份到 " + guestPathFor(backup)
                + "（原 patch 全文在同一目录的 cordis.patch.yml.bak）";
    }

    /**
     * 纯文件操作版的残留清理（可脱离 Android 自检）：
     * 备份旧目录 + patch 原文 → 删除旧目录 → 从 patch 摘掉 pet-memory 相关条目。
     * 没有残留返回 null。
     */
    static File prepareLegacyBackup(File nodeModules, File dshHome, String ts) throws IOException {
        if (nodeModules == null || dshHome == null) return null;
        File dir = new File(nodeModules, BUILTIN_ID);
        if (!isLegacyBuiltinDir(dir)) return null;

        File backup = new File(new File(dshHome, "pet-memory-install/backup"), ts);
        backup.mkdirs();
        if (!backup.isDirectory()) throw new IOException("备份目录创建失败：" + backup.getAbsolutePath());

        File keep = new File(backup, BUILTIN_ID);
        copyDir(dir, keep);
        if (!keep.isDirectory()) throw new IOException("旧版目录备份失败：" + backup.getAbsolutePath());

        File patch = new File(dshHome, PATCH_NAME);
        if (patch.isFile()) {
            copyFile(patch, new File(backup, "cordis.patch.yml.bak"));
        }

        deleteRec(dir);

        // 摘掉 patch 里指向 pet-memory 的条目（override 行与包含它的 insert 块）
        List<String> lines = readPatchLines(patch);
        List<String> ids = new ArrayList<String>();
        ids.add(BUILTIN_ID);
        for (PatchItem it : parsePatchItems(lines)) {
            if (it.id == null || BUILTIN_ID.equals(it.id)) continue;
            if (it.name != null && it.name.contains("/opt/dsh/node_modules/pet-memory")) {
                ids.add(it.id);
            }
        }
        for (String id : ids) {
            removeInsertBlock(lines, id);
            removeOverrideRow(lines, id);
        }
        cleanupInsertHeader(lines);
        writePatchLines(patch, lines);
        return backup;
    }

    /** 是否是 5.17 时代那种会被 dsh 判成 not-bundle 的旧残留。 */
    static boolean isLegacyBuiltinDir(File dir) {
        if (dir == null || !dir.isDirectory()) return false;
        File pkgJson = new File(dir, "package.json");
        if (!pkgJson.isFile()) return true;                 // 单文件版：没有 package.json
        try {
            JSONObject o = new JSONObject(readText(pkgJson));
            JSONObject dsh = o.optJSONObject("dsh");
            JSONObject bundle = dsh == null ? null : dsh.optJSONObject("bundle");
            String patchRel = bundle == null ? "" : bundle.optString("patch", "");
            if (patchRel == null || patchRel.length() == 0) return true;   // 缺 dsh.bundle
        } catch (Throwable t) {
            return true;                                   // package.json 坏了也算残留
        }
        // 单文件版特征：只有 lib/index.js，没有拆出来的 memory-core.js
        if (new File(dir, "lib/index.js").isFile() && !new File(dir, "lib/memory-core.js").isFile()) return true;
        // 更老的写法：根目录 index.js
        if (new File(dir, "index.js").isFile() && !new File(dir, "lib").isDirectory()) return true;
        return false;
    }

    // ==================== schema 自检 ====================

    /** dsh 0.2.2 只接受 required: true；出现 false/"false"/0 都会挂载失败。 */
    private static final Pattern REQUIRED_FALSE =
            Pattern.compile("required\\s*:\\s*(false|'false'|\"false\"|0)\\b");

    /** 扫描包内入口与 lib 下的 js，返回第一条违规描述（含文件名与行号）；全部合规返回 null。 */
    static String findIllegalSchemaIn(File pkgRoot, String main) {
        if (pkgRoot == null) return null;
        List<File> files = new ArrayList<File>();
        files.add(new File(pkgRoot, main));
        collectJs(new File(pkgRoot, "lib"), files, 0);
        for (File f : files) {
            String hit = findIllegalSchema(f);
            if (hit != null) return hit;
        }
        return null;
    }

    /** 单文件检查：跳过注释行，避免把说明文字里的示例当成违规。 */
    static String findIllegalSchema(File f) {
        if (f == null || !f.isFile()) return null;
        if (f.length() > 2L * 1024 * 1024) return null;
        BufferedReader br = null;
        try {
            br = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8));
            String l;
            int ln = 0;
            while ((l = br.readLine()) != null) {
                ln++;
                String t = l.trim();
                if (t.startsWith("//") || t.startsWith("*") || t.startsWith("/*") || t.startsWith("*/")) continue;
                if (REQUIRED_FALSE.matcher(l).find()) {
                    return f.getName() + " 第 " + ln + " 行出现 required: false";
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (br != null) { try { br.close(); } catch (IOException ignored) { } }
        }
        return null;
    }

    private static void collectJs(File dir, List<File> out, int depth) {
        if (dir == null || !dir.isDirectory() || depth > 2) return;
        File[] kids = dir.listFiles();
        if (kids == null) return;
        for (File k : kids) {
            if (k.isDirectory()) collectJs(k, out, depth + 1);
            else if (k.getName().toLowerCase().endsWith(".js") || k.getName().toLowerCase().endsWith(".mjs")) {
                out.add(k);
            }
        }
    }

    // ==================== dsh 加载错误提取 ====================

    /** 这几类字样说明插件没被 dsh 正常挂载，必须原文回传给用户。 */
    private static final String[] DIAG_MARKERS = {
            "JsonSchemaError", "unsupported JSON schema", "did not activate",
            "not-bundle", "fiberPhase", "failed to load", "Cannot find module"
    };

    /** 从引擎 stdout 里挑出最近的加载报错行（最多 8 行，去重，按出现顺序）。 */
    static List<String> diagnosticsFrom(String log) {
        List<String> hits = new ArrayList<String>();
        if (log == null || log.length() == 0) return hits;
        String[] lines = log.split("\n");
        for (int i = lines.length - 1; i >= 0; i--) {
            String l = lines[i];
            if (l == null || l.length() == 0) continue;
            boolean hit = false;
            for (String m : DIAG_MARKERS) { if (l.contains(m)) { hit = true; break; } }
            if (!hit) continue;
            String t = l.trim();
            if (t.length() > 280) t = t.substring(0, 280) + "…";
            if (!hits.contains(t)) hits.add(0, t);
            if (hits.size() >= 8) break;
        }
        return hits;
    }

    private String diagnosticsText() {
        List<String> lines = diagnosticsFrom(engine().lastLog());
        if (lines.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (String l : lines) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(l);
        }
        return sb.toString();
    }

    /** 宿主目录 → guest 路径（用于把备份目录地址告诉用户）。 */
    private String guestPathFor(File host) {
        File rootfs = engine().rootfsDir();
        if (host == null || rootfs == null) return "-";
        String base = rootfs.getAbsolutePath() + File.separator;
        String abs = host.getAbsolutePath();
        return abs.startsWith(base) ? "/" + abs.substring(base.length()) : abs;
    }

    static void copyFile(File src, File dst) throws IOException {
        dst.getParentFile().mkdirs();
        copyStream(new FileInputStream(src), dst);
    }

    // ==================== 解压 ====================

    private File stageFromArchive(File bin, Listener cb) throws Exception {
        return stageFromArchive(bin, null, cb);
    }

    private File stageFromArchive(File bin, String contentType, Listener cb) throws Exception {
        String name = bin.getName().toLowerCase();
        String ct = contentType == null ? "" : contentType.toLowerCase();
        boolean isZip = name.endsWith(".zip") || ct.contains("zip");
        boolean isTgz = name.endsWith(".tgz") || name.endsWith(".tar.gz")
                || ct.contains("gzip") || ct.contains("tar");
        if (!isZip && !isTgz) {
            throw new IOException("请提供 .zip / .tgz / .tar.gz 插件包地址");
        }
        File root = new File(app.getCacheDir(), "plugins/root-" + UUID.randomUUID());
        root.mkdirs();
        cb.onStage("正在解压…", -1);
        if (isZip) extractZip(bin, root);
        else extractTgz(bin, root);
        return locatePkgRoot(root);
    }

    private File locatePkgRoot(File root) throws IOException {
        if (new File(root, "package.json").isFile()) return root;
        File[] subs = root.listFiles();
        File candidate = null;
        int count = 0;
        if (subs != null) {
            for (File f : subs) {
                if (f.isDirectory() && new File(f, "package.json").isFile()) {
                    candidate = f;
                    count++;
                }
            }
        }
        if (count == 1) return candidate;
        throw new IOException("压缩包内未找到 package.json（可能带了多层目录）");
    }

    private void extractZip(File bin, File dest) throws IOException {
        ZipInputStream zin = new ZipInputStream(new BufferedInputStream(new FileInputStream(bin)));
        ZipEntry ze;
        while ((ze = zin.getNextEntry()) != null) {
            String n = ze.getName();
            File out = safeResolve(dest, n);
            if (ze.isDirectory()) {
                out.mkdirs();
            } else {
                out.getParentFile().mkdirs();
                copyStream(zin, out);
            }
            zin.closeEntry();
        }
        zin.close();
    }

    private void extractTgz(File bin, File dest) throws IOException {
        GZIPInputStream gz = new GZIPInputStream(new BufferedInputStream(new FileInputStream(bin)));
        TarReader tar = new TarReader(gz);
        TarReader.Entry e;
        while ((e = tar.next()) != null) {
            File out = safeResolve(dest, e.name);
            if (e.type == '5') {
                out.mkdirs();
                tar.skipEntry();
            } else if (e.type == '0' || e.type == '\0') {
                out.getParentFile().mkdirs();
                tar.writeTo(out);
            } else {
                // 符号链接/硬链接/设备等：跳过其数据块，避免后续条目错位
                tar.skipEntry();
            }
        }
        gz.close();
    }

    /** 防 zip slip：规范化后必须位于 dest 之内。 */
    private File safeResolve(File dest, String name) throws IOException {
        if (name == null || name.length() == 0) throw new IOException("压缩包条目名为空");
        if (name.startsWith("/") || name.startsWith("\\")) throw new IOException("拒绝绝对路径条目：" + name);
        File f = new File(dest, name);
        File destCanon = dest.getCanonicalFile();
        File fCanon = f.getCanonicalFile();
        if (!fCanon.getPath().startsWith(destCanon.getPath() + File.separator)
                && !fCanon.equals(destCanon)) {
            throw new IOException("拒绝越界条目：" + name);
        }
        return fCanon;
    }

    // ==================== package.json 校验 ====================

    private static class Meta {
        String id;
        String version;
        String main;
        String description;
    }

    private static Meta readMeta(File pkgJson) throws IOException {
        String text = readText(pkgJson);
        JSONObject o;
        try {
            o = new JSONObject(text);
        } catch (Exception e) {
            throw new IOException("package.json 不是合法 JSON：" + e.getMessage());
        }
        Meta m = new Meta();
        m.id = o.optString("name", "");
        m.version = o.optString("version", "");
        m.main = o.optString("main", "lib/index.js");
        m.description = o.optString("description", "");
        if (m.id.length() == 0) throw new IOException("package.json 缺少 name");
        if (m.version.length() == 0) m.version = "未知版本";
        if (m.main.length() == 0) m.main = "lib/index.js";
        if (m.main.startsWith("/") || m.main.contains("..") || m.main.contains("\\")) {
            throw new IOException("main 路径非法：" + m.main);
        }
        return m;
    }

    private boolean validPkgName(String n) {
        if (n == null || n.length() == 0) return false;
        String[] parts = n.split("/");
        if (parts.length > 2) return false;
        for (String p : parts) {
            if (p.length() == 0 || p.equals(".") || p.equals("..")) return false;
            if (!p.matches("[A-Za-z0-9._-]+")) return false;
        }
        if (parts.length == 2 && !parts[0].startsWith("@")) return false;
        return true;
    }

    // ==================== patch 行级编辑 ====================

    // ==================== patch 条目解析（唯一插件定义来源） ====================

    /** patch 里的一条挂载记录。 */
    static class PatchItem {
        String id;
        String name;
        boolean inserted;
        boolean disabled;
        boolean disabledKnown = true;
    }

    /**
     * 只解析顶层结构：顶层 override 行（"- id: X"）与 "- insert:" 下的条目列表。
     * insert 条目内部的 config / plugins 子树（缩进更深）一律忽略，避免把 preset 内部
     * 组件当成独立插件列出来。
     */
    static List<PatchItem> parsePatchItems(List<String> lines) {
        Map<String, PatchItem> byId = new java.util.LinkedHashMap<String, PatchItem>();
        boolean inInsert = false;
        int entryIndent = -1;
        PatchItem cur = null;
        PatchItem top = null;
        for (int i = 0; i < lines.size(); i++) {
            String raw = lines.get(i);
            if (raw == null) continue;
            int indent = 0;
            while (indent < raw.length() && raw.charAt(indent) == ' ') indent++;
            String t = raw.trim();
            if (t.length() == 0 || t.startsWith("#")) continue;

            if (indent == 0 && t.startsWith("- insert:")) {
                inInsert = true;
                entryIndent = -1;
                cur = null;
                top = null;
                continue;
            }
            if (!inInsert) {
                if (indent == 0 && t.startsWith("- id:")) {
                    String id = valueAfter(t, "id:");
                    if (id != null && id.length() > 0) top = getOrCreate(byId, id);
                } else if (top != null && indent > 0 && t.startsWith("disabled:")) {
                    int v = parseBoolish(valueAfter(t, "disabled:"));
                    top.disabled = v == 1;
                    top.disabledKnown = v != -1;
                }
                continue;
            }
            // insert 段
            if (indent == 0) { // 回到顶层
                if (t.startsWith("- id:")) {
                    String id = valueAfter(t, "id:");
                    if (id != null && id.length() > 0) top = getOrCreate(byId, id);
                }
                inInsert = false;
                cur = null;
                continue;
            }
            if (t.startsWith("- id:")) {
                // 容忍手写 patch 的 2/4 空格混排：只要不比条目缩进深太多，就当作新条目；
                // 更深的 config.plugins 子树才算"内部组件"，跳过。
                if (entryIndent < 0 || indent <= entryIndent + 2) {
                    if (entryIndent < 0 || indent < entryIndent) entryIndent = indent;
                    String id = valueAfter(t, "id:");
                    if (id != null && id.length() > 0) {
                        cur = getOrCreate(byId, id);
                        cur.inserted = true;
                    }
                }
                continue;
            }
            if (cur != null && indent >= entryIndent + 2 && indent < entryIndent + 4) {
                if (t.startsWith("name:")) {
                    String v = valueAfter(t, "name:");
                    if (v != null) cur.name = v;
                } else if (t.startsWith("disabled:")) {
                    int v = parseBoolish(valueAfter(t, "disabled:"));
                    cur.disabled = v == 1;
                    cur.disabledKnown = v != -1;
                }
            }
        }
        return new ArrayList<PatchItem>(byId.values());
    }

    private static PatchItem getOrCreate(Map<String, PatchItem> byId, String id) {
        PatchItem it = byId.get(id);
        if (it == null) {
            it = new PatchItem();
            it.id = id;
            byId.put(id, it);
        }
        return it;
    }

    /** 取 "key:" 之后的值并去掉成对引号。 */
    private static String valueAfter(String line, String key) {
        int i = line.indexOf(key);
        if (i < 0) return null;
        String v = line.substring(i + key.length()).trim();
        if (v.length() >= 2) {
            char a = v.charAt(0);
            char b = v.charAt(v.length() - 1);
            if ((a == '\'' && b == '\'') || (a == '"' && b == '"')) {
                v = v.substring(1, v.length() - 1);
            }
        }
        return v.trim();
    }

    /** 1=true / 0=false / -1=不可判定（!!js 表达式等）。 */
    private static int parseBoolish(String v) {
        if (v == null) return -1;
        String s = v.trim();
        if (s.startsWith("!!")) return -1;
        if (s.equalsIgnoreCase("true") || s.equalsIgnoreCase("yes")) return 1;
        if (s.equalsIgnoreCase("false") || s.equalsIgnoreCase("no")) return 0;
        return -1;
    }

    /** 该 id 是否在用户层 patch 里有记录（卸载/启停的安全闸）。 */
    static boolean hasPatchRecord(List<String> lines, String id) {
        if (id == null) return false;
        for (PatchItem it : parsePatchItems(lines)) {
            if (id.equals(it.id)) return true;
        }
        return false;
    }

    /** 行级编辑用：取 "- id: X" 里的 X。 */
    private static String extractId(String line) {
        return valueAfter(line, "id:");
    }

    private void addInsertEntry(List<String> lines, String id, String name, Map<String, Object> config) {
        List<String> entry = new ArrayList<String>();
        entry.add("    - id: " + id);
        entry.add("      name: " + name);
        if (config != null) {
            entry.add("      config:");
            for (Map.Entry<String, Object> c : config.entrySet()) {
                Object val = c.getValue();
                String rendered = (val instanceof Boolean) ? String.valueOf(val) : String.valueOf(val);
                entry.add("        " + c.getKey() + ": " + rendered);
            }
        }

        int headerIdx = -1;
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).trim().startsWith("- insert:")) { headerIdx = i; break; }
        }
        if (headerIdx >= 0) {
            lines.addAll(headerIdx + 1, entry);
        } else {
            if (!lines.isEmpty()) lines.add("");
            lines.add("- insert:");
            lines.addAll(entry);
        }
    }

    static void removeInsertBlock(List<String> lines, String id) {
        for (int i = 0; i < lines.size(); i++) {
            String l = lines.get(i);
            if (l.startsWith("    - id:") && id.equals(extractId(l))) {
                lines.remove(i);
                // 移除后续更缩进的子行
                while (i < lines.size()) {
                    String next = lines.get(i);
                    if (next.startsWith("      ") || next.startsWith("        ")) {
                        lines.remove(i);
                    } else break;
                }
                i--;
            }
        }
    }

    static void removeOverrideRow(List<String> lines, String id) {
        for (int i = 0; i < lines.size(); i++) {
            String l = lines.get(i);
            if (l.startsWith("- id:") && id.equals(extractId(l))) {
                lines.remove(i);
                // 移除后续 2 空格缩进的 disabled/name 等覆盖键
                while (i < lines.size()) {
                    String next = lines.get(i);
                    if (next.startsWith("  ") && !next.startsWith("    ")) {
                        lines.remove(i);
                    } else break;
                }
                i--;
            }
        }
    }

    private void removeInlineDisabled(List<String> lines, String id) {
        boolean inEntry = false;
        for (int i = 0; i < lines.size(); i++) {
            String l = lines.get(i);
            if (l.startsWith("    - id:")) {
                inEntry = id.equals(extractId(l));
                continue;
            }
            if (inEntry && l.trim().startsWith("disabled:")) {
                lines.remove(i);
                i--;
            }
        }
    }

    private void addOverrideDisabled(List<String> lines, String id) {
        for (String l : lines) {
            if (l.startsWith("- id:") && id.equals(extractId(l))) return; // 已有 override 行
        }
        if (!lines.isEmpty()) lines.add("");
        lines.add("- id: " + id);
        lines.add("  disabled: true");
    }

    static void cleanupInsertHeader(List<String> lines) {
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).trim().startsWith("- insert:")) {
                boolean hasChild = false;
                for (int j = i + 1; j < lines.size(); j++) {
                    String l = lines.get(j);
                    if (l.startsWith("- ")) break;
                    if (l.startsWith("    - id:")) { hasChild = true; break; }
                }
                if (!hasChild) lines.remove(i--);
            }
        }
    }

    static List<String> readPatchLines(File patch) {
        List<String> lines = new ArrayList<String>();
        if (patch == null || !patch.isFile()) return lines;
        try {
            BufferedReader br = new BufferedReader(new InputStreamReader(
                    new FileInputStream(patch), StandardCharsets.UTF_8));
            String l;
            while ((l = br.readLine()) != null) lines.add(l);
            br.close();
        } catch (IOException ignored) { }
        return lines;
    }

    static void writePatchLines(File patch, List<String> lines) throws IOException {
        patch.getParentFile().mkdirs();
        boolean empty = true;
        for (String l : lines) {
            if (l != null && l.trim().length() > 0) { empty = false; break; }
        }
        String content = empty ? "[]\n" : joinLines(lines);
        File tmp = new File(patch.getParentFile(), patch.getName() + ".tmp");
        OutputStream fo = new BufferedOutputStream(new FileOutputStream(tmp), 1 << 16);
        fo.write(content.getBytes(StandardCharsets.UTF_8));
        fo.flush();
        fo.close();
        if (!tmp.renameTo(patch)) {
            // 兜底：先删目标再 rename
            patch.delete();
            if (!tmp.renameTo(patch)) throw new IOException("patch 原子替换失败");
        }
    }

    private static String joinLines(List<String> lines) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines.size(); i++) {
            sb.append(lines.get(i));
            if (i < lines.size() - 1) sb.append('\n');
        }
        sb.append('\n');
        return sb.toString();
    }

    // ==================== 来源记录 ====================

    private Map<String, String> readSources() {
        return readSources(sourceFile());
    }

    static Map<String, String> readSources(File f) {
        Map<String, String> map = new HashMap<String, String>();
        if (f == null || !f.isFile()) return map;
        try {
            JSONObject o = new JSONObject(readText(f));
            for (java.util.Iterator<String> it = o.keys(); it.hasNext(); ) {
                String k = it.next();
                map.put(k, o.optString(k, "手动"));
            }
        } catch (Throwable ignored) { }
        return map;
    }

    private void putSource(String id, String source) {
        try {
            Map<String, String> map = readSources();
            map.put(id, source);
            JSONObject o = new JSONObject(map);
            File f = sourceFile();
            f.getParentFile().mkdirs();
            File tmp = new File(f.getParentFile(), f.getName() + ".tmp");
            FileOutputStream fo = new FileOutputStream(tmp);
            fo.write(o.toString().getBytes(StandardCharsets.UTF_8));
            fo.flush();
            fo.close();
            tmp.renameTo(f);
        } catch (Throwable ignored) { }
    }

    private void removeSource(String id) {
        try {
            Map<String, String> map = readSources();
            map.remove(id);
            JSONObject o = new JSONObject(map);
            File f = sourceFile();
            FileOutputStream fo = new FileOutputStream(f);
            fo.write(o.toString().getBytes(StandardCharsets.UTF_8));
            fo.flush();
            fo.close();
        } catch (Throwable ignored) { }
    }

    // ==================== 引擎重启 ====================

    private void restartIfNeeded(final Listener cb, String okMessage) {
        LocalEngine eng = engine();
        if (!eng.isRunning()) {
            cb.onFinished(true, okMessage, "引擎当前未运行，下次启动后生效");
            return;
        }
        cb.onStage("正在重启引擎以加载变更…", -1);
        eng.stop();
        long deadline = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < deadline && eng.isRunning()) {
            try { Thread.sleep(200); } catch (InterruptedException ignored) { break; }
        }
        SharedPreferences sp = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String key = sp.getString(KEY_API, "");
        eng.start(key, new LocalEngine.Progress() {
            @Override
            public void onStage(String text, int percent) { cb.onStage(text, percent); }
            @Override
            public void onReady(String url) {
                // 引擎起来了不代表插件挂上了：把 dsh 的加载报错原文一起带出去
                String diag = diagnosticsText();
                if (diag.length() > 0) {
                    cb.onFinished(true, okMessage + "（但引擎日志里有加载报错）", "dsh 加载报错原文：\n" + diag);
                } else {
                    cb.onFinished(true, okMessage, "引擎已就绪");
                }
            }
            @Override
            public void onFail(String reason) {
                String diag = diagnosticsText();
                String detail = tail(reason, 400);
                if (diag.length() > 0) detail += "\n\ndsh 加载报错原文：\n" + diag;
                cb.onFinished(false, "引擎重启失败", detail);
            }
        });
    }

    // ==================== 工具 ====================

    private void copyAsset(String name, File out) throws IOException {
        InputStream in = app.getAssets().open(name);
        copyStream(in, out);
    }

    private void copyUriToFile(Uri uri, File out) throws IOException {
        InputStream in = app.getContentResolver().openInputStream(uri);
        if (in == null) throw new IOException("无法读取所选文件");
        copyStream(in, out);
    }

    private String downloadToFile(String urlStr, File out, Listener cb) throws IOException {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(60000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestMethod("GET");
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) throw new IOException("下载失败，HTTP " + code);
            long total = conn.getContentLength();
            InputStream in = conn.getInputStream();
            FileOutputStream fo = new FileOutputStream(out);
            byte[] buf = new byte[1 << 16];
            long done = 0;
            int n;
            while ((n = in.read(buf)) > 0) {
                fo.write(buf, 0, n);
                done += n;
                if (total > 0) cb.onStage("正在下载…", (int) (done * 100 / total));
            }
            fo.flush();
            fo.close();
            in.close();
            return conn.getContentType();
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    static void copyStream(InputStream in, File out) throws IOException {
        OutputStream fo = new BufferedOutputStream(new FileOutputStream(out), 1 << 16);
        byte[] buf = new byte[1 << 16];
        int n;
        while ((n = in.read(buf)) > 0) fo.write(buf, 0, n);
        fo.flush();
        fo.close();
        in.close();
    }

    static void copyDir(File src, File dest) throws IOException {
        File[] kids = src.listFiles();
        if (kids == null) return;
        for (File k : kids) {
            File t = new File(dest, k.getName());
            if (k.isDirectory()) {
                t.mkdirs();
                copyDir(k, t);
            } else {
                t.getParentFile().mkdirs();
                copyStream(new FileInputStream(k), t);
            }
        }
    }

    private static void deleteRec(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) for (File k : kids) deleteRec(k);
        }
        f.delete();
    }

    private static boolean isWithin(File parent, File child) throws IOException {
        String p = parent.getCanonicalPath();
        String c = child.getCanonicalPath();
        return c.equals(p) || c.startsWith(p + File.separator);
    }

    private static String readText(File f) throws IOException {
        FileInputStream in = new FileInputStream(f);
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] b = new byte[1024];
        int n;
        while ((n = in.read(b)) > 0) bo.write(b, 0, n);
        in.close();
        return new String(bo.toByteArray(), StandardCharsets.UTF_8);
    }

    private static String tail(String s, int n) {
        if (s == null) return "";
        return s.length() <= n ? s : s.substring(s.length() - n);
    }

    private void fail(Listener cb, String prefix, Throwable t) {
        String msg = t.getMessage() == null ? t.toString() : t.getMessage();
        cb.onFinished(false, prefix + "：" + msg, tail(msg, 400));
    }

    // ==================== 极简 tar 解析（仅解普通文件/目录） ====================

    private static class TarReader {
        static class Entry {
            String name;
            char type;
            long size;
        }

        private final InputStream in;
        private final byte[] hdr = new byte[512];
        private long remain = 0;

        TarReader(InputStream in) { this.in = in; }

        Entry next() throws IOException {
            int got = 0;
            while (got < 512) {
                int r = in.read(hdr, got, 512 - got);
                if (r < 0) {
                    if (got == 0) return null;
                    throw new IOException("tar 头被截断");
                }
                got += r;
            }
            String name = cstr(hdr, 0, 100);
            String prefix = cstr(hdr, 345, 155);
            if (prefix.length() > 0) name = prefix + "/" + name;
            if (name.length() == 0) return null;
            char type = (char) hdr[156];
            long size = octal(hdr, 124, 12);
            Entry e = new Entry();
            e.name = name;
            e.type = type;
            e.size = size;
            remain = size;
            return e;
        }

        void writeTo(File out) throws IOException {
            OutputStream fo = new BufferedOutputStream(new FileOutputStream(out), 1 << 16);
            byte[] b = new byte[65536];
            while (remain > 0) {
                int can = (int) Math.min(remain, b.length);
                int r = in.read(b, 0, can);
                if (r < 0) throw new IOException("tar 内容截断");
                fo.write(b, 0, r);
                remain -= r;
            }
            fo.flush();
            fo.close();
            skipPad();
        }

        void skipEntry() throws IOException {
            byte[] b = new byte[65536];
            while (remain > 0) {
                int can = (int) Math.min(remain, b.length);
                int r = in.read(b, 0, can);
                if (r < 0) throw new IOException("tar 数据截断");
                remain -= r;
            }
            skipPad();
        }

        private void skipPad() throws IOException {
            long pad = (512 - (remain % 512)) % 512;
            if (pad > 0) {
                byte[] b = new byte[(int) pad];
                readFully(b);
            }
        }

        private void readFully(byte[] b) throws IOException {
            int got = 0;
            while (got < b.length) {
                int r = in.read(b, got, b.length - got);
                if (r < 0) throw new IOException("tar 数据截断");
                got += r;
            }
        }

        private static String cstr(byte[] b, int o, int len) {
            int i = 0;
            while (i < len && b[o + i] != 0) i++;
            return new String(b, o, i, StandardCharsets.UTF_8);
        }

        private static long octal(byte[] b, int o, int len) {
            String s = cstr(b, o, len).trim();
            if (s.length() == 0) return 0;
            try { return Long.parseLong(s, 8); } catch (Exception e) { return 0; }
        }
    }
}
