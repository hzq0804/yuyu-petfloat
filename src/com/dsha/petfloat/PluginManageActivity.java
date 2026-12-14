package com.dsha.petfloat;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * 插件管理页（原生代码构建，无 AndroidX / 无新增资源）。
 *
 * 列表数据源由 PluginManager 决定：只列 cordis.patch.yml 里声明的插件条目，
 * node_modules 里未被 patch 引用的依赖不会出现在这里。
 */
public class PluginManageActivity extends Activity {

    private static final int REQ_PICK = 101;
    /** 扫描兜底超时：超过这个时间必须清掉"正在扫描插件…"，不许卡死。 */
    private static final long SCAN_TIMEOUT_MS = 6000;

    private static final int C_BG = 0xFF101B2B;
    private static final int C_CARD = 0xFF141C29;
    private static final int C_STROKE = 0xFF243247;
    private static final int C_TEXT = 0xFFE9F1FA;
    private static final int C_SUB = 0xFF8CA0B6;
    private static final int C_ACCENT = 0xFF62C7FF;
    private static final int C_GREEN = 0xFF18B26B;
    private static final int C_RED = 0xFFE06C6C;

    private PluginManager pm;
    private LinearLayout primaryBox;
    private LinearLayout installedBox;
    private LinearLayout systemBox;
    private LinearLayout systemWrap;
    /** 折叠入口那一整行（默认折叠）。 */
    private LinearLayout systemFold;
    private TextView systemToggle;
    private TextView systemToggleHint;
    private boolean systemExpanded = false;
    private List<PluginManager.Entry> systemEntries = new ArrayList<PluginManager.Entry>();
    private TextView statusText;
    private ProgressBar progress;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private boolean loading = false;
    private boolean pendingReload = false;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        pm = PluginManager.get(this);

        ScrollView root = new ScrollView(this);
        root.setBackgroundColor(C_BG);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(16), dp(20), dp(16), dp(24));

        // ---- 顶栏 ----
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        TextView back = new TextView(this);
        back.setText("‹");
        back.setTextColor(C_TEXT);
        back.setTextSize(26f);
        back.setPadding(dp(2), 0, dp(10), 0);
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { finish(); }
        });
        head.addView(back);

        TextView title = new TextView(this);
        title.setText("插件管理");
        title.setTextColor(C_TEXT);
        title.setTextSize(21f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        head.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView refresh = new TextView(this);
        refresh.setText("刷新");
        refresh.setTextColor(C_ACCENT);
        refresh.setTextSize(14f);
        refresh.setPadding(dp(10), 0, dp(2), 0);
        refresh.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { loadList(); }
        });
        head.addView(refresh);
        col.addView(head);

        // ---- 进度/状态 ----
        progress = new ProgressBar(this);
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(dp(22), dp(22));
        pp.topMargin = dp(10);
        progress.setVisibility(View.GONE);
        col.addView(progress, pp);
        statusText = new TextView(this);
        statusText.setTextColor(C_SUB);
        statusText.setTextSize(12.5f);
        statusText.setPadding(dp(2), dp(4), dp(2), dp(4));
        col.addView(statusText);

        // ---- 首屏主按钮：安装内置 pet-memory（推荐） ----
        primaryBox = new LinearLayout(this);
        primaryBox.setOrientation(LinearLayout.VERTICAL);
        col.addView(primaryBox);

        // ---- 已安装插件 ----
        col.addView(sectionTitle("已安装插件"));
        installedBox = new LinearLayout(this);
        installedBox.setOrientation(LinearLayout.VERTICAL);
        col.addView(installedBox);

        // ---- 安装新插件（紧跟在已装列表后面，普通用户一眼能看到） ----
        col.addView(sectionTitle("安装新插件"));
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        Button localBtn = makeButton("从本地文件安装");
        localBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { pickLocal(); }
        });
        Button urlBtn = makeButton("从 URL 安装");
        urlBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { showUrlDialog(); }
        });
        actions.addView(localBtn, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        actions.addView(urlBtn, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        col.addView(actions);

        // ---- 引擎内置组件：默认折叠成一行入口（技术细节放最后） ----
        systemFold = new LinearLayout(this);
        systemFold.setOrientation(LinearLayout.HORIZONTAL);
        systemFold.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable fbg = new GradientDrawable();
        fbg.setColor(C_CARD);
        fbg.setCornerRadius(dp(14));
        fbg.setStroke(dp(1), C_STROKE);
        systemFold.setBackground(fbg);
        systemFold.setPadding(dp(14), dp(13), dp(14), dp(13));
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        flp.topMargin = dp(20);
        systemFold.setLayoutParams(flp);
        systemFold.setVisibility(View.GONE);

        systemToggle = new TextView(this);
        systemToggle.setText("▸ 查看引擎内置组件（高级）");
        systemToggle.setTextColor(C_TEXT);
        systemToggle.setTextSize(13f);
        systemFold.addView(systemToggle, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        systemToggleHint = new TextView(this);
        systemToggleHint.setText("显示");
        systemToggleHint.setTextColor(C_ACCENT);
        systemToggleHint.setTextSize(12.5f);
        systemFold.addView(systemToggleHint);

        systemFold.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { toggleSystem(); }
        });
        col.addView(systemFold);

        systemWrap = new LinearLayout(this);
        systemWrap.setOrientation(LinearLayout.VERTICAL);
        systemWrap.setVisibility(View.GONE);
        TextView sysCaption = new TextView(this);
        sysCaption.setText("只读，不可卸载；由引擎运行时提供");
        sysCaption.setTextColor(C_SUB);
        sysCaption.setTextSize(11.5f);
        sysCaption.setPadding(dp(2), dp(10), dp(2), dp(2));
        systemWrap.addView(sysCaption);
        systemBox = new LinearLayout(this);
        systemBox.setOrientation(LinearLayout.VERTICAL);
        systemWrap.addView(systemBox);
        col.addView(systemWrap);

        root.addView(col);
        setContentView(root);

        loadList();
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    // ==================== 列表加载 ====================

    private void loadList() {
        if (loading) { pendingReload = true; return; }
        loading = true;
        setBusy(true, "正在扫描插件…");

        // 超时兜底：无论后台发生什么，状态文案都不会停在"正在扫描插件…"
        ui.removeCallbacksAndMessages(null);
        ui.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (loading) {
                    loading = false;
                    setBusy(false, "扫描超时，请点右上角「刷新」重试");
                }
            }
        }, SCAN_TIMEOUT_MS);

        new Thread(new Runnable() {
            @Override
            public void run() {
                List<PluginManager.Entry> installed = new ArrayList<PluginManager.Entry>();
                List<PluginManager.Entry> system = new ArrayList<PluginManager.Entry>();
                String err = null;
                try {
                    installed = pm.listInstalled();
                } catch (Throwable t) {
                    err = t.getMessage() == null ? t.toString() : t.getMessage();
                }
                try {
                    system = pm.listSystemPlugins();
                } catch (Throwable ignored) { }
                final List<PluginManager.Entry> fInstalled = installed;
                final List<PluginManager.Entry> fSystem = system;
                final String fErr = err;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        renderPrimary(fInstalled);
                        renderInstalled(fInstalled);
                        renderSystem(fSystem);
                        loading = false;
                        if (fErr != null) {
                            setBusy(false, "扫描失败：" + fErr);
                        } else {
                            setBusy(false, fInstalled.isEmpty()
                                    ? "还没有安装任何插件" : ("已安装 " + fInstalled.size() + " 个插件"));
                        }
                        if (pendingReload) {
                            pendingReload = false;
                            loadList();
                        }
                    }
                });
            }
        }).start();
    }

    // ==================== 首屏主按钮 ====================

    private void renderPrimary(List<PluginManager.Entry> entries) {
        primaryBox.removeAllViews();
        PluginManager.Entry builtin = findBuiltin(entries);

        LinearLayout card = card();
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF16283C);
        bg.setCornerRadius(dp(18));
        bg.setStroke(dp(1), C_ACCENT);
        card.setBackground(bg);

        TextView name = new TextView(this);
        name.setText("pet-memory 记忆插件（推荐）");
        name.setTextColor(C_TEXT);
        name.setTextSize(15.5f);
        name.setTypeface(null, android.graphics.Typeface.BOLD);
        card.addView(name);

        TextView desc = new TextView(this);
        desc.setText("自动记住对话要点，首轮自动注入，可置顶 / 归档 / 遗忘；数据只存本机，不上传。");
        desc.setTextColor(C_SUB);
        desc.setTextSize(11.5f);
        desc.setPadding(0, dp(5), 0, 0);
        card.addView(desc);

        TextView state = new TextView(this);
        if (builtin == null) {
            state.setText("状态：未安装");
            state.setTextColor(C_SUB);
        } else {
            state.setText("状态：" + statusText(builtin) + "　版本 " + builtin.version);
            state.setTextColor(builtin.disabled ? C_RED : C_GREEN);
        }
        state.setTextSize(12f);
        state.setPadding(0, dp(6), 0, dp(2));
        card.addView(state);

        Button main = makePrimaryButton(builtin == null ? "安装内置 pet-memory（推荐）" : "重新安装 / 修复 pet-memory");
        main.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { pm.installBuiltin(defaultListener()); }
        });
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52));
        bp.topMargin = dp(10);
        card.addView(main, bp);

        TextView note = new TextView(this);
        note.setText("装完自动启用并重启引擎，约 10 秒内生效，无需再去原生页「添加插件」。");
        note.setTextColor(C_SUB);
        note.setTextSize(11f);
        note.setPadding(0, dp(8), 0, 0);
        card.addView(note);

        TextView warn = new TextView(this);
        warn.setText("提示：原生 dsh 页面的「添加插件」需要联网走 npm/pnpm 装包，还只认包名 / GitHub / 本地目录，成功率很低且可能装到引擎不加载的目录——请只用本页安装。");
        warn.setTextColor(0xFFE8B65A);
        warn.setTextSize(11f);
        warn.setPadding(0, dp(6), 0, 0);
        card.addView(warn);

        primaryBox.addView(card);
    }

    private PluginManager.Entry findBuiltin(List<PluginManager.Entry> entries) {
        for (PluginManager.Entry e : entries) {
            if (PluginManager.BUILTIN_ID.equals(e.id)) return e;
        }
        return null;
    }

    // ==================== 列表渲染 ====================

    private void renderInstalled(List<PluginManager.Entry> entries) {
        installedBox.removeAllViews();
        if (entries.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("还没有安装任何插件，点上面的「安装内置 pet-memory（推荐）」即可。");
            empty.setTextColor(C_SUB);
            empty.setTextSize(12.5f);
            empty.setPadding(dp(14), dp(14), dp(14), dp(14));
            installedBox.addView(empty);
            return;
        }
        for (final PluginManager.Entry e : entries) {
            installedBox.addView(buildEntryCard(e));
        }
    }

    private void renderSystem(List<PluginManager.Entry> entries) {
        systemEntries = entries == null ? new ArrayList<PluginManager.Entry>() : entries;
        systemBox.removeAllViews();
        if (systemEntries.isEmpty()) {
            systemFold.setVisibility(View.GONE);
            systemWrap.setVisibility(View.GONE);
            systemExpanded = false;
            return;
        }
        systemFold.setVisibility(View.VISIBLE);
        applySystemState();
    }

    /** 折叠/展开引擎内置组件；默认折叠，卡片按需才建。 */
    private void toggleSystem() {
        systemExpanded = !systemExpanded;
        applySystemState();
    }

    private void applySystemState() {
        systemToggle.setText((systemExpanded ? "▾ " : "▸ ") + "查看引擎内置组件（高级）");
        systemToggleHint.setText(systemExpanded ? "隐藏" : "显示");
        systemWrap.setVisibility(systemExpanded ? View.VISIBLE : View.GONE);
        systemBox.removeAllViews();
        if (!systemExpanded) return;
        for (final PluginManager.Entry e : systemEntries) {
            systemBox.addView(buildSystemCard(e));
        }
    }

    private View buildEntryCard(final PluginManager.Entry e) {
        LinearLayout card = card();
        card.addView(titleLine(e));

        TextView sub = new TextView(this);
        sub.setText(statusText(e) + " · 来源：" + e.source
                + (e.hasMemoryData ? " · 含记忆数据" : "")
                + (e.dir == null && e.inserted ? " · 包目录未找到" : ""));
        sub.setTextColor(C_SUB);
        sub.setTextSize(11.5f);
        sub.setPadding(0, dp(3), 0, 0);
        card.addView(sub);

        if (e.description != null && e.description.length() > 0) {
            TextView desc = new TextView(this);
            desc.setText(shorten(e.description, 80));
            desc.setTextColor(0xFF6F8499);
            desc.setTextSize(11f);
            desc.setPadding(0, dp(3), 0, 0);
            card.addView(desc);
        }

        LinearLayout ops = new LinearLayout(this);
        ops.setOrientation(LinearLayout.HORIZONTAL);
        ops.setPadding(0, dp(10), 0, 0);

        if (e.inserted) {
            final boolean enabled = !e.disabled;
            Button toggle = makeButton(enabled ? "禁用" : "启用");
            toggle.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    pm.setEnabled(e.id, !enabled, defaultListener());
                }
            });
            ops.addView(toggle);
        }
        Button detail = makeButton("详情");
        detail.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { showDetail(e); }
        });
        ops.addView(detail);

        Button uninstall = makeButton("卸载");
        uninstall.setTextColor(C_RED);
        uninstall.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { confirmUninstall(e); }
        });
        ops.addView(uninstall);
        card.addView(ops);
        return card;
    }

    /** 系统内置条目：只读，不给启停/卸载；卡片只显示一句中文人话，不显示版本与技术描述。 */
    private View buildSystemCard(final PluginManager.Entry e) {
        LinearLayout card = card();
        card.addView(titleLine(e, false));

        TextView sub = new TextView(this);
        sub.setText("系统内置 · 只读");
        sub.setTextColor(C_SUB);
        sub.setTextSize(11.5f);
        sub.setPadding(0, dp(3), 0, 0);
        card.addView(sub);

        TextView desc = new TextView(this);
        desc.setText(plainDesc(e));
        desc.setTextColor(0xFF6F8499);
        desc.setTextSize(11f);
        desc.setPadding(0, dp(3), 0, 0);
        card.addView(desc);

        LinearLayout ops = new LinearLayout(this);
        ops.setOrientation(LinearLayout.HORIZONTAL);
        ops.setPadding(0, dp(10), 0, 0);
        Button detail = makeButton("详情");
        detail.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { showDetail(e); }
        });
        ops.addView(detail);
        card.addView(ops);
        return card;
    }

    private View titleLine(PluginManager.Entry e) {
        return titleLine(e, true);
    }

    /** 引擎内置组件的名称：给人看的中文短说明（读不到映射时用通用兜底）。 */
    private String plainDesc(PluginManager.Entry e) {
        String id = e == null || e.id == null ? "" : e.id;
        if ("plugin-manager".equals(id)) return "引擎自带的插件管理器本身";
        if ("dsh-go-bridge".equals(id)) return "手机版引擎与 App 之间的通信桥，不可卸载";
        if (id.contains("preset")) return "引擎内置的能力组合预设，决定 AI 可用哪些工具";
        return "引擎内置组件，随运行时提供";
    }

    private View titleLine(PluginManager.Entry e, boolean showVersion) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        TextView name = new TextView(this);
        name.setText(e.id);
        name.setTextColor(C_TEXT);
        name.setTextSize(14f);
        name.setTypeface(null, android.graphics.Typeface.BOLD);
        row.addView(name, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        if (showVersion) {
            TextView ver = new TextView(this);
            ver.setText(e.version);
            ver.setTextColor(e.version.equals("—") ? C_SUB : C_ACCENT);
            ver.setTextSize(12f);
            row.addView(ver);
        }
        return row;
    }

    private String statusText(PluginManager.Entry e) {
        if (e.systemBuiltin) return "系统内置";
        if (!e.inserted) return "已安装（未启用）";
        if (!e.disabledKnown) return "状态未知";
        return e.disabled ? "已禁用" : "已启用";
    }

    // ==================== 操作 ====================

    private void pickLocal() {
        try {
            Intent it = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            it.addCategory(Intent.CATEGORY_OPENABLE);
            it.setType("*/*");
            it.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                    "application/zip", "application/gzip", "application/x-tar",
                    "application/x-gzip", "application/octet-stream", "*/*"});
            startActivityForResult(it, REQ_PICK);
        } catch (Throwable t) {
            Toast.makeText(this, "系统没有可用的文件选择器", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_PICK && res == RESULT_OK && data != null && data.getData() != null) {
            Uri uri = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Throwable ignored) { }
            pm.installFromUri(uri, defaultListener());
        }
    }

    private void showUrlDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), 0);
        final EditText input = new EditText(this);
        input.setHint("https://…/plugin.zip 或 .tgz");
        input.setTextSize(13f);
        box.addView(input);
        new AlertDialog.Builder(this)
                .setTitle("从 URL 安装")
                .setView(box)
                .setPositiveButton("下载并安装", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        String u = input.getText().toString().trim();
                        pm.installFromUrl(u, defaultListener());
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void confirmUninstall(final PluginManager.Entry e) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), 0);
        TextView msg = new TextView(this);
        msg.setText("将删除插件「" + e.id + "」自己的目录与 cordis.patch.yml 里的加载条目。\n"
                + "不会动 node_modules 里其它共享依赖。");
        msg.setTextColor(C_TEXT);
        msg.setTextSize(13f);
        box.addView(msg);

        final CheckBox keepMem = new CheckBox(this);
        keepMem.setText("同时删除记忆数据（/root/.dsh/memory/memories.json，默认保留）");
        keepMem.setTextColor(C_TEXT);
        keepMem.setTextSize(12f);
        keepMem.setVisibility(e.hasMemoryData || PluginManager.BUILTIN_ID.equals(e.id) ? View.VISIBLE : View.GONE);
        box.addView(keepMem);

        new AlertDialog.Builder(this)
                .setTitle("卸载插件")
                .setView(box)
                .setPositiveButton("卸载", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        pm.uninstall(e.id, !keepMem.isChecked(), defaultListener());
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showDetail(PluginManager.Entry e) {
        final String guest = pm.guestPathOf(e);
        final String host = e.dir == null ? "（未找到，可能尚未安装）" : e.dir.getAbsolutePath();
        final String entry = e.dir == null ? "-" : new java.io.File(e.dir, e.main).getAbsolutePath();

        StringBuilder sb = new StringBuilder();
        sb.append("ID：").append(e.id).append('\n');
        sb.append("版本：").append(e.version).append('\n');
        sb.append("状态：").append(statusText(e)).append('\n');
        sb.append("来源：").append(e.source).append('\n');
        sb.append("挂载名：").append(e.name == null ? "-" : e.name).append('\n');
        if (e.description != null && e.description.length() > 0) {
            sb.append("描述：").append(shorten(e.description, 160)).append('\n');
        }
        sb.append('\n');
        sb.append("设备路径（dsh 内可见）：\n  ").append(guest).append('\n');
        sb.append("宿主路径（rootfs 内实际目录）：\n  ").append(host).append('\n');
        sb.append("入口文件：\n  ").append(entry).append('\n');
        sb.append("数据目录：").append(memoryDirNote(e)).append('\n');
        sb.append("\n要重装/迁移：到原生页「添加插件」时可直接粘贴上面的设备路径或宿主路径。");
        String log = LocalEngine.get(this).lastLog();
        if (log != null && log.length() > 0) {
            sb.append("\n\n引擎日志尾部：\n").append(log.length() > 600 ? log.substring(log.length() - 600) : log);
        }

        new AlertDialog.Builder(this)
                .setTitle("插件详情")
                .setMessage(sb.toString())
                .setPositiveButton("复制路径", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        String text = "设备路径：" + guest + "\n宿主路径：" + (e.dir == null ? "-" : e.dir.getAbsolutePath());
                        copy(text, "已复制路径");
                    }
                })
                .setNeutralButton("知道了", null)
                .show();
    }

    private void copy(String text, String toast) {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null) { Toast.makeText(this, "剪贴板不可用", Toast.LENGTH_SHORT).show(); return; }
            cm.setPrimaryClip(ClipData.newPlainText("plugin-path", text));
            Toast.makeText(this, toast, Toast.LENGTH_SHORT).show();
        } catch (Throwable t) {
            Toast.makeText(this, "复制失败：" + t.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private String memoryDirNote(PluginManager.Entry e) {
        if (e.hasMemoryData) return "/root/.dsh/memory（已存在）";
        return "/root/.dsh/memory";
    }

    // ==================== 回调接线 ====================

    private PluginManager.Listener defaultListener() {
        return new PluginManager.Listener() {
            @Override
            public void onStage(final String text, final int percent) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        setBusy(true, percent < 0 ? text : text + " " + percent + "%");
                    }
                });
            }

            @Override
            public void onCommitted() {
                // patch 已写入：立刻刷新，安装完马上能看到"已启用"
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() { loadList(); }
                });
            }

            @Override
            public void onFinished(final boolean ok, final String message, final String detail) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        setBusy(false, "");
                        if (!ok) {
                            showResult(false, message, detail);
                        } else if ((detail != null && detail.contains("报错"))
                                || (message != null && message.contains("备份到"))) {
                            // 装了但 dsh 报了加载错误 / 清理了旧版残留：用弹窗把原文与备份路径显示全
                            showResult(false, message, detail);
                        } else {
                            Toast.makeText(PluginManageActivity.this, message, Toast.LENGTH_LONG).show();
                        }
                        loadList();
                    }
                });
            }
        };
    }

    private void showResult(boolean ok, String message, String detail) {
        String body = message;
        if (detail != null && detail.length() > 0) body += "\n\n" + detail;
        new AlertDialog.Builder(this)
                .setTitle(ok ? "完成" : "失败")
                .setMessage(body)
                .setPositiveButton("知道了", null)
                .show();
    }

    /** text 为 null 表示不改文案；空串表示清空。 */
    private void setBusy(boolean b, String text) {
        progress.setVisibility(b ? View.VISIBLE : View.GONE);
        if (text != null) statusText.setText(text);
    }

    // ==================== 构建块 ====================

    private TextView sectionTitle(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(C_TEXT);
        t.setTextSize(14.5f);
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        t.setPadding(dp(2), dp(18), dp(2), dp(8));
        return t;
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(C_CARD);
        bg.setCornerRadius(dp(16));
        bg.setStroke(dp(1), C_STROKE);
        c.setBackground(bg);
        c.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        c.setLayoutParams(lp);
        return c;
    }

    private Button makeButton(String text) {
        Button btn = new Button(this);
        btn.setText(text);
        btn.setTextSize(12.5f);
        btn.setAllCaps(false);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0x33101824);
        bg.setCornerRadius(dp(10));
        btn.setBackground(bg);
        btn.setTextColor(C_TEXT);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(38));
        lp.rightMargin = dp(8);
        btn.setLayoutParams(lp);
        return btn;
    }

    /** 主按钮：整宽、更高、实色，首屏最显眼。 */
    private Button makePrimaryButton(String text) {
        Button btn = new Button(this);
        btn.setText(text);
        btn.setTextSize(15.5f);
        btn.setAllCaps(false);
        btn.setTypeface(null, android.graphics.Typeface.BOLD);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF1E7BD4);
        bg.setCornerRadius(dp(14));
        btn.setBackground(bg);
        btn.setTextColor(0xFFFFFFFF);
        return btn;
    }

    private static String shorten(String s, int n) {
        if (s == null) return "";
        String t = s.replace('\n', ' ').trim();
        return t.length() <= n ? t : t.substring(0, n) + "…";
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
