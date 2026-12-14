package com.dsha.petfloat;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;
import java.util.ArrayList;

/**
 * 会呼吸、会摆尾、会眨眼、摸得到、白丝能慢慢褪下来的大立绘。
 *
 * 做法：把整张立绘横切成很多薄片，每一片按高度做独立的平移/缩放，
 * 叠起来就得到连续的软体形变。用 drawBitmap 而不是 drawBitmapMesh，
 * 这样硬件加速也能画，不会卡。
 */
public class HeroView extends View {

    private static final int STRIPS = 46;

    /** 腿在画面里的纵向范围（比例） */
    private static final float LEG_TOP = 0.566f;
    private static final float LEG_BOTTOM = 1.0f;

    public static final int ZONE_BODY = 0;
    public static final int ZONE_HEAD = 1;
    public static final int ZONE_LEGS = 2;
    public static final int ZONE_FEET = 3;
    public static final int ZONE_TAIL = 4;
    public static final int ZONE_HAND = 5;
    public static final int ZONE_FACE = 6;
    public static final int ZONE_CHEST = 7;
    public static final int ZONE_PRIVATE = 8;

    /** 触摸时在指尖炸开的小星屑，让“摸到了”这件事有反馈 */
    private static class Spark {
        float x, y, vx, vy, r, rot, spin, life, born;
    }

    private final ArrayList<Spark> sparks = new ArrayList<Spark>();
    private final Paint sparkPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public interface Listener {
        /** 褪袜子阶段：1 往下褪了一点、2 过半、3 褪到底、4 自己穿回去 */
        void onPeel(int stage);

        /** 白丝往上抹、重新穿回去 */
        void onWear(int stage);

        void onPet(int zone);

        void onTap();

        /** 上衣换了没有：true = 换成水手短上衣 */
        void onOutfit(boolean sailor);

        /** 第一次摸腿时的提示 */
        void onHint(String text);
    }

    private Bitmap idle, blink, bare, sailor, sailorBare, pleased, pinched;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF dst = new RectF();
    private final Rect src = new Rect();
    private final RectF dstStrip = new RectF();

    private long startTime = SystemClock.uptimeMillis();
    private boolean running = true;

    // 眨眼
    private long blinkStart = Long.MAX_VALUE;
    private long blinkLen = 0;
    private long nextBlinkAt = 0;
    private long squintUntil = 0;
    private long secondBlinkAt = 0;

    // 触摸
    private boolean touching = false;
    private float touchX, touchY;
    private int touchZone = ZONE_BODY;
    private long pleasedUntil = 0;
    private long pinchUntil = 0;
    private float pinchAlpha = 0f, pinchAlphaTarget = 0f;
    private float pinchDownX = 0f;
    private float pinchStartX = 0f, pinchPivotY = 0f;
    private long blushStart = Long.MAX_VALUE;
    private long downTime = 0;
    private boolean hinted = false;

    // 褪白丝
    private float peelTarget = 0f, peel = 0f;
    private boolean peeling = false;
    private float peelStartY, peelStartP;
    private long restoreAt = 0;
    private int peelStage = 0;
    private float topTarget = 0f, top = 0f;
    private boolean topDrag = false;
    private float topStartY, topStartP;
    private int autoDir = 0;
    private long lastTapAt = 0;
    private boolean lastTapWasLegs = false;

    // 小动作
    private long actStart = Long.MAX_VALUE, actLen = 0;
    private int actType = 0;
    private float actSign = 1f;
    private long nextActAt = 0;

    private Bitmap scaledIdle, scaledBlink, scaledBare, scaledSailor, scaledSailorBare;
    private Bitmap scaledPleased, scaledPinched;
    private int scaledW = 0, scaledH = 0;

    private Listener listener;

    public HeroView(Context c) {
        super(c);
        paint.setFilterBitmap(true);
        setLayerType(View.LAYER_TYPE_NONE, null);
    }

    public void setListener(Listener l) {
        listener = l;
    }

    /** 尾巴单独一层：底背层先盖掉静态尾巴，再把尾巴绕枢轴摆上去 */
    private Bitmap tailPart, tailErase;
    private Bitmap tailCrop, faceCrop;
    private Bitmap faceMask, scaledFaceMask;
    private Bitmap cropSource;
    private static final int TMESH = 10;
    private final float[] tailMesh = new float[(TMESH + 1) * (TMESH + 1) * 2];
    private final float[] faceMesh = new float[(TMESH + 1) * (TMESH + 1) * 2];
    private final RectF tailDstRect = new RectF();
    private final RectF faceDstRect = new RectF();
    private final Paint tailClearPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float tailX0 = 0.628f, tailY0 = 0.581f, tailX1 = 1.0f, tailY1 = 0.807f;
    private float tailPx = 0.821f, tailPy = 0.769f;
    private float tailAngle = 0f, tailVel = 0f, tailEnergy = 0f;
    private final RectF tailDst = new RectF();

    public void setTail(Bitmap part, Bitmap erase, float x0, float y0, float x1, float y1,
                        float px, float py) {
        this.tailPart = part;
        this.tailErase = erase;
        this.tailX0 = x0; this.tailY0 = y0; this.tailX1 = x1; this.tailY1 = y1;
        this.tailPx = px; this.tailPy = py;
        invalidate();
    }

    /** 摸到尾巴时给它一股冲量，靠阻尼弹簧回弹 */
    public void flickTail(float strength) {
        tailVel += strength;
    }

    public void setFaceMask(Bitmap m) {
        this.faceMask = m;
        scaledW = 0;
        scaledH = 0;
        layoutDst(getWidth(), getHeight());
        invalidate();
    }

    public void setBitmaps(Bitmap idle, Bitmap blink, Bitmap bare, Bitmap sailor, Bitmap sailorBare,
                           Bitmap pleased, Bitmap pinched) {
        this.idle = idle;
        this.blink = blink;
        this.bare = bare;
        this.sailor = sailor;
        this.sailorBare = sailorBare;
        this.pleased = pleased;
        this.pinched = pinched;
        scaledW = 0;
        scaledH = 0;
        layoutDst(getWidth(), getHeight());
        invalidate();
    }

    public void setRunning(boolean r) {
        running = r;
        if (r) {
            if (nextBlinkAt == 0) nextBlinkAt = SystemClock.uptimeMillis() + 2600;
            if (nextActAt == 0) nextActAt = SystemClock.uptimeMillis() + 4200;
            invalidate();
        }
    }

    public void blinkNow() {
        long now = SystemClock.uptimeMillis();
        if (now - blinkStart > 600) {
            blinkStart = now;
            blinkLen = 130 + (long) (Math.random() * 90);
            if (Math.random() < 0.35) secondBlinkAt = now + blinkLen + 210;
        }
        invalidate();
    }

    /** 任何部位被碰之后都能来一下「摸脸同款」：脸颊挤压 + 脸红 */
    public void pinchNow(long ms) {
        long now = SystemClock.uptimeMillis();
        pinchUntil = Math.max(pinchUntil, now + ms);
        blushStart = now;
        invalidate();
    }

    public void squint(long ms) {
        squintUntil = SystemClock.uptimeMillis() + ms;
        invalidate();
    }

    /** 自己穿回去，并把状态彻底复位，保证下次还能再脱 */
    public void wearBack(boolean notify) {
        peelTarget = 0f;
        restoreAt = 0;
        peeling = false;
        peelStage = 0;
        if (notify && listener != null) listener.onWear(0);
        invalidate();
    }

    public boolean isBare() {
        return peelTarget > 0.9f;
    }

    private int zoneAt(float x, float y) {
        float u = (x - dst.left) / Math.max(1f, dst.width());
        float v = (y - dst.top) / Math.max(1f, dst.height());
        // 5.109：屏幕四边和角落是背景，点在那里不算摸到人（左下角要留给按钮）
        if (u < 0.13f || u > 0.87f || v > 0.97f || v < 0.02f) return ZONE_BODY;
        // 脸：中间偏上那一块，滑动就是捏脸
        if (v > 0.145f && v < 0.285f && u > 0.335f && u < 0.665f) return ZONE_FACE;
        // 胸：锁骨下那一段，单独一套台词，反应是脸红
        if (v > 0.255f && v < 0.345f && u > 0.345f && u < 0.655f) return ZONE_CHEST;
        // 手：左右两侧中等高度那一小块
        if ((u < 0.235f || u > 0.765f) && v > 0.27f && v < 0.63f) return ZONE_HAND;
        // 短裤/裙下那一带：不管女仆装还是水手服都算私处范围，单独一套「拒绝」台词
        if (v > 0.435f && v < 0.590f && u > 0.275f && u < 0.725f) return ZONE_PRIVATE;
        // 脚：原来只在最底 3% 才算脚，实际根本点不到（都被腿吃掉了），放宽到 0.88 以下
        if (v > 0.885f && u > 0.20f && u < 0.80f) return ZONE_FEET;
        if (v > 0.55f) {
            if (u > 0.70f && v > 0.62f) return ZONE_TAIL;
            return ZONE_LEGS;
        }
        if (v > 0.34f) return ZONE_BODY;
        return ZONE_HEAD;
    }

    public void touchDown(float x, float y) {
        touching = true;
        burstSparks(x, y, 7);
        downTime = SystemClock.uptimeMillis();
        touchX = x;
        touchY = y;
        touchZone = zoneAt(x, y);
        blushStart = downTime;
        // 按部位给不同的反应：摸头偏头、摸脚缩、摸尾巴甩一下
        int react = 0;
        if (touchZone == ZONE_HAND) { actType = 0; }
        if (touchZone == ZONE_FACE) { actType = 0; pinchDownX = x; pinchUntil = downTime + 1400; }
        // 摸头和捏脸统一用同一套反应（挤压+脸红），不再换脸，避免任何错位
        if (touchZone == ZONE_PRIVATE) { actType = 0; blushStart = Long.MAX_VALUE; }
        if (touchZone == ZONE_HEAD) { pinchUntil = downTime + 1700; blushStart = downTime; }
        if (touchZone == ZONE_CHEST) { blushStart = downTime; }
        actType = react;
        actStart = downTime;
        actLen = react == 1 ? 1100 : (react == 2 ? 1300 : 800);
        actSign = (x < dst.left + dst.width() * 0.5f) ? 1f : -1f;
        if ((touchZone == ZONE_BODY || touchZone == ZONE_PRIVATE) && scaledSailor != null) {
            topDrag = true;
            topStartY = y;
            topStartP = topTarget;
        }
        if (touchZone == ZONE_LEGS || touchZone == ZONE_FEET) {
            if (Math.abs(peel - peelTarget) > 0.05f) {
                // 正在自动穿回去的时候按住，就停在这儿
                peelTarget = peel;
            }
            peeling = true;
            autoDir = 0;
            peelStartY = y;
            peelStartP = peelTarget;
            restoreAt = 0;
            blushStart = downTime;
            if (!hinted && listener != null) {
                hinted = true;
                listener.onHint("……想让我脱下来的话，从这里往下抹就好。");
            }
        }
        invalidate();
    }

    public void touchMove(float x, float y) {
        touchX = x;
        touchY = y;
        if (touchZone == ZONE_FACE && !peeling) {
            // 拖得越远，被捏的表情就保持得越久
            if (Math.abs(x - pinchDownX) > 6f) pinchUntil = SystemClock.uptimeMillis() + 1400;
        }
        if (topDrag && !peeling) {
            float travel = Math.max(96f, dst.height() * 0.15f);
            topTarget = Math.max(0f, Math.min(1f, topStartP + (topStartY - y) / travel));
        }
        if (peeling) {
            // 从大腿到脚踝，抹一趟大约是画面高度的 32%
            float travel = Math.max(96f, dst.height() * 0.14f);
            float np = peelStartP + (y - peelStartY) / travel;
            peelTarget = Math.max(0f, Math.min(1f, np));
            restoreAt = 0;
            int st = peelTarget >= 0.86f ? 3 : (peelTarget > 0.45f ? 2 : (peelTarget > 0.10f ? 1 : 0));
            if (st > peelStage) {
                peelStage = st;
                if (listener != null) listener.onPeel(st);
            } else if (st < peelStage) {
                peelStage = st;
                if (listener != null) listener.onWear(st);
            }
        }
        invalidate();
    }

    public void touchUp(boolean moved) {
        touching = false;
        boolean wasPeeling = peeling;
        boolean wasTop = topDrag;
        peeling = false;
        topDrag = false;
        if (wasTop) {
            if (topTarget < 0.16f) topTarget = 0f;
            else if (topTarget > 0.72f) topTarget = 1f;
            boolean changed = Math.abs(peelTarget) < 0.02f;
            if (changed && listener != null) listener.onOutfit(topTarget > 0.7f);
        }
        if (!moved) {
            long now = SystemClock.uptimeMillis();
            long held = now - downTime;
            boolean legs = (touchZone == ZONE_LEGS || touchZone == ZONE_FEET);
            if (touchZone == ZONE_FACE) pinchUntil = Math.max(pinchUntil, SystemClock.uptimeMillis() + 700);
            if (held < 300 && !wasPeeling) {
                if (legs && lastTapWasLegs && now - lastTapAt < 700) {
                    // 连点两下腿：自动慢慢褪 / 慢慢穿回去
                    autoDir = peelTarget > 0.5f ? -1 : 1;
                    lastTapWasLegs = false;
                    if (listener != null) listener.onHint("……那我慢一点，你看着就好。");
                } else if (touchZone == ZONE_BODY && listener != null) {
                    listener.onTap();
                } else if (listener != null) {
                    listener.onPet(touchZone);
                }
            } else if (listener != null) {
                listener.onPet(touchZone);
            }
            lastTapAt = now;
            lastTapWasLegs = legs;
        }
        if (touchZone == ZONE_FACE) pinchUntil = Math.max(pinchUntil, SystemClock.uptimeMillis() + 500);
        if (wasPeeling) {
            if (peelTarget < 0.10f) {
                peelTarget = 0f;
                peelStage = 0;
            } else if (peelTarget > 0.72f) {
                peelTarget = 1f;
                restoreAt = 0;
            }
        }
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        layoutDst(w, h);
    }

    private void layoutDst(int w, int h) {
        if (idle == null || w == 0 || h == 0) return;
        float bw = idle.getWidth(), bh = idle.getHeight();
        // 立绘素材顶部有一段透明边（素材本身的留白），这里把它顶到画面外：
        // 放大到内容刚好铺满高度，并按比例上移，等于把透明边裁掉。
        float s = h / (bh - 156f);
        float dw = bw * s, dh = bh * s;
        float cx = w / 2f;
        dst.set(cx - dw / 2f, -156f * s, cx + dw / 2f, -156f * s + dh);
        int iw = Math.round(dw), ih = Math.round(dh);
        if (iw != scaledW || ih != scaledH) {
            scaledW = iw;
            scaledH = ih;
            scaledIdle = Bitmap.createScaledBitmap(idle, iw, ih, true);
            scaledBlink = blink == null ? null : Bitmap.createScaledBitmap(blink, iw, ih, true);
            scaledBare = bare == null ? null : Bitmap.createScaledBitmap(bare, iw, ih, true);
            scaledSailor = sailor == null ? null : Bitmap.createScaledBitmap(sailor, iw, ih, true);
            scaledSailorBare = sailorBare == null ? null : Bitmap.createScaledBitmap(sailorBare, iw, ih, true);
            scaledPleased = pleased == null ? null : Bitmap.createScaledBitmap(pleased, iw, ih, true);
            scaledPinched = pinched == null ? null : Bitmap.createScaledBitmap(pinched, iw, ih, true);
            scaledFaceMask = faceMask == null ? null : Bitmap.createScaledBitmap(faceMask, iw, ih, true);
            buildCrops();
        }
    }

    /**
     * 表情只作用在脸这一小块：整张图永远是待机那张，
     * 所以身体绝对不动，不会出现“点一下人就跳一下”。
     */
    private void buildCrops() {
        buildCrops(scaledIdle);
    }

    private void buildCrops(Bitmap src) {
        if (src == null) return;
        int W = src.getWidth(), H = src.getHeight();
        tailDstRect.set(dst.left + dst.width() * tailX0, dst.top + dst.height() * tailY0,
                dst.left + dst.width() * tailX1, dst.top + dst.height() * tailY1);
        faceDstRect.set(dst.left + dst.width() * 0.335f, dst.top + dst.height() * 0.125f,
                dst.left + dst.width() * 0.675f, dst.top + dst.height() * 0.295f);
        try {
            int tx = Math.max(0, Math.round(tailDstRect.left - dst.left));
            int ty = Math.max(0, Math.round(tailDstRect.top - dst.top));
            int tw = Math.min(W - tx, Math.round(tailDstRect.width()));
            int th = Math.min(H - ty, Math.round(tailDstRect.height()));
            if (tw > 8 && th > 8) {
                tailCrop = Bitmap.createBitmap(src, tx, ty, tw, th);
                tailDstRect.set(dst.left + tx, dst.top + ty, dst.left + tx + tw, dst.top + ty + th);
            }
            int fx = Math.max(0, Math.round(faceDstRect.left - dst.left));
            int fy = Math.max(0, Math.round(faceDstRect.top - dst.top));
            int fw = Math.min(W - fx, Math.round(faceDstRect.width()));
            int fh = Math.min(H - fy, Math.round(faceDstRect.height()));
            if (fw > 8 && fh > 8) {
                faceCrop = Bitmap.createBitmap(src, fx, fy, fw, fh);
                faceDstRect.set(dst.left + fx, dst.top + fy, dst.left + fx + fw, dst.top + fy + fh);
            }
        } catch (Throwable ignore) {
        }
    }

    /** 尾巴的软摆动：位移从边界和小尾根处收敛到 0，所以永远连在身上。 */
    private void buildTailMesh(float deg) {
        float w = tailDstRect.width(), h = tailDstRect.height();
        float amp = w * 0.0058f * deg;
        int k = 0;
        for (int j = 0; j <= TMESH; j++) {
            float v = j / (float) TMESH;
            for (int i = 0; i <= TMESH; i++) {
                float u = i / (float) TMESH;
                float wgt = (float) (Math.sin(Math.PI * u) * Math.sin(Math.PI * v));
                wgt *= 0.25f + 0.75f * v;
                tailMesh[k++] = tailDstRect.left + w * u + amp * wgt;
                tailMesh[k++] = tailDstRect.top + h * v - amp * 0.30f * wgt * (u - 0.5f) * 2f;
            }
        }
    }

    /** 被捏：脸颊往中间挤一下，只动脸这一块，脖子和身体完全不动。 */
    private void buildFaceMesh(float a) {
        float w = faceDstRect.width(), h = faceDstRect.height();
        float cx = faceDstRect.centerX(), cy = faceDstRect.centerY();
        float squeeze = 0.075f * a;
        int k = 0;
        for (int j = 0; j <= TMESH; j++) {
            float v = j / (float) TMESH;
            for (int i = 0; i <= TMESH; i++) {
                float u = i / (float) TMESH;
                float wgt = (float) (Math.sin(Math.PI * u) * Math.sin(Math.PI * v));
                float x = faceDstRect.left + w * u;
                float y = faceDstRect.top + h * v;
                faceMesh[k++] = x + (cx - x) * squeeze * wgt;
                faceMesh[k++] = y + (y - cy) * squeeze * 0.55f * wgt;
            }
        }
    }

    /** 被捏时两颊的红晕，径向渐变软边叠加，不产生任何边界。 */
    private void drawPinchBlush(Canvas c, float alpha) {
        float w = dst.width(), h = dst.height();
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_OVER));
        int layer = c.saveLayer(dst, null);
        float[] cx = {0.417f, 0.523f};
        for (int i = 0; i < 2; i++) {
            float x = dst.left + w * cx[i], y = dst.top + h * 0.191f;
            p.setShader(new RadialGradient(x, y, w * 0.044f,
                    new int[]{0x8EFF5A80, 0x4AFF678C, 0x00FF678C}, new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
            c.drawCircle(x, y, w * 0.044f, p);
        }
        if (alpha < 1f) {
            Paint m = new Paint();
            m.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
            m.setColor(0xFF000000);
            m.setAlpha((int) (255 * alpha));
            c.drawRect(dst, m);
        }
        c.restoreToCount(layer);
    }

    private void drawFacePatch(Canvas c, Bitmap bmp, float dxf, float dyf, float alpha) {
        float w = dst.width(), h = dst.height();
        int layer = c.saveLayer(dst, null);
        int sv = c.save();
        c.clipRect(dst.left + w * 0.26f, dst.top + h * 0.055f,
                dst.left + w * 0.76f, dst.top + h * 0.28f);
        c.translate(w * dxf, h * dyf);
        paint.setAlpha((int) (255 * Math.max(0f, Math.min(1f, alpha))));
        paint.setXfermode(null);
        c.drawBitmap(bmp, null, dst, paint);
        c.restoreToCount(sv);
        Paint mask = new Paint(Paint.ANTI_ALIAS_FLAG);
        mask.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        if (scaledFaceMask != null) {
            // 用按原画五官描出来的遮罩，边缘顺着脸型走，不会出现方形接缝或“脸被平移”
            c.drawBitmap(scaledFaceMask, null, dst, mask);
        } else {
            mask.setShader(new RadialGradient(dst.left + w * 0.505f, dst.top + h * 0.183f, w * 0.215f,
                    new int[]{0xFFFFFFFF, 0xFFFFFFFF, 0x00FFFFFF}, new float[]{0f, 0.52f, 1f},
                    Shader.TileMode.CLAMP));
            c.drawRect(dst, mask);
        }
        c.restoreToCount(layer);
    }

    private void burstSparks(float x, float y, int n) {
        long now = SystemClock.uptimeMillis();
        float d = getResources().getDisplayMetrics().density;
        for (int i = 0; i < n; i++) {
            Spark s = new Spark();
            s.x = x + (float) ((Math.random() - 0.5) * 10 * d);
            s.y = y + (float) ((Math.random() - 0.5) * 10 * d);
            float ang = (float) (Math.random() * Math.PI * 2);
            float sp = (9 + (float) Math.random() * 15) * d;
            s.vx = (float) Math.cos(ang) * sp;
            s.vy = (float) Math.sin(ang) * sp - 6 * d;
            s.r = (2.0f + (float) Math.random() * 2.8f) * d;
            s.rot = (float) (Math.random() * 360);
            s.spin = (float) ((Math.random() - 0.5) * 160);
            s.life = 520 + (float) Math.random() * 340;
            s.born = now + (long) (Math.random() * 80);
            sparks.add(s);
        }
    }

    private void drawSparks(Canvas c, long now) {
        if (sparks.isEmpty()) return;
        float d = getResources().getDisplayMetrics().density;
        for (int i = sparks.size() - 1; i >= 0; i--) {
            Spark s = sparks.get(i);
            float k = (now - s.born) / s.life;
            if (k < 0f) continue;
            if (k >= 1f) { sparks.remove(i); continue; }
            float fade = (float) Math.pow(1f - k, 1.4f);
            float grow = 1f + k * 0.7f;
            float r = s.r * grow;
            float a = 255 * fade;
            sparkPaint.setAlpha((int) (a * 0.85f));
            sparkPaint.setColor(0xFFB9E4FF);
            sparkPaint.setStyle(Paint.Style.FILL);
            c.save();
            c.translate(s.x + s.vx * (k * s.life) / 1000f,
                    s.y + s.vy * (k * s.life) / 1000f + 9f * d * k * k);
            c.rotate(s.rot + s.spin * k);
            // 四角星：两个细长的菱形叠成一个十字
            Path star = new Path();
            star.moveTo(0, -r * 2.2f);
            star.lineTo(r * 0.45f, 0);
            star.lineTo(0, r * 2.2f);
            star.lineTo(-r * 0.45f, 0);
            star.close();
            c.drawPath(star, sparkPaint);
            Path star2 = new Path();
            star2.moveTo(-r * 1.1f, 0);
            star2.lineTo(0, r * 0.5f);
            star2.lineTo(r * 1.1f, 0);
            star2.lineTo(0, -r * 0.5f);
            star2.close();
            sparkPaint.setAlpha((int) (a * 0.45f));
            c.drawPath(star2, sparkPaint);
            sparkPaint.setAlpha((int) (a * 0.30f));
            c.drawCircle(0, 0, r * 2.6f, sparkPaint);
            c.restore();
        }
        if (!sparks.isEmpty()) postInvalidateOnAnimation();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (idle == null) return;
        if (dst.width() == 0) layoutDst(getWidth(), getHeight());

        long now = SystemClock.uptimeMillis();
        float t = (now - startTime) / 1000f;

        updateActions(now);

        if (autoDir != 0 && !peeling) {
            peelTarget = Math.max(0f, Math.min(1f, peelTarget + autoDir * 0.020f));
            if (peelTarget <= 0f || peelTarget >= 1f) {
                restoreAt = 0;
                autoDir = 0;
            }
        }
        peel += (peelTarget - peel) * 0.16f;
        if (Math.abs(peelTarget - peel) < 0.004f) peel = peelTarget;
        // 褪下来的白丝不再自动穿回去，只等你手动抹上去自己穿
        if (restoreAt > 0) restoreAt = 0;

        // 身后的一层柔光，让立绘从背景里浮出来
        Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
        glow.setShader(new RadialGradient(dst.left + dst.width() * 0.5f,
                dst.top + dst.height() * 0.52f, dst.width() * 0.78f,
                new int[]{0x3A3E6BB0, 0x143E6BB0, 0x003E6BB0},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawRect(dst.left, dst.top, dst.right, dst.bottom, glow);

        boolean pinchedNow = now < pinchUntil;
        boolean pleasedNow = now < pleasedUntil;
        boolean blinkNow = isBlinking(now);
        pinchAlphaTarget = pinchedNow ? 0.55f : 0f;
        // 主体固定女仆装：水手服用「装卸线」盖在上面，任何时刻都不换底图，
        // 这样穿/脱都是一条线在走，不会再出现换图瞬间的跳帧
        Bitmap bmp = scaledIdle != null ? scaledIdle : idle;
        if (bmp != cropSource) { cropSource = bmp; buildCrops(bmp); }
        if (bmp == null) return;

        float actEnv = 0f;
        if (actType != 0) {
            float k = (now - actStart) / (float) Math.max(1, actLen);
            if (k >= 1f) actType = 0;
            else actEnv = (float) Math.sin(Math.min(1f, k) * Math.PI);
        }

        drawStrips(canvas, bmp, t, actEnv, 255);

        // 不再做整张脸替换
        pinchAlpha += (pinchAlphaTarget - pinchAlpha) * 0.14f;
        if (pinchAlpha > 0.02f) {
            if (faceCrop != null) {
                buildFaceMesh(pinchAlpha);
                paint.setAlpha(255);
                paint.setXfermode(null);
                canvas.drawBitmapMesh(faceCrop, TMESH, TMESH, faceMesh, 0, null, 0, paint);
            }
            drawPinchBlush(canvas, pinchAlpha);
        }


        // 尾巴：不再抠层替换，直接对尾巴这一小块做网格形变，颈部像素完全不动
        if (tailCrop != null) {
            float dt = 0.016f;
            tailVel += (-0.42f * tailAngle - 0.20f * tailVel) * dt;
            tailAngle += tailVel * dt;
            if (tailAngle > 4.2f) { tailAngle = 4.2f; tailVel *= 0.4f; }
            if (tailAngle < -4.2f) { tailAngle = -4.2f; tailVel *= 0.4f; }
            if (Math.abs(tailAngle) < 0.01f && Math.abs(tailVel) < 0.02f) {
                tailAngle = 0f;
                tailVel = 0f;
            }
            float sway = (float) Math.sin(now * 0.0018f) * 1.4f + tailAngle;
            buildTailMesh(sway);
            paint.setAlpha(255);
            paint.setXfermode(null);
            canvas.drawBitmapMesh(tailCrop, TMESH, TMESH, tailMesh, 0, null, 0, paint);
        }

        top += (topTarget - top) * 0.17f;
        if (Math.abs(topTarget - top) < 0.004f) top = topTarget;
        if (scaledSailor != null && top > 0.004f) {
            // 不再用整体透明度交叉淡入淡出（那会两层衣服叠在一起发灰），
            // 改成一条从领口往下走的“装卸线”，水手服在这条线以上显示，
            // 线边缘做两段羽化，看起来就是衣服被穿上去 / 褪下来。
            float hh = dst.height();
            float y0 = dst.top;
            float prog = Math.min(1f, top / 0.85f);
            float yEdge = dst.top + hh * prog;
            float soft = hh * 0.075f;
            float ySolid = yEdge - soft;
            int sv = canvas.save();
            if (ySolid > y0) {
                canvas.clipRect(dst.left, y0, dst.right, ySolid);
                drawStrips(canvas, scaledSailor, t, actEnv, 255);
                canvas.restoreToCount(sv);
                sv = canvas.save();
            }
            canvas.clipRect(dst.left, Math.max(y0, ySolid), dst.right, yEdge - soft * 0.45f);
            drawStrips(canvas, scaledSailor, t, actEnv, 200);
            canvas.restoreToCount(sv);
            sv = canvas.save();
            canvas.clipRect(dst.left, Math.max(y0, yEdge - soft * 0.45f), dst.right, yEdge);
            drawStrips(canvas, scaledSailor, t, actEnv, 110);
            canvas.restoreToCount(sv);
        }

        // 褪下来的部分：裸腿版本盖在上面，袜口是一条会随手指往下走的波浪线
        if (bare != null && peel > 0.002f) {
            float w = dst.width(), h = dst.height();
            float legTopBase = LEG_TOP + (0.585f - LEG_TOP) * Math.min(1f, top);
            float hemY = dst.top + (legTopBase + peel * (LEG_BOTTOM - legTopBase)) * h;
            Path clip = new Path();
            float clipTop = dst.top + h * 0.545f;
            clip.moveTo(dst.left, clipTop);
            clip.lineTo(dst.left, hemY);
            float amp = h * 0.006f;
            int seg = 8;
            for (int i = 1; i <= seg; i++) {
                float x0 = dst.left + (dst.width() * (i - 1)) / seg;
                float x1 = dst.left + (dst.width() * i) / seg;
                float y0 = hemY + (float) Math.sin(peel * 3.1f + (i - 1) * 1.1f) * amp;
                float y1 = hemY + (float) Math.sin(peel * 3.1f + i * 1.1f) * amp;
                clip.quadTo((x0 + x1) / 2f, (y0 + y1) / 2f - amp * 0.8f, x1, y1);
            }
            clip.lineTo(dst.right, clipTop);
            clip.close();
            int save = canvas.save();
            canvas.clipPath(clip);
            Bitmap useBare = (top > 0.62f && scaledSailorBare != null) ? scaledSailorBare : scaledBare;
            if (useBare != null) drawStrips(canvas, useBare, t, actEnv, 255);
            canvas.restoreToCount(save);

            // 袜子褪到一半时，脚上的鞋子也一起消失，露出光脚
            if (useBare != null && peel > 0.45f) {
                float fa = Math.min(1f, (peel - 0.45f) / 0.35f);
                int sv2 = canvas.save();
                canvas.clipRect(dst.left, dst.top + dst.height() * 0.905f, dst.right, dst.bottom);
                drawStrips(canvas, useBare, t, actEnv, (int) (255 * fa));
                canvas.restoreToCount(sv2);
            }
        }

        if (blushStart != Long.MAX_VALUE) {
            float k = (now - blushStart) / 1900f;
            if (k >= 1f) blushStart = Long.MAX_VALUE;
            else drawBlush(canvas, (float) Math.min(1f, Math.sin(Math.min(1f, k) * Math.PI) * 0.72f));
        }

        drawSparks(canvas, now);

        if (running) postInvalidateOnAnimation();
    }

    /**
     * 一片一片画：每片按高度取自己的位移，拼起来就是连续的形变。
     */
    private void drawStrips(Canvas canvas, Bitmap bmp, float t, float actEnv, int alpha) {
        paint.setAlpha(alpha);
        paint.setFilterBitmap(true);
        paint.setDither(true);
        float w = dst.width(), h = dst.height();
        int bw = bmp.getWidth(), bh = bmp.getHeight();
        float ampWave = 0f;
        float ampLean = 0f;
        float breath = 0f;
        float touchR = w * 0.30f;

        for (int j = 0; j < STRIPS; j++) {
            float v0 = (float) j / STRIPS;
            float v1 = (float) (j + 1) / STRIPS;
            float v = (v0 + v1) / 2f;

            float band = clamp((v - 0.38f) / 0.62f, 0f, 1f);
            float a = ampWave * band * band;
            if (actType == 2) a *= (1f + 1.3f * actEnv * actSign);
            float ph = t * 2.05f + v * 0.9f + actEnv * actSign * 0.7f;

            float dx = a * (float) Math.sin(v * 7.2f - ph);
            float dy = a * 0.30f * (float) Math.cos(v * 5.6f - t * 1.5f);

            float band2 = clamp((v - 0.10f) / 0.28f, 0f, 1f) * clamp((0.64f - v) / 0.30f, 0f, 1f);
            dx += ampWave * 0.42f * band2 * (float) Math.sin(v * 12f + t * 1.7f);

            dx += ampLean * (1f - v) * (float) Math.sin(t * 0.62f);

            dy += -(1f - v) * h * breath;
            float scaleX = 1f + breath * 0.55f;

            if (actType == 1 && v < 0.36f) {
                float wgt = (0.36f - v) / 0.36f;
                dx += w * 0.028f * actEnv * actSign * wgt * wgt;
                dy += h * 0.004f * actEnv * wgt;
            }




            float y0 = dst.top + v0 * h + dy;
            float y1 = dst.top + v1 * h + dy;
            float xl = dst.left + dx + (w - w * scaleX) / 2f;
            float xr = dst.right + dx - (w - w * scaleX) / 2f;

            int pad = 4;
            src.set(0, Math.max(0, (int) (v0 * bh) - pad), bw,
                    Math.min(bh, (int) (v1 * bh) + pad));
            dstStrip.set(xl, y0 - pad, xr, y1 + pad);
            canvas.drawBitmap(bmp, src, dstStrip, paint);
        }
    }

    private void drawBlush(Canvas canvas, float alpha) {
        float w = dst.width(), h = dst.height();
        float cy = dst.top + h * 0.191f;
        float rx = w * 0.040f, ry = h * 0.0125f;
        int color = ((int) (Math.min(1f, alpha) * 255) << 24) | 0x00FF4E70;
        for (int s = -1; s <= 1; s += 2) {
            float cx = dst.left + w * (0.470f + s * 0.053f);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setShader(new RadialGradient(cx, cy, rx,
                    new int[]{color, (color & 0x00FFFFFF)}, new float[]{0f, 1f}, Shader.TileMode.CLAMP));
            canvas.save();
            canvas.scale(1f, ry / rx, cx, cy);
            canvas.drawCircle(cx, cy, rx, p);
            canvas.restore();
        }
    }

    private boolean isBlinking(long now) {
        // 眨眼素材与待机图五官对不上，替换会像“换脸+整个人抖动”，故关闭整帧眨眼
        return false;
    }

    private void updateActions(long now) {
        // 不动了：只有被摸到才反应，平时完全静止
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }
}
