package com.dsha.petfloat;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/** 主界面外观：自定义背景图 + 页面（卡片/遮罩）不透明度 */
public class Background {

    private static final String PREF = "petfloat";
    private static final String KEY_ALPHA = "page_alpha";
    private static final String KEY_VER = "bg_ver";

    /** 两张独立的背景：主页面 / 设置页 */
    public static final int MAIN = 0;
    public static final int SETTINGS = 1;

    /** 页面不透明度 0～100，默认 78 */
    public static int alpha(Context c) {
        try {
            SharedPreferences sp = c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
            return sp.getInt(KEY_ALPHA, 78);
        } catch (Throwable t) {
            return 78;
        }
    }

    public static void setAlpha(Context c, int value) {
        if (value < 0) value = 0;
        if (value > 100) value = 100;
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putInt(KEY_ALPHA, value).apply();
    }

    public static File file(Context c, int which) {
        return new File(c.getFilesDir(), which == MAIN ? "bg_main.jpg" : "bg_settings.jpg");
    }

    public static boolean hasBg(Context c, int which) {
        try {
            File f = file(c, which);
            return f.exists() && f.length() > 1024;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 鲸鱼图标的浓度（0~100，默认 60） */
    public static int whaleAlpha(Context c) {
        try {
            return c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getInt("whale_alpha", 60);
        } catch (Throwable t) {
            return 60;
        }
    }

    public static void setWhaleAlpha(Context c, int v) {
        if (v < 0) v = 0;
        if (v > 100) v = 100;
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putInt("whale_alpha", v).apply();
    }

    public static int version(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getInt(KEY_VER, 0);
    }

    /** 把用户选的图存成私有文件（原图可能很大，统一压到 1440 宽以内） */
    public static boolean saveBg(Context c, Uri uri, int which) {
        InputStream in = null;
        FileOutputStream out = null;
        try {
            in = c.getContentResolver().openInputStream(uri);
            if (in == null) return false;
            Bitmap bm = BitmapFactory.decodeStream(in);
            if (in != null) in.close();
            if (bm == null) return false;
            int maxW = 1440;
            if (bm.getWidth() > maxW) {
                int h = (int) (bm.getHeight() * (maxW / (float) bm.getWidth()));
                Bitmap scaled = Bitmap.createScaledBitmap(bm, maxW, h, true);
                if (scaled != bm) bm.recycle();
                bm = scaled;
            }
            out = new FileOutputStream(file(c, which));
            bm.compress(Bitmap.CompressFormat.JPEG, 92, out);
            out.flush();
            out.close();
            out = null;
            bm.recycle();
            bump(c);
            return true;
        } catch (Throwable e) {
            return false;
        } finally {
            try { if (in != null) in.close(); } catch (Throwable ignored) {}
            try { if (out != null) out.close(); } catch (Throwable ignored) {}
        }
    }

    public static void clearBg(Context c, int which) {
        try {
            file(c, which).delete();
        } catch (Throwable ignored) {
        }
        bump(c);
    }

    private static void bump(Context c) {
        SharedPreferences sp = c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
        sp.edit().putInt(KEY_VER, sp.getInt(KEY_VER, 0) + 1).apply();
    }

    /**
     * 给页面根容器铺底：自定义图或默认渐变，再压一层遮罩。
     * 遮罩浓度跟着「页面不透明度」走，越高越暗、背景越看不清。
     */
    public static void applyBackground(Context c, FrameLayout root, int which) {
        Drawable bg;
        if (hasBg(c, which)) {
            Bitmap bm = decodeBg(c, which);
            if (bm != null) {
                BitmapDrawable bd = new BitmapDrawable(c.getResources(), bm);
                bd.setGravity(Gravity.FILL);
                bg = bd;
            } else {
                bg = gradient();
            }
        } else {
            bg = gradient();
        }
        // 用 ImageView 铺满整个窗口（含状态栏那一块），避免背景只在内容区里
        if (bg instanceof BitmapDrawable) {
            android.widget.ImageView iv = new android.widget.ImageView(c);
            iv.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
            iv.setImageDrawable(bg);
            iv.setBackgroundColor(0xFF0A0D13);
            root.addView(iv, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        } else {
            root.setBackground(bg);
        }

        int a = alpha(c);
        // 遮罩只留很薄一层，主要靠内容自身的透明度控制观感
        int scrimAlpha = (int) (255 * (0.00f + 0.42f * (a / 100f)));
        View scrim = new View(c);
        scrim.setBackgroundColor(Color.argb(scrimAlpha, 8, 12, 18));
        root.addView(scrim, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
    }

    /** 卡片底色固定，整块内容的通透过 contentAlpha 控制 */
    public static int cardColor(Context c) {
        return 0xFF141C29;
    }

    /** 整页内容（卡片+文字）的不透明度：拉到底只剩隐约的字，背景几乎不挡 */
    public static float contentAlpha(Context c) {
        return 0.04f + 0.96f * (alpha(c) / 100f);
    }

    private static Drawable gradient() {
        return new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFF14203A, 0xFF0A0D13});
    }

    private static Bitmap decodeBg(Context c, int which) {
        try {
            String path = file(c, which).getAbsolutePath();
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, o);
            int sample = 1;
            while (o.outWidth / (sample * 2) > 1080) sample *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
            return BitmapFactory.decodeFile(path, o2);
        } catch (Throwable e) {
            return null;
        }
    }
}
