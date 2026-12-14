package com.dsha.petfloat;

import android.app.Activity;
import android.content.Intent;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.os.Handler;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.VideoView;

/** 开机动画：播放用户自己设置的视频或图片，严格按原始比例显示，不裁切不拉伸 */
public class SplashActivity extends Activity {

    private VideoView vv;
    private boolean gone = false;
    private boolean preview = false;
    private final Handler handler = new Handler();
    private static final long IMAGE_MS = 1800L;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN,
                WindowManager.LayoutParams.FLAG_FULLSCREEN);
        super.onCreate(savedInstanceState);
        preview = getIntent().getBooleanExtra("preview", false);

        if (!Splash.has(this)) {
            go();
            return;
        }

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);

        TextView hint = new TextView(this);
        hint.setText("轻触跳过");
        hint.setTextSize(11f);
        hint.setTextColor(0x40FFFFFF);
        FrameLayout.LayoutParams hl = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        hl.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        hl.bottomMargin = dp(26);

        if (Splash.type(this) == Splash.IMAGE) {
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            root.addView(iv, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
            try {
                iv.setImageURI(android.net.Uri.fromFile(Splash.file(this)));
            } catch (Throwable e) {
                go();
                return;
            }
            root.addView(hint, hl);
            handler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    go();
                }
            }, IMAGE_MS);
        } else {
            vv = new VideoView(this);
            root.addView(vv, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
            vv.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                @Override
                public void onPrepared(MediaPlayer m) {
                    m.setVolume(0f, 0f);          // 开机不吵，声音默认关
                    m.setLooping(false);
                    sizeTo(vv.getWidth(), vv.getHeight());
                }
            });
            vv.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override
                public void onCompletion(MediaPlayer m) {
                    go();
                }
            });
            vv.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override
                public boolean onError(MediaPlayer m, int what, int extra) {
                    go();
                    return true;
                }
            });
            root.addView(hint, hl);
        }

        root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                go();
            }
        });
        setContentView(root);

        if (vv != null) {
            vv.setVideoPath(Splash.file(this).getAbsolutePath());
            vv.start();
        }
    }

    /** 按视频真实尺寸算出等比显示框，居中放好 —— 不改画面比例 */
    private void sizeTo(int availW, int availH) {
        int w = availW > 0 ? availW : getResources().getDisplayMetrics().widthPixels;
        int h = availH > 0 ? availH : getResources().getDisplayMetrics().heightPixels;

        int sw = 0, sh = 0;
        try {
            android.media.MediaMetadataRetriever r = new android.media.MediaMetadataRetriever();
            r.setDataSource(Splash.file(this).getAbsolutePath());
            String a = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH);
            String b = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
            String rot = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
            sw = a == null ? 0 : Integer.parseInt(a);
            sh = b == null ? 0 : Integer.parseInt(b);
            if (rot != null && (Integer.parseInt(rot) == 90 || Integer.parseInt(rot) == 270)) {
                int t = sw;
                sw = sh;
                sh = t;
            }
            r.release();
        } catch (Throwable ignored) {
        }
        if (sw <= 0 || sh <= 0) return;

        getSharedPreferences("petfloat", MODE_PRIVATE).edit()
                .putString("splash_info", sw + "×" + sh + " / 屏幕 " + w + "×" + h).apply();

        float scale = Math.min((float) w / sw, (float) h / sh);
        int dw = Math.round(sw * scale);
        int dh = Math.round(sh * scale);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dw, dh);
        lp.gravity = Gravity.CENTER;
        if (vv != null) vv.setLayoutParams(lp);
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private void go() {
        if (gone) return;
        gone = true;
        handler.removeCallbacksAndMessages(null);
        try {
            if (vv != null) {
                vv.stopPlayback();
                vv = null;
            }
        } catch (Throwable ignored) {
        }
        if (!preview) startActivity(new Intent(this, WelcomeActivity.class));
        finish();
        overridePendingTransition(0, 0);
    }

    @Override
    protected void onPause() {
        super.onPause();
        go();
    }
}
