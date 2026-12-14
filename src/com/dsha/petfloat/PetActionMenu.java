package com.dsha.petfloat;

import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 长按桌宠弹出的动作菜单：从 assets/anims.tsv 读取全部动画，滚动挑选。 */
public class PetActionMenu {

    public interface Listener {
        void onPick(String key, String label);

        /** 点「查余额」 */
        void onCheckBalance();

        /** 点「API Key」 */
        void onEditKey();

        /** 点某个应用行：打开它 */
        void onLaunchApp(String pkg, String label);

        /** 点「添加应用」 */
        void onAddApp();

        /** 长按某个应用行：已经删掉了，这里只用来提示 */
        void onRemoveApp(String pkg, String label);
    }

    private final Context context;
    private final int layoutType;
    private final Listener listener;
    private final WindowManager wm;

    private View root;
    private WindowManager.LayoutParams lp;
    private Map<String, List<String[]>> sections;

    public PetActionMenu(Context context, int layoutType, Listener listener) {
        this.context = context;
        this.layoutType = layoutType;
        this.listener = listener;
        this.wm = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
    }

    private int dp(float v) {
        return Math.round(v * context.getResources().getDisplayMetrics().density);
    }

    public boolean isShowing() {
        return root != null;
    }

    /** assets/anims.tsv 每行：分类 \t key \t 中文名（同分类连续排列） */
    private Map<String, List<String[]>> loadSections() {
        if (sections != null) return sections;
        Map<String, List<String[]>> map = new LinkedHashMap<>();
        try {
            BufferedReader r = new BufferedReader(
                    new InputStreamReader(context.getAssets().open("anims.tsv"), "UTF-8"));
            String line;
            while ((line = r.readLine()) != null) {
                String[] p = line.split("\t");
                if (p.length < 3) continue;
                String group = p[0].trim();
                List<String[]> bucket = map.get(group);
                if (bucket == null) {
                    bucket = new ArrayList<>();
                    map.put(group, bucket);
                }
                bucket.add(new String[]{p[1].trim(), p[2].trim()});
            }
            r.close();
        } catch (Throwable ignored) {
        }
        sections = map;
        return map;
    }

    public void show() {
        if (root != null || wm == null) return;

        DisplayMetrics metrics = context.getResources().getDisplayMetrics();
        int panelW = Math.min(dp(320), (int) (metrics.widthPixels * 0.92f));

        FrameLayout screen = new FrameLayout(context);
        screen.setBackgroundColor(Color.TRANSPARENT);
        screen.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hide();
            }
        });

        LinearLayout panel = new LinearLayout(context);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(10), dp(12), dp(10), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF21B2430);
        bg.setCornerRadius(dp(16));
        bg.setStroke(dp(1), 0x3340C8FF);
        panel.setBackground(bg);
        panel.setClickable(true);

        TextView title = new TextView(context);
        title.setText("鱼鱼想表演哪一个？");
        title.setTextColor(0xFFEAF3FF);
        title.setTextSize(14f);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, 0, 0, dp(6));
        panel.addView(title);

        // ---------------- 大白饭：杂项功能（可折叠） ----------------
        final LinearLayout tools = new LinearLayout(context);
        tools.setOrientation(LinearLayout.VERTICAL);
        boolean dbOpen = context.getSharedPreferences("petfloat", Context.MODE_PRIVATE)
                .getBoolean("dabaifan_open", true);

        final TextView dbArrow = new TextView(context);
        dbArrow.setText(dbOpen ? "▾" : "▸");
        dbArrow.setTextColor(0xFF7FD4FF);
        dbArrow.setTextSize(12f);
        dbArrow.setPadding(0, 0, dp(8), 0);

        TextView dbTitle = new TextView(context);
        dbTitle.setText("🍚 大白饭");
        dbTitle.setTextColor(0xFF7FD4FF);
        dbTitle.setTextSize(12.5f);
        dbTitle.setTypeface(null, android.graphics.Typeface.BOLD);


        LinearLayout dbHead = new LinearLayout(context);
        dbHead.setOrientation(LinearLayout.HORIZONTAL);
        dbHead.setGravity(Gravity.CENTER_VERTICAL);
        dbHead.setPadding(dp(6), dp(8), dp(6), dp(8));
        GradientDrawable dbg = new GradientDrawable();
        dbg.setColor(0x148FD8FF);
        dbg.setCornerRadius(dp(8));
        dbHead.setBackground(dbg);
        dbHead.setClickable(true);
        dbHead.addView(dbArrow);
        dbHead.addView(dbTitle, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        panel.addView(dbHead, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        tools.setVisibility(dbOpen ? View.VISIBLE : View.GONE);
        panel.addView(tools, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        dbHead.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean show = tools.getVisibility() != View.VISIBLE;
                tools.setVisibility(show ? View.VISIBLE : View.GONE);
                dbArrow.setText(show ? "▾" : "▸");
                context.getSharedPreferences("petfloat", Context.MODE_PRIVATE)
                        .edit().putBoolean("dabaifan_open", show).apply();
            }
        });
        addToolRow(tools, "💰", "查 DeepSeek 余额", "看看还剩多少钱", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hide();
                if (listener != null) listener.onCheckBalance();
            }
        });
        addToolRow(tools, "🔑", "DeepSeek API Key", "填了才能查余额", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hide();
                if (listener != null) listener.onEditKey();
            }
        });


        // ---------------- 📱 应用开：多个快捷打开 ----------------
        final LinearLayout appRows = new LinearLayout(context);
        appRows.setOrientation(LinearLayout.VERTICAL);
        boolean appOpen = context.getSharedPreferences("petfloat", Context.MODE_PRIVATE)
                .getBoolean("apps_open", true);

        final TextView appArrow = new TextView(context);
        appArrow.setText(appOpen ? "▾" : "▸");
        appArrow.setTextColor(0xFF7FD4FF);
        appArrow.setTextSize(12f);
        appArrow.setPadding(0, 0, dp(8), 0);

        TextView appTitle = new TextView(context);
        appTitle.setText("📱 应用开");
        appTitle.setTextColor(0xFF7FD4FF);
        appTitle.setTextSize(12.5f);
        appTitle.setTypeface(null, android.graphics.Typeface.BOLD);

        LinearLayout appHead = new LinearLayout(context);
        appHead.setOrientation(LinearLayout.HORIZONTAL);
        appHead.setGravity(Gravity.CENTER_VERTICAL);
        appHead.setPadding(dp(6), dp(8), dp(6), dp(8));
        GradientDrawable ahg = new GradientDrawable();
        ahg.setColor(0x148FD8FF);
        ahg.setCornerRadius(dp(8));
        appHead.setBackground(ahg);
        appHead.setClickable(true);
        appHead.addView(appArrow);
        appHead.addView(appTitle, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout.LayoutParams ahLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        ahLp.topMargin = dp(6);
        panel.addView(appHead, ahLp);

        addToolRow(appRows, "＋", "添加应用", "选一个 App 放进这里", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hide();
                if (listener != null) listener.onAddApp();
            }
        });
        for (final String[] app : AppShortcut.list(context)) {
            View row = appRowView(app[1], app[0], new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    hide();
                    if (listener != null) listener.onLaunchApp(app[1], app[0]);
                }
            });
            row.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    AppShortcut.remove(context, app[1]);
                    hide();
                    if (listener != null) listener.onRemoveApp(app[1], app[0]);
                    return true;
                }
            });
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rlp.setMargins(dp(2), dp(3), dp(2), 0);
            appRows.addView(row, rlp);
        }
        appRows.setVisibility(appOpen ? View.VISIBLE : View.GONE);
        panel.addView(appRows, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        appHead.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean show = appRows.getVisibility() != View.VISIBLE;
                appRows.setVisibility(show ? View.VISIBLE : View.GONE);
                appArrow.setText(show ? "▾" : "▸");
                context.getSharedPreferences("petfloat", Context.MODE_PRIVATE)
                        .edit().putBoolean("apps_open", show).apply();
            }
        });

        // ---------------- 逗逗鱼：所有动作都收在这里 ----------------
        final ScrollView sv = new ScrollView(context);
        sv.setVerticalScrollBarEnabled(true);
        sv.setFadingEdgeLength(dp(10));

        LinearLayout body = new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);

        // 全部展开 / 全部收起
        final TextView allBtn = new TextView(context);
        allBtn.setTextColor(0xFF9FE0FF);
        allBtn.setTextSize(11.5f);
        allBtn.setGravity(Gravity.CENTER);
        GradientDrawable abg = new GradientDrawable();
        abg.setColor(0x1F8FD8FF);
        abg.setCornerRadius(dp(9));
        abg.setStroke(dp(1), 0x335FC8FF);
        allBtn.setBackground(abg);
        allBtn.setClickable(true);
        LinearLayout.LayoutParams abp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(28));
        abp.bottomMargin = dp(4);
        body.addView(allBtn, abp);

        final List<TextView> headers = new ArrayList<>();
        final List<GridLayout> grids = new ArrayList<>();
        final List<String> names = new ArrayList<>();
        int idx = 0;
        for (Map.Entry<String, List<String[]>> e : loadSections().entrySet()) {
            final String headText = e.getKey() + "  ·  " + e.getValue().size();
            names.add(headText);

            final TextView header = new TextView(context);
            header.setTextSize(11.5f);
            header.setTextColor(0xFF7FD4FF);
            header.setPadding(dp(6), dp(8), dp(6), dp(8));
            GradientDrawable hg = new GradientDrawable();
            hg.setColor(0x148FD8FF);
            hg.setCornerRadius(dp(8));
            header.setBackground(hg);
            header.setClickable(true);
            LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            hp.topMargin = dp(4);
            body.addView(header, hp);

            GridLayout grid = new GridLayout(context);
            grid.setColumnCount(3);
            for (String[] item : e.getValue()) {
                grid.addView(makeButton(item[0], item[1]), cellParams());
            }
            body.addView(grid, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

            final boolean openByDefault = (idx == 0);
            grid.setVisibility(openByDefault ? View.VISIBLE : View.GONE);
            header.setText((openByDefault ? "▾  " : "▸  ") + headText);

            header.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    boolean show = grid.getVisibility() != View.VISIBLE;
                    grid.setVisibility(show ? View.VISIBLE : View.GONE);
                    header.setText((show ? "▾  " : "▸  ") + headText);
                    refreshAllBtn(allBtn, grids);
                }
            });

            headers.add(header);
            grids.add(grid);
            idx++;
        }

        allBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean anyClosed = false;
                for (GridLayout g : grids) {
                    if (g.getVisibility() != View.VISIBLE) { anyClosed = true; break; }
                }
                boolean expand = anyClosed;
                for (int i = 0; i < grids.size(); i++) {
                    grids.get(i).setVisibility(expand ? View.VISIBLE : View.GONE);
                    headers.get(i).setText((expand ? "▾  " : "▸  ") + names.get(i));
                }
                allBtn.setText(expand ? "全部收起" : "全部展开");
            }
        });
        refreshAllBtn(allBtn, grids);

        sv.addView(body, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));
        int maxH = Math.min(dp(400), (int) (metrics.heightPixels * 0.56f));
        final LinearLayout.LayoutParams svLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, maxH);

        // 逗逗鱼标题：跟动作分组同一个配色，不额外加颜色
        boolean douOpen = context.getSharedPreferences("petfloat", Context.MODE_PRIVATE)
                .getBoolean("dou_open", true);

        final TextView douArrow = new TextView(context);
        douArrow.setText(douOpen ? "▾" : "▸");
        douArrow.setTextColor(0xFF7FD4FF);
        douArrow.setTextSize(12f);
        douArrow.setPadding(0, 0, dp(8), 0);

        TextView douTitle = new TextView(context);
        douTitle.setText("🐟 逗逗鱼");
        douTitle.setTextColor(0xFF7FD4FF);
        douTitle.setTextSize(12.5f);
        douTitle.setTypeface(null, android.graphics.Typeface.BOLD);


        LinearLayout douHead = new LinearLayout(context);
        douHead.setOrientation(LinearLayout.HORIZONTAL);
        douHead.setGravity(Gravity.CENTER_VERTICAL);
        douHead.setPadding(dp(6), dp(8), dp(6), dp(8));
        GradientDrawable dhg = new GradientDrawable();
        dhg.setColor(0x148FD8FF);
        dhg.setCornerRadius(dp(8));
        douHead.setBackground(dhg);
        douHead.setClickable(true);
        douHead.addView(douArrow);
        douHead.addView(douTitle, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout.LayoutParams dhLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        dhLp.topMargin = dp(6);
        panel.addView(douHead, dhLp);

        sv.setVisibility(douOpen ? View.VISIBLE : View.GONE);
        panel.addView(sv, svLp);
        if (!douOpen) {
            svLp.height = 0;
        }

        douHead.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean show = sv.getVisibility() != View.VISIBLE;
                sv.setVisibility(show ? View.VISIBLE : View.GONE);
                svLp.height = show ? Math.min(dp(400), (int) (context.getResources()
                        .getDisplayMetrics().heightPixels * 0.56f)) : 0;
                sv.setLayoutParams(svLp);
                douArrow.setText(show ? "▾" : "▸");
                context.getSharedPreferences("petfloat", Context.MODE_PRIVATE)
                        .edit().putBoolean("dou_open", show).apply();
            }
        });

        TextView close = new TextView(context);
        close.setText("收起");
        close.setTextColor(0xFFEAF3FF);
        close.setTextSize(12.5f);
        close.setGravity(Gravity.CENTER);
        GradientDrawable cg = new GradientDrawable();
        cg.setColor(0x33FF6B6B);
        cg.setCornerRadius(dp(10));
        close.setBackground(cg);
        close.setClickable(true);
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hide();
            }
        });
        LinearLayout.LayoutParams closeParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(38));
        closeParams.topMargin = dp(8);
        panel.addView(close, closeParams);

        FrameLayout.LayoutParams panelParams = new FrameLayout.LayoutParams(
                panelW, FrameLayout.LayoutParams.WRAP_CONTENT);
        panelParams.gravity = Gravity.CENTER;
        screen.addView(panel, panelParams);

        lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                layoutType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;

        try {
            wm.addView(screen, lp);
            root = screen;
        } catch (Throwable ignored) {
            root = null;
        }
    }

    private int countAll() {
        int n = 0;
        for (List<String[]> l : loadSections().values()) n += l.size();
        return n;
    }

    public void hide() {
        if (root == null) return;
        try {
            wm.removeView(root);
        } catch (Throwable ignored) {
        }
        root = null;
    }

    /** 逗逗鱼里的一行功能；以后加功能照着调一行就行 */
    private void addToolRow(LinearLayout body, String mark, String title, String sub, View.OnClickListener click) {
        View row = toolRowView(mark, title, sub, click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(2), dp(3), dp(2), 0);
        body.addView(row, lp);
    }

    /** 快捷应用的一行：左边放 App 自己的图标 */
    private View appRowView(String pkg, String title, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(10), dp(7), dp(10), dp(7));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0x1FFFFFFF);
        bg.setCornerRadius(dp(10));
        row.setBackground(bg);
        row.setClickable(true);
        row.setOnClickListener(click);

        ImageView icon = new ImageView(context);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(24), dp(24));
        ilp.rightMargin = dp(9);
        row.addView(icon, ilp);
        try {
            icon.setImageDrawable(context.getPackageManager().getApplicationIcon(pkg));
        } catch (Throwable e) {
            icon.setImageResource(android.R.drawable.sym_def_app_icon);
        }

        LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(context);
        t.setText(title);
        t.setTextColor(0xFFEAF3FF);
        t.setTextSize(12f);
        texts.addView(t);
        TextView st = new TextView(context);
        st.setText("点一下打开 · 长按删除");
        st.setTextColor(0xFF8CA0B6);
        st.setTextSize(10f);
        texts.addView(st);
        row.addView(texts, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView chev = new TextView(context);
        chev.setText("›");
        chev.setTextColor(0xFF4C6379);
        chev.setTextSize(14f);
        row.addView(chev);
        return row;
    }

    private View toolRowView(String mark, String title, String sub, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(10), dp(8), dp(10), dp(8));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0x1FFFFFFF);
        bg.setCornerRadius(dp(10));
        row.setBackground(bg);
        row.setClickable(true);
        row.setOnClickListener(click);

        TextView m = new TextView(context);
        m.setText(mark);
        m.setTextSize(12f);
        m.setWidth(dp(26));
        m.setGravity(Gravity.CENTER);
        row.addView(m);

        LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(context);
        t.setText(title);
        t.setTextColor(0xFFEAF3FF);
        t.setTextSize(12f);
        texts.addView(t);
        if (sub != null) {
            TextView st = new TextView(context);
            st.setText(sub);
            st.setTextColor(0xFF8CA0B6);
            st.setTextSize(10f);
            texts.addView(st);
        }
        row.addView(texts, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView chev = new TextView(context);
        chev.setText("›");
        chev.setTextColor(0xFF4C6379);
        chev.setTextSize(14f);
        row.addView(chev);
        return row;
    }

    private TextView toolButton(String text, int color) {
        TextView b = new TextView(context);
        b.setText(text);
        b.setTextColor(0xFFFFFFFF);
        b.setTextSize(11.5f);
        b.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(9));
        b.setBackground(g);
        b.setClickable(true);
        return b;
    }

    /** 顶部的“全部展开/全部收起”按钮文案，跟着分组状态走 */
    private void refreshAllBtn(TextView btn, List<GridLayout> grids) {
        if (btn == null) return;
        boolean anyClosed = false;
        for (GridLayout g : grids) {
            if (g.getVisibility() != View.VISIBLE) { anyClosed = true; break; }
        }
        btn.setText(anyClosed ? "全部展开" : "全部收起");
    }

    private GridLayout.LayoutParams cellParams() {
        GridLayout.LayoutParams p = new GridLayout.LayoutParams();
        p.width = 0;
        p.height = dp(36);
        p.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
        p.setMargins(dp(3), dp(3), dp(3), dp(3));
        return p;
    }

    private TextView makeButton(final String key, final String label) {
        TextView b = new TextView(context);
        b.setText(label);
        b.setTextColor(0xFFEAF3FF);
        b.setTextSize(10.5f);
        b.setGravity(Gravity.CENTER);
        b.setMaxLines(2);
        GradientDrawable g = new GradientDrawable();
        g.setColor(0x2A8FD8FF);
        g.setCornerRadius(dp(9));
        b.setBackground(g);
        b.setClickable(true);
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hide();
                if (listener != null) listener.onPick(key, label);
            }
        });
        return b;
    }
}