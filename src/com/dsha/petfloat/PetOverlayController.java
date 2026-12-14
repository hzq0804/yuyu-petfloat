package com.dsha.petfloat;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.SystemClock;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Toast;
import android.webkit.WebSettings;

/**
 * One transparent, draggable pet window; used by both the foreground service and the a11y mode.
 *
 * Edge docking: releasing the window near the left/right edge tucks it away so only a strip of the
 * pet stays on screen (and the rest of the window is off-screen, where it cannot eat touches).
 * While docked the pet keeps quiet and peeks out on its own every few minutes.
 */
public class PetOverlayController implements DraggableWebView.Host {

    /** Extra height reserved above the pet for the speech bubble; the pet keeps its original size. */
    private static final float BUBBLE_ZONE = 52f;   // dp，与 pet.html 里预留的高度一致
    private static final float PET_W = 150f;        // dp，窗口只比鱼身宽一点，减少挡住触摸的面积
    private static final float PET_H = 152f;        // dp
    private static final float PEEK = 70f;          // dp，贴边时露在外面的宽度（一个脑袋）
    private static final float DOCK_TRIGGER = 40f;  // dp，松手时离边缘小于这个就吸附

    private final Context context;
    private final int layoutType;

    /** The window currently shown by either carrier; only one pet may exist at a time. */
    private static PetOverlayController current;

    private WindowManager wm;
    private DraggableWebView web;
    private WindowManager.LayoutParams lp;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private ValueAnimator animator;
    private ValueAnimator struggleAnim;
    private PetActionMenu actionMenu;
    private KeyPanel keyPanel;
    private AppPickerPanel appPicker;

    private int screenW;
    private int winW, winH;

    /** 0 = 悬空, 1 = 贴左, 2 = 贴右 */
    private int dock = 0;
    /** 贴边状态下手动点出来 / 自己探头时，临时完全显示 */
    private boolean expanded = false;
    /** 正在沿屏幕横着散步 */
    private boolean walking = false;

    private final Runnable peekOut = new Runnable() {
        @Override
        public void run() {
            if (dock != 0 && !expanded) expand(9000, false);
        }
    };
    private final Runnable walkTick = new Runnable() {
        @Override
        public void run() {
            maybeWalk();
        }
    };
    private final Runnable retreat = new Runnable() {
        @Override
        public void run() {
            if (dock != 0) collapse();
        }
    };

    private int startX, startY;
    private float downRawX, downRawY;

    public PetOverlayController(Context context, int layoutType) {
        this.context = context;
        this.layoutType = layoutType;
    }

    public boolean isShowing() {
        return web != null;
    }

    /** The live window, whichever carrier owns it. */
    public static PetOverlayController current() {
        return current;
    }

    public void show(boolean eco) {
        if (web != null) return;
        PetOverlayController other = current;
        if (other != null && other != this) other.hide();
        wm = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
        if (wm == null) return;

        DisplayMetrics metrics = new DisplayMetrics();
        wm.getDefaultDisplay().getMetrics(metrics);
        screenW = metrics.widthPixels;

        winW = dp(PET_W);
        winH = dp(PET_H) + dp(BUBBLE_ZONE);
        int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;

        lp = new WindowManager.LayoutParams(winW, winH, layoutType, flags, PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = Math.max(0, (metrics.widthPixels - winW) / 2);
        lp.y = Math.max(dp(60f), metrics.heightPixels - winH - dp(150f));

        web = new DraggableWebView(context);
        web.host = this;
        web.setBackgroundColor(Color.TRANSPARENT);
        web.setKeepScreenOn(false);

        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setAllowFileAccess(true);
        try {
            settings.setAllowFileAccessFromFileURLs(true);
            settings.setAllowUniversalAccessFromFileURLs(true);
        } catch (Throwable ignored) {
        }

        web.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        web.loadUrl("file:///android_asset/pet.html" + (eco ? "?eco=1" : ""));

        try {
            wm.addView(web, lp);
            current = this;
            scheduleWalk();
        } catch (Throwable error) {
            try {
                web.destroy();
            } catch (Throwable ignored) {
            }
            web = null;
        }
    }

    public void hide() {
        handler.removeCallbacks(peekOut);
        handler.removeCallbacks(retreat);
        handler.removeCallbacks(walkTick);
        walking = false;
        stopStruggle();
        cancelAnim();
        if (actionMenu != null) actionMenu.hide();
        if (keyPanel != null) keyPanel.hide();
        if (appPicker != null) appPicker.hide();
        if (web == null) return;
        try {
            if (wm != null) wm.removeView(web);
        } catch (Throwable ignored) {
        }
        try {
            web.destroy();
        } catch (Throwable ignored) {
        }
        web = null;
        current = null;
        dock = 0;
        expanded = false;
    }

    public void pauseVideo() {
        js("window.petPause && window.petPause()");
    }

    public void resumeVideo() {
        js("window.petResume && window.petResume()");
    }

    /** 让鱼鱼说一句话（气泡） */
    private void say(String text) {
        if (web == null || text == null) return;
        String safe = text.replace("\\", "").replace("'", "\\'").replace("\n", " ");
        js("window.petSay && window.petSay('" + safe + "')");
    }

    private void showKeyPanel() {
        if (keyPanel == null) {
            keyPanel = new KeyPanel(context, layoutType, new KeyPanel.Listener() {
                @Override
                public void onSaved(String key) {
                    if (key != null && key.length() > 8) {
                        say("记住啦，点「查 DeepSeek 余额」试试～");
                    } else {
                        say("没填 Key 呀，那我查不了余额呢");
                    }
                }
            });
        }
        keyPanel.show();
    }

    private void showAppPicker() {
        if (appPicker == null) {
            appPicker = new AppPickerPanel(context, layoutType, new AppPickerPanel.Listener() {
                @Override
                public void onPicked(String packageName, String label) {
                    say("「" + label + "」加好了，长按可以删掉");
                }
            });
        }
        appPicker.show();
    }

    private void js(String script) {
        if (web == null) return;
        try {
            web.evaluateJavascript(script, null);
        } catch (Throwable ignored) {
        }
    }

    /** Tells the page which edge it is tucked against, so the fish body itself moves into view. */
    private void jsDock(String side) {
        js("window.petDock && window.petDock('" + side + "')");
    }

    private int dp(float value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    /* ---------------- 拖动 ---------------- */

    /** 拖着走的时候让整只鱼左右扭、上下蹦、微微缩一下，像被拎起来扑腾 */
    private void startStruggle() {
        stopStruggle();
        if (web == null) return;
        try {
            final float bounce = dp(3.5f);
            struggleAnim = ValueAnimator.ofFloat(0f, 1f);
            struggleAnim.setDuration(460);
            struggleAnim.setRepeatMode(ValueAnimator.RESTART);
            struggleAnim.setRepeatCount(ValueAnimator.INFINITE);
            struggleAnim.setInterpolator(new android.view.animation.LinearInterpolator());
            struggleAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator a) {
                    if (web == null) return;
                    float t = (Float) a.getAnimatedValue();
                    double phase = t * Math.PI * 2;
                    try {
                        // 左右甩：幅度大，带一点点不对称
                        float rot = (float) (Math.sin(phase) * 7.0
                                + Math.sin(phase * 2) * 1.6);
                        // 上下蹿：跟甩动错开四分之一拍，看着像在使劲
                        float dy = (float) (Math.cos(phase) * bounce);
                        // 被拎起来时轻微拉长、松手回弹
                        float sx = 1f + (float) (Math.cos(phase) * 0.035);
                        float sy = 1f - (float) (Math.cos(phase) * 0.035);
                        web.setRotation(rot);
                        web.setTranslationY(dy);
                        web.setScaleX(sx);
                        web.setScaleY(sy);
                    } catch (Throwable ignored) {
                    }
                }
            });
            struggleAnim.start();
        } catch (Throwable ignored) {
            struggleAnim = null;
        }
    }

    private void stopStruggle() {
        try {
            if (struggleAnim != null) struggleAnim.cancel();
        } catch (Throwable ignored) {
        }
        struggleAnim = null;
        if (web != null) {
            try {
                web.setRotation(0f);
                web.setTranslationY(0f);
                web.setScaleX(1f);
                web.setScaleY(1f);
            } catch (Throwable ignored) {
            }
        }
    }

    @Override
    public void onDragStart(float rawX, float rawY) {
        if (lp == null) return;
        cancelAnim();
        handler.removeCallbacks(peekOut);
        handler.removeCallbacks(retreat);
        startX = lp.x;
        startY = lp.y;
        downRawX = rawX;
        downRawY = rawY;
        handler.removeCallbacks(walkTick);
        walking = false;
        startStruggle();
        if (dock != 0) {
            // 一拖就说明要出来，先把内容摆正，避免拖动过程中鱼身还是贴边偏移的状态
            dock = 0;
            expanded = false;
            js("window.petDragStart && window.petDragStart()");
            jsDock("");
        } else {
            js("window.petDragStart && window.petDragStart()");
        }
    }

    @Override
    public void onDragMove(float rawX, float rawY) {
        if (lp == null || web == null || wm == null) return;
        lp.x = startX + Math.round(rawX - downRawX);
        lp.y = startY + Math.round(rawY - downRawY);
        try {
            wm.updateViewLayout(web, lp);
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onDragEnd() {
        if (lp == null) return;
        stopStruggle();
        js("window.petDragEnd && window.petDragEnd()");
        int peekPx = dp(PEEK);
        int trigger = dp(DOCK_TRIGGER);
        if (lp.x <= trigger) {
            dock(1, peekPx);
        } else if (lp.x + winW >= screenW - trigger) {
            dock(2, peekPx);
        } else {
            dock = 0;
            expanded = false;
            jsDock("");
            handler.removeCallbacks(peekOut);
            handler.removeCallbacks(retreat);
        }
        scheduleWalk();
    }

    /** 连点计数：连点三下把鱼收起来 */
    private int tapCount = 0;
    private long lastTapAt = 0;

    /** 收起鱼的整套动作：停窗口、清 wanted、通知服务退场 */
    private void retractPet() {
        try {
            context.getSharedPreferences(PetOverlayService.PREFS, Context.MODE_PRIVATE).edit()
                    .putBoolean(PetOverlayService.KEY_WANTED, false).apply();
        } catch (Throwable ignored) {}
        hide();
        // 另一种载体如果也在显示，顺手收掉（不能从 hide 里回掉自己，会死递归）
        try {
            PetOverlayController a11y = LocalA11yService.controller;
            if (a11y != null && a11y != this) a11y.hide();
        } catch (Throwable ignored) {}
        try {
            Intent it = new Intent(context, PetOverlayService.class);
            it.setAction(PetOverlayService.ACTION_HIDE);
            context.startService(it);
        } catch (Throwable ignored) {}
        try {
            Toast.makeText(context, "鱼收起来了，想放出来回 App 点一下", Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {}
    }

    @Override
    public void onTap() {
        long now = SystemClock.uptimeMillis();
        if (now - lastTapAt > 700) tapCount = 0;
        lastTapAt = now;
        tapCount++;
        try { Affinity.add(context, 1); } catch (Throwable ignored) {}
        if (tapCount >= 3) {
            tapCount = 0;
            retractPet();
            return;
        }
        if (walking) {
            walking = false;
            handler.removeCallbacks(walkTick);
            js("window.petWalkStop && window.petWalkStop()");
            scheduleWalk();
        }
        if (dock != 0 && !expanded) {
            expand(18000, true);
            return;
        }
        js("window.petTap && window.petTap()");
    }

    /** 长按桌宠：弹出动作菜单（贴边时先整个滑出来，不然菜单打开也看不见鱼）。 */
    @Override
    public void onLongPress() {
        if (web == null) return;
        if (walking) {
            walking = false;
            handler.removeCallbacks(walkTick);
            js("window.petWalkStop && window.petWalkStop()");
        }
        if (dock != 0 && !expanded) expand(25000, false);
        if (actionMenu == null) {
            actionMenu = new PetActionMenu(context, layoutType, new PetActionMenu.Listener() {
                @Override
                public void onCheckBalance() {
                    say("等我数一下钱包…");
                    DeepSeekBalance.fetch(context, new DeepSeekBalance.Callback() {
                        @Override
                        public void onResult(final String text, boolean ok) {
                            handler.post(new Runnable() {
                                @Override
                                public void run() {
                                    say(text);
                                }
                            });
                            if (!ok) {
                                handler.post(new Runnable() {
                                    @Override
                                    public void run() {
                                        showKeyPanel();
                                    }
                                });
                            }
                        }
                    });
                }

                @Override
                public void onEditKey() {
                    showKeyPanel();
                }

                @Override
                public void onLaunchApp(String pkg, String label) {
                    if (!AppShortcut.launch(context, pkg)) {
                        say("「" + label + "」打不开了，可能被卸载了");
                    }
                }

                @Override
                public void onAddApp() {
                    showAppPicker();
                }

                @Override
                public void onRemoveApp(String pkg, String label) {
                    say("已经删掉「" + label + "」啦");
                }

                @Override
                public void onPick(String key, String label) {
                    js("window.petAction && window.petAction('" + key + "','" + label.replace("'", "") + "')");
                    if (dock != 0) {
                        handler.removeCallbacks(retreat);
                        handler.postDelayed(retreat, 16000);
                    }
                    scheduleWalk();
                }
            });
        }
        actionMenu.show();
    }

    /* ---------------- 贴边 / 探头 ---------------- */

    private void dock(int side, int peekPx) {
        dock = side;
        expanded = false;
        handler.removeCallbacks(walkTick);
        walking = false;
        jsDock(side == 1 ? "L" : "R");
        int target = side == 1 ? -(winW - peekPx) : screenW - peekPx;
        animateX(target, 180);
        schedulePeek();
    }

    /** 完全显示（自己探头或被点出来），停留 holdMs 后缩回去。 */
    private void expand(int holdMs, boolean tapped) {
        if (dock == 0) return;
        expanded = true;
        handler.removeCallbacks(peekOut);
        handler.removeCallbacks(retreat);
        jsDock("");
        animateX(dock == 1 ? 0 : screenW - winW, 200);
        if (tapped) {
            handler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    js("window.petTap && window.petTap()");
                }
            }, 220);
        }
        handler.postDelayed(retreat, holdMs);
    }

    private void collapse() {
        if (dock == 0) return;
        expanded = false;
        int peekPx = dp(PEEK);
        jsDock(dock == 1 ? "L" : "R");
        animateX(dock == 1 ? -(winW - peekPx) : screenW - peekPx, 220);
        schedulePeek();
    }

    /** 贴边后每隔 4～10 分钟自己探一次头。 */
    private void schedulePeek() {
        handler.removeCallbacks(peekOut);
        long delay = 240000L + (long) (Math.random() * 360000L);
        handler.postDelayed(peekOut, delay);
    }

    /** 每隔 50～120 秒考虑散一次步。 */
    private void scheduleWalk() {
        handler.removeCallbacks(walkTick);
        handler.postDelayed(walkTick, 50000L + (long) (Math.random() * 70000L));
    }

    private void maybeWalk() {
        if (web == null || dock != 0 || expanded || walking) {
            scheduleWalk();
            return;
        }
        int dist = dp(70f + (float) (Math.random() * 130f));
        boolean left = Math.random() < 0.5;
        int target = lp.x + (left ? -dist : dist);
        int maxRight = Math.max(0, screenW - winW);
        if (target < 0) target = 0;
        if (target > maxRight) target = maxRight;
        int delta = Math.abs(target - lp.x);
        if (delta < dp(40f)) {
            scheduleWalk();
            return;
        }
        walking = true;
        js("window.petWalkStart && window.petWalkStart(" + (left ? -1 : 1) + ")");
        int duration = Math.max(420, delta * 3);
        animateX(target, duration);
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (!walking) return;
                walking = false;
                js("window.petWalkStop && window.petWalkStop()");
                scheduleWalk();
            }
        }, duration + 150);
    }

    private void animateX(final int target, int duration) {
        if (lp == null || web == null || wm == null) return;
        cancelAnim();
        animator = ValueAnimator.ofInt(lp.x, target);
        animator.setDuration(duration);
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                if (lp == null || web == null || wm == null) return;
                lp.x = (Integer) animation.getAnimatedValue();
                try {
                    wm.updateViewLayout(web, lp);
                } catch (Throwable ignored) {
                }
            }
        });
        try {
            animator.start();
        } catch (Throwable ignored) {
        }
    }

    private void cancelAnim() {
        if (animator != null) {
            try {
                animator.cancel();
            } catch (Throwable ignored) {
            }
            animator = null;
        }
    }
}