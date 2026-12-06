package com.tardigames.rhcompletion;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.view.accessibility.AccessibilityEvent;

/**
 * Fallback for devices where the "Display over other apps" settings page is removed
 * (for example low-RAM / Go firmware such as the KONKR Pocket Block).
 *
 * This service does NOT read the screen. It only exists so that FloatingWindow can add its
 * note using TYPE_ACCESSIBILITY_OVERLAY, which does not need the SYSTEM_ALERT_WINDOW grant.
 */
public class OverlayAccessibilityService extends AccessibilityService {

    private static OverlayAccessibilityService instance;
    private static Runnable onConnectedCallback;
    private Runnable onDisconnected;

    public static OverlayAccessibilityService getInstance() {
        return instance;
    }

    /** Run once when the service connects (or immediately if it already is). */
    public static void runWhenConnected(Runnable r) {
        if (instance != null) {
            r.run();
        } else {
            onConnectedCallback = r;
        }
    }

    public static void cancelPending() {
        onConnectedCallback = null;
    }

    void setOnDisconnected(Runnable callback) {
        onDisconnected = callback;
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        Runnable r = onConnectedCallback;
        onConnectedCallback = null;
        if (r != null) r.run();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // Intentionally empty: no events are requested or read.
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    public boolean onUnbind(Intent intent) {
        disconnect();
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        disconnect();
        super.onDestroy();
    }

    private void disconnect() {
        if (instance == this) instance = null;
        Runnable callback = onDisconnected;
        onDisconnected = null;
        if (callback != null) callback.run();
    }
}
