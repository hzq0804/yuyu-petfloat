package com.dsha.petfloat;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.webkit.WebView;

/** WebView that turns its own touches into window drags, taps and long-press instead of page scrolling. */
public class DraggableWebView extends WebView {

    public interface Host {
        void onDragStart(float rawX, float rawY);
        void onDragMove(float rawX, float rawY);
        void onDragEnd();
        void onTap();
        void onLongPress();
    }

    public Host host;

    private float downRawX, downRawY;
    private boolean dragging;
    private boolean longFired;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable longPressTask = new Runnable() {
        @Override
        public void run() {
            if (dragging || host == null) return;
            longFired = true;
            host.onLongPress();
        }
    };

    public DraggableWebView(Context context) {
        super(context);
        setClickable(true);
        setLongClickable(false);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downRawX = event.getRawX();
                downRawY = event.getRawY();
                dragging = false;
                longFired = false;
                handler.postDelayed(longPressTask, 550);
                return true;
            case MotionEvent.ACTION_MOVE: {
                float dx = event.getRawX() - downRawX;
                float dy = event.getRawY() - downRawY;
                double slop = getResources().getDisplayMetrics().density * 6.0;
                if (!dragging && Math.hypot(dx, dy) > slop) {
                    dragging = true;
                    handler.removeCallbacks(longPressTask);
                    if (host != null) host.onDragStart(downRawX, downRawY);
                }
                if (dragging && host != null) host.onDragMove(event.getRawX(), event.getRawY());
                return true;
            }
            case MotionEvent.ACTION_UP:
                handler.removeCallbacks(longPressTask);
                if (!dragging && !longFired && host != null) host.onTap();
                if (dragging && host != null) host.onDragEnd();
                dragging = false;
                return true;
            case MotionEvent.ACTION_CANCEL:
                handler.removeCallbacks(longPressTask);
                if (dragging && host != null) host.onDragEnd();
                dragging = false;
                return true;
            default:
                return true;
        }
    }
}