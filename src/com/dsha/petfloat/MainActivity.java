package com.dsha.petfloat;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * 控制面板：状态、放出/收起、权限、保活、设置。
 * 内容按「可折叠分组」组织，以后加功能只需要在 onCreate 里多调一次 addSection / addRow。
 */
public class MainActivity extends Activity {

    private static final int C_BG_TOP = 0xFF14203A;
    private static final int C_BG_BOTTOM = 0xFF0A0D13;
    private static final int C_CARD = 0xFF141C29;
    private static final int C_STROKE = 0xFF243247;
    private static final int C_TEXT = 0xFFE9F1FA;
    private static final int C_SUB = 0xFF8CA0B6;
    private static final int C_ACCENT = 0xFF62C7FF;
    private static final int C_GREEN = 0xFF3FCF8E;
    private static final int C_RED = 0xFFFF7A7A;

    private TextView statusChip1, statusChip2, statusChip3;
    private boolean settingsOpen = false;
    private ScrollView scroll;
    private FrameLayout frame;
    private int appliedAlpha;
    private int appliedVer;
    private int cardColor;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            buildMain(savedInstanceState);
        } catch (Throwable t) {
            showCrashFallback(t);
        }
    }

    /** 主界面的搭建过程；万一哪里出错就退到兜底页，不让用户看着闪退 */
    private void buildMain(Bundle savedInstanceState) {
        Nutstore.autoOnOpen(this);

        // 让背景一直铺到状态栏，顶上一块不再是一条黑边
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        frame = new FrameLayout(this);
        Background.applyBackground(this, frame, Background.MAIN);
        appliedAlpha = Background.alpha(this);
        appliedVer = Background.version(this);
        cardColor = Background.cardColor(this);

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(Color.TRANSPARENT);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int topPad = Math.max(statusBarHeight(), dp(12) + dp(34) + dp(20));
        root.setPadding(dp(18), topPad, dp(18), dp(30));
        scroll.addView(root, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // 主操作：左边「把鱼放出来」，中间鲸鱼，右边「收起鱼」
        final View whaleWrap = buildWhale();

        LinearLayout actRow = new LinearLayout(this);
        actRow.setOrientation(LinearLayout.HORIZONTAL);
        actRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView start = bigButton("把鱼放出来", 0xFF3D8BFF, 0xFF2F6FE0);
        start.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!Settings.canDrawOverlays(MainActivity.this) && !isA11yEnabled()) {
                    openOverlaySettings();
                    return;
                }
                startServiceCompat(PetOverlayService.ACTION_SHOW);
                toastLine("鱼已经放出来了，回桌面看看～");
            }
        });
        LinearLayout.LayoutParams startLp = new LinearLayout.LayoutParams(dp(104), dp(46));
        startLp.rightMargin = dp(6);
        actRow.addView(start, startLp);

        actRow.addView(whaleWrap, new LinearLayout.LayoutParams(dp(96), dp(96)));

        TextView stop = bigButton("收起鱼", 0xFF1B2534, 0xFF1B2534);
        stop.setTextColor(C_SUB);
        stop.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startServiceCompat(PetOverlayService.ACTION_HIDE);
                toastLine("鱼收起来了。");
            }
        });
        LinearLayout.LayoutParams stopLp = new LinearLayout.LayoutParams(dp(104), dp(46));
        stopLp.leftMargin = dp(6);
        actRow.addView(stop, stopLp);

        LinearLayout.LayoutParams actLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        root.addView(actRow, actLp);

        // 三个状态小卡片
        LinearLayout chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams chipsLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        chipsLp.topMargin = dp(6);
        root.addView(chips, chipsLp);

        LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(0, dp(58), 1f);
        chipLp.rightMargin = dp(8);
        statusChip1 = chip("悬浮窗", "未授权");
        statusChip1.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openOverlaySettings();
            }
        });
        chips.addView(statusChip1, chipLp);
        statusChip2 = chip("电池", "受限");
        statusChip2.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                requestIgnoreBattery();
            }
        });
        LinearLayout.LayoutParams c2 = new LinearLayout.LayoutParams(0, dp(58), 1f);
        c2.rightMargin = dp(8);
        chips.addView(statusChip2, c2);
        statusChip3 = chip("无障碍保活", "未开启");
        statusChip3.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openA11ySettings();
            }
        });
        chips.addView(statusChip3, new LinearLayout.LayoutParams(0, dp(58), 1f));



        // ---------------- 工作台 ----------------
        LinearLayout g0 = section("鱼鱼私语间", "跟鱼鱼说说话 / 写东西 / 算数", false);
        addRow(g0, "◆", "打开鱼鱼私语间", "用已填的 API Key，问它什么都能答", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent wi = new Intent(MainActivity.this, WorkbenchActivity.class);
                wi.putExtra("t0", System.currentTimeMillis());
                startActivity(wi);
            }
        });
        // 「你和鱼鱼」直接挂进鱼鱼私语间这一组里，不再单开一张卡
        addRow(g0, "🏷", "你和鱼鱼",
                (Bond.call(this).length() > 0 ? "现在是：" + Bond.call(this) : "还没设，点一下填称呼和关系"),
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        showBondDialogMain();
                    }
                });
        root.addView(g0);

        // ---------------- API Key 配置 ----------------
        LinearLayout gKey = section("API Key 配置", "鱼鱼只用这里填的通道，和引擎那边各用各的", false);

        String fishP0 = getSharedPreferences("petfloat", MODE_PRIVATE).getString("wb_fish_provider", "");
        String fishM0 = getSharedPreferences("petfloat", MODE_PRIVATE).getString("wb_fish_model", "");
        long vts = getSharedPreferences("petfloat", MODE_PRIVATE).getLong("wb_verified_ts", 0);
        String vAgo = "";
        if (vts > 0) {
            long mins = (System.currentTimeMillis() - vts) / 60000L;
            vAgo = mins < 1 ? "刚验过" : (mins < 60 ? mins + " 分钟前验过" : (mins / 60) + " 小时前验过");
        } else vAgo = "还没试过";
        addRow(gKey, "🐟", "鱼鱼用哪个模型",
                ((fishP0 != null && fishP0.length() > 0)
                        ? "现在： " + fishP0 + " / " + fishM0 + " · "
                        : "跟随引擎默认 · ") + vAgo,
                new View.OnClickListener() {
                    @Override public void onClick(View v) { showFishManualDialog(); }
                });
        addRow(gKey, "＋", "自己加一条通道", "名字、地址、模型、Key 自己填，比如豆包", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showNewChannelDialog();
            }
        });
        String curCh = ApiChannels.current(this);
        java.util.ArrayList<ApiChannels.Item> shownList = new java.util.ArrayList<ApiChannels.Item>();
        for (final ApiChannels.Item it : ApiChannels.all(this)) {
            // 5.123：预置但没填 Key 的不显示；引擎里有的（DeepSeek）和自己加的才显示
            boolean keep = "self".equals(it.src) || "engine".equals(it.src)
                    || it.key.length() > 8 || it.name.equals("DeepSeek");
            if (keep) shownList.add(it);
        }
        for (final ApiChannels.Item it : shownList) {
            String sub;
            if (it.key.length() > 8) sub = "已填 · " + (it.model.length() > 0 ? it.model : "模型待填");
            else if ("engine".equals(it.via)) sub = "引擎里已有 · " + (it.model.length() > 0 ? it.model : "用引擎登录的 Key");
            else sub = it.model.length() > 0 ? "没填 Key · " + it.model : "还没配";
            if ("engine".equals(it.src)) sub = "引擎里已有 · " + sub;
            if (it.name.equals(curCh)) sub = "● 正在用 · " + sub;
            addRow(gKey, "🔑", it.name, sub, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if ("engine".equals(it.via) && it.key.length() <= 8) {
                        new android.app.AlertDialog.Builder(MainActivity.this)
                                .setTitle(it.name)
                                .setMessage("这条是引擎里自带的，Key 存在原生设置里，App 不另存。\n\n点「从引擎同步」就能把它的地址和模型拉过来；想换 Key 就去原生页「模型」里改。")
                                .setPositiveButton("知道了", null)
                                .show();
                    } else {
                        showChannelDialog(it);
                    }
                }
            });
        }
        root.addView(gKey);

        // ---------------- 分组 3：玩法 ----------------
        LinearLayout g3 = section("怎么玩", "几个不太明显的操作", false);
        addRow(g3, "☰", "长按鱼鱼 = 打开动作菜单", "106 个动作，分好组了", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toastLine("把鱼放出来后，长按它试试～");
            }
        });
        addRow(g3, "→", "拖到屏幕边缘 = 探头偷看", "只露一个脑袋在边上", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toastLine("拖到左/右边缘松手，它就会探头。");
            }
        });
        addRow(g3, "↕", "拖动时它会被拎起来挣扎", "松手就回到待机", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toastLine("按下去拖一拖就知道了。");
            }
        });
        root.addView(g3);

        TextView footer = new TextView(this);
        footer.setText("鱼鱼 · 吃白饭的蓝色大肥鱼");
        footer.setTextColor(0xFF4A5B6E);
        footer.setTextSize(11f);
        footer.setGravity(Gravity.CENTER);
        footer.setPadding(0, dp(18), 0, 0);
        root.addView(footer);

        frame.addView(scroll, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        // 页面浓度逐个子控件设，鲸鱼单独用自己的浓度
        float alpha = Background.contentAlpha(this);
        setPageAlpha(root, whaleWrap, alpha);
        scroll.setAlpha(1f);
        whaleWrap.setAlpha(Background.whaleAlpha(this) / 100f);
        // 顶部三横线：最后加进来，压在最上层，一定点得到
        TextView topMenu = buildMenuIcon();
        FrameLayout.LayoutParams tmlp = new FrameLayout.LayoutParams(dp(56), dp(34));
        tmlp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        tmlp.topMargin = dp(12);
        frame.addView(topMenu, tmlp);

        addGear(Math.max(0.50f, alpha));
        setContentView(frame);
        refreshStatus(null);
    }

    /** 兜底页：把出错原因直接写在屏幕上，方便截图定位 */
    private void showCrashFallback(Throwable t) {
        try {
            java.io.StringWriter sw = new java.io.StringWriter();
            java.io.PrintWriter pw = new java.io.PrintWriter(sw);
            t.printStackTrace(pw);
            String txt = sw.toString();
            if (txt.length() > 3000) txt = txt.substring(0, 3000);
            ScrollView sc = new ScrollView(this);
            sc.setBackgroundColor(0xFF0F1518);
            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setPadding(dp(18), dp(40), dp(18), dp(24));
            TextView tv = new TextView(this);
            tv.setText("主界面启动时出错了，把这一屏截图发我就能修：\n\n" + txt);
            tv.setTextColor(0xFFE6EDF0);
            tv.setTextSize(11f);
            tv.setTextIsSelectable(true);
            box.addView(tv);
            TextView open = bigButton("直接进私语间", 0xFF3D8BFF, 0xFF2F6FE0);
            open.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    try {
                        startActivity(new Intent(MainActivity.this, WorkbenchActivity.class));
                    } catch (Throwable ignored) {
                    }
                }
            });
            LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(46));
            olp.topMargin = dp(18);
            box.addView(open, olp);
            TextView gear = bigButton("打开设置", 0xFF1B2534, 0xFF1B2534);
            gear.setTextColor(C_SUB);
            gear.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    try {
                        startActivity(new Intent(MainActivity.this, SettingsActivity.class));
                    } catch (Throwable ignored) {
                    }
                }
            });
            LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(46));
            glp.topMargin = dp(10);
            box.addView(gear, glp);
            sc.addView(box);
            setContentView(sc);
        } catch (Throwable ignored) {
        }
    }

    /** 上一次如果崩过，把堆栈摆出来，方便直接截图定位 */
    private void showLastCrash() {
        try {
            final java.io.File f = new java.io.File(getFilesDir(), PetApp.CRASH_FILE);
            if (!f.exists()) return;
            java.io.BufferedReader br = new java.io.BufferedReader(
                    new java.io.InputStreamReader(new java.io.FileInputStream(f), "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String l;
            while ((l = br.readLine()) != null) sb.append(l).append('\n');
            br.close();
            String txt = sb.toString();
            if (txt.length() > 4000) txt = txt.substring(0, 4000);

            android.widget.ScrollView sv = new android.widget.ScrollView(this);
            android.widget.TextView tv = new android.widget.TextView(this);
            tv.setText(txt);
            tv.setTextSize(11f);
            tv.setTextColor(0xFF223344);
            tv.setPadding(dp(16), dp(10), dp(16), dp(10));
            tv.setTextIsSelectable(true);
            sv.addView(tv);
            sv.setPadding(0, dp(8), 0, 0);

            new android.app.AlertDialog.Builder(this)
                    .setTitle("上次崩溃记录（截图发我就能修）")
                    .setView(sv)
                    .setPositiveButton("知道了", new android.content.DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(android.content.DialogInterface d, int i) {
                            f.delete();
                        }
                    })
                    .setCancelable(false)
                    .show();
        } catch (Throwable ignored) {}
    }

    /* ---------------- 顶部 ---------------- */

    private int statusBarHeight() {
        int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id > 0 ? getResources().getDimensionPixelSize(id) : dp(24);
    }

    /** 递归给页面内容设浓度，跳过鲸鱼那一支 */
    private void setPageAlpha(android.view.ViewGroup parent, View skip, float alpha) {
        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            if (child == skip) continue;
            if (child instanceof android.view.ViewGroup && containsView((android.view.ViewGroup) child, skip)) {
                setPageAlpha((android.view.ViewGroup) child, skip, alpha);
            } else {
                child.setAlpha(alpha);
            }
        }
    }

    private boolean containsView(android.view.ViewGroup group, View target) {
        if (target == null) return false;
        for (int i = 0; i < group.getChildCount(); i++) {
            View c = group.getChildAt(i);
            if (c == target) return true;
            if (c instanceof android.view.ViewGroup && containsView((android.view.ViewGroup) c, target)) return true;
        }
        return false;
    }

    private TextView buildMenuIcon() {
        TextView menu = new TextView(this);
        menu.setText("☰");
        menu.setTextColor(0xFFFFFFFF);
        menu.setTextSize(23f);
        menu.setTypeface(null, android.graphics.Typeface.BOLD);
        menu.setGravity(Gravity.CENTER);
        menu.setClickable(true);
        menu.setAlpha(0.60f);   // 浓度 60%
        menu.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                AlphaMenu.show(MainActivity.this, Background.MAIN);
            }
        });
        return menu;
    }

    private View buildWhale() {
        android.widget.ImageView whale = new android.widget.ImageView(this);
        try {
            java.io.InputStream is = getAssets().open("whale.png");
            android.graphics.Bitmap bm = android.graphics.BitmapFactory.decodeStream(is);
            is.close();
            whale.setImageBitmap(bm);
        } catch (Throwable ignore) {
        }
        whale.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        whale.setClickable(true);
        whale.setContentDescription("进入人物界面");
        whale.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new android.content.Intent(MainActivity.this, WelcomeActivity.class));
            }
        });
        LinearLayout wrap = new LinearLayout(this);
        wrap.setGravity(Gravity.CENTER);
        wrap.setPadding(0, 0, 0, 0);
        LinearLayout.LayoutParams iw = new LinearLayout.LayoutParams(dp(88), dp(88));
        iw.leftMargin = dp(15);   // 图形本身重心偏左，往右挪一点看起来才居中
        wrap.addView(whale, iw);
        whale.setTranslationY(-dp(15));
        return wrap;
    }

    private void addGear(float alpha) {
        TextView gear = new TextView(this);
        gear.setText("⚙");
        gear.setTextColor(C_TEXT);
        gear.setTextSize(19f);
        gear.setGravity(Gravity.CENTER);
        GradientDrawable gb = new GradientDrawable();
        gb.setColor(0xFF1B2534);
        gb.setCornerRadius(dp(18));
        gb.setStroke(dp(1), C_STROKE);
        gear.setBackground(gb);
        gear.setClickable(true);
        gear.setAlpha(alpha);
        gear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openSettings();
            }
        });
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(36), dp(36),
                Gravity.TOP | Gravity.END);
        lp.topMargin = dp(18);
        lp.rightMargin = dp(16);
        frame.addView(gear, lp);
    }

    /* ---------------- 可折叠分组 ---------------- */

    /** 建一个可折叠分组，返回容器（往里加行就行） */
    private LinearLayout section(final String title, String subtitle, boolean expanded) {
        final LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(cardColor);
        bg.setCornerRadius(dp(16));
        bg.setStroke(dp(1), C_STROKE);
        card.setBackground(bg);
        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cardLp.topMargin = dp(12);

        final LinearLayout headerRow = new LinearLayout(this);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);
        headerRow.setPadding(dp(14), dp(13), dp(14), dp(13));
        headerRow.setClickable(true);

        final TextView arrow = new TextView(this);
        arrow.setText(expanded ? "▾" : "▸");
        arrow.setTextColor(C_ACCENT);
        arrow.setTextSize(13f);
        arrow.setPadding(0, 0, dp(10), 0);
        headerRow.addView(arrow);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(C_TEXT);
        t.setTextSize(14.5f);
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        texts.addView(t);
        if (subtitle != null) {
            TextView st = new TextView(this);
            st.setText(subtitle);
            st.setTextColor(C_SUB);
            st.setTextSize(11.5f);
            st.setPadding(0, dp(2), 0, 0);
            texts.addView(st);
        }
        headerRow.addView(texts, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(headerRow);

        final LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, 0, 0, dp(8));
        body.setVisibility(expanded ? View.VISIBLE : View.GONE);
        card.addView(body);

        headerRow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean show = body.getVisibility() != View.VISIBLE;
                body.setVisibility(show ? View.VISIBLE : View.GONE);
                arrow.setText(show ? "▾" : "▸");
            }
        });
        // 把 body 挂在 card 上，方便外部继续 addView（外部拿到的是 card，取 body 用最后一个子 View）
        card.setTag(body);
        return card;
    }

    /** 往分组里加一行 */
    private void addRow(LinearLayout sectionCard, String mark, String title, String sub, View.OnClickListener click) {
        LinearLayout body = bodyOf(sectionCard);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(11), dp(14), dp(11));
        GradientDrawable rb = new GradientDrawable();
        rb.setColor(0x55101824);
        rb.setCornerRadius(dp(12));
        row.setBackground(rb);
        row.setClickable(true);
        row.setOnClickListener(click);

        TextView m = new TextView(this);
        m.setText(mark);
        m.setTextColor(C_ACCENT);
        m.setTextSize(13f);
        m.setGravity(Gravity.CENTER);
        m.setWidth(dp(30));
        row.addView(m);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(C_TEXT);
        t.setTextSize(13.5f);
        texts.addView(t);
        if (sub != null) {
            TextView s = new TextView(this);
            s.setText(sub);
            s.setTextColor(C_SUB);
            s.setTextSize(11f);
            s.setPadding(0, dp(2), 0, 0);
            texts.addView(s);
        }
        row.addView(texts, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView chev = new TextView(this);
        chev.setText("›");
        chev.setTextColor(0xFF4C6379);
        chev.setTextSize(16f);
        row.addView(chev);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(8), dp(4), dp(8), 0);
        body.addView(row, lp);
    }

    private void addRow(LinearLayout sectionCard, String mark, String title, String sub, Runnable action) {
        addRow(sectionCard, mark, title, sub, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                action.run();
            }
        });
    }

    private void showBondDialogMain() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setPadding(dp(18), dp(12), dp(10), dp(4));

        final android.widget.EditText nameIn = new android.widget.EditText(this);
        nameIn.setSingleLine(true);
        nameIn.setTextSize(13f);
        nameIn.setHint("称呼：阿泽");
        nameIn.setText(Bond.name(this));
        nameIn.setPadding(dp(10), dp(8), dp(10), dp(8));

        final android.widget.EditText relIn = new android.widget.EditText(this);
        relIn.setSingleLine(true);
        relIn.setTextSize(13f);
        relIn.setHint("关系：男朋友");
        relIn.setText(Bond.rel(this));
        relIn.setPadding(dp(10), dp(8), dp(10), dp(8));

        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        l1.rightMargin = dp(8);
        box.addView(nameIn, l1);
        box.addView(relIn, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        new android.app.AlertDialog.Builder(this)
                .setTitle("你和鱼鱼")
                .setMessage("左边写鱼鱼怎么叫你，右边写你对鱼鱼是谁，两段会拼在一起。")
                .setView(box)
                .setPositiveButton("保存", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int which) {
                        Bond.saveName(MainActivity.this,
                                nameIn.getText() == null ? "" : nameIn.getText().toString());
                        Bond.saveRel(MainActivity.this,
                                relIn.getText() == null ? "" : relIn.getText().toString());
                        runOnUiThread(new Runnable() {
                            @Override public void run() { recreate(); }
                        });
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /** 一条通道：地址 / 模型 / Key，保存后可以选为当前聊天通道 */
    // 5.122：自己加一条通道（名字/地址/模型/Key 全手填）
    private void showNewChannelDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(10), dp(18), dp(2));

        final android.widget.EditText nameIn = new android.widget.EditText(this);
        nameIn.setSingleLine(true);
        nameIn.setTextSize(12.5f);
        nameIn.setHint("名字，例如 豆包");
        box.addView(nameIn);

        final android.widget.EditText baseIn = new android.widget.EditText(this);
        baseIn.setSingleLine(true);
        baseIn.setTextSize(12.5f);
        baseIn.setHint("地址，例如 https://ark.cn-beijing.volces.com/api/v3");
        box.addView(baseIn);

        final android.widget.EditText modelIn = new android.widget.EditText(this);
        modelIn.setSingleLine(true);
        modelIn.setTextSize(12.5f);
        modelIn.setHint("模型名，例如 doubao-seed-2-1-lite-260915");
        box.addView(modelIn);

        final android.widget.EditText keyIn = new android.widget.EditText(this);
        keyIn.setSingleLine(true);
        keyIn.setTextSize(12.5f);
        keyIn.setHint("Key（只存在本机）");
        keyIn.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        box.addView(keyIn);

        final android.widget.EditText provIdIn = new android.widget.EditText(this);
        provIdIn.setSingleLine(true);
        provIdIn.setTextSize(12.5f);
        provIdIn.setHint("引擎里的提供商ID（原生页那个，比如 doubao / tianyi）");
        box.addView(provIdIn);

        addModelAssist(box, baseIn, modelIn, keyIn, provIdIn);

        new android.app.AlertDialog.Builder(this)
                .setTitle("加一条通道")
                .setMessage("填完点“测一下通不通”，绿了再保存；保存后鱼鱼立刻用这条。")
                .setView(box)
                .setPositiveButton("保存并启用", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int which) {
                        String nm = nameIn.getText().toString().trim();
                        if (nm.length() == 0) nm = "自定义通道";
                        ApiChannels.Item it = new ApiChannels.Item();
                        it.name = nm;
                        it.via = "self";
                        it.base = baseIn.getText().toString().trim();
                        it.model = modelIn.getText().toString().trim();
                        it.key = keyIn.getText().toString().trim();
                        it.src = "self";
                        ApiChannels.upsert(MainActivity.this, it);
                        ApiChannels.use(MainActivity.this, it);
                        android.widget.Toast.makeText(MainActivity.this,
                                nm + " 已设为当前通道", android.widget.Toast.LENGTH_SHORT).show();
                        recreate();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showChannelDialog(final ApiChannels.Item item) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(10), dp(18), dp(2));

        final android.widget.EditText baseIn = new android.widget.EditText(this);
        baseIn.setSingleLine(true);
        baseIn.setTextSize(12.5f);
        baseIn.setHint("接口地址，例如 https://api.deepseek.com/v1");
        baseIn.setText(item.base);
        box.addView(baseIn);

        final android.widget.EditText modelIn = new android.widget.EditText(this);
        modelIn.setSingleLine(true);
        modelIn.setTextSize(12.5f);
        modelIn.setHint("模型名，例如 deepseek-chat");
        modelIn.setText(item.model);
        box.addView(modelIn);

        final android.widget.EditText keyIn = new android.widget.EditText(this);
        keyIn.setSingleLine(true);
        keyIn.setTextSize(12.5f);
        keyIn.setHint("Key（只存在本机）");
        keyIn.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        keyIn.setText(item.key);
        box.addView(keyIn);

        addModelAssist(box, baseIn, modelIn, keyIn);

        // 5.118：当场测一下这条通道通不通，别等聊天时才发现填错
        final android.widget.TextView testBtn = new android.widget.TextView(this);
        testBtn.setText("测一下这条通道通不通");
        testBtn.setTextSize(12.5f);
        testBtn.setTextColor(0xFF2F6FE0);
        testBtn.setGravity(android.view.Gravity.CENTER);
        testBtn.setPadding(dp(10), dp(10), dp(10), dp(10));
        testBtn.setClickable(true);
        testBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                testChannel(baseIn.getText().toString().trim(),
                        modelIn.getText().toString().trim(),
                        keyIn.getText().toString().trim(),
                        testBtn);
            }
        });
        box.addView(testBtn);

        new android.app.AlertDialog.Builder(this)
                .setTitle(item.name)
                .setMessage("地址以 /v1 这类 OpenAI 兼容接口为准；豆包用方舟的 /api/v3，模型填你的接入点 ID。")
                .setView(box)
                .setPositiveButton("保存并启用", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int which) {
                        item.base = baseIn.getText().toString().trim();
                        item.model = modelIn.getText().toString().trim();
                        item.key = keyIn.getText().toString().trim();
                        ApiChannels.upsert(MainActivity.this, item);
                        ApiChannels.use(MainActivity.this, item);
                        android.widget.Toast.makeText(MainActivity.this,
                                item.name + " 已设为当前通道", android.widget.Toast.LENGTH_SHORT).show();
                        recreate();
                    }
                })
                .setNeutralButton("只保存", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int which) {
                        item.base = baseIn.getText().toString().trim();
                        item.model = modelIn.getText().toString().trim();
                        item.key = keyIn.getText().toString().trim();
                        ApiChannels.upsert(MainActivity.this, item);
                        recreate();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    // 5.126：模型不用记——按地址给常用档位，也能从服务商直接拉清单
    private void addModelAssist(LinearLayout box,
                                final android.widget.EditText baseIn,
                                final android.widget.EditText modelIn,
                                final android.widget.EditText keyIn) {
        addModelAssist(box, baseIn, modelIn, keyIn, null);
    }

    private void addModelAssist(LinearLayout box,
                                final android.widget.EditText baseIn,
                                final android.widget.EditText modelIn,
                                final android.widget.EditText keyIn,
                                final android.widget.EditText provIdIn) {
        android.widget.TextView tip = new android.widget.TextView(this);
        tip.setText("常用档位（点一下自动填模型名）");
        tip.setTextSize(11.5f);
        tip.setTextColor(0xFF8A94A6);
        tip.setPadding(dp(2), dp(8), dp(2), dp(4));
        box.addView(tip);

        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        hs.addView(chips);
        box.addView(hs);

        String base = baseIn.getText().toString().trim();
        String[] names;
        String[] ids;
        if (base.indexOf("ark.cn-beijing") >= 0 || base.indexOf("volces") >= 0) {
            names = new String[]{"豆包 Lite", "豆包 Turbo", "豆包 Pro", "GLM-5.4"};
            ids = new String[]{"doubao-seed-2-1-lite-260915",
                    "doubao-seed-2-1-turbo-260628",
                    "doubao-seed-2-1-pro-260915",
                    "glm-5-4-261123"};
        } else if (base.indexOf("deepseek") >= 0) {
            names = new String[]{"deepseek-chat", "deepseek-reasoner"};
            ids = new String[]{"deepseek-chat", "deepseek-reasoner"};
        } else {
            names = new String[]{};
            ids = new String[]{};
        }
        for (int i = 0; i < names.length; i++) {
            final String id = ids[i];
            android.widget.TextView chip = new android.widget.TextView(this);
            chip.setText(names[i]);
            chip.setTextSize(12f);
            chip.setTextColor(0xFF1E2733);
            chip.setPadding(dp(12), dp(7), dp(12), dp(7));
            chip.setBackgroundColor(0xFFEFF3F8);
            chip.setClickable(true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(8);
            chip.setLayoutParams(lp);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { modelIn.setText(id); }
            });
            chips.addView(chip);
        }

        android.widget.TextView fetch = new android.widget.TextView(this);
        fetch.setText("⇣ 拉取模型清单（只留引擎也认得的）");
        fetch.setTextSize(12.5f);
        fetch.setTextColor(0xFF2F6FE0);
        fetch.setGravity(android.view.Gravity.CENTER);
        fetch.setPadding(dp(10), dp(10), dp(10), dp(10));
        fetch.setClickable(true);
        fetch.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String pid = provIdIn == null ? "" : provIdIn.getText().toString().trim();
                fetchModels(baseIn.getText().toString().trim(),
                        keyIn.getText().toString().trim(), modelIn, fetch, pid);
            }
        });
        box.addView(fetch);
    }

    private void fetchModels(final String base, final String key,
                             final android.widget.EditText modelIn,
                             final android.widget.TextView btn) {
        fetchModels(base, key, modelIn, btn, "");
    }

    private void fetchModels(final String base, final String key,
                             final android.widget.EditText modelIn,
                             final android.widget.TextView btn,
                             final String provId) {
        if (base.length() == 0 || key.length() < 8) {
            android.widget.Toast.makeText(this, "先把地址和 Key 填上再拉清单",
                    android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        btn.setText("正在拉清单…");
        new Thread(new Runnable() {
            @Override public void run() {
                final String[] ids = new String[]{};
                java.util.ArrayList<String> got = new java.util.ArrayList<String>();
                String err = "";
                java.net.HttpURLConnection c = null;
                try {
                    String url = base;
                    while (url.endsWith("/")) url = url.substring(0, url.length() - 1);
                    if (!url.endsWith("/models")) url = url + "/models";
                    c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
                    c.setRequestMethod("GET");
                    c.setConnectTimeout(15000);
                    c.setReadTimeout(30000);
                    c.setRequestProperty("Authorization", "Bearer " + key);
                    int code = c.getResponseCode();
                    if (code == 200) {
                        java.io.InputStream is = c.getInputStream();
                        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                        byte[] buf = new byte[4096];
                        int n;
                        while ((n = is.read(buf)) > 0) bo.write(buf, 0, n);
                        is.close();
                        org.json.JSONObject o = new org.json.JSONObject(bo.toString("UTF-8"));
                        org.json.JSONArray arr = o.optJSONArray("data");
                        if (arr == null) arr = o.optJSONArray("models");
                        if (arr != null) {
                            for (int i = 0; i < arr.length() && got.size() < 60; i++) {
                                Object it = arr.opt(i);
                                if (it instanceof org.json.JSONObject) {
                                    String id = ((org.json.JSONObject) it).optString("id",
                                            ((org.json.JSONObject) it).optString("model", ""));
                                    if (id.length() > 0 && !got.contains(id)) got.add(id);
                                } else if (it instanceof String) {
                                    String id = (String) it;
                                    if (!got.contains(id)) got.add(id);
                                }
                            }
                        }
                    } else {
                        err = "服务商回了 HTTP " + code + "（可能 Key 不对或没权限）";
                    }
                } catch (Throwable t) {
                    err = (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
                } finally {
                    if (c != null) c.disconnect();
                }
                // 5.127：拉完不直接丢给你挑——先每个模型发一句话（限 1 token）探活
                java.util.ArrayList<String> ok = new java.util.ArrayList<String>();
                java.util.ArrayList<String> bad = new java.util.ArrayList<String>();
                final java.util.LinkedHashMap<String, Integer> stat = new java.util.LinkedHashMap<String, Integer>();
                if (got.size() > 0) {
                    for (String id : got) {
                        int code = probeCode(base, id, key);
                        if (code == 200) ok.add(id);
                        else {
                            bad.add(id);
                            Integer cnt = stat.get("HTTP " + code);
                            stat.put("HTTP " + code, cnt == null ? 1 : cnt + 1);
                        }
                    }
                }
                // 5.139：核对“引擎认不认得”，不知道提供商叫什么都行——自动挨个试
                java.util.ArrayList<String> engineOk = new java.util.ArrayList<String>();
                String engineNote = "";
                String usedProv = provId;
                if (ok.size() > 0) {
                    EngineClient cl2 = null;
                    String tmpSid = "";
                    try {
                        cl2 = EngineClient.open(MainActivity.this);
                        tmpSid = cl2.createSession("鱼鱼验模型");
                    } catch (Throwable ignored) {}
                    if (tmpSid.length() == 0) {
                        engineNote = "（连不上引擎，没法核对）";
                    } else {
                        // 引擎里到底有哪些提供商：先把 settings/describe 里的 provider 全挖出来
                        java.util.ArrayList<String> provs = new java.util.ArrayList<String>();
                        if (provId.length() > 0) provs.add(provId);
                        try {
                            Object rawSet = cl2.rpcFlat("settings/describe", new org.json.JSONObject());
                            java.util.ArrayList<String> pairs0 = new java.util.ArrayList<String>();
                            collectPairs(rawSet, "", pairs0);
                            for (String pm : pairs0) {
                                int sl = pm.indexOf('/');
                                if (sl > 0) {
                                    String pv = pm.substring(0, sl);
                                    if (!provs.contains(pv)) provs.add(pv);
                                }
                            }
                        } catch (Throwable ignored) {}
                        // 拿第一个能跑通的模型名去试每个提供商，谁收就认谁
                        String probeModel = ok.get(0);
                        for (String pv : provs) {
                            try {
                                org.json.JSONObject sel = new org.json.JSONObject();
                                sel.put("sessionId", tmpSid);
                                sel.put("provider", pv);
                                sel.put("model", probeModel);
                                cl2.rpcFlat("session/selectModel", sel);
                                usedProv = pv;
                                break;
                            } catch (Throwable ignored) {}
                        }
                        if (usedProv.length() > 0) {
                            for (String id : ok) {
                                try {
                                    org.json.JSONObject sel = new org.json.JSONObject();
                                    sel.put("sessionId", tmpSid);
                                    sel.put("provider", usedProv);
                                    sel.put("model", id);
                                    cl2.rpcFlat("session/selectModel", sel);
                                    engineOk.add(id);
                                } catch (Throwable ignored) {}
                            }
                        }
                        engineNote = usedProv.length() == 0
                                ? "（引擎里没找到认这个名字的提供商，列表只能代表这个地址能用）"
                                : "（引擎那边叫 " + usedProv + "，认得 " + engineOk.size() + " / 地址能跑 " + ok.size() + " 个）";
                        if (usedProv.length() > 0 && engineOk.size() > 0) {
                            ok.clear();
                            ok.addAll(engineOk);
                        }
                    }
                }
                final String usedProvF = usedProv;
                final String engineNoteF = engineNote;
                final java.util.ArrayList<String> list = ok;
                final java.util.ArrayList<String> all = got;
                final java.util.ArrayList<String> failed = bad;
                final String er = err;
                final StringBuilder st = new StringBuilder();
                for (java.util.Map.Entry<String, Integer> e : stat.entrySet())
                    st.append(e.getKey()).append(" × ").append(e.getValue()).append(" ");
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        btn.setText("⇣ 拉取这个地址能用的模型清单");
                        if (all.size() == 0) {
                            new android.app.AlertDialog.Builder(MainActivity.this)
                                    .setTitle("没拉到清单")
                                    .setMessage(er.length() == 0
                                            ? "这个地址不提供模型清单（比如火山方舟）。直接用上面的常用档位点一下填名字就行。"
                                            : er)
                                    .setPositiveButton("知道了", null).show();
                            return;
                        }
                        if (list.size() > 0) {
                            final String[] arr = list.toArray(new String[0]);
                            new android.app.AlertDialog.Builder(MainActivity.this)
                                    .setTitle("能用的模型（" + arr.length + " 个，两边都认）" + engineNoteF)
                                    .setItems(arr, new android.content.DialogInterface.OnClickListener() {
                                        @Override public void onClick(android.content.DialogInterface d, int which) {
                                            String id = arr[which];
                                            modelIn.setText(id);
                                            if (usedProvF.length() > 0) {
                                                getSharedPreferences("petfloat", MODE_PRIVATE).edit()
                                                        .putString("wb_fish_provider", usedProvF)
                                                        .putString("wb_fish_model", id)
                                                        .putLong("wb_verified_ts", System.currentTimeMillis())
                                                        .apply();
                                                android.widget.Toast.makeText(MainActivity.this,
                                                        "鱼鱼下一句就用 " + usedProvF + " / " + id,
                                                        android.widget.Toast.LENGTH_LONG).show();
                                            }
                                        }
                                    })
                                    .setNegativeButton("取消", null).show();
                        } else {
                            new android.app.AlertDialog.Builder(MainActivity.this)
                                    .setTitle("一个都没试通")
                                    .setMessage("拉到了 " + all.size() + " 个模型，逐个试了一遍都没通过：" + st.toString()
                                            + "\n\n403 一般是没开通/欠费；401 是 Key 不对。\n要看完整清单就点下面。")
                                    .setPositiveButton("看完整清单", new android.content.DialogInterface.OnClickListener() {
                                        @Override public void onClick(android.content.DialogInterface d, int which) {
                                            final String[] arr = all.toArray(new String[0]);
                                            new android.app.AlertDialog.Builder(MainActivity.this)
                                                    .setTitle("全部模型（共 " + arr.length + " 个，未验证）")
                                                    .setItems(arr, new android.content.DialogInterface.OnClickListener() {
                                                        @Override public void onClick(android.content.DialogInterface d2, int w) {
                                                            modelIn.setText(arr[w]);
                                                        }
                                                    })
                                                    .setNegativeButton("取消", null).show();
                                        }
                                    })
                                    .setNegativeButton("不了", null).show();
                        }
                    }
                });
            }
        }).start();
    }

    // 5.127：一句话、只留 1 个 token，代价最小地测这个模型能不能用
    private int probeCode(String base, String model, String key) {
        java.net.HttpURLConnection c = null;
        try {
            String url = base;
            while (url.endsWith("/")) url = url.substring(0, url.length() - 1);
            if (!url.endsWith("/chat/completions")) url = url + "/chat/completions";
            c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
            c.setRequestMethod("POST");
            c.setConnectTimeout(12000);
            c.setReadTimeout(20000);
            c.setRequestProperty("Content-Type", "application/json");
            c.setRequestProperty("Authorization", "Bearer " + key);
            c.setDoOutput(true);
            org.json.JSONObject o = new org.json.JSONObject();
            o.put("model", model);
            o.put("max_tokens", 1);
            org.json.JSONArray msgs = new org.json.JSONArray();
            org.json.JSONObject m = new org.json.JSONObject();
            m.put("role", "user");
            m.put("content", "hi");
            msgs.put(m);
            o.put("messages", msgs);
            java.io.OutputStream os = c.getOutputStream();
            os.write(o.toString().getBytes("UTF-8"));
            os.close();
            return c.getResponseCode();
        } catch (Throwable t) {
            return -1;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /** 真发一条最短的请求过去，看看到底是哪一步不对 */
    private void testChannel(final String base, final String model, final String key,
                             final android.widget.TextView btn) {
        if (base.length() == 0 || model.length() == 0 || key.length() < 8) {
            android.widget.Toast.makeText(this, "地址、模型、Key 三项都填全了再测",
                    android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        btn.setText("正在测…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String result = doTest(base, model, key);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        btn.setText("测一下这条通道通不通");
                        new android.app.AlertDialog.Builder(MainActivity.this)
                                .setTitle("测试结果")
                                .setMessage(result)
                                .setPositiveButton("知道了", null)
                                .show();
                    }
                });
            }
        }).start();
    }

    private String doTest(String base, String model, String key) {
        java.net.HttpURLConnection c = null;
        try {
            String url = base;
            while (url.endsWith("/")) url = url.substring(0, url.length() - 1);
            if (!url.endsWith("/chat/completions")) url = url + "/chat/completions";
            c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
            c.setRequestMethod("POST");
            c.setConnectTimeout(15000);
            c.setReadTimeout(40000);
            c.setRequestProperty("Content-Type", "application/json");
            c.setRequestProperty("Authorization", "Bearer " + key);
            c.setDoOutput(true);
            org.json.JSONObject body = new org.json.JSONObject();
            body.put("model", model);
            org.json.JSONArray msgs = new org.json.JSONArray();
            org.json.JSONObject m = new org.json.JSONObject();
            m.put("role", "user");
            m.put("content", "只回两个字：在的");
            msgs.put(m);
            body.put("messages", msgs);
            body.put("max_tokens", 24);
            body.put("stream", false);
            java.io.OutputStream os = c.getOutputStream();
            os.write(body.toString().getBytes("UTF-8"));
            os.flush();
            os.close();
            int code = c.getResponseCode();
            java.io.InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            String text = "";
            if (in != null) {
                java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                in.close();
                text = new String(bo.toByteArray(), "UTF-8");
            }
            if (code == 200) {
                String said = "";
                try {
                    org.json.JSONObject o = new org.json.JSONObject(text);
                    org.json.JSONArray ch = o.optJSONArray("choices");
                    if (ch != null && ch.length() > 0) {
                        org.json.JSONObject c0 = ch.optJSONObject(0);
                        if (c0 != null) {
                            org.json.JSONObject msg = c0.optJSONObject("message");
                            if (msg != null) said = msg.optString("content", "");
                        }
                    }
                } catch (Throwable ignored) {}
                return "通了，模型回了：" + (said.length() > 0 ? said : "（空回复）")
                        + "\n\n这条可以直接启用。";
            }
            if (code == 401) {
                return "Key 被拒了（HTTP 401）。\n这根 Key 无效、被停用，或者复制时带了空格。去控制台重新生成一根再试。";
            }
            if (code == 403) {
                return "Key 是有效的，但没这个模型的权限（HTTP 403）。\n多半是模型没在控制台开通、账号欠费、或免费额度用完。充值/开通后再试。\n\n服务器原话：" + cut(text, 240);
            }
            if (code == 429) {
                return "额度用完了（HTTP 429）。\n这个模型当前没额度，换个档位或充值。\n\n服务器原话：" + cut(text, 240);
            }
            if (code == 404) {
                return "连上了，但找不到模型或路径（HTTP 404）。\n八成是模型名不对——豆包要填推理接入点 ID（ep- 开头）或模型调用名。\n\n服务器原话：" + cut(text, 300);
            }
            if (code == 400) {
                return "请求被拒（HTTP 400），一般是模型名不存在或参数不被接受。\n\n服务器原话：" + cut(text, 300);
            }
            return "没通，HTTP " + code + "。\n\n服务器原话：" + cut(text, 300);
        } catch (Throwable t) {
            String msg = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
            return "连不上：" + msg + "\n\n检查一下接口地址有没有写错、手机网络通不通。";
        } finally {
            try { if (c != null) c.disconnect(); } catch (Throwable ignored) {}
        }
    }

    private String cut(String s, int n) {
        if (s == null) return "";
        s = s.trim();
        return s.length() <= n ? s : s.substring(0, n) + "…";
    }

    /** 5.120：向引擎要一次“现在有哪些供应商/凭据”，先看它怎么回，再照它写 */
    private void syncFromEngine() {
        android.widget.Toast.makeText(this, "正在问引擎…", android.widget.Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            @Override
            public void run() {
                final StringBuilder out = new StringBuilder();
                EngineClient cl = null;
                try {
                    cl = EngineClient.open(MainActivity.this);
                    out.append("引擎地址：" + cl.base()).append("\n\n");
                } catch (Throwable t) {
                    final String msg = "引擎没在跑或地址读不出来："
                            + (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage());
                    runOnUiThread(new Runnable() {
                        @Override public void run() { showSyncResult(msg); }
                    });
                    return;
                }
                // 5.128：先取 settings/describe 原文（字段平铺）
                String settingsRaw = "";
                try {
                    Object v = cl.rpcFlat("settings/describe", new org.json.JSONObject());
                    settingsRaw = v == null ? "" : v.toString();
                    out.append(settingsRaw.length() > 20000
                            ? settingsRaw.substring(0, 20000) + "…（截断）" : settingsRaw);
                } catch (Throwable t) {
                    final String em = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
                    runOnUiThread(new Runnable() {
                        @Override public void run() { showSyncResult("settings/describe 失败：" + em); }
                    });
                    return;
                }
                // 5.128：按 namespaces 结构解析，不再瞎猜字段
                String engineProvider = "";
                String engineModel = "";
                int merged = 0;
                final java.util.ArrayList<String> pairs = new java.util.ArrayList<String>();
                final StringBuilder summary = new StringBuilder();
                try {
                    org.json.JSONObject root = new org.json.JSONObject(settingsRaw);
                    org.json.JSONArray nss = root.optJSONArray("namespaces");
                    if (nss == null) nss = root.optJSONArray("items");
                    if (nss != null) {
                        for (int i = 0; i < nss.length(); i++) {
                            org.json.JSONObject ns = nss.optJSONObject(i);
                            if (ns == null) continue;
                            String name = ns.optString("ns", "");
                            org.json.JSONObject cfg = firstNonEmpty(
                                    ns.optJSONObject("user"),
                                    ns.optJSONObject("value"),
                                    ns.optJSONObject("base"));
                            if (cfg == null) continue;
                            if (name.equals("agent-default-model")) {
                                engineProvider = cfg.optString("provider", "");
                                engineModel = cfg.optString("model", "");
                            }
                            collectPairs(cfg, "", pairs);
                            // 供应商配置：在该 namespace 里找带地址/协议的对象
                            java.util.ArrayList<String[]> found = new java.util.ArrayList<String[]>();
                            walkProviders(cfg, found);
                            for (String[] pv : found) {
                                ApiChannels.Item it = new ApiChannels.Item();
                                it.name = pv[0];
                                it.base = pv[1];
                                it.model = pv[2];
                                it.via = "engine";
                                ApiChannels.Item old = ApiChannels.find(MainActivity.this, it.name);
                                if (old != null && old.key.length() > 8) it.key = old.key;
                                ApiChannels.upsert(MainActivity.this, it);
                                merged++;
                            }
                        }
                    }
                    // 兜底：整个返回里再扫一遍
                    if (merged == 0) {
                        java.util.ArrayList<String[]> found = new java.util.ArrayList<String[]>();
                        walkProviders(root, found);
                        for (String[] pv : found) {
                            ApiChannels.Item it = new ApiChannels.Item();
                            it.name = pv[0]; it.base = pv[1]; it.model = pv[2]; it.via = "engine";
                            ApiChannels.upsert(MainActivity.this, it);
                            merged++;
                        }
                    }
                } catch (Throwable ignored) {}

                if (engineModel.length() > 0) {
                    getSharedPreferences("petfloat", MODE_PRIVATE).edit()
                            .putString("wb_engine_provider", engineProvider)
                            .putString("wb_engine_model", engineModel).apply();
                    summary.append("引擎当前实际在用：")
                            .append(engineProvider.length() > 0 ? engineProvider + " / " : "")
                            .append(engineModel).append("\n\n");
                } else {
                    summary.append("没读到引擎当前模型（原文可点“看原文”发我）。\n\n");
                }
                summary.append("从引擎读到供应商：").append(merged).append(" 条");
                if (merged > 0) summary.append("，已并进下面列表。");
                summary.append("\n\n注意：Key 存在引擎里，列表不会显示明文；要换默认模型得在原生页模型选择器里切。");

                // 去重
                java.util.ArrayList<String> uniq = new java.util.ArrayList<String>();
                for (String pm : pairs) if (!uniq.contains(pm)) uniq.add(pm);
                // 5.132：拿一条临时会话逐个问引擎“这个模型能不能用”，能用的才留下
                java.util.ArrayList<String> okPairs = new java.util.ArrayList<String>();
                String tmpSid = "";
                try {
                    tmpSid = cl.createSession("鱼鱼验模型");
                } catch (Throwable ignored) {}
                StringBuilder failed = new StringBuilder();
                if (tmpSid.length() > 0) {
                    // 5.134：不只问引擎“认不认”，真发一句极短的话，能回才算可用
                    String prev = "";
                    int badCount = 0;
                    for (String pm : uniq) {
                        int slash = pm.indexOf('/');
                        if (slash <= 0) continue;
                        String prov = pm.substring(0, slash);
                        String mdl = pm.substring(slash + 1);
                        String why = "";
                        try {
                            org.json.JSONObject sel = new org.json.JSONObject();
                            sel.put("sessionId", tmpSid);
                            sel.put("provider", prov);
                            sel.put("model", mdl);
                            cl.rpcFlat("session/selectModel", sel);
                            String echo = cl.runTurn(tmpSid, "只回一个字：好", null);
                            String low = echo == null ? "" : echo.toLowerCase();
                            if (echo == null || echo.trim().length() == 0) why = "没有回答";
                            else if (low.contains("运行失败") || low.contains("密钥无效") || low.contains("auth")
                                    || low.contains("余额") || low.contains("额度") || low.contains("quota")
                                    || low.contains("insufficient") || low.contains("402") || low.contains("403")
                                    || low.contains("429")) why = "引擎报错";
                            else if (echo.trim().equals(prev.trim())) why = "和上一个回答一模一样（多半没真跑）";
                            if (why.length() == 0) { okPairs.add(pm); prev = echo; }
                            else badCount++;
                        } catch (Throwable t) {
                            badCount++;
                            why = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
                        }
                        if (why.length() > 0) failed.append("\n  · ").append(pm).append(" — ").append(why);
                    }
                    summary.append("\n\n真的能用的模型：").append(okPairs.size())
                            .append(" / 共 ").append(uniq.size())
                            .append(" 个（每个都真发了一句话试过）");
                    if (failed.length() > 0) summary.append("\n\n被剔除的：").append(failed);
                }
                try {
                    org.json.JSONArray pa = new org.json.JSONArray();
                    for (String pm : okPairs) pa.put(pm);
                    getSharedPreferences("petfloat", MODE_PRIVATE).edit()
                            .putString("wb_verified_models", pa.toString())
                            .putString("wb_engine_models", pa.toString())
                            .putLong("wb_verified_ts", System.currentTimeMillis()).apply();
                } catch (Throwable ignored) {}
                pairs.clear();
                pairs.addAll(okPairs);
                final String fSummary = summary.toString();
                final String fRaw = out.length() > 0 ? out.toString() : settingsRaw;
                final boolean changed = merged > 0 || engineModel.length() > 0;
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        showSyncSummary(fSummary, fRaw, changed, okPairs);
                    }
                });
            }
        }).start();
    }

    private org.json.JSONObject firstNonEmpty(org.json.JSONObject a, org.json.JSONObject b, org.json.JSONObject c) {
        if (a != null && a.length() > 0) return a;
        if (b != null && b.length() > 0) return b;
        return c;
    }

    private void walkModels(Object o, java.util.ArrayList<String> out) {
        if (o instanceof org.json.JSONObject) {
            org.json.JSONObject j = (org.json.JSONObject) o;
            java.util.Iterator<String> it = j.keys();
            while (it.hasNext()) {
                String k = it.next();
                String kl = k.toLowerCase();
                Object v = j.opt(k);
                if (v instanceof String) {
                    String sv = (String) v;
                    if (kl.contains("model") && sv.length() > 3 && sv.length() < 60
                            && !sv.startsWith("http") && !out.contains(sv)) {
                        out.add(sv);
                    }
                } else {
                    walkModels(v, out);
                }
            }
        } else if (o instanceof org.json.JSONArray) {
            org.json.JSONArray a = (org.json.JSONArray) o;
            for (int i = 0; i < a.length() && i < 100; i++) walkModels(a.opt(i), out);
        }
    }

    private void reflectListSoon() {
        try {
            new android.os.Handler(getMainLooper()).postDelayed(new Runnable() {
                @Override public void run() { recreate(); }
            }, 900);
        } catch (Throwable ignored) {}
    }

    // 从 settings/describe 的返回里找“带地址的供应商对象”
    private void walkProviders(Object o, java.util.ArrayList<String[]> out) {
        if (o instanceof org.json.JSONObject) {
            org.json.JSONObject j = (org.json.JSONObject) o;
            String base = j.optString("baseURL", "");
            if (base.length() == 0) base = j.optString("baseUrl", "");
            if (base.length() == 0) base = j.optString("base_url", "");
            String api = j.optString("api", "");
            boolean looksProvider = base.startsWith("http")
                    || j.has("apiKeyEnv")
                    || api.indexOf("completions") >= 0
                    || j.has("baseURL") || j.has("baseUrl");
            if (looksProvider) {
                String nm = j.optString("displayName", "");
                if (nm.length() == 0) nm = j.optString("name", "");
                if (nm.length() == 0) nm = j.optString("id", "");
                if (nm.length() == 0) nm = j.optString("provider", "");
                String model = "";
                Object ms = j.opt("models");
                if (ms instanceof org.json.JSONArray) {
                    org.json.JSONArray a = (org.json.JSONArray) ms;
                    if (a.length() > 0) {
                        Object m0 = a.opt(0);
                        if (m0 instanceof org.json.JSONObject) {
                            org.json.JSONObject mo = (org.json.JSONObject) m0;
                            model = mo.optString("id", mo.optString("name", ""));
                        } else if (m0 instanceof String) {
                            model = (String) m0;
                        }
                    }
                } else if (ms instanceof String) {
                    model = (String) ms;
                } else if (ms instanceof org.json.JSONObject) {
                    java.util.Iterator<String> mk = ((org.json.JSONObject) ms).keys();
                    if (mk.hasNext()) model = mk.next();
                }
                if (nm.length() > 0) {
                    String pn = prettyName(nm);
                    boolean dup = false;
                    for (String[] ex : out) if (ex[0].equals(pn)) { dup = true; break; }
                    if (!dup) out.add(new String[]{pn, base, model});
                }
            }
            java.util.Iterator<String> it = j.keys();
            while (it.hasNext()) {
                String k = it.next();
                if (k.equals("baseURL") || k.equals("baseUrl") || k.equals("base_url")) continue;
                walkProviders(j.opt(k), out);
            }
        } else if (o instanceof org.json.JSONArray) {
            org.json.JSONArray a = (org.json.JSONArray) o;
            for (int i = 0; i < a.length() && i < 100; i++) walkProviders(a.opt(i), out);
        }
    }

    private String prettyName(String raw) {
        String n = raw.trim();
        String low = n.toLowerCase();
        if (low.indexOf("deepseek") >= 0) return "DeepSeek";
        if (low.indexOf("ark") >= 0 || low.indexOf("volc") >= 0 || low.indexOf("doubao") >= 0) return "豆包（火山方舟）";
        if (low.indexOf("moonshot") >= 0 || low.indexOf("kimi") >= 0) return "Kimi";
        if (low.indexOf("dashscope") >= 0 || low.indexOf("qwen") >= 0) return "通义千问";
        if (low.indexOf("openai") >= 0) return "OpenAI";
        return n;
    }

    private String cut2(String s, int n) {
        if (s == null) return "";
        return s.length() <= n ? s : s.substring(0, n) + "…（截断）";
    }

    private void collectRefs(Object o, java.util.ArrayList<String> out) {
        if (o instanceof org.json.JSONObject) {
            org.json.JSONObject j = (org.json.JSONObject) o;
            java.util.Iterator<String> it = j.keys();
            while (it.hasNext()) {
                String k = it.next();
                Object v = j.opt(k);
                if (v instanceof String) {
                    String sv = (String) v;
                    if (sv.length() > 2 && sv.length() < 60
                            && (sv.endsWith("API_KEY") || sv.endsWith("_KEY") || sv.endsWith("TOKEN"))) {
                        if (!out.contains(sv)) out.add(sv);
                    }
                } else {
                    collectRefs(v, out);
                }
            }
        } else if (o instanceof org.json.JSONArray) {
            org.json.JSONArray a = (org.json.JSONArray) o;
            for (int i = 0; i < a.length() && i < 200; i++) collectRefs(a.opt(i), out);
        }
    }

    private void showSyncSummary(final String summary, final String raw, final boolean changed,
                                final java.util.ArrayList<String> pairs) {
        new android.app.AlertDialog.Builder(this)
                .setTitle("引擎同步结果")
                .setMessage(summary)
                .setPositiveButton("选鱼鱼用哪个模型", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        if (pairs != null && pairs.size() > 0) {
                            showFishModelPicker(pairs);
                        } else {
                            android.widget.Toast.makeText(MainActivity.this,
                                    "没读到可选模型；先在原生页把免费提供商加好，再同步一次",
                                    android.widget.Toast.LENGTH_LONG).show();
                            if (changed) recreate();
                        }
                    }
                })
                .setNeutralButton("看原文", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        showSyncResult(raw);
                    }
                })
                .setNegativeButton("关闭", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        if (changed) recreate();
                    }
                })
                .show();
    }

    // 5.129：鱼鱼专用模型选择（引擎会话级）
    /** 5.137：不再从引擎拉清单，手动填 提供商/模型，试一句通过才保存 */
    private void showFishManualDialog() {
        final android.content.SharedPreferences sp = getSharedPreferences("petfloat", MODE_PRIVATE);
        String curP = sp.getString("wb_fish_provider", "");
        String curM = sp.getString("wb_fish_model", "");
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (getResources().getDisplayMetrics().density * 18);
        box.setPadding(pad, pad, pad, pad);

        android.widget.TextView tip = new android.widget.TextView(this);
        tip.setText("照原生「模型」页抄两行：提供商 + 模型名。\n"
                + "点「试一句并保存」会真发一句“好”，通了才记下来；\n"
                + "引擎那边不认的（额度用完/欠费/没权限）会当场把原话给你。\n"
                + "想恢复默认就点「跟随引擎默认」。");
        tip.setTextSize(14);
        tip.setTextColor(0xFF9AA0A6);
        box.addView(tip);

        android.widget.EditText eP = new android.widget.EditText(this);
        eP.setHint("提供商，比如 doubao / tianyi / zhipu");
        eP.setText(curP == null ? "" : curP);
        box.addView(eP);

        android.widget.EditText eM = new android.widget.EditText(this);
        eM.setHint("模型名，比如 doubao-seed-2-1-lite-260915");
        eM.setText(curM == null ? "" : curM);
        box.addView(eM);

        final android.app.AlertDialog dlg = new android.app.AlertDialog.Builder(this)
                .setTitle("鱼鱼聊天走哪个模型")
                .setView(box)
                .setPositiveButton("试一句并保存", null)
                .setNeutralButton("跟随引擎默认", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        sp.edit().remove("wb_fish_provider").remove("wb_fish_model").apply();
                        android.widget.Toast.makeText(MainActivity.this, "已改回跟随引擎默认",
                                android.widget.Toast.LENGTH_SHORT).show();
                        recreate();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
        dlg.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        final String prov = eP.getText().toString().trim();
                        final String mdl = eM.getText().toString().trim();
                        if (prov.length() == 0 || mdl.length() == 0) {
                            android.widget.Toast.makeText(MainActivity.this,
                                    "提供商和模型名都要填", android.widget.Toast.LENGTH_SHORT).show();
                            return;
                        }
                        android.widget.Toast.makeText(MainActivity.this,
                                "正在试 " + prov + " / " + mdl + " …", android.widget.Toast.LENGTH_SHORT).show();
                        new Thread(new Runnable() {
                            @Override public void run() {
                                String bad = "";
                                String echo = "";
                                try {
                                    EngineClient cl = EngineClient.open(MainActivity.this);
                                    String sid = getSharedPreferences("petfloat", MODE_PRIVATE)
                                            .getString("wb_cur_sess", "");
                                    if (sid == null || sid.length() == 0) sid = cl.createSession("鱼鱼试模型");
                                    org.json.JSONObject sel = new org.json.JSONObject();
                                    sel.put("sessionId", sid);
                                    sel.put("provider", prov);
                                    sel.put("model", mdl);
                                    cl.rpcFlat("session/selectModel", sel);
                                    echo = cl.runTurn(sid, "只回一个字：好", null);
                                    String low = echo == null ? "" : echo.toLowerCase();
                                    if (echo == null || echo.trim().length() == 0) bad = "引擎没回话（空回答）";
                                    else if (low.contains("运行失败") || low.contains("密钥无效")
                                            || low.contains("auth") || low.contains("余额")
                                            || low.contains("额度") || low.contains("quota")
                                            || low.contains("insufficient") || low.contains("402")
                                            || low.contains("403") || low.contains("429")) bad = echo;
                                } catch (Throwable t) {
                                    bad = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
                                }
                                final String fBad = bad;
                                runOnUiThread(new Runnable() {
                                    @Override public void run() {
                                        if (fBad.length() > 0) {
                                            new android.app.AlertDialog.Builder(MainActivity.this)
                                                    .setTitle("这个现在用不了")
                                                    .setMessage(fBad)
                                                    .setPositiveButton("知道了", null)
                                                    .show();
                                            return;
                                        }
                                        getSharedPreferences("petfloat", MODE_PRIVATE).edit()
                                                .putString("wb_fish_provider", prov)
                                                .putString("wb_fish_model", mdl)
                                                .putLong("wb_verified_ts", System.currentTimeMillis())
                                                .apply();
                                        try { dlg.dismiss(); } catch (Throwable ignored) {}
                                        android.widget.Toast.makeText(MainActivity.this,
                                                "试通了，鱼鱼下一句就用 " + prov + " / " + mdl,
                                                android.widget.Toast.LENGTH_LONG).show();
                                        recreate();
                                    }
                                });
                            }
                        }).start();
                    }
                });
    }

    private void showFishModelPicker(java.util.ArrayList<String> pairs) {
        final java.util.ArrayList<String> items = new java.util.ArrayList<String>();
        items.add("跟随引擎默认（不单独指定）");
        items.addAll(pairs);
        String curP = getSharedPreferences("petfloat", MODE_PRIVATE).getString("wb_fish_provider", "");
        String curM = getSharedPreferences("petfloat", MODE_PRIVATE).getString("wb_fish_model", "");
        String cur = (curP == null || curP.length() == 0) ? "" : curP + "/" + curM;
        int checked = 0;
        for (int i = 1; i < items.size(); i++) if (items.get(i).equals(cur)) { checked = i; break; }
        new android.app.AlertDialog.Builder(this)
                .setTitle("鱼鱼聊天走哪个模型")
                .setSingleChoiceItems(items.toArray(new String[0]), checked,
                        new android.content.DialogInterface.OnClickListener() {
                            @Override public void onClick(android.content.DialogInterface d, int which) {
                                android.content.SharedPreferences.Editor e =
                                        getSharedPreferences("petfloat", MODE_PRIVATE).edit();
                                if (which == 0) {
                                    e.remove("wb_fish_provider").remove("wb_fish_model");
                                    e.apply();
                                    d.dismiss();
                                    recreate();
                                    return;
                                }
                                // 5.136：点了就先真试一句，通了才记下来
                                final String pm = items.get(which);
                                final int slash = pm.indexOf('/');
                                if (slash <= 0) { d.dismiss(); return; }
                                final String prov = pm.substring(0, slash);
                                final String mdl = pm.substring(slash + 1);
                                d.dismiss();
                                android.widget.Toast.makeText(MainActivity.this,
                                        "正在试 " + pm + " …", android.widget.Toast.LENGTH_SHORT).show();
                                new Thread(new Runnable() {
                                    @Override public void run() {
                                        String bad = "";
                                        try {
                                            EngineClient cl = EngineClient.open(MainActivity.this);
                                            String sid = getSharedPreferences("petfloat", MODE_PRIVATE)
                                                    .getString("wb_cur_sess", "");
                                            if (sid == null || sid.length() == 0) sid = cl.createSession("鱼鱼试模型");
                                            org.json.JSONObject sel = new org.json.JSONObject();
                                            sel.put("sessionId", sid);
                                            sel.put("provider", prov);
                                            sel.put("model", mdl);
                                            cl.rpcFlat("session/selectModel", sel);
                                            String echo = cl.runTurn(sid, "只回一个字：好", null);
                                            String low = echo == null ? "" : echo.toLowerCase();
                                            if (echo == null || echo.trim().length() == 0) bad = "没有回答";
                                            else if (low.contains("运行失败") || low.contains("密钥无效")
                                                    || low.contains("auth") || low.contains("余额")
                                                    || low.contains("额度") || low.contains("quota")
                                                    || low.contains("insufficient") || low.contains("402")
                                                    || low.contains("403") || low.contains("429")) bad = echo;
                                        } catch (Throwable t) {
                                            bad = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
                                        }
                                        final String fBad = bad;
                                        runOnUiThread(new Runnable() {
                                            @Override public void run() {
                                                if (fBad.length() > 0) {
                                                    new android.app.AlertDialog.Builder(MainActivity.this)
                                                            .setTitle("这个现在用不了")
                                                            .setMessage(fBad)
                                                            .setPositiveButton("知道了", null)
                                                            .show();
                                                    return;
                                                }
                                                getSharedPreferences("petfloat", MODE_PRIVATE).edit()
                                                        .putString("wb_fish_provider", prov)
                                                        .putString("wb_fish_model", mdl)
                                                        .putLong("wb_verified_ts", System.currentTimeMillis())
                                                        .apply();
                                                android.widget.Toast.makeText(MainActivity.this,
                                                        "试通了，鱼鱼下一句就用 " + prov + " / " + mdl,
                                                        android.widget.Toast.LENGTH_LONG).show();
                                                recreate();
                                            }
                                        });
                                    }
                                }).start();
                            }
                        })
                .setNegativeButton("取消", null)
                .show();
    }

    private void collectPairs(Object o, String parentKey, java.util.ArrayList<String> out) {
        if (o instanceof org.json.JSONObject) {
            org.json.JSONObject j = (org.json.JSONObject) o;
            String p = j.optString("provider", "");
            String m = j.optString("model", "");
            if (p.length() > 0 && m.length() > 0) {
                String pm = p + "/" + m;
                if (!out.contains(pm)) out.add(pm);
            }
            // 提供商定义：路由 id 用父键或自身 id，models 可能是数组或对象
            boolean providerDef = j.has("apiKeyEnv") || j.has("baseURL") || j.has("baseUrl")
                    || j.optString("api", "").indexOf("completions") >= 0;
            if (providerDef) {
                String route = j.optString("id", "");
                if (route.length() == 0) route = parentKey;
                Object ms = j.opt("models");
                if (route.length() > 0 && ms instanceof org.json.JSONArray) {
                    org.json.JSONArray a = (org.json.JSONArray) ms;
                    for (int i = 0; i < a.length() && i < 40; i++) {
                        Object it = a.opt(i);
                        String mid = "";
                        if (it instanceof org.json.JSONObject)
                            mid = ((org.json.JSONObject) it).optString("id",
                                    ((org.json.JSONObject) it).optString("name", ""));
                        else if (it instanceof String) mid = (String) it;
                        if (mid.length() > 0) {
                            String pm = route + "/" + mid;
                            if (!out.contains(pm)) out.add(pm);
                        }
                    }
                } else if (route.length() > 0 && ms instanceof org.json.JSONObject) {
                    java.util.Iterator<String> it = ((org.json.JSONObject) ms).keys();
                    while (it.hasNext()) {
                        String mid = it.next();
                        String pm = route + "/" + mid;
                        if (!out.contains(pm)) out.add(pm);
                    }
                }
            }
            java.util.Iterator<String> it = j.keys();
            while (it.hasNext()) {
                String k = it.next();
                collectPairs(j.opt(k), k, out);
            }
        } else if (o instanceof org.json.JSONArray) {
            org.json.JSONArray a = (org.json.JSONArray) o;
            for (int i = 0; i < a.length() && i < 100; i++) collectPairs(a.opt(i), parentKey, out);
        }
    }

    private void showSyncResult(String text) {
        android.widget.ScrollView sc = new android.widget.ScrollView(this);
        android.widget.TextView tv = new android.widget.TextView(this);
        tv.setText(text);
        tv.setTextSize(11f);
        tv.setTextIsSelectable(true);
        tv.setPadding(dp(14), dp(10), dp(14), dp(10));
        sc.addView(tv);
        new android.app.AlertDialog.Builder(this)
                .setTitle("引擎回的原文（截图发我就行）")
                .setView(sc)
                .setPositiveButton("知道了", null)
                .show();
    }

    private void showKeyDialogMain() {
        final android.widget.EditText input = new android.widget.EditText(this);
        input.setSingleLine(true);
        input.setTextSize(13f);
        input.setHint("sk-...");
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        input.setText(DeepSeekBalance.getKey(this));
        input.setPadding(dp(14), dp(10), dp(14), dp(10));
        new android.app.AlertDialog.Builder(this)
                .setTitle("DeepSeek API Key")
                .setMessage("在 DeepSeek 开放平台「API keys」复制 sk- 开头那串，只存在本机。")
                .setView(input)
                .setPositiveButton("保存", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int which) {
                        String k = input.getText() == null ? "" : input.getText().toString().trim();
                        DeepSeekBalance.saveKey(MainActivity.this, k);
                        runOnUiThread(new Runnable() {
                            @Override public void run() { recreate(); }
                        });
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private LinearLayout bodyOf(LinearLayout card) {
        return (LinearLayout) card.getTag();
    }

    private TextView hintText(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(C_SUB);
        tv.setTextSize(11.5f);
        tv.setLineSpacing(dp(2), 1f);
        tv.setPadding(dp(14), dp(8), dp(14), dp(4));
        return tv;
    }

    private TextView chip(String name, String value) {
        TextView tv = new TextView(this);
        tv.setText(name + "\n" + value);
        tv.setTextColor(C_TEXT);
        tv.setTextSize(11f);
        tv.setGravity(Gravity.CENTER);
        tv.setLineSpacing(dp(2), 1f);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(cardColor);
        bg.setCornerRadius(dp(14));
        bg.setStroke(dp(1), C_STROKE);
        tv.setBackground(bg);
        return tv;
    }

    private TextView bigButton(String text, int top, int bottom) {
        TextView b = new TextView(this);
        b.setText(text);
        b.setTextColor(Color.WHITE);
        b.setTextSize(16f);
        b.setTypeface(null, android.graphics.Typeface.BOLD);
        b.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{top, bottom});
        g.setCornerRadius(dp(14));
        b.setBackground(g);
        b.setClickable(true);
        return b;
    }

    /* ---------------- 设置 ---------------- */

    private void openSettings() {
        startActivity(new Intent(this, SettingsActivity.class));
    }

    private String versionName() {
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            return pi.versionName;
        } catch (Throwable e) {
            return "-";
        }
    }

    /* ---------------- 状态 ---------------- */

    private void toastLine(String extra) {
        refreshStatus(extra);
    }

    private SharedPreferences prefs() {
        return getSharedPreferences(PetOverlayService.PREFS, MODE_PRIVATE);
    }

    private void startServiceCompat(String action) {
        Intent service = new Intent(this, PetOverlayService.class);
        service.setAction(action);
        if (BootReceiver.startForegroundServiceCompat(this, service)) return;
        try {
            startService(service);
        } catch (Throwable ignored) {
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (Background.alpha(this) != appliedAlpha || Background.version(this) != appliedVer) {
            recreate();
            return;
        }
        refreshStatus(null);
    }

    private void refreshStatus(String extra) {
        boolean allowed = Settings.canDrawOverlays(this);
        setChip(statusChip1, "悬浮窗", allowed ? "已授权" : "未授权", allowed ? C_GREEN : C_RED);
        boolean bat = isIgnoringBattery();
        setChip(statusChip2, "电池", bat ? "已放行" : "受限", bat ? C_GREEN : C_RED);
        boolean a11y = FishHand.anyEnabled(this);
        setChip(statusChip3, "无障碍保活", a11y ? "已开启" : "未开启", a11y ? C_GREEN : 0xFFE0B457);
        if (extra != null) {
            addFloatingHint(extra);
        }
    }

    private void addFloatingHint(String text) {
        android.widget.Toast.makeText(this, text, android.widget.Toast.LENGTH_SHORT).show();
    }

    private void setChip(TextView chip, String name, String value, int color) {
        if (chip == null) return;
        chip.setText(name + "\n" + value);
        chip.setTextColor(color);
    }

    private boolean isA11yEnabled() {
        return FishHand.anyEnabled(this);
    }

    private boolean isIgnoringBattery() {
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
        } catch (Throwable error) {
            return false;
        }
    }

    @SuppressWarnings("BatteryLife")
    private void requestIgnoreBattery() {
        try {
            startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName())));
        } catch (Throwable error) {
            try {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (Throwable ignored) {
            }
        }
    }

    private void openOverlaySettings() {
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
        } catch (Throwable error) {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION));
            } catch (Throwable ignored) {
            }
        }
    }

    private void openA11ySettings() {
        if (FishHand.localDeclared(this) || isA11yEnabled()) {
            try {
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            } catch (Throwable ignored) {
            }
            return;
        }
        if (FishHand.installed(this)) {
            FishHand.open(this);
            return;
        }
        addFloatingHint("先把一起发你的「鱼鱼的手」装上，再回来点这里");
    }

    private void openAppDetails() {
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName())));
        } catch (Throwable ignored) {
        }
    }

    private void openAutoStart() {
        ComponentName[] candidates = new ComponentName[]{
                new ComponentName("com.vivo.permissionmanager",
                        "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
                new ComponentName("com.iqoo.secure",
                        "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager"),
                new ComponentName("com.vivo.permissionmanager",
                        "com.vivo.permissionmanager.activity.PurviewTabActivity"),
        };
        for (ComponentName candidate : candidates) {
            try {
                Intent intent = new Intent();
                intent.setComponent(candidate);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(intent);
                return;
            } catch (Throwable ignored) {
            }
        }
        openAppDetails();
    }

    private void openBatterySettings() {
        try {
            startActivity(new Intent(Intent.ACTION_POWER_USAGE_SUMMARY));
            return;
        } catch (Throwable ignored) {
        }
        openAppDetails();
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
