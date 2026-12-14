package com.dsha.petfloat;

import android.app.Activity;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** 鱼鱼工作台：跟 DeepSeek 直接对话，自带鱼鱼人设，不依赖任何外部工作台。 */
public class WorkbenchActivity extends Activity {

    private static final String PREFS = "petfloat";
    private static final String KEY_HISTORY = "wb_history";
    private static final String KEY_MODEL = "wb_model_sel";   // "flash" | "pro"
    private static final String KEY_THINK = "wb_think";       // 0 关 / 1 低 / 2 高 / 3 最高
    private static final String KEY_V_BASE = "wb_v_base";
    private static final String KEY_V_MODEL = "wb_v_model";
    private static final String KEY_V_KEY = "wb_v_key";
    private static final String KEY_I_PREF = "wb_i_pref";   // free / mine
    private static final String KEY_I_BASE = "wb_i_base";
    private static final String KEY_I_MODEL = "wb_i_model";
    private static final String KEY_I_KEY = "wb_i_key";
    private static final String KEY_VID_MODEL = "wb_vid_model";
    private static final String KEY_VID_BASE = "wb_vid_base";
    private static final String KEY_VID_KEY = "wb_vid_key";
    private static final String KEY_H_ON = "wb_h_on";
    private static final String KEY_H_URL = "wb_h_url";
    private static final String KEY_H_KEY = "wb_h_key";
    private static final String KEY_H_MODEL = "wb_h_model";
    /** 鱼鱼工作台 ⋯ 顶层菜单（顺序与下方 switch case 严格对应）。 */
    private static final String[] MENU_ITEMS = {
            "你和鱼鱼（称呼 / 关系）",
            "DeepSeek API Key",
            "接入电脑上的 Harness",
            "接口设置",
            "鱼鱼的记忆（引擎共用 · 只读）",
            "插件与引擎（说明）",
            "压缩上下文",
            "头像设置",
            "清空聊天记录",
            "鱼鱼记住的我（本地记忆）",
            "检测 AI 通道（Key / 模型 / 额度）",
            "聊天通道：只用直连 / 引擎优先",
            "电脑记忆库（D 盘）"
    };
    private boolean toHarness = false;

    private LinearLayout msgBox;
    private ScrollView scroll;
    private EditText input;
    private TextView sendBtn;
    private boolean busy = false;
    /** 5.22：引擎模式下用户按了"停" */
    private volatile boolean stopFlag = false;
    /** 5.22：引擎模式下正在涨的那条气泡 */
    private TextView partialView;
    /** 5.22：这一轮是不是引擎在跑（决定"停"按钮管不管用） */
    private volatile boolean engineBusy = false;

    /** 待发送的附件 */
    private android.net.Uri attachUri;
    private boolean attachIsVideo;
    private String attachName;
    private LinearLayout attachStrip;
    private int modelSel = 0;   // 0 = Flash, 1 = Pro
    private int thinkLvl = 1;   // 0 关, 1 低, 2 高, 3 最高（默认低思考）
    private TextView titleView, modelBtn, titleSub;
    private TextView tabChat, tabTrace, footText;
    private View tabUnderline;
    private ScrollView traceScroll;
    private LinearLayout traceBox;
    private long lastMs = 0;
    private int lastTok = 0;
    private int rounds = 0;
    private int totalSteps = 0;
    private long totalTok = 0;
    private String pendingMeta = null;
    private long uPrompt = 0, uHit = 0, uMiss = 0, uComp = 0;
    private long statMs = 0, statTtft = 0, statOutTok = 0;
    private int lastComp = 0;
    private long lastTtft = 0;
    private long lastReqMs = 0;
    private android.webkit.WebView jsEngine;
    private String curSessId = "";
    private TextView chipStat, chipTok, chipCtx, chipSpeed, permBtn;
    private LinearLayout footPill;
    private LinearLayout headRow;
    private LinearLayout tabRow;
    /** 5.87：点「重来一版」时用它，跳过重复铺用户气泡 */
    private volatile String redoText = null;
    /** 5.87：最近一条鱼鱼气泡，重来时先把它撤掉 */
    private LinearLayout lastAssistantWrap;
    private int steps = 0;
    /** 5.86：这一轮引擎跑过的步骤，回话后可展开看 */
    private final java.util.ArrayList<String> turnSteps = new java.util.ArrayList<String>();
    private int permLvl = 1;   // 0 仅可查看 1 工作区内修改 2 完全权限

    private JSONArray history = new JSONArray();
    private JSONArray chatLog = new JSONArray();
    /** 5.90：一行一条的追加式聊天记录，写坏一条不影响前面 */
    private static final String HIST_LOG = "wb_history.jsonl";
    private boolean restoring = false;
    /** 5.148：这一轮问的是哪句（qid），回答记下来时按它归位，不再靠时间猜 */
    private String pendingQid = "";
    private android.view.View lastUserLine = null;
    private final java.util.HashSet<String> answeredQids = new java.util.HashSet<String>();
    private int lastRootH = 0;
    private String lastUserImagePath = "";

    @Override
    public void onWindowFocusChanged(boolean has) {
        super.onWindowFocusChanged(has);
        // 5.151：键盘交给系统，焦点变化时不再手动唤键盘
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        final long tTap = getIntent().getLongExtra("t0", 0);
        final long tNow = System.currentTimeMillis();
        try {
        // 5.104：顶部不再是一条黑边——界面自己铺到状态栏底下，再垫上状态栏的高度，颜色就是我们的浅色
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS);
        try {
            getWindow().setStatusBarColor(0x00000000);
            getWindow().setNavigationBarColor(0xF2F7FD);
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | WindowManager.LayoutParams.SOFT_INPUT_STATE_UNSPECIFIED);
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                getWindow().setDecorFitsSystemWindows(true);
            }
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        } catch (Throwable ignored) {}

        FrameLayout frame = new FrameLayout(this);
        android.graphics.drawable.GradientDrawable bgd = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFFFCFFFE, 0xFFF2F7FD});
        frame.setBackground(bgd);
        frame.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public android.view.WindowInsets onApplyWindowInsets(View v, android.view.WindowInsets insets) {
                try {
                    // 5.151：decorFitsSystemWindows=true 且 adjustResize，
                    // 键盘高度由系统处理，这里不垫 padding、不抢滚动。
                    v.setPadding(0, 0, 0, 0);
                } catch (Throwable ignored) {}
                return insets;
            }
        });

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(0, dp(8), 0, dp(0));

        // ---- 顶栏：返回 / 头像 / 模型名 / 更多 ----
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(16), 0, dp(16), 0);

        TextView back = new TextView(this);
        back.setText("‹");
        back.setTextColor(0xFF22303F);
        back.setTextSize(22f);
        back.setGravity(Gravity.CENTER);
        GradientDrawable backBg = new GradientDrawable();
        backBg.setShape(GradientDrawable.OVAL);
        backBg.setColor(0xFFFFFFFF);
        backBg.setStroke(dp(1), 0x14000000);
        back.setBackground(backBg);
        back.setPadding(0, 0, dp(1), dp(2));
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { finish(); }
        });
        LinearLayout.LayoutParams backLp = new LinearLayout.LayoutParams(dp(34), dp(34));
        backLp.rightMargin = dp(10);
        head.addView(back, backLp);

        // 鲸鱼图标＝进原生 DeepSeekHarness 的入口（大众一看就懂）
        android.widget.ImageView burger = new android.widget.ImageView(this);
        burger.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        burger.setPadding(0, 0, dp(12), 0);
        try {
            java.io.InputStream bi = getAssets().open("dsh_icon.png");
            android.graphics.Bitmap bb = android.graphics.BitmapFactory.decodeStream(bi);
            bi.close();
            burger.setImageBitmap(bb);
        } catch (Throwable ignored) {}
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(dp(38), dp(38));
        burger.setLayoutParams(bp);
        burger.setClickable(true);
        burger.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new android.content.Intent(WorkbenchActivity.this, HarnessWebActivity.class));
            }
        });
        head.addView(burger);

        android.widget.ImageView avatar = new android.widget.ImageView(this);
        avatar.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
        try {
            java.io.InputStream is0 = getAssets().open("whale.png");
            android.graphics.Bitmap bm0 = android.graphics.BitmapFactory.decodeStream(is0);
            is0.close();
            avatar.setImageBitmap(bm0);
        } catch (Throwable ignored) {}
        // 去掉蓝鲸头像的白边（透明底，只保留图片本身）
        avatar.setBackground(null);
        avatar.setClickable(true);
        avatar.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    startActivity(new android.content.Intent(WorkbenchActivity.this, WelcomeActivity.class));
                } catch (Throwable t) {
                    Toast.makeText(WorkbenchActivity.this, "打不开人物界面", Toast.LENGTH_SHORT).show();
                }
            }
        });
        avatar.setClipToOutline(true);
        avatar.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View v, android.graphics.Outline o) {
                o.setOval(0, 0, v.getWidth(), v.getHeight());
            }
        });
        LinearLayout.LayoutParams avlp = new LinearLayout.LayoutParams(dp(32), dp(32));
        avlp.rightMargin = dp(14);
        head.addView(avatar, avlp);

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleView = new TextView(this);
        titleView.setTextSize(16f);
        titleView.setTextColor(0xFF1B2838);
        titleView.setTypeface(null, android.graphics.Typeface.BOLD);
        titleView.setSingleLine(true);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titleRow.addView(titleView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        titleCol.addView(titleRow);

        // 5.86：标题下一行小字，像正经客户端那样把“在哪跑”写清楚
        titleSub = new TextView(this);
        titleSub.setTextSize(10.5f);
        titleSub.setTextColor(0xFF98A3B2);
        titleSub.setSingleLine(true);
        titleSub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titleSub.setText("本机");
        titleCol.addView(titleSub);
        // 5.87：点标题直接开会话列表（不用再钻“⋯”菜单）
        titleCol.setClickable(true);
        // 5.96：鱼鱼就是陪聊天，不再对外提供“换会话/开新会话” 
        head.addView(titleCol);
        android.widget.LinearLayout.LayoutParams titleLp =
                new android.widget.LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titleLp.leftMargin = dp(2);
        titleCol.setLayoutParams(titleLp);

        // 5.94：权限盾牌（小圆按钮）
        permBtn = new TextView(this);
        permBtn.setText("🛡");
        permBtn.setTextSize(12f);
        permBtn.setGravity(Gravity.CENTER);
        GradientDrawable pbg0 = new GradientDrawable();
        pbg0.setShape(GradientDrawable.OVAL);
        pbg0.setColor(0xFFFFFFFF);
        pbg0.setStroke(dp(1), 0x29202F3F);
        permBtn.setBackground(pbg0);
        permBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { showPermSheet(); }
        });
        LinearLayout.LayoutParams pInHead = new LinearLayout.LayoutParams(dp(30), dp(30));
        pInHead.rightMargin = dp(6);
        head.addView(permBtn, pInHead);

        // 5.94：模型文字胶囊：Flash · 低 / Pro · 高
        modelBtn = new TextView(this);
        modelBtn.setText(chipLabel());
        modelBtn.setTextColor(0xFF3A4859);
        modelBtn.setTextSize(11.5f);
        modelBtn.setGravity(Gravity.CENTER);
        modelBtn.setSingleLine(true);
        modelBtn.setEllipsize(android.text.TextUtils.TruncateAt.END);
        modelBtn.setMaxWidth(dp(96));
        GradientDrawable mbg0 = new GradientDrawable();
        mbg0.setCornerRadius(dp(14));
        mbg0.setColor(0xFFFFFFFF);
        mbg0.setStroke(dp(1), 0x29202F3F);
        modelBtn.setBackground(mbg0);
        modelBtn.setPadding(dp(10), dp(4), dp(10), dp(4));
        modelBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { showModelSheet(); }
        });
        LinearLayout.LayoutParams mInHead = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(26));
        head.addView(modelBtn, mInHead);

        TextView more = new TextView(this);
        more.setText("⋯");
        more.setTextColor(0xFF22303F);
        more.setTextSize(22f);
        more.setPadding(dp(10), 0, dp(4), 0);
        more.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                new android.app.AlertDialog.Builder(WorkbenchActivity.this)
                        .setItems(MENU_ITEMS, new android.content.DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(android.content.DialogInterface d, int which) {
                                switch (which) {
                                    case 0:
                                        showBondDialogWb();
                                        break;
                                    case 1:
                                        showKeyDialogWb();
                                        break;
                                    case 2:
                                        showHarnessDialog();
                                        break;
                                    case 3:
                                        showInterfaceMenu();
                                        break;
                                    case 4:
                                        showEngineMemoryDialog();
                                        break;
                                    case 5:
                                        showEngineGuide();
                                        break;
                                    case 6: {
                                        Toast.makeText(WorkbenchActivity.this, "正在压缩上下文…", Toast.LENGTH_SHORT).show();
                                        new Thread(new Runnable() {
                                            @Override
                                            public void run() {
                                                boolean ok = compactHistoryIfNeeded(true);
                                                if (!ok) runOnUiThread(new Runnable() {
                                                    @Override
                                                    public void run() {
                                                        Toast.makeText(WorkbenchActivity.this,
                                                                "现在还不长（或压缩失败），不用压", Toast.LENGTH_SHORT).show();
                                                    }
                                                });
                                            }
                                        }).start();
                                        break;
                                    }
                                    case 7:
                                        showAvatarSheet();
                                        break;
                                    case 8:
                                        confirmClear();
                                        break;
                                    case 9:
                                        showMemoryDialog();
                                        break;
                                    case 10:
                                        probeChannels();
                                        break;
                                    case 11:
                                        showChatModeDialog();
                                        break;
                                    case 12:
                                        showPcMemoryDialog();
                                        break;
                                    default:
                                        break;
                                }
                            }
                        }).show();
            }
        });
        head.addView(more);
        root.addView(head);
        headRow = head;

        // ---- 对话 / 轨迹 两个标签 ----
        LinearLayout tabWrap = new LinearLayout(this);
        tabWrap.setOrientation(LinearLayout.VERTICAL);
        tabWrap.setPadding(dp(16), 0, dp(16), 0);
        LinearLayout.LayoutParams tabWrapLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tabWrapLp.topMargin = dp(10);
        root.addView(tabWrap, tabWrapLp);

        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setGravity(Gravity.CENTER_VERTICAL);
        tabWrap.addView(tabs);
        tabRow = tabs;

        tabChat = new TextView(this);
        tabChat.setText("对话");
        tabChat.setTextSize(14.5f);
        tabChat.setPadding(dp(2), dp(4), dp(20), dp(4));
        tabChat.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { showTab(true); }
        });
        tabs.addView(tabChat);

        tabTrace = new TextView(this);
        tabTrace.setText("轨迹");
        tabTrace.setTextSize(14.5f);
        tabTrace.setPadding(dp(2), dp(4), dp(20), dp(4));
        tabTrace.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { showTab(false); }
        });
        tabs.addView(tabTrace);

        // 当前标签下面那条短横线，比纯变粗更像正经客户端
        tabUnderline = new View(this);
        tabUnderline.setBackgroundColor(0xFF2C6BE0);
        LinearLayout underlineRow = new LinearLayout(this);
        underlineRow.setOrientation(LinearLayout.HORIZONTAL);
        underlineRow.addView(tabUnderline, new LinearLayout.LayoutParams(dp(20), dp(2)));
        LinearLayout.LayoutParams urLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(2));
        urLp.topMargin = dp(4);
        tabWrap.addView(underlineRow, urLp);

        // ---- 主体：对话区 / 轨迹区 ----
        FrameLayout body = new FrameLayout(this);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        root.addView(body, blp);

        scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        msgBox = new LinearLayout(this);
        msgBox.setOrientation(LinearLayout.VERTICAL);
        msgBox.setPadding(dp(16), dp(6), dp(16), dp(10));
        scroll.addView(msgBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        body.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        traceScroll = new ScrollView(this);
        traceScroll.setVerticalScrollBarEnabled(false);
        traceScroll.setVisibility(View.GONE);
        traceBox = new LinearLayout(this);
        traceBox.setOrientation(LinearLayout.VERTICAL);
        traceBox.setPadding(dp(16), dp(8), dp(16), dp(10));
        traceScroll.addView(traceBox);
        body.addView(traceScroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 已选附件提示条
        attachStrip = new LinearLayout(this);
        attachStrip.setOrientation(LinearLayout.HORIZONTAL);
        attachStrip.setVisibility(View.GONE);
        LinearLayout.LayoutParams aslp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        aslp.bottomMargin = dp(6);
        root.addView(attachStrip, aslp);

        // ---- 输入区（单行胶囊，贴着屏幕底）----
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable barBg = new GradientDrawable();
        barBg.setColor(0xFFFFFFFF);
        // 5.100：整条铺满，只留上面两个圆角，下面和两侧直接贴边，不留难看缝隙
        barBg.setCornerRadii(new float[]{dp(22), dp(22), dp(22), dp(22), 0, 0, 0, 0});
        barBg.setStroke(dp(1), 0x0F202F3F);
        bar.setBackground(barBg);
        bar.setPadding(dp(14), dp(7), dp(14), dp(9));
        bar.setFocusable(false);
        bar.setFocusableInTouchMode(false);
        bar.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { tapInput(); }
        });
        try { bar.setElevation(dp(6)); } catch (Throwable ignored) {}

        TextView plus = new TextView(this);
        plus.setText("＋");
        plus.setTextColor(0xFF3A4859);
        plus.setTextSize(17f);
        plus.setGravity(Gravity.CENTER);
        GradientDrawable plusBg = new GradientDrawable();
        plusBg.setShape(GradientDrawable.OVAL);
        plusBg.setColor(0xFFF1F4F8);
        plus.setBackground(plusBg);
        plus.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { pickAttach(); }
        });
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(dp(30), dp(30));
        plp.rightMargin = dp(6);
        bar.addView(plus, plp);

        TextView star = new TextView(this);
        star.setText("★");
        star.setTextColor(0xFFFFB33F);
        star.setTextSize(16f);
        star.setGravity(Gravity.CENTER);
        star.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String t = input.getText().toString().trim();
                if (t.length() == 0) t = lastUserText;
                if (t.length() == 0) {
                    Toast.makeText(WorkbenchActivity.this, "先写一句想让它记住的话", Toast.LENGTH_SHORT).show();
                    return;
                }
                FishMemory.remember(WorkbenchActivity.this, t);
                Toast.makeText(WorkbenchActivity.this, "记住了：" + t, Toast.LENGTH_SHORT).show();
                addBubble("鱼鱼", "好，我记住了：\n" + t, false);
            }
        });
        LinearLayout.LayoutParams starLp = new LinearLayout.LayoutParams(dp(28), dp(28));
        starLp.rightMargin = dp(6);
        bar.addView(star, starLp);

        input = new EditText(this);
        input.setHint("跟鱼鱼说点什么…");
        input.setHintTextColor(0xFFA6B0BF);
        input.setTextColor(0xFF1B2838);
        input.setTextSize(14f);
        input.setBackgroundColor(0x00000000);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setMaxLines(2);
        input.setMinHeight(dp(30));
        input.setPadding(dp(2), dp(6), dp(2), dp(6));
        input.setFocusable(true);
        input.setFocusableInTouchMode(true);
        try { input.setShowSoftInputOnFocus(true); } catch (Throwable ignored) {}
                // 5.151：可聚焦 EditText 被点时系统自动弹键盘，不手动 requestFocus/showSoftInput
        bar.addView(input, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        sendBtn = new TextView(this);
        sendBtn.setText("↑");
        sendBtn.setTextColor(0xFFFFFFFF);
        sendBtn.setTextSize(17f);
        sendBtn.setGravity(Gravity.CENTER);
        GradientDrawable sb = new GradientDrawable();
        sb.setShape(GradientDrawable.OVAL);
        sb.setColor(0xFF4C86F5);
        sendBtn.setBackground(sb);
        sendBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (busy && engineBusy) {
                    stopFlag = true;
                    Toast.makeText(WorkbenchActivity.this, "好，停下这一轮", Toast.LENGTH_SHORT).show();
                    return;
                }
                if (busy) {
                    Toast.makeText(WorkbenchActivity.this, "等鱼鱼说完这句～", Toast.LENGTH_SHORT).show();
                    return;
                }
                sendNow();
            }
        });
        LinearLayout.LayoutParams sendLp = new LinearLayout.LayoutParams(dp(34), dp(34));
        sendLp.leftMargin = dp(6);
        bar.addView(sendBtn, sendLp);
        // 5.102：输入条仍是整宽贴底，但放回正常竖向排版里——键盘一弹就是整块变矮，不会再跳
        root.addView(bar);

        // ---- 底部三颗状态胶囊（会话统计 / token 用量 / 上下文）----
        LinearLayout foot = new LinearLayout(this);
        foot.setOrientation(LinearLayout.HORIZONTAL);
        foot.setGravity(Gravity.CENTER_VERTICAL);

        // 5.87：三颗统计合成一条，视觉不再挤成三个白块
        footPill = new LinearLayout(this);
        footPill.setOrientation(LinearLayout.HORIZONTAL);
        footPill.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable pillg = new GradientDrawable();
        pillg.setCornerRadius(dp(16));
        pillg.setColor(0xFFFFFFFF);
        pillg.setStroke(dp(1), 0x1A000000);
        footPill.setBackground(pillg);
        footPill.setPadding(dp(4), dp(2), dp(4), dp(2));

        chipStat = footChip("↺ 0 轮");
        chipStat.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { showStatsSheet(); }
        });
        footPill.addView(chipStat);

        footPill.addView(footDivider());

        chipTok = footChip("▤ 0 tok");
        chipTok.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { showUsageSheet(); }
        });
        footPill.addView(chipTok);

        footPill.addView(footDivider());

        chipSpeed = footChip("⚡ 0 tok/s");
        footPill.addView(chipSpeed);
        // 5.92：整条统计挪到「轨迹」右边
        View tabSpacer = new View(this);
        tabRow.addView(tabSpacer, new LinearLayout.LayoutParams(0, dp(1), 1f));
        tabRow.addView(footPill, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams pillInTab = (LinearLayout.LayoutParams) footPill.getLayoutParams();
        pillInTab.rightMargin = dp(2);
        footPill.setPadding(dp(6), dp(2), dp(6), dp(2));

        View gap2 = new View(this);
        foot.addView(gap2, new LinearLayout.LayoutParams(dp(8), dp(1)));

        chipCtx = new TextView(this);
        chipCtx.setText("0%");
        chipCtx.setTextColor(0xFF7C8AA0);
        chipCtx.setTextSize(10f);
        chipCtx.setGravity(Gravity.CENTER);
        GradientDrawable cbg = new GradientDrawable();
        cbg.setShape(GradientDrawable.OVAL);
        cbg.setColor(0xFFFFFFFF);
        cbg.setStroke(dp(1), 0x1A000000);
        chipCtx.setBackground(cbg);
        chipCtx.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { showContextSheet(); }
        });
        // 5.92：上下文百分比挪到右上角
        LinearLayout.LayoutParams ctxInHead = new LinearLayout.LayoutParams(dp(34), dp(34));
        ctxInHead.leftMargin = dp(2);
        int ctxIndex = Math.max(0, headRow.getChildCount() - 1);
        headRow.addView(chipCtx, ctxIndex, ctxInHead);

        // 5.151：键盘弹起时的滚动完全交给 ScrollView 自身跟随焦点，
        // 不再注册全局布局监听做延迟 fullScroll，避免打字时页面跳动、抢焦点。

        try { warmAvatars(); } catch (Throwable ignored) {}
        showTab(true);
        rounds = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("wb_rounds", 0);
        totalTok = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong("wb_tokens", 0);
        uPrompt = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong("wb_u_prompt", 0);
        uHit = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong("wb_u_hit", 0);
        uMiss = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong("wb_u_miss", 0);
        uComp = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong("wb_u_comp", 0);
        statMs = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong("wb_stat_ms", 0);
        statTtft = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong("wb_stat_ttft", 0);
        statOutTok = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong("wb_stat_out", 0);
        steps = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("wb_steps", 0);
        totalSteps = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("wb_total_steps", 0);
        permLvl = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("wb_perm", 1);
        // 默认进入：Flash + 低思考。4.97 首次启动强制回落到这组默认，之后记住用户选择
        android.content.SharedPreferences sp = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!sp.getBoolean("wb_def97", false)) {
            sp.edit().putString(KEY_MODEL, "flash").putInt(KEY_THINK, 1).putBoolean("wb_def97", true).apply();
        }
        modelSel = "pro".equals(sp.getString(KEY_MODEL, "flash")) ? 1 : 0;
        thinkLvl = sp.getInt(KEY_THINK, 1);
        updateFoot();

        frame.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(frame);

        // 还原历史（模型上下文），气泡一律以追加式日志为准
        restoreHistory();
        boolean any = restoreFromHistoryLog();
        if (!any && !bubblesRestored) {
            try { restoreChatLog(); } catch (Throwable ignored) {}
        }
        if (!bubblesRestored) {
            // 连日志都读不出来时，退一步：从最近的会话文件里把文字铺回来
            try { restoreFromSessionFile(); } catch (Throwable ignored) {}
        }
        try {
            java.io.File lg = new java.io.File(getFilesDir(), "wb_chat_log.json");
            java.io.File bak = new java.io.File(getFilesDir(), "wb_chat_log.bak");
            logTrace("· 记录条数：" + chatLog.length() + "（内存）");
            logTrace("· 启动恢复：记录 " + (lg.exists() ? lg.length() + "B" : "无")
                    + "／备份 " + (bak.exists() ? bak.length() + "B" : "无")
                    + "／气泡 " + (bubblesRestored ? "已铺" : "没铺"));
            java.io.File cf = new java.io.File(getFilesDir(), PetApp.CRASH_FILE);
            if (cf.exists()) {
                String c = readAll(new java.io.FileInputStream(cf));
                if (c.length() > 1200) c = c.substring(0, 1200);
                logTrace("· 上次崩溃：" + c.replace('\n', ' '));
            }
        } catch (Throwable ignored) {}
        curSessId = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("wb_cur_sess", "");
        if (curSessId.length() == 0) {
            curSessId = "s" + System.currentTimeMillis();
            getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putString("wb_cur_sess", curSessId).apply();
        }
        // 5.89：一条消息都没有时给个像样的开场，而不是一片空白
        if (msgBox.getChildCount() == 0) {
            try { addWelcomeCard(); } catch (Throwable ignored) {}
        }
        final String openWhat = getIntent() == null ? null : getIntent().getStringExtra("wb_open");
        final String prompt = getIntent() == null ? null : getIntent().getStringExtra("wb_prompt");
        if (openWhat != null) {
            root.post(new Runnable() {
                @Override
                public void run() {
                    if ("workspace".equals(openWhat)) showWorkspace();
                    else if ("perm".equals(openWhat)) showPermSheet();
                }
            });
        }
        if (prompt != null && prompt.trim().length() > 0) {
            root.post(new Runnable() {
                @Override
                public void run() {
                    input.setText(prompt);
                    sendNow();
                }
            });
        }
        final long tBuilt = System.currentTimeMillis();
        if (tTap > 0) {
            msgBox.post(new Runnable() {
                @Override
                public void run() {
                    TextView dbg = new TextView(WorkbenchActivity.this);
                    dbg.setText("启动用时：排队 " + (tNow - tTap) + "ms，构建 " + (tBuilt - tNow) + "ms");
                    dbg.setTextColor(0x668899AA);
                    dbg.setTextSize(10f);
                    dbg.setPadding(0, dp(4), 0, dp(4));
                    msgBox.addView(dbg, 0);
                }
            });
        }
        } catch (Throwable t) {
            crashSafe(t);
        }
    }

    /** 兜底：出异常时给一个能用的最简界面，不再直接闪退回主页 */
    private void crashSafe(Throwable t) {
        try {
            LinearLayout mini = new LinearLayout(this);
            mini.setOrientation(LinearLayout.VERTICAL);
            mini.setBackgroundColor(0xF00C1520);
            mini.setPadding(dp(20), dp(40), dp(20), dp(20));

            TextView tv = new TextView(this);
            tv.setTextColor(0xFFE9F1FA);
            tv.setTextSize(15f);
            tv.setText("工作台刚才出了点问题，已切到简易模式。\n你可以在设置里把背景换成别的，或者先清空对话再进。");
            mini.addView(tv);

            TextView detail = new TextView(this);
            detail.setTextColor(0xFF8899AA);
            detail.setTextSize(11f);
            String msg = t.getClass().getSimpleName() + ": " + (t.getMessage() == null ? "" : t.getMessage());
            detail.setText(msg.length() > 220 ? msg.substring(0, 220) : msg);
            detail.setPadding(0, dp(10), 0, 0);
            mini.addView(detail);

            TextView back = new TextView(this);
            back.setText("返回");
            back.setTextColor(0xFFFFFFFF);
            back.setTextSize(14f);
            back.setPadding(0, dp(24), 0, 0);
            back.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    finish();
                }
            });
            mini.addView(back);
            setContentView(mini);
        } catch (Throwable ignored) {
            finish();
        }
    }

    // ---------- 接入电脑上的 DeepSeekHarness ----------

    private void showHarnessDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);

        TextView t1 = new TextView(this);
        t1.setText("电脑上开着 DSHA / Harness，并开启它的 Web 服务。手机和电脑连同一个 WiFi，"
                + "在这儿填它的地址，鱼鱼的对话就交给电脑上那套跑（工具、写代码、改文件都在电脑做）。\n"
                + "不在同一网络就先做内网穿透，把公网地址填进来。");
        t1.setTextSize(11.5f);
        t1.setTextColor(0xFF7C8A9B);
        t1.setPadding(0, 0, 0, dp(8));
        box.addView(t1);

        EditText url = new EditText(this);
        url.setHint("地址，例：http://192.168.1.20:8787");
        url.setText(harnessUrlRaw());
        url.setTextSize(13f);
        box.addView(url);

        EditText key = new EditText(this);
        key.setHint("Token / Key（没设就留空）");
        key.setText(harnessKey());
        key.setTextSize(13f);
        box.addView(key);

        EditText model = new EditText(this);
        model.setHint("模型名（留空就跟随上面选的 Flash / Pro）");
        model.setText(getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_H_MODEL, ""));
        model.setTextSize(13f);
        box.addView(model);

        TextView pairLink = new TextView(this);
        pairLink.setText("配对 IP / 打开原生页配对 →");
        pairLink.setTextColor(0xFF62C7FF);
        pairLink.setTextSize(13f);
        pairLink.setPadding(0, dp(10), 0, dp(4));
        pairLink.setClickable(true);
        box.addView(pairLink);

        final android.app.Dialog dlg = new android.app.AlertDialog.Builder(this)
                .setTitle("接入电脑上的 Harness")
                .setView(box)
                .setPositiveButton("保存并开启", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int i) {
                        String u = url.getText().toString().trim();
                        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                                .putString(KEY_H_URL, u)
                                .putString(KEY_H_KEY, key.getText().toString().trim())
                                .putString(KEY_H_MODEL, model.getText().toString().trim())
                                .putString(KEY_H_ON, u.length() > 6 ? "1" : "0").apply();
                        Toast.makeText(WorkbenchActivity.this,
                                u.length() > 6 ? "已切到电脑 Harness：" + harnessUrl() : "地址太短，没开启",
                                Toast.LENGTH_SHORT).show();
                    }
                })
                .setNeutralButton("只用手机直连", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int i) {
                        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                                .putString(KEY_H_ON, "0").apply();
                        Toast.makeText(WorkbenchActivity.this, "已切回直连 DeepSeek 官方接口",
                                Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("取消", null)
                .show();

        pairLink.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dlg.dismiss();
                startActivity(new android.content.Intent(
                        WorkbenchActivity.this, HarnessWebActivity.class)
                        .putExtra("wb_open", "pair"));
            }
        });
    }

    /** 接口设置：免费/外部 二选一，生图、视频各自一组可展开的参数 */
    private void showInterfaceMenu() {
        final String cur = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_I_PREF, imageReady() ? "mine" : "free");

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        box.setPadding(pad, pad, pad, 0);

        TextView head = new TextView(this);
        head.setText("填你自己的生图服务（火山方舟等）");
        head.setTextColor(0xFF556677);
        head.setTextSize(13f);
        head.setPadding(0, 0, 0, dp(4));
        box.addView(head);

        // ---- 生图分组（可收起） ----
        final LinearLayout imgGroup = new LinearLayout(this);
        imgGroup.setOrientation(LinearLayout.VERTICAL);
        imgGroup.setVisibility(View.GONE);

        imgGroup.addView(label("生图 · 地址"));
        final EditText base = new EditText(this);
        base.setHint("例：https://ark.cn-beijing.volces.com/api/v3");
        base.setText(iBase());
        base.setTextSize(13f);
        imgGroup.addView(base);

        imgGroup.addView(label("生图 · 模型"));
        final EditText model = new EditText(this);
        model.setHint("例：doubao-seedream-5-5-261028（控制台开通后才能用）");
        model.setText(iModel());
        model.setTextSize(13f);
        imgGroup.addView(model);

        // 5.145：常用生图型号点一下填进去，省得每次去控制台找 ID
        LinearLayout seedChips = new LinearLayout(this);
        seedChips.setOrientation(LinearLayout.HORIZONTAL);
        String[] seedNames = {"Seedream 4.0", "Seedream 5.0-flash", "Seedream 5.0-pro", "Seedream 5.5"};
        String[] seedIds = {"doubao-seedream-4-0-260415", "doubao-seedream-5-0-flash-260915",
                "doubao-seedream-5-0-pro-260628", "doubao-seedream-5-5-261028"};
        for (int i = 0; i < seedNames.length; i++) {
            final String sid = seedIds[i];
            TextView chip = new TextView(this);
            chip.setText(seedNames[i]);
            chip.setTextSize(11.5f);
            chip.setTextColor(0xFF1E2733);
            chip.setPadding(dp(10), dp(6), dp(10), dp(6));
            GradientDrawable cbg = new GradientDrawable();
            cbg.setCornerRadius(dp(9));
            cbg.setColor(0xFFEFF3F8);
            chip.setBackground(cbg);
            chip.setClickable(true);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.rightMargin = dp(6);
            chip.setLayoutParams(clp);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    model.setText(sid);
                    Toast.makeText(WorkbenchActivity.this,
                            "已填 " + sid + "，点下面测一下再保存", Toast.LENGTH_SHORT).show();
                }
            });
            seedChips.addView(chip);
        }
        imgGroup.addView(seedChips);

        imgGroup.addView(label("生图 · API Key"));
        final EditText key = new EditText(this);
        key.setHint("画图那个服务的密钥");
        key.setText(iKey());
        key.setTextSize(13f);
        imgGroup.addView(key);

        // 5.85：填完直接测一下，别等聊天里画不出来才猜
        final android.widget.Button testBtn = new android.widget.Button(this);
        testBtn.setText("测试一下（真发一次请求）");
        testBtn.setAllCaps(false);
        testBtn.setTextSize(13f);
        imgGroup.addView(testBtn);

        // 5.145：上次填好的配置留底，一键找回
        final TextView restoreBtn = new TextView(this);
        restoreBtn.setTextSize(12f);
        restoreBtn.setTextColor(0xFF2F6FE0);
        restoreBtn.setPadding(dp(2), dp(6), dp(2), dp(2));
        restoreBtn.setClickable(true);
        String bkModel = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("wb_i_bk_model", "");
        restoreBtn.setText(bkModel.length() > 0
                ? "恢复上次填好的：生图模型 " + bkModel
                : "（还没有备份，保存一次后就会留底）");
        restoreBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                android.content.SharedPreferences sp2 = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                String bm = sp2.getString("wb_i_bk_model", "");
                if (bm.length() == 0) {
                    Toast.makeText(WorkbenchActivity.this, "还没有备份", Toast.LENGTH_SHORT).show();
                    return;
                }
                base.setText(sp2.getString("wb_i_bk_base", ""));
                model.setText(bm);
                key.setText(sp2.getString("wb_i_bk_key", ""));
                Toast.makeText(WorkbenchActivity.this,
                        "已填回上次的配置，确认后点保存", Toast.LENGTH_SHORT).show();
            }
        });
        imgGroup.addView(restoreBtn);

        final TextView testStatus = new TextView(this);
        testStatus.setTextSize(12f);
        testStatus.setTextColor(0xFF556677);
        testStatus.setPadding(dp(2), dp(6), dp(2), dp(2));
        imgGroup.addView(testStatus);
        testBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                testImageService(base.getText().toString(), model.getText().toString(),
                        key.getText().toString(), testBtn, testStatus);
            }
        });

        // ---- 视频分组（可收起） ----
        final LinearLayout vidGroup = new LinearLayout(this);
        vidGroup.setOrientation(LinearLayout.VERTICAL);
        vidGroup.setVisibility(View.GONE);

        vidGroup.addView(label("视频 · 地址"));
        final EditText vBase = new EditText(this);
        vBase.setHint("例：https://open.bigmodel.cn/api/paas/v4");
        vBase.setText(vidBasePref());
        vBase.setTextSize(13f);
        vidGroup.addView(vBase);

        vidGroup.addView(label("视频 · 模型"));
        final EditText vModel = new EditText(this);
        vModel.setHint("例：cogvideox-flash");
        vModel.setText(vidModel());
        vModel.setTextSize(13f);
        vidGroup.addView(vModel);

        vidGroup.addView(label("视频 · API Key"));
        final EditText vKey = new EditText(this);
        vKey.setHint("做视频那个服务的密钥");
        vKey.setText(vidKeyPref());
        vKey.setTextSize(13f);
        vidGroup.addView(vKey);

        final TextView imgHead = sectionHeader("生图设置（点开填／收起）", imgGroup);
        final TextView vidHead = sectionHeader("视频设置（点开填／收起）", vidGroup);
        box.addView(imgHead);
        box.addView(imgGroup);
        box.addView(vidHead);
        box.addView(vidGroup);

        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(box);

        new android.app.AlertDialog.Builder(this)
                .setTitle("接口设置")
                .setView(sv)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int i) {
                        String b = base.getText().toString().trim();
                        while (b.endsWith("/")) b = b.substring(0, b.length() - 1);
                        String vb = vBase.getText().toString().trim();
                        while (vb.endsWith("/")) vb = vb.substring(0, vb.length() - 1);
                        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                                .putString(KEY_I_BASE, b)
                                .putString(KEY_I_MODEL, model.getText().toString().trim())
                                .putString(KEY_I_KEY, key.getText().toString().trim())
                                .putString(KEY_VID_BASE, vb)
                                .putString(KEY_VID_MODEL, vModel.getText().toString().trim())
                                .putString(KEY_VID_KEY, vKey.getText().toString().trim())
                                .putString(KEY_I_PREF, "mine")
                                .putString("wb_i_bk_base", b)
                                .putString("wb_i_bk_model", model.getText().toString().trim())
                                .putString("wb_i_bk_key", key.getText().toString().trim())
                                .apply();
                        Toast.makeText(WorkbenchActivity.this, "已保存，画图会走这个服务", Toast.LENGTH_SHORT).show();
                    }
                }).show();
    }

    /** 可收起的分组标题，点一下展开／收起 */
    private TextView sectionHeader(String title, final LinearLayout body) {
        final TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(14f);
        t.setTextColor(0xFF33556F);
        t.setPadding(0, dp(12), 0, dp(6));
        t.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean open = body.getVisibility() == View.VISIBLE;
                body.setVisibility(open ? View.GONE : View.VISIBLE);
            }
        });
        return t;
    }

    // ---------- 视觉接口（可选：让鱼鱼真的能看图） ----------

    private String vBase() {
        String s = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_V_BASE, "");
        return s == null ? "" : s.trim();
    }

    private String vModel() {
        String s = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_V_MODEL, "");
        return s == null ? "" : s.trim();
    }

    private String vKey() {
        String s = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_V_KEY, "");
        return s == null ? "" : s.trim();
    }

    private boolean visionReady() {
        return vBase().length() > 6 && vModel().length() > 0 && vKey().length() > 8;
    }

    // ---------- 生图接口（真·AI 生图，用来画立绘） ----------

    private String iBase() {
        String s = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_I_BASE, "");
        if (s == null) return "";
        s = s.trim();
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s;
    }

    private String iModel() {
        String s = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_I_MODEL, "");
        return s == null ? "" : s.trim();
    }

    private String iKey() {
        String s = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_I_KEY, "");
        return s == null ? "" : s.trim();
    }

    private String vidModel() {
        String s = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_VID_MODEL, "");
        if (s == null || s.trim().length() == 0) return "doubao-seedance-2-0-260128";
        return s.trim();
    }

    private boolean imageReady() {
        return iBase().length() > 6 && iModel().length() > 0 && iKey().length() > 8;
    }

    private String iUrl() {
        String b = iBase();
        if (b.endsWith("/images/generations")) return b;
        return b + "/images/generations";
    }

    private static String imgCut(String s, int n) {
        if (s == null) return "";
        return s.length() <= n ? s : s.substring(0, n) + "…";
    }

    /** 是不是在要“她本人长什么样”的图 */
    private boolean wantsLook(String q) {
        if (q == null) return false;
        String t = q.trim();
        if (t.length() == 0) return false;
        // 带问号 / 问原因：是在问事，不是要图
        if (t.contains("？") || t.contains("?") || t.contains("吗") || t.contains("为什么")
                || t.contains("怎么回事") || t.contains("是不是") || t.contains("原因")
                || t.contains("怎么")) return false;
        String[] keys = {"你的形象", "你的样子", "你长什么样", "发你的图", "发张你的图",
                "发你的照片", "你的照片", "发来看看你", "看看你长什么样", "自拍一张",
                "形象图", "把你图", "把你的图", "发我你的", "发我一张你", "你本人的图",
                "你本来长什么样", "长什么样发", "把你的照片", "发你自己的图", "给我看你的图",
                "你现在的样子", "你的立绘", "你长啥样"};
        for (String k : keys) if (t.contains(k)) return true;
        return false;
    }

    /** 是不是在让我画图 / 出图 */
    private boolean wantsImage(String q) {
        if (q == null) return false;
        String t = q.trim();
        if (t.length() == 0) return false;
        // 带问号 / 问原因 的句子是在问事，不是要图
        if (t.contains("？") || t.contains("?") || t.contains("吗") || t.contains("为什么")
                || t.contains("怎么回事") || t.contains("是不是") || t.contains("原因")
                || t.contains("怎么") || t.endsWith("呢")) return false;
        String[] keys = {"再来一版", "再来一张", "再画一张", "再画", "换一张", "重画", "重新画",
                "重新来一张", "重新来一版", "重新来", "来一张", "换个形象",
                "不满意", "多来一版", "多画一张", "画的再", "换个风格再来",
                "画一张", "画个", "画幅", "生成一张图", "生图", "做成图", "做成图片",
                "出一张图", "绘图", "画出来", "帮我画", "给我画", "画张", "来一张图", "生成图片",
                "生成一张", "画一张图", "画成", "改成", "换成", "换装", "立绘", "jk", "JK", "穿jk"};
        for (String k : keys) if (t.contains(k)) {
            if (k.equals("改成") || k.equals("换成") || k.equals("画成")) {
                if (!t.contains("图") && !t.contains("版本") && !t.contains("画")) continue;
            }
            return true;
        }
        if ((t.contains("版本") || t.contains("jk") || t.contains("JK")) &&
                (t.contains("生成") || t.contains("做") || t.contains("换") || t.contains("改"))) return true;
        // “给自己做一个（真人）形象”“做个立绘”这类也算画图
        if ((t.contains("形象") || t.contains("立绘") || t.contains("样子") || t.contains("真人"))
                && (t.contains("做") || t.contains("生成") || t.contains("画") || t.contains("换") || t.contains("变"))) return true;
        for (String k : keys) if (t.contains(k)) return true;
        // “我还要看你捧着围裙害羞低头”这类“要看到某个画面”的说法
        if ((t.contains("看") || t.contains("想要") || t.contains("要")) &&
                (t.contains("围裙") || t.contains("厨房") || t.contains("害羞") || t.contains("穿")
                        || t.contains("打扮") || t.contains("模样") || t.contains("样子")
                        || t.contains("回头") || t.contains("低头") || t.contains("娇")
                        || t.contains("萝莉") || t.contains("真人") || t.contains("照片")
                        || t.contains("自拍") || t.contains("样子") || t.contains("身子")
                        || t.contains("床上") || t.contains("睡") || t.contains("客厅")
                        || t.contains("沙发") || t.contains("厨房"))) return true;
        return false;
    }

    /** 把回复里的 ![名字](本地路径) 换成真图片气泡 */
    private String renderLocalImages(String txt) {
        try {
            // 先洗干净：HTML 标签、`](<路径>)` 这种尖括号写法
            txt = txt.replace("](<", "](").replace(">)", ")");
            txt = txt.replaceAll("(?is)<br\\s*/?>", "\n");
            txt = txt.replaceAll("(?is)</p\\s*>", "\n");
            txt = txt.replaceAll("(?is)<p[^>]*>", "");
            txt = txt.replaceAll("<[^>]{1,60}>", "");
            txt = txt.replace("&nbsp;", " ").replace("&amp;", "&");
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("!\\[[^\\]]*\\]\\(([^)\\s]+)\\)").matcher(txt);
            StringBuffer out = new StringBuffer();
            while (m.find()) {
                String p = m.group(1);
                java.io.File f = new java.io.File(p);
                if (!f.isAbsolute()) f = new java.io.File(workDir(), p);
                if (!f.exists() && !f.isAbsolute()) {
                    // 引擎给的相对路径（如 .dsh/attachments/...）常落在引擎用户目录下
                    try {
                        java.io.File home = com.dsha.petfloat.LocalEngine.get(WorkbenchActivity.this).dshHomeDir();
                        java.io.File c1 = new java.io.File(home, p);
                        java.io.File c2 = new java.io.File(home, p.replaceFirst("^\\.?/?", ""));
                        java.io.File c3 = new java.io.File(new java.io.File(home, ".."), p);
                        if (c1.exists()) f = c1;
                        else if (c2.exists()) f = c2;
                        else if (c3.exists()) f = c3;
                        else {
                            java.io.File nb = newestEngineImage();
                            if (nb != null) f = nb;
                        }
                    } catch (Throwable ignored) {}
                }
                if (f.exists()) {
                    final java.io.File ff = f;
                    final android.net.Uri uri = android.net.Uri.fromFile(f);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            addMediaBubble("", uri, false, ff.getName());
                            scroll.fullScroll(View.FOCUS_DOWN);
                        }
                    });
                    m.appendReplacement(out, "");
                    continue;
                }
                if (p.startsWith("http")) {
                    final String u = p;
                    new Thread(new Runnable() {
                        @Override
                        public void run() {
                            try {
                                java.io.InputStream in = new java.net.URL(u).openStream();
                                android.graphics.Bitmap bm = android.graphics.BitmapFactory.decodeStream(in);
                                in.close();
                                if (bm == null) return;
                                bm = trimWatermark(bm);
                                java.io.File dir = workDir();
                                dir.mkdirs();
                                java.io.File outF = new java.io.File(dir,
                                        "net_" + System.currentTimeMillis() + ".png");
                                java.io.FileOutputStream fos = new java.io.FileOutputStream(outF);
                                bm.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, fos);
                                fos.flush(); fos.close();
                                final android.net.Uri u2 = android.net.Uri.fromFile(outF);
                                runOnUiThread(new Runnable() {
                                    @Override
                                    public void run() {
                                        addMediaBubble("", u2, false, outF.getName(), false);
                                        scroll.fullScroll(View.FOCUS_DOWN);
                                    }
                                });
                            } catch (Throwable ignored) {}
                        }
                    }).start();
                    m.appendReplacement(out, "");
                    continue;
                }
                m.appendReplacement(out, java.util.regex.Matcher.quoteReplacement(m.group(0)));
            }
            m.appendTail(out);
            String r = out.toString();
            r = r.replaceAll("\\[[^\\]]*\\]\\(https?://[^)\\s]+\\)", "");
            r = r.replaceAll("https?://[^\\s)]+", "");
            r = r.replace("刷不出来就点这里看 ~", "").replace("刷不出来就点这里看", "");
            // 引擎那些“刷不出来就点这里”的兜底话、以及图片下面的小字，全部清掉
            String[] junk = {"要是图片刷不出来，就点这里：", "要是刷不出来就点这里：",
                    "要是刷不出来，就点这里：", "刷不出来就点这里：", "点一下看全图",
                    "要是还显示不出来，我换个法子再发你。", "（图）", "(图)"};
            for (String j : junk) r = r.replace(j, "");
            r = r.replaceAll("(?m)^.*(刷不出来|点这里|看全图|点一下看).*$", "");
            r = r.replaceAll("\\n{3,}", "\n\n");
            return r.trim();
        } catch (Throwable t) {
            return txt;
        }
    }

    private String lastGenPrompt = "";

    private void rememberGenPrompt(String p) {
        lastGenPrompt = p == null ? "" : p;
        try {
            getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putString("wb_last_gen_prompt", lastGenPrompt).apply();
        } catch (Throwable ignored) {}
    }

    /** 从旧聊天里找最近一句画图要求，兜住重启后“再来一版”没有描述的情况 */
    private String lastGenPromptFromLog() {
        try {
            for (int i = chatLog.length() - 1; i >= 0; i--) {
                JSONObject o = chatLog.optJSONObject(i);
                if (o == null) continue;
                if (!"user".equals(o.optString("role", ""))) continue;
                String t = o.optString("text", "");
                if (t.length() < 8) continue;
                if (t.contains("jk") || t.contains("JK") || t.contains("画") || t.contains("版本")) return t;
            }
        } catch (Throwable ignored) {}
        return "";
    }

    /** 从一句话里取出画图用的提示词 */
    private String imagePromptOf(String q) {
        String t = q == null ? "" : q.trim();
        String[] cuts = {"画一张", "画个", "生成一张图", "生图", "帮我画", "给我画", "画张", "来一张图", "生成图片"};
        for (String c : cuts) {
            int i = t.indexOf(c);
            if (i >= 0) t = t.substring(i + c.length());
        }
        t = t.replace("帮我", "").replace("给我", "").replace("可以吗", "").replace("好不好", "").trim();
        if (t.length() == 0) t = q;
        return t;
    }

    private boolean useMineChannel() {
        // 免费通道已下线，画图只走用户自己填的外部服务
        return imageReady();
    }

    /** 把接口返回的报错翻成一句人话，不把原始 JSON 甩给用户 */
    private String arkReason(String rb) {
        String low = rb == null ? "" : rb.toLowerCase();
        if (low.contains("quota") || low.contains("balance") || low.contains("insufficient")
                || low.contains("欠费") || low.contains("余额")) return "这次没画出来，接口那边说额度或余额不够了。";
        if (low.contains("invalid") || low.contains("not found") || low.contains("model"))
            return "这次没画出来，接口那边说模型名或参数不对。";
        if (low.contains("auth") || low.contains("401") || low.contains("403") || low.contains("key"))
            return "这次没画出来，接口那边说密钥没通过。";
        if (low.contains("timeout") || low.contains("timed out")) return "这次没画出来，接口那边超时了。";
        return "这次没画出来，接口那边没给图，等会儿再让我试一次。";
    }

    private String genImage(String prompt, String size) {
        if (prompt == null) prompt = "";
        prompt = prompt.trim();
        if (prompt.length() == 0) return "缺少 prompt，没法画。";
        // 5.144：没填外部生图接口就回落到免费通道（pollinations，失败再换 AI Horde），
        // 不再拦着说“免费已停用”——那是之前 401 时的临时说法
        if (!useMineChannel()) {
            logTrace("· 生图走免费通道（没填外部接口）");
            return genImageDefaultText(prompt, size);
        }
        if (size == null || size.trim().length() == 0) size = "1024x1536";
        size = size.trim();
        java.net.HttpURLConnection c = null;
        try {
            java.net.URL u = new java.net.URL(iUrl());
            c = (java.net.HttpURLConnection) u.openConnection();
            c.setRequestMethod("POST");
            c.setConnectTimeout(8000);
            c.setReadTimeout(120000);
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            c.setRequestProperty("Authorization", "Bearer " + iKey());
            JSONObject body = new JSONObject();
            body.put("model", iModel());
            body.put("prompt", prompt);
            body.put("n", 1);
            body.put("size", size);
            body.put("response_format", "b64_json");
            if (iBase().indexOf("volces.com") >= 0) body.put("watermark", false);
            java.io.OutputStream os = c.getOutputStream();
            os.write(body.toString().getBytes("UTF-8"));
            os.flush();
            os.close();
            int code = c.getResponseCode();
            java.io.InputStream is = code >= 400 ? c.getErrorStream() : c.getInputStream();
            StringBuilder sb = new StringBuilder();
            if (is != null) {
                java.io.BufferedReader br = new java.io.BufferedReader(new java.io.InputStreamReader(is, "UTF-8"));
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
                br.close();
            }
            String rb = sb.toString();
            if (code >= 400) {
                // 有的服务商尺寸参数只认 2K，自动兜一次
                if (!"2K".equals(size) && rb != null && rb.contains("size")) return genImage(prompt, "2K");
                logTrace("! 我的通道返回 HTTP " + code + "，回落免费通道：" + imgCut(rb, 400));
                String free = genImageDefaultText(prompt, size);
                if (free != null && free.length() > 0) return free;
                return arkReason(rb);
            }
            JSONObject jo = new JSONObject(rb);
            JSONArray data = jo.optJSONArray("data");
            if (data == null || data.length() == 0) {
                logTrace("! 通道回包无图：" + imgCut(rb, 400));
                return arkReason(rb);
            }
            JSONObject item = data.optJSONObject(0);
            if (item == null) return arkReason(rb);
            String b64 = item.optString("b64_json", "");
            String url = item.optString("url", "");
            android.graphics.Bitmap bm = null;
            if (b64 != null && b64.length() > 100) {
                byte[] bytes = android.util.Base64.decode(b64, android.util.Base64.DEFAULT);
                bm = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
            }
            if (bm == null && url != null && url.length() > 8) {
                java.io.InputStream in = new java.net.URL(url).openStream();
                bm = android.graphics.BitmapFactory.decodeStream(in);
                in.close();
            }
            if (bm == null) return "这次没画出来（接口返回了东西但解不开图），再让我试一次。";
            java.io.File dir = workDir();
            dir.mkdirs();
            String path = new java.io.File(dir, "gen_" + System.currentTimeMillis() + ".png").getAbsolutePath();
            java.io.FileOutputStream fos = new java.io.FileOutputStream(path);
            bm.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, fos);
            fos.flush();
            fos.close();
            final android.net.Uri uri = android.net.Uri.fromFile(new java.io.File(path));
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    addMediaBubble("（画好了）", uri, false, "gen.png");
                    scroll.fullScroll(View.FOCUS_DOWN);
                }
            });
            logTrace("· 生图完成：" + bm.getWidth() + "×" + bm.getHeight() + " → " + path);
            return "画好啦，喜欢的话就说「再来一版」～";
        } catch (Throwable e) {
            logTrace("! 生图接口异常：" + e.getClass().getSimpleName() + " " + e.getMessage());
            String m = e.getMessage() == null ? "" : e.getMessage();
            if (m.contains("timeout") || m.contains("Timeout")) return "这次没画出来，接口那边超时了，等会儿再让我试一次。";
            if (m.contains("host") || m.contains("Unable") || m.contains("Connection"))
                return "这次没画出来，连不上那个服务（地址可能写错或网络不通）。";
            return "这次没画出来，接口那边报错了，再试一次看看。";
        } finally {
            try { if (c != null) c.disconnect(); } catch (Throwable ignored) { }
        }
    }

    /** 设置页里的“测试一下”：拿当前填的值真发一次最小请求，把结果翻成人话（不画图给用户） */
    private void testImageService(final String base, final String model, final String key,
                                  final android.widget.Button btn, final TextView status) {
        final String b = base == null ? "" : base.trim();
        final String m = model == null ? "" : model.trim();
        final String k = key == null ? "" : key.trim();
        if (b.length() < 8 || m.length() == 0 || k.length() < 8) {
            status.setTextColor(0xFFB00020);
            status.setText("地址、模型、API Key 三样都要填上，我才测得出来。");
            return;
        }
        btn.setEnabled(false);
        status.setTextColor(0xFF556677);
        status.setText("正在真发一次请求，最多等两分钟…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                String res;
                boolean ok = false;
                java.net.HttpURLConnection c = null;
                try {
                    String url = b;
                    if (!url.endsWith("/images/generations")) url = url + "/images/generations";
                    c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
                    c.setRequestMethod("POST");
                    c.setConnectTimeout(10000);
                    c.setReadTimeout(120000);
                    c.setDoOutput(true);
                    c.setRequestProperty("Content-Type", "application/json");
                    c.setRequestProperty("Authorization", "Bearer " + k);
                    JSONObject body = new JSONObject();
                    body.put("model", m);
                    body.put("prompt", "一只橘色的猫，简单插画，浅色背景");
                    body.put("n", 1);
                    body.put("size", "2K");
                    body.put("response_format", "url");
                    if (b.indexOf("volces.com") >= 0) body.put("watermark", false);
                    java.io.OutputStream os = c.getOutputStream();
                    os.write(body.toString().getBytes("UTF-8"));
                    os.flush();
                    os.close();
                    int code = c.getResponseCode();
                    java.io.InputStream is = code >= 400 ? c.getErrorStream() : c.getInputStream();
                    StringBuilder sb = new StringBuilder();
                    if (is != null) {
                        java.io.BufferedReader br = new java.io.BufferedReader(
                                new java.io.InputStreamReader(is, "UTF-8"));
                        String line;
                        while ((line = br.readLine()) != null) sb.append(line);
                        br.close();
                    }
                    String rb = sb.toString();
                    if (code >= 400) {
                        logTrace("! 生图测试 HTTP " + code + "：" + imgCut(rb, 400));
                        res = testReason(rb, code);
                    } else {
                        JSONObject jo = new JSONObject(rb);
                        JSONArray data = jo.optJSONArray("data");
                        String u = "";
                        String b64 = "";
                        if (data != null && data.length() > 0) {
                            JSONObject it = data.optJSONObject(0);
                            if (it != null) {
                                u = it.optString("url", "");
                                b64 = it.optString("b64_json", "");
                            }
                        }
                        if (u.length() > 8 || b64.length() > 100) {
                            ok = true;
                            res = "通了！模型、密钥、地址都对，真画出了一张图。已经自动保存，画图就走这套。";
                            try {
                                getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                                        .putString(KEY_I_BASE, b)
                                        .putString(KEY_I_MODEL, m)
                                        .putString(KEY_I_KEY, k)
                                        .putString(KEY_I_PREF, "mine").apply();
                                com.dsha.petfloat.PetApp.syncDrawEnv(WorkbenchActivity.this);
                            } catch (Throwable ignored) {}
                        } else {
                            logTrace("! 生图测试回包没图：" + imgCut(rb, 400));
                            res = "请求通了，但回包里没有图，模型名可能对不上这个接口。";
                        }
                    }
                } catch (Throwable t) {
                    String msg = t.getMessage() == null ? "" : t.getMessage();
                    logTrace("! 生图测试异常：" + t.getClass().getSimpleName() + " " + msg);
                    if (msg.contains("timeout") || msg.contains("Timeout")) {
                        res = "超时了：地址通着，但两分钟没出图，可能是网络慢或服务在排队。";
                    } else if (msg.contains("host") || msg.contains("Unable")
                            || msg.contains("Connection") || msg.contains("SSL")) {
                        res = "连不上：地址可能写错了，或者现在没网。";
                    } else {
                        res = "这次没测通：" + shortText(msg);
                    }
                    ok = false;
                } finally {
                    try { if (c != null) c.disconnect(); } catch (Throwable ignored) { }
                }
                final String fr = res;
                final boolean fok = ok;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        btn.setEnabled(true);
                        status.setTextColor(fok ? 0xFF1B7A3A : 0xFFB00020);
                        status.setText(fr);
                    }
                });
            }
        }).start();
    }

    /** 测试失败时说清卡在哪：没开通／ID 写错／Key 不对／余额／限流／连不上 */
    private String testReason(String rb, int code) {
        String low = rb == null ? "" : rb.toLowerCase();
        if (code == 401 || code == 403 || low.contains("authentication") || low.contains("invalid api key"))
            return "Key 没通过：这个 API Key 不对，或者没有这个模型的权限。";
        if (code == 429 || low.contains("rate limit") || low.contains("too many"))
            return "被限流了：请求太频繁，等一分钟再测。";
        if (low.contains("quota") || low.contains("balance") || low.contains("insufficient")
                || low.contains("余额") || low.contains("欠费"))
            return "额度或余额不够：去控制台看一下账户余额。";
        if (low.contains("not found") || low.contains("notfound") || low.contains("does not exist")
                || low.contains("invalidendpoint") || low.contains("invalid model")
                || low.contains("access denied") || low.contains("not activated")
                || low.contains("permission"))
            return "模型不可用：这个模型要么没在控制台开通，要么 ID 写错了（照着「已开通模型」里的完整 ID 复制）。";
        if (low.contains("size") || low.contains("parameter") || low.contains("invalid"))
            return "参数不对：模型名或尺寸跟这个接口不匹配。";
        return "接口回了 HTTP " + code + "：" + imgCut(rb, 160);
    }

    /** 免费通道会在右下角盖水印，直接把最底下一条裁掉 */
    private android.graphics.Bitmap trimWatermark(android.graphics.Bitmap bm) {
        try {
            if (bm == null || bm.getWidth() < 300) return bm;
            int cut = (int) (bm.getHeight() * 0.065f);
            if (cut < 12 || bm.getHeight() - cut < 200) return bm;
            return android.graphics.Bitmap.createBitmap(bm, 0, 0, bm.getWidth(),
                    bm.getHeight() - cut);
        } catch (Throwable t) {
            return bm;
        }
    }

    /** 鱼鱼本人的固定设定：画图时一并带上，避免“鱼鱼”被当鱼 */
    private static final String PET_LOOK =
            "同一个动漫少女角色：蓝发蓝眼，白色荷叶边女仆装，鲸鱼尾巴形状的发饰，柔和光线，精致细节";

    /** 取 App 里那张立绘，转成 base64（只发给画图服务，不上传公网） */
    private String charImageBase64() {
        try {
            android.graphics.Bitmap bm;
            java.io.InputStream in = getAssets().open("char_full.png");
            bm = android.graphics.BitmapFactory.decodeStream(in);
            in.close();
            if (bm == null) return null;
            // 压到长边 1024，控制体积
            int w = bm.getWidth(), h = bm.getHeight();
            float k = 1024f / Math.max(w, h);
            if (k < 1f) bm = android.graphics.Bitmap.createScaledBitmap(
                    bm, Math.max(1, (int) (w * k)), Math.max(1, (int) (h * k)), true);
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            bm.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, bos);
            byte[] b = bos.toByteArray();
            if (b.length > 3 * 1024 * 1024) return null;
            return android.util.Base64.encodeToString(b, android.util.Base64.NO_WRAP);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 没填外部接口时用的默认免费生图服务（不需要密钥，画完直接存本地） */
    private String genImageDefault(String prompt, String size) {
        String p = prompt == null ? "" : prompt;
        boolean dressChange = p.contains("jk") || p.contains("JK") || p.contains("裙")
                || p.contains("衣") || p.contains("服") || p.contains("换") || p.contains("改");
        String full;
        if (dressChange) {
            // 换装/换风格：不再套女仆装人设，也不再拿旧立绘当参考，免得旧衣服压过新要求
            String extra = "";
            if (p.contains("jk") || p.contains("JK")) extra = "，穿 JK 制服：白衬衫、百褶裙、领结";
            full = "同一个动漫少女角色（蓝发蓝眼，鱼尾发饰），这次服装和造型是：" + p + extra
                    + "。只画她本人，全身，干净背景";
            return genImageDefaultText(full, size);
        }
        full = PET_LOOK + "。画面内容：" + p;
        String ref = charImageBase64();
        if (ref != null) {
            String r = genImageHordeRef(full, ref);
            if (r != null) return r;
        }
        return genImageDefaultText(full, size);
    }

    private String genImageDefaultText(String prompt, String size) {
        if (prompt == null) prompt = "";
        prompt = prompt.trim();
        if (prompt.length() == 0) return "缺少 prompt，没法画。";
        int w = 1024, h = 1536;
        try {
            if (size != null && size.indexOf('x') > 0) {
                String[] p = size.trim().split("x");
                w = Integer.parseInt(p[0].trim());
                h = Integer.parseInt(p[1].trim());
            } else if (size != null && size.trim().toUpperCase().startsWith("2K")) {
                w = 1440; h = 1440;
            }
        } catch (Throwable ignored) {}
        try {
            String url = "https://image.pollinations.ai/prompt/"
                    + java.net.URLEncoder.encode(prompt, "UTF-8")
                    + "?width=" + w + "&height=" + h + "&nologo=true&seed=" + (System.currentTimeMillis() % 999999);
            java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
            c.setConnectTimeout(10000);
            c.setReadTimeout(150000);
            c.setRequestProperty("User-Agent", "Mozilla/5.0 PetFloat");
            int code = c.getResponseCode();
            if (code >= 400) return genImageHorde(prompt, w, h);
            android.graphics.Bitmap bm = android.graphics.BitmapFactory.decodeStream(c.getInputStream());
            c.disconnect();
            if (bm == null) return genImageHorde(prompt, w, h);
            bm = trimWatermark(bm);
            java.io.File dir = workDir();
            dir.mkdirs();
            String path = new java.io.File(dir, "gen_" + System.currentTimeMillis() + ".png").getAbsolutePath();
            java.io.FileOutputStream fos = new java.io.FileOutputStream(path);
            bm.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, fos);
            fos.flush();
            fos.close();
            final android.net.Uri uri = android.net.Uri.fromFile(new java.io.File(path));
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    addMediaBubble("（画好了）", uri, false, "gen.png");
                    scroll.fullScroll(View.FOCUS_DOWN);
                }
            });
            logTrace("· 生图完成(默认)：" + bm.getWidth() + "×" + bm.getHeight() + " → " + path);
            return "画好啦，喜欢的话就说「再来一版」～";
        } catch (Throwable e) {
            return genImageHorde(prompt, w, h);
        }
    }

    /** 带立绘参考的 img2img；成功返回结果文案，失败返回 null */
    private String genImageHordeRef(String prompt, String refB64) {
        try {
            String body = "{\"prompt\":" + JSONObject.quote(prompt)
                    + ",\"params\":{\"width\":768,\"height\":768,\"steps\":24,"
                    + "\"source_image\":" + JSONObject.quote(refB64) + ","
                    + "\"source_processing\":\"img2img\"},"
                    + "\"nsfw\":false}";
            String id = hordeSubmit(body);
            if (id == null) return null;
            String imgUrl = hordeWait(id);
            if (imgUrl == null) return null;
            return saveAndShow(imgUrl, "照着立绘画的");
        } catch (Throwable t) {
            return null;
        }
    }

    private String hordeSubmit(String body) {
        try {
            java.net.HttpURLConnection c = (java.net.HttpURLConnection)
                    new java.net.URL("https://aihorde.net/api/v2/generate/async").openConnection();
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setConnectTimeout(15000);
            c.setReadTimeout(60000);
            c.setRequestProperty("Content-Type", "application/json");
            c.setRequestProperty("apikey", "0000000000");
            java.io.OutputStream os = c.getOutputStream();
            os.write(body.getBytes("UTF-8"));
            os.flush(); os.close();
            if (c.getResponseCode() >= 400) return null;
            String id = new JSONObject(readAll(c.getInputStream())).optString("id", "");
            return id.length() > 8 ? id : null;
        } catch (Throwable t) {
            return null;
        }
    }

    private String hordeWait(String id) {
        try {
            long end = System.currentTimeMillis() + 180000L;
            while (System.currentTimeMillis() < end) {
                Thread.sleep(3000);
                java.net.HttpURLConnection q = (java.net.HttpURLConnection)
                        new java.net.URL("https://aihorde.net/api/v2/generate/status/" + id).openConnection();
                q.setConnectTimeout(10000);
                q.setReadTimeout(20000);
                q.setRequestProperty("apikey", "0000000000");
                if (q.getResponseCode() >= 400) return null;
                JSONObject jo = new JSONObject(readAll(q.getInputStream()));
                JSONArray gen = jo.optJSONArray("generations");
                if (gen != null && gen.length() > 0) {
                    String u = gen.optJSONObject(0).optString("img", "");
                    if (u.length() > 8) return u;
                }
                if (jo.optBoolean("done", false)) return null;
            }
        } catch (Throwable t) {
            return null;
        }
        return null;
    }

    private String saveAndShow(String imgUrl, String note) {
        try {
            java.io.InputStream in = new java.net.URL(imgUrl).openStream();
            android.graphics.Bitmap bm = android.graphics.BitmapFactory.decodeStream(in);
            in.close();
            if (bm == null) return null;
            java.io.File dir = workDir();
            dir.mkdirs();
            String path = new java.io.File(dir, "gen_" + System.currentTimeMillis() + ".png").getAbsolutePath();
            java.io.FileOutputStream fos = new java.io.FileOutputStream(path);
            bm.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, fos);
            fos.flush(); fos.close();
            final android.net.Uri uri = android.net.Uri.fromFile(new java.io.File(path));
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    addMediaBubble("（画好了）", uri, false, "gen.png");
                    scroll.fullScroll(View.FOCUS_DOWN);
                }
            });
            logTrace("· 生图完成(" + note + ")：" + bm.getWidth() + "×" + bm.getHeight() + " → " + path);
            return "画好啦，喜欢的话就说「再来一版」～";
        } catch (Throwable t) {
            return null;
        }
    }

    /** 备用免费生图：AI Horde（匿名队列，不需要钥匙，慢一点但不容易失败） */
    private String genImageHorde(String prompt, int w, int h) {
        try {
            String body = "{\"prompt\":" + JSONObject.quote(prompt)
                    + ",\"params\":{\"width\":" + Math.min(w, 768) + ",\"height\":" + Math.min(h, 768)
                    + ",\"steps\":20},\"nsfw\":false}";
            java.net.HttpURLConnection c = (java.net.HttpURLConnection)
                    new java.net.URL("https://aihorde.net/api/v2/generate/async").openConnection();
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setConnectTimeout(10000);
            c.setReadTimeout(30000);
            c.setRequestProperty("Content-Type", "application/json");
            c.setRequestProperty("apikey", "0000000000");
            java.io.OutputStream os = c.getOutputStream();
            os.write(body.getBytes("UTF-8"));
            os.flush(); os.close();
            if (c.getResponseCode() >= 400) return "两个免费生图服务这会儿都不通，可以先去「接口设置」里填你自己的生图接口。";
            String rb = imgCut(readAll(c.getInputStream()), 4000);
            String id = new JSONObject(rb).optString("id", "");
            if (id.length() < 8) return "两个免费生图服务这会儿都不通，可以先去「接口设置」里填你自己的生图接口。";
            String imgUrl = null;
            long end = System.currentTimeMillis() + 120000L;
            while (System.currentTimeMillis() < end) {
                Thread.sleep(3000);
                java.net.HttpURLConnection q = (java.net.HttpURLConnection)
                        new java.net.URL("https://aihorde.net/api/v2/generate/status/" + id).openConnection();
                q.setConnectTimeout(10000);
                q.setReadTimeout(20000);
                q.setRequestProperty("apikey", "0000000000");
                if (q.getResponseCode() >= 400) break;
                String st = readAll(q.getInputStream());
                JSONObject jo = new JSONObject(st);
                JSONArray gen = jo.optJSONArray("generations");
                if (gen != null && gen.length() > 0) {
                    imgUrl = gen.optJSONObject(0).optString("img", "");
                    if (imgUrl.length() > 8) break;
                }
                if (jo.optBoolean("done", false) && imgUrl == null) break;
            }
            if (imgUrl == null) return "备用生图服务排队太久，这次没出图，等一下再试一次就好。";
            java.io.InputStream in = new java.net.URL(imgUrl).openStream();
            android.graphics.Bitmap bm = android.graphics.BitmapFactory.decodeStream(in);
            in.close();
            if (bm == null) return "这次没画出来（免费通道也没成），过一会儿再让我试一次。";
            java.io.File dir = workDir();
            dir.mkdirs();
            String path = new java.io.File(dir, "gen_" + System.currentTimeMillis() + ".png").getAbsolutePath();
            java.io.FileOutputStream fos = new java.io.FileOutputStream(path);
            bm.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, fos);
            fos.flush(); fos.close();
            final android.net.Uri uri = android.net.Uri.fromFile(new java.io.File(path));
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    addMediaBubble("（画好了）", uri, false, "gen.png");
                    scroll.fullScroll(View.FOCUS_DOWN);
                }
            });
            logTrace("· 生图完成(备用)：" + bm.getWidth() + "×" + bm.getHeight() + " → " + path);
            return "画好啦，喜欢的话就说「再来一版」～";
        } catch (Throwable e) {
            return "两个免费生图服务这会儿都不通，可以先去「接口设置」里填你自己的生图接口。";
        }
    }

    private android.app.Dialog memoryDialog;

    private boolean autoLearnOn() {
        return getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean("wb_auto_learn", true);
    }

    private String memorySlotLabel(String slot) {
        if (slot == null) return "记忆";
        if ("name".equals(slot)) return "称呼";
        if ("birthday".equals(slot)) return "生日";
        if ("like".equals(slot)) return "喜欢";
        if ("dislike".equals(slot)) return "讨厌";
        if ("work".equals(slot)) return "工作";
        if ("study".equals(slot)) return "学习/考试";
        if ("home".equals(slot)) return "住处";
        if ("pet".equals(slot)) return "宠物";
        if ("event".equals(slot)) return "近况";
        if ("todo".equals(slot)) return "待跟进";
        if ("summary".equals(slot)) return "近况摘要";
        if ("note".equals(slot)) return "重要的话";
        return "记忆";
    }

    private String memorySrcLabel(String src) {
        if ("manual".equals(src)) return "手动";
        if ("auto".equals(src)) return "自动识别";
        if ("tag".equals(src)) return "鱼鱼提炼";
        if ("summary".equals(src)) return "摘要";
        if ("import".equals(src)) return "导入";
        return "已保存";
    }

    private String memoryTime(long t) {
        try {
            if (t <= 0) return "";
            return new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(new Date(t));
        } catch (Throwable ignored) {
            return "";
        }
    }

    private void showMemoryDialog() {
        if (memoryDialog != null) {
            try { memoryDialog.dismiss(); } catch (Throwable ignored) {}
            memoryDialog = null;
        }

        final JSONArray items = FishMemory.all(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), 0);

        TextView aff = new TextView(this);
        aff.setText("亲密度：" + Affinity.get(this) + "%（" + Affinity.label(this) + "）");
        aff.setTextColor(0xFFCFDDEE);
        aff.setTextSize(12f);
        aff.setPadding(dp(2), 0, dp(2), dp(6));
        box.addView(aff);

        android.widget.CheckBox autoLearn = new android.widget.CheckBox(this);
        autoLearn.setText("自动记住明确信息（我叫/我喜欢/我在忙等）");
        autoLearn.setTextSize(12f);
        autoLearn.setTextColor(0xFFCFDDEE);
        autoLearn.setChecked(autoLearnOn());
        autoLearn.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton b, boolean v) {
                getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                        .putBoolean("wb_auto_learn", v).apply();
            }
        });
        box.addView(autoLearn);

        android.widget.CheckBox auto = new android.widget.CheckBox(this);
        auto.setText("自动把近况压成摘要（每 10 轮左右一次，花少量 token）");
        auto.setTextSize(12f);
        auto.setTextColor(0xFFCFDDEE);
        auto.setChecked(autoSummaryOn());
        auto.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton b, boolean v) {
                getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                        .putBoolean("wb_auto_sum", v).apply();
            }
        });
        box.addView(auto);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(0, dp(8), 0, dp(4));
        String[] actionNames = {"＋ 手动新增", "导出备份", "导入备份", "压缩近况"};
        for (int ai = 0; ai < actionNames.length; ai++) {
            final int actionIndex = ai;
            TextView act = new TextView(this);
            act.setText(actionNames[ai]);
            act.setTextColor(0xFF7FD4FF);
            act.setTextSize(12f);
            act.setPadding(dp(8), dp(7), dp(8), dp(7));
            act.setClickable(true);
            act.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (actionIndex == 0) showAddMemoryDialog();
                    else if (actionIndex == 1) exportMemory();
                    else if (actionIndex == 2) pickImportMemory();
                    else summarizeNow(true);
                }
            });
            actions.addView(act);
        }
        box.addView(actions);

        TextView tip = new TextView(this);
        tip.setTextSize(11f);
        tip.setTextColor(0xFF8899AA);
        tip.setText(items.length() == 0
                ? "还没记住什么。跟鱼鱼说说你自己（我叫…、我喜欢…、我最近…），或点上面“手动新增”。"
                : "这些是鱼鱼记住的关于你的事，点一条可以删除。清空聊天不会动这里；换手机前请先导出备份。");
        box.addView(tip);

        for (int i = 0; i < items.length(); i++) {
            final int index = i;
            JSONObject o = items.optJSONObject(i);
            if (o == null) continue;
            final String t = o.optString("text", "");
            if (t.trim().length() == 0) continue;

            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(10), dp(8), dp(10), dp(8));
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(10));
            bg.setColor(0x14FFFFFF);
            card.setBackground(bg);
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cp.topMargin = dp(7);
            card.setLayoutParams(cp);

            TextView row = new TextView(this);
            row.setText(t);
            row.setTextColor(0xFFE9F1FA);
            row.setTextSize(13f);
            row.setLineSpacing(dp(3), 1f);
            card.addView(row);

            String meta = memorySlotLabel(o.optString("slot"))
                    + " · " + memorySrcLabel(o.optString("src"));
            String tm = memoryTime(o.optLong("t", 0));
            if (tm.length() > 0) meta += " · " + tm;
            TextView metaView = new TextView(this);
            metaView.setText(meta);
            metaView.setTextColor(0xFF8FA3B8);
            metaView.setTextSize(10.5f);
            metaView.setPadding(0, dp(4), 0, 0);
            card.addView(metaView);

            card.setClickable(true);
            card.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    new android.app.AlertDialog.Builder(WorkbenchActivity.this)
                            .setTitle("删掉这条记忆？")
                            .setMessage(t)
                            .setPositiveButton("删掉", new android.content.DialogInterface.OnClickListener() {
                                @Override
                                public void onClick(android.content.DialogInterface d, int i2) {
                                    FishMemory.removeAt(WorkbenchActivity.this, index);
                                    Toast.makeText(WorkbenchActivity.this, "已删除", Toast.LENGTH_SHORT).show();
                                    showMemoryDialog();
                                }
                            })
                            .setNegativeButton("留着", null)
                            .show();
                }
            });
            box.addView(card);
        }

        ScrollView sv = new ScrollView(this);
        sv.addView(box);

        memoryDialog = new android.app.AlertDialog.Builder(this)
                .setTitle("鱼鱼记住的我（" + items.length() + "）")
                .setView(sv)
                .setPositiveButton("完成", null)
                .setNegativeButton("全部忘掉", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int i2) {
                        new android.app.AlertDialog.Builder(WorkbenchActivity.this)
                                .setTitle("确定全部忘掉？")
                                .setMessage("所有档案、近况和重要原话都会从本机删除。建议先导出备份。")
                                .setPositiveButton("全部删除", new android.content.DialogInterface.OnClickListener() {
                                    @Override
                                    public void onClick(android.content.DialogInterface d2, int j) {
                                        FishMemory.forget(WorkbenchActivity.this);
                                        Toast.makeText(WorkbenchActivity.this, "记忆清空了，重新认识一下吧",
                                                Toast.LENGTH_SHORT).show();
                                        showMemoryDialog();
                                    }
                                })
                                .setNegativeButton("取消", null)
                                .show();
                    }
                })
                .show();
        memoryDialog.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(android.content.DialogInterface d) {
                if (memoryDialog == d) memoryDialog = null;
            }
        });
    }

    /** 5.162：聊天默认直连（不经引擎工具），也不影响原生页用引擎 */
    private void showChatModeDialog() {
        boolean engineOff = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean("wb_engine_off", true);
        String cur = ApiChannels.current(this);
        String tip = "当前：" + (engineOff ? "只用直连" : "引擎优先")
                + "\n直连用的通道：" + (cur == null || cur.length() == 0 ? "还没选（会用 DeepSeek Key）" : cur);
        new android.app.AlertDialog.Builder(this)
                .setTitle("聊天走哪条")
                .setMessage(tip)
                .setItems(new String[]{"只用直连（推荐：稳，插件用不上）", "引擎优先（能调引擎插件，容易卡住）"},
                        new android.content.DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(android.content.DialogInterface d, int which) {
                                getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                                        .putBoolean("wb_engine_off", which == 0)
                                        .putBoolean("wb_prefer_direct", true).apply();
                                Toast.makeText(WorkbenchActivity.this,
                                        which == 0 ? "引擎通道已关，只用直连" : "已切到引擎优先",
                                        Toast.LENGTH_SHORT).show();
                            }
                        })
                .setNegativeButton("取消", null)
                .show();
    }

    /** 5.163：电脑 D 盘记忆库 —— 填地址、测连、立即同步、自动同步 */
    private void showPcMemoryDialog() {
        final android.widget.LinearLayout box = new android.widget.LinearLayout(this);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        int pad = (int) (getResources().getDisplayMetrics().density * 16);
        box.setPadding(pad, pad, pad, pad);

        final android.widget.EditText input = new android.widget.EditText(this);
        input.setHint("http://192.168.1.5:8327（电脑窗口里会显示）");
        input.setText(PcMemory.url(this));
        input.setTextSize(14);
        box.addView(input);

        final android.widget.TextView stat = new android.widget.TextView(this);
        stat.setTextSize(13);
        stat.setPadding(0, pad / 2, 0, pad / 2);
        long last = PcMemory.lastAt(this);
        stat.setText("自动同步：" + (PcMemory.auto(this) ? "开" : "关")
                + (last > 0 ? "　上次：" + android.text.format.DateFormat.format("MM-dd HH:mm", last) : "　上次：还没同步过")
                + (PcMemory.lastResult(this).length() > 0 ? "\n上次结果：" + PcMemory.lastResult(this) : "")
                + "\n本地记忆：" + FishMemory.all(this).length() + " 条");
        box.addView(stat);

        final android.widget.Button testBtn = new android.widget.Button(this);
        testBtn.setText("测试能不能连上电脑");
        box.addView(testBtn);

        final android.widget.Button syncBtn = new android.widget.Button(this);
        syncBtn.setText("立即同步（上传+拉回）");
        box.addView(syncBtn);

        final android.widget.CheckBox autoBox = new android.widget.CheckBox(this);
        autoBox.setText("记忆变了就自动同步（手机和电脑同 Wi-Fi 时）");
        autoBox.setChecked(PcMemory.auto(this));
        box.addView(autoBox);

        final android.app.AlertDialog dlg = new android.app.AlertDialog.Builder(this)
                .setTitle("电脑记忆库（存到 D 盘）")
                .setView(box)
                .setPositiveButton("保存", null)
                .setNegativeButton("关闭", null)
                .create();

        testBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                PcMemory.setUrl(WorkbenchActivity.this, input.getText().toString());
                testBtn.setText("正在测…");
                new Thread(new Runnable() {
                    @Override public void run() {
                        final String r = PcMemory.ping(WorkbenchActivity.this);
                        runOnUiThread(new Runnable() {
                            @Override public void run() {
                                testBtn.setText("测试能不能连上电脑");
                                stat.setText(r);
                            }
                        });
                    }
                }).start();
            }
        });

        syncBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                PcMemory.setUrl(WorkbenchActivity.this, input.getText().toString());
                syncBtn.setText("正在同步…");
                new Thread(new Runnable() {
                    @Override public void run() {
                        final String r = PcMemory.sync(WorkbenchActivity.this);
                        runOnUiThread(new Runnable() {
                            @Override public void run() {
                                syncBtn.setText("立即同步（上传+拉回）");
                                stat.setText(r + "\n本地记忆：" + FishMemory.all(WorkbenchActivity.this).length() + " 条");
                                Toast.makeText(WorkbenchActivity.this, "同步完成", Toast.LENGTH_SHORT).show();
                            }
                        });
                    }
                }).start();
            }
        });

        autoBox.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(android.widget.CompoundButton b, boolean checked) {
                PcMemory.setAuto(WorkbenchActivity.this, checked);
            }
        });

        dlg.setOnShowListener(new android.content.DialogInterface.OnShowListener() {
            @Override public void onShow(android.content.DialogInterface d) {
                ((android.app.AlertDialog) d).getButton(android.app.AlertDialog.BUTTON_POSITIVE)
                        .setOnClickListener(new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                PcMemory.setUrl(WorkbenchActivity.this, input.getText().toString());
                                Toast.makeText(WorkbenchActivity.this, "地址已保存", Toast.LENGTH_SHORT).show();
                                d.dismiss();
                            }
                        });
            }
        });
        dlg.show();
    }

    /** 5.161：一条一条测通道，直接告诉你哪条是 Key 错、哪条是额度 429、哪条能用 */
    private void probeChannels() {
        Toast.makeText(this, "正在测通道，稍等十几秒…", Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            @Override
            public void run() {
                final StringBuilder sb = new StringBuilder();
                try {
                    LocalEngine le = LocalEngine.get(WorkbenchActivity.this);
                    sb.append("引擎：").append(le.isRunning() ? "在跑 · " + le.url() : "没在跑（聊天会走通道直连）").append("\n");
                    String fp = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("wb_fish_provider", "");
                    String fm = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("wb_fish_model", "");
                    if (fm.length() > 0) sb.append("聊天用的引擎模型：").append(fp.length() > 0 ? fp + "/" : "").append(fm).append("\n");
                    sb.append("\n");
                } catch (Throwable ignored) {}

                java.util.ArrayList<ApiChannels.Item> list = ApiChannels.all(WorkbenchActivity.this);
                String cur = ApiChannels.current(WorkbenchActivity.this);
                if (list.isEmpty()) {
                    sb.append("还没有配置任何通道。\n去「⋯ → 接口设置」加一条：接口地址 + 模型名 + Key。");
                } else {
                    for (ApiChannels.Item it : list) {
                        String tag = it.name.equals(cur) ? "（聊天在用）" : "";
                        sb.append("• ").append(it.name).append(tag).append("\n");
                        if (it.base == null || it.base.trim().length() == 0) {
                            sb.append("   没填接口地址\n\n");
                            continue;
                        }
                        if (it.model == null || it.model.trim().length() == 0) {
                            sb.append("   没填模型名\n\n");
                            continue;
                        }
                        if (it.key == null || it.key.trim().length() < 8) {
                            sb.append("   没填 Key\n\n");
                            continue;
                        }
                        String base = it.base.trim();
                        while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
                        JSONArray msgs = new JSONArray();
                        try {
                            JSONObject u = new JSONObject();
                            u.put("role", "user");
                            u.put("content", "在吗");
                            msgs.put(u);
                        } catch (Throwable ignored) {}
                        DirectResult r = directOnce(base + "/chat/completions", it.model.trim(),
                                it.key.trim(), msgs);
                        if (r.ok) {
                            sb.append("   正常（HTTP 200）· 回了 ").append(r.text.length()).append(" 字\n\n");
                        } else {
                            sb.append("   ").append(r.why).append("\n\n");
                        }
                    }
                }
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        ScrollView sv = new ScrollView(WorkbenchActivity.this);
                        TextView tv = new TextView(WorkbenchActivity.this);
                        tv.setText(sb.toString());
                        tv.setTextSize(12.5f);
                        tv.setTextColor(0xFFE9F1FA);
                        tv.setLineSpacing(dp(4), 1f);
                        int pad = dp(18);
                        tv.setPadding(pad, dp(8), pad, dp(4));
                        sv.addView(tv);
                        new android.app.AlertDialog.Builder(WorkbenchActivity.this)
                                .setTitle("通道自检")
                                .setView(sv)
                                .setPositiveButton("知道了", null)
                                .show();
                    }
                });
            }
        }).start();
    }

    private void showAddMemoryDialog() {
        final EditText et = new EditText(this);
        et.setHint("例如：我最近在准备期末考");
        et.setSingleLine(false);
        et.setMinLines(2);
        int pad = dp(18);
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(pad, dp(8), pad, 0);
        wrap.addView(et);
        new android.app.AlertDialog.Builder(this)
                .setTitle("手动记一条")
                .setView(wrap)
                .setPositiveButton("记住", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int which) {
                        String t = et.getText() == null ? "" : et.getText().toString().trim();
                        if (t.length() < 2) {
                            Toast.makeText(WorkbenchActivity.this, "写长一点点再记", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        FishMemory.remember(WorkbenchActivity.this, t, "manual");
                        Toast.makeText(WorkbenchActivity.this, "记住了", Toast.LENGTH_SHORT).show();
                        showMemoryDialog();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void exportMemory() {
        try {
            String name = "鱼鱼记忆备份-" + new SimpleDateFormat("yyyyMMdd-HHmm", Locale.CHINA)
                    .format(new Date()) + ".json";
            android.content.Intent it = new android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT);
            it.addCategory(android.content.Intent.CATEGORY_OPENABLE);
            it.setType("application/json");
            it.putExtra(android.content.Intent.EXTRA_TITLE, name);
            startActivityForResult(it, 7011);
        } catch (Throwable t) {
            Toast.makeText(this, "这台手机没有文件选择器，暂时无法导出", Toast.LENGTH_LONG).show();
        }
    }

    private void pickImportMemory() {
        try {
            android.content.Intent it = new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT);
            it.addCategory(android.content.Intent.CATEGORY_OPENABLE);
            it.setType("application/json");
            startActivityForResult(it, 7012);
        } catch (Throwable t) {
            Toast.makeText(this, "这台手机没有文件选择器，暂时无法导入", Toast.LENGTH_LONG).show();
        }
    }

    private boolean writeTextToUri(android.net.Uri uri, String text) {
        java.io.OutputStream os = null;
        try {
            os = getContentResolver().openOutputStream(uri);
            if (os == null) return false;
            os.write(text.getBytes("UTF-8"));
            os.flush();
            os.close();
            return true;
        } catch (Throwable t) {
            if (os != null) try { os.close(); } catch (Throwable ignored) {}
            return false;
        }
    }

    private String readTextFromUri(android.net.Uri uri) {
        java.io.InputStream in = null;
        try {
            in = getContentResolver().openInputStream(uri);
            if (in == null) return "";
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            in.close();
            return new String(bos.toByteArray(), "UTF-8");
        } catch (Throwable t) {
            if (in != null) try { in.close(); } catch (Throwable ignored) {}
            return "";
        }
    }

    private void confirmImportMemory(final String json) {
        if (json == null || json.trim().length() == 0) {
            Toast.makeText(this, "这个文件读不出来", Toast.LENGTH_LONG).show();
            return;
        }
        new android.app.AlertDialog.Builder(this)
                .setTitle("怎么导入？")
                .setItems(new String[]{"合并导入（推荐，保留现有记忆）", "覆盖导入（先清空当前记忆）"},
                        new android.content.DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(android.content.DialogInterface d, final int which) {
                                if (which == 0) {
                                    int n = FishMemory.importJson(WorkbenchActivity.this, json, false);
                                    afterImport(n);
                                } else {
                                    new android.app.AlertDialog.Builder(WorkbenchActivity.this)
                                            .setTitle("覆盖导入？")
                                            .setMessage("当前手机里的记忆会被文件内容替换，建议先导出一份。")
                                            .setPositiveButton("覆盖", new android.content.DialogInterface.OnClickListener() {
                                                @Override
                                                public void onClick(android.content.DialogInterface d2, int w) {
                                                    int n = FishMemory.importJson(WorkbenchActivity.this, json, true);
                                                    afterImport(n);
                                                }
                                            })
                                            .setNegativeButton("取消", null)
                                            .show();
                                }
                            }
                        })
                .setNegativeButton("取消", null)
                .show();
    }

    private void afterImport(int count) {
        if (count < 0) {
            Toast.makeText(this, "文件格式不对，没有导入", Toast.LENGTH_LONG).show();
            return;
        }
        Toast.makeText(this, "导入完成，写入 " + count + " 条", Toast.LENGTH_SHORT).show();
        showMemoryDialog();
    }

    // ---------- 5.22：引擎通道（与原生页同一个 dsh 引擎） ----------

    /** 引擎里给工作台用的会话 id；留空表示下一轮新建 */
    private String engineSid() {
        return getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("wb_engine_sid", "").trim();
    }

    private void saveEngineSid(String sid) {
        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("wb_engine_sid", sid == null ? "" : sid).apply();
    }

    /** 引擎通道跑一轮：建/复用会话 → 发消息 → 长轮询拿正文（用户按停就 cancel）。 */
    /** 引擎要的是本地文件路径；内容 Uri 先存一份 */
    private String persistEngineImage(android.net.Uri uri) {
        try {
            if (uri == null) return null;
            if ("file".equals(uri.getScheme())) return uri.getPath();
            return persistMedia(uri);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 每轮都给引擎的“行为约定”，避免它把人话问题当成画图任务、或者撒谎。 */
    private String engineContract() {
        return "（聊天约定：你在手机桌宠里陪对方聊天，要像一个自然、连贯、记得上下文的人。\n"
                + "1. 先把事情办成再说话；对方没明确要求，就不要画图、不要出海报/说明图/流程图/贴纸。\n"
                + "2. 只有对方明确让你画图、换装、再来一版、要立绘、要看照片，才去出图。"
                + "图真发不出来，就说清具体原因（额度、模型名、密钥、超时、连不上），不要拿别的图糊弄。\n"
                + "3. 对方问「为什么/是不是/怎么回事/原因/能不能」这类问题时，用文字认真回答：把原因、判断和结论讲清楚，"
                + "该展开就展开，不要用一句玩笑话糊过去。\n"
                + "4. 长度跟着问题走：闲聊两三句就够；问事情、问原因、要解释，就说到讲明白为止（通常三到六句）。\n"
                + "5. 不要用「上一句没传过来」「我记不住」来搪塞；不确定就顺着已经给你的上下文往下答。\n"
                + "6. 别重复你刚说过的话，也别把同一句话换几个字再说一遍。\n"
                + "7. 这一轮就好好聊天：不要调用任何工具（不查文件、不跑命令、不搜网络）。"
                + "需要判断就基于已经给你的对话直接回答，答不上来就老实说不知道。\n"
                + "8. 口语化就行，不要列表、不要 Markdown、不要 HTML、不要堆表情。\n"
                + "9. 如果这轮明确知道了关于对方的新情况（称呼、喜好、工作学习、住处、宠物、近期计划），"
                + "在最终回答最后另起一行写 <记住>一句不超过30字的事实</记住>，最多两条；没有就不写。"
                + "标签只会被程序取走，不会显示给对方。\n"
                + memoryBlock(lastUserText)
                + ")\n";
    }

    /** 5.158：引擎这一轮废了（工具批准/超时/没正文）时的兜底——直接用通道 Key 问一次，保证有回答 */
    private String fallbackWhy = "";
    private String fallbackChannel = "";
    private boolean directFirst = false;

    private static class DirectResult {
        boolean ok;
        int code;
        String text = "";
        String why = "";
    }

    /** 5.161：把“问一次通道”拆出来，兜底和通道自检共用 */
    private DirectResult directOnce(String url, String model, String key, JSONArray msgs) {
        return directOnce(url, model, key, msgs, 15000, 45000);
    }

    private DirectResult directOnce(String url, String model, String key, JSONArray msgs,
                                    int connectMs, int readMs) {
        DirectResult r = new DirectResult();
        java.net.HttpURLConnection conn = null;
        try {
            conn = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setConnectTimeout(connectMs);
            conn.setReadTimeout(readMs);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            conn.setRequestProperty("Authorization", "Bearer " + key);

            JSONObject body = new JSONObject();
            body.put("model", model);
            body.put("messages", msgs);
            body.put("temperature", 0.8);
            body.put("stream", false);

            java.io.OutputStream os = conn.getOutputStream();
            os.write(body.toString().getBytes("UTF-8"));
            os.flush();
            os.close();
            r.code = conn.getResponseCode();
            java.io.InputStream is = r.code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            StringBuilder sb = new StringBuilder();
            if (is != null) {
                java.io.BufferedReader br = new java.io.BufferedReader(new java.io.InputStreamReader(is, "UTF-8"));
                String ln;
                while ((ln = br.readLine()) != null) sb.append(ln);
                br.close();
            }
            if (r.code >= 400) {
                r.why = "通道直连 HTTP " + r.code + codeHint(r.code) + "：" + shortText(sb.toString());
                logTrace("! 直连失败 HTTP " + r.code + "：" + shortText(sb.toString()));
                return r;
            }
            JSONObject o = new JSONObject(sb.toString());
            JSONArray ch = o.optJSONArray("choices");
            if (ch == null || ch.length() == 0) {
                r.why = "通道回包里没有 choices";
                return r;
            }
            JSONObject msg = ch.optJSONObject(0).optJSONObject("message");
            String t = msg == null ? "" : msg.optString("content", "");
            if (t == null || t.trim().length() == 0) {
                r.why = "通道回了空话";
                return r;
            }
            r.ok = true;
            r.text = t;
            return r;
        } catch (Throwable t) {
            r.why = "通道请求出错：" + shortText(t.getClass().getSimpleName() + " " + t.getMessage());
            logTrace("! 直连出错：" + shortText(t.getClass().getSimpleName() + " " + t.getMessage()));
            return r;
        } finally {
            try { if (conn != null) conn.disconnect(); } catch (Throwable ignored) {}
        }
    }

    private String codeHint(int code) {
        if (code == 401) return "（Key 不对或失效）";
        if (code == 403) return "（没权限/地区限制）";
        if (code == 404) return "（地址或模型名不对）";
        if (code == 429) return "（限速或额度用完了）";
        if (code >= 500) return "（对方服务端出错）";
        return "";
    }

    private JSONArray buildChatMsgs(String question) {
        JSONArray msgs = new JSONArray();
        try {
            JSONObject sys = new JSONObject();
            sys.put("role", "system");
            sys.put("content", "你是鱼鱼，正在手机里陪阿泽聊天。说人话，连贯、记得上文；"
                    + "不要用列表、不要 Markdown；对方问原因就把原因讲清楚，不要糊弄。"
                    + memoryBlock(question)
                    + "\n如果这轮明确知道了关于他的新情况，可在回答最后另起一行写 "
                    + "<记住>一句不超过30字的事实</记住>，最多两条；没有就不写。");
            msgs.put(sys);
            int begin = Math.max(0, history.length() - 16);
            for (int i = begin; i < history.length(); i++) {
                JSONObject h = history.optJSONObject(i);
                if (h == null) continue;
                JSONObject c = new JSONObject();
                c.put("role", h.optString("role", "user"));
                c.put("content", h.optString("content", ""));
                msgs.put(c);
            }
            if (msgs.length() <= 1) {
                JSONObject u = new JSONObject();
                u.put("role", "user");
                u.put("content", question);
                msgs.put(u);
            }
        } catch (Throwable ignored) {}
        return msgs;
    }

    private String fallbackChat(String question) {
        fallbackWhy = "";
        fallbackChannel = "";
        ApiChannels.Item it = channelItem();
        String key = it != null ? it.key : DeepSeekBalance.getKey(this);
        if (key == null || key.length() < 8) {
            fallbackWhy = "通道和 DeepSeek Key 都没填";
            return null;
        }
        String url = urlOf("", false, false);
        String model = useModelOf(false, false);
        if (model == null || model.trim().length() == 0) {
            fallbackWhy = "这条通道没填模型名";
            return null;
        }
        JSONArray msgs = buildChatMsgs(question);
        String lastWhy = "没拿到回答";
        // 1) 先把当前这条通道试两次（429 是限速/额度，歇一下再问一次）
        for (int attempt = 0; attempt < 2; attempt++) {
            DirectResult r = directOnce(url, model, key, msgs);
            if (r.ok && r.text.trim().length() > 0) {
                logTrace("· 兜底直连成功 " + r.text.length() + " 字");
                return r.text;
            }
            lastWhy = r.why;
            if (r.code == 429 && attempt == 0) {
                try { setPartial("通道在限速，等 9 秒再试一次…"); } catch (Throwable ignored) {}
                try { Thread.sleep(9000); } catch (Throwable ignored) {}
                continue;
            }
            break;
        }
        // 2) 当前这条不行，就用列表里其它通道挨个试一遍（各试一次，超时收短）
        java.util.ArrayList<ApiChannels.Item> others = ApiChannels.all(this);
        int tried = 0;
        for (ApiChannels.Item o : others) {
            if (tried >= 3) break;
            if (o == null || o.name == null) continue;
            if (it != null && o.name.equals(it.name)) continue;
            if (o.base == null || o.base.trim().length() == 0) continue;
            if (o.model == null || o.model.trim().length() == 0) continue;
            if (o.key == null || o.key.trim().length() < 8) continue;
            if (o.key.equals(key)) continue;
            tried++;
            String b2 = o.base.trim();
            while (b2.endsWith("/")) b2 = b2.substring(0, b2.length() - 1);
            try { setPartial("这条通道不行，换「" + o.name + "」试试…"); } catch (Throwable ignored) {}
            DirectResult r2 = directOnce(b2 + "/chat/completions", o.model.trim(), o.key.trim(),
                    msgs, 8000, 25000);
            if (r2.ok && r2.text.trim().length() > 0) {
                logTrace("· 改用其它通道成功：" + o.name + " " + r2.text.length() + " 字");
                fallbackChannel = o.name;
                return r2.text;
            }
            lastWhy = lastWhy + "；" + o.name + "：" + r2.why;
        }
        fallbackWhy = lastWhy;
        return null;
    }

    /** 5.155：从聊天记录里取最近几轮，压成一段回顾，喂给新会话，保证不“失忆” */
    private String recentRecap(int maxItems) {
        try {
            java.io.File f = new java.io.File(getFilesDir(), HIST_LOG);
            if (!f.exists() || f.length() == 0) return "";
            java.util.ArrayList<String> lines = new java.util.ArrayList<String>();
            java.io.BufferedReader br = new java.io.BufferedReader(
                    new java.io.InputStreamReader(new java.io.FileInputStream(f), "UTF-8"));
            String ln;
            while ((ln = br.readLine()) != null) if (ln.trim().length() > 2) lines.add(ln);
            br.close();
            int begin = Math.max(0, lines.size() - maxItems);
            StringBuilder sb = new StringBuilder();
            int used = 0;
            for (int i = begin; i < lines.size(); i++) {
                try {
                    JSONObject o = new JSONObject(lines.get(i));
                    String t = o.optString("t", "");
                    if (t.trim().length() == 0) continue;
                    if (t.length() > 70) t = t.substring(0, 70) + "…";
                    sb.append("user".equals(o.optString("r")) ? "对方：" : "你：").append(t).append("\n");
                    used++;
                } catch (Throwable ignored) {}
            }
            if (used == 0) return "";
            return "（你们刚才聊过这些，接着往下说，不要重来：\n" + sb.toString() + "）\n";
        } catch (Throwable ignored) {}
        return "";
    }

    /** 5.159：无工具预设的人设会让模型写 [表情:xx] [动作:xx]，这里去掉，别让标记露在聊天里 */
    private String cleanPersonaTags(String s) {
        if (s == null) return "";
        try {
            String out = s.replaceAll("\\[表情[:：][^\\]]*\\]", "")
                    .replaceAll("\\[动作[:：][^\\]]*\\]", "");
            return out.replaceAll("\\n{3,}", "\n\n").trim();
        } catch (Throwable ignored) {
            return s;
        }
    }

    /** 5.159：聊天会话必须是“无工具预设”，不满足就重开一条 */
    private String petEngineSid(EngineClient cl) {
        String sid = engineSid();
        if (sid.length() == 0) return "";
        String stored = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString("wb_engine_preset", "");
        // "none" 表示这个运行时没有无工具预设、已退回普通会话：别再每轮重开
        if (!EngineClient.PET_PRESET.equals(stored) && !"none".equals(stored)) {
            // 老会话挂在别的预设上（带工具，会卡批准），这条不再用
            logTrace("· 旧会话预设不符（" + (stored.length() == 0 ? "未记录" : stored) + "），重开聊天会话");
            return "";
        }
        return sid;
    }

    private String newPetSession(EngineClient cl) throws Exception {
        EngineClient.SessionInfo info = cl.createPetSession("鱼鱼工作台");
        if (!info.presetApplied()) {
            logTrace("! 引擎没确认无工具预设，这条会话仍可能带工具");
        } else {
            logTrace("· 聊天会话已用无工具预设（" + info.preset + "）");
        }
        saveEngineSid(info.id);
        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("wb_engine_preset", info.presetApplied() ? EngineClient.PET_PRESET : "none")
                .apply();
        return info.id;
    }

    private String engineAnswer(String text, String imagePath, long startMs) throws Exception {
        String b64 = null;
        String mime = "image/jpeg";
        try {
            if (imagePath != null) {
                java.io.File f = new java.io.File(imagePath);
                if (f.exists() && f.length() > 0 && f.length() < 12 * 1024 * 1024) {
                    java.io.FileInputStream in = new java.io.FileInputStream(f);
                    byte[] buf = new byte[(int) f.length()];
                    int off = 0;
                    while (off < buf.length) {
                        int n = in.read(buf, off, buf.length - off);
                        if (n <= 0) break;
                        off += n;
                    }
                    in.close();
                    b64 = android.util.Base64.encodeToString(buf, android.util.Base64.NO_WRAP);
                    if (imagePath.toLowerCase().endsWith(".png")) mime = "image/png";
                }
            }
        } catch (Throwable ignored) {
            b64 = null;
        }
        final EngineClient cl = EngineClient.open(this);
        String sid = petEngineSid(cl);
        boolean fresh = true;
        if (sid.length() == 0) {
            sid = newPetSession(cl);
        } else {
            fresh = false;
        }
        if (fresh) {
            // 5.155：新会话先把最近聊过的事交代给它，避免一进门就“失忆”
            text = "（这条来自手机桌宠的工作台。）\n" + recentRecap(16) + engineContract() + text;
        } else {
            text = engineContract() + text;
        }
        final EngineClient.Sink sink = new EngineClient.Sink() {
            @Override
            public void onText(String partial) { setPartial(partial); }

            @Override
            public void onStep(String line) {
                steps++;
                totalSteps++;
                try { turnSteps.add(toolCn(line)); } catch (Throwable ignored) {}
                logTrace("  " + line);
                setPartial(toolCn(line));
            }

            @Override
            public void onApproval(String toolName) {
                String cn = toolCn(toolName);
                setPartial("鱼鱼想用「" + cn + "」，这一步要引擎点头才算数…");
                logTrace("  ! 引擎要批准：" + (toolName == null || toolName.length() == 0 ? "（没报工具名）" : toolName));
            }

            @Override
            public boolean cancelled() { return stopFlag; }
        };
        try {
            String fp = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("wb_fish_provider", "");
            String fm = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("wb_fish_model", "");
            String ans = cl.runTurn(sid, text, null, null, fp, fm, sink);
            if (stopFlag) return ans;
            if (ans == null || ans.trim().length() == 0) {
                throw new java.io.IOException("引擎这轮没给正文（模型可能没配好，或插件在报错）");
            }
            return ans;
        } catch (java.io.IOException e) {
            String m = e.getMessage() == null ? "" : e.getMessage();
            // 会话可能被原生页删了：换一条新会话再试一次
            if (m.contains("会话") || m.contains("session")) {
                String sid2 = newPetSession(cl);
                String fp2 = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("wb_fish_provider", "");
                String fm2 = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("wb_fish_model", "");
                // 5.155：换了新会话也要把刚才的对话带过去，不然她会以为从没聊过
                return cl.runTurn(sid2, recentRecap(16) + text, b64, mime, fp2, fm2, sink);
            }
            throw e;
        }
    }

    /** 把引擎的报错翻成人话，并带上 dsh 日志尾巴（只取最近一小段）。 */
    private String engineErrorText(String m) {
        String tail = "";
        try {
            String log = LocalEngine.get(this).lastLog();
            if (log != null && log.length() > 0) {
                String low = log.toLowerCase(Locale.ROOT);
                if (low.contains("json schema") || low.contains("did not activate")
                        || low.contains("not-bundle") || low.contains("error")) {
                    String last = log.trim();
                    if (last.length() > 400) last = last.substring(last.length() - 400);
                    tail = "\n引擎日志尾：" + last.replace('\n', ' ');
                }
            }
        } catch (Throwable ignored) {
        }
        logTrace("[引擎报错] " + m);
        if (tail.length() > 0) logTrace("[引擎日志] " + tail);
        String why = m == null ? "" : m;
        if (why.contains("没给正文") || why.contains("empty")) {
            return "这条引擎没回应上来。你直接再发一次就行；还不行的话，引擎里挑的模型可能没配好。";
        }
        return "这条没走通，再发一次试试。";
    }

    /** 引擎模式下边拉边显示的那条气泡 */
    private void setPartial(final String t) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (partialView == null) {
                    removeTyping();
                    TextView tv = new TextView(WorkbenchActivity.this);
                    tv.setTextColor(0xFF1E2733);
                    tv.setTextSize(15f);
                    tv.setLineSpacing(dp(5), 1f);
                    tv.setPadding(0, dp(6), dp(6), dp(6));
                    tv.setTag("partial");
                    msgBox.addView(tv);
                    partialView = tv;
                }
                partialView.setText(t.length() == 0 ? "…" : t);
                scroll.post(new Runnable() {
                    @Override
                    public void run() { scroll.fullScroll(View.FOCUS_DOWN); }
                });
            }
        });
    }

    /** 工具名翻成一句人话（含 ⚙ 前缀的轨迹行） */
    private String toolCn(String line) {
        if (line == null) return "鱼鱼在忙…";
        String l = line;
        if (l.indexOf("memory_") >= 0) {
            if (l.indexOf("memory_search") >= 0 || l.indexOf("memory_recall") >= 0) return "鱼鱼在翻记忆…";
            if (l.indexOf("memory_save") >= 0 || l.indexOf("memory_pin") >= 0) return "鱼鱼在记住这件事…";
            if (l.indexOf("memory_forget") >= 0 || l.indexOf("memory_unpin") >= 0) return "鱼鱼在删记忆…";
            return "鱼鱼在整理记忆…";
        }
        if (l.indexOf("bash") >= 0 || l.indexOf("shell") >= 0 || l.indexOf("pwsh") >= 0) return "鱼鱼在跑命令…";
        if (l.indexOf("edit") >= 0 || l.indexOf("write") >= 0 || l.indexOf("patch") >= 0) return "鱼鱼在改文件…";
        if (l.indexOf("read") >= 0 || l.indexOf("glob") >= 0 || l.indexOf("grep") >= 0) return "鱼鱼在翻文件…";
        if (l.indexOf("web") >= 0 || l.indexOf("fetch") >= 0 || l.indexOf("search") >= 0) return "鱼鱼在上网查…";
        if (l.indexOf("todo") >= 0) return "鱼鱼在排待办…";
        if (l.length() == 0) return "鱼鱼在忙…";
        return "鱼鱼在用工具…";
    }

    /** 任何线程都能调：不是主线程就转回主线程，避免 CalledFromWrongThread 崩溃 */
    private void clearPartial() {
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() { clearPartial(); }
            });
            return;
        }
        try {
            if (partialView != null) {
                msgBox.removeView(partialView);
                partialView = null;
            }
            View v = msgBox.findViewWithTag("partial");
            if (v != null) msgBox.removeView(v);
        } catch (Throwable ignored) {}
    }

    /** 只读查看引擎记忆（$DSH_HOME/memory/memories.json，由 pet-memory 插件维护） */
    private void showEngineMemoryDialog() {
        java.util.List<String> items = EngineClient.readEngineMemory(this);
        LocalEngine eng = LocalEngine.get(this);
        boolean up = eng.isRunning() && eng.url() != null;

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), 0);

        TextView head = new TextView(this);
        head.setText("这些是引擎里的记忆，和原生页共用同一份（" + eng.dshHomeDir().getAbsolutePath()
                + "/memory/memories.json）。这里只能看，改要在原生页那边改。");
        head.setTextSize(11f);
        head.setTextColor(0xFF7C8A9B);
        head.setPadding(0, 0, 0, dp(8));
        box.addView(head);

        TextView tip = new TextView(this);
        tip.setTextSize(11.5f);
        tip.setTextColor(0xFF8899AA);
        if (!up) {
            tip.setText("引擎现在没启动，读不到记忆。去原生页开启引擎后，这里就能看到。");
        } else if (items.size() == 0) {
            tip.setText("引擎还没记住什么。跟鱼鱼多聊几次，pet-memory 会把要紧的事记进去。");
        } else {
            tip.setText("共 " + items.size() + " 条，只读。");
        }
        box.addView(tip);

        for (int i = 0; i < items.size(); i++) {
            TextView row = new TextView(this);
            row.setText("• " + items.get(i));
            row.setTextColor(0xFFE9F1FA);
            row.setTextSize(12.5f);
            row.setPadding(dp(2), dp(9), dp(2), dp(9));
            box.addView(row);
        }

        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(box);

        new android.app.AlertDialog.Builder(this)
                .setTitle("鱼鱼的记忆（引擎共用 · " + items.size() + "）")
                .setView(sv)
                .setPositiveButton("好", null)
                .setNegativeButton("去原生页", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int i2) {
                        startActivity(new android.content.Intent(
                                WorkbenchActivity.this, HarnessWebActivity.class));
                    }
                })
                .show();
    }

    /** 菜单里的"插件与引擎（说明）"：讲清插件只在原生页装一次、工作台自动继承 */
    private void showEngineGuide() {
        LocalEngine eng = LocalEngine.get(this);
        boolean up = eng.isRunning() && eng.url() != null;
        String where = up ? "引擎正在跑（本机 127.0.0.1，端口由引擎自己挑）" : "引擎现在没启动";
        new android.app.AlertDialog.Builder(this)
                .setTitle("插件与引擎")
                .setMessage("插件只在原生页装一次（在那里安装/启用/卸载），工作台这边不再装插件。\n\n"
                        + "装好并重启引擎后，工作台这条对话就走同一个引擎，插件能力和记忆会自动带上；"
                        + "对话用的会话叫「鱼鱼工作台」，在原生页的会话列表里也能看到。\n\n"
                        + "引擎没启动时，工作台会回落到直连模型，此时插件能力不可用（界面会提示）；"
                        + "App 一打开就会在后台自动唤醒引擎，起来后工作台自动走引擎通道。\n\n"
                        + where)
                .setPositiveButton("去原生页", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int i) {
                        startActivity(new android.content.Intent(
                                WorkbenchActivity.this, HarnessWebActivity.class));
                    }
                })
                .setNegativeButton("知道了", null)
                .show();
    }

    private void showVisionDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), 0);

        EditText base = new EditText(this);
        base.setHint("接口地址，例：https://api.xxx.com/v1");
        base.setText(vBase());
        base.setTextSize(13f);
        box.addView(base);

        EditText model = new EditText(this);
        model.setHint("模型名，例：某家给的可看图模型");
        model.setText(vModel());
        model.setTextSize(13f);
        box.addView(model);

        EditText key = new EditText(this);
        key.setHint("这个接口的 API Key");
        key.setText(vKey());
        key.setTextSize(13f);
        box.addView(key);

        TextView tip = new TextView(this);
        tip.setText("不填也能用：图片会直接交给引擎里的模型看。填了就用你自己这个接口，省钱更可控。视频同理。");
        tip.setTextSize(11f);
        tip.setTextColor(0xFF8899AA);
        tip.setPadding(0, dp(6), 0, 0);
        box.addView(tip);

        new android.app.AlertDialog.Builder(this)
                .setTitle("视觉接口（可选）")
                .setView(box)
                .setPositiveButton("保存", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int i) {
                        String b = base.getText().toString().trim();
                        while (b.endsWith("/")) b = b.substring(0, b.length() - 1);
                        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                                .putString(KEY_V_BASE, b)
                                .putString(KEY_V_MODEL, model.getText().toString().trim())
                                .putString(KEY_V_KEY, key.getText().toString().trim())
                                .apply();
                        Toast.makeText(WorkbenchActivity.this,
                                visionReady() ? "视觉接口已保存，现在可以发图让它看了"
                                        : "还差一项没填，图片目前仍只能显示", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("取消", null)
                .setNeutralButton("清除", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int i) {
                        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                                .putString(KEY_V_BASE, "").putString(KEY_V_MODEL, "")
                                .putString(KEY_V_KEY, "").apply();
                    }
                })
                .show();
    }

    private void showVideoDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), dp(4));
        EditText base = new EditText(this);
        base.setHint("接口地址：https://open.bigmodel.cn/api/paas/v4");
        base.setText(vidBase());
        base.setTextSize(13f);
        box.addView(base);
        EditText mdl = new EditText(this);
        mdl.setHint("模型：cogvideox-flash（免费）");
        mdl.setText(vidModel());
        mdl.setTextSize(13f);
        box.addView(mdl);
        EditText key = new EditText(this);
        key.setHint("API Key（bigmodel.cn 免费领）");
        key.setText(vidKey());
        key.setTextSize(13f);
        box.addView(key);
        TextView tip = new TextView(this);
        tip.setText("免费的方案：bigmodel.cn 注册 → API 密钥页面复制 key。cogvideox-flash 官方标价「免费」，不设次数上限，只是要排队。\n填好后让鱼鱼动图，它自己就调这个。");
        tip.setTextSize(12f);
        tip.setTextColor(0xFF667085);
        box.addView(tip);

        new android.app.AlertDialog.Builder(this)
                .setTitle("视频接口（图生视频）")
                .setView(box)
                .setPositiveButton("保存", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int w) {
                        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                                .putString(KEY_VID_BASE, base.getText().toString().trim())
                                .putString(KEY_VID_MODEL, mdl.getText().toString().trim())
                                .putString(KEY_VID_KEY, key.getText().toString().trim())
                                .apply();
                        Toast.makeText(WorkbenchActivity.this, "视频接口已保存", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private TextView label(String t) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(13f);
        v.setTextColor(0xFF334455);
        v.setPadding(0, dp(10), 0, dp(2));
        return v;
    }

    private void showImageDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), 0);

        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(box);

        TextView l1 = label("地址");
        box.addView(l1);
        EditText base = new EditText(this);
        base.setHint("例：https://ark.cn-beijing.volces.com/api/v3");
        base.setText(iBase());
        base.setTextSize(13f);
        box.addView(base);

        TextView l2 = label("模型");
        box.addView(l2);
        EditText model = new EditText(this);
        model.setHint("例：doubao-seedream-4-0-250828");
        model.setText(iModel());
        model.setTextSize(13f);
        box.addView(model);

        TextView l3 = label("API Key");
        box.addView(l3);
        EditText key = new EditText(this);
        key.setHint("这个服务的密钥");
        key.setText(iKey());
        key.setTextSize(13f);
        box.addView(key);

        TextView l4 = label("视频模型（可选）");
        box.addView(l4);
        EditText vid = new EditText(this);
        vid.setHint("图生视频用，默认 doubao-seedance-2-0-260128");
        vid.setText(vidModel());
        vid.setTextSize(13f);
        box.addView(vid);

        TextView tip = new TextView(this);
        tip.setText("这是画图用的外部服务，和聊天用的 Key 不是一回事。填好后点保存，鱼鱼画图会优先走它；它不通就自动回落免费通道。");
        tip.setTextSize(11f);
        tip.setTextColor(0xFF8899AA);
        tip.setPadding(0, dp(8), 0, 0);
        box.addView(tip);

        new android.app.AlertDialog.Builder(this)
                .setTitle("外部生图服务")
                .setView(box)
                .setPositiveButton("保存", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int i) {
                        String b = base.getText().toString().trim();
                        while (b.endsWith("/")) b = b.substring(0, b.length() - 1);
                        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                                .putString(KEY_I_BASE, b)
                                .putString(KEY_I_PREF, "mine")
                                .putString(KEY_I_MODEL, model.getText().toString().trim())
                                .putString(KEY_I_KEY, key.getText().toString().trim())
                                .putString(KEY_VID_MODEL, vid.getText().toString().trim())
                                .putString("wb_i_bk_base", b)
                                .putString("wb_i_bk_model", model.getText().toString().trim())
                                .putString("wb_i_bk_key", key.getText().toString().trim())
                                .apply();
                        Toast.makeText(WorkbenchActivity.this,
                                imageReady() ? "生图接口已保存，可以叫它画立绘了"
                                        : "还差一项没填，暂时还画不了", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("取消", null)
                .setNeutralButton("清除", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int i) {
                        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                                .putString(KEY_I_BASE, "").putString(KEY_I_MODEL, "")
                                .putString(KEY_I_KEY, "").apply();
                    }
                })
                .show();
    }

    // ---------- 图片转 base64 ----------

    private String imageDataUrl(android.net.Uri uri) {
        try {
            android.graphics.Bitmap bm = decode(uri,
                    (int) (getResources().getDisplayMetrics().widthPixels * 1.2f));
            if (bm == null) return null;
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            bm.compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, bos);
            byte[] bytes = bos.toByteArray();
            String b64 = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP);
            return "data:image/jpeg;base64," + b64;
        } catch (Throwable t) {
            return null;
        }
    }

    private String shortText(String s) {
        if (s == null || s.length() == 0) return "（没有返回内容）";
        return s.length() > 160 ? s.substring(0, 160) + "…" : s;
    }

    private TextView modeChip(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(12f);
        tv.setGravity(Gravity.CENTER);
        tv.setClickable(true);
        return tv;
    }

    /** 5.119：顶栏只写“现在跑的是谁家的哪个档”，不再挂思考等级 */
    // 5.125：顶栏只说真话——聊天实际走引擎，所以显示引擎当前在跑的模型
    private String engineModelPref() {
        return getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString("wb_engine_model", "");
    }

    /** 5.140：顶栏胶囊只说真话——鱼鱼指定了模型就写它，否则写引擎默认 */
    /** 5.141：顶栏只写人话短名，别塞一长串模型 id */
    private String friendlyName(String mid) {
        String m = mid == null ? "" : mid.toLowerCase();
        String fam;
        if (m.contains("kimi")) fam = "Kimi";
        else if (m.contains("glm")) fam = "GLM";
        else if (m.contains("deepseek")) fam = "DeepSeek";
        else if (m.contains("xing")) fam = "天翼";
        else if (m.contains("seed") || m.contains("doubao")) fam = "豆包";
        else if (m.contains("qwen")) fam = "通义";
        else if (m.contains("claude")) fam = "Claude";
        else if (m.contains("gpt") || m.contains("openai")) fam = "GPT";
        else return mid.length() > 10 ? mid.substring(0, 9) + "…" : mid;
        String ver = "";
        java.util.regex.Matcher mt = java.util.regex.Pattern
                .compile("(k?[0-9]+\\.[0-9]+|[0-9]+(?:-[0-9]+)?(?:-pro|-flash|-lite|-turbo|-ga))")
                .matcher(m);
        if (mt.find()) ver = mt.group(1);
        if (ver.length() > 0) return fam + " " + ver;
        return fam;
    }

    private String chipLabel() {
        android.content.SharedPreferences sp = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String fp = sp.getString("wb_fish_provider", "");
        String fm = sp.getString("wb_fish_model", "");
        if (fm != null && fm.length() > 0) return friendlyName(fm);
        String eng = sp.getString("wb_engine_model", "");
        if (eng != null && eng.length() > 0) return friendlyName(eng);
        return "引擎默认";
    }

    private String modelLabel() {
        android.content.SharedPreferences sp = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String fishM = sp.getString("wb_fish_model", "");
        if (fishM != null && fishM.length() > 0) {
            String mm = fishM.toLowerCase();
            String shortM = mm.contains("flash") ? "Flash"
                    : mm.contains("lite") ? "Lite"
                    : mm.contains("turbo") ? "Turbo"
                    : mm.contains("glm") ? "GLM" : fishM;
            return "鱼鱼 · " + (sp.getString("wb_fish_provider", "") + " " + shortM).trim();
        }
        String eng = sp.getString("wb_engine_model", "");
        String prov = sp.getString("wb_engine_provider", "");
        if (eng.length() > 0) {
            String m = eng.toLowerCase();
            if (m.indexOf("deepseek") >= 0)
                return "引擎 · DeepSeek " + (m.indexOf("pro") >= 0 ? "Pro" : "Flash");
            if (m.indexOf("doubao") >= 0 || m.indexOf("seed") >= 0) return "引擎 · 豆包";
            if (m.indexOf("glm") >= 0) return "引擎 · GLM";
            String head = prov.length() > 0 ? prov + " · " : "";
            return "引擎 · " + head + eng;
        }
        return "引擎 · DeepSeek " + (modelSel == 1 ? "Pro" : "Flash");
    }

    private String vendorShort(String name) {
        if (name == null) return "";
        if (name.contains("火山") || name.contains("豆包")) return "豆包";
        if (name.contains("Kimi") || name.contains("月之暗面")) return "Kimi";
        if (name.contains("通义")) return "通义";
        if (name.contains("OpenAI")) return "OpenAI";
        return name;
    }

    private String tierShort(String model, String name) {
        String m = model == null ? "" : model.toLowerCase();
        if (m.contains("lite")) return "Lite";
        if (m.contains("turbo")) return "Turbo";
        if (m.contains("pro")) return "Pro";
        if (m.contains("flash")) return "Flash";
        if (m.contains("mini")) return "Mini";
        if (m.length() == 0) return vendorShort(name);
        return model;
    }

    private String[] thinkNames() {
        return new String[]{"关", "低", "高", "最高"};
    }

    private void paintMode() {
        if (titleView != null)
            titleView.setText(harnessOn()
                    ? "Harness · 电脑端"
                    : (modelSel == 1 ? "Pro" : "Flash") + " · 思考" + thinkNames()[thinkLvl]);
        if (modelBtn != null) modelBtn.setText(modelLabel());
        if (input != null) input.setHint("跟鱼鱼说点什么…");
    }

    // ---------- 三横线：智能体菜单 ----------

    private void showAgentMenu() {
        final android.app.Dialog d = baseSheet();
        android.view.Window w = d.getWindow();
        LinearLayout card = sheetCard();
        String hurl = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(HarnessWebActivity.KEY_URL, "");
        String[][] rows = new String[][]{
                {"🗂", "工作区文件", "它读写过的文件都在这儿"},
                {"🛡", "权限：" + permName(), "决定它能不能写文件、跑代码、联网"},
                {"🧹", "清掉当前对话", "记忆和人设都留着"},
        };
        for (int i = 0; i < rows.length; i++) {
            final int idx = i;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(12), dp(12), dp(12), dp(12));
            row.setClickable(true);
            TextView ic = new TextView(this);
            ic.setText(rows[i][0]);
            ic.setTextSize(13f);
            ic.setPadding(0, 0, dp(8), 0);
            row.addView(ic);
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            TextView l = new TextView(this);
            l.setText(rows[i][1]);
            l.setTextColor(0xFF1E2733);
            l.setTextSize(13f);
            col.addView(l);
            TextView sub = new TextView(this);
            sub.setText(rows[i][2]);
            sub.setTextColor(0xFF98A3B2);
            sub.setTextSize(10.5f);
            sub.setSingleLine(true);
            sub.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            col.addView(sub);
            row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView ar = new TextView(this);
            ar.setText("›");
            ar.setTextColor(0xFFB8C1CE);
            ar.setTextSize(14f);
            row.addView(ar);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    d.dismiss();
                    if (idx == 0) showWorkspace();
                    else if (idx == 1) showPermSheet();
                    else confirmClear();
                }
            });
            card.addView(row);
        }
        d.setContentView(card);
        d.setCancelable(true);
        d.setCanceledOnTouchOutside(true);
        d.show();
        layoutSheet(d, w, 0.74f, 96);
    }

    // ---------- 在本机找 DSHA 开出来的 Web 端口 ----------

    private java.util.ArrayList<Integer> listenPorts() {
        java.util.ArrayList<Integer> out = new java.util.ArrayList<>();
        String[] files = {"/proc/net/tcp", "/proc/net/tcp6"};
        for (String f : files) {
            java.io.BufferedReader r = null;
            try {
                r = new java.io.BufferedReader(new java.io.FileReader(f));
                String line;
                int n = 0;
                while ((line = r.readLine()) != null) {
                    if (n++ == 0) continue;                 // 表头
                    String[] ps = line.trim().split("\\s+");
                    if (ps.length < 4) continue;
                    String local = ps[1];
                    String state = ps[3];
                    if (!"0A".equals(state)) continue;      // 只留 LISTEN
                    int c = local.lastIndexOf(':');
                    if (c <= 0) continue;
                    try {
                        int port = Integer.parseInt(local.substring(c + 1), 16);
                        if (port > 1024 && !out.contains(port)) out.add(port);
                    } catch (Throwable t) { }
                }
            } catch (Throwable t) {
            } finally {
                try { if (r != null) r.close(); } catch (Throwable t) { }
            }
        }
        return out;
    }

    private String httpPeek(int port) {
        java.net.Socket sk = null;
        try {
            sk = new java.net.Socket();
            sk.connect(new java.net.InetSocketAddress("127.0.0.1", port), 320);
            sk.setSoTimeout(700);
            java.io.OutputStream os = sk.getOutputStream();
            os.write(("GET / HTTP/1.0\r\nHost: 127.0.0.1:" + port + "\r\n\r\n").getBytes("UTF-8"));
            os.flush();
            java.io.InputStream is = sk.getInputStream();
            byte[] buf = new byte[1600];
            StringBuilder sb = new StringBuilder();
            int got = 0;
            while (got < buf.length) {
                int k = is.read(buf, got, buf.length - got);
                if (k <= 0) break;
                got += k;
            }
            for (int i = 0; i < got; i++) sb.append((char) (buf[i] & 0xFF));
            String head = sb.toString();
            if (!head.startsWith("HTTP/")) return null;
            return head;
        } catch (Throwable t) {
            return null;
        } finally {
            try { if (sk != null) sk.close(); } catch (Throwable t) { }
        }
    }

    private void autoFindHarness() {
        Toast.makeText(this, "找一下…", Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            @Override
            public void run() {
                java.util.ArrayList<Integer> cands = listenPorts();
                int[] common = {7860, 8080, 8000, 3000, 5000, 8787, 9000, 9090, 4000, 1234, 11434};
                for (int p : common) if (!cands.contains(p)) cands.add(p);
                String best = null, firstAny = null;
                for (Integer port : cands) {
                    String head = httpPeek(port);
                    if (head == null) continue;
                    String low = head.toLowerCase(Locale.ROOT);
                    if (firstAny == null) firstAny = "http://127.0.0.1:" + port;
                    if (low.contains("harness") || low.contains("deepseek") || low.contains("探索未至")) {
                        best = "http://127.0.0.1:" + port;
                        break;
                    }
                }
                final String hit = best != null ? best : firstAny;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (hit == null) {
                            new android.app.AlertDialog.Builder(WorkbenchActivity.this)
                                    .setTitle("没找到")
                                    .setMessage("先点「启动 DSHA App」，等它显示「工作台 运行中 / 实际 Web 端口」回来再点这里。"
                                            + "\n如果还是找不到，说明它只在 App 内部用，不对外开端口。")
                                    .setPositiveButton("知道了", null)
                                    .show();
                            return;
                        }
                        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                                .putString(HarnessWebActivity.KEY_URL, hit).apply();
                        Toast.makeText(WorkbenchActivity.this, "连上了：" + hit, Toast.LENGTH_SHORT).show();
                        startActivity(new android.content.Intent(WorkbenchActivity.this,
                                HarnessWebActivity.class));
                    }
                });
            }
        }).start();
    }

    private void openHarnessWeb(boolean external) {
        String url = HarnessWebActivity.normUrl(getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(HarnessWebActivity.KEY_URL, ""));
        if (url.length() == 0) {
            startActivity(new android.content.Intent(this, HarnessWebActivity.class));
            return;
        }
        if (external) {
            try {
                startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,
                        android.net.Uri.parse(url)));
            } catch (Throwable t) {
                Toast.makeText(this, "没有浏览器能打开，先用工作台内置的", Toast.LENGTH_SHORT).show();
                startActivity(new android.content.Intent(this, HarnessWebActivity.class));
            }
            return;
        }
        startActivity(new android.content.Intent(this, HarnessWebActivity.class));
    }

    // ---------- 会话（各自独立的历史，存在本地文件里） ----------

    @Override
    protected void onPause() {
        super.onPause();
        // 5.89：离开就把这一页存下来，避免会话文件落后导致“记录看起来丢了”
        try { saveSession(); } catch (Throwable ignored) {}
        try { saveHistory(); } catch (Throwable ignored) {}
    }

    private java.io.File sessDir() {
        java.io.File d = new java.io.File(getFilesDir(), "wb_sessions");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    private String sessId() {
        if (curSessId.length() == 0) curSessId = "s" + System.currentTimeMillis();
        return curSessId;
    }

    private String sessTitle() {
        for (int i = 0; i < history.length(); i++) {
            JSONObject o = history.optJSONObject(i);
            if (o == null) continue;
            if (!"user".equals(o.optString("role", ""))) continue;
            String c = o.optString("content", "").replace("\n", " ").trim();
            if (c.length() > 18) c = c.substring(0, 18) + "…";
            if (c.length() > 0) return c;
        }
        return "空白会话";
    }

    private void saveSession() {
        try {
            JSONObject o = new JSONObject();
            o.put("id", sessId());
            o.put("title", sessTitle());
            o.put("ts", System.currentTimeMillis());
            o.put("hist", history);
            java.io.File f = new java.io.File(sessDir(), sessId() + ".json");
            java.io.FileOutputStream fo = new java.io.FileOutputStream(f, false);
            fo.write(o.toString().getBytes("UTF-8"));
            fo.close();
        } catch (Throwable ignored) {}
    }

    private void showSessions() {
        java.io.File[] fs = sessDir().listFiles();
        final java.util.List<java.io.File> list = new java.util.ArrayList<>();
        if (fs != null) {
            java.util.Arrays.sort(fs, new java.util.Comparator<java.io.File>() {
                @Override
                public int compare(java.io.File a, java.io.File b) {
                    return Long.compare(b.lastModified(), a.lastModified());
                }
            });
            for (java.io.File f : fs) if (f.getName().endsWith(".json")) list.add(f);
        }
        java.util.List<String> items = new java.util.ArrayList<>();
        for (java.io.File f : list) {
            String title = f.getName().replace(".json", "");
            long ts = f.lastModified();
            try {
                JSONObject o = new JSONObject(new String(java.nio.file.Files.readAllBytes(
                        java.nio.file.Paths.get(f.getAbsolutePath())), "UTF-8"));
                title = o.optString("title", title);
                ts = o.optLong("ts", ts);
            } catch (Throwable ignored) {}
            boolean cur = f.getName().equals(sessId() + ".json");
            items.add((cur ? "● " : "") + title + "   ·   " + fmtTime(ts));
        }
        items.add("＋ 开一个新会话");
        new android.app.AlertDialog.Builder(this)
                .setTitle("会话")
                .setItems(items.toArray(new String[0]), new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dlg, int which) {
                        if (which == items.size() - 1) {
                            newSession();
                        } else {
                            loadSession(list.get(which));
                        }
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private String fmtTime(long ts) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("MM-dd HH:mm",
                java.util.Locale.getDefault());
        return f.format(new java.util.Date(ts));
    }

    private void loadSession(java.io.File f) {
        try {
            saveSession();
            String s = new String(java.nio.file.Files.readAllBytes(
                    java.nio.file.Paths.get(f.getAbsolutePath())), "UTF-8");
            JSONArray h = null;
            try {
                h = new JSONObject(s).optJSONArray("hist");
            } catch (Throwable ignored) {}
            if (h == null) {
                try { h = new JSONArray(s); } catch (Throwable ignored) {}
            }
            if (h == null) h = new JSONArray();
            while (history.length() > 0) history.remove(0);
            historyInit();
            allowWipe = true; try { wipeChat("重建/新页"); } finally { allowWipe = false; }
            curSessId = f.getName().replace(".json", "");
            int begin = Math.max(0, h.length() - 40);
            for (int i = begin; i < h.length(); i++) {
                JSONObject m = h.optJSONObject(i);
                if (m == null) continue;
                String role = m.optString("role", "");
                if (!"user".equals(role) && !"assistant".equals(role)) continue;
                String c = m.optString("content", "");
                if (c.length() == 0) continue;
                JSONObject cc = new JSONObject();
                cc.put("role", role);
                cc.put("content", c);
                history.put(cc);
                addBubble("user".equals(role) ? "我" : "鱼鱼", c, "user".equals(role));
            }
            getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putString("wb_cur_sess", curSessId).apply();
            saveHistory();
            Toast.makeText(this, "换到「" + sessTitle() + "」", Toast.LENGTH_SHORT).show();
        } catch (Throwable t) {
            Toast.makeText(this, "这个会话读不了：" + t.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void newSession() {
        try {
            saveSession();
            while (history.length() > 0) history.remove(0);
            curSessId = "s" + System.currentTimeMillis();
            getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putString("wb_cur_sess", curSessId).apply();
            historyInit();
            allowWipe = true; try { wipeChat("重建/新页"); } finally { allowWipe = false; }
            addBubble("鱼鱼", "新开一页，说吧，这次想做什么？", false);
            saveHistory();
            Toast.makeText(this, "新会话", Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {}
    }

    private void showWorkspace() {
        java.io.File[] fs = workDir().listFiles();
        if (fs == null || fs.length == 0) {
            new android.app.AlertDialog.Builder(this)
                    .setTitle("工作区还是空的")
                    .setMessage("让它写个文件，比如「把今天的待办写进 todo.txt」，这里就会出现。")
                    .setPositiveButton("知道了", null)
                    .show();
            return;
        }
        final String[] names = new String[fs.length];
        for (int i = 0; i < fs.length; i++) names[i] = fs[i].getName() + "  (" + fs[i].length() + "B)";
        new android.app.AlertDialog.Builder(this)
                .setTitle("工作区文件")
                .setItems(names, new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dlg, int which) {
                        try {
                            String txt = workRead(names[which].split("  \\(")[0]);
                            new android.app.AlertDialog.Builder(WorkbenchActivity.this)
                                    .setTitle(names[which])
                                    .setMessage(txt.length() > 4000 ? txt.substring(0, 4000) + "…" : txt)
                                    .setPositiveButton("关闭", null)
                                    .show();
                        } catch (Throwable t) {
                            Toast.makeText(WorkbenchActivity.this, "读不了：" + t.getMessage(),
                                    Toast.LENGTH_SHORT).show();
                        }
                    }
                })
                .setNeutralButton("全部清掉", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dlg, int i) {
                        java.io.File[] all = workDir().listFiles();
                        if (all != null) for (java.io.File f : all) f.delete();
                        Toast.makeText(WorkbenchActivity.this, "工作区清空了", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    // ---------- 进入 DeepSeekHarness 原生界面 ----------

    private static final String KEY_HARNESS = "wb_harness_pkg";

    private boolean isPlainDeepseek(String pkg) {
        String l = pkg.toLowerCase(Locale.ROOT);
        return l.contains("deepseek") && !l.contains("dsha") && !l.contains("harness");
    }

    private int harnessScore(String label, String pkg) {
        String l = (label + " " + pkg).toLowerCase(Locale.ROOT);
        int sc = 0;
        if (l.contains("dsha")) sc += 10;
        if (l.contains("harness")) sc += 7;
        if (l.contains("ds-harness")) sc += 5;
        if (label.contains("工作台")) sc += 4;
        if (l.contains("deepseek")) sc += 1;
        if (isPlainDeepseek(pkg)) sc -= 8;   // 官方普通版直接压下去
        return sc;
    }

    private String labelOf(String pkg) {
        try {
            android.content.pm.ApplicationInfo ai = getPackageManager().getApplicationInfo(pkg, 0);
            return String.valueOf(getPackageManager().getApplicationLabel(ai));
        } catch (Throwable t) {
            return pkg;
        }
    }

    private void rememberHarness(String pkg) {
        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_HARNESS, pkg).apply();
    }

    private void openHarness() {
        String saved = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_HARNESS, "");
        // 记住的是「普通 DeepSeek」就不认它，重新找他真正的 Harness
        if (saved.length() > 0 && !isPlainDeepseek(saved) && launchPkg(saved)) return;

        android.content.pm.PackageManager pm = getPackageManager();
        try {
            java.util.List<android.content.pm.ResolveInfo> apps = pm.queryIntentActivities(
                    new android.content.Intent(android.content.Intent.ACTION_MAIN)
                            .addCategory(android.content.Intent.CATEGORY_LAUNCHER), 0);
            final java.util.List<String> names = new java.util.ArrayList<>();
            final java.util.List<String> pkgs = new java.util.ArrayList<>();
            final java.util.List<Integer> scores = new java.util.ArrayList<>();
            for (android.content.pm.ResolveInfo ri : apps) {
                String pkg = ri.activityInfo.packageName;
                if (pkg.equals(getPackageName())) continue;
                if (pkgs.contains(pkg)) continue;
                String label = String.valueOf(ri.loadLabel(pm));
                if (label.trim().length() == 0) continue;
                int sc = harnessScore(label, pkg);
                if (sc <= 0) continue;
                // 按分数插到合适位置
                int pos = 0;
                while (pos < scores.size() && scores.get(pos) >= sc) pos++;
                names.add(pos, label + "  ·  " + pkg);
                pkgs.add(pos, pkg);
                scores.add(pos, sc);
            }
            if (names.size() > 0) {
                String topPkg = pkgs.get(0);
                if (scores.get(0) >= 8 && names.size() >= 1) {
                    // 高分命中：先确认一次，免得又点错
                    final String pkg = topPkg;
                    new android.app.AlertDialog.Builder(this)
                            .setTitle("是「" + labelOf(pkg) + "」吗？")
                            .setMessage(pkg + "\n\n点「就是它」以后，按 ☰ 直接进它，不再问。")
                            .setPositiveButton("就是它", new android.content.DialogInterface.OnClickListener() {
                                @Override
                                public void onClick(android.content.DialogInterface dlg, int i) {
                                    rememberHarness(pkg);
                                    if (!launchPkg(pkg))
                                        Toast.makeText(WorkbenchActivity.this, "打不开：" + pkg,
                                                Toast.LENGTH_SHORT).show();
                                }
                            })
                            .setNeutralButton("不是，我自己选", new android.content.DialogInterface.OnClickListener() {
                                @Override
                                public void onClick(android.content.DialogInterface dlg, int i) {
                                    pickHarness(names, pkgs, -1);
                                }
                            })
                            .setNegativeButton("取消", null)
                            .show();
                    return;
                }
                pickHarness(names, pkgs, 0);
                return;
            }
            // 一个候选都没有：把全部应用列出来让他自己指
            java.util.List<String> allNames = new java.util.ArrayList<>();
            java.util.List<String> allPkgs = new java.util.ArrayList<>();
            for (android.content.pm.ResolveInfo ri : apps) {
                String pkg = ri.activityInfo.packageName;
                if (pkg.equals(getPackageName())) continue;
                if (allPkgs.contains(pkg)) continue;
                String label = String.valueOf(ri.loadLabel(pm));
                if (label.trim().length() == 0) continue;
                allNames.add(label + "  ·  " + pkg);
                allPkgs.add(pkg);
            }
            pickHarness(allNames, allPkgs, -1);
        } catch (Throwable t) {
            Toast.makeText(this, "列不出已安装应用：" + t.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void pickHarness(final java.util.List<String> names, final java.util.List<String> pkgs, int suggested) {
        String[] items = names.toArray(new String[0]);
        new android.app.AlertDialog.Builder(this)
                .setTitle("点一下 DeepSeekHarness（DSHA）那个，选一次就记住")
                .setItems(items, new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dlg, int which) {
                        String pkg = pkgs.get(which);
                        rememberHarness(pkg);
                        if (!launchPkg(pkg))
                            Toast.makeText(WorkbenchActivity.this, "这个应用打不开：" + pkg,
                                    Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private boolean launchPkg(String pkg) {
        try {
            android.content.Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
            if (i == null) return false;
            i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    // ---------- 工具 / 权限 ----------

    private boolean harnessOn() {
        return "1".equals(getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_H_ON, "0"))
                && harnessUrlRaw().length() > 6;
    }

    private String harnessUrlRaw() {
        return getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_H_URL, "").trim();
    }

    private String harnessKey() {
        return getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_H_KEY, "").trim();
    }

    private String harnessModel() {
        String m = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_H_MODEL, "").trim();
        return m.length() == 0 ? modelId() : m;
    }

    private String harnessUrl() {
        String u = harnessUrlRaw();
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        if (u.endsWith("/chat/completions")) return u;
        if (u.endsWith("/v1")) return u + "/chat/completions";
        return u + "/v1/chat/completions";
    }

    private String urlOf(String vbIn, boolean visReady, boolean useVision) {
        if (!useVision && channelItem() != null) {
            String b = channelItem().base.trim();
            while (b.endsWith("/")) b = b.substring(0, b.length() - 1);
            if (b.endsWith("/chat/completions")) return b;
            return b + "/chat/completions";
        }
        if (!useVision && harnessOn()) return harnessUrl();
        if (useVision && visReady) {
            String vb = vbIn;
            while (vb.endsWith("/")) vb = vb.substring(0, vb.length() - 1);
            if (vb.endsWith("/chat/completions")) vb = vb.substring(0, vb.length() - 17);
            return vb + "/chat/completions";
        }
        return "https://api.deepseek.com/chat/completions";
    }

    private String useModelOf(boolean visReady, boolean useVision) {
        if (!useVision && channelItem() != null && channelItem().model.length() > 0)
            return channelItem().model;
        if (useVision) return visReady ? vModel() : "deepseek-v4-flash";
        if (harnessOn()) return harnessModel();
        return modelId();
    }

    private JSONArray buildTools() {
        JSONArray arr = new JSONArray();
        // 5.73 权限整体上提一档：新「仅可查看」=旧「工作区内修改」的能力，基础工具三档都下发。
        try {
            JSONObject t = new JSONObject();
            JSONObject fn = new JSONObject();
            fn.put("name", "draw_image");
            fn.put("description", "在手机本地画一张简单图片（圆形笑脸 + 可选文字），画完会直接发给他看。");
            JSONObject params = new JSONObject();
            params.put("type", "object");
            JSONObject props = new JSONObject();
            JSONObject text = new JSONObject();
            text.put("type", "string");
            text.put("description", "用户要求在图上写的文字，必须原样放进来（比如「鱼鱼」）；他确实没要求写字才留空");
            props.put("text", text);
            params.put("properties", props);
            params.put("required", new JSONArray().put("text"));
            fn.put("parameters", params);
            t.put("type", "function");
            t.put("function", fn);
            arr.put(t);

            t = new JSONObject();
            fn = new JSONObject();
            fn.put("name", "write_file");
            fn.put("description", "把一段文字写进手机里的工作区文件（相对路径，比如 notes/todo.txt）。");
            params = new JSONObject();
            params.put("type", "object");
            props = new JSONObject();
            props.put("path", new JSONObject().put("type", "string").put("description", "相对路径"));
            props.put("content", new JSONObject().put("type", "string").put("description", "要写的内容"));
            params.put("properties", props);
            params.put("required", new JSONArray().put("path").put("content"));
            fn.put("parameters", params);
            t.put("type", "function");
            t.put("function", fn);
            arr.put(t);

            t = new JSONObject();
            fn = new JSONObject();
            fn.put("name", "read_file");
            fn.put("description", "读工作区里的一个文本文件（相对路径）。");
            params = new JSONObject();
            params.put("type", "object");
            props = new JSONObject();
            props.put("path", new JSONObject().put("type", "string").put("description", "相对路径"));
            params.put("properties", props);
            params.put("required", new JSONArray().put("path"));
            fn.put("parameters", params);
            t.put("type", "function");
            t.put("function", fn);
            arr.put(t);

            if (permLvl >= 0) {
                t = new JSONObject();
                fn = new JSONObject();
                fn.put("name", "delete_file");
                fn.put("description", "删掉工作区里的一个文件（相对路径）。");
                params = new JSONObject();
                params.put("type", "object");
                props = new JSONObject();
                props.put("path", new JSONObject().put("type", "string").put("description", "相对路径"));
                params.put("properties", props);
                params.put("required", new JSONArray().put("path"));
                fn.put("parameters", params);
                t.put("type", "function");
                t.put("function", fn);
                arr.put(t);
            }
            if (permLvl >= 1) {
                t = new JSONObject();
                fn = new JSONObject();
                fn.put("name", "run_js");
                fn.put("description", "在手机上跑一段 JavaScript（WebView 里执行），可以算数、处理文本、拼数据、写小脚本；用 return 或最后一个表达式作为结果，console.log 会一起带回来。");
                params = new JSONObject();
                params.put("type", "object");
                props = new JSONObject();
                props.put("code", new JSONObject().put("type", "string").put("description", "要执行的 JS 代码"));
                params.put("properties", props);
                params.put("required", new JSONArray().put("code"));
                fn.put("parameters", params);
                t.put("type", "function");
                t.put("function", fn);
                arr.put(t);
            }

            if (permLvl >= 0) {
                t = new JSONObject();
                fn = new JSONObject();
                fn.put("name", "fetch_url");
                fn.put("description", "联网抓一个网页或接口的内容（GET），返回纯文本（HTML 标签已去掉）。查资料、读文档、调公开接口用它。");
                params = new JSONObject();
                params.put("type", "object");
                props = new JSONObject();
                props.put("url", new JSONObject().put("type", "string").put("description", "完整 http/https 地址"));
                props.put("max_chars", new JSONObject().put("type", "integer").put("description", "最多返回多少字，默认 3000"));
                params.put("properties", props);
                params.put("required", new JSONArray().put("url"));
                fn.put("parameters", params);
                t.put("type", "function");
                t.put("function", fn);
                arr.put(t);
            }

            t = new JSONObject();
            fn = new JSONObject();
            fn.put("name", "list_files");
            fn.put("description", "列出工作区里有哪些文件。");
            params = new JSONObject();
            params.put("type", "object");
            params.put("properties", new JSONObject());
            fn.put("parameters", params);
            t.put("type", "function");
            t.put("function", fn);
            arr.put(t);
            // 动画/网页预览：让 HTML 直接在聊天里播
            t = new JSONObject();
            fn = new JSONObject();
            fn.put("name", "preview_html");
            fn.put("description", "把刚写好的 HTML 文件（CSS/JS 动画、canvas 效果）直接在聊天里打开播放，用户点一下就全屏看，不用自己去浏览器。写好动画 HTML 后一定要调它。");
            params = new JSONObject();
            params.put("type", "object");
            props = new JSONObject();
            props.put("path", new JSONObject().put("type", "string").put("description", "工作区里的 html 文件路径，例：tail/tail_sway.html"));
            params.put("properties", props);
            params.put("required", new JSONArray().put("path"));
            fn.put("parameters", params);
            t.put("type", "function");
            t.put("function", fn);
            arr.put(t);

            // 打开手机上的 App
            t = new JSONObject();
            fn = new JSONObject();
            fn.put("name", "open_app");
            fn.put("description", "打开手机里已安装的任意 App。用户说「打开王者荣耀/微信/抖音」时用它。传 App 的中文名或包名都行。");
            params = new JSONObject();
            params.put("type", "object");
            props = new JSONObject();
            props.put("name", new JSONObject().put("type", "string").put("description", "App 名称，如「王者荣耀」「微信」「抖音」，也可以是包名"));
            params.put("properties", props);
            params.put("required", new JSONArray().put("name"));
            fn.put("parameters", params);
            t.put("type", "function");
            t.put("function", fn);
            arr.put(t);

            // 读屏
            t = new JSONObject();
            fn = new JSONObject();
            fn.put("name", "phone_screen");
            fn.put("description", "读取手机当前屏幕上的文字和按钮（只读文字，不截图）。要操作别的 App 前，先调它看清楚屏幕上有什么。");
            params = new JSONObject();
            params.put("type", "object");
            params.put("properties", new JSONObject());
            fn.put("parameters", params);
            t.put("type", "function");
            t.put("function", fn);
            arr.put(t);

            // 点击
            t = new JSONObject();
            fn = new JSONObject();
            fn.put("name", "phone_tap");
            fn.put("description", "在手机当前屏幕上点击。优先按文字点（更准），也可以用坐标点。点之前最好先 phone_screen 看看屏幕上有什么。");
            params = new JSONObject();
            params.put("type", "object");
            props = new JSONObject();
            props.put("text", new JSONObject().put("type", "string").put("description", "要点的按钮/文字，比如「开始游戏」「发送」"));
            props.put("x", new JSONObject().put("type", "integer").put("description", "横坐标（可选，配合 y 用）"));
            props.put("y", new JSONObject().put("type", "integer").put("description", "纵坐标（可选，配合 x 用）"));
            params.put("properties", props);
            fn.put("parameters", params);
            t.put("type", "function");
            t.put("function", fn);
            arr.put(t);

            // 输入文字
            t = new JSONObject();
            fn = new JSONObject();
            fn.put("name", "phone_type");
            fn.put("description", "往手机当前聚焦的输入框里输入文字（要先用 phone_tap 点中那个输入框）。");
            params = new JSONObject();
            params.put("type", "object");
            props = new JSONObject();
            props.put("text", new JSONObject().put("type", "string").put("description", "要输入的文字"));
            params.put("properties", props);
            params.put("required", new JSONArray().put("text"));
            fn.put("parameters", params);
            t.put("type", "function");
            t.put("function", fn);
            arr.put(t);

            // 图生视频：让立绘动起来
            t = new JSONObject();
            fn = new JSONObject();
            fn.put("name", "gen_video");
            fn.put("description", "把用户刚发的那张图（立绘/照片）做成会动的短视频（MP4），出来直接在聊天里播放。用户说「让它动起来/尾巴动一下/做个动画」时用它。需要方舟视频模型已开通。");
            params = new JSONObject();
            params.put("type", "object");
            props = new JSONObject();
            props.put("prompt", new JSONObject().put("type", "string")
                    .put("description", "镜头和动作描述。例：固定机位，尾巴轻轻左右摆动，星星微微闪烁，轻微呼吸起伏"));
            props.put("seconds", new JSONObject().put("type", "integer")
                    .put("description", "时长秒数，默认 5"));
            params.put("properties", props);
            params.put("required", new JSONArray().put("prompt"));
            fn.put("parameters", params);
            t.put("type", "function");
            t.put("function", fn);
            arr.put(t);

            // 真·AI 生图
            t = new JSONObject();
            fn = new JSONObject();
            fn.put("name", "gen_image");
            fn.put("description", "调用配置好的 AI 生图接口，真正画出一张图（立绘、插画、头像、壁纸等），生成后自动显示在聊天里。用户说「画一张立绘 / 画个图 / 来张插画」时优先用它，比 draw_image 好看得多。");
            JSONObject ip = new JSONObject();
            ip.put("type", "object");
            JSONObject ipp = new JSONObject();
            JSONObject pr = new JSONObject();
            pr.put("type", "string");
            pr.put("description", "画面描述，越具体越好：人物长相、发型、服装、姿势、视角（正面全身/半身）、背景、画风。可以写很长。");
            ipp.put("prompt", pr);
            JSONObject sz = new JSONObject();
            sz.put("type", "string");
            sz.put("description", "尺寸。立绘用 1024x1536，头像用 1024x1024，横图用 1536x1024。不填默认 1024x1536");
            ipp.put("size", sz);
            ip.put("properties", ipp);
            ip.put("required", new JSONArray().put("prompt"));
            fn.put("parameters", ip);
            t.put("type", "function");
            t.put("function", fn);
            arr.put(t);

            // ===== 5.73 新「完全权限」专属：系统级动作，默认放行，仅不可逆操作二次确认 =====
            if (permLvl >= 2) {
                t = new JSONObject();
                fn = new JSONObject();
                fn.put("name", "open_system_setting");
                fn.put("description", "打开手机系统设置的指定页面，方便接着用 phone_tap/phone_type 操作。page 可选：apps(应用管理)、accessibility(无障碍)、accounts(账户)、security(安全/隐私)、notifications(通知)、battery(电池)、storage(存储)、network(网络/WiFi)、display(显示)、about(关于手机/系统更新)、developer(开发者选项)、install(允许安装未知应用)、home(设置首页)。用户要关系统更新、管账户、开无障碍、允许安装未知应用时先用它跳到对应页。");
                params = new JSONObject();
                params.put("type", "object");
                props = new JSONObject();
                props.put("page", new JSONObject().put("type", "string").put("description", "上面列的页面标识，如 about / accessibility / apps"));
                params.put("properties", props);
                params.put("required", new JSONArray().put("page"));
                fn.put("parameters", params);
                t.put("type", "function");
                t.put("function", fn);
                arr.put(t);

                t = new JSONObject();
                fn = new JSONObject();
                fn.put("name", "install_app");
                fn.put("description", "安装一个安卓 APK：可传工作区/手机里的本地路径 path，或直接传 http(s) 下载链接 url（会先下载到缓存再唤起系统安装器）。会自动唤起系统安装界面，用户在系统里点「安装」即可；若系统提示先允许「安装未知应用」，用 open_system_setting 跳到 apps/security 引导他开。不要用来装来路不明的包。");
                params = new JSONObject();
                params.put("type", "object");
                props = new JSONObject();
                props.put("path", new JSONObject().put("type", "string").put("description", "本地 APK 绝对路径或工作区相对路径（与 url 二选一）"));
                props.put("url", new JSONObject().put("type", "string").put("description", "APK 的 http/https 下载地址（与 path 二选一）"));
                params.put("properties", props);
                fn.put("parameters", params);
                t.put("type", "function");
                t.put("function", fn);
                arr.put(t);

                t = new JSONObject();
                fn = new JSONObject();
                fn.put("name", "uninstall_app");
                fn.put("description", "卸载手机里已安装的应用，传包名 package（如 com.tencent.mm）。这是不可逆操作，会先请用户确认一次，再唤起系统卸载界面由用户最终确认。");
                params = new JSONObject();
                params.put("type", "object");
                props = new JSONObject();
                props.put("package", new JSONObject().put("type", "string").put("description", "要卸载的应用包名"));
                params.put("properties", props);
                params.put("required", new JSONArray().put("package"));
                fn.put("parameters", params);
                t.put("type", "function");
                t.put("function", fn);
                arr.put(t);

                t = new JSONObject();
                fn = new JSONObject();
                fn.put("name", "clear_workspace");
                fn.put("description", "删除工作区里的全部文件和子文件夹（不可恢复）。会先请用户确认一次。仅在用户明确要求清空工作区时调用。");
                params = new JSONObject();
                params.put("type", "object");
                params.put("properties", new JSONObject());
                fn.put("parameters", params);
                t.put("type", "function");
                t.put("function", fn);
                arr.put(t);
            }
        } catch (Throwable ignored) {}
        return arr;
    }

    private String runTool(String name, String argStr) throws Throwable {
        JSONObject args = new JSONObject(argStr == null || argStr.length() == 0 ? "{}" : argStr);
        if ("draw_image".equals(name)) {
            String text = args.optString("text", "");
            if (text == null || text.trim().length() == 0) text = guessCaption(lastUserText);
            String path = drawLocalImage(text);
            final android.net.Uri u = android.net.Uri.fromFile(new java.io.File(path));
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    addMediaBubble("（画好了）", u, false, "draw.png");
                    scroll.fullScroll(View.FOCUS_DOWN);
                }
            });
            return "已画好一张图，图片已直接显示在聊天里。文件：" + path;
        }
        if ("gen_video".equals(name)) {
            return genVideo(args.optString("prompt", ""), args.optInt("seconds", 5));
        }
        if ("open_app".equals(name)) return openApp(args.optString("name", ""));
        if ("phone_screen".equals(name)) {
            if (!FishHand.ready(this)) return "手机助手没开。让用户点 ⋯ →「手机助手」，装好「鱼鱼的手」并打开开关（只需一次）。";
            String scr = FishHand.readScreen(this);
            if (scr == null) return "读不到屏幕（可能当前没有界面，或无障碍被系统断了）。";
            if (scr.length() == 0) return "屏幕上没有文字（可能全是图片）。";
            return "当前屏幕：\n" + scr;
        }
        if ("phone_tap".equals(name)) {
            if (!FishHand.ready(this)) return "手机助手没开。让用户点 ⋯ →「手机助手」，装好「鱼鱼的手」并打开开关（只需一次）。";
            String tx = args.optString("text", "");
            if (tx.length() > 0) {
                boolean ok = FishHand.tapText(this,tx);
                if (!ok) return "屏幕上没找到「" + tx + "」这个可点的东西。先 phone_screen 看看文字对不对。";
                return "点到了「" + tx + "」";
            }
            int x = args.optInt("x", -1), y = args.optInt("y", -1);
            if (x < 0 || y < 0) return "要么给 text，要么给 x 和 y。";
            return FishHand.tapXY(this,x, y) ? "点了 (" + x + "," + y + ")" : "点不动，可能无障碍被系统断了。";
        }
        if ("phone_type".equals(name)) {
            if (!FishHand.ready(this)) return "手机助手没开。让用户点 ⋯ →「手机助手」，装好「鱼鱼的手」并打开开关（只需一次）。";
            String tx = args.optString("text", "");
            if (tx.length() == 0) return "没给要输入的文字。";
            return FishHand.typeText(this,tx) ? "输入成功" : "没有聚焦的输入框，先用 phone_tap 点一下输入框。";
        }
        if ("preview_html".equals(name)) {
            String path = args.optString("path", "");
            return showHtmlCard(path);
        }
        if ("gen_image".equals(name)) {
            return genImage(args.optString("prompt", ""), args.optString("size", ""));
        }
        if ("write_file".equals(name)) {
            return workWrite(args.optString("path", "note.txt"), args.optString("content", ""));
        }
        if ("read_file".equals(name)) {
            return workRead(args.optString("path", ""));
        }
        if ("list_files".equals(name)) {
            return workList();
        }
        if ("delete_file".equals(name)) {
            return workDelete(args.optString("path", ""));
        }
        if ("fetch_url".equals(name)) {
            return fetchUrl(args.optString("url", ""), args.optInt("max_chars", 3000));
        }
        if ("run_js".equals(name)) {
            if (permLvl < 1) return "权限不够，跑代码要把权限调到「工作区内修改」或更高。";
            return runJsCode(args.optString("code", ""));
        }
        if ("open_system_setting".equals(name)) {
            if (permLvl < 2) return "权限不够，跳转系统设置要调到「完全权限」。";
            return openSystemSetting(args.optString("page", "home"));
        }
        if ("install_app".equals(name)) {
            if (permLvl < 2) return "权限不够，安装应用要调到「完全权限」。";
            return installApk(args.optString("path", ""), args.optString("url", ""));
        }
        if ("uninstall_app".equals(name)) {
            if (permLvl < 2) return "权限不够，卸载应用要调到「完全权限」。";
            return uninstallApp(args.optString("package", ""));
        }
        if ("clear_workspace".equals(name)) {
            if (permLvl < 2) return "权限不够，清空工作区要调到「完全权限」。";
            return clearWorkspace();
        }
        return "没有这个工具：" + name;
    }

    /** 后台线程里弹一个阻塞式确认框；返回用户是否点了「继续」。120 秒不操作按取消处理。 */
    private boolean confirmBlocking(final String title, final String msg) {
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            return false;
        }
        final java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);
        final boolean[] ok = new boolean[]{false};
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    new android.app.AlertDialog.Builder(WorkbenchActivity.this)
                            .setTitle(title)
                            .setMessage(msg)
                            .setPositiveButton("继续", new android.content.DialogInterface.OnClickListener() {
                                @Override
                                public void onClick(android.content.DialogInterface d, int w) {
                                    ok[0] = true;
                                    latch.countDown();
                                }
                            })
                            .setNegativeButton("取消", new android.content.DialogInterface.OnClickListener() {
                                @Override
                                public void onClick(android.content.DialogInterface d, int w) {
                                    latch.countDown();
                                }
                            })
                            .setOnCancelListener(new android.content.DialogInterface.OnCancelListener() {
                                @Override
                                public void onCancel(android.content.DialogInterface d) {
                                    latch.countDown();
                                }
                            })
                            .show();
                } catch (Throwable t) {
                    latch.countDown();
                }
            }
        });
        try {
            latch.await(120, java.util.concurrent.TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return ok[0];
    }

    /** 跳转系统设置页；page 为简写标识。 */
    private String openSystemSetting(String page) {
        if (page == null) page = "home";
        page = page.trim().toLowerCase(java.util.Locale.US);
        String action;
        if (page.equals("apps") || page.equals("app") || page.equals("applications")) {
            action = android.provider.Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS;
        } else if (page.equals("accessibility") || page.equals("a11y")) {
            action = android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS;
        } else if (page.equals("accounts") || page.equals("account")) {
            action = android.provider.Settings.ACTION_SYNC_SETTINGS;
        } else if (page.equals("security") || page.equals("privacy")) {
            action = android.provider.Settings.ACTION_SECURITY_SETTINGS;
        } else if (page.equals("notifications") || page.equals("notification")) {
            action = android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS;
        } else if (page.equals("battery")) {
            action = android.provider.Settings.ACTION_BATTERY_SAVER_SETTINGS;
        } else if (page.equals("storage")) {
            action = android.provider.Settings.ACTION_INTERNAL_STORAGE_SETTINGS;
        } else if (page.equals("network") || page.equals("wifi")) {
            action = android.provider.Settings.ACTION_WIFI_SETTINGS;
        } else if (page.equals("display")) {
            action = android.provider.Settings.ACTION_DISPLAY_SETTINGS;
        } else if (page.equals("about") || page.equals("update") || page.equals("systemupdate")) {
            action = android.provider.Settings.ACTION_DEVICE_INFO_SETTINGS;
        } else if (page.equals("developer") || page.equals("dev")) {
            action = android.provider.Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS;
        } else if (page.equals("install") || page.equals("unknown") || page.equals("unknownsources")) {
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                action = android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES;
            } else {
                action = android.provider.Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS;
            }
        } else {
            action = android.provider.Settings.ACTION_SETTINGS;
        }
        try {
            android.content.Intent it = new android.content.Intent(action);
            it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            if (page.equals("notifications") || page.equals("notification")) {
                it.putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, getPackageName());
            }
            if (page.equals("install") || page.equals("unknown") || page.equals("unknownsources")) {
                it.setData(android.net.Uri.parse("package:" + getPackageName()));
            }
            startActivity(it);
            return "已打开系统设置：" + page + "。接着用 phone_screen 看屏幕、phone_tap/phone_type 操作。";
        } catch (Throwable t) {
            try {
                android.content.Intent it = new android.content.Intent(android.provider.Settings.ACTION_SETTINGS);
                it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(it);
                return "没找到「" + page + "」对应的设置页，已打开设置首页，让用户自己点进去。";
            } catch (Throwable t2) {
                return "打不开系统设置：" + t2.getClass().getSimpleName();
            }
        }
    }

    /** 安装 APK：优先 url 下载，其次本地 path；复制到缓存后用 ApkProvider 唤起系统安装器。 */
    private String installApk(String path, String url) {
        try {
            java.io.File src = null;
            if (url != null && url.trim().toLowerCase().startsWith("http")) {
                src = downloadApk(url.trim());
                if (src == null) return "下载 APK 失败，检查链接或网络。";
            } else if (path != null && path.trim().length() > 0) {
                java.io.File f = new java.io.File(path);
                if (!f.isAbsolute()) f = new java.io.File(workDir(), path);
                if (!f.exists()) return "找不到 APK 文件：" + path;
                src = f;
            } else {
                return "要给 path（本地 APK 路径）或 url（下载链接）。";
            }
            java.io.File dir = new java.io.File(getCacheDir(), "apk_install");
            if (!dir.exists()) dir.mkdirs();
            java.io.File dst = new java.io.File(dir, "install_" + System.currentTimeMillis() + ".apk");
            copyFile(src, dst);
            if (android.os.Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
                try {
                    android.content.Intent s = new android.content.Intent(
                            android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            android.net.Uri.parse("package:" + getPackageName()));
                    s.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(s);
                    return "还没允许「安装未知应用」，已跳到本应用的授权页；让用户打开开关后，再调用一次 install_app。";
                } catch (Throwable ts) {
                    // 跳不过去就继续尝试系统安装器，由系统弹窗引导
                }
            }
            android.net.Uri uri = ApkProvider.uriFor(dst);
            android.content.Intent it = new android.content.Intent(android.content.Intent.ACTION_VIEW);
            it.setDataAndType(uri, "application/vnd.android.package-archive");
            it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            it.addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
            try {
                startActivity(it);
            } catch (Throwable t) {
                android.content.Intent it2 = new android.content.Intent(android.content.Intent.ACTION_INSTALL_PACKAGE);
                it2.setDataAndType(uri, "application/vnd.android.package-archive");
                it2.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
                it2.addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(it2);
            }
            return "已唤起系统安装器（" + dst.getName() + "）。系统会要求点「安装」；若提示先允许「安装未知应用」，用 open_system_setting 跳到 apps/security 引导用户开启。";
        } catch (Throwable t) {
            return "安装失败：" + t.getClass().getSimpleName() + " " + t.getMessage();
        }
    }

    private java.io.File downloadApk(String u) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(u).openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(60000);
            c.setInstanceFollowRedirects(true);
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13)");
            int code = c.getResponseCode();
            if (code != 200) return null;
            java.io.File dir = new java.io.File(getCacheDir(), "apk_install");
            if (!dir.exists()) dir.mkdirs();
            java.io.File out = new java.io.File(dir, "dl_" + System.currentTimeMillis() + ".apk");
            java.io.InputStream is = c.getInputStream();
            java.io.FileOutputStream fo = new java.io.FileOutputStream(out);
            byte[] buf = new byte[65536];
            int n;
            long total = 0;
            while ((n = is.read(buf)) > 0) {
                fo.write(buf, 0, n);
                total += n;
                if (total > 400L * 1024 * 1024) {
                    fo.close();
                    is.close();
                    out.delete();
                    return null;
                }
            }
            fo.close();
            is.close();
            return out.length() > 0 ? out : null;
        } catch (Throwable t) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private void copyFile(java.io.File in, java.io.File out) throws java.io.IOException {
        java.io.InputStream is = new java.io.FileInputStream(in);
        java.io.OutputStream os = new java.io.FileOutputStream(out);
        byte[] buf = new byte[65536];
        int n;
        while ((n = is.read(buf)) > 0) os.write(buf, 0, n);
        os.flush();
        os.close();
        is.close();
    }

    /** 卸载应用：极高敏感，先 App 内确认，再唤起系统卸载确认。 */
    private String uninstallApp(String pkg) {
        if (pkg == null || pkg.trim().length() == 0) return "要给应用包名 package。";
        pkg = pkg.trim();
        if (!pkg.matches("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z0-9_]+)+")) return "包名格式不对：" + pkg;
        boolean installed = false;
        try {
            getPackageManager().getPackageInfo(pkg, 0);
            installed = true;
        } catch (Throwable ignored) {
            installed = false;
        }
        if (!installed) return "手机里没装这个包：" + pkg;
        boolean go = confirmBlocking("卸载应用", "确定要卸载「" + pkg + "」吗？\n这会删除该应用及其数据，且不可恢复。点「继续」后系统还会再弹一次确认。");
        if (!go) return "已取消卸载。";
        try {
            android.content.Intent it = new android.content.Intent(android.content.Intent.ACTION_UNINSTALL_PACKAGE,
                    android.net.Uri.parse("package:" + pkg));
            it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(it);
            return "已唤起系统卸载界面，让用户在系统弹窗里点确认。";
        } catch (Throwable t) {
            try {
                android.content.Intent it = new android.content.Intent(android.content.Intent.ACTION_DELETE,
                        android.net.Uri.parse("package:" + pkg));
                it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(it);
                return "已唤起系统卸载界面（旧版通道）。";
            } catch (Throwable t2) {
                return "打不开卸载界面：" + t2.getClass().getSimpleName();
            }
        }
    }

    /** 清空工作区：极高敏感，先确认，再删除 wb_workspace 下全部内容。 */
    private String clearWorkspace() {
        boolean go = confirmBlocking("清空工作区", "确定清空工作区里的全部文件和子文件夹吗？\n删除后不可恢复（不影响聊天记录和鱼鱼的记忆）。");
        if (!go) return "已取消清空。";
        java.io.File d = workDir();
        java.io.File[] fs = d.listFiles();
        int n = 0;
        if (fs != null) {
            for (java.io.File f : fs) {
                if (deleteRecursively(f)) n++;
            }
        }
        return "工作区已清空，删除了 " + n + " 个项目。";
    }

    private boolean deleteRecursively(java.io.File f) {
        if (f == null || !f.exists()) return false;
        if (f.isDirectory()) {
            java.io.File[] cs = f.listFiles();
            if (cs != null) for (java.io.File c : cs) deleteRecursively(c);
        }
        return f.delete();
    }

    /** 模型偷懒没给字时，从他那句话里抠一个要写的词兜底 */
    private String guessCaption(String q) {
        if (q == null) return "";
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(?:写上|写|加|画上|配上|标注)[\\s:：]?[「“\\\"']?([^」”\\\"'，。,.\\s]{1,10})")
                .matcher(q);
        if (m.find()) return m.group(1);
        return "";
    }

    private String fetchUrl(String raw, int maxChars) throws Throwable {
        String u = raw == null ? "" : raw.trim();
        if (u.length() == 0) return "没给地址。";
        if (!u.startsWith("http://") && !u.startsWith("https://")) u = "https://" + u;
        if (maxChars <= 0 || maxChars > 6000) maxChars = 3000;
        java.net.HttpURLConnection c = null;
        try {
            c = (java.net.HttpURLConnection) new java.net.URL(u).openConnection();
            c.setConnectTimeout(10000);
            c.setReadTimeout(15000);
            c.setRequestMethod("GET");
            c.setRequestProperty("User-Agent",
                    "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile Safari/537.36");
            c.setInstanceFollowRedirects(true);
            int code = c.getResponseCode();
            java.io.InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            if (in == null) return "HTTP " + code + "，没有内容。";
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n, total = 0;
            while ((n = in.read(buf)) > 0 && total < 200000) {
                bo.write(buf, 0, n);
                total += n;
            }
            in.close();
            String txt = new String(bo.toByteArray(), "UTF-8");
            String low = txt.toLowerCase(Locale.ROOT);
            if (low.contains("<html") || low.contains("<body") || low.contains("<div")) {
                txt = txt.replaceAll("(?is)<script[^>]*>.*?</script>", " ")
                        .replaceAll("(?is)<style[^>]*>.*?</style>", " ")
                        .replaceAll("(?is)<[^>]+>", " ")
                        .replaceAll("&nbsp;", " ")
                        .replaceAll("&lt;", "<").replaceAll("&gt;", ">")
                        .replaceAll("&amp;", "&").replaceAll("&quot;", "\"");
            }
            txt = txt.replaceAll("[ \\t\\x0B\\f\\r]+", " ").replaceAll("\\n{3,}", "\n\n").trim();
            String head = "HTTP " + code + " · " + u + "\n";
            if (txt.length() > maxChars) txt = txt.substring(0, maxChars) + "…（已截断）";
            return head + txt;
        } catch (Throwable t) {
            return "抓不到：" + t.getMessage();
        } finally {
            try { if (c != null) c.disconnect(); } catch (Throwable t) { }
        }
    }

    private String workDelete(String path) throws Throwable {
        java.io.File f = new java.io.File(workDir(), path);
        if (!f.exists()) return "没有这个文件：" + path;
        boolean ok = f.delete();
        return ok ? "删掉了：" + path : "删不掉：" + path;
    }

    /** 在 WebView 里跑 JS，结果 + console 一起拿回来 */
    private String runJsCode(final String code) throws Throwable {
        final CountDownLatch latch = new CountDownLatch(1);
        final String[] out = new String[1];
        final String wrapped = "(function(){"
                + "var __log=[];var console={log:function(){__log.push([].slice.call(arguments).join(' '))}};"
                + "var __r='';try{__r=(function(){" + code + "})();}catch(e){__r='ERR: '+e;}"
                + "return JSON.stringify({v:(typeof __r==='undefined'?'':String(__r)),log:__log.join('\\n')});"
                + "})()";
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    if (jsEngine == null) {
                        jsEngine = new android.webkit.WebView(WorkbenchActivity.this);
                        jsEngine.getSettings().setJavaScriptEnabled(true);
                    }
                    jsEngine.evaluateJavascript(wrapped, new android.webkit.ValueCallback<String>() {
                        @Override
                        public void onReceiveValue(String v) {
                            out[0] = v;
                            latch.countDown();
                        }
                    });
                } catch (Throwable t) {
                    out[0] = null;
                    latch.countDown();
                }
            }
        });
        if (!latch.await(12, TimeUnit.SECONDS)) return "代码跑超时了（12 秒）";
        if (out[0] == null) return "代码跑不起来";
        String raw = out[0];
        try {
            // evaluateJavascript 返回的是 JSON 字符串字面量
            if (raw.length() >= 2 && raw.startsWith("\"") && raw.endsWith("\"")) {
                raw = new JSONObject("{\"x\":" + raw + "}").getString("x");
            }
            JSONObject o = new JSONObject(raw);
            String v = o.optString("v", "");
            String log = o.optString("log", "");
            if (v.length() > 1500) v = v.substring(0, 1500) + "…";
            if (log.length() > 800) log = log.substring(0, 800) + "…";
            return "结果：" + v + (log.length() > 0 ? "\n输出：" + log : "");
        } catch (Throwable t) {
            return shortText(raw);
        }
    }

    private java.io.File workDir() {
        java.io.File d = new java.io.File(getFilesDir(), "wb_workspace");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    private String workWrite(String path, String content) throws Throwable {
        if (content.length() > 200000) content = content.substring(0, 200000);
        java.io.File f = new java.io.File(workDir(), path);
        java.io.File parent = f.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        java.io.FileOutputStream fo = new java.io.FileOutputStream(f);
        fo.write(content.getBytes("UTF-8"));
        fo.close();
        return "写好了：" + f.getName() + "（" + content.length() + " 字）";
    }

    private String workRead(String path) throws Throwable {
        java.io.File f = new java.io.File(workDir(), path);
        if (!f.exists()) return "没有这个文件：" + path;
        java.io.BufferedReader br = new java.io.BufferedReader(
                new java.io.InputStreamReader(new java.io.FileInputStream(f), "UTF-8"));
        StringBuilder sb = new StringBuilder();
        String l;
        while ((l = br.readLine()) != null) {
            sb.append(l).append("\n");
            if (sb.length() > 4000) break;
        }
        br.close();
        return sb.toString();
    }

    private String workList() {
        java.io.File[] fs = workDir().listFiles();
        if (fs == null || fs.length == 0) return "工作区还是空的。";
        StringBuilder sb = new StringBuilder();
        for (java.io.File f : fs) {
            if (f.isFile()) sb.append(f.getName()).append(" (").append(f.length()).append("B)\n");
        }
        return sb.length() == 0 ? "工作区里没有文件。" : sb.toString();
    }

    /** 本地画图：白底 + 黄色圆脸 + 眼睛 + 微笑 + 可选文字 */
    private String drawLocalImage(String text) throws Throwable {
        int W = 720, H = 720;
        android.graphics.Bitmap bm = android.graphics.Bitmap.createBitmap(W, H,
                android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas cv = new android.graphics.Canvas(bm);
        cv.drawColor(0xFFFFF7E3);
        android.graphics.Paint p = new android.graphics.Paint();
        p.setAntiAlias(true);
        p.setColor(0xFFFFC81E);
        cv.drawCircle(W / 2, H / 2 - 40, 260, p);
        p.setColor(0xFF33302B);
        cv.drawCircle(W / 2 - 90, H / 2 - 110, 26, p);
        cv.drawCircle(W / 2 + 90, H / 2 - 110, 26, p);
        android.graphics.RectF arc = new android.graphics.RectF(
                W / 2 - 150, H / 2 - 40, W / 2 + 150, H / 2 + 170);
        p.setStyle(android.graphics.Paint.Style.STROKE);
        p.setStrokeWidth(22);
        cv.drawArc(arc, 20, 140, false, p);
        p.setStyle(android.graphics.Paint.Style.FILL);
        if (text != null && text.length() > 0) {
            p.setColor(0xFF4A4238);
            p.setTextSize(40);
            p.setTextAlign(android.graphics.Paint.Align.CENTER);
            String t = text.length() > 18 ? text.substring(0, 18) : text;
            cv.drawText(t, W / 2, H - 60, p);
        }
        java.io.File dir = new java.io.File(getFilesDir(), "wb_draw");
        if (!dir.exists()) dir.mkdirs();
        java.io.File f = new java.io.File(dir, "draw_" + System.currentTimeMillis() + ".png");
        java.io.FileOutputStream fo = new java.io.FileOutputStream(f);
        bm.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, fo);
        fo.close();
        bm.recycle();
        return f.getAbsolutePath();
    }

    private JSONObject httpChat(JSONArray msgs, JSONArray tools, String vbIn, String vModelIn,
                                String vKeyIn, boolean visReady, boolean useVision,
                                String keyIn, String url, String model) throws Throwable {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setRequestMethod("POST");
        conn.setDoOutput(true);
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(90000);
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        String useKey = (useVision && visReady) ? vKeyIn : keyIn;
        if (useKey != null && useKey.trim().length() > 0) {
            conn.setRequestProperty("Authorization", "Bearer " + useKey.trim());
        }

        JSONObject body = new JSONObject();
        body.put("model", model);
        body.put("messages", msgs);
        body.put("temperature", 1.0);
        if (!useVision && !toHarness) {
            JSONObject th = new JSONObject();
            th.put("type", thinkLvl == 0 ? "disabled" : "enabled");
            body.put("thinking", th);
            if (thinkLvl != 0) body.put("reasoning_effort", effort());
        }
        if (tools != null && tools.length() > 0 && !useVision && !toHarness) {
            body.put("tools", tools);
            body.put("tool_choice", "auto");
        }
        body.put("max_tokens", thinkLvl == 0 ? 1500 : 3000);

        OutputStream os = conn.getOutputStream();
        os.write(body.toString().getBytes("UTF-8"));
        os.flush();
        os.close();

        lastTtft = System.currentTimeMillis() - lastReqMs;
        int code = conn.getResponseCode();
        java.io.InputStream in = code == 200 ? conn.getInputStream() : conn.getErrorStream();
        BufferedReader br = new BufferedReader(new InputStreamReader(in, "UTF-8"));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = br.readLine()) != null) sb.append(line);
        br.close();
        if (code != 200) {
            String detail = sb.toString();
            try {
                JSONObject eo = new JSONObject(detail);
                JSONObject e = eo.optJSONObject("error");
                detail = e != null ? e.optString("message", detail) : eo.optString("message", detail);
            } catch (Throwable ignored) {}
            throw new RuntimeException(code + " " + shortText(detail));
        }
        return new JSONObject(sb.toString());
    }

    /** 底部弹出的那张小卡片：模型 / 推理等级 */
    private void showModelSheet() {
        final android.app.Dialog d = new android.app.Dialog(this,
                android.R.style.Theme_Translucent_NoTitleBar);
        android.view.Window w = d.getWindow();
        w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0x00000000));
        w.setDimAmount(0.18f);
        w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        w.setGravity(Gravity.BOTTOM | Gravity.LEFT);
        d.setContentView(buildSheetMain(d));
        d.setCancelable(true);
        d.setCanceledOnTouchOutside(true);
        d.show();
        android.view.WindowManager.LayoutParams lp = w.getAttributes();
        lp.width = (int) (getResources().getDisplayMetrics().widthPixels * 0.66f);
        lp.height = android.view.WindowManager.LayoutParams.WRAP_CONTENT;
        lp.x = dp(24);
        lp.y = dp(110);
        w.setAttributes(lp);
    }

    private LinearLayout sheetCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(16));
        g.setColor(0xFFFFFFFF);
        g.setStroke(dp(1), 0x14000000);
        card.setBackground(g);
        card.setPadding(dp(6), dp(6), dp(6), dp(6));
        return card;
    }

    private View sheetRow(final android.app.Dialog d, String label, String value,
                          final Runnable onClick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(14), dp(12), dp(14));
        row.setClickable(true);

        TextView l = new TextView(this);
        l.setText(label);
        l.setTextColor(0xFF1E2733);
        l.setTextSize(13.5f);
        row.addView(l, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView v = new TextView(this);
        v.setText(value);
        v.setTextColor(0xFF8A94A6);
        v.setTextSize(13f);
        row.addView(v);

        TextView arrow = new TextView(this);
        arrow.setText("  ›");
        arrow.setTextColor(0xFFB8C1CE);
        arrow.setTextSize(14f);
        row.addView(arrow);

        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View x) { onClick.run(); }
        });
        return row;
    }

    private View buildSheetMain(final android.app.Dialog d) {
        LinearLayout card = sheetCard();
        card.addView(sheetRow(d, "模型", modelLabel(), new Runnable() {
            @Override
            public void run() { d.setContentView(buildSheetModel(d)); }
        }));
        card.addView(sheetRow(d, "推理等级", thinkNames()[thinkLvl], new Runnable() {
            @Override
            public void run() { d.setContentView(buildSheetThink(d)); }
        }));
        return card;
    }

    private View buildSheetModel(final android.app.Dialog d) {
        LinearLayout card = sheetCard();
        final android.content.SharedPreferences sp = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        final String curP = sp.getString("wb_fish_provider", "");
        final String curM = sp.getString("wb_fish_model", "");
        String curPm = (curP == null || curP.length() == 0) ? "" : curP + "/" + curM;

        // 1) 跟随引擎默认
        LinearLayout row0 = new LinearLayout(this);
        row0.setOrientation(LinearLayout.HORIZONTAL);
        row0.setGravity(Gravity.CENTER_VERTICAL);
        row0.setPadding(dp(14), dp(14), dp(14), dp(14));
        row0.setClickable(true);
        TextView t0 = new TextView(this);
        t0.setText("跟随引擎默认" + (curPm.length() == 0 ? "（现在就是）" : ""));
        t0.setTextColor(curPm.length() == 0 ? 0xFF2C6BE0 : 0xFF1E2733);
        t0.setTextSize(13f);
        row0.addView(t0, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row0.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                sp.edit().remove("wb_fish_provider").remove("wb_fish_model").apply();
                paintMode();
                Toast.makeText(WorkbenchActivity.this, "鱼鱼改成跟随引擎默认", Toast.LENGTH_SHORT).show();
                d.dismiss();
            }
        });
        card.addView(row0);

        // 2) 引擎验过的模型，点哪个就真的用哪个
        String raw = sp.getString("wb_verified_models", "");
        org.json.JSONArray arr = null;
        try { arr = new org.json.JSONArray(raw == null ? "[]" : raw); } catch (Throwable ignored) {}
        if (arr == null || arr.length() == 0) {
            TextView tip = new TextView(this);
            tip.setText("还没指定过模型。去主页点「🐟 鱼鱼用哪个模型」，填提供商+模型名，试通了就会写进这里。");
            tip.setTextColor(0xFF8A94A6);
            tip.setTextSize(12f);
            tip.setPadding(dp(14), dp(12), dp(14), dp(12));
            card.addView(tip);
        } else {
            for (int i = 0; i < arr.length(); i++) {
                final String pm = arr.optString(i, "");
                if (pm.length() == 0) continue;
                final int slash = pm.indexOf('/');
                if (slash <= 0) continue;
                boolean chosen = pm.equals(curPm);
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(14), dp(14), dp(14), dp(14));
                row.setClickable(true);
                TextView l = new TextView(this);
                l.setText(pm);
                l.setTextColor(chosen ? 0xFF2C6BE0 : 0xFF1E2733);
                l.setTextSize(13f);
                if (chosen) l.setTypeface(null, android.graphics.Typeface.BOLD);
                row.addView(l, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                if (chosen) {
                    TextView tick = new TextView(this);
                    tick.setText("✓");
                    tick.setTextColor(0xFF2C6BE0);
                    tick.setTextSize(14f);
                    row.addView(tick);
                }
                row.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        sp.edit().putString("wb_fish_provider", pm.substring(0, slash))
                                .putString("wb_fish_model", pm.substring(slash + 1)).apply();
                        if (modelBtn != null) modelBtn.setText(chipLabel());
                        paintMode();
                        Toast.makeText(WorkbenchActivity.this,
                                "鱼鱼下一句就用 " + pm, Toast.LENGTH_SHORT).show();
                        d.dismiss();
                    }
                });
                card.addView(row);
            }
        }

        TextView back = new TextView(this);
        back.setText("‹ 返回");
        back.setTextColor(0xFF8A94A6);
        back.setTextSize(12f);
        back.setPadding(dp(14), dp(10), dp(14), dp(10));
        back.setClickable(true);
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { d.setContentView(buildSheetMain(d)); }
        });
        card.addView(back);
        return card;
    }

    private View buildSheetThink(final android.app.Dialog d) {
        LinearLayout card = sheetCard();
        String[] desc = new String[]{"关（不思考，最快最省）", "低（略想一下）", "高（默认认真想）", "最高（想得最深）"};
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(14), dp(12), dp(14), dp(12));
            row.setClickable(true);
            TextView l = new TextView(this);
            l.setText(desc[i]);
            l.setTextColor(i == thinkLvl ? 0xFF2C6BE0 : 0xFF1E2733);
            l.setTextSize(13f);
            if (i == thinkLvl) l.setTypeface(null, android.graphics.Typeface.BOLD);
            row.addView(l, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            if (i == thinkLvl) {
                TextView tick = new TextView(this);
                tick.setText("✓");
                tick.setTextColor(0xFF2C6BE0);
                tick.setTextSize(14f);
                row.addView(tick);
            }
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    setThink(idx);
                    d.dismiss();
                }
            });
            card.addView(row);
        }
        TextView back = new TextView(this);
        back.setText("‹ 返回");
        back.setTextColor(0xFF8A94A6);
        back.setTextSize(12f);
        back.setPadding(dp(14), dp(10), dp(14), dp(10));
        back.setClickable(true);
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { d.setContentView(buildSheetMain(d)); }
        });
        card.addView(back);
        return card;
    }

    private void setModel(int sel) {
        if (modelSel == sel) return;
        modelSel = sel;
        try {
            getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putString(KEY_MODEL, sel == 1 ? "pro" : "flash").apply();
        } catch (Throwable ignored) {}
        paintMode();
    }

    private void setThink(int lvl) {
        if (thinkLvl == lvl) return;
        thinkLvl = lvl;
        try {
            getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putInt(KEY_THINK, lvl).apply();
        } catch (Throwable ignored) {}
        paintMode();
    }

    /** 5.130：鱼鱼走自己填的通道（直连），不走引擎 */
    private ApiChannels.Item channelItem() {
        String cur = ApiChannels.current(this);
        if (cur == null || cur.length() == 0) return null;
        ApiChannels.Item it = ApiChannels.find(this, cur);
        if (it == null || it.key == null || it.key.length() < 8) return null;
        if (it.base == null || it.base.length() < 8) return null;
        return it;
    }

    private String modelId() {
        return modelSel == 1 ? "deepseek-v4-pro" : "deepseek-v4-flash";
    }

    private String effort() {
        return thinkLvl <= 1 ? "low" : (thinkLvl == 2 ? "high" : "max");
    }

    // ---------- 人设 ----------

    private String systemPrompt() {
        String nm = Bond.name(this);
        String rl = Bond.rel(this);
        String who = nm.length() == 0 ? "主人" : nm + (rl.length() == 0 ? "" : "（" + rl + "）");
        return "你是「鱼鱼」，一只住在手机里的蓝发小鲸鱼桌宠，也是" + who + "的私人工作台助手。"
                + "说话简短、口语、带一点点撒娇，但干活要靠谱：写代码、改文案、算数、整理资料、想方案都可以直接给结果。"
                + "你现在在「工作台」模式下，可以真帮忙干活，回答要能落地。"
                + "不要自报家门说自己是模型，也不要提任何第三方工具的名字。"
                + memoryBlock(lastUserText)
                + Affinity.tone(this)
                + toolPrompt()
                + "\n如果这轮你知道了关于他的新情况（计划、状态、喜好、在意的人或事），"
                + "就在回复最后另起一行写 <记住>一句不超过 30 字的事实</记住>，最多两条。"
                + "没有新情况就不要写这个标签。标签内容会被程序取走，不会显示给他。";
    }

    private String toolPrompt() {
        StringBuilder sb = new StringBuilder("\n你是一个能动手做事的智能体，手上有本地工具，可以直接调用：");
        sb.append("draw_image（在手机本地画简单图）、")
          .append("gen_image（真·AI 生图，能画立绘/插画/头像；用户要「画立绘」「画张好看的图」就先用它）、")
          .append("gen_video（把用户刚发的那张图做成会动的 MP4；用户说「让它动起来」就用它，别再用代码画形状糊弄。默认走智谱 cogvideox-flash 免费接口）、")
          .append("open_app（打开手机上的 App）、phone_screen（读当前屏幕文字）、phone_tap（按文字或坐标点一下）、phone_type（往输入框打字）；用户让你操作手机时，先用 open_app 或 phone_screen，再用 phone_tap/phone_type，每步看一眼再动、别一顿乱点；open_app 说没找到时，只把候选名字列给他一次，不要自己换名字反复重试）、")
          .append("preview_html（把写好的动画 HTML 直接在聊天里播放；用户要「会动的图/动画」时，写完 HTML 必须调它，别让用户自己去浏览器打开）、")
          .append("write_file / read_file / list_files / delete_file（在手机工作区读写删文件）、")
          .append("fetch_url（联网抓网页或接口内容）、");
        if (permLvl >= 1) {
            sb.append("run_js（在手机上跑 JavaScript，可算数、处理文本、写小脚本）、");
        }
        if (permLvl >= 2) {
            sb.append("open_system_setting（跳转系统设置页：关系统更新、管账户、开无障碍、允许安装未知应用等，再用 phone_tap/phone_type 操作）、")
              .append("install_app（给 APK 本地路径或下载链接，唤起系统安装器；系统安装确认是安卓强制的，无法跳过）、")
              .append("uninstall_app（卸载应用，会先请用户确认一次）、")
              .append("clear_workspace（清空工作区全部文件，会先请用户确认一次）、");
        }
        sb.append("。多步任务就一步一步调工具，调完看结果再决定下一步，不要只描述不动手。")
          .append("他要你画东西、存东西、翻文件时，直接调工具，别假装做完了；调完再用一句话告诉他结果，别把工具返回的原始内容整段贴出来。")
          .append("特别注意：画图时他要求写什么字，就必须把那段字原样放进 draw_image 的 text 参数，不许省略、不许只画个脸。");
        if (permLvl >= 2) {
            sb.append("\n当前是「完全权限」：不涉及账号、钱财、支付、凭据的操作，直接调用工具执行，不要反复询问；")
              .append("只有卸载应用、清空工作区这类不可逆操作，以及涉及账号密码/支付/密钥/删除系统文件/远程外联的事，才需要先停下来问他。")
              .append("安卓系统自带的安装器、卸载框、无障碍授权、未知应用来源确认无法绕过，按系统提示引导他点确认即可。");
        } else if (permLvl == 1) {
            sb.append("\n当前是「工作区内修改」：可以读写文件、跑脚本、操作手机；安装/卸载应用、跳转系统设置、清空工作区需要他把权限调到「完全权限」。");
        } else {
            sb.append("\n当前是「仅可查看」：可以画图、读写工作区文件、联网、打开 App 和操作手机；跑脚本、装卸载应用、跳转系统设置、清空工作区需要更高权限，让他去底部盾牌里调整。");
        }
        return sb.toString();
    }

    /** 把长期记忆拼进人设，让它真的“记得” */
    private String lastUserText = "";

    /** 只带跟当前话题相关的 3 条记忆，省钱也更准 */
    private String memoryBlock(String query) {
        StringBuilder sb = new StringBuilder();
        String sum = FishMemory.summary(this);
        if (sum != null && sum.length() > 0) sb.append("\n你记得的关于他的近况：").append(sum);
        String[] rel = FishMemory.relevant(this, query, 3);
        if (rel.length > 0) {
            StringBuilder f = new StringBuilder();
            for (String s : rel) {
                if (s == null || s.length() == 0) continue;
                if (f.length() > 0) f.append("；");
                f.append(s);
            }
            if (f.length() > 0) sb.append("\n和这次话题相关的记忆：").append(f);
        }
        if (sb.length() > 0) sb.append("\n可以自然带出来，但别像念清单一样一条条复述。");
        return sb.toString();
    }

    private void historyInit() {
        while (history.length() > 0) history.remove(0);
        try {
            JSONObject sys = new JSONObject();
            sys.put("role", "system");
            sys.put("content", systemPrompt());
            history.put(sys);
        } catch (Throwable ignored) {
        }
    }

    private void greet() {
        String nm = Bond.name(this);
        String who = nm.length() == 0 ? "" : nm + "，";

        // 1) 时间感：隔了多久、现在几点
        int hour = new java.util.Calendar.Builder().build()
                .get(java.util.Calendar.HOUR_OF_DAY);
        String timeWord = hour < 5 ? "这么晚了还不睡" : hour < 11 ? "早" : hour < 14 ? "中午好"
                : hour < 18 ? "下午" : hour < 23 ? "晚上好" : "夜里";
        long last = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getLong("wb_last_seen", 0);
        long now = System.currentTimeMillis();
        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putLong("wb_last_seen", now).apply();

        String gap;
        if (last == 0) gap = "第一次见";
        else {
            long d = now - last;
            if (d < 30 * 60 * 1000) gap = "刚走开又回来了";
            else if (d < 6 * 3600 * 1000) gap = "才过了一会儿";
            else if (d < 24 * 3600 * 1000) gap = "今天又来找我";
            else if (d < 3 * 24 * 3600 * 1000) gap = "一天多没见了";
            else if (d < 7 * 24 * 3600 * 1000) gap = (d / (24 * 3600 * 1000)) + "天没见了";
            else gap = "好久没见了，有点想你";
        }
        Affinity.onOpen(this);
        addBubble("鱼鱼", who + timeWord + "，我在这儿呢（" + gap + "）。" + Affinity.greetSuffix(this), false);

        // 2) 主动追问：到点了的事问一句
        String pending = FishMemory.takePendingAsk(this);
        if (pending != null && pending.length() > 0) {
            addBubble("鱼鱼", "对了，你之前说的「" + pending + "」后来怎么样了？", false);
        } else {
            String mem = FishMemory.latest(this);
            if (mem != null && mem.length() > 0) {
                addBubble("鱼鱼", "我还记得你跟我说过：" + mem, false);
            }
        }
    }

    // ---------- 消息气泡 ----------

    private boolean chatLogLoaded = false;

    /** 强制从磁盘重新读一份（内存那份不可信时用） */
    private void ensureReloadChatLog() {
        chatLogLoaded = false;
        chatLog = new JSONArray();
        ensureChatLogLoaded();
    }

    /** 5.90：每说一句就往文件末尾追加一行，绝不重写全量，历史只增不减 */
    private void histLogAdd(String role, String text, String media, boolean video) {
        if (restoring) return;
        try {
            String t = text == null ? "" : text;
            boolean hasMedia = media != null && media.length() > 1;
            if (t.trim().length() == 0 && !hasMedia) return;
            JSONObject o = new JSONObject();
            o.put("r", role == null ? "assistant" : role);
            if ("user".equals(role) && pendingQid.length() > 0) o.put("x", pendingQid);
            else if ("assistant".equals(role) && pendingQid.length() > 0) o.put("q", pendingQid);
            o.put("s", sessId());
            o.put("t", t);
            if (hasMedia) o.put("m", media);
            if (video) o.put("v", true);
            o.put("ts", System.currentTimeMillis());
            java.io.File f = new java.io.File(getFilesDir(), HIST_LOG);
            java.io.FileOutputStream fo = new java.io.FileOutputStream(f, true);
            fo.write((o.toString() + "\n").getBytes("UTF-8"));
            fo.flush();
            try { fo.getFD().sync(); } catch (Throwable ignored) {}
            fo.close();
        } catch (Throwable t) {
            logTrace("! 写记录失败：" + t.getClass().getSimpleName());
        }
    }

    /** 把旧文件里已有的记录搬进新日志（只搬一次） */
    private void migrateHistLog() {
        try {
            java.io.File log = new java.io.File(getFilesDir(), HIST_LOG);
            if (log.exists() && log.length() > 4) return;
            java.util.ArrayList<JSONObject> all = new java.util.ArrayList<JSONObject>();
            for (String name : new String[]{"wb_chat_log.json", "wb_chat_log.bak", "wb_chat.json", HIST_LOG}) {
                try {
                    java.io.File f = new java.io.File(getFilesDir(), name);
                    if (!f.exists() || f.length() == 0) continue;
                    JSONArray arr = new JSONArray(readAll(new java.io.FileInputStream(f)));
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject o = arr.optJSONObject(i);
                        if (o == null) continue;
                        String role = o.optString("role", "");
                        if (!"user".equals(role) && !"assistant".equals(role)) continue;
                        String t = o.optString("text", "");
                        if (t.length() == 0) t = o.optString("content", "");
                        if (t == null || t.trim().length() == 0) continue;
                        JSONObject n = new JSONObject();
                        n.put("r", "user".equals(role) ? "user" : "assistant");
                        n.put("t", t);
                        n.put("ts", o.optLong("ts", 0));
                        all.add(n);
                    }
                } catch (Throwable ignored) {}
            }
            if (all.isEmpty()) return;
            java.io.FileOutputStream fo = new java.io.FileOutputStream(log, false);
            for (JSONObject o : all) fo.write((o.toString() + "\n").getBytes("UTF-8"));
            fo.flush();
            fo.close();
            logTrace("· 记录迁移：搬入 " + all.size() + " 条");
        } catch (Throwable ignored) {}
    }

    /** 读一份记录文件，返回规范化后的条目（坏行跳过） */
    private java.util.ArrayList<JSONObject> readOne(String name, int[] counter) {
        java.util.ArrayList<JSONObject> out = new java.util.ArrayList<JSONObject>();
        try {
            java.io.File f = new java.io.File(getFilesDir(), name);
            if (!f.exists() || f.length() < 3) return out;
            String raw = readAll(new java.io.FileInputStream(f));
            String lastRole = "";
            String lastText = "";
            long lastTs = 0;
            int good = 0;
            if (name.endsWith(".jsonl")) {
                for (String line : raw.split("\n")) {
                    String l = line.trim();
                    if (l.length() == 0) continue;
                    JSONObject o = null;
                    try { o = new JSONObject(l); } catch (Throwable t) {}
                    if (o == null) continue;
                    // 5.108：老条目没时间就沿用上一条的，绝不凭空造一个“未来时间”把整块挤到最后
                    JSONObject n = normEntry(o, lastTs > 0 ? lastTs : 1L);
                    if (n != null) {
                        long ts = n.optLong("ts", 0);
                        if (ts <= 0) n.put("ts", lastTs > 0 ? lastTs : 1L);
                        lastTs = n.optLong("ts", lastTs);
                        out.add(n);
                    }
                }
            } else {
                JSONArray arr = null;
                try { arr = new JSONArray(raw); } catch (Throwable t) {}
                if (arr != null) {
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject o = arr.optJSONObject(i);
                        if (o == null) continue;
                        JSONObject n = normEntry(o, 0);
                        if (n != null) out.add(n);
                    }
                }
            }
        } catch (Throwable ignored) {}
        if (counter != null) counter[0] = out.size();
        return out;
    }

    private JSONObject normEntry(JSONObject o, long fallbackTs) {
        try {
            String role = o.optString("r", o.optString("role", ""));
            if (!"user".equals(role) && !"assistant".equals(role)) return null;
            String text = o.optString("t", "");
            if (text.length() == 0) text = o.optString("text", "");
            if (text.length() == 0) text = o.optString("content", "");
            String media = o.optString("m", o.optString("media", ""));
            if (text.trim().length() == 0 && media.length() <= 1) return null;
            JSONObject n = new JSONObject();
            n.put("r", "user".equals(role) ? "user" : "assistant");
            n.put("t", text);
            if (media.length() > 1) n.put("m", media);
            if (o.optBoolean("v", o.optBoolean("video", false))) n.put("v", true);
            long ts = o.optLong("ts", 0);
            n.put("ts", ts > 0 ? ts : fallbackTs);
            String sid = o.optString("s", "");
            if (sid.length() > 0) n.put("s", sid);
            return n;
        } catch (Throwable t) {
            return null;
        }
    }

    /** 5.91：几个来源一起看，谁条数多就用谁，别信某一个文件 */
    private boolean restoreFromHistoryLog() {
        try {
            // 每次启动先把整份记录抄一份当备份，多一层保险
            try {
                java.io.File log = new java.io.File(getFilesDir(), HIST_LOG);
                if (log.exists() && log.length() > 4) {
                    java.io.File bak = new java.io.File(getFilesDir(), HIST_LOG + ".bak");
                    java.io.FileInputStream in = new java.io.FileInputStream(log);
                    java.io.FileOutputStream out = new java.io.FileOutputStream(bak, false);
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    in.close(); out.flush(); out.close();
                }
            } catch (Throwable ignored) {}
            migrateHistLog();
            String curSid = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("wb_cur_sess", "");
            if (curSid == null) curSid = "";
            String[] names = {"wb_history.jsonl", "wb_history.jsonl.bak",
                    "wb_chat_log.json", "wb_chat_log.bak", "wb_chat.json"};
            java.util.ArrayList<java.util.ArrayList<JSONObject>> srcs = new java.util.ArrayList<java.util.ArrayList<JSONObject>>();
            StringBuilder sb = new StringBuilder("· 源统计：");
            int best = -1;
            int bestIdx = -1;
            for (int i = 0; i < names.length; i++) {
                int[] c = new int[1];
                java.util.ArrayList<JSONObject> l = readOne(names[i], c);
                srcs.add(l);
                sb.append(names[i]).append("=").append(l.size()).append("  ");
                if (l.size() > best) { best = l.size(); bestIdx = i; }
            }
            // 当前会话文件里也有一份
            java.util.ArrayList<JSONObject> sess = readSessionEntries();
            srcs.add(sess);
            sb.append("会话文件=").append(sess.size());
            if (sess.size() > best) { best = sess.size(); bestIdx = srcs.size() - 1; }
            logTrace(sb.toString());
            if (best <= 0) return false;
            // 5.96：鱼鱼只有一页聊天，就按“一整条线”来，不再按会话切开
            java.util.ArrayList<JSONObject> own = new java.util.ArrayList<JSONObject>();
            for (JSONObject o : srcs.get(bestIdx)) {
                String sid = o.optString("s", "");
                if (sid.length() == 0 || curSid.length() == 0 || sid.equals(curSid)) own.add(o);
            }
            if (own.size() >= 20) {
                srcs.set(bestIdx, own);
            } else {
                // 当前这页几乎是空的：说明历史在同一条线的另一页上，直接接着用
                for (JSONObject o : srcs.get(bestIdx)) {
                    String sid = o.optString("s", "");
                    if (sid.length() > 0) {
                        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                                .putString("wb_cur_sess", sid).apply();
                        curSessId = sid;
                        break;
                    }
                }
            }
            java.util.ArrayList<JSONObject> merged = new java.util.ArrayList<JSONObject>(srcs.get(bestIdx));
            java.util.HashSet<String> seen = new java.util.HashSet<String>();
            for (JSONObject o : merged) seen.add(o.optString("r") + "\u0001" + o.optString("t"));
            for (java.util.ArrayList<JSONObject> l : srcs) {
                for (JSONObject o : l) {
                    String k = o.optString("r") + "\u0001" + o.optString("t");
                    if (seen.contains(k)) continue;
                    seen.add(k);
                    merged.add(o);
                }
            }
            // 同一句话紧挨着重复的只留一条（老版本重复铺过）
            java.util.ArrayList<JSONObject> list = new java.util.ArrayList<JSONObject>();
            String lastRole = "";
            String lastText = "";
            for (JSONObject o : merged) {
                String r = o.optString("r");
                String t = o.optString("t");
                if (r.equals(lastRole) && t.equals(lastText) && t.trim().length() > 0) continue;
                lastRole = r;
                lastText = t;
                list.add(o);
            }
            // 5.105：按每条记录自己的时间排回去，别让“我的几句”和“鱼鱼的几句”分块堆在一起
            try {
                java.util.Collections.sort(list, new java.util.Comparator<JSONObject>() {
                    @Override
                    public int compare(JSONObject a, JSONObject b) {
                        long ta = a.optLong("ts", 0);
                        long tb = b.optLong("ts", 0);
                        if (ta <= 0 && tb <= 0) return 0;
                        if (ta <= 0) return -1;
                        if (tb <= 0) return 1;
                        return ta < tb ? -1 : (ta == tb ? 0 : 1);
                    }
                });
            } catch (Throwable ignored) {}
            // 5.148：回答按 qid 贴回它那句问题后面，顺序彻底不再依赖时间
            try {
                java.util.HashMap<String, Integer> qidPos = new java.util.HashMap<String, Integer>();
                for (int x = 0; x < list.size(); x++) {
                    String qid = list.get(x).optString("x", "");
                    if (qid.length() > 0) qidPos.put(qid, x);
                }
                java.util.ArrayList<JSONObject> ordered = new java.util.ArrayList<JSONObject>();
                java.util.HashSet<Integer> used = new java.util.HashSet<Integer>();
                for (int x = 0; x < list.size(); x++) {
                    JSONObject o = list.get(x);
                    if ("user".equals(o.optString("r"))) {
                        ordered.add(o);
                        used.add(x);
                        String qid = o.optString("x", "");
                        if (qid.length() > 0) {
                            for (int y = 0; y < list.size(); y++) {
                                JSONObject a = list.get(y);
                                if (used.contains(y)) continue;
                                if (!"assistant".equals(a.optString("r"))) continue;
                                if (qid.equals(a.optString("q", ""))) {
                                    ordered.add(a);
                                    used.add(y);
                                }
                            }
                        }
                    }
                }
                for (int x = 0; x < list.size(); x++) if (!used.contains(x)) ordered.add(list.get(x));
                list = ordered;
            } catch (Throwable ignored) {}
            // 5.146：同一条回答被重复记进来多次（旧版本重画时写过两遍），只留第一次
            try {
                java.util.HashSet<String> seenA = new java.util.HashSet<String>();
                java.util.ArrayList<JSONObject> dedup = new java.util.ArrayList<JSONObject>();
                for (JSONObject o : list) {
                    if ("assistant".equals(o.optString("r"))) {
                        String t = o.optString("t", "").trim();
                        if (t.length() > 0 && seenA.contains(t)) continue;
                        if (t.length() > 0) seenA.add(t);
                    }
                    dedup.add(o);
                }
                list = dedup;
            } catch (Throwable ignored) {}
            // 5.108：老数据里「我连着几句」「鱼鱼连着几句」的整块，按一问一答重新拆开
            try {
                int i = 0;
                while (i < list.size()) {
                    if (!"user".equals(list.get(i).optString("r"))) { i++; continue; }
                    int uEnd = i;
                    while (uEnd < list.size() && "user".equals(list.get(uEnd).optString("r"))) uEnd++;
                    int aEnd = uEnd;
                    while (aEnd < list.size() && "assistant".equals(list.get(aEnd).optString("r"))) aEnd++;
                    int un = uEnd - i, an = aEnd - uEnd;
                    boolean sameMoment = true;
                    if (un >= 2 && un == an) {
                        // 5.146：只有当“问”和“答”时间挨得很近才认为是一一对应；
                        // 时间差太大说明是旧回答串进来了，不许硬配对（会把答非所问的内容贴到新问题下面）
                        for (int x = 0; x < un && sameMoment; x++) {
                            long tu = list.get(i + x).optLong("ts", 0);
                            long ta = list.get(uEnd + x).optLong("ts", 0);
                            if (tu > 0 && ta > 0 && Math.abs(ta - tu) > 180000L) sameMoment = false;
                        }
                    }
                    if (un >= 2 && un == an && sameMoment) {
                        java.util.ArrayList<JSONObject> us = new java.util.ArrayList<JSONObject>();
                        java.util.ArrayList<JSONObject> as = new java.util.ArrayList<JSONObject>();
                        for (int x = i; x < uEnd; x++) us.add(list.get(x));
                        for (int x = uEnd; x < aEnd; x++) as.add(list.get(x));
                        int w = 0;
                        for (int x = 0; x < un; x++) {
                            list.set(i + w++, us.get(x));
                            list.set(i + w++, as.get(x));
                        }
                        i = aEnd;
                    } else {
                        i = aEnd;
                    }
                }
            } catch (Throwable ignored) {}
            restoring = true;
            allowWipe = true; try { wipeChat("重建/新页"); } finally { allowWipe = false; }
            int begin = Math.max(0, list.size() - 300);
            for (int i = begin; i < list.size(); i++) {
                JSONObject o = list.get(i);
                boolean mine = "user".equals(o.optString("r"));
                String text = o.optString("t", "");
                String media = o.optString("m", "");
                boolean video = o.optBoolean("v", false);
                boolean hasMedia = media.length() > 1 && new java.io.File(media).exists();
                if (hasMedia) {
                    addMediaBubble(text, android.net.Uri.fromFile(new java.io.File(media)),
                            video, new java.io.File(media).getName(), mine);
                } else {
                    addBubble(mine ? "我" : "鱼鱼", text, mine);
                }
            }
            restoring = false;
            bubblesRestored = true;
            chatLogLoaded = true;
            chatLog = new JSONArray();
            for (JSONObject o : list) {
                JSONObject c = new JSONObject();
                c.put("role", o.optString("r"));
                c.put("text", o.optString("t", ""));
                if (o.optString("m", "").length() > 1) c.put("media", o.optString("m", ""));
                if (o.optBoolean("v", false)) c.put("video", true);
                chatLog.put(c);
            }
            if (history.length() < 2) {
                for (JSONObject o : list) {
                    if (o.optString("t", "").trim().length() == 0) continue;
                    JSONObject m = new JSONObject();
                    m.put("role", o.optString("r"));
                    m.put("content", o.optString("t", ""));
                    history.put(m);
                }
            }
            logTrace("· 记录恢复：" + list.size() + " 条（铺了 " + (list.size() - begin) + " 条）");
            return true;
        } catch (Throwable t) {
            restoring = false;
            logTrace("! 记录恢复出错：" + t.getClass().getSimpleName() + " " + t.getMessage());
            return false;
        }
    }

    /** 当前会话文件里的 hist */
    private java.util.ArrayList<JSONObject> readSessionEntries() {
        java.util.ArrayList<JSONObject> out = new java.util.ArrayList<JSONObject>();
        try {
            String id = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("wb_cur_sess", "");
            if (id == null || id.length() == 0) return out;
            java.io.File f = new java.io.File(sessDir(), id + ".json");
            if (!f.exists()) return out;
            JSONObject o = new JSONObject(readAll(new java.io.FileInputStream(f)));
            JSONArray hist = o.optJSONArray("hist");
            if (hist == null) return out;
            for (int i = 0; i < hist.length(); i++) {
                JSONObject h = hist.optJSONObject(i);
                if (h == null) continue;
                JSONObject n = normEntry(h, 0);
                if (n != null) out.add(n);
            }
        } catch (Throwable ignored) {}
        return out;
    }

    /** 5.89：一键找回——把聊天记录文件、备份、各会话文件里的话合起来重新铺一遍 */
    private void recoverChatLog() {
        try {
            java.util.LinkedHashMap<String, JSONObject> uniq =
                    new java.util.LinkedHashMap<String, JSONObject>();
            java.util.List<JSONArray> srcs = new java.util.ArrayList<JSONArray>();
            for (String name : new String[]{"wb_chat_log.bak", "wb_chat_log.json"}) {
                try {
                    java.io.File f = new java.io.File(getFilesDir(), name);
                    if (!f.exists() || f.length() == 0) continue;
                    srcs.add(new JSONArray(readAll(new java.io.FileInputStream(f))));
                } catch (Throwable ignored) {}
            }
            java.io.File[] fs = sessDir().listFiles();
            if (fs != null) {
                java.util.Arrays.sort(fs, new java.util.Comparator<java.io.File>() {
                    @Override
                    public int compare(java.io.File a, java.io.File b) {
                        return Long.compare(a.lastModified(), b.lastModified());
                    }
                });
                for (java.io.File f : fs) {
                    if (!f.isFile() || !f.getName().endsWith(".json")) continue;
                    try {
                        JSONArray h = new JSONObject(readAll(new java.io.FileInputStream(f)))
                                .optJSONArray("hist");
                        if (h != null) srcs.add(h);
                    } catch (Throwable ignored) {}
                }
            }
            for (JSONArray arr : srcs) {
                if (arr == null) continue;
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    String role = o.optString("role", "");
                    if (!"user".equals(role) && !"assistant".equals(role)) continue;
                    String t = o.optString("text", "");
                    if (t.length() == 0) t = o.optString("content", "");
                    if (t == null || t.trim().length() == 0) continue;
                    JSONObject n = new JSONObject();
                    n.put("role", role);
                    n.put("text", t);
                    n.put("ts", o.optLong("ts", 0));
                    String key = role + "|" + t.trim();
                    if (!uniq.containsKey(key)) uniq.put(key, n);
                }
            }
            if (uniq.isEmpty()) {
                Toast.makeText(this, "没找到可恢复的记录", Toast.LENGTH_SHORT).show();
                return;
            }
            final JSONArray merged = new JSONArray();
            for (JSONObject o : uniq.values()) merged.put(o);
            restoring = true;
            allowWipe = true; try { wipeChat("重建/新页"); } finally { allowWipe = false; }
            int begin = Math.max(0, merged.length() - 400);
            for (int i = begin; i < merged.length(); i++) {
                JSONObject o = merged.optJSONObject(i);
                if (o == null) continue;
                boolean mine = "user".equals(o.optString("role", ""));
                addBubble(mine ? "我" : "鱼鱼", o.optString("text", ""), mine);
            }
            restoring = false;
            bubblesRestored = true;
            chatLog = merged;
            chatLogLoaded = true;
            saveChatLog();
            logTrace("· 找回：合并出 " + merged.length() + " 条");
            Toast.makeText(this, "找回 " + merged.length() + " 条记录", Toast.LENGTH_SHORT).show();
        } catch (Throwable t) {
            restoring = false;
            Toast.makeText(this, "找回失败：" + t.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    /** 5.89：内存记录没加载过就先从磁盘读回，绝不拿空数组去覆盖全量记录 */
    private void ensureChatLogLoaded() {
        if (chatLogLoaded) return;
        for (String name : new String[]{"wb_chat_log.json", "wb_chat_log.bak"}) {
            try {
                java.io.File old = new java.io.File(getFilesDir(), name);
                if (!old.exists() || old.length() == 0) continue;
                JSONArray arr = new JSONArray(readAll(new java.io.FileInputStream(old)));
                if (arr.length() > 0) {
                    chatLog = arr;
                    chatLogLoaded = true;
                    return;
                }
            } catch (Throwable ignored) {}
        }
        chatLogLoaded = true;
    }

    /** 磁盘上现在有多少条记录（读不出来就是 -1） */
    /** 追加日志里有多少条（只数换行，便宜） */
    private int histLogCount() {
        try {
            java.io.File f = new java.io.File(getFilesDir(), HIST_LOG);
            if (!f.exists() || f.length() < 3) return -1;
            java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(
                    new java.io.FileInputStream(f), "UTF-8"));
            int n = 0;
            String l;
            while ((l = r.readLine()) != null) if (l.trim().length() > 2) n++;
            r.close();
            return n;
        } catch (Throwable t) {
            return -1;
        }
    }

    private int diskChatLogCount() {
        for (String name : new String[]{"wb_chat_log.json", "wb_chat_log.bak"}) {
            try {
                java.io.File f = new java.io.File(getFilesDir(), name);
                if (!f.exists() || f.length() == 0) continue;
                JSONArray arr = new JSONArray(readAll(new java.io.FileInputStream(f)));
                return arr.length();
            } catch (Throwable ignored) {}
        }
        return -1;
    }

    /** 5.87：删/撤销记录后把内存里的聊天记录整份落盘（原子替换 + 备份） */
    private void saveChatLog() {
        try {
            if (restoring) return;
            ensureChatLogLoaded();
            // 5.89：内存比磁盘少一大截，说明加载出过岔子——宁可这次不写，也不让记录变少
            int disk = diskChatLogCount();
            int diskLog = histLogCount();
            if (diskLog > disk) disk = diskLog;
            if (disk > 0 && chatLog.length() < disk - 1) {
                logTrace("· 记录异常：内存 " + chatLog.length() + " 条 < 磁盘 " + disk + " 条，这次不写盘");
                ensureReloadChatLog();
                return;
            }
            java.io.File f = new java.io.File(getFilesDir(), "wb_chat_log.json");
            java.io.File tmp = new java.io.File(getFilesDir(), "wb_chat_log.tmp");
            byte[] data = chatLog.toString().getBytes("UTF-8");
            java.io.FileOutputStream fo = new java.io.FileOutputStream(tmp, false);
            fo.write(data);
            fo.flush();
            fo.close();
            if (f.exists() && f.length() > 0) {
                java.io.File bak = new java.io.File(getFilesDir(), "wb_chat_log.bak");
                try {
                    java.io.FileInputStream bin = new java.io.FileInputStream(f);
                    java.io.FileOutputStream bout = new java.io.FileOutputStream(bak, false);
                    byte[] b = new byte[4096];
                    int n;
                    while ((n = bin.read(b)) > 0) bout.write(b, 0, n);
                    bin.close(); bout.flush(); bout.close();
                } catch (Throwable ignored) {}
            }
            if (!tmp.renameTo(f)) {
                java.io.FileOutputStream fa = new java.io.FileOutputStream(f, false);
                fa.write(data);
                fa.flush();
                fa.close();
            }
            chatLogLoaded = true;
        } catch (Throwable ignored) {}
    }

    private void chatLogAdd(String role, String text, String media, boolean video) {
        if (restoring) return;
        try {
            ensureChatLogLoaded();
            if (!chatLogLoaded) {
                chatLogLoaded = true;
                for (String name : new String[]{"wb_chat_log.json", "wb_chat_log.bak"}) {
                    try {
                        java.io.File old = new java.io.File(getFilesDir(), name);
                        if (!old.exists() || old.length() == 0) continue;
                        JSONArray arr = new JSONArray(readAll(new java.io.FileInputStream(old)));
                        if (arr.length() > 0) {
                            chatLog = arr;
                            break;
                        }
                    } catch (Throwable ignored) {}
                }
            }
            if (chatLog.length() == 0) {
                // 内存空但磁盘有记录：先读回来，绝不整份覆盖
                for (String name : new String[]{"wb_chat_log.json", "wb_chat_log.bak"}) {
                    try {
                        java.io.File old = new java.io.File(getFilesDir(), name);
                        if (!old.exists() || old.length() == 0) continue;
                        JSONArray arr = new JSONArray(readAll(new java.io.FileInputStream(old)));
                        if (arr.length() > 0) { chatLog = arr; break; }
                    } catch (Throwable ignored) {}
                }
            }
            JSONObject o = new JSONObject();
            o.put("role", role);
            o.put("text", text == null ? "" : text);
            if (media != null) o.put("media", media);
            if (video) o.put("video", true);
            chatLog.put(o);
            while (chatLog.length() > 800) chatLog.remove(0);
            java.io.File f = new java.io.File(getFilesDir(), "wb_chat_log.json");
            java.io.File tmp = new java.io.File(getFilesDir(), "wb_chat_log.tmp");
            byte[] data = chatLog.toString().getBytes("UTF-8");
            java.io.FileOutputStream fo = new java.io.FileOutputStream(tmp, false);
            fo.write(data);
            fo.flush();
            fo.close();
            // 先留一份完整备份，再原子替换，避免写到一半被杀导致记录全坏
            if (f.exists() && f.length() > 0) {
                java.io.File bak = new java.io.File(getFilesDir(), "wb_chat_log.bak");
                try {
                    java.io.FileInputStream bin = new java.io.FileInputStream(f);
                    java.io.FileOutputStream bout = new java.io.FileOutputStream(bak, false);
                    byte[] b = new byte[4096];
                    int n;
                    while ((n = bin.read(b)) > 0) bout.write(b, 0, n);
                    bin.close(); bout.flush(); bout.close();
                } catch (Throwable ignored) {}
            }
            if (!tmp.renameTo(f)) {
                java.io.FileOutputStream fa2 = new java.io.FileOutputStream(f, false);
                fa2.write(data);
                fa2.flush();
                fa2.close();
            }
        } catch (Throwable ignored) {}
    }

    /** 把图片存到本地，保证重启后还能看 */
    private String persistMedia(android.net.Uri uri) {
        try {
            android.graphics.Bitmap bm = decode(uri,
                    (int) (getResources().getDisplayMetrics().widthPixels * 1.2f));
            if (bm == null) return null;
            java.io.File dir = new java.io.File(getFilesDir(), "chat_media");
            dir.mkdirs();
            java.io.File out = new java.io.File(dir, "img_" + System.currentTimeMillis() + ".jpg");
            java.io.FileOutputStream fos = new java.io.FileOutputStream(out);
            bm.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, fos);
            fos.flush();
            fos.close();
            return out.getAbsolutePath();
        } catch (Throwable t) {
            return null;
        }
    }

    /** 气泡里的文字都能长按复制 */
    private void attachCopy(View v) {
        if (v instanceof TextView) {
            ((TextView) v).setTextIsSelectable(true);
            return;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) attachCopy(g.getChildAt(i));
        }
    }

    /** 引擎的图真存在，但回复里那条路径常被截断/写错；退一步找它最近生成的那张图 */
    private java.io.File newestEngineImage() {
        try {
            java.io.File home = com.dsha.petfloat.LocalEngine.get(this).dshHomeDir();
            java.util.ArrayList<java.io.File> q = new java.util.ArrayList<java.io.File>();
            java.io.File a1 = new java.io.File(home, "attachments");
            java.io.File a2 = new java.io.File(new java.io.File(home, "root/.dsh"), "attachments");
            if (a1.exists()) q.add(a1);
            if (a2.exists()) q.add(a2);
            long now = System.currentTimeMillis();
            java.io.File best = null;
            long bestT = 0;
            int guard = 0;
            for (int i = 0; i < q.size() && guard < 3000; i++, guard++) {
                java.io.File dir = q.get(i);
                java.io.File[] kids = dir.listFiles();
                if (kids == null) continue;
                for (java.io.File k : kids) {
                    if (k == null) continue;
                    if (k.isDirectory()) {
                        if (q.size() < 5000) q.add(k);
                        continue;
                    }
                    String low = k.getName().toLowerCase();
                    if (!(low.endsWith(".png") || low.endsWith(".jpg")
                            || low.endsWith(".jpeg") || low.endsWith(".webp"))) continue;
                    long t = k.lastModified();
                    if (now - t > 20 * 60 * 1000L) continue;
                    if (t > bestT) {
                        bestT = t;
                        best = k;
                    }
                }
            }
            return best;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 引擎给的图打不开时，直接发她自己那张立绘，别让用户看到坏链接 */
    private void sendLocalLook() {
        try {
            // 先试引擎刚画出来的那张（真图优先），实在没有才用自带立绘
            java.io.File nb = newestEngineImage();
            if (nb != null && nb.length() > 5 * 1024) {
                addMediaBubble("", android.net.Uri.fromFile(nb), false, nb.getName(), false);
                return;
            }
            java.io.InputStream in = getAssets().open("char_full.png");
            java.io.File dir = workDir();
            dir.mkdirs();
            java.io.File out = new java.io.File(dir, "look_self.png");
            java.io.FileOutputStream fos = new java.io.FileOutputStream(out, false);
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0) fos.write(b, 0, n);
            in.close(); fos.flush(); fos.close();
            addMediaBubble("（这是我本来的样子）", android.net.Uri.fromFile(out), false, "look_self.png", false);
        } catch (Throwable ignored) {}
    }

    /** 去掉引擎爱夹带的 HTML 标签、打不开的引擎内部图片链接 */
    private String sanitizeReply(String t) {
        if (t == null) return "";
        String r = t;
        r = r.replaceAll("(?is)</p\\s*>", "\n").replaceAll("(?is)<p[^>]*>", "");
        r = r.replaceAll("(?is)<br\\s*/?>", "\n");
        r = r.replaceAll("(?is)<[^>]{1,60}>", "");
        boolean hadEngineImg = r.contains(".dsh/attachments");
        r = r.replaceAll("!\\[[^\\]]*\\]\\([^)]*\\.dsh/attachments[^)]*\\)", "");
        r = r.replaceAll("\\[[^\\]]*\\]\\([^)]*\\.dsh/attachments[^)]*\\)", "");
        r = r.replaceAll("\\(?[^\\s)]*\\.dsh/attachments[^)\\s]*\\)?", "");
        r = r.replace("要是还显示不出来，我换个法子再发你。", "");

        // 5.88：只摘掉甩锅的那半句，不再整行删——之前整行删会把整条回答删成空气
        r = r.replace("发文件老是显示不出来", "").replace("你往上翻到你自己那条消息", "")
                .replace("长按就能保存", "").replace("我这边发文件老是显示不出来", "")
                .replace("你往上翻", "").replace("昨晚发我的那张", "").replace("昨晚给我的那张", "")
                .replace("我这边发不出", "").replace("文件发不出来", "");
        r = r.replace("（图）", "").replace("（画好了）", "");
        r = r.replaceAll("(?m)^[ \\t]+$", "");
        r = r.replaceAll("\\n{3,}", "\n\n");
        if (hadEngineImg) logTrace("· 引擎给了打不开的图片链接，已换成自己本尊照");
        return r.trim();
    }

    private String lastBubbleText = "";
    private String lastBubbleRole = "";
    private long lastBubbleAt = 0;

    private boolean allowWipe = false;
    private long lastDiagAt = 0L;

    /** 5.156：只有用户真的点了“新会话/清空/切换会话”才允许抹掉聊天区，其它情况一律拒掉并记日志 */
    private void wipeChat(String why) {
        if (!allowWipe) {
            logTrace("! 拦下一次意外清空聊天区：" + why);
            return;
        }
        logTrace("· 清空聊天区（" + why + "）");
        try { msgBox.removeAllViews(); } catch (Throwable ignored) {}
    }

    /** 5.156：每轮结束在聊天区留一行浅灰小字，让“到底有没有生成”一眼可见 */
    private void addDiagLine(final String text) {
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
            runOnUiThread(new Runnable() {
                @Override public void run() { addDiagLine(text); }
            });
            return;
        }
        try {
            View old = msgBox.findViewWithTag("diag");
            if (old != null) msgBox.removeView(old);
            TextView tv = new TextView(this);
            tv.setText(text);
            tv.setTextColor(0x8895A3B5);
            tv.setTextSize(10.5f);
            tv.setPadding(dp(2), dp(6), dp(2), dp(2));
            tv.setTag("diag");
            msgBox.addView(tv);
        } catch (Throwable ignored) {}
    }

    /** 5.154：把一段回答无条件钉到聊天区——所有去重、清理、恢复逻辑都绕过去 */
    private void forceShowAnswer(final String textIn) {
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
            runOnUiThread(new Runnable() {
                @Override public void run() { forceShowAnswer(textIn); }
            });
            return;
        }
        String text = textIn;
        if (text == null || text.trim().length() == 0) text = "（这一条内容是空的）";
        try {
            int before = msgBox.getChildCount();
            addBubble("鱼鱼", text, false, true);
            if (msgBox.getChildCount() > before) return;   // 正常落地了
            logTrace("! 回答没落地（气泡数没变），改用裸写");
        } catch (Throwable t) {
            try { logTrace("! 回答落地出错：" + t.getClass().getSimpleName()); } catch (Throwable ignored) {}
        }
        // 兜底：完全绕开 addBubble，直接把文字贴进聊天区
        try {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.START);
            row.setPadding(0, dp(6), 0, dp(6));
            View av = avatarFor(false);
            LinearLayout.LayoutParams avLp = new LinearLayout.LayoutParams(dp(30), dp(30));
            avLp.rightMargin = dp(8);
            row.addView(av, avLp);
            TextView tv = new TextView(this);
            tv.setText(renderMarkdown(text));
            tv.setTextColor(0xFF1E2733);
            tv.setTextSize(15f);
            tv.setLineSpacing(dp(5), 1f);
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(14));
            bg.setColor(0xF7FFFFFF);
            bg.setStroke(dp(1), 0x0F202F3F);
            tv.setBackground(bg);
            tv.setPadding(dp(13), dp(11), dp(13), dp(11));
            tv.setMaxWidth((int) (getResources().getDisplayMetrics().widthPixels * 0.84f));
            row.addView(tv);
            msgBox.addView(row);
            try { histLogAdd("assistant", text, null, false); } catch (Throwable ignored) {}
            scroll.post(new Runnable() {
                @Override public void run() { scroll.fullScroll(View.FOCUS_DOWN); }
            });
        } catch (Throwable t) {
            try { logTrace("! 裸写也失败：" + t.getClass().getSimpleName()); } catch (Throwable ignored) {}
        }
    }

    private void addBubble(String who, String text, boolean mine) {
        addBubble(who, text, mine, false);
    }

    private void addBubble(final String who, final String textIn, final boolean mine, final boolean force) {
        // 5.91：不管谁在哪个线程调，一律挪到主线程再加，避免半途崩掉把气泡丢在后台
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() { addBubble(who, textIn, mine, force); }
            });
            return;
        }
        String text = textIn;
        String raw = text;
        try { text = sanitizeReply(text); } catch (Throwable ignored) {}
        // 5.88：洗干净后不能把一条话洗成空气；洗没了就退回原文，再没有就给一句兜底
        if (text == null || text.trim().length() == 0) {
            if (raw != null && raw.trim().length() > 0) text = raw.trim();
            else text = "（这条没说出来，再发一次试试）";
        }
        // 同一句话连续重复（重复渲染/重复发送）只留一条，窗口缩到 2 秒，避免把真回答吞掉
        try {
            if (!force) {
                String role = mine ? "user" : "assistant";
                if (text.length() > 0 && role.equals(lastBubbleRole)
                        && text.equals(lastBubbleText)
                        && System.currentTimeMillis() - lastBubbleAt < 2000) {
                    logTrace("· 跳过一条重复气泡（" + text.length() + " 字）");
                    return;
                }
            }
            lastBubbleRole = mine ? "user" : "assistant";
            lastBubbleText = text;
            lastBubbleAt = System.currentTimeMillis();
        } catch (Throwable ignored) {}
        // 5.153：只有普通流式气泡才做 qid 去重；最终回答/报错(force=true)必须落地，
        // 绝不能因为 qid 串台把一整段回答 return 掉（用户看到的就是“回答闪一下消失”）。
        if (!mine && !force) {
            try {
                if (answeredQids.contains(pendingQid) && pendingQid.length() > 0) {
                    logTrace("· 丢掉一条迟到的重复流式气泡");
                    return;
                }
                if (pendingQid.length() > 0) answeredQids.add(pendingQid);
            } catch (Throwable ignored) {}
        }
        if (!mine) logTrace("· 气泡 鱼鱼 " + text.length() + " 字");
        histLogAdd(mine ? "user" : "assistant", text, null, false);
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(0, dp(9), 0, dp(9));

        if (mine) {
            TextView tv = new TextView(this);
            tv.setText(text);
            tv.setTextColor(0xFF1B3A66);
            tv.setTextSize(15f);
            tv.setLineSpacing(dp(4), 1f);
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(dp(18));
            g.setColor(0xFFDCE9FE);
            g.setStroke(dp(1), 0x142C6BE0);
            tv.setBackground(g);
            tv.setPadding(dp(15), dp(11), dp(15), dp(11));
            int maxW = (int) (getResources().getDisplayMetrics().widthPixels * 0.80f);
            tv.setMaxWidth(maxW);

            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.TOP | Gravity.END);
            row.addView(tv, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            // 5.101：自己说的话旁边也挂自己的头像
            View av = avatarFor(true);
            LinearLayout.LayoutParams avp = new LinearLayout.LayoutParams(dp(30), dp(30));
            avp.leftMargin = dp(8);
            row.addView(av, avp);
            wrap.addView(row);

            TextView ts = new TextView(this);
            ts.setText(new SimpleDateFormat("HH:mm", Locale.CHINA).format(new Date()));
            ts.setTextColor(0xFFAEB8C6);
            ts.setTextSize(10f);
            ts.setGravity(Gravity.END);
            ts.setPadding(0, dp(4), dp(4), 0);
            wrap.addView(ts);
        } else {
            if (pendingMeta != null) {
                final TextView meta = new TextView(this);
                meta.setText("已完成 · " + pendingMeta + "  ⌄");
                meta.setTextColor(0xFF9AA5B4);
                meta.setTextSize(11f);
                meta.setPadding(0, 0, 0, dp(6));
                wrap.addView(meta);
                // 5.86：点一下能看到这一轮引擎到底干了什么，不用切到轨迹页
                final java.util.ArrayList<String> snap =
                        new java.util.ArrayList<String>(turnSteps);
                if (snap.size() > 0) {
                    final TextView stepView = new TextView(this);
                    stepView.setText(joinTurnSteps(snap));
                    stepView.setTextColor(0xFF7C8AA0);
                    stepView.setTextSize(11f);
                    stepView.setLineSpacing(dp(3), 1f);
                    GradientDrawable sg = new GradientDrawable();
                    sg.setCornerRadius(dp(10));
                    sg.setColor(0xFFF4F6F9);
                    stepView.setBackground(sg);
                    stepView.setPadding(dp(10), dp(8), dp(10), dp(8));
                    stepView.setVisibility(View.GONE);
                    stepView.setTag("steps");
                    wrap.addView(stepView);
                    final String baseMeta = "已完成 · " + pendingMeta;
                    meta.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            boolean open = stepView.getVisibility() == View.VISIBLE;
                            stepView.setVisibility(open ? View.GONE : View.VISIBLE);
                            meta.setText(baseMeta + (open ? "  ⌄" : "  ⌃"));
                        }
                    });
                }
                pendingMeta = null;
            }
            TextView tv = new TextView(this);
            tv.setText(renderMarkdown(text));
            tv.setTextColor(0xFF1E2733);
            tv.setTextSize(15f);
            tv.setLineSpacing(dp(5), 1f);
            // 5.89：回答做成浅白圆角卡片，比裸文字更像成品
            GradientDrawable cardBg = new GradientDrawable();
            cardBg.setCornerRadius(dp(14));
            cardBg.setColor(0xF7FFFFFF);
            cardBg.setStroke(dp(1), 0x0F202F3F);
            tv.setBackground(cardBg);
            tv.setPadding(dp(13), dp(11), dp(13), dp(11));
            int cardMax = (int) (getResources().getDisplayMetrics().widthPixels * 0.84f);
            tv.setMaxWidth(cardMax);
            // 5.87：引擎给了推理过程就折成一块「思考」，不占地方
            try {
                String think = EngineClient.reasoningAcc;
                if (think != null && think.trim().length() > 0) {
                    final TextView th = new TextView(this);
                    th.setText("▸ 思考");
                    th.setTextSize(11f);
                    th.setTextColor(0xFF8E9AAA);
                    th.setPadding(dp(8), dp(5), dp(8), dp(5));
                    GradientDrawable tg = new GradientDrawable();
                    tg.setCornerRadius(dp(9));
                    tg.setColor(0xFFF1F4F8);
                    th.setBackground(tg);
                    LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    tp.bottomMargin = dp(6);
                    wrap.addView(th, tp);

                    final TextView body = new TextView(this);
                    body.setText(think.trim());
                    body.setTextSize(11.5f);
                    body.setTextColor(0xFF8E9AAA);
                    body.setLineSpacing(dp(3), 1f);
                    body.setPadding(dp(2), dp(4), dp(2), dp(4));
                    body.setVisibility(View.GONE);
                    wrap.addView(body);
                    th.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            boolean open = body.getVisibility() == View.VISIBLE;
                            body.setVisibility(open ? View.GONE : View.VISIBLE);
                            th.setText(open ? "▸ 思考" : "▾ 思考");
                        }
                    });
                }
            } catch (Throwable ignored) {}
            wrap.addView(tv);
            lastAssistantWrap = wrap;
            // 5.111：不再弹“复制/点赞/删掉”那排小图标，也不强推整条复制——
            // 长按气泡就是普通的选择文字，想复制哪句就拖哪句
            tv.setTextIsSelectable(true);

        }

        attachCopy(wrap);
        if (mine) {
            pendingQid = "q" + System.currentTimeMillis();
            lastUserLine = wrap;
            msgBox.addView(wrap);
        } else {
            // 5.101：鱼鱼的气泡左边挂头像，像真人聊天那样
            LinearLayout line = new LinearLayout(this);
            line.setOrientation(LinearLayout.HORIZONTAL);
            line.setGravity(Gravity.TOP);
            View av = avatarFor(false);
            LinearLayout.LayoutParams avp = new LinearLayout.LayoutParams(dp(30), dp(30));
            avp.rightMargin = dp(8);
            avp.topMargin = pendingMeta == null ? dp(9) : dp(27);
            line.addView(av, avp);
            line.addView(wrap, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            // 5.162：直接可见 + 一律接在最后。
            // 以前这里先 INVISIBLE 再 post 成 VISIBLE，post 若没跑到，气泡就"占着位置但永远不显字"，
            // 看起来就是"回答出现一下又没了"。
            line.setVisibility(View.VISIBLE);
            msgBox.addView(line);
        }
        scroll.post(new Runnable() {
            @Override
            public void run() { scroll.fullScroll(View.FOCUS_DOWN); }
        });
        scroll.postDelayed(new Runnable() {
            @Override
            public void run() { scroll.fullScroll(View.FOCUS_DOWN); }
        }, 120);
    }

    // ---------- 头像 ----------

    private String avUserPath() {
        return getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("av_user", "");
    }

    private String avFishPath() {
        return getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("av_fish", "");
    }

    /** 一个人头：设过图就显示图，没设就给个干净的默认块 */
    private static final java.util.HashMap<String, android.graphics.Bitmap> AV_CACHE =
            new java.util.HashMap<String, android.graphics.Bitmap>();

    /** 头像按 96px 解码并缓存，避免每次画气泡都重新读相册大图（读图慢就是我们看到“头像晚一步冒出来”的原因） */
    private android.graphics.Bitmap avatarBitmap(String path) {
        if (path == null || path.length() == 0) return null;
        android.graphics.Bitmap hit = AV_CACHE.get(path);
        if (hit != null && !hit.isRecycled()) return hit;
        try {
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeFile(path, o);
            int scale = 1;
            int small = Math.min(o.outWidth, o.outHeight);
            while (small / scale > 160) scale *= 2;
            android.graphics.BitmapFactory.Options o2 = new android.graphics.BitmapFactory.Options();
            o2.inSampleSize = scale;
            android.graphics.Bitmap bm = android.graphics.BitmapFactory.decodeFile(path, o2);
            if (bm != null) AV_CACHE.put(path, bm);
            return bm;
        } catch (Throwable t) {
            return null;
        }
    }

    /** 启动就把两个头像读进内存，第一条气泡就能直接带上头像 */
    private void warmAvatars() {
        try { avatarBitmap(avUserPath()); } catch (Throwable ignored) {}
        try { avatarBitmap(avFishPath()); } catch (Throwable ignored) {}
    }

    /** 5.107：头像文件万一没了，就用当初留下的备份还原，绝不让头像悄悄消失 */
    private android.graphics.Bitmap avatarBm(boolean mine) {
        android.graphics.Bitmap bm = null;
        try {
            String path = mine ? avUserPath() : avFishPath();
            if (path != null && path.length() > 0 && new java.io.File(path).exists()) bm = avatarBitmap(path);
            if (bm == null) {
                java.io.File f = new java.io.File(getFilesDir(), mine ? "av_user.png" : "av_fish.png");
                if (f.exists()) bm = avatarBitmap(f.getAbsolutePath());
            }
        } catch (Throwable ignored) {}
        if (bm != null) return bm;
        try {
            String key = mine ? "av_user_b64" : "av_fish_b64";
            String b64 = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(key, "");
            if (b64 == null || b64.length() < 20) return null;
            android.graphics.Bitmap hit = AV_CACHE.get(key);
            if (hit != null && !hit.isRecycled()) return hit;
            byte[] raw = android.util.Base64.decode(b64, android.util.Base64.DEFAULT);
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inSampleSize = 1;
            android.graphics.Bitmap b2 = android.graphics.BitmapFactory.decodeByteArray(raw, 0, raw.length, o);
            if (b2 != null) {
                AV_CACHE.put(key, b2);
                try {
                    java.io.File rf = new java.io.File(getFilesDir(), mine ? "av_user.png" : "av_fish.png");
                    if (!rf.exists()) {
                        java.io.FileOutputStream fo2 = new java.io.FileOutputStream(rf, false);
                        b2.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, fo2);
                        fo2.flush(); fo2.close();
                        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                                .putString(mine ? "av_user" : "av_fish", rf.getAbsolutePath()).apply();
                        AV_CACHE.put(rf.getAbsolutePath(), b2);
                    }
                } catch (Throwable ignored) {}
                return b2;
            }
        } catch (Throwable ignored) {}
        return null;
    }

    /** 选完图顺手留一份小备份（几百 KB 以内），下次文件没了也能自动长回来 */
    private void backupAvatar(boolean mine, java.io.File f) {
        try {
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeFile(f.getAbsolutePath(), o);
            int scale = 1;
            int small = Math.min(o.outWidth, o.outHeight);
            while (small / scale > 256) scale *= 2;
            android.graphics.BitmapFactory.Options o2 = new android.graphics.BitmapFactory.Options();
            o2.inSampleSize = scale;
            android.graphics.Bitmap bm = android.graphics.BitmapFactory.decodeFile(f.getAbsolutePath(), o2);
            if (bm == null) return;
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            bm.compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, bo);
            String b64 = android.util.Base64.encodeToString(bo.toByteArray(), android.util.Base64.NO_WRAP);
            getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putString(mine ? "av_user_b64" : "av_fish_b64", b64).apply();
            AV_CACHE.remove(mine ? "av_user_b64" : "av_fish_b64");
        } catch (Throwable ignored) {}
    }

    private String lastMediaSig = "";
    private long lastMediaAt = 0L;

    private View avatarFor(boolean mine) {
        int size = dp(30);
        String path = mine ? avUserPath() : avFishPath();
        android.graphics.Bitmap real = avatarBm(mine);
        if (real != null) {
            android.widget.ImageView iv = new android.widget.ImageView(this);
            iv.setImageBitmap(real);
            iv.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
            try {
                iv.setClipToOutline(true);
                iv.setOutlineProvider(new android.view.ViewOutlineProvider() {
                    @Override
                    public void getOutline(View v, android.graphics.Outline o) {
                        o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(9));
                    }
                });
            } catch (Throwable ignored) {}
            iv.setLayoutParams(new LinearLayout.LayoutParams(size, size));
            return iv;
        }
        TextView tv = new TextView(this);
        tv.setText(mine ? "阿" : "鱼");
        tv.setTextSize(13f);
        tv.setTextColor(mine ? 0xFF1F4E86 : 0xFF1F5FC0);
        tv.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(9));
        bg.setColor(mine ? 0xFFD8E5F8 : 0xFFDCEFFF);
        bg.setStroke(dp(1), 0x33202F3F);
        tv.setBackground(bg);
        tv.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        return tv;
    }

    /** 头像设置：两张都能自己换，换完立刻生效到新气泡 */
    private void showAvatarSheet() {
        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(10), dp(18), dp(6));

        TextView tip = new TextView(this);
        tip.setText("点一下从相册挑一张，方图最好看");
        tip.setTextColor(0xFF98A3B2);
        tip.setTextSize(11.5f);
        tip.setPadding(0, 0, 0, dp(8));
        box.addView(tip);

        TextView u = new TextView(this);
        u.setText("阿泽的头像");
        u.setTextSize(14f);
        u.setTextColor(0xFF22303F);
        u.setPadding(dp(10), dp(12), dp(10), dp(12));
        u.setText(avUserPath().length() > 0 ? "阿泽的头像（点一下换）" : "阿泽的头像（还没设）");
        u.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { pickAvatar(true); }
        });
        box.addView(u);

        TextView f = new TextView(this);
        f.setText(avFishPath().length() > 0 ? "鱼鱼的头像（点一下换）" : "鱼鱼的头像（还没设）");
        f.setTextSize(14f);
        f.setTextColor(0xFF22303F);
        f.setPadding(dp(10), dp(12), dp(10), dp(12));
        f.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { pickAvatar(false); }
        });
        box.addView(f);

        TextView reset = new TextView(this);
        reset.setText("都用默认的");
        reset.setTextSize(13f);
        reset.setTextColor(0xFF7C8AA0);
        reset.setPadding(dp(10), dp(10), dp(10), dp(12));
        reset.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                        .remove("av_user").remove("av_fish").apply();
                Toast.makeText(WorkbenchActivity.this, "已经换回默认头像", Toast.LENGTH_SHORT).show();

            }
        });
        box.addView(reset);

        new android.app.AlertDialog.Builder(this)
                .setTitle("头像设置")
                .setView(box)
                .setPositiveButton("好", null)
                .show();
    }

    private void pickAvatar(boolean mine) {
        try {
            android.content.Intent it = new android.content.Intent(
                    android.content.Intent.ACTION_PICK,
                    android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI);
            it.setType("image/*");
            startActivityForResult(it, mine ? 7001 : 7002);
        } catch (Throwable t) {
            Toast.makeText(this, "这台手机没开相册入口，换个方式再试", Toast.LENGTH_SHORT).show();
        }
    }


    /** 5.87：把 **加粗**、`代码`、- 列表、# 标题 简单渲染出来，别让人看到一堆符号 */
    private CharSequence renderMarkdown(String src) {
        if (src == null) return "";
        try {
            android.text.SpannableStringBuilder out = new android.text.SpannableStringBuilder();
            String[] lines = src.split("\n", -1);
            for (int i = 0; i < lines.length; i++) {
                String line = lines[i];
                String t = line.trim();
                // 标题：去掉 #，用加粗放大
                boolean isHead = t.startsWith("#");
                if (isHead) {
                    int k = 0;
                    while (k < t.length() && t.charAt(k) == '#') k++;
                    t = t.substring(k).trim();
                }
                // 列表：把 - * • 换成圆点
                boolean isBullet = t.startsWith("- ") || t.startsWith("* ") || t.startsWith("• ");
                if (isBullet) t = "· " + t.substring(2).trim();
                // 分隔线 --- 直接换成一条短横
                if (t.matches("^-{3,}$") || t.matches("^\\*{3,}$")) t = "———";
                int start = out.length();
                appendInline(out, t);
                if (isHead) out.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD),
                        start, out.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                if (i < lines.length - 1) out.append("\n");
            }
            return out;
        } catch (Throwable t) {
            return src;
        }
    }

    /** 处理一行里的 **加粗** 与 `代码` */
    private void appendInline(android.text.SpannableStringBuilder out, String line) {
        int i = 0;
        while (i < line.length()) {
            int b = line.indexOf("**", i);
            int c = line.indexOf('`', i);
            int pick = -1;
            boolean bold = false;
            if (b >= 0 && (c < 0 || b < c)) { pick = b; bold = true; }
            else if (c >= 0) { pick = c; }
            if (pick < 0) {
                out.append(line.substring(i));
                return;
            }
            out.append(line.substring(i, pick));
            if (bold) {
                int end = line.indexOf("**", pick + 2);
                if (end < 0) {
                    out.append(line.substring(pick));
                    return;
                }
                int s = out.length();
                out.append(line.substring(pick + 2, end));
                out.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD),
                        s, out.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                i = end + 2;
            } else {
                int end = line.indexOf('`', pick + 1);
                if (end < 0) {
                    out.append(line.substring(pick));
                    return;
                }
                int s = out.length();
                out.append(line.substring(pick + 1, end));
                out.setSpan(new android.text.style.BackgroundColorSpan(0x11202F3F),
                        s, out.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.setSpan(new android.text.style.TypefaceSpan("monospace"),
                        s, out.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                i = end + 1;
            }
        }
    }

    /** 长按气泡：复制、重来一版、删掉这条 */
    private void bubbleMenu(final String text, final LinearLayout wrap) {
        final String[] items = {"复制这条", "重来一版", "删掉这条"};
        new android.app.AlertDialog.Builder(this)
                .setItems(items, new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int which) {
                        if (which == 0) {
                            android.content.ClipboardManager cm = (android.content.ClipboardManager)
                                    getSystemService(Context.CLIPBOARD_SERVICE);
                            cm.setPrimaryClip(android.content.ClipData.newPlainText("鱼鱼", text));
                            Toast.makeText(WorkbenchActivity.this, "复制了", Toast.LENGTH_SHORT).show();
                        } else if (which == 1) {
                            redoThisTurn(wrap);
                        } else {
                            try { msgBox.removeView(wrap); } catch (Throwable ignored) {}
                            try {
                                if (chatLog.length() > 0) chatLog.remove(chatLog.length() - 1);
                                saveChatLog();
                            } catch (Throwable ignored) {}
                            Toast.makeText(WorkbenchActivity.this, "删掉了", Toast.LENGTH_SHORT).show();
                        }
                    }
                }).show();
    }

    /** 重来这一轮：撤掉这条回答，按同一个问题再问一次（不重复铺你的话） */
    private void redoThisTurn(LinearLayout wrap) {
        if (busy) {
            Toast.makeText(this, "等这一轮说完再重来～", Toast.LENGTH_SHORT).show();
            return;
        }
        String ask = lastUserText == null ? "" : lastUserText.trim();
        if (ask.length() == 0) {
            Toast.makeText(this, "没找到上一句问的是什么，直接再发一次吧", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            if (wrap != null) msgBox.removeView(wrap);
            // 撤掉最后一条助手的记录与历史，避免答案叠两份
            if (chatLog.length() > 0) {
                JSONObject o = chatLog.optJSONObject(chatLog.length() - 1);
                if (o != null && "assistant".equals(o.optString("role", ""))) chatLog.remove(chatLog.length() - 1);
            }
            if (history.length() > 0) {
                JSONObject o = history.optJSONObject(history.length() - 1);
                if (o != null && "assistant".equals(o.optString("role", ""))) history.remove(history.length() - 1);
            }
            saveChatLog();
            saveHistory();
        } catch (Throwable ignored) {}
        redoText = ask;
        try { sendNow(); } catch (Throwable t) {
            redoText = null;
            Toast.makeText(this, "重来失败，直接再发一次吧", Toast.LENGTH_SHORT).show();
        }
    }

    /** 步骤列表拼成一小段人话，去重、限长度 */
    private String joinTurnSteps(java.util.List<String> list) {
        java.util.LinkedHashSet<String> set = new java.util.LinkedHashSet<String>();
        for (String s : list) {
            if (s == null) continue;
            String t = s.trim();
            if (t.length() == 0) continue;
            if (t.startsWith("·") || t.startsWith("!")) continue;
            set.add(t.length() > 60 ? t.substring(0, 60) + "…" : t);
        }
        if (set.isEmpty()) return "这一轮没调用工具，直接想完就答了。";
        StringBuilder sb = new StringBuilder("这一轮她做了这些：\n");
        int i = 0;
        for (String s : set) {
            sb.append("· ").append(s).append("\n");
            if (++i >= 12) break;
        }
        return sb.toString().trim();
    }

    /** 空会话时的开场卡：鲸鱼、招呼、几个能点的建议 */
    private void addWelcomeCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(20), dp(18), dp(16));
        GradientDrawable cg = new GradientDrawable();
        cg.setCornerRadius(dp(18));
        cg.setColor(0xFFFFFFFF);
        cg.setStroke(dp(1), 0x12202F3F);
        card.setBackground(cg);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = dp(14);
        clp.bottomMargin = dp(8);

        android.widget.ImageView w = new android.widget.ImageView(this);
        try {
            java.io.InputStream is = getAssets().open("whale.png");
            w.setImageBitmap(android.graphics.BitmapFactory.decodeStream(is));
            is.close();
        } catch (Throwable ignored) {}
        w.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(dp(52), dp(52));
        wlp.bottomMargin = dp(10);
        card.addView(w, wlp);

        TextView h = new TextView(this);
        h.setText("阿泽，我在呢");
        h.setTextSize(17f);
        h.setTextColor(0xFF1B2838);
        h.setTypeface(null, android.graphics.Typeface.BOLD);
        card.addView(h);

        TextView sub = new TextView(this);
        sub.setText("想聊就聊，想让我干活直接说；要画图也行。");
        sub.setTextSize(12.5f);
        sub.setTextColor(0xFF8E9AAA);
        sub.setPadding(0, dp(6), 0, dp(12));
        card.addView(sub);

        String[] tips = new String[]{"把我形象图发给我", "为什么发不出图", "给我画一张穿jk的立绘"};
        for (String t : tips) {
            TextView chip = new TextView(this);
            chip.setText(t);
            chip.setTextSize(12.5f);
            chip.setTextColor(0xFF2C6BE0);
            GradientDrawable cbg2 = new GradientDrawable();
            cbg2.setCornerRadius(dp(12));
            cbg2.setColor(0xFFEFF4FE);
            chip.setBackground(cbg2);
            chip.setPadding(dp(12), dp(8), dp(12), dp(8));
            chip.setClickable(true);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    input.setText(chip.getText().toString());
                    input.setSelection(input.getText().length());
                }
            });
            LinearLayout.LayoutParams tipLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tipLp.topMargin = dp(6);
            card.addView(chip, tipLp);
        }
        msgBox.addView(card, clp);
    }

    private android.os.Handler typingTicker = null;
    private long typingStart = 0L;

    private void addTyping() {
        removeTyping();   // 5.152：永远只留一个“正在想”，不再叠成两三层
        LinearLayout line = new LinearLayout(this);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setGravity(Gravity.TOP);
        line.setTag("typing");
        View av = avatarFor(false);
        LinearLayout.LayoutParams avp = new LinearLayout.LayoutParams(dp(30), dp(30));
        avp.rightMargin = dp(8);
        line.addView(av, avp);
        TextView tv = new TextView(this);
        tv.setText("正在想…");
        tv.setTextColor(0xFF8A96A6);
        tv.setTextSize(14f);
        tv.setLineSpacing(dp(4), 1f);
        tv.setPadding(dp(13), dp(9), dp(14), dp(9));
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(16));
        g.setColor(0xFFFFFFFF);
        g.setStroke(dp(1), 0x14202F3F);
        tv.setBackground(g);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(9);
        line.addView(tv, tlp);
        msgBox.addView(line);
        scroll.post(new Runnable() {
            @Override
            public void run() {
                scroll.fullScroll(View.FOCUS_DOWN);
            }
        });
        // 5.152：每秒把“想了多久”写出来，卡住时也能一眼看出还在跑而不是死机
        try {
            typingStart = System.currentTimeMillis();
            final TextView tvT = tv;
            if (typingTicker != null) typingTicker.removeCallbacksAndMessages(null);
            typingTicker = new android.os.Handler(android.os.Looper.getMainLooper());
            typingTicker.postDelayed(new Runnable() {
                @Override public void run() {
                    try {
                        View still = msgBox.findViewWithTag("typing");
                        if (still == null) return;
                        long sec = (System.currentTimeMillis() - typingStart) / 1000L;
                        tvT.setText(sec < 3 ? "正在想…" : "正在想…（" + sec + " 秒）");
                        typingTicker.postDelayed(this, 1000L);
                    } catch (Throwable ignored) {}
                }
            }, 1000L);
        } catch (Throwable ignored) {}
    }

    private TextView footChip(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(0xFF7C8AA0);
        tv.setTextSize(10.5f);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(9), dp(6), dp(9), dp(6));
        tv.setClickable(true);
        return tv;
    }

    private View footDivider() {
        View v = new View(this);
        v.setBackgroundColor(0x14202F3F);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(1), dp(11));
        v.setLayoutParams(p);
        return v;
    }

    private void updateFoot() {
        try {
            getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putInt("wb_rounds", rounds).putLong("wb_tokens", totalTok)
                    .putLong("wb_u_prompt", uPrompt).putLong("wb_u_hit", uHit)
                    .putLong("wb_u_miss", uMiss).putLong("wb_u_comp", uComp)
                    .putLong("wb_stat_ms", statMs).putLong("wb_stat_ttft", statTtft)
                    .putLong("wb_stat_out", statOutTok).putInt("wb_steps", steps)
                    .putInt("wb_total_steps", totalSteps)
                    .putInt("wb_perm", permLvl).apply();
        } catch (Throwable ignored) {}
        if (chipStat != null) chipStat.setText("↺ " + rounds + " 轮 " + totalSteps + " 步");
        if (chipTok != null) chipTok.setText("▤ " + fmtTok(totalTok) + " tok");
        if (chipSpeed != null) {
            long span = statMs - statTtft;
            if (statOutTok > 0 && span > 200) {
                long tps = statOutTok * 1000 / span;
                chipSpeed.setText("⚡ " + Math.max(1, tps) + " tok/s");
            } else {
                chipSpeed.setText("⚡ -- tok/s");
            }
        }
        if (chipCtx != null) chipCtx.setText(ctxPercent() + "%");
        if (titleSub != null) {
            try {
                LocalEngine.get(this).isRunning();
                titleSub.setText("本机");
            } catch (Throwable ignored) {}
        }
    }

    private long ctxChars() {
        long n = 0;
        try {
            n += systemPrompt().length();
        } catch (Throwable ignored) {}
        for (int i = 0; i < history.length(); i++) {
            JSONObject o = history.optJSONObject(i);
            if (o != null) n += o.optString("content", "").length();
        }
        return n;
    }

    /** 中文大概一字一 token 上下，用它估算上下文占用 */
    private int ctxPercent() {
        long tok = Math.max(0, ctxChars() * 7 / 10);
        return (int) Math.min(99, tok * 100 / 1000000L);
    }

    private String fmtTok(long t) {
        if (t >= 1000) return String.format(java.util.Locale.US, "%.1fK", t / 1000.0);
        return String.valueOf(t);
    }

    private void logTrace(String line) {
        if (traceBox == null) return;
        TextView tv = new TextView(this);
        tv.setText(line);
        tv.setTextColor(0xFF5B6A7D);
        tv.setTextSize(11.5f);
        tv.setLineSpacing(dp(2), 1f);
        tv.setPadding(dp(2), dp(6), dp(2), dp(6));
        traceBox.addView(tv, 0);
        while (traceBox.getChildCount() > 200) traceBox.removeViewAt(traceBox.getChildCount() - 1);
    }

    private String permName() {
        return permLvl == 0 ? "仅可查看" : (permLvl == 1 ? "工作区内修改" : "完全权限");
    }

    private void showPermSheet() {
        final android.app.Dialog d = baseSheet();
        android.view.Window w = d.getWindow();

        LinearLayout card = sheetCard();
        card.setPadding(dp(8), dp(8), dp(8), dp(8));
        String[] names = new String[]{"仅可查看", "工作区内修改", "完全权限"};
        String[] descs = new String[]{"画图、读写工作区文件、联网、打开 App 和操作手机（原工作区内修改能力）",
                "在上面基础上，还能跑 JavaScript 脚本（原完全权限能力）",
                "全部工具放开：脚本、装/卸应用、跳转系统设置、清空工作区；账号钱财类才询问，其余默认放行"};
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(12), dp(10), dp(12), dp(10));
            row.setClickable(true);

            TextView ic = new TextView(this);
            ic.setText(i == 0 ? "🛡" : (i == 1 ? "🛡" : "🛡"));
            ic.setTextSize(13f);
            ic.setPadding(0, 0, dp(8), 0);
            row.addView(ic);

            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            TextView l = new TextView(this);
            l.setText(names[i]);
            l.setTextColor(i == permLvl ? 0xFF2C6BE0 : 0xFF1E2733);
            l.setTextSize(13f);
            if (i == permLvl) l.setTypeface(null, android.graphics.Typeface.BOLD);
            col.addView(l);
            TextView ds = new TextView(this);
            ds.setText(descs[i]);
            ds.setTextColor(0xFF98A3B2);
            ds.setTextSize(10.5f);
            col.addView(ds);
            row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            if (i == permLvl) {
                TextView tick = new TextView(this);
                tick.setText("✓");
                tick.setTextColor(0xFF2C6BE0);
                tick.setTextSize(14f);
                row.addView(tick);
            }
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (idx == 2 && permLvl != 2) {
                        new android.app.AlertDialog.Builder(WorkbenchActivity.this)
                                .setTitle("开启「完全权限」？")
                                .setMessage("这一档会放开全部工具：可以装/卸应用、跳转系统设置、跑脚本、清空工作区。\n\n"
                                        + "不涉及账号、钱财、支付、凭据的操作会直接执行，不再逐次询问；只有卸载应用、清空工作区这类不可逆操作会再确认一次。\n\n"
                                        + "安卓系统自带的安装/卸载/无障碍授权弹窗无法绕过，需要你在系统里点确认。")
                                .setPositiveButton("开启完全权限", new android.content.DialogInterface.OnClickListener() {
                                    @Override
                                    public void onClick(android.content.DialogInterface dd, int w) {
                                        applyPermLevel(idx, d);
                                    }
                                })
                                .setNegativeButton("再想想", null)
                                .show();
                        return;
                    }
                    applyPermLevel(idx, d);
                }
            });
            card.addView(row);
        }
        TextView note = new TextView(this);
        note.setText("说明：三档能力整体上提一档；「完全权限」下，账号/钱财/支付/凭据与不可逆操作仍会先问你，其余尽量直接放行。");
        note.setTextColor(0xFF98A3B2);
        note.setTextSize(10f);
        note.setPadding(dp(12), dp(4), dp(12), dp(10));
        card.addView(note);
        d.setContentView(card);
        d.setCancelable(true);
        d.setCanceledOnTouchOutside(true);
        d.show();
        layoutSheet(d, w, 0.72f, 96);
    }

    private void applyPermLevel(int idx, android.app.Dialog d) {
        permLvl = idx;
        try {
            getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putInt("wb_perm", permLvl).apply();
        } catch (Throwable ignored) {}
        refreshSystemPrompt();
        if (d != null && d.isShowing()) d.dismiss();
        Toast.makeText(WorkbenchActivity.this,
                "权限改成「" + permName() + "」，下一句生效", Toast.LENGTH_SHORT).show();
    }

    private void showStatsSheet() {
        final android.app.Dialog d = baseSheet();
        android.view.Window w = d.getWindow();
        LinearLayout card = sheetCard();
        card.setPadding(dp(16), dp(14), dp(16), dp(8));

        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView t1 = new TextView(this);
        t1.setText("↺  会话统计");
        t1.setTextColor(0xFF1E2733);
        t1.setTextSize(13.5f);
        t1.setTypeface(null, android.graphics.Typeface.BOLD);
        topRow.addView(t1, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView t2 = new TextView(this);
        t2.setText(rounds + " 轮 " + totalSteps + " 步");
        t2.setTextColor(0xFF1E2733);
        t2.setTextSize(13f);
        t2.setTypeface(null, android.graphics.Typeface.BOLD);
        topRow.addView(t2);
        card.addView(topRow);

        View div = new View(this);
        div.setBackgroundColor(0x0F000000);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        dlp.topMargin = dp(12);
        dlp.bottomMargin = dp(4);
        card.addView(div, dlp);

        addUsageRow(card, "模型用时", String.format(Locale.US, "%.1f秒", statMs / 1000.0));
        addUsageRow(card, "工具调用用时", "0.0秒");
        addUsageRow(card, "首 token 平均（TTFT）",
                rounds > 0 ? String.format(Locale.US, "%.1f秒", (statTtft / 1000.0) / rounds) : "—");
        addUsageRow(card, "输出速度（TPS）",
                lastMs > 0 ? String.format(Locale.US, "%d tok/s", (int) (lastComp * 1000L / Math.max(1, lastMs))) : "—");

        TextView tip = new TextView(this);
        tip.setText("「步」这里按请求算：这条工作台没有工具链，一次发送就是一步。");
        tip.setTextColor(0xFF98A3B2);
        tip.setTextSize(10.5f);
        tip.setPadding(0, dp(8), 0, dp(6));
        card.addView(tip);

        d.setContentView(card);
        d.setCancelable(true);
        d.setCanceledOnTouchOutside(true);
        d.show();
        layoutSheet(d, w, 0.72f, 96);
    }

    private void showContextSheet() {
        final android.app.Dialog d = baseSheet();
        android.view.Window w = d.getWindow();

        long sysTok = 0, msgTok = 0;
        try {
            sysTok = systemPrompt().length() * 7 / 10;
        } catch (Throwable ignored) {}
        for (int i = 0; i < history.length(); i++) {
            JSONObject o = history.optJSONObject(i);
            if (o != null) msgTok += o.optString("content", "").length() * 7 / 10;
        }
        long all = sysTok + msgTok;
        long cap = 1000000L;
        int pct = (int) Math.min(99, all * 100 / cap);

        LinearLayout card = sheetCard();
        card.setPadding(dp(16), dp(14), dp(16), dp(8));

        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView t1 = new TextView(this);
        t1.setText("上下文已用  " + pct + "%");
        t1.setTextColor(0xFF1E2733);
        t1.setTextSize(13.5f);
        t1.setTypeface(null, android.graphics.Typeface.BOLD);
        topRow.addView(t1, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView t2 = new TextView(this);
        t2.setText("~" + fmtTok3(all) + " / 1M");
        t2.setTextColor(0xFF1E2733);
        t2.setTextSize(13f);
        t2.setTypeface(null, android.graphics.Typeface.BOLD);
        topRow.addView(t2);
        card.addView(topRow);

        // 分段进度条：系统提示词 / 工具定义 / 对话消息
        LinearLayout barRow = new LinearLayout(this);
        barRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams brlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(6));
        brlp.topMargin = dp(12);
        brlp.bottomMargin = dp(4);
        card.addView(barRow, brlp);
        int[] colors = new int[]{0xFF5B6B7E, 0xFF8B5CF6, 0xFF3B82F6};
        long[] parts = new long[]{sysTok, 0, msgTok};
        for (int i = 0; i < 3; i++) {
            View v = new View(this);
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(dp(3));
            g.setColor(parts[i] > 0 ? colors[i] : 0x00000000);
            v.setBackground(g);
            long wgt = Math.max(1, parts[i]);
            barRow.addView(v, new LinearLayout.LayoutParams(0, dp(6), (float) wgt));
        }

        addCtxRow(card, colors[0], "系统提示词", "~" + fmtTok3(sysTok));
        addCtxRow(card, colors[1], "工具定义", "~0");
        addCtxRow(card, colors[2], "对话消息", "~" + fmtTok3(msgTok));

        TextView tip = new TextView(this);
        tip.setText("按字数估算（中文约 0.7 token/字），只是个参考；真正计费看 token 用量那一栏。");
        tip.setTextColor(0xFF98A3B2);
        tip.setTextSize(10.5f);
        tip.setPadding(0, dp(8), 0, dp(6));
        card.addView(tip);

        d.setContentView(card);
        d.setCancelable(true);
        d.setCanceledOnTouchOutside(true);
        d.show();
        layoutSheet(d, w, 0.76f, 96);
    }

    private void addCtxRow(LinearLayout card, int color, String label, String value) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(6), 0, dp(6));
        View sq = new View(this);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(2));
        g.setColor(color);
        sq.setBackground(g);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(8), dp(8));
        slp.rightMargin = dp(8);
        row.addView(sq, slp);
        TextView l = new TextView(this);
        l.setText(label);
        l.setTextColor(0xFF8A94A6);
        l.setTextSize(12.5f);
        row.addView(l, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView v = new TextView(this);
        v.setText(value);
        v.setTextColor(0xFF6B7686);
        v.setTextSize(12.5f);
        row.addView(v);
        card.addView(row);
    }

    private android.app.Dialog baseSheet() {
        final android.app.Dialog d = new android.app.Dialog(this,
                android.R.style.Theme_Translucent_NoTitleBar);
        android.view.Window w = d.getWindow();
        w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0x00000000));
        w.setDimAmount(0.12f);
        w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        w.setGravity(Gravity.BOTTOM | Gravity.LEFT);
        return d;
    }

    private void layoutSheet(android.app.Dialog d, android.view.Window w, float ratio, int yDp) {
        android.view.WindowManager.LayoutParams lp = w.getAttributes();
        lp.width = (int) (getResources().getDisplayMetrics().widthPixels * ratio);
        lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
        lp.x = dp(24);
        lp.y = dp(yDp);
        w.setAttributes(lp);
    }

    private void showUsageSheet() {
        final android.app.Dialog d = new android.app.Dialog(this,
                android.R.style.Theme_Translucent_NoTitleBar);
        android.view.Window w = d.getWindow();
        w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0x00000000));
        w.setDimAmount(0.12f);
        w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        w.setGravity(Gravity.BOTTOM | Gravity.LEFT);

        LinearLayout card = sheetCard();
        card.setPadding(dp(16), dp(14), dp(16), dp(14));

        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView t1 = new TextView(this);
        t1.setText("▤  Token 用量");
        t1.setTextColor(0xFF1E2733);
        t1.setTextSize(13.5f);
        t1.setTypeface(null, android.graphics.Typeface.BOLD);
        topRow.addView(t1, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView t2 = new TextView(this);
        t2.setText(fmtTok3(totalTok) + " tok");
        t2.setTextColor(0xFF1E2733);
        t2.setTextSize(13.5f);
        t2.setTypeface(null, android.graphics.Typeface.BOLD);
        topRow.addView(t2);
        card.addView(topRow);

        View div = new View(this);
        div.setBackgroundColor(0x0F000000);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        dlp.topMargin = dp(12);
        dlp.bottomMargin = dp(6);
        card.addView(div, dlp);

        long inAll = uPrompt > 0 ? uPrompt : (uHit + uMiss);
        int hitPct = inAll > 0 ? (int) (uHit * 100 / inAll) : 0;
        addUsageRow(card, "缓存命中", hitPct + "%");
        addUsageRow(card, "未缓存输入", fmtTok3(uMiss) + " tok");
        addUsageRow(card, "缓存读取", fmtTok3(uHit) + " tok");
        addUsageRow(card, "输出", fmtTok3(uComp) + " tok");
        addUsageRow(card, "本轮", lastTok + " tok · " + (lastMs / 1000.0) + "s");

        TextView tip = new TextView(this);
        tip.setText("这是本次会话累计的数，和 DeepSeek 后台账单里的 usage 一致；缓存命中说明上下文被复用了，省钱。");
        tip.setTextColor(0xFF98A3B2);
        tip.setTextSize(10.5f);
        tip.setLineSpacing(dp(2), 1f);
        tip.setPadding(0, dp(8), 0, dp(2));
        card.addView(tip);

        d.setContentView(card);
        d.setCancelable(true);
        d.setCanceledOnTouchOutside(true);
        d.show();
        layoutSheet(d, w, 0.78f, 96);
    }

    private void addUsageRow(LinearLayout card, String label, String value) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(6), 0, dp(6));
        TextView l = new TextView(this);
        l.setText(label);
        l.setTextColor(0xFF8A94A6);
        l.setTextSize(12.5f);
        row.addView(l, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView v = new TextView(this);
        v.setText(value);
        v.setTextColor(0xFF6B7686);
        v.setTextSize(12.5f);
        row.addView(v);
        card.addView(row);
    }

    private String fmtTok3(long t) {
        if (t >= 1000000) return String.format(Locale.US, "%.2fM", t / 1000000.0);
        if (t >= 1000) return String.format(Locale.US, "%,d", t);
        return String.valueOf(t);
    }

    private void showTab(boolean chat) {
        if (scroll == null) return;
        scroll.setVisibility(chat ? View.VISIBLE : View.GONE);
        traceScroll.setVisibility(chat ? View.GONE : View.VISIBLE);
        tabChat.setTextColor(chat ? 0xFF1B2838 : 0xFF98A3B2);
        tabTrace.setTextColor(chat ? 0xFF98A3B2 : 0xFF1B2838);
        tabChat.setTypeface(null, chat ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
        tabTrace.setTypeface(null, chat ? android.graphics.Typeface.NORMAL : android.graphics.Typeface.BOLD);
        // 5.89：下划线跟着当前标签走
        try {
            if (tabUnderline != null) {
                tabUnderline.post(new Runnable() {
                    @Override
                    public void run() {
                        int w = tabUnderline.getWidth() > 0 ? tabUnderline.getWidth() : dp(20);
                        float chatW = tabChat.getPaint().measureText("对话") + dp(22);
                        tabUnderline.setTranslationX(chat ? 0f : chatW);
                    }
                });
            }
        } catch (Throwable ignored) {}
    }

    /** 5.113：称呼和关系、API Key 都搬进私语间的 ⋯ 菜单，不用再跑去设置页 */
    private void showBondDialogWb() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setPadding(dp(18), dp(12), dp(10), dp(4));

        final EditText nameIn = new EditText(this);
        nameIn.setSingleLine(true);
        nameIn.setTextSize(13f);
        nameIn.setHint("称呼：阿泽");
        nameIn.setText(Bond.name(this));
        nameIn.setPadding(dp(10), dp(8), dp(10), dp(8));

        final EditText relIn = new EditText(this);
        relIn.setSingleLine(true);
        relIn.setTextSize(13f);
        relIn.setHint("关系：男朋友");
        relIn.setText(Bond.rel(this));
        relIn.setPadding(dp(10), dp(8), dp(10), dp(8));

        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        l1.rightMargin = dp(8);
        box.addView(nameIn, l1);
        box.addView(relIn, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        new android.app.AlertDialog.Builder(this)
                .setTitle("你和鱼鱼")
                .setMessage("左边写鱼鱼怎么叫你，右边写你对鱼鱼是谁；两段会直接拼在一起，例如「阿泽男朋友，你回来啦。」")
                .setView(box)
                .setPositiveButton("保存", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int which) {
                        Bond.saveName(WorkbenchActivity.this,
                                nameIn.getText() == null ? "" : nameIn.getText().toString());
                        Bond.saveRel(WorkbenchActivity.this,
                                relIn.getText() == null ? "" : relIn.getText().toString());
                        refreshSystemPrompt();
                        Toast.makeText(WorkbenchActivity.this,
                                Bond.call(WorkbenchActivity.this).length() > 0 ? "好了，鱼鱼以后就这么叫你" : "已清空",
                                Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showKeyDialogWb() {
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setTextSize(13f);
        input.setHint("sk-...");
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        input.setText(DeepSeekBalance.getKey(this));
        input.setPadding(dp(14), dp(10), dp(14), dp(10));
        new android.app.AlertDialog.Builder(this)
                .setTitle("DeepSeek API Key")
                .setMessage("在 DeepSeek 开放平台「API keys」复制 sk- 开头那串。只存在本机。")
                .setView(input)
                .setPositiveButton("保存", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int which) {
                        String k = input.getText() == null ? "" : input.getText().toString().trim();
                        DeepSeekBalance.saveKey(WorkbenchActivity.this, k);
                        Toast.makeText(WorkbenchActivity.this,
                                k.length() > 8 ? "Key 存好了" : "Key 清空了", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void confirmClear() {
        final String[] items = new String[]{
                "清空记录（留下最后 4 条）",
                "全部清空（鱼鱼还记着你）",
                "全部清空，连记忆一起忘",
                "取消"
        };
        new android.app.AlertDialog.Builder(WorkbenchActivity.this)
                .setTitle("清空聊天记录")
                .setItems(items, new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int i) {
                        if (i == 0) { keepLastAndClear(4); return; }
                        if (i == 3) return;
                        if (i == 2) FishMemory.forget(WorkbenchActivity.this);
                        clearChatLog();
                        historyInit();
                        allowWipe = true; try { wipeChat("重建/新页"); } finally { allowWipe = false; }
                        saveHistory();
                        saveEngineSid("");
                    }
                })
                .show();
    }

    /** 5.106：清掉旧记录，只留最后 n 条，屏幕上也只重画这 n 条 */
    private void keepLastAndClear(int n) {
        java.util.List<JSONObject> keep = new java.util.ArrayList<JSONObject>();
        try {
            java.io.File f = new java.io.File(getFilesDir(), HIST_LOG);
            if (f.exists()) {
                java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(
                        new java.io.FileInputStream(f), "UTF-8"));
                String l;
                while ((l = r.readLine()) != null) {
                    l = l.trim();
                    if (l.length() < 3) continue;
                    try {
                        JSONObject o = normEntry(new JSONObject(l), 0L);
                        if (o.optString("t", "").trim().length() == 0) continue;
                        keep.add(o);
                    } catch (Throwable ignored) {}
                }
                r.close();
            }
        } catch (Throwable ignored) {}
        java.util.List<JSONObject> tail = new java.util.ArrayList<JSONObject>();
        if (keep.size() > n) tail.addAll(keep.subList(keep.size() - n, keep.size()));
        else tail.addAll(keep);
        // 先删干净，再把这几条重新写回两个文件
        clearChatLog();
        historyInit();
        try {
            java.io.File hf = new java.io.File(getFilesDir(), HIST_LOG);
            java.io.FileOutputStream fo = new java.io.FileOutputStream(hf, false);
            for (JSONObject o : tail) {
                fo.write((o.toString() + "\n").getBytes("UTF-8"));
            }
            fo.flush();
            try { fo.getFD().sync(); } catch (Throwable ignored) {}
            fo.close();
        } catch (Throwable ignored) {}
        chatLog = new JSONArray();
        for (JSONObject o : tail) {
            try {
                JSONObject c = new JSONObject();
                c.put("role", o.optString("r"));
                c.put("text", o.optString("t", ""));
                chatLog.put(c);
                if (o.optString("t", "").trim().length() > 0) {
                    JSONObject m = new JSONObject();
                    m.put("role", o.optString("r"));
                    m.put("content", o.optString("t", ""));
                    history.put(m);
                }
            } catch (Throwable ignored) {}
        }
        chatLogLoaded = true;
        saveChatLog();
        saveHistory();
        saveEngineSid("");
        // 屏幕上只留这几条：借 restoring 挡一下，免得重画时又往日志里追加
        allowWipe = true; try { wipeChat("重建/新页"); } finally { allowWipe = false; }
        restoring = true;
        try {
            for (JSONObject o : tail) {
                addBubble(o.optString("r", "assistant"), o.optString("t", ""),
                        "user".equals(o.optString("r")), true);
            }
        } catch (Throwable ignored) {}
        restoring = false;
        logTrace("· 清空后留下 " + tail.size() + " 条");
    }

    /** 真把聊天记录清干净：内存、主文件、备份都删掉，重启也不会再冒出来 */
    private void clearChatLog() {
        chatLog = new JSONArray();
        chatLogLoaded = true;
        try {
            for (String name : new String[]{"wb_chat_log.json", "wb_chat_log.bak", "wb_chat.json", HIST_LOG}) {
                java.io.File f = new java.io.File(getFilesDir(), name);
                if (f.exists()) f.delete();
            }
        } catch (Throwable ignored) {}
    }

    private void removeTyping() {
        View v = msgBox.findViewWithTag("typing");
        if (v != null) msgBox.removeView(v);
    }

    // ---------- 发送 ----------

    private boolean wakeBypassed = false;
    private volatile boolean usedFallback = false;

        /** 5.151：点输入条空白处只放焦点，键盘由系统处理，不做强制 toggle */
    private void tapInput() {
        if (input == null) return;
        try { input.requestFocus(); } catch (Throwable ignored) {}
    }

    private void sendNow() {
        if (busy) {
            Toast.makeText(this, "等鱼鱼说完这句～", Toast.LENGTH_SHORT).show();
            return;
        }
        final boolean redo = redoText != null;
        final String q = redo ? redoText.trim() : input.getText().toString().trim();
        final android.net.Uri mUri = attachUri;
        final boolean mVideo = attachIsVideo;
        final String mName = attachName;
        if (q.length() == 0 && mUri == null) return;
        if (redo) redoText = null;   // 只生效一次
        // 5.149：从这一句发出到它答完，整段时间都锁住——不许再发第二句，
        // 否则画图/看形象这些分支跑着的时候会被当成“空闲”，几句问题全堆在一起
        busy = true;
        // 5.150：看门狗——万一哪一步没回来，90 秒后自动解锁，避免整页看起来像死机
        try {
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(new Runnable() {
                @Override public void run() {
                    if (!busy) return;
                    busy = false;
                    try { removeTyping(); } catch (Throwable ignored) {}
                    try { clearPartial(); } catch (Throwable ignored) {}
                    addBubble("鱼鱼", "等得有点久，我先把发送锁解开；如果鱼鱼其实还在回，回答稍后仍会显示，你也可以再发一次。", false, true);
                }
            }, 150000L);
        } catch (Throwable ignored) {}

        // 5.22：能连上本机 dsh 引擎就走引擎（与原生页同一套插件与记忆）；
        // 带附件这条仍走直连视觉接口（引擎通道这一版只发文字）。
        final LocalEngine engNow = LocalEngine.get(this);
        final boolean engineUp = engNow.isRunning() && engNow.url() != null;
        // 5.163：引擎通道默认关闭（他要求：引擎太不稳，只用直连通道）
        final boolean engineOff = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean("wb_engine_off", true);
        final boolean engineForThis = engineUp && !mVideo && !engineOff;

        // 5.25：引擎还在起来时先等它（最多一分钟），不要立刻回落直连
        if (mUri == null && !engineUp && !wakeBypassed && EngineBoot.isStarting()) {
            setPartial("鱼鱼正在醒来…");
            logTrace("! 引擎还在启动，这句先等它");
            EngineBoot.await(60000L, new EngineBoot.Waiter() {
                @Override
                public void onReady() {
                    clearPartial();
                    busy = false;
                    logTrace("· 引擎起来了，接着发");
                    sendNow();
                }

                @Override
                public void onFailed(String why) {
                    clearPartial();
                    wakeBypassed = true;
                    Toast.makeText(WorkbenchActivity.this,
                            "引擎没醒过来（" + why + "），这条先走直连：插件和记忆这次用不上。",
                            Toast.LENGTH_LONG).show();
                    logTrace("! 引擎没起来：" + why + "；这条走直连");
                    busy = false;
                    sendNow();
                }
            });
            return;
        }

        ApiChannels.Item chItem = channelItem();
        String key = chItem != null ? chItem.key : DeepSeekBalance.getKey(this);
        if (!engineForThis && !harnessOn() && key.length() < 8) {
            busy = false;
            Toast.makeText(this, "先去主页「API Key 配置」里加一条通道并填 Key", Toast.LENGTH_SHORT).show();
            return;
        }
        input.setText("");
        clearAttach();
        wakeBypassed = false;
        if (!engineUp) {
            boolean skipped = EngineBoot.state() == EngineBoot.SKIPPED
                    || EngineBoot.state() == EngineBoot.FAILED;
            Toast.makeText(this, skipped
                            ? "引擎没起来，这条走直连：插件和记忆这次用不上。"
                            : "引擎还没连上，这条走直连：插件和记忆这次用不上。",
                    Toast.LENGTH_LONG).show();
            logTrace("! 引擎没启动，这条走直连模型（插件/记忆不可用）");
        } else if (!engineForThis) {
            logTrace(engineOff ? "! 引擎通道已关闭，这条走直连" : "! 带附件，这条走直连");
        }

        String shown = q.length() == 0 ? (mVideo ? "看看这个视频" : "看看这张图") : q;

        if (!mVideo && wantsLook(q)) {
            try {
                addBubble("我", shown, true);
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            java.io.File out = new java.io.File(workDir(),
                                    "self_" + System.currentTimeMillis() + ".png");
                            out.getParentFile().mkdirs();
                            java.io.InputStream in = getAssets().open("char_full.png");
                            java.io.FileOutputStream fos = new java.io.FileOutputStream(out);
                            byte[] b = new byte[8192];
                            int n;
                            while ((n = in.read(b)) > 0) fos.write(b, 0, n);
                            in.close(); fos.flush(); fos.close();
                            final android.net.Uri uri = android.net.Uri.fromFile(out);
                            runOnUiThread(new Runnable() {
                                @Override
                                public void run() {
                                    busy = false;
                                    addMediaBubble("（这是我本来的样子）", uri, false, "鱼鱼.png", false);
                                    scroll.fullScroll(View.FOCUS_DOWN);
                                    addBubble("鱼鱼", "给你，这就是我本来的样子～", false);
                                }
                            });
                        } catch (Throwable t) {
                            runOnUiThread(new Runnable() {
                                @Override
                                public void run() { busy = false; addBubble("鱼鱼", "形象图没发出来，等下再试一次。", false); }
                            });
                        }
                    }
                }).start();
                return;
            } catch (Throwable ignored) {}
        }

        if (!mVideo && wantsImage(q)) {
            try {
            String prompt = imagePromptOf(q);
            if (mUri != null) prompt = prompt + "，参考我刚发这张图里的形象和画风";
            if (lastGenPrompt.length() == 0) {
                lastGenPrompt = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                        .getString("wb_last_gen_prompt", "");
            }
            if (lastGenPrompt.length() == 0) lastGenPrompt = lastGenPromptFromLog();
            if (lastGenPrompt.length() > 0) {
                String low = q == null ? "" : q.trim();
                boolean newAsk = low.contains("jk") || low.contains("JK") || low.contains("裙")
                        || low.contains("衣") || low.contains("服") || low.contains("换")
                        || low.contains("改") || low.contains("头") || low.contains("鞋")
                        || low.contains("袜") || low.contains("色") || low.contains("套");
                if (!newAsk && low.length() <= 12 && !low.contains("，") && !low.contains(",")) {
                    prompt = lastGenPrompt + "，换个构图再来一张";
                } else if (newAsk) {
                    // 用户提了新要求：以新要求为准，旧描述只作为参考背景
                    String bg = lastGenPrompt.replaceAll("衣服|服装|女仆|围裙|裙|jk|JK", "");
                    prompt = (bg.length() > 4 ? bg + "；" : "") + "这次要改成：" + low;
                }
            }
            final String fp = prompt;
            rememberGenPrompt(prompt);
            final String fPrompt = prompt;
            addMediaBubble(shown, mUri, mVideo, mName, true);
            setPartial("画着，稍等…");
            new Thread(new Runnable() {
                @Override
                public void run() {
                    String r = genImage(fPrompt, "1024x1536");
                    clearPartial();
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            busy = false;
                            addBubble("鱼鱼", r, false);
                            scroll.fullScroll(View.FOCUS_DOWN);
                        }
                    });
                }
            }).start();
            return;
            } catch (Throwable t) {
                logTrace("! 画图流程出错：" + t.getClass().getSimpleName());
                busy = false;
                addBubble("鱼鱼", "画图这一步出错了，再发一次试试。", false);
                return;
            }
        }

        if (!redo) addMediaBubble(shown, mUri, mVideo, mName, true);
        if (autoLearnOn()) FishMemory.learn(this, q, "auto");
        String toModel = shown + (mUri == null ? "" : "\n（附件：" + (mVideo ? "一段视频" : "一张图片")
                + (mName == null ? "" : "：" + mName) + "）");

        final boolean visReady = visionReady();
        final boolean canSee = (mUri != null && !mVideo);
        final String vBase = vBase(), vModel = vModel(), vKey = vKey();
        final String imgUrl = canSee ? imageDataUrl(mUri) : null;
        final String engineImgPath = canSee ? persistEngineImage(mUri) : null;
        final boolean useVision = canSee && imgUrl != null;
        if (mUri != null && !mVideo) {
            if (useVision && !visReady) {
                String tip = modelSel == 1
                        ? "Pro 看不了图，这一张我改用 Flash 来看～"
                        : "直接用 Flash 看图，不用另配视觉接口了～";
                Toast.makeText(this, tip, Toast.LENGTH_SHORT).show();
            } else if (!useVision) {
                Toast.makeText(this, "这张图读不出来，换一张试试～", Toast.LENGTH_LONG).show();
            }
        }

        if (mUri != null && !mVideo) {
            String pp = persistMedia(mUri);
            if (pp != null) lastUserImagePath = pp;
        }
        historyInitIfNeeded();
        lastUserText = q;
        Affinity.add(this, 2);
        if (!engineForThis) refreshSystemPrompt();
        if (autoLearnOn()) FishMemory.maybeTodo(this, q);
        if (!redo) try {
            JSONObject u = new JSONObject();
            u.put("role", "user");
            // 注意：base64 图片绝不进历史、不进 SharedPreferences，否则会把它撑爆
            u.put("content", useVision
                    ? (shown.length() == 0 ? "看看这张图，说说里面有什么。" : shown) + "（附一张图片）"
                    : toModel);
            history.put(u);
        } catch (Throwable ignored) {
        }
        redoText = null;

        busy = true;
        stopFlag = false;
        engineBusy = engineForThis;
        if (engineForThis) {
            EngineClient.log = new EngineClient.Log() {
                @Override
                public void line(final String s) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() { logTrace(s); }
                    });
                }
            };
        }
        steps = 0;
        turnSteps.clear();
        addTyping();
        rounds++;
        final long startMs = System.currentTimeMillis();
        logTrace(new SimpleDateFormat("HH:mm:ss", Locale.CHINA).format(new Date())
                + "  请求 → " + modelId() + " · 思考" + new String[]{"关", "低", "高", "最高"}[thinkLvl]
                + " · " + (useVision ? "走视觉接口" : "文本"));

        new Thread(new Runnable() {
            @Override
            public void run() {
                String answer = null;
                String err = null;
                try {
                    if (engineForThis) {
                        // 引擎通道：建/复用会话 → 发消息 → 长轮询拿正文（可中断）
                        final String askText = q.length() == 0 ? shown : q;
                        // 5.162：通道直连优先。引擎最近老失败时，先把话交给通道直连，快且不被工具/额度打断
                        boolean preferDirect = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                                .getBoolean("wb_prefer_direct", true);
                        if (preferDirect) {
                            try { setPartial("直连通道直接答…"); } catch (Throwable ignored) {}
                            answer = fallbackChat(askText);
                            if (answer != null && answer.trim().length() > 0) {
                                usedFallback = true;
                                directFirst = true;
                            }
                        }
                        if (answer != null && answer.trim().length() > 0) {
                            // 直连已经答了，这一轮不再碰引擎
                        } else
                        try {
                            answer = engineAnswer(askText, engineImgPath, startMs);
                        } catch (Throwable te) {
                            String m = te.getMessage() == null ? te.getClass().getSimpleName() : te.getMessage();
                            logTrace("! 引擎这轮没走通：" + m);
                            // 5.158：引擎废了（工具批准/超时/空正文）就立刻改用通道 Key 直接问一次
                            try { setPartial("引擎这边卡住了，我换个通道接着答…"); } catch (Throwable ignored) {}
                            answer = fallbackChat(askText);
                            if (answer == null || answer.trim().length() == 0) {
                                answer = null;
                                err = engineErrorText(m)
                                        + (fallbackWhy.length() > 0 ? "\n（兜底直连也没成：" + fallbackWhy + "）" : "");
                            } else {
                                err = null;
                                usedFallback = true;
                                // 引擎连续不稳：下一轮开始直接走通道，别每轮先白等一遍
                                getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                                        .putBoolean("wb_prefer_direct", true).apply();
                            }
                        }
                    } else {
                    compactHistoryIfNeeded(false);
                    JSONArray msgs = new JSONArray();
                    for (int i = 0; i < history.length(); i++) msgs.put(history.get(i));
                    // 5.159：每轮都用当前问题重新拼一次系统提示，避免记忆停留在首轮
                    if (msgs.length() > 0) {
                        JSONObject firstSys = msgs.optJSONObject(0);
                        if (firstSys != null && "system".equals(firstSys.optString("role"))) {
                            JSONObject sysNow = new JSONObject();
                            sysNow.put("role", "system");
                            sysNow.put("content", systemPrompt());
                            msgs.put(0, sysNow);
                        }
                    }
                    if (useVision) {
                        try {
                            JSONArray parts = new JSONArray();
                            JSONObject txt = new JSONObject();
                            txt.put("type", "text");
                            txt.put("text", shown.length() == 0 ? "看看这张图，说说里面有什么。" : shown);
                            parts.put(txt);
                            JSONObject img = new JSONObject();
                            img.put("type", "image_url");
                            JSONObject inner = new JSONObject();
                            inner.put("url", imgUrl);
                            img.put("image_url", inner);
                            parts.put(img);
                            JSONObject last = new JSONObject();
                            last.put("role", "user");
                            last.put("content", parts);
                            msgs.put(msgs.length() - 1, last);
                        } catch (Throwable ignored) {}
                    }

                    JSONArray tools = buildTools();
                    toHarness = harnessOn() && !useVision;
                    lastReqMs = System.currentTimeMillis();
                    for (int it = 0; it < 12; it++) {
                        if (steps >= 32) {
                            err = "这轮工具调太多次了，我先停下——要接着做就再说一遍";
                            break;
                        }
JSONObject resp = httpChat(msgs, tools, vBase, vModel, vKey, visReady,
                                useVision, key, urlOf(vBase, visReady, useVision), useModelOf(visReady, useVision));
                        if (resp == null) { err = "连不上，检查一下网络～"; break; }
                        JSONObject msg = resp.optJSONArray("choices") == null ? null
                                : resp.optJSONArray("choices").optJSONObject(0).optJSONObject("message");
                        if (msg == null) { err = "接口返回的东西看不懂：" + shortText(resp.toString()); break; }
                        JSONArray tc = msg.optJSONArray("tool_calls");
                        if (tc != null && tc.length() > 0) {
                            msgs.put(msg);
                            for (int k = 0; k < tc.length(); k++) {
                                JSONObject call = tc.optJSONObject(k);
                                JSONObject fn = call == null ? null : call.optJSONObject("function");
                                String nm = fn == null ? "" : fn.optString("name", "");
                                String argStr = fn == null ? "{}" : fn.optString("arguments", "{}");
                                steps++;
                                totalSteps++;
                                logTrace("  ⚙ 调用工具 " + nm + " " + shortText(argStr));
                                String result;
                                try {
                                    result = runTool(nm, argStr);
                                } catch (Throwable t) {
                                    result = "工具出错：" + t.getMessage();
                                }
                                logTrace("  ✓ " + nm + " 完成：" + shortText(result));
                                JSONObject toolMsg = new JSONObject();
                                toolMsg.put("role", "tool");
                                toolMsg.put("content", result == null ? "" : result);
                                toolMsg.put("tool_call_id", call == null ? "" : call.optString("id", ""));
                                msgs.put(toolMsg);
                                runOnUiThread(new Runnable() {
                                    @Override
                                    public void run() { updateFoot(); }
                                });
                            }
                            continue;
                        }
                        try {
                            JSONObject usage = resp.optJSONObject("usage");
                            if (usage != null) {
                                lastTok = usage.optInt("total_tokens", 0);
                                uPrompt += usage.optInt("prompt_tokens", 0);
                                lastComp = usage.optInt("completion_tokens", 0);
                                uComp += lastComp;
                                uHit += usage.optInt("prompt_cache_hit_tokens", 0);
                                uMiss += usage.optInt("prompt_cache_miss_tokens", 0);
                            }
                        } catch (Throwable ignored) {}
                        String ct = msg.optString("content", "");
                        if (ct == null || ct.trim().length() == 0)
                            ct = msg.optString("reasoning_content", "");
                        answer = ct;
                        break;
                    }
                    if (answer == null && err == null) err = "想太久了，试一次别的问法？";
                    }
                } catch (Throwable t) {
                    err = "出错了：" + shortText(t.getClass().getSimpleName() + " " + t.getMessage());
                }

                final String fa = answer;
                final String fe = err;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            busy = false;
                            try { removeTyping(); } catch (Throwable ignored) {}
                            if (fa != null) {
                                logTrace("  ← 原始回包 " + fa.length() + " 字");
                                String clean = fa;
                                try {
                                    java.util.regex.Matcher m = java.util.regex.Pattern
                                            .compile("<记住>([\\s\\S]*?)</记住>").matcher(fa);
                                    while (m.find()) {
                                        String fact = m.group(1).trim();
                                        if (fact.length() > 0 && autoLearnOn()) {
                                            FishMemory.remember(WorkbenchActivity.this, fact, "tag");
                                        }
                                    }
                                    // 无论是否开启自动记忆，标签都不能显示在聊天气泡里
                                    clean = fa.replaceAll("<记住>[\\s\\S]*?</记住>", "").trim();
                                } catch (Throwable ignored) {}
                                try { clean = renderLocalImages(clean); } catch (Throwable ignored) {}
                                if (clean == null || clean.trim().length() == 0) {
                                    // 洗空了就退回原文，绝不让这条话凭空消失
                                    clean = fa.trim();
                                }
                                if (clean.length() == 0) clean = "（我记下了，没别的要说）";
                                clean = cleanPersonaTags(clean);
                                try {
                                    JSONObject a = new JSONObject();
                                    a.put("role", "assistant");
                                    a.put("content", clean);
                                    history.put(a);
                                } catch (Throwable ignored) {}
                                lastMs = System.currentTimeMillis() - startMs;
                                statMs += lastMs;
                                statTtft += lastTtft;
                                statOutTok += lastComp;
                                totalTok += lastTok;
                                pendingMeta = engineForThis
                                        ? "引擎 · " + (lastMs / 1000.0) + "s"
                                        + (steps > 0 ? " · " + steps + " 步" : "")
                                        : (lastMs / 1000.0) + "s · " + lastTok + " tok"
                                        + (steps > 0 ? " · " + steps + " 步" : "");
                                logTrace("  ← 回包 " + (lastMs / 1000.0) + "s · " + lastTok + " tok");
                                if (fa.contains(".dsh/attachments")) {
                                    try { sendLocalLook(); } catch (Throwable ignored) {}
                                }
                                forceShowAnswer(clean);
                                addDiagLine("本轮结束 · 回答 " + clean.length() + " 字 · 气泡 "
                                        + msgBox.getChildCount() + " 条 · "
                                        + (usedFallback ? "引擎卡住，已改用通道直连"
                                                + (directFirst ? "（直连优先）" : "")
                                                + (fallbackChannel.length() > 0 ? "（" + fallbackChannel + "）" : "")
                                                : (engineForThis ? "引擎走通" : "直连")));
                                usedFallback = false;
                                directFirst = false;
                                updateFoot();
                                saveHistory();
                                maybeSummarize();
                            } else {
                                logTrace("  ✕ 失败：" + (fe == null ? "未知错误" : fe));
                                forceShowAnswer(fe == null ? "出错了，再试一次～" : fe);
                                addDiagLine("本轮失败 · " + shortText(fe == null ? "无原因" : fe));
                            }
                        } catch (Throwable t) {
                            // 显示这一轮出了什么事，别让界面静悄悄什么都不说
                            try { logTrace("  ✕ 收尾出错：" + t.getClass().getSimpleName() + " " + t.getMessage()); } catch (Throwable ignored) {}
                            try {
                                String why = fa != null ? fa : (fe != null ? fe : "（空）");
                                addBubble("鱼鱼", "这条显示出来的时候出了点岔子，内容在这儿：" + shortText(why), false, true);
                            } catch (Throwable ignored) {}
                        } finally {
                            // 5.153：正式气泡已经入列，这时再撤掉流式临时预览，避免“字闪一下没了”
                            try { clearPartial(); } catch (Throwable ignored) {}
                            try { scroll.fullScroll(View.FOCUS_DOWN); } catch (Throwable ignored) {}
                        }
                    }
                });
            }
        }).start();
    }

    // ---------- 附件 ----------

    private void pickAttach() {
        android.app.AlertDialog.Builder b = new android.app.AlertDialog.Builder(this);
        b.setTitle("发点什么给鱼鱼");
        String[] items = {"从相册选图片", "从相册选视频"};
        b.setItems(items, new android.content.DialogInterface.OnClickListener() {
            @Override
            public void onClick(android.content.DialogInterface d, int which) {
                android.content.Intent it = new android.content.Intent(
                        which == 0 ? android.content.Intent.ACTION_OPEN_DOCUMENT
                                : android.content.Intent.ACTION_OPEN_DOCUMENT);
                it.addCategory(android.content.Intent.CATEGORY_OPENABLE);
                it.setType(which == 0 ? "image/*" : "video/*");
                startActivityForResult(it, which == 0 ? 101 : 102);
            }
        });
        b.show();
    }

    @Override
    protected void onActivityResult(int req, int res, android.content.Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        if (req == 7011) {
            boolean ok = writeTextToUri(data.getData(), FishMemory.exportJson(this));
            Toast.makeText(this, ok ? "记忆备份已保存" : "导出失败，换个保存位置试试",
                    Toast.LENGTH_LONG).show();
            return;
        }
        if (req == 7012) {
            final String json = readTextFromUri(data.getData());
            confirmImportMemory(json);
            return;
        }
        // 5.101：换头像走的是相册，单独处理
        if (req == 7001 || req == 7002) {
            boolean mine = req == 7001;
            try {
                java.io.File out = new java.io.File(getFilesDir(), mine ? "av_user.png" : "av_fish.png");
                java.io.InputStream in = getContentResolver().openInputStream(data.getData());
                java.io.FileOutputStream fo = new java.io.FileOutputStream(out, false);
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) fo.write(buf, 0, n);
                in.close(); fo.flush(); fo.close();
                String abs = out.getAbsolutePath();
                AV_CACHE.remove(abs);
                AV_CACHE.remove(mine ? "av_user_b64" : "av_fish_b64");
                getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                        .putString(mine ? "av_user" : "av_fish", abs).apply();
                backupAvatar(mine, out);
                Toast.makeText(this, mine ? "阿泽的头像换好了" : "鱼鱼的头像换好了", Toast.LENGTH_SHORT).show();
            } catch (Throwable t) {
                Toast.makeText(this, "这张图读不了：" + t.getClass().getSimpleName(), Toast.LENGTH_SHORT).show();
            }
            return;
        }
        android.net.Uri uri = data.getData();
        try {
            getContentResolver().takePersistableUriPermission(uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Throwable ignored) {}
        attachUri = uri;
        attachIsVideo = (req == 102);
        attachName = nameOf(uri);
        renderAttachStrip();
    }

    private String nameOf(android.net.Uri uri) {
        String s = uri.getLastPathSegment();
        if (s == null) return "附件";
        int i = s.lastIndexOf('/');
        return i >= 0 ? s.substring(i + 1) : s;
    }

    private void renderAttachStrip() {
        attachStrip.removeAllViews();
        if (attachUri == null) {
            attachStrip.setVisibility(View.GONE);
            return;
        }
        attachStrip.setVisibility(View.VISIBLE);
        LinearLayout chip = new LinearLayout(this);
        chip.setOrientation(LinearLayout.HORIZONTAL);
        chip.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable cg = new GradientDrawable();
        cg.setCornerRadius(dp(10));
        cg.setColor(0x3312202F);
        cg.setStroke(dp(1), 0x44FFFFFF);
        chip.setBackground(cg);
        chip.setPadding(dp(10), dp(4), dp(8), dp(4));

        TextView name = new TextView(this);
        name.setText((attachIsVideo ? "▶ " : "🖼 ") + attachName);
        name.setTextColor(0xFFCFDDEE);
        name.setTextSize(12f);
        name.setMaxWidth((int) (getResources().getDisplayMetrics().widthPixels * 0.6f));
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        chip.addView(name);

        TextView rm = new TextView(this);
        rm.setText("  ✕");
        rm.setTextColor(0xFFB9C8D8);
        rm.setTextSize(12f);
        rm.setPadding(dp(6), 0, dp(2), 0);
        rm.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                clearAttach();
            }
        });
        chip.addView(rm);
        attachStrip.addView(chip);
    }

    private void clearAttach() {
        attachUri = null;
        attachIsVideo = false;
        attachName = null;
        if (attachStrip != null) renderAttachStrip();
    }

    /** 自己发的消息：带图 / 带视频 */
    private void addMediaBubble(String text, android.net.Uri uri, boolean video, String fileName) {
        addMediaBubble(text, uri, video, fileName, false);
    }

    private void addMediaBubble(final String text, final android.net.Uri uri, final boolean video,
                                final String fileName, final boolean mine) {
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() { addMediaBubble(text, uri, video, fileName, mine); }
            });
            return;
        }
        // 5.152：1.5 秒内同角色同内容只铺一条（防重复点击/重复回调叠两层）
        try {
            String roleKey = (mine ? "u|" : "a|") + (text == null ? "" : text);
            if (!"" .equals(text) && roleKey.equals(lastMediaSig)
                    && System.currentTimeMillis() - lastMediaAt < 1500L) {
                logTrace("· 跳过一条重复消息气泡");
                return;
            }
            lastMediaSig = roleKey;
            lastMediaAt = System.currentTimeMillis();
        } catch (Throwable ignored) {}
        String savedPath = null;
        if (uri != null && !video) savedPath = persistMedia(uri);
        else if (uri != null && "file".equals(uri.getScheme())) savedPath = uri.getPath();
        chatLogAdd(mine ? "user" : "assistant", text, savedPath, video);
        histLogAdd(mine ? "user" : "assistant", text, savedPath, video);
        // 5.88：自己发的话也要记进去重状态，否则鱼鱼的回答会被误判成“重复”吞掉
        try {
            lastBubbleRole = mine ? "user" : "assistant";
            lastBubbleText = text == null ? "" : text;
            lastBubbleAt = System.currentTimeMillis();
        } catch (Throwable ignored) {}
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(0xFF1B3A66);
        tv.setTextSize(14f);
        tv.setTextIsSelectable(true);
        tv.setLineSpacing(dp(3), 1f);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(16));
        g.setColor(0xFFE3EDFE);
        tv.setBackground(g);
        tv.setPadding(dp(12), dp(9), dp(12), dp(9));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setBackground(g);
        col.setPadding(dp(8), dp(8), dp(8), dp(8));
        int maxW = (int) (getResources().getDisplayMetrics().widthPixels * 0.62f);

        if (uri != null) {
            if (video) {
                TextView card = new TextView(this);
                card.setText("▶  " + (fileName == null ? "视频" : fileName));
                card.setTextColor(0xFF1B3A66);
                card.setTextSize(13f);
                card.setPadding(dp(10), dp(24), dp(10), dp(24));
                card.setGravity(Gravity.CENTER);
                GradientDrawable vg = new GradientDrawable();
                vg.setCornerRadius(dp(10));
                vg.setColor(0xFFF3F6FA);
                vg.setStroke(dp(1), 0x14000000);
                card.setBackground(vg);
                final android.net.Uri vu = uri;
                card.setLongClickable(true);
                card.setOnLongClickListener(new View.OnLongClickListener() {
                    @Override
                    public boolean onLongClick(View v) {
                        v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                        showActionSheet("这段视频", new String[]{"▶  播放", "⬇  保存到相册", "取消"},
                                new Runnable[]{
                                        new Runnable() {
                                            @Override
                                            public void run() { showVideoPlayer(vu); }
                                        },
                                        new Runnable() {
                                            @Override
                                            public void run() { saveUriToGallery(vu, true); }
                                        },
                                        null
                                });
                        return true;
                    }
                });
                card.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        // 私有目录里的视频别的应用读不到（会提示"文件不存在"），一律在 App 内播
                        if ("file".equals(vu.getScheme())) {
                            showVideoPlayer(vu);
                            return;
                        }
                        try {
                            android.content.Intent i = new android.content.Intent(
                                    android.content.Intent.ACTION_VIEW);
                            i.setDataAndType(vu, "video/*");
                            i.addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
                            startActivity(i);
                        } catch (Throwable t) {
                            Toast.makeText(WorkbenchActivity.this, "这台手机没有能放它的应用",
                                    Toast.LENGTH_SHORT).show();
                        }
                    }
                });
                col.addView(card, new LinearLayout.LayoutParams(maxW, ViewGroup.LayoutParams.WRAP_CONTENT));
            } else {
                android.widget.ImageView iv = new android.widget.ImageView(this);
                iv.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
                android.graphics.Bitmap bmThumb = null;
                try {
                    bmThumb = decode(uri, (int) (getResources().getDisplayMetrics().widthPixels * 0.95f));
                } catch (Throwable ignored) {}
                if (bmThumb != null) iv.setImageBitmap(bmThumb);
                final android.net.Uri fu = uri;
                iv.setClickable(true);
                iv.setLongClickable(true);
                iv.setOnLongClickListener(new View.OnLongClickListener() {
                    @Override
                    public boolean onLongClick(View v) {
                        v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                        showActionSheet("这张图", new String[]{"查看大图", "⬇  保存到相册", "取消"},
                                new Runnable[]{
                                        new Runnable() {
                                            @Override
                                            public void run() { showBigImage(fu); }
                                        },
                                        new Runnable() {
                                            @Override
                                            public void run() { saveUriToGallery(fu, false); }
                                        },
                                        null
                                });
                        return true;
                    }
                });

                iv.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) { showBigImage(fu); }
                });
                iv.setAdjustViewBounds(false);
                // 按原图比例铺满宽度，不再裁成小方块
                int scrW = getResources().getDisplayMetrics().widthPixels;
                int scrH = getResources().getDisplayMetrics().heightPixels;
                int wImg = (int) (scrW * 0.80f);
                int hImg = dp(160);
                if (bmThumb != null && bmThumb.getWidth() > 0) {
                    hImg = (int) ((float) wImg * bmThumb.getHeight() / bmThumb.getWidth());
                    int cap = (int) (scrH * 0.52f);
                    if (hImg > cap) {
                        hImg = cap;
                        wImg = (int) ((float) cap * bmThumb.getWidth() / bmThumb.getHeight());
                    }
                    if (hImg < dp(140)) hImg = dp(140);
                }
                col.addView(iv, new LinearLayout.LayoutParams(wImg, hImg));
                TextView hint = new TextView(this);
                hint.setText("");
                hint.setTextColor(0xFF9AA7B6);
                hint.setTextSize(10.5f);
                hint.setPadding(dp(2), dp(4), 0, 0);
                col.addView(hint, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }
            if (text != null && text.length() > 0) {
                tv.setTextColor(0xFF1B3A66);
                GradientDrawable none = new GradientDrawable();
                none.setColor(0x00000000);
                tv.setBackground(none);
                tv.setPadding(0, dp(8), 0, 0);
                col.addView(tv, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }
        } else {
            tv.setBackground(g);
            col.addView(tv);
        }

        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.HORIZONTAL);
        wrap.setGravity(mine ? Gravity.END : Gravity.START);
        wrap.setPadding(0, dp(4), 0, dp(4));
        // 5.152：文字消息也挂头像（以前这条分支没头像，所以“我的头像不见了”）
        View av = avatarFor(mine);
        LinearLayout.LayoutParams avLp = new LinearLayout.LayoutParams(dp(30), dp(30));
        if (mine) avLp.leftMargin = dp(8); else avLp.rightMargin = dp(8);
        if (mine) {
            wrap.addView(col);
            wrap.addView(av, avLp);
        } else {
            wrap.addView(av, avLp);
            wrap.addView(col);
        }
        msgBox.addView(wrap);
        chatLogAdd(mine ? "user" : "assistant", text, null, false);
        scroll.post(new Runnable() {
            @Override
            public void run() {
                scroll.fullScroll(View.FOCUS_DOWN);
            }
        });
    }

    /** 点图片看大图：黑底、全屏、点任意处关闭 */
    private void showBigImage(final android.net.Uri uri) {
        final android.app.Dialog d = new android.app.Dialog(this,
                android.R.style.Theme_Translucent_NoTitleBar);
        android.view.Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0xEE000000));
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
        }
        FrameLayout box = new FrameLayout(this);
        box.setBackgroundColor(0xEE000000);

        android.widget.ImageView big = new android.widget.ImageView(this);
        big.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        try {
            int wpx = getResources().getDisplayMetrics().widthPixels;
            big.setImageBitmap(decode(uri, wpx * 2));
        } catch (Throwable ignored) {}
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        blp.setMargins(dp(6), dp(40), dp(6), dp(40));
        big.setLongClickable(true);
        big.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                showActionSheet("这张图", new String[]{"⬇  保存到相册", "取消"}, new Runnable[]{
                        new Runnable() {
                            @Override
                            public void run() { saveUriToGallery(uri, false); }
                        },
                        null
                });
                return true;
            }
        });
        box.addView(big, blp);

        TextView close = new TextView(this);
        close.setText("✕");
        close.setTextColor(0xFFFFFFFF);
        close.setTextSize(22f);
        close.setPadding(dp(14), dp(10), dp(14), dp(10));
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.gravity = Gravity.TOP | Gravity.END;
        clp.topMargin = dp(28);
        clp.rightMargin = dp(8);
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { d.dismiss(); }
        });
        box.addView(close, clp);

        TextView sav = new TextView(this);
        sav.setText("⋯ 更多");
        sav.setTextColor(0xFFBBD4FF);
        sav.setTextSize(13f);
        sav.setBackgroundColor(0x66000000);
        sav.setPadding(dp(16), dp(10), dp(16), dp(10));
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        slp.bottomMargin = dp(40);
        sav.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showActionSheet("这张图", new String[]{"⬇  保存到相册", "取消"}, new Runnable[]{
                        new Runnable() {
                            @Override
                            public void run() { saveUriToGallery(uri, false); }
                        },
                        null
                });
            }
        });
        box.addView(sav, slp);

        box.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { d.dismiss(); }
        });
        d.setContentView(box);
        d.setCancelable(true);
        d.setCanceledOnTouchOutside(true);
        d.show();
    }

    private android.graphics.Bitmap decode(android.net.Uri uri, int maxW) throws Throwable {
        android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        java.io.InputStream in = getContentResolver().openInputStream(uri);
        android.graphics.BitmapFactory.decodeStream(in, null, o);
        if (in != null) in.close();
        int sample = 1;
        while (o.outWidth / sample > maxW * 2) sample *= 2;
        android.graphics.BitmapFactory.Options o2 = new android.graphics.BitmapFactory.Options();
        o2.inSampleSize = sample;
        java.io.InputStream in2 = getContentResolver().openInputStream(uri);
        android.graphics.Bitmap bm = android.graphics.BitmapFactory.decodeStream(in2, null, o2);
        if (in2 != null) in2.close();
        return bm;
    }

    // ---------- 近况摘要（可选，会花少量 token） ----------

    private boolean autoSummaryOn() {
        return getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("wb_auto_sum", true);
    }

    // ---------- 打开手机上的 App ----------

    private String openApp(String q) {
        if (q == null || q.trim().length() == 0) return "你要打开哪个 App？给个名字。";
        String key = q.trim().toLowerCase();
        android.content.pm.PackageManager pm = getPackageManager();
        android.content.Intent main = new android.content.Intent(android.content.Intent.ACTION_MAIN);
        main.addCategory(android.content.Intent.CATEGORY_LAUNCHER);
        java.util.List<android.content.pm.ResolveInfo> list = pm.queryIntentActivities(main, 0);
        String exact = null, fuzzy = null, fuzzyPkg = null;
        for (android.content.pm.ResolveInfo ri : list) {
            String label = ri.loadLabel(pm).toString();
            String pkg = ri.activityInfo.packageName;
            String ll = label.toLowerCase();
            if (ll.equals(key)) exact = ri.activityInfo.packageName + "/" + ri.activityInfo.name;
            if (fuzzy == null && ll.contains(key)) fuzzy = ri.activityInfo.packageName + "/" + ri.activityInfo.name;
            if (fuzzyPkg == null && pkg.toLowerCase().contains(key)) fuzzyPkg = pkg + "/" + ri.activityInfo.name;
        }
        String target = exact != null ? exact : (fuzzy != null ? fuzzy : fuzzyPkg);
        if (target == null) {
            // 常见 App 包名兜底
            String[][] common = {
                    {"王者荣耀", "com.tencent.tmgp.sgame"},
                    {"微信", "com.tencent.mm"},
                    {"QQ", "com.tencent.mobileqq"},
                    {"抖音", "com.ss.android.ugc.aweme"},
                    {"支付宝", "com.eg.android.AlipayGphone"},
                    {"哔哩哔哩", "tv.danmaku.bili"},
                    {"B站", "tv.danmaku.bili"},
                    {"淘宝", "com.taobao.taobao"},
                    {"设置", "com.android.settings"}
            };
            for (String[] row : common) {
                if (row[0].toLowerCase().contains(key) || key.contains(row[0].toLowerCase())) {
                    android.content.Intent li = pm.getLaunchIntentForPackage(row[1]);
                    if (li != null) {
                        li.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
                        try { startActivity(li); return "打开了「" + row[0] + "」"; }
                        catch (Throwable t) { return "找到「" + row[0] + "」但打不开：" + t.getClass().getSimpleName(); }
                    }
                }
            }
            java.util.List<String> cands = new java.util.ArrayList<>();
            java.util.Map<String, Integer> score = new java.util.HashMap<>();
            for (android.content.pm.ResolveInfo ri : list) {
                String label = ri.loadLabel(pm).toString();
                int sc = 0;
                for (int i = 0; i < key.length(); i++) {
                    char ch = key.charAt(i);
                    if (ch > 0x2E80 && label.toLowerCase().indexOf(ch) >= 0) sc++;
                }
                if (sc >= 2) score.put(label, sc);
            }
            java.util.List<java.util.Map.Entry<String, Integer>> rows =
                    new java.util.ArrayList<>(score.entrySet());
            java.util.Collections.sort(rows, new java.util.Comparator<java.util.Map.Entry<String, Integer>>() {
                @Override
                public int compare(java.util.Map.Entry<String, Integer> a,
                                   java.util.Map.Entry<String, Integer> b) {
                    return b.getValue() - a.getValue();
                }
            });
            for (int i = 0; i < rows.size() && cands.size() < 5; i++) cands.add(rows.get(i).getKey());
            if (cands.size() > 0) {
                StringBuilder cb = new StringBuilder();
                for (int i = 0; i < cands.size(); i++) {
                    if (i > 0) cb.append("、");
                    cb.append("「").append(cands.get(i)).append("」");
                }
                return "没找到叫「" + q + "」的 App。手机里名字相近的有：" + cb
                        + "。挑一个告诉我，别自己乱试别的名字。";
            }
            return "手机里没有叫「" + q + "」的 App，也没有名字相近的。可能没装，或名字完全不同——你直接把图标下那串字打给我。";
        }
        try {
            android.content.Intent li = new android.content.Intent(android.content.Intent.ACTION_MAIN);
            li.addCategory(android.content.Intent.CATEGORY_LAUNCHER);
            li.setClassName(target.split("/")[0], target.split("/")[1]);
            li.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(li);
            return "打开了「" + q + "」";
        } catch (Throwable t) {
            return "打不开：" + t.getClass().getSimpleName();
        }
    }

    private void showPhoneDialog() {
        boolean on = FishHand.ready(this);
        boolean inst = FishHand.installed(this);
        boolean local = FishHand.localDeclared(this);
        String state = on ? "手机助手已就绪：鱼鱼能读屏、能点按钮、能输入文字（现在就能用）"
                : local ? "开关没打开：在系统的无障碍列表里找到「鱼鱼」打开它就行。（这个版本每次升级后都要回来开一次）"
                : inst ? "「鱼鱼的手」装了，但开关还没打开：打开一次就行，以后鱼鱼升级也不用再开。"
                : "还没装「鱼鱼的手」：先装它，装完开一次开关，以后鱼鱼怎么升级都不用重开。";
        android.app.AlertDialog.Builder b = new android.app.AlertDialog.Builder(this)
                .setTitle("手机助手")
                .setMessage(state + "\n\n它是单独的一个小应用，专门负责读屏和点击，所以不会跟着鱼鱼本体一起被系统重置。\n\n只在本机生效，不上传任何屏幕内容。")
                .setNegativeButton("关闭", null);
        if (on) return;
        if (inst || local) {
            b.setPositiveButton("去打开开关", new android.content.DialogInterface.OnClickListener() {
                @Override
                public void onClick(android.content.DialogInterface d, int w) {
                    if (inst) {
                        FishHand.open(WorkbenchActivity.this);
                        Toast.makeText(WorkbenchActivity.this, "点里面那个「打开开关」的按钮", Toast.LENGTH_LONG).show();
                    } else {
                        try {
                            startActivity(new android.content.Intent(
                                    android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS));
                            Toast.makeText(WorkbenchActivity.this, "在列表里找「鱼鱼」并打开",
                                    Toast.LENGTH_LONG).show();
                        } catch (Throwable ignored) {}
                    }
                }
            });
        } else {
            b.setPositiveButton("装「鱼鱼的手」", new android.content.DialogInterface.OnClickListener() {
                @Override
                public void onClick(android.content.DialogInterface d, int w) {
                    Toast.makeText(WorkbenchActivity.this, "安装包一起发给你了，装完回来点这里", Toast.LENGTH_LONG).show();
                }
            });
        }
        b.show();
    }

    // ---------- 长按底部菜单（大厂那套） ----------

    private void showActionSheet(String title, String[] items, final Runnable[] actions) {
        final android.app.Dialog d = new android.app.Dialog(this,
                android.R.style.Theme_Translucent_NoTitleBar);
        android.view.Window w = d.getWindow();
        if (w != null) {
            w.setGravity(Gravity.BOTTOM);
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0x66000000));
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.WRAP_CONTENT);
        }
        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setPadding(dp(10), 0, dp(10), dp(24));

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable cg = new GradientDrawable();
        float r = dp(18);
        cg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        cg.setColor(0xFFF6F8FC);
        card.setBackground(cg);
        card.setClipToOutline(true);

        if (title != null && title.length() > 0) {
            TextView t = new TextView(this);
            t.setText(title);
            t.setTextColor(0xFF98A2B3);
            t.setTextSize(12f);
            t.setGravity(Gravity.CENTER);
            t.setPadding(dp(16), dp(14), dp(16), dp(6));
            card.addView(t);
        }
        for (int i = 0; i < items.length; i++) {
            final int idx = i;
            TextView row = new TextView(this);
            row.setText(items[i]);
            row.setTextColor(i == items.length - 1 ? 0xFF667085 : 0xFF1B3A66);
            row.setTextSize(15f);
            row.setGravity(Gravity.CENTER);
            row.setPadding(dp(16), dp(16), dp(16), dp(16));
            row.setClickable(true);
            row.setBackgroundColor(0xFFFFFFFF);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    d.dismiss();
                    if (actions != null && idx < actions.length && actions[idx] != null) {
                        try { actions[idx].run(); } catch (Throwable ignored) {}
                    }
                }
            });
            card.addView(row, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            if (i < items.length - 1) {
                View line = new View(this);
                line.setBackgroundColor(0x14000000);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
                lp.leftMargin = dp(12);
                lp.rightMargin = dp(12);
                card.addView(line, lp);
            }
        }
        outer.addView(card, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView cancel = new TextView(this);
        cancel.setText("取消");
        cancel.setTextColor(0xFF1B3A66);
        cancel.setTextSize(15f);
        cancel.setGravity(Gravity.CENTER);
        cancel.setPadding(dp(16), dp(16), dp(16), dp(16));
        GradientDrawable sg = new GradientDrawable();
        sg.setCornerRadius(dp(14));
        sg.setColor(0xFFFFFFFF);
        cancel.setBackground(sg);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { d.dismiss(); }
        });
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cl.topMargin = dp(8);
        outer.addView(cancel, cl);

        d.setContentView(outer);
        d.setCanceledOnTouchOutside(true);
        d.show();
    }

    // ---------- 存到系统相册 ----------

    private boolean needStoragePerm() {
        return android.os.Build.VERSION.SDK_INT < 29;
    }

    private void ensureStorageThen(Runnable r) {
        if (!needStoragePerm()) { r.run(); return; }
        if (checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            r.run();
            return;
        }
        requestPermissions(new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, 9001);
        Toast.makeText(this, "给了「存储」权限再点一次保存就成", Toast.LENGTH_SHORT).show();
    }

    private void saveUriToGallery(final android.net.Uri uri, final boolean video) {
        ensureStorageThen(new Runnable() {
            @Override
            public void run() {
                try {
                    if ("file".equals(uri.getScheme())) {
                        saveToGallery(new java.io.File(uri.getPath()), video);
                        return;
                    }
                    java.io.File tmp = new java.io.File(getFilesDir(), "chat_media/tmp_"
                            + System.currentTimeMillis() + (video ? ".mp4" : ".jpg"));
                    tmp.getParentFile().mkdirs();
                    java.io.InputStream in = getContentResolver().openInputStream(uri);
                    java.io.FileOutputStream fo = new java.io.FileOutputStream(tmp);
                    byte[] b = new byte[8192];
                    int n;
                    while ((n = in.read(b)) > 0) fo.write(b, 0, n);
                    in.close();
                    fo.flush();
                    fo.close();
                    saveToGallery(tmp, video);
                } catch (Throwable t) {
                    toastOnUi("保存失败：" + t.getClass().getSimpleName());
                }
            }
        });
    }

    private void saveToGallery(final java.io.File f, final boolean video) {
        if (f == null || !f.exists()) { toastOnUi("文件不见了，保存不了"); return; }
        try {
            String name = (video ? "yuyu_" : "yuyu_") + System.currentTimeMillis()
                    + (video ? ".mp4" : ".jpg");
            android.content.ContentValues cv = new android.content.ContentValues();
            String mime = video ? "video/mp4" : "image/jpeg";
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                cv.put("_display_name", name);
                cv.put("mime_type", mime);
                cv.put("relative_path", video ? "DCIM/鱼鱼" : "Pictures/鱼鱼");
                cv.put("is_pending", 1);
            } else {
                cv.put("_display_name", name);
                cv.put("mime_type", mime);
            }
            android.net.Uri coll = video
                    ? android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                    : android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
            android.net.Uri out = getContentResolver().insert(coll, cv);
            if (out == null) { toastOnUi("相册拒绝了这次保存"); return; }
            java.io.InputStream in = new java.io.FileInputStream(f);
            java.io.OutputStream os = getContentResolver().openOutputStream(out);
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0) os.write(b, 0, n);
            in.close();
            os.flush();
            os.close();
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                android.content.ContentValues fin = new android.content.ContentValues();
                fin.put("is_pending", 0);
                getContentResolver().update(out, fin, null, null);
            }
            toastOnUi(video ? "视频已存到相册（相册/DCIM/鱼鱼）" : "图片已存到相册");
        } catch (Throwable t) {
            toastOnUi("保存失败：" + t.getClass().getSimpleName());
        }
    }

    private void toastOnUi(final String msg) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                Toast.makeText(WorkbenchActivity.this, msg, Toast.LENGTH_SHORT).show();
            }
        });
    }

    // 应用内视频播放（全屏，点右下角关）
    private void showVideoPlayer(final android.net.Uri uri) {
        final android.app.Dialog dlg = new android.app.Dialog(this,
                android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        LinearLayout lay = new LinearLayout(this);
        lay.setOrientation(LinearLayout.VERTICAL);
        lay.setBackgroundColor(0xFF000000);

        android.widget.VideoView vv = new android.widget.VideoView(this);
        android.widget.MediaController mc = new android.widget.MediaController(this);
        mc.setAnchorView(vv);
        vv.setMediaController(mc);
        lay.addView(vv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        TextView tip = new TextView(this);
        tip.setText("长按画面出菜单 · 右下角关闭");
        tip.setTextColor(0xFF9AA7B6);
        tip.setTextSize(12f);
        tip.setPadding(dp(14), dp(10), dp(14), dp(10));
        bar.addView(tip, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView more = new TextView(this);
        more.setText("⋯ 更多");
        more.setTextColor(0xFF7FD3A8);
        more.setTextSize(13f);
        more.setPadding(dp(14), dp(10), dp(14), dp(10));
        more.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showActionSheet("这段视频", new String[]{"⬇  保存到相册", "取消"}, new Runnable[]{
                        new Runnable() {
                            @Override
                            public void run() { saveUriToGallery(uri, true); }
                        },
                        null
                });
            }
        });
        bar.addView(more);

        TextView close = new TextView(this);
        close.setText("✕ 关闭");
        close.setTextColor(0xFF7FB0FF);
        close.setTextSize(13f);
        close.setPadding(dp(14), dp(10), dp(16), dp(10));
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { dlg.dismiss(); }
        });
        bar.addView(close);
        lay.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        dlg.setContentView(lay);

        vv.setLongClickable(true);
        vv.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                showActionSheet("这段视频", new String[]{"⬇  保存到相册", "取消"}, new Runnable[]{
                        new Runnable() {
                            @Override
                            public void run() { saveUriToGallery(uri, true); }
                        },
                        null
                });
                return true;
            }
        });
        vv.setOnCompletionListener(new android.media.MediaPlayer.OnCompletionListener() {
            @Override
            public void onCompletion(android.media.MediaPlayer mp) {
                Toast.makeText(WorkbenchActivity.this, "放完了", Toast.LENGTH_SHORT).show();
            }
        });
        dlg.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(android.content.DialogInterface di) {
                try { vv.stopPlayback(); } catch (Throwable ignored) {}
            }
        });
        dlg.show();
        try {
            vv.setVideoURI(uri);
            vv.start();
        } catch (Throwable t) {
            Toast.makeText(this, "这个视频放不出来，可能文件坏了", Toast.LENGTH_SHORT).show();
        }
    }

    // ---------- 图生视频（把立绘动起来） ----------

    private String vidBasePref() {
        String v = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_VID_BASE, "");
        if (v == null) return "";
        v = v.trim();
        while (v.endsWith("/")) v = v.substring(0, v.length() - 1);
        return v;
    }

    private String vidBase() {
        return vidBasePref();
    }

    private String vidKeyPref() {
        String v = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_VID_KEY, "");
        return v == null ? "" : v.trim();
    }

    private String vidKey() {
        return vidKeyPref();
    }

    private boolean videoReady() {
        return vidKey() != null && vidKey().trim().length() > 0;
    }

    private String genVideo(String prompt, int seconds) {
        if (vidBase() == null || vidBase().trim().length() == 0 || !videoReady()) {
            return "做视频得先填外部服务：⋯ →「接口设置」→「外部生图服务」，把地址、模型、API Key 填好再来。";
        }
        if (prompt == null) prompt = "";
        prompt = prompt.trim();
        if (prompt.length() == 0) prompt = "镜头固定，人物轻轻呼吸，头发和鲸鱼尾巴微微摆动，星星微微闪烁";
        if (seconds < 3) seconds = 5;
        if (seconds > 10) seconds = 10;
        String img = lastUserImagePath;
        String dataUri = null;
        if (img != null && img.length() > 0) dataUri = videoImageDataUrl(img);
        boolean zhipu = vidBase().contains("bigmodel");
        try {
            String createUrl = zhipu ? (vidBase() + "/videos/generations")
                    : (vidBase() + "/contents/generations/tasks");
            java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(createUrl).openConnection();
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setConnectTimeout(10000);
            c.setReadTimeout(60000);
            c.setRequestProperty("Content-Type", "application/json");
            c.setRequestProperty("Authorization", "Bearer " + vidKey());

            JSONObject body = new JSONObject();
            body.put("model", vidModel());
            if (zhipu) {
                body.put("prompt", prompt);
                if (dataUri != null) body.put("image_url", dataUri);
                body.put("size", "1080x1920");
            } else {
                JSONArray content = new JSONArray();
                JSONObject txt = new JSONObject();
                txt.put("type", "text");
                txt.put("text", prompt + " --ratio 9:16 --dur " + seconds + " --watermark false");
                content.put(txt);
                if (dataUri != null) {
                    JSONObject im = new JSONObject();
                    im.put("type", "image_url");
                    JSONObject inner = new JSONObject();
                    inner.put("url", dataUri);
                    im.put("image_url", inner);
                    im.put("role", "first_frame");
                    content.put(im);
                }
                body.put("content", content);
            }

            java.io.OutputStream os = c.getOutputStream();
            os.write(body.toString().getBytes("UTF-8"));
            os.flush();
            os.close();
            int code = c.getResponseCode();
            String rb = readAll(code >= 400 ? c.getErrorStream() : c.getInputStream());
            c.disconnect();
            if (code >= 400) {
                if (rb.contains("ModelNotOpen"))
                    return "这个视频模型没在火山控制台开通，去「模型广场」开通 Seedance。原始信息：" + imgCut(rb, 200);
                if (rb.indexOf("1113") >= 0 || rb.contains("余额") || rb.contains("insufficient"))
                    return "账户余额/额度不足：" + imgCut(rb, 200);
                return "创建视频任务失败 HTTP " + code + "：" + imgCut(rb, 240);
            }
            String taskId = "";
            try {
                JSONObject jo = new JSONObject(rb);
                taskId = jo.optString("id", "");
                if (taskId.length() == 0) taskId = jo.optString("task_id", "");
            } catch (Throwable ignored) {}
            if (taskId.length() == 0) return "任务没建起来：" + imgCut(rb, 240);

            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    addBubble("鱼鱼", "正在生成视频（一般 30~90 秒，先别催我～）", false);
                }
            });

            String videoUrl = "";
            for (int i = 0; i < 45; i++) {
                try { Thread.sleep(4000); } catch (Throwable ignored) {}
                try {
                    String pollUrl = zhipu ? (vidBase() + "/async-result/" + taskId)
                            : (vidBase() + "/contents/generations/tasks/" + taskId);
                    java.net.HttpURLConnection g = (java.net.HttpURLConnection) new java.net.URL(pollUrl).openConnection();
                    g.setRequestMethod("GET");
                    g.setRequestProperty("Authorization", "Bearer " + vidKey());
                    g.setConnectTimeout(10000);
                    g.setReadTimeout(30000);
                    int gc = g.getResponseCode();
                    String gs = readAll(gc >= 400 ? g.getErrorStream() : g.getInputStream());
                    g.disconnect();
                    JSONObject jo = new JSONObject(gs);
                    if (zhipu) {
                        String st = jo.optString("task_status", "");
                        if ("FAIL".equals(st)) return "视频生成失败：" + imgCut(gs, 200);
                        if ("SUCCESS".equals(st)) {
                            JSONArray vr = jo.optJSONArray("video_result");
                            if (vr != null && vr.length() > 0) {
                                JSONObject v0 = vr.optJSONObject(0);
                                if (v0 != null) videoUrl = v0.optString("url", "");
                            }
                            if (videoUrl.length() == 0) videoUrl = jo.optString("url", "");
                            break;
                        }
                    } else {
                        String st = jo.optString("status", "");
                        if ("failed".equals(st) || "cancelled".equals(st)) return "视频生成失败：" + imgCut(gs, 200);
                        if ("succeeded".equals(st)) {
                            JSONObject cont = jo.optJSONObject("content");
                            if (cont != null) videoUrl = cont.optString("video_url", "");
                            if (videoUrl.length() == 0) videoUrl = jo.optString("video_url", "");
                            break;
                        }
                    }
                } catch (Throwable ignored) {}
            }
            if (videoUrl.length() < 8) return "等了三分多钟视频还没出来，可能排队。过一会儿再让我试一次。";

            java.io.InputStream in = new java.net.URL(videoUrl).openStream();
            java.io.File dir = new java.io.File(getFilesDir(), "chat_media");
            dir.mkdirs();
            java.io.File out = new java.io.File(dir, "vid_" + System.currentTimeMillis() + ".mp4");
            java.io.FileOutputStream fos = new java.io.FileOutputStream(out);
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) fos.write(buf, 0, n);
            in.close();
            fos.flush();
            fos.close();
            final android.net.Uri uri = android.net.Uri.fromFile(out);
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    addMediaBubble("（视频好了，点 ▶ 看）", uri, true, "gen.mp4");
                    scroll.fullScroll(View.FOCUS_DOWN);
                }
            });
            return "视频已生成：" + out.getAbsolutePath();
        } catch (Throwable e) {
            String m = e.getMessage();
            return "生成视频出错：" + e.getClass().getSimpleName() + (m == null ? "" : " " + m);
        }
    }

    private String readAll(java.io.InputStream is) {
        StringBuilder sb = new StringBuilder();
        try {
            if (is == null) return "";
            java.io.BufferedReader br = new java.io.BufferedReader(new java.io.InputStreamReader(is, "UTF-8"));
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            br.close();
        } catch (Throwable ignored) {}
        return sb.toString();
    }

    // 压到 1080 宽、JPEG 质量 88，再转 data URL（智谱限制 5MB）
    private String videoImageDataUrl(String path) {
        try {
            java.io.File f = new java.io.File(path);
            if (!f.exists()) return null;
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeFile(path, o);
            int scale = 1;
            while (o.outWidth / scale > 1080) scale *= 2;
            android.graphics.BitmapFactory.Options o2 = new android.graphics.BitmapFactory.Options();
            o2.inSampleSize = scale;
            android.graphics.Bitmap bm = android.graphics.BitmapFactory.decodeFile(path, o2);
            if (bm == null) return null;
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            bm.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, bos);
            bm.recycle();
            byte[] b = bos.toByteArray();
            if (b.length > 4 * 1024 * 1024) return null;
            return "data:image/jpeg;base64," + android.util.Base64.encodeToString(b, android.util.Base64.NO_WRAP);
        } catch (Throwable t) {
            return null;
        }
    }

    // ---------- HTML 动画预览（不靠外部浏览器） ----------

    private String showHtmlCard(String path) {
        java.io.File f = new java.io.File(workDir(), path);
        if (!f.exists()) {
            // 也允许传绝对路径
            f = new java.io.File(path);
        }
        if (!f.exists()) return "找不到这个文件：" + path;
        final String abs = f.getAbsolutePath();
        final String name = f.getName();
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                LinearLayout col = new LinearLayout(WorkbenchActivity.this);
                col.setOrientation(LinearLayout.VERTICAL);
                GradientDrawable bg = new GradientDrawable();
                bg.setCornerRadius(dp(14));
                bg.setColor(0xFFEFF5FF);
                bg.setStroke(dp(1), 0xFFD3E2FB);
                col.setBackground(bg);
                col.setPadding(dp(14), dp(10), dp(14), dp(10));
                col.setClickable(true);

                TextView title = new TextView(WorkbenchActivity.this);
                title.setText("▶  " + name + "（点一下直接在聊天里播放）");
                title.setTextColor(0xFF1B3A66);
                title.setTextSize(13f);
                col.addView(title);

                TextView sub = new TextView(WorkbenchActivity.this);
                sub.setText("动画会在全屏窗口里跑起来，不用去浏览器");
                sub.setTextColor(0xFF98A3B2);
                sub.setTextSize(10.5f);
                sub.setPadding(0, dp(3), 0, 0);
                col.addView(sub);

                col.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) { showHtmlPreview(abs); }
                });

                LinearLayout wrap = new LinearLayout(WorkbenchActivity.this);
                wrap.setOrientation(LinearLayout.HORIZONTAL);
                wrap.setGravity(Gravity.END);
                wrap.setPadding(0, dp(4), 0, dp(4));
                wrap.addView(col);
                msgBox.addView(wrap);
                scroll.post(new Runnable() {
                    @Override
                    public void run() { scroll.fullScroll(View.FOCUS_DOWN); }
                });
                chatLogAdd("assistant", "（动画）" + name, null, false);
            }
        });
        return "已经在聊天里放好了「" + name + "」的播放卡片，用户点一下就能看动画，不用离开 App。";
    }

    private void showHtmlPreview(final String absPath) {
        final android.app.Dialog d = new android.app.Dialog(this,
                android.R.style.Theme_Translucent_NoTitleBar);
        android.view.Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0xFFFFFFFF));
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
        }
        FrameLayout box = new FrameLayout(this);
        box.setBackgroundColor(0xFFFFFFFF);

        android.webkit.WebView wv = new android.webkit.WebView(this);
        android.webkit.WebSettings ws = wv.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setAllowFileAccess(true);
        ws.setAllowFileAccessFromFileURLs(true);
        ws.setAllowUniversalAccessFromFileURLs(true);
        ws.setMediaPlaybackRequiresUserGesture(false);
        wv.setBackgroundColor(0xFFFFFFFF);
        wv.loadUrl("file://" + absPath);
        box.addView(wv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        TextView close = new TextView(this);
        close.setText("✕");
        close.setTextColor(0xFF22303F);
        close.setTextSize(20f);
        close.setPadding(dp(14), dp(10), dp(14), dp(10));
        GradientDrawable cb = new GradientDrawable();
        cb.setCornerRadius(dp(20));
        cb.setColor(0xCCFFFFFF);
        close.setBackground(cb);
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.gravity = Gravity.TOP | Gravity.END;
        clp.topMargin = dp(36);
        clp.rightMargin = dp(16);
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { d.dismiss(); }
        });
        box.addView(close, clp);

        d.setContentView(box);
        d.setCancelable(true);
        d.show();
    }

    // ---------- 上下文压缩（聊很久也不会撑爆） ----------

    /** 粗略估算历史占多少 token（中文约 1.6 字 = 1 token） */
    private int approxTokens() {
        int chars = 0;
        for (int i = 0; i < history.length(); i++) {
            JSONObject m = history.optJSONObject(i);
            if (m == null) continue;
            String c = m.optString("content", "");
            if (c != null) chars += c.length();
        }
        return (int) (chars / 1.6f);
    }

    private static final int COMPACT_AT_TOKENS = 55000;
    private static final int COMPACT_KEEP = 8;   // 保留最近 4 轮原文

    /** 历史太长时，把最早的对话压成一段摘要，只留最近几轮原文 */
    private boolean compactHistoryIfNeeded(boolean force) {
        if (history.length() <= COMPACT_KEEP + 4) return false;
        int est = approxTokens();
        if (!force && est < COMPACT_AT_TOKENS) return false;
        final String key = DeepSeekBalance.getKey(this);
        if (key.length() < 8) return false;

        JSONArray oldMsgs = new JSONArray();
        int cutEnd = history.length() - COMPACT_KEEP;
        for (int i = 0; i < cutEnd; i++) {
            JSONObject m = history.optJSONObject(i);
            if (m == null) continue;
            String role = m.optString("role");
            if (!"user".equals(role) && !"assistant".equals(role)) continue;
            if (m.opt("content") instanceof JSONArray) continue;
            oldMsgs.put(m);
        }
        if (oldMsgs.length() < 4) return false;

        String sum = null;
        try {
            HttpURLConnection conn = (HttpURLConnection) new URL(
                    "https://api.deepseek.com/chat/completions").openConnection();
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(60000);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            conn.setRequestProperty("Authorization", "Bearer " + key);

            JSONObject body = new JSONObject();
            body.put("model", "deepseek-chat");
            body.put("max_tokens", 900);
            JSONArray msgs = new JSONArray();
            JSONObject sys = new JSONObject();
            sys.put("role", "system");
            sys.put("content", "你在帮一段手机聊天做「无损要点压缩」。把下面这段较早的对话压成中文摘要，"
                    + "必须保留：用户怎么称呼自己、说过的个人事实（工作/生活/设备/项目）、明确要求过的偏好、"
                    + "已经做完和还没做完的事、以及鱼鱼答应过的事。可以丢掉的：寒暄、重复的话、中间的试错。"
                    + "用分条短句写，总长不超过 500 字，直接输出摘要正文，不要开场白。");
            msgs.put(sys);
            for (int i = 0; i < oldMsgs.length(); i++) msgs.put(oldMsgs.get(i));
            body.put("messages", msgs);

            java.io.OutputStream os = conn.getOutputStream();
            os.write(body.toString().getBytes("UTF-8"));
            os.flush();
            os.close();
            if (conn.getResponseCode() < 400) {
                java.io.BufferedReader br = new java.io.BufferedReader(
                        new java.io.InputStreamReader(conn.getInputStream(), "UTF-8"));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
                br.close();
                JSONObject jo = new JSONObject(sb.toString());
                JSONArray choices = jo.optJSONArray("choices");
                if (choices != null && choices.length() > 0) {
                    JSONObject c0 = choices.optJSONObject(0);
                    JSONObject msg = c0 == null ? null : c0.optJSONObject("message");
                    if (msg != null) sum = msg.optString("content", "");
                }
            }
            conn.disconnect();
        } catch (Throwable t) {
            sum = null;
        }
        if (sum == null || sum.trim().length() < 10) {
            final String why = "上下文压缩没成功（网络或接口问题），这次先把旧对话原样留着继续。";
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    if (force) Toast.makeText(WorkbenchActivity.this, why, Toast.LENGTH_SHORT).show();
                    logTrace("  ⚠ 上下文压缩失败，跳过");
                }
            });
            return false;
        }

        sum = sum.trim();
        if (sum.length() > 1200) sum = sum.substring(0, 1200) + "…";

        JSONArray nh = new JSONArray();
        try {
            JSONObject u = new JSONObject();
            u.put("role", "user");
            u.put("content", "【早期对话摘要（更早的原文已压缩）】\n" + sum);
            JSONObject a = new JSONObject();
            a.put("role", "assistant");
            a.put("content", "（记住了前面的重点，接着聊。）");
            nh.put(u);
            nh.put(a);
            for (int i = cutEnd; i < history.length(); i++) {
                JSONObject m = history.optJSONObject(i);
                if (m != null) nh.put(m);
            }
        } catch (Throwable ignored) {
            return false;
        }
        int beforeTok = est;
        history = nh;
        saveHistory();
        final int bTok = beforeTok;
        final int cutN = cutEnd;
        final int newTok = approxTokens();
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                logTrace("  ⇢ 上下文压缩：" + cutN + " 条旧消息 → 摘要，" + bTok + " tok → " + newTok + " tok");
                updateFoot();
                if (force) Toast.makeText(WorkbenchActivity.this,
                        "压缩完成：" + bTok + " tok → " + newTok + " tok，还能接着聊很久",
                        Toast.LENGTH_LONG).show();
            }
        });
        return true;
    }

    private void maybeSummarize() {
        if (!autoSummaryOn()) return;
        if (DeepSeekBalance.getKey(this).length() < 8) return;
        int n = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("wb_sum_count", 0) + 1;
        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt("wb_sum_count", n).apply();
        if (n % 10 != 0) return;
        summarizeNow(false);
    }

    /** 压缩近况：把最近对话交给模型，压成两三句关于“你”的摘要 */
    private void summarizeNow(final boolean manual) {
        final String key = DeepSeekBalance.getKey(this);
        if (key.length() < 8) {
            if (manual) Toast.makeText(this, "要先填 DeepSeek API Key 才能压缩", Toast.LENGTH_SHORT).show();
            return;
        }
        if (manual) Toast.makeText(this, "正在压缩近况…", Toast.LENGTH_SHORT).show();

        final JSONArray src = new JSONArray();
        for (int i = 0; i < history.length(); i++) {
            JSONObject m = history.optJSONObject(i);
            if (m != null) src.put(m);
        }

        new Thread(new Runnable() {
            @Override
            public void run() {
                String out = null;
                try {
                    HttpURLConnection conn = (HttpURLConnection) new URL(
                            "https://api.deepseek.com/chat/completions").openConnection();
                    conn.setRequestMethod("POST");
                    conn.setDoOutput(true);
                    conn.setConnectTimeout(15000);
                    conn.setReadTimeout(45000);
                    conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                    conn.setRequestProperty("Authorization", "Bearer " + key);

                    JSONObject body = new JSONObject();
                    body.put("model", "deepseek-chat");
                    JSONArray msgs = new JSONArray();
                    JSONObject sys = new JSONObject();
                    sys.put("role", "system");
                    sys.put("content", "从下面的对话里，抽取关于「用户」的重要信息，压成 2~3 句中文短句："
                            + "他在忙什么、心情/状态如何、有什么偏好或计划。只写事实，不要客套，不要写「用户」二字，"
                            + "不要用列表，总长不超过 80 字。没信息就输出空字符串。");
                    msgs.put(sys);
                    for (int i = Math.max(0, src.length() - 24); i < src.length(); i++) {
                        JSONObject m = src.optJSONObject(i);
                        if (m == null) continue;
                        String role = m.optString("role");
                        if (!"user".equals(role) && !"assistant".equals(role)) continue;
                        if (m.opt("content") instanceof JSONArray) continue;
                        msgs.put(m);
                    }
                    body.put("messages", msgs);
                    body.put("temperature", 0.3);
                    body.put("max_tokens", 300);

                    OutputStream os = conn.getOutputStream();
                    os.write(body.toString().getBytes("UTF-8"));
                    os.flush();
                    os.close();

                    if (conn.getResponseCode() == 200) {
                        BufferedReader br = new BufferedReader(new InputStreamReader(
                                conn.getInputStream(), "UTF-8"));
                        StringBuilder sb = new StringBuilder();
                        String line;
                        while ((line = br.readLine()) != null) sb.append(line);
                        br.close();
                        JSONObject r = new JSONObject(sb.toString());
                        out = r.getJSONArray("choices").getJSONObject(0)
                                .getJSONObject("message").getString("content").trim();
                    }
                } catch (Throwable ignored) {}

                final String fo = out;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (fo != null && fo.length() > 0 && fo.length() <= 400) {
                            FishMemory.setFact(WorkbenchActivity.this, "summary", fo);
                            if (manual) {
                                addBubble("鱼鱼", "记好了：\n" + fo, false);
                            }
                        } else if (manual) {
                            Toast.makeText(WorkbenchActivity.this, "这次没提取出什么", Toast.LENGTH_SHORT).show();
                        }
                    }
                });
            }
        }).start();
    }

    /** 每轮用最新记忆重写 system 消息 */
    private void refreshSystemPrompt() {
        try {
            if (history.length() == 0) return;
            JSONObject sys = new JSONObject();
            sys.put("role", "system");
            sys.put("content", systemPrompt());
            history.put(0, sys);
        } catch (Throwable ignored) {}
    }

    private void historyInitIfNeeded() {
        if (history.length() == 0) historyInit();
    }

    // ---------- 历史持久化 ----------

    private void saveHistory() {
        try {
            java.io.File hf = new java.io.File(getFilesDir(), "wb_chat.json");
            // 只留最近 24 条，再把超长文本截断，保证 prefs 不变胖
            // 不再因为条数把老对话丢掉；太长时交给上下文压缩处理
            while (history.length() > 600) history.remove(0);
            String s = history.toString();
            java.io.FileOutputStream fo = new java.io.FileOutputStream(hf, false);
            fo.write(s.getBytes("UTF-8"));
            fo.flush();
            fo.close();
            saveSession();
        } catch (Throwable ignored) {}
    }

    /** 按本地聊天记录还原气泡（文字 + 图片），保证重进工作台图还在 */
    private boolean bubblesRestored = false;

    /** 记录文件全坏时的兜底：从最近的会话文件把文字铺回来 */
    private void restoreFromSessionFile() throws Exception {
        java.io.File[] fs = sessDir().listFiles();
        if (fs == null || fs.length == 0) return;
        java.io.File newest = null;
        for (java.io.File f : fs) {
            if (!f.isFile() || !f.getName().endsWith(".json")) continue;
            if (newest == null || f.lastModified() > newest.lastModified()) newest = f;
        }
        if (newest == null) return;
        String s = readAll(new java.io.FileInputStream(newest));
        JSONArray h = new JSONObject(s).optJSONArray("hist");
        if (h == null || h.length() == 0) return;
        int begin = Math.max(0, h.length() - 40);
        for (int i = begin; i < h.length(); i++) {
            JSONObject m = h.optJSONObject(i);
            if (m == null) continue;
            String role = m.optString("role", "");
            if (!"user".equals(role) && !"assistant".equals(role)) continue;
            String c = m.optString("content", "");
            if (c.length() == 0) continue;
            addBubble("user".equals(role) ? "我" : "鱼鱼", c, "user".equals(role));
        }
        bubblesRestored = true;
        logTrace("· 从会话文件兜底铺回 " + h.length() + " 条");
    }

    private boolean restoreChatLog() {
        if (bubblesRestored) return true;
        JSONArray ok = null;
        for (String name : new String[]{"wb_chat_log.json", "wb_chat_log.bak"}) {
            try {
                java.io.File f = new java.io.File(getFilesDir(), name);
                if (!f.exists() || f.length() == 0) continue;
                java.io.BufferedReader br = new java.io.BufferedReader(
                        new java.io.InputStreamReader(new java.io.FileInputStream(f), "UTF-8"));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
                br.close();
                JSONArray arr = new JSONArray(sb.toString());
                if (arr.length() > 0) { ok = arr; break; }
            } catch (Throwable ignored) {}
        }
        if (ok == null) return false;
        try {
            java.io.File f = new java.io.File(getFilesDir(), "wb_chat_log.json");
            if (!f.exists()) return false;
            java.io.BufferedReader br = new java.io.BufferedReader(
                    new java.io.InputStreamReader(new java.io.FileInputStream(f), "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            br.close();
            if (sb.length() == 0) return false;
            JSONArray arr = ok;
            if (arr.length() == 0) return false;
            int begin = Math.max(0, arr.length() - 200);
            restoring = true;
            bubblesRestored = true;
            boolean rendered = false;
            for (int i = begin; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String role = o.optString("role", "assistant");
                boolean mine = "user".equals(role);
                String text = o.optString("text", "");
                String media = o.optString("media", "");
                boolean video = o.optBoolean("video", false);
                boolean hasMedia = media != null && media.length() > 2
                        && new java.io.File(media).exists();
                if (hasMedia) {
                    addMediaBubble(text, android.net.Uri.fromFile(new java.io.File(media)),
                            video, new java.io.File(media).getName(), mine);
                    rendered = true;
                } else if (text != null && text.trim().length() > 0) {
                    addBubble(mine ? "我" : "鱼鱼", text, mine);
                    rendered = true;
                }
            }
            restoring = false;
            chatLog = arr;
            return rendered;
        } catch (Throwable t) {
            restoring = false;
            return false;
        }
    }

    /** 出问题时把坏文件留个副本，别覆盖掉用户唯一的记录 */
    private void keepChatBackup(String name) {
        try {
            java.io.File f = new java.io.File(getFilesDir(), name);
            if (!f.exists()) return;
            java.io.File bak = new java.io.File(getFilesDir(), name + ".bak");
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            java.io.FileOutputStream out = new java.io.FileOutputStream(bak, false);
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            in.close();
            out.close();
        } catch (Throwable ignored) {}
    }

    private boolean restoreHistory() {
        try {
            java.io.File hf = new java.io.File(getFilesDir(), "wb_chat.json");
            if (!hf.exists()) return false;
            java.io.BufferedReader hr = new java.io.BufferedReader(new java.io.InputStreamReader(
                    new java.io.FileInputStream(hf), "UTF-8"));
            StringBuilder hsb = new StringBuilder();
            String hl;
            while ((hl = hr.readLine()) != null) hsb.append(hl);
            hr.close();
            String s = hsb.toString();
            if (s.length() == 0) return false;
            if (s.length() > 40000000) return false;
            // 老版本遗留在 prefs 里的大记录，顺手清掉
            getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_HISTORY).apply();
            JSONArray arr = new JSONArray(s);
            // 刷新人设（称呼可能改过）
            historyInit();
            boolean any = false;
            int begin = Math.max(0, arr.length() - 60);   // 只还原最近 40 条，避免一次铺太多气泡
            for (int i = begin; i < arr.length(); i++) {
                JSONObject m = arr.optJSONObject(i);
                if (m == null) continue;
                String role = m.optString("role", "");
                if (!"user".equals(role) && !"assistant".equals(role)) continue;
                String content = m.optString("content", "");
                if (content.length() == 0) continue;
                JSONObject c = new JSONObject();
                c.put("role", role);
                c.put("content", content);
                history.put(c);
                any = true;
            }
            return any;
        } catch (Throwable t) {
            return false;
        }
    }

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }
}
