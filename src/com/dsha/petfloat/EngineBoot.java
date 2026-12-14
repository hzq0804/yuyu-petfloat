package com.dsha.petfloat;

import android.app.ActivityManager;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.util.ArrayList;

/**
 * 5.25：App 一打开就在后台把本机引擎拉起来（复用 LocalEngine.start，不动它的解包/端口/token 逻辑）。
 * 只负责"什么时候起"和"界面上怎么说"，并给界面提供状态与回调。
 */
public final class EngineBoot {

    public static final int IDLE = 0;
    public static final int STARTING = 1;
    public static final int READY = 2;
    public static final int FAILED = 3;
    public static final int SKIPPED = 4;

    /** 界面用：引擎起来 / 没起来（含超时、内存紧张） */
    public interface Waiter {
        void onReady();
        void onFailed(String why);
    }

    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static final ArrayList<Waiter> WAITERS = new ArrayList<Waiter>();

    private static int state = IDLE;
    private static String lastWhy = "";
    private static long startedAt = 0;
    private static long gen = 0;

    private EngineBoot() { }

    public static synchronized int state() { return state; }

    public static synchronized boolean isStarting() { return state == STARTING; }

    public static synchronized boolean isReady() { return state == READY; }

    public static synchronized String why() { return lastWhy; }

    /** 首屏之后调一次即可；已在启动或已就绪就直接返回，不会重复起 */
    public static void warm(final Context ctx) { warm(ctx, false); }

    public static void retry(final Context ctx) {
        synchronized (EngineBoot.class) { state = IDLE; lastWhy = ""; }
        warm(ctx, true);
    }

    private static void warm(final Context ctx, boolean force) {
        final Context app = ctx.getApplicationContext();
        final LocalEngine eng = LocalEngine.get(app);

        if (eng.isRunning() && eng.url() != null) {
            synchronized (EngineBoot.class) { state = READY; lastWhy = ""; }
            fireReady();
            return;
        }
        synchronized (EngineBoot.class) {
            if (state == STARTING && !force) return;
            if (state == READY && !force) return;
            state = STARTING;
            lastWhy = "";
            startedAt = SystemClock.elapsedRealtime();
            gen++;
        }
        final long myGen = gen;

        // 先让界面出来，再后台拉引擎（这里只是再起一个线程，LocalEngine.start 自己也会起线程）
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    String key = DeepSeekBalance.getKey(app);
                    eng.start(key, new LocalEngine.Progress() {
                        @Override
                        public void onStage(String text, int percent) {
                            // 铺环境阶段的进度也当作"正在醒来"
                        }

                        @Override
                        public void onReady(String url) {
                            synchronized (EngineBoot.class) {
                                if (gen != myGen) return;
                                state = eng.isRunning() && eng.url() != null ? READY : FAILED;
                                lastWhy = state == READY ? "" : "引擎进程起来了但没给出地址";
                            }
                            if (state() == READY) fireReady(); else fireFailed(why());
                        }

                        @Override
                        public void onFail(String reason) {
                            synchronized (EngineBoot.class) {
                                if (gen != myGen) return;
                                state = FAILED;
                                lastWhy = shortWhy(reason);
                            }
                            fireFailed(why());
                        }
                    });
                } catch (Throwable e) {
                    synchronized (EngineBoot.class) {
                        if (gen != myGen) return;
                        state = FAILED;
                        lastWhy = "启动出错：" + (e.getMessage() == null ? e.toString() : e.getMessage());
                    }
                    fireFailed(why());
                }
            }
        }, "engine-boot");
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();

        // 守护：90 秒还没起来就认失败，别让界面一直转圈
        UI.postDelayed(new Runnable() {
            @Override
            public void run() {
                boolean fail = false;
                synchronized (EngineBoot.class) {
                    if (gen == myGen && state == STARTING) {
                        long ms = SystemClock.elapsedRealtime() - startedAt;
                        if (ms >= 90000L) {
                            state = FAILED;
                            lastWhy = "等了 " + (ms / 1000) + " 秒还没起来";
                            fail = true;
                        }
                    }
                }
                if (fail) fireFailed(why());
            }
        }, 92000L);
    }

    /** 工作台发消息时用：最多等 timeoutMs，超时就当没醒 */
    public static void await(final long timeoutMs, final Waiter w) {
        boolean nowReady;
        String nowWhy;
        synchronized (EngineBoot.class) {
            if (state == READY) { nowReady = true; nowWhy = ""; }
            else { nowReady = false; nowWhy = state == STARTING ? "" : (lastWhy.length() > 0 ? lastWhy : "引擎没启动"); }
            if (!nowReady && state == STARTING) WAITERS.add(w);
        }
        if (nowReady) { w.onReady(); return; }
        if (nowWhy.length() > 0) { w.onFailed(nowWhy); return; }

        UI.postDelayed(new Runnable() {
            @Override
            public void run() {
                boolean still;
                synchronized (EngineBoot.class) { still = WAITERS.remove(w); }
                if (still) w.onFailed("等了一分钟，引擎还没醒过来");
            }
        }, timeoutMs);
    }

    private static void fireReady() {
        final ArrayList<Waiter> list;
        synchronized (EngineBoot.class) {
            list = new ArrayList<Waiter>(WAITERS);
            WAITERS.clear();
        }
        UI.post(new Runnable() {
            @Override
            public void run() {
                for (Waiter w : list) {
                    try { w.onReady(); } catch (Throwable ignored) { }
                }
            }
        });
    }

    private static void fireFailed(final String why) {
        final ArrayList<Waiter> list;
        synchronized (EngineBoot.class) {
            list = new ArrayList<Waiter>(WAITERS);
            WAITERS.clear();
        }
        UI.post(new Runnable() {
            @Override
            public void run() {
                for (Waiter w : list) {
                    try { w.onFailed(why); } catch (Throwable ignored) { }
                }
            }
        });
    }

    private static boolean lowMemory(Context app) {
        try {
            ActivityManager am = (ActivityManager) app.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return false;
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            return mi.lowMemory;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static String shortWhy(String reason) {
        if (reason == null || reason.length() == 0) return "引擎没起来";
        String s = reason.replace("\n", " ");
        if (s.length() > 120) s = s.substring(0, 120) + "…";
        return s;
    }
}
