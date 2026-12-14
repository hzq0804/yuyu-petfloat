package com.dsha.petfloat;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

/** 顶部三横线菜单：页面浓度 +（可选）鲸鱼图标浓度。自绘半透明面板，能透出背景图。 */
public class AlphaMenu {

    public static void show(final Activity act, final int which) {
        show(act, which, true);
    }

    public static void show(final Activity act, final int which, final boolean withWhale) {
        final int origPage = Background.alpha(act);
        final int origWhale = Background.whaleAlpha(act);
        final float d = act.getResources().getDisplayMetrics().density;
        final int half = (int) (6 * d);

        final Dialog dlg = new Dialog(act, android.R.style.Theme_Translucent_NoTitleBar);
        LinearLayout panel = new LinearLayout(act);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding((int) (18 * d), (int) (14 * d), (int) (18 * d), (int) (10 * d));
        GradientDrawable pg = new GradientDrawable();
        pg.setCornerRadius(16 * d);
        pg.setColor(0x880E1824);              // 半透明面板
        pg.setStroke((int) d, 0x33FFFFFF);
        panel.setBackground(pg);

        TextView title = new TextView(act);
        title.setText(withWhale ? "浓度调节" : "页面浓度");
        title.setTextColor(0xFFEAF2FA);
        title.setTextSize(16f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setPadding(0, 0, 0, (int) (10 * d));
        panel.addView(title);

        final TextView pageVal = new TextView(act);
        pageVal.setText("页面浓度  " + origPage + "%");
        pageVal.setTextColor(0xFFC9D7E5);
        pageVal.setTextSize(13f);
        panel.addView(pageVal);

        final SeekBar pageBar = new SeekBar(act);
        pageBar.setMax(100);
        pageBar.setProgress(origPage);
        panel.addView(pageBar);

        TextView pageTip = new TextView(act);
        pageTip.setText("整页文字的浓度，拉到头字和图都会看不见");
        pageTip.setTextColor(0x9990A4BA);
        pageTip.setTextSize(11f);
        panel.addView(pageTip);

        LinearLayout chipRow = new LinearLayout(act);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        chipRow.setPadding(0, half, 0, (int) (8 * d));
        int[] levels = {10, 30, 50, 80};
        for (int k = 0; k < levels.length; k++) {
            final int lv = levels[k];
            TextView chip = new TextView(act);
            chip.setText(lv + "%");
            chip.setTextColor(0xFFEAF2FA);
            chip.setTextSize(12f);
            chip.setGravity(Gravity.CENTER);
            GradientDrawable cg = new GradientDrawable();
            cg.setCornerRadius(6 * d);
            cg.setColor(0x1AFFFFFF);          // 极淡填充，仍然透出背景
            cg.setStroke((int) d, 0x55FFFFFF);
            chip.setBackground(cg);
            chip.setPadding(0, half, 0, half);
            chip.setClickable(true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            lp.rightMargin = (k == levels.length - 1) ? 0 : half;
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    pageBar.setProgress(lv);
                    Background.setAlpha(act, lv);
                    pageVal.setText("页面浓度  " + lv + "%");
                }
            });
            chipRow.addView(chip, lp);
        }
        panel.addView(chipRow);

        pageBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                pageVal.setText("页面浓度  " + progress + "%");
                Background.setAlpha(act, progress);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });

        if (withWhale) {
            final TextView whaleVal = new TextView(act);
            whaleVal.setText("鲸鱼图标浓度  " + origWhale + "%");
            whaleVal.setTextColor(0xFFC9D7E5);
            whaleVal.setTextSize(13f);
            whaleVal.setPadding(0, (int) (8 * d), 0, 0);
            panel.addView(whaleVal);

            final SeekBar whaleBar = new SeekBar(act);
            whaleBar.setMax(100);
            whaleBar.setProgress(origWhale);
            panel.addView(whaleBar);

            TextView whaleTip = new TextView(act);
            whaleTip.setText("只影响「进入人物界面」那只鲸鱼");
            whaleTip.setTextColor(0x9990A4BA);
            whaleTip.setTextSize(11f);
            panel.addView(whaleTip);

            whaleBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                    whaleVal.setText("鲸鱼图标浓度  " + progress + "%");
                    Background.setWhaleAlpha(act, progress);
                }

                @Override
                public void onStartTrackingTouch(SeekBar seekBar) {
                }

                @Override
                public void onStopTrackingTouch(SeekBar seekBar) {
                }
            });
        }

        LinearLayout btnRow = new LinearLayout(act);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setPadding(0, (int) (12 * d), 0, 0);

        TextView cancel = new TextView(act);
        cancel.setText("取消");
        cancel.setTextColor(0xFFB9C8D8);
        cancel.setTextSize(14f);
        cancel.setGravity(Gravity.CENTER);
        cancel.setPadding(0, (int) (9 * d), 0, (int) (9 * d));
        cancel.setClickable(true);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Background.setAlpha(act, origPage);
                if (withWhale) Background.setWhaleAlpha(act, origWhale);
                act.recreate();
                dlg.dismiss();
            }
        });

        TextView ok = new TextView(act);
        ok.setText("完成");
        ok.setTextColor(0xFFFFFFFF);
        ok.setTextSize(14f);
        ok.setTypeface(null, android.graphics.Typeface.BOLD);
        ok.setGravity(Gravity.CENTER);
        ok.setPadding(0, (int) (9 * d), 0, (int) (9 * d));
        ok.setClickable(true);
        ok.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dlg.dismiss();
                act.recreate();
            }
        });

        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        blp.rightMargin = half;
        btnRow.addView(cancel, blp);
        LinearLayout.LayoutParams blp2 = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        blp2.leftMargin = half;
        btnRow.addView(ok, blp2);
        panel.addView(btnRow);

        dlg.setContentView(panel);
        Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawableResource(android.R.color.transparent);
            w.setDimAmount(0f);
            int sw = act.getResources().getDisplayMetrics().widthPixels;
            w.setLayout((int) (sw * 0.86f), ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.CENTER);
        }
        dlg.show();
    }
}
