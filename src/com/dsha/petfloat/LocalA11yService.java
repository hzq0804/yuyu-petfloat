package com.dsha.petfloat;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Intent;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

/**
 * 内置版无障碍：给「大众版」单包用的。
 *
 * 大众版不装第二个包，读屏、点击、打字都由这个服务完成；代价是鱼鱼每次升级都会被系统
 * 重置一次开关，界面上会主动提示用户回来点一下。
 */
public class LocalA11yService extends AccessibilityService {

    static volatile LocalA11yService instance;
    static PetOverlayController controller;

    static boolean ready() {
        return instance != null;
    }

    /** 系统托管着这个服务时，由它来托住桌宠窗口，划掉后台也不掉 */
    static boolean ownsOverlay() {
        return instance != null;
    }

    static void showIfOwned() {
        LocalA11yService sv = instance;
        if (sv == null) return;
        sv.showPet();
    }

    static void hideIfOwned() {
        LocalA11yService sv = instance;
        if (sv == null) return;
        sv.hidePet();
    }

    static void applyEco() {
        LocalA11yService sv = instance;
        if (sv == null) return;
        sv.hidePet();
        sv.showPet();
    }

    private android.content.SharedPreferences prefs() {
        return getSharedPreferences(PetOverlayService.PREFS, android.content.Context.MODE_PRIVATE);
    }

    void showPet() {
        if (controller == null) controller = new PetOverlayController(this, 2032);
        controller.show(prefs().getBoolean(PetOverlayService.KEY_ECO, false));
    }

    void hidePet() {
        if (controller != null) controller.hide();
    }

    @Override
    public void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        if (prefs().getBoolean(PetOverlayService.KEY_WANTED, false)) showPet();
    }

    @Override
    public boolean onUnbind(Intent intent) {
        hidePet();
        controller = null;
        instance = null;
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        hidePet();
        controller = null;
        instance = null;
        super.onDestroy();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // 只做取词和点击，不处理事件流。
    }

    @Override
    public void onInterrupt() {
    }

    static String readScreen() {
        LocalA11yService sv = instance;
        if (sv == null) return null;
        AccessibilityNodeInfo root = sv.getRootInActiveWindow();
        if (root == null) return "";
        StringBuilder sb = new StringBuilder();
        int[] count = new int[]{0};
        walk(root, sb, count, 0);
        String out = sb.toString();
        if (out.length() > 4000) out = out.substring(0, 4000) + "…（后面还有，先看这些）";
        return out;
    }

    private static void walk(AccessibilityNodeInfo n, StringBuilder sb, int[] count, int depth) {
        if (n == null || count[0] > 160 || depth > 24) return;
        CharSequence t = n.getText();
        CharSequence d = n.getContentDescription();
        String label = (t != null && t.length() > 0) ? t.toString()
                : (d != null && d.length() > 0) ? d.toString() : "";
        if (label.length() > 0) {
            label = label.replace("\n", " ").trim();
            if (label.length() > 40) label = label.substring(0, 40) + "…";
            count[0]++;
            sb.append(n.isClickable() ? "· [可点] " : "· ");
            sb.append(label);
            if (n.isEditable()) sb.append("（可输入）");
            sb.append("\n");
        }
        for (int i = 0; i < n.getChildCount(); i++) {
            walk(n.getChild(i), sb, count, depth + 1);
        }
    }

    static boolean tapText(String target) {
        LocalA11yService sv = instance;
        if (sv == null || target == null || target.length() == 0) return false;
        AccessibilityNodeInfo root = sv.getRootInActiveWindow();
        if (root == null) return false;
        AccessibilityNodeInfo hit = find(root, target, 0);
        if (hit == null) return false;
        AccessibilityNodeInfo clickable = hit;
        for (int i = 0; i < 6 && clickable != null && !clickable.isClickable(); i++) {
            clickable = clickable.getParent();
        }
        if (clickable != null && clickable.isClickable()) {
            return clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        }
        Rect r = new Rect();
        hit.getBoundsInScreen(r);
        if (r.width() <= 0 || r.height() <= 0) return false;
        return tapXY(sv, r.centerX(), r.centerY());
    }

    private static AccessibilityNodeInfo find(AccessibilityNodeInfo n, String target, int depth) {
        if (n == null || depth > 26) return null;
        CharSequence t = n.getText();
        CharSequence d = n.getContentDescription();
        String label = (t != null ? t.toString() : "") + " " + (d != null ? d.toString() : "");
        if (label.toLowerCase().contains(target.toLowerCase())) return n;
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo hit = find(n.getChild(i), target, depth + 1);
            if (hit != null) return hit;
        }
        return null;
    }

    static boolean tapXY(int x, int y) {
        LocalA11yService sv = instance;
        if (sv == null) return false;
        return tapXY(sv, x, y);
    }

    private static boolean tapXY(LocalA11yService sv, int x, int y) {
        if (Build.VERSION.SDK_INT < 24) return false;
        GestureDescription.Builder b = new GestureDescription.Builder();
        Path p = new Path();
        p.moveTo(x, y);
        b.addStroke(new GestureDescription.StrokeDescription(p, 0, 80));
        return sv.dispatchGesture(b.build(), null, null);
    }

    static boolean typeText(String text) {
        LocalA11yService sv = instance;
        if (sv == null || text == null) return false;
        AccessibilityNodeInfo root = sv.getRootInActiveWindow();
        if (root == null) return false;
        AccessibilityNodeInfo focus = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (focus == null) return false;
        Bundle args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
        return focus.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
    }
}
