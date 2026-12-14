package com.dsha.petfloat;

import android.app.Activity;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

/**
 * 原生 DeepSeekHarness 外壳（5.13 手感版）。
 * 目的：去掉白屏闪、空白等待、断线白页、下拉无反应。
 * 结构：深色底 + WebView + 顶部细进度 + 自绘下拉刷新 + 断线遮罩自动重连。
 */
public class HarnessWebActivity extends Activity {

    public static final String KEY_URL = "wb_harness_url";
    public static final String KEY_PAIR_HOST = "wb_pair_host";
    public static final String KEY_PAIR_PORT = "wb_pair_port";

    private static final int C_BG = 0xFFFFFFFF;
    private static final int C_CARD = 0xFFF1F5FB;
    private static final int C_TEXT = 0xFF1B2733;
    private static final int C_SUB = 0xFF7C8798;
    private static final int C_ACCENT = 0xFF3B7BE0;

    private WebView web;
    private ProgressBar bar;
    private FrameLayout overlay;
    private TextView overlayTitle, overlayDesc;
    private FrameLayout refreshHead;
    private TextView refreshIcon;
    private View overlaySpinner;

    private static final String KEY_ENGINE = "wb_engine_src";   // "local" | "pc"
    private TextView pillToggle;

    private final Handler ui = new Handler();
    private boolean pageOk = false;
    private boolean autoRetry = false;
    private int retryCount = 0;

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics());
    }

    public static String normUrl(String in) {
        String u = String.valueOf(in).trim();
        if (u.length() == 0) return "";
        if (!u.startsWith("http://") && !u.startsWith("https://")) u = "http://" + u;
        return u;
    }

    private android.content.SharedPreferences sp() {
        return getSharedPreferences("petfloat", Context.MODE_PRIVATE);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Window w = getWindow();
        if (Build.VERSION.SDK_INT >= 21) {
            w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            w.setStatusBarColor(0xFFFFFFFF);
            w.setNavigationBarColor(0xFFFFFFFF);
            // 白底配深色图标
            w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        }
        if (sp().getString(KEY_PAIR_HOST, "").length() == 0) {
            sp().edit().putString(KEY_PAIR_HOST, "192.168.0.110").apply();
        }

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(C_BG);

        web = new WebView(this);
        web.setBackgroundColor(C_BG);
        WebSettings st = web.getSettings();
        st.setJavaScriptEnabled(true);
        st.setDomStorageEnabled(true);
        st.setDatabaseEnabled(true);
        st.setAllowFileAccess(true);
        st.setLoadWithOverviewMode(true);
        st.setUseWideViewPort(true);
        st.setJavaScriptCanOpenWindowsAutomatically(true);
        st.setSupportMultipleWindows(false);
        st.setCacheMode(WebSettings.LOAD_DEFAULT);
        st.setMediaPlaybackRequiresUserGesture(false);
        if (Build.VERSION.SDK_INT >= 21) {
            st.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        }
        if (Build.VERSION.SDK_INT >= 29) {
            // App 主题一旦是深色，WebView 会把网页强制压成黑，这里明确关掉
            try {
                st.setForceDark(WebSettings.FORCE_DARK_OFF);
            } catch (Throwable ignored) { }
        }
        CookieManager.getInstance().setAcceptCookie(true);
        if (Build.VERSION.SDK_INT >= 21) {
            CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
        }

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, String url) {
                if (url != null && (url.startsWith("http://") || url.startsWith("https://"))) return false;
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                } catch (Throwable t) { }
                return true;
            }

            @Override
            public void onReceivedError(WebView v, int code, String desc, String failingUrl) {
                super.onReceivedError(v, code, desc, failingUrl);
                pageOk = false;
                if (failingUrl != null && failingUrl.startsWith("http")) {
                    showOverlay("连不上 Harness", "手机现在找不到电脑上的 Harness。\n"
                            + "检查：电脑的启动脚本窗口没关、两台设备在同一个 WiFi。\n地址：" + hostPort(),
                            true);
                    scheduleAutoRetry();
                }
            }

            @Override
            public void onPageFinished(WebView v, String url) {
                super.onPageFinished(v, url);
                bar.setVisibility(View.GONE);
                pageOk = true;
                retryCount = 0;
                hideOverlay();
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView v, int p) {
                bar.setVisibility(p >= 92 ? View.GONE : View.VISIBLE);
                bar.setProgress(p);
            }
        });

        root.addView(web, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        if (Build.VERSION.SDK_INT >= 21) {
            bar.setProgressTintList(android.content.res.ColorStateList.valueOf(C_ACCENT));
        }
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(2));
        plp.gravity = Gravity.TOP;
        root.addView(bar, plp);

        refreshHead = new FrameLayout(this);
        GradientDrawable rg = new GradientDrawable();
        rg.setShape(GradientDrawable.OVAL);
        rg.setColor(C_CARD);
        rg.setStroke(dp(1), 0x223B7BE0);
        refreshHead.setBackground(rg);
        refreshIcon = new TextView(this);
        refreshIcon.setText("↓");
        refreshIcon.setTextColor(C_SUB);
        refreshIcon.setTextSize(16f);
        refreshIcon.setGravity(Gravity.CENTER);
        refreshHead.addView(refreshIcon, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        FrameLayout.LayoutParams rhp = new FrameLayout.LayoutParams(dp(44), dp(44));
        rhp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        rhp.topMargin = dp(10);
        refreshHead.setAlpha(0f);
        root.addView(refreshHead, rhp);

        overlay = buildOverlay();
        if (pillToggle != null) pillToggle.setText("local".equals(engineSrc()) ? "改用电脑" : "改用本机");
        root.addView(overlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(root);
        installPullRefresh();

        if ("local".equals(engineSrc())) {
            startLocal();
        } else {
            startPc();
        }

        if (getIntent() != null && "pair".equals(getIntent().getStringExtra("wb_open"))) {
            pairDialog();
        }
    }

    private String engineSrc() {
        return sp().getString(KEY_ENGINE, "local");
    }

    /** 本机引擎：整台手机自己跑 Ubuntu + Node + dsh，不连电脑 */
    private void startLocal() {
        if (LocalEngine.get(this).isRunning()) {
            pageOk = false;
            web.loadUrl(LocalEngine.get(this).url());
            hideOverlay();
            return;
        }
        showOverlay("正在准备本机引擎", "第一次要铺开 Linux 环境，约 1~2 分钟；之后每次十几秒。", true);
        final String key = sp().getString("wb_h_key", "");
        LocalEngine.get(this).start(key, new LocalEngine.Progress() {
            @Override
            public void onStage(final String text, final int percent) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        overlayTitle.setText(text);
                        overlayDesc.setText(percent < 0 ? "请稍等" : (percent + "%"));
                    }
                });
            }

            @Override
            public void onReady(final String url) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        pageOk = false;
                        sp().edit().putString(KEY_URL, url).apply();
                        web.loadUrl(url);
                    }
                });
            }

            @Override
            public void onFail(final String reason) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        showOverlay("本机引擎没起来", reason, false);
                    }
                });
            }
        });
    }

    private void startPc() {
        String cached = sp().getString(KEY_URL, "");
        if (cached.length() > 0 && cached.contains("127.0.0.1")) cached = "";
        if (cached.length() > 0) {
            web.loadUrl(cached);
        } else {
            showOverlay("正在连接电脑…", "先问电脑要当前地址，稍等。", true);
        }
        resolveByPair();
    }

    private FrameLayout buildOverlay() {
        FrameLayout ov = new FrameLayout(this);
        ov.setBackgroundColor(C_BG);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(dp(28), 0, dp(28), 0);

        ProgressBar spin = new ProgressBar(this);
        if (Build.VERSION.SDK_INT >= 21) {
            spin.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(C_ACCENT));
        }
        overlaySpinner = spin;
        LinearLayout.LayoutParams spp = new LinearLayout.LayoutParams(dp(26), dp(26));
        spp.bottomMargin = dp(16);
        col.addView(spin, spp);

        overlayTitle = new TextView(this);
        overlayTitle.setTextColor(C_TEXT);
        overlayTitle.setTextSize(17f);
        overlayTitle.setGravity(Gravity.CENTER);
        overlayTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        overlayTitle.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                String log = LocalEngine.get(HarnessWebActivity.this).lastLog();
                if (log.length() == 0) log = "还没有输出。";
                new android.app.AlertDialog.Builder(HarnessWebActivity.this)
                        .setTitle("引擎日志")
                        .setMessage(log)
                        .setPositiveButton("知道了", null)
                        .show();
                return true;
            }
        });
        col.addView(overlayTitle);

        overlayDesc = new TextView(this);
        overlayDesc.setTextColor(C_SUB);
        overlayDesc.setTextSize(12.5f);
        overlayDesc.setGravity(Gravity.CENTER);
        overlayDesc.setLineSpacing(dp(4), 1f);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = dp(10);
        col.addView(overlayDesc, dlp);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(22);
        col.addView(row, rlp);

        TextView retry = pill("重试");
        retry.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                retryCount = 0;
                if ("local".equals(engineSrc())) {
                    startLocal();
                } else {
                    showOverlay("正在重新连接…", "给电脑一点时间。", true);
                    resolveByPair();
                    String u = sp().getString(KEY_URL, "");
                    if (u.length() > 0) web.loadUrl(u);
                }
            }
        });
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(38));
        blp.rightMargin = dp(10);
        row.addView(retry, blp);

        TextView ip = pill("改电脑 IP");
        ip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { pairDialog(); }
        });
        row.addView(ip, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(38)));

        pillToggle = pill("改用电脑");
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(38));
        tlp.rightMargin = dp(10);
        pillToggle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if ("local".equals(engineSrc())) {
                    sp().edit().putString(KEY_ENGINE, "pc").apply();
                    pillToggle.setText("改用本机");
                } else {
                    sp().edit().putString(KEY_ENGINE, "local").apply();
                    pillToggle.setText("改用电脑");
                }
                hideOverlay();
                if ("local".equals(engineSrc())) startLocal(); else startPc();
            }
        });
        retry.setTag(pillToggle);
        row.addView(pillToggle, 0, tlp);

        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cp.gravity = Gravity.CENTER;
        ov.addView(col, cp);
        ov.setClickable(true);
        return ov;
    }

    private TextView pill(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(C_TEXT);
        t.setTextSize(13.5f);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(18), 0, dp(18), 0);
        GradientDrawable g = new GradientDrawable();
        g.setColor(C_CARD);
        g.setCornerRadius(dp(19));
        g.setStroke(dp(1), 0x223B7BE0);
        t.setBackground(g);
        t.setClickable(true);
        return t;
    }

    private void showOverlay(String title, String desc, boolean spinner) {
        overlayTitle.setText(title);
        overlayDesc.setText(desc);
        if (overlaySpinner != null) overlaySpinner.setVisibility(spinner ? View.VISIBLE : View.GONE);
        if (overlay.getVisibility() == View.VISIBLE) return;
        overlay.setVisibility(View.VISIBLE);
        overlay.setAlpha(0f);
        overlay.animate().alpha(1f).setDuration(180).start();
    }

    private void hideOverlay() {
        if (overlay.getVisibility() != View.VISIBLE) return;
        overlay.animate().alpha(0f).setDuration(160).withEndAction(new Runnable() {
            @Override
            public void run() { overlay.setVisibility(View.GONE); }
        }).start();
    }

    private String hostPort() {
        return sp().getString(KEY_PAIR_HOST, "192.168.0.110") + ":"
                + sp().getInt(KEY_PAIR_PORT, 3999);
    }

    private void scheduleAutoRetry() {
        if (autoRetry) return;
        autoRetry = true;
        ui.postDelayed(new Runnable() {
            @Override
            public void run() {
                autoRetry = false;
                if (pageOk || retryCount >= 6) return;
                retryCount++;
                resolveByPair();
                String u = sp().getString(KEY_URL, "");
                if (u.length() > 0) web.loadUrl(u);
                scheduleAutoRetry();
            }
        }, 4000);
    }

    private void installPullRefresh() {
        final float[] downY = {0f};
        final boolean[] pulling = {false};
        web.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downY[0] = e.getY();
                        pulling[0] = web.getScrollY() == 0 && e.getY() < dp(240);
                        return false;
                    case MotionEvent.ACTION_MOVE:
                        if (!pulling[0]) return false;
                        if (web.getScrollY() == 0) {
                            float p = Math.min(1f, (e.getY() - downY[0]) / dp(130));
                            refreshHead.setAlpha(p);
                            refreshHead.setTranslationY((-dp(54)) + p * dp(52));
                        }
                        return false;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        boolean hit = pulling[0] && e.getY() - downY[0] > dp(70)
                                && web.getScrollY() == 0;
                        pulling[0] = false;
                        refreshHead.animate().alpha(0f).translationY(-dp(54)).setDuration(140).start();
                        if (hit) {
                            refreshIcon.setText("✓");
                            ui.postDelayed(new Runnable() {
                                @Override
                                public void run() { refreshIcon.setText("↓"); }
                            }, 800);
                            web.reload();
                        }
                        return false;
                }
                return false;
            }
        });
    }

    private void resolveByPair() {
        final String host = sp().getString(KEY_PAIR_HOST, "192.168.0.110");
        final int port = sp().getInt(KEY_PAIR_PORT, 3999);
        new Thread(new Runnable() {
            @Override
            public void run() {
                String link = null;
                java.net.HttpURLConnection c = null;
                try {
                    c = (java.net.HttpURLConnection) new java.net.URL(
                            "http://" + host + ":" + port + "/link").openConnection();
                    c.setConnectTimeout(4000);
                    c.setReadTimeout(5000);
                    java.io.InputStream in = c.getInputStream();
                    java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[1024];
                    int n;
                    while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                    in.close();
                    String t = new String(bo.toByteArray(), "UTF-8").trim();
                    if (t.startsWith("http")) link = t;
                } catch (Throwable ignored) {
                } finally {
                    try { if (c != null) c.disconnect(); } catch (Throwable t) { }
                }
                final String got = link;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (got == null) {
                            if (!pageOk && web.getUrl() == null) {
                                showOverlay("连不上电脑",
                                        "先双击电脑上的启动脚本，等窗口里出现 http://IP:3080/?token=…\n地址："
                                                + hostPort(), false);
                            }
                            return;
                        }
                        sp().edit().putString(KEY_URL, got).apply();
                        if (!got.equals(web.getUrl())) web.loadUrl(got);
                    }
                });
            }
        }).start();
    }

    private void pairDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(10), dp(18), 0);
        TextView tip = new TextView(this);
        tip.setTextSize(12f);
        tip.setTextColor(C_SUB);
        tip.setText("填电脑的局域网 IP（例如 192.168.0.110）。鱼鱼会自己去问电脑要当前链接，token 变了也不用管。");
        box.addView(tip);
        final EditText et = new EditText(this);
        et.setSingleLine(true);
        et.setTextColor(C_TEXT);
        et.setText(sp().getString(KEY_PAIR_HOST, "192.168.0.110"));
        et.setHint("192.168.0.110");
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        elp.topMargin = dp(10);
        box.addView(et, elp);
        new android.app.AlertDialog.Builder(this)
                .setTitle("配对电脑")
                .setView(box)
                .setPositiveButton("连", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int i) {
                        String h = et.getText().toString().trim();
                        if (h.length() == 0) return;
                        sp().edit().putString(KEY_PAIR_HOST, h).apply();
                        showOverlay("正在重新连接…", "地址：" + hostPort(), true);
                        resolveByPair();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) {
            web.goBack();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        if (web != null) {
            try {
                web.stopLoading();
                web.destroy();
            } catch (Throwable t) { }
        }
        super.onDestroy();
    }
}
