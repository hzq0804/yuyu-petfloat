package com.dsha.petfloat;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Harness 首页：照着 DeepSeekHarness 的原生首屏做的（鲸鱼 +「探索未至之境」+
 * 大肥鱼的家 / 标准模式 + 输入框）。这里不是跳去别的 App，
 * 输入的东西直接交给鱼鱼工作台里跑的工具链去做。
 */
public class HarnessHomeActivity extends Activity {

    private static final String PREFS = "petfloat";
    private EditText input;
    private TextView spaceView;
    private TextView modeView;
    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics());
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (Build.VERSION.SDK_INT >= 21) {
            Window w = getWindow();
            w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            w.setStatusBarColor(0xFFFDFFFE);
            w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        }
        FrameLayout root = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFFFDFFFE, 0xFFF2F7FD});
        root.setBackground(bg);

        ScrollView sc = new ScrollView(this);
        sc.setFillViewport(true);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        sc.addView(col, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(sc, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // ---- 顶栏：鲸鱼头像 + ☰ …… 右侧 ▤ ----
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(16), dp(16), dp(16), dp(4));
        col.addView(top);

        FrameLayout av = new FrameLayout(this);
        GradientDrawable abg = new GradientDrawable();
        abg.setShape(GradientDrawable.OVAL);
        abg.setColor(0xFFFFFFFF);
        av.setBackground(abg);
        ImageView civ = new ImageView(this);
        civ.setScaleType(ImageView.ScaleType.CENTER_CROP);
        Bitmap bm = null;
        try {
            bm = BitmapFactory.decodeStream(getAssets().open("whale.png"));
        } catch (Throwable t) { }
        if (bm != null) civ.setImageBitmap(bm);
        av.addView(civ, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        top.addView(av, new LinearLayout.LayoutParams(dp(40), dp(40)));
        av.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(HarnessHomeActivity.this, MainActivity.class));
            }
        });

        // ☰
        FrameLayout burger = roundBtn("\u2261", 16f);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(40), dp(40));
        blp.leftMargin = dp(8);
        top.addView(burger, blp);
        burger.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(HarnessHomeActivity.this, WorkbenchActivity.class));
            }
        });

        View sp = new View(this);
        top.addView(sp, new LinearLayout.LayoutParams(0, 1, 1f));

        FrameLayout panel = roundBtn("\u25A4", 15f);
        top.addView(panel, new LinearLayout.LayoutParams(dp(40), dp(40)));
        panel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { showPanel(); }
        });

        // ---- 中间标题 ----
        LinearLayout mid = new LinearLayout(this);
        mid.setGravity(Gravity.CENTER_VERTICAL);
        mid.setPadding(dp(24), 0, dp(24), 0);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = dp(110);
        col.addView(mid, mlp);

        ImageView titleIcon = new ImageView(this);
        titleIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        if (bm != null) titleIcon.setImageBitmap(bm);
        mid.addView(titleIcon, new LinearLayout.LayoutParams(dp(46), dp(46)));

        TextView title = new TextView(this);
        title.setText("探索未至之境");
        title.setTextColor(0xFF101A26);
        title.setTextSize(26f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.leftMargin = dp(10);
        mid.addView(title, tlp);

        TextView badge = new TextView(this);
        badge.setText("预览版");
        badge.setTextColor(0xFF4B6FD6);
        badge.setTextSize(10.5f);
        badge.setPadding(dp(8), dp(3), dp(8), dp(3));
        GradientDrawable bdg = new GradientDrawable();
        bdg.setCornerRadius(dp(10));
        bdg.setColor(0xFFE4ECFB);
        badge.setBackground(bdg);
        LinearLayout.LayoutParams bgp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bgp.leftMargin = dp(8);
        mid.addView(badge, bgp);

        // ---- 空间 / 模式 ----
        LinearLayout sub = new LinearLayout(this);
        sub.setGravity(Gravity.CENTER_VERTICAL);
        sub.setPadding(dp(24), dp(16), dp(24), 0);
        col.addView(sub);

        spaceView = new TextView(this);
        spaceView.setTextSize(13f);
        spaceView.setTextColor(0xFF243040);
        spaceView.setPadding(0, dp(4), 0, dp(4));
        sub.addView(spaceView);
        spaceView.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pick("空间", new String[]{"大肥鱼的家", "工作区", "临时草稿"},
                        "wb_home_space", spaceView);
            }
        });

        TextView spaceGap = new TextView(this);
        spaceGap.setText("     ");
        sub.addView(spaceGap);

        modeView = new TextView(this);
        modeView.setTextSize(13f);
        modeView.setTextColor(0xFF243040);
        modeView.setPadding(0, dp(4), 0, dp(4));
        sub.addView(modeView);
        modeView.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pick("模式", new String[]{"标准模式", "深度思考", "极速模式"},
                        "wb_home_mode", modeView);
            }
        });

        refreshPick();

        // ---- 输入卡 ----
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable cbg = new GradientDrawable();
        cbg.setCornerRadius(dp(22));
        cbg.setColor(0xFFFFFFFF);
        cbg.setStroke(dp(1), 0x14000000);
        card.setBackground(cbg);
        card.setPadding(dp(16), dp(12), dp(16), dp(10));
        card.setElevation(dp(3));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.leftMargin = dp(16);
        clp.rightMargin = dp(16);
        clp.topMargin = dp(16);
        col.addView(card, clp);

        input = new EditText(this);
        input.setHint("描述你想要构建的内容，/ 调用指令，@ 文件或对话");
        input.setHintTextColor(0xFFAEB8C6);
        input.setTextColor(0xFF14202E);
        input.setTextSize(14f);
        input.setMinLines(2);
        input.setMaxLines(6);
        input.setBackgroundColor(0x00000000);
        input.setPadding(0, 0, 0, dp(6));
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        card.addView(input);

        LinearLayout tools = new LinearLayout(this);
        tools.setGravity(Gravity.CENTER_VERTICAL);
        tools.setPadding(0, dp(6), 0, 0);
        card.addView(tools);

        tools.addView(toolBtn("＋", 0xFF7C8AA0, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Toast.makeText(HarnessHomeActivity.this, "直接说要做的事就行，它能自己读写文件", Toast.LENGTH_SHORT).show();
            }
        }), sq(dp(34), dp(10)));

        tools.addView(toolBtn("☺", 0xFF7C8AA0, null), sq(dp(30), dp(10)));
        tools.addView(toolBtn("\u25A4 ⌄", 0xFF7C8AA0, new View.OnClickListener() {
            @Override
            public void onClick(View v) { showPanel(); }
        }), sq(dp(44), dp(10)));
        tools.addView(toolBtn("🎤", 0xFF7C8AA0, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Toast.makeText(HarnessHomeActivity.this, "语音先点这儿发文字，麦克风我再接", Toast.LENGTH_SHORT).show();
            }
        }), sq(dp(30), 0));

        View gap = new View(this);
        tools.addView(gap, new LinearLayout.LayoutParams(0, 1, 1f));

        FrameLayout send = new FrameLayout(this);
        GradientDrawable sgd = new GradientDrawable();
        sgd.setShape(GradientDrawable.OVAL);
        sgd.setColor(0xFF8FB2EC);
        send.setBackground(sgd);
        TextView up = new TextView(this);
        up.setText("↑");
        up.setTextColor(Color.WHITE);
        up.setTextSize(16f);
        up.setGravity(Gravity.CENTER);
        send.addView(up, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        send.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { go(); }
        });
        tools.addView(send, new LinearLayout.LayoutParams(dp(38), dp(38)));

        setContentView(root);
    }

    private LinearLayout.LayoutParams sq(int w, int left) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, dp(30));
        p.leftMargin = dp(left);
        return p;
    }

    private FrameLayout roundBtn(String text, float size) {
        FrameLayout f = new FrameLayout(this);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(0xFFFFFFFF);
        f.setBackground(g);
        f.setElevation(dp(2));
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(0xFF243040);
        t.setTextSize(size);
        t.setGravity(Gravity.CENTER);
        f.addView(t, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return f;
    }

    private TextView toolBtn(String text, int color, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(color);
        t.setTextSize(14f);
        t.setGravity(Gravity.CENTER);
        t.setOnClickListener(l);
        return t;
    }

    private void refreshPick() {
        String s = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString("wb_home_space", "大肥鱼的家");
        String m = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString("wb_home_mode", "标准模式");
        spaceView.setText("📁 " + s + " ⌄");
        modeView.setText("⚙ " + m + " ⌄");
    }

    private void pick(final String title, final String[] opts, final String key, final TextView view) {
        final String cur = getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(key, opts[0]);
        int sel = 0;
        for (int i = 0; i < opts.length; i++) if (opts[i].equals(cur)) sel = i;
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setSingleChoiceItems(opts, sel, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                                .putString(key, opts[which]).apply();
                        refreshPick();
                        d.dismiss();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showPanel() {
        String[] items = {"对话列表（工作台）", "工作区文件", "权限设置", "回到鱼鱼"};
        new AlertDialog.Builder(this).setItems(items, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface d, int which) {
                if (which == 0) startActivity(new Intent(HarnessHomeActivity.this, WorkbenchActivity.class));
                else if (which == 1) startActivity(new Intent(HarnessHomeActivity.this, WorkbenchActivity.class)
                            .putExtra("wb_open", "workspace"));
                else if (which == 2) startActivity(new Intent(HarnessHomeActivity.this, WorkbenchActivity.class)
                            .putExtra("wb_open", "perm"));
                else finish();
            }
        }).show();
    }

    private void go() {
        String q = input.getText().toString().trim();
        if (q.length() == 0) {
            Toast.makeText(this, "先说点什么，或者直接按 ↑ 让它接手", Toast.LENGTH_SHORT).show();
            return;
        }
        input.setText("");
        startActivity(new Intent(this, WorkbenchActivity.class).putExtra("wb_prompt", q));
        finish();
    }
}
