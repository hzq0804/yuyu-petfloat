package com.dsha.petfloat;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/** 欢迎页中间那个框里的媒体：视频或图片，自己放 */
public class WelcomeMedia {

    private static final String PREF = "petfloat";
    private static final String KEY_TYPE = "wmedia_type";

    public static final String NONE = "";
    public static final String VIDEO = "video";
    public static final String IMAGE = "image";

    /** 内置的那张默认画面（女仆拱形卡片），第一次运行解到 filesDir */
    private static File builtin(Context c) {
        return new File(c.getFilesDir(), "welcome_default.mp4");
    }

    private static boolean ensureBuiltin(Context c) {
        File f = builtin(c);
        if (f.exists() && f.length() > 1024) return true;
        InputStream in = null;
        FileOutputStream out = null;
        try {
            in = c.getAssets().open("welcome_default.mp4");
            File tmp = new File(c.getFilesDir(), "wdefault.tmp");
            out = new FileOutputStream(tmp);
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            out.flush();
            out.close();
            out = null;
            in.close();
            in = null;
            if (f.exists()) f.delete();
            if (!tmp.renameTo(f)) return false;
            return f.length() > 1024;
        } catch (Throwable e) {
            return false;
        } finally {
            try { if (out != null) out.close(); } catch (Throwable ignored) { }
            try { if (in != null) in.close(); } catch (Throwable ignored) { }
        }
    }

    private static String userType(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY_TYPE, NONE);
    }

    private static File userFile(Context c, String t) {
        return new File(c.getFilesDir(), t.equals(IMAGE) ? "welcome.img" : "welcome.mp4");
    }

    /** 当前实际生效的类型：用户自己放的优先，没有就用内置默认 */
    public static String type(Context c) {
        String t = userType(c);
        if (!t.isEmpty()) {
            File f = userFile(c, t);
            if (f.exists() && f.length() > 1024) return t;
        }
        return ensureBuiltin(c) ? VIDEO : NONE;
    }

    public static File file(Context c) {
        String t = type(c);
        if (t.equals(IMAGE)) return userFile(c, IMAGE);
        File u = userFile(c, VIDEO);
        if (u.exists() && u.length() > 1024) return u;
        return builtin(c);
    }

    public static boolean has(Context c) {
        String t = type(c);
        if (t.length() == 0) return false;
        File f = file(c);
        return f.exists() && f.length() > 1024;
    }

    /** 清掉用户自己放的，回到内置默认画面 */
    public static void clear(Context c) {
        try {
            for (String t : new String[]{VIDEO, IMAGE}) {
                File f = userFile(c, t);
                if (f.exists()) f.delete();
            }
        } catch (Throwable ignored) {
        }
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().remove(KEY_TYPE).apply();
        ensureBuiltin(c);
    }

    public static boolean save(Context c, Uri uri, String mime) {
        String t;
        if (mime != null && mime.startsWith("video")) t = VIDEO;
        else if (mime != null && mime.startsWith("image")) t = IMAGE;
        else t = guess(c, uri);
        if (t.length() == 0) return false;

        File dest = new File(c.getFilesDir(), t == IMAGE ? "welcome.img" : "welcome.mp4");
        File tmp = new File(c.getFilesDir(), "wmedia.tmp");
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
                if (total > 80L * 1024 * 1024) break;
            }
            out.flush();
            out.close();
            in.close();
            if (tmp.length() < 1024) {
                tmp.delete();
                return false;
            }
            File other = new File(c.getFilesDir(), t == IMAGE ? "welcome.mp4" : "welcome.img");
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
