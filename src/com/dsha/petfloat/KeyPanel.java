package com.dsha.petfloat;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** 填 DeepSeek API Key 的小面板（悬浮窗形式，不依赖 Activity） */
public class KeyPanel {

    public interface Listener {
        void onSaved(String key);
    }

    private final Context context;
    private final int layoutType;
    private final Listener listener;
    private final WindowManager wm;

    private View root;

    public KeyPanel(Context context, int layoutType, Listener listener) {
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

    public void show() {
        if (root != null || wm == null) return;
        DisplayMetrics m = context.getResources().getDisplayMetrics();
        int panelW = Math.min(dp(320), (int) (m.widthPixels * 0.9f));

        FrameLayout screen = new FrameLayout(context);
        screen.setBackgroundColor(0x88000000);

        LinearLayout panel = new LinearLayout(context);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(14), dp(14), dp(14), dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF21B2430);
        bg.setCornerRadius(dp(16));
        bg.setStroke(dp(1), 0x3340C8FF);
        panel.setBackground(bg);

        TextView title = new TextView(context);
        title.setText("填 DeepSeek API Key");
        title.setTextColor(0xFFEAF3FF);
        title.setTextSize(14f);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, 0, 0, dp(8));
        panel.addView(title);

        TextView tip = new TextView(context);
        tip.setText("在 DeepSeek 开放平台「API keys」里复制 sk- 开头的那一串，贴在这里。只存在本机，不会发到别处。");
        tip.setTextColor(0xFF9FB4C8);
        tip.setTextSize(11f);
        tip.setPadding(0, 0, 0, dp(8));
        panel.addView(tip);

        final EditText input = new EditText(context);
        input.setHint("sk-...");
        input.setHintTextColor(0xFF6E8296);
        input.setTextColor(0xFFEAF3FF);
        input.setTextSize(12.5f);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        input.setText(DeepSeekBalance.getKey(context));
        GradientDrawable ib = new GradientDrawable();
        ib.setColor(0x33000000);
        ib.setCornerRadius(dp(9));
        ib.setStroke(dp(1), 0x335FC8FF);
        input.setBackground(ib);
        input.setPadding(dp(10), dp(8), dp(10), dp(8));
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        panel.addView(input, ip);

        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(38));
        rp.topMargin = dp(10);

        TextView cancel = new TextView(context);
        cancel.setText("取消");
        cancel.setTextColor(0xFFEAF3FF);
        cancel.setTextSize(12.5f);
        cancel.setGravity(Gravity.CENTER);
        GradientDrawable cg = new GradientDrawable();
        cg.setColor(0x33FFFFFF);
        cg.setCornerRadius(dp(10));
        cancel.setBackground(cg);
        cancel.setClickable(true);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hide();
            }
        });

        TextView save = new TextView(context);
        save.setText("保存");
        save.setTextColor(0xFFFFFFFF);
        save.setTextSize(12.5f);
        save.setGravity(Gravity.CENTER);
        GradientDrawable sg = new GradientDrawable();
        sg.setColor(0xFF2E7BD6);
        sg.setCornerRadius(dp(10));
        save.setBackground(sg);
        save.setClickable(true);
        save.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String k = input.getText() == null ? "" : input.getText().toString().trim();
                DeepSeekBalance.saveKey(context, k);
                hide();
                if (listener != null) listener.onSaved(k);
            }
        });

        LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        half.rightMargin = dp(8);
        row.addView(cancel, half);
        row.addView(save, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
        panel.addView(row, rp);

        FrameLayout.LayoutParams pp = new FrameLayout.LayoutParams(
                panelW, FrameLayout.LayoutParams.WRAP_CONTENT);
        pp.gravity = Gravity.CENTER;
        screen.addView(panel, pp);

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                layoutType,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                android.graphics.PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE;

        try {
            wm.addView(screen, lp);
            root = screen;
            input.requestFocus();
        } catch (Throwable ignored) {
            root = null;
        }
    }

    public void hide() {
        if (root == null) return;
        try {
            wm.removeView(root);
        } catch (Throwable ignored) {
        }
        root = null;
    }
}
