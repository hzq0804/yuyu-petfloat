package com.dsha.petfloat;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/** 用户自定义开机动画：视频或图片，存在 filesDir 里 */
public class Splash {

    private static final String PREF = "petfloat";
    private static final String KEY_TYPE = "splash_type";

    public static final String NONE = "";
    public static final String VIDEO = "video";
    public static final String IMAGE = "image";

    public static String type(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY_TYPE, NONE);
    }

    public static File file(Context c) {
        return new File(c.getFilesDir(), type(c) == IMAGE ? "splash.img" : "splash.mp4");
    }

    public static boolean has(Context c) {
        String t = type(c);
        if (t.length() == 0) return false;
        File f = file(c);
        return f.exists() && f.length() > 1024;
    }

    /** 描述文字 */
    public static String describe(Context c) {
        String t = type(c);
        if (t.length() == 0) return "未设置（点一下从相册挑视频或图片）";
        if (!has(c)) return "文件丢失了，重新挑一个";
        File f = file(c);
        long kb = f.length() / 1024;
        return (t == IMAGE ? "图片 · " : "视频 · ") + (kb > 1024 ? (kb / 1024) + "MB" : kb + "KB");
    }

    public static void clear(Context c) {
        try {
            File f = file(c);
            if (f.exists()) f.delete();
        } catch (Throwable ignored) {
        }
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().remove(KEY_TYPE).apply();
    }

    /** 保存选中的文件，返回是否成功 */
    public static boolean save(Context c, Uri uri, String mime) {
        String t;
        if (mime != null && mime.startsWith("video")) t = VIDEO;
        else if (mime != null && mime.startsWith("image")) t = IMAGE;
        else t = guess(c, uri);
        if (t.length() == 0) return false;

        File dest = new File(c.getFilesDir(), t == IMAGE ? "splash.img" : "splash.mp4");
        File tmp = new File(c.getFilesDir(), "splash.tmp");
        try {
            InputStream in = c.getContentResolver().openInputStream(uri);
            if (in == null) return false;
            FileOutputStream out = new FileOutputStream(tmp);
            byte[] buf = new byte[8192];
            int n;
            long total = 0;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                total += n;
                if (total > 80L * 1024 * 1024) break;   // 别超过 80MB
            }
            out.flush();
            out.close();
            in.close();
            if (tmp.length() < 1024) {
                tmp.delete();
                return false;
            }
            // 先清掉另一种类型的旧文件
            File other = new File(c.getFilesDir(), t == IMAGE ? "splash.mp4" : "splash.img");
            if (other.exists()) other.delete();
            if (dest.exists()) dest.delete();
            if (!tmp.renameTo(dest)) return false;
            c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(KEY_TYPE, t).apply();
            return true;
        } catch (Throwable e) {
            tmp.delete();
            return false;
        }
    }

    private static String guess(Context c, Uri uri) {
        String name = null;
        try {
            android.database.Cursor cur = c.getContentResolver()
                    .query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null);
            if (cur != null) {
                if (cur.moveToFirst()) name = cur.getString(0);
                cur.close();
            }
        } catch (Throwable ignored) {
        }
        if (name == null) name = uri.getLastPathSegment();
        if (name == null) return NONE;
        String low = name.toLowerCase();
        if (low.endsWith(".mp4") || low.endsWith(".webm") || low.endsWith(".mkv")
                || low.endsWith(".mov") || low.endsWith(".3gp") || low.endsWith(".avi")) return VIDEO;
        if (low.endsWith(".jpg") || low.endsWith(".jpeg") || low.endsWith(".png")
                || low.endsWith(".webp") || low.endsWith(".gif")) return IMAGE;
        return NONE;
    }
}
