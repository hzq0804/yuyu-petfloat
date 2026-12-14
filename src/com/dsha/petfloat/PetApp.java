package com.dsha.petfloat;

import android.app.Application;
import android.os.Build;

import java.io.File;
import java.io.PrintWriter;
import java.io.StringWriter;

/** 全局崩溃记录：出问题把堆栈写进文件，下次启动时能直接看到。 */
public class PetApp extends Application {

    public static final String CRASH_FILE = "last_crash.txt";

    @Override
    public void onCreate() {
        super.onCreate();
        // 给引擎装一份“画图”技能（纯文件，不动加载列表，安全）
        // 5.84：技能文案改了就重装一次；env.sh 每次启动都重写（工作台里换 key 才能生效）
        try {
            final android.content.SharedPreferences sp3 =
                    getSharedPreferences("petfloat", MODE_PRIVATE);
            final boolean needSkill = !sp3.getBoolean("pet_draw_skill_v2", false);
            new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        java.io.File home = com.dsha.petfloat.LocalEngine.get(PetApp.this).dshHomeDir();
                        java.io.File dir = new java.io.File(home, "skills/pet-draw");
                        dir.mkdirs();
                        if (needSkill) {
                            java.io.InputStream in = getAssets().open("skill/pet-draw/SKILL.md");
                            java.io.FileOutputStream out =
                                    new java.io.FileOutputStream(new java.io.File(dir, "SKILL.md"), false);
                            byte[] b = new byte[8192];
                            int n;
                            while ((n = in.read(b)) > 0) out.write(b, 0, n);
                            in.close(); out.flush(); out.close();
                            getSharedPreferences("petfloat", MODE_PRIVATE).edit()
                                    .putBoolean("pet_draw_skill_v2", true).apply();
                        }
                        writeDrawEnv(home);
                    } catch (Throwable ignored) { }
                }
            }).start();
        } catch (Throwable ignored) {}

        // 5.97：装新版不再清引擎会话——清了就等于让鱼鱼失忆，升级也要接着上文聊

        // 启动先清理上一版装坏的生图插件，避免引擎起不来
        try {
            final android.content.SharedPreferences sp2 =
                    getSharedPreferences("petfloat", MODE_PRIVATE);
            if (!sp2.getBoolean("pet_draw_heal_v1", false)) {
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            getSharedPreferences("petfloat", MODE_PRIVATE).edit()
                                    .putBoolean("pet_draw_heal_v1", true).apply();
                            com.dsha.petfloat.PluginManager.get(PetApp.this)
                                    .removeDraw(null);
                        } catch (Throwable ignored) { }
                    }
                }).start();
            }
        } catch (Throwable ignored) {}
        final Thread.UncaughtExceptionHandler old = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread t, Throwable e) {
                try {
                    StringWriter sw = new StringWriter();
                    PrintWriter pw = new PrintWriter(sw);
                    pw.println("时间: " + new java.util.Date().toString());
                    pw.println("机型: " + Build.MANUFACTURER + " " + Build.MODEL
                            + " / Android " + Build.VERSION.SDK_INT);
                    pw.println("线程: " + t.getName());
                    e.printStackTrace(pw);
                    pw.flush();
                    File f = new File(getFilesDir(), CRASH_FILE);
                    java.io.FileWriter fw = new java.io.FileWriter(f, false);
                    fw.write(sw.toString());
                    fw.close();
                } catch (Throwable ignored) {
                }
                if (old != null) old.uncaughtException(t, e);
            }
        });

        // 5.25：上次是"放出来"状态、但浮窗服务已经被系统收掉了 → 进 App 就补拉一次
        try {
            android.content.SharedPreferences pf = getSharedPreferences(PetOverlayService.PREFS, MODE_PRIVATE);
            if (pf.getBoolean(PetOverlayService.KEY_WANTED, false) && !PetOverlayService.isAlive()) {
                android.content.Intent it = new android.content.Intent(this, PetOverlayService.class);
                it.setAction(PetOverlayService.ACTION_SHOW);
                BootReceiver.startForegroundServiceCompat(this, it);
            }
        } catch (Throwable ignored) { }

        // 5.25：App 一起来就在后台把本机引擎拉起来（先让首屏出来，再起）
        try {
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(
                    new Runnable() {
                        @Override
                        public void run() { EngineBoot.warm(PetApp.this); }
                    }, 700L);
        } catch (Throwable ignored) { }
    }

    /** 5.85：工作台里改完配置立刻同步给引擎，不必等下次启动 */
    public static void syncDrawEnv(final android.content.Context c) {
        if (c == null) return;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    writeDrawEnvFile(c,
                            com.dsha.petfloat.LocalEngine.get(c).dshHomeDir());
                } catch (Throwable ignored) { }
            }
        }).start();
    }

    /** 把工作台里填的火山生图参数同步给引擎的画图技能。 */
    private void writeDrawEnv(java.io.File home) {
        writeDrawEnvFile(this, home);
    }

    private static void writeDrawEnvFile(android.content.Context ctx, java.io.File home) {
        try {
            android.content.SharedPreferences sp =
                    ctx.getSharedPreferences("petfloat", MODE_PRIVATE);
            String base = sp.getString("wb_i_base", "");
            String model = sp.getString("wb_i_model", "");
            String key = sp.getString("wb_i_key", "");
            if (base == null) base = "";
            if (model == null) model = "";
            if (key == null) key = "";
            base = base.trim();
            StringBuilder sb = new StringBuilder();
            sb.append("export PET_DRAW_BASE='").append(base.replace("'", "")).append("'\n");
            sb.append("export PET_DRAW_MODEL='").append(model.trim().replace("'", "")).append("'\n");
            sb.append("export PET_DRAW_KEY='").append(key.trim().replace("'", "")).append("'\n");
            java.io.File dir = new java.io.File(home, "skills/pet-draw");
            dir.mkdirs();
            java.io.FileOutputStream out =
                    new java.io.FileOutputStream(new java.io.File(dir, "env.sh"), false);
            out.write(sb.toString().getBytes("UTF-8"));
            out.flush();
            out.close();
        } catch (Throwable ignored) { }
    }
}
