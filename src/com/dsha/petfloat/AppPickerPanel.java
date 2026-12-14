package com.dsha.petfloat;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** 选一个 App 作为桌宠的快捷打开对象 */
public class AppPickerPanel {

    public interface Listener {
        void onPicked(String packageName, String label);
    }

    private final Context context;
    private final int layoutType;
    private final Listener listener;
    private final WindowManager wm;
    private View root;

    public AppPickerPanel(Context context, int layoutType, Listener listener) {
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
        screen.setBackgroundColor(0x99000000);
        screen.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hide();
            }
        });

        LinearLayout panel = new LinearLayout(context);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(12), dp(12), dp(12), dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF21B2430);
        bg.setCornerRadius(dp(16));
        bg.setStroke(dp(1), 0x3340C8FF);
        panel.setBackground(bg);
        panel.setClickable(true);

        TextView title = new TextView(context);
        title.setText("选一个要快捷打开的应用");
        title.setTextColor(0xFFEAF3FF);
        title.setTextSize(13.5f);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, 0, 0, dp(8));
        panel.addView(title);

        final EditText search = new EditText(context);
        search.setSingleLine(true);
        search.setHint("搜一下名字");
        search.setHintTextColor(0xFF6E8296);
        search.setTextColor(0xFFEAF3FF);
        search.setTextSize(12.5f);
        GradientDrawable sb = new GradientDrawable();
        sb.setColor(0x33000000);
        sb.setCornerRadius(dp(9));
        sb.setStroke(dp(1), 0x335FC8FF);
        search.setBackground(sb);
        search.setPadding(dp(10), dp(7), dp(10), dp(7));
        panel.addView(search, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        final LinearLayout list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        ScrollView sv = new ScrollView(context);
        sv.addView(list, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));
        int maxH = Math.min(dp(380), (int) (m.heightPixels * 0.55f));
        LinearLayout.LayoutParams svLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, maxH);
        svLp.topMargin = dp(8);
        panel.addView(sv, svLp);

        final List<String[]> apps = AppShortcut.installed(context);

        Runnable fill = new Runnable() {
            @Override
            public void run() {
                list.removeAllViews();
                String q = search.getText() == null ? "" : search.getText().toString().trim().toLowerCase();
                int shown = 0;
                for (String[] app : apps) {
                    if (q.length() > 0 && !app[0].toLowerCase().contains(q)
                            && !app[1].toLowerCase().contains(q)) continue;
                    list.addView(item(app[0], app[1]));
                    shown++;
                    if (shown >= 200) break;
                }
                if (shown == 0) {
                    TextView empty = new TextView(context);
                    empty.setText("没找到这个应用");
                    empty.setTextColor(0xFF8CA0B6);
                    empty.setTextSize(12f);
                    empty.setGravity(Gravity.CENTER);
                    empty.setPadding(0, dp(20), 0, dp(20));
                    list.addView(empty);
                }
            }
        };

        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                fill.run();
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });
        fill.run();

        TextView close = new TextView(context);
        close.setText("取消");
        close.setTextColor(0xFFEAF3FF);
        close.setTextSize(12.5f);
        close.setGravity(Gravity.CENTER);
        GradientDrawable cg = new GradientDrawable();
        cg.setColor(0x33FFFFFF);
        cg.setCornerRadius(dp(10));
        close.setBackground(cg);
        close.setClickable(true);
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hide();
            }
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(36));
        clp.topMargin = dp(8);
        panel.addView(close, clp);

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

        try {
            wm.addView(screen, lp);
            root = screen;
        } catch (Throwable ignored) {
            root = null;
        }
    }

    private View item(final String label, final String pkg) {
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(dp(10), dp(9), dp(10), dp(9));
        GradientDrawable g = new GradientDrawable();
        g.setColor(0x1FFFFFFF);
        g.setCornerRadius(dp(9));
        box.setBackground(g);
        box.setClickable(true);
        box.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                AppShortcut.add(context, label, pkg);
                hide();
                if (listener != null) listener.onPicked(pkg, label);
            }
        });

        ImageView icon = new ImageView(context);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(26), dp(26));
        ilp.rightMargin = dp(9);
        box.addView(icon, ilp);
        try {
            icon.setImageDrawable(context.getPackageManager().getApplicationIcon(pkg));
        } catch (Throwable e) {
            icon.setImageResource(android.R.drawable.sym_def_app_icon);
        }

        TextView t = new TextView(context);
        t.setText(label);
        t.setTextColor(0xFFEAF3FF);
        t.setTextSize(12.5f);
        box.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(4);
        box.setLayoutParams(lp);
        return box;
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
