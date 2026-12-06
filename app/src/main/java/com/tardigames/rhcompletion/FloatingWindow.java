package com.tardigames.rhcompletion;

import android.app.ActivityOptions;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;

import java.text.DateFormat;
import java.util.Calendar;

public class FloatingWindow extends Service {

    public static final String EXTRA_DISPLAY_ID = "display_id";
    private static final long ACCESSIBILITY_CONNECTION_TIMEOUT_MS = 5000;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Runnable accessibilityConnectionTimeout = () -> {
        Toast.makeText(this, R.string.a11y_connection_timeout, Toast.LENGTH_LONG).show();
        close();
    };
    private OverlayAccessibilityService accessibilityService;
    private WindowManager windowManager;
    private ViewGroup floatView;
    private int mDisplayId = Display.DEFAULT_DISPLAY;
    static public boolean isRunning = false;
    private static boolean waitingForAccessibility;

    static boolean isRunningOrWaiting() {
        return isRunning || waitingForAccessibility;
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (isRunning) return START_NOT_STICKY;
        cancelAccessibilityWait();
        if (Settings.canDrawOverlays(this)) {
            setupWindow(false);
        } else if (OverlayPermission.isAccessibilityEnabled(this)) {
            // No overlay permission available: use the accessibility overlay instead.
            // The service may still be connecting right after launch, so wait for it.
            waitingForAccessibility = true;
            mainHandler.postDelayed(accessibilityConnectionTimeout, ACCESSIBILITY_CONNECTION_TIMEOUT_MS);
            OverlayAccessibilityService.runWhenConnected(() -> {
                cancelAccessibilityWait();
                setupWindow(true);
            });
        } else {
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    private void cancelAccessibilityWait() {
        if (!waitingForAccessibility) return;
        waitingForAccessibility = false;
        mainHandler.removeCallbacks(accessibilityConnectionTimeout);
        OverlayAccessibilityService.cancelPending();
    }

    private void setupWindow(boolean useAccessibility) {
        if (floatView != null) return;
        // Resolve the target display from the saved preference
        DisplayManager displayManager = (DisplayManager) getSystemService(DISPLAY_SERVICE);
        Display display;
        if (Options.getPreferredScreen() == Options.SCREEN_SECONDARY) {
            display = displayManager.getDisplay(Options.getPreferredDisplayId());
            if (display == null || display.getDisplayId() == Display.DEFAULT_DISPLAY) {
                display = getSecondaryDisplay(displayManager);
            }
        } else {
            // SCREEN_PRIMARY
            display = displayManager.getDisplay(Display.DEFAULT_DISPLAY);
        }
        mDisplayId = display.getDisplayId();

        // Create a context tied to the correct display so WindowManager
        // and LayoutInflater both target that screen
        Context displayContext = createDisplayContext(display);
        if (useAccessibility) {
            // The accessibility window token is only attached to the service's own
            // WindowManager, which is bound to the default display.
            OverlayAccessibilityService a11y = OverlayAccessibilityService.getInstance();
            if (a11y == null) { stopSelf(); return; }
            accessibilityService = a11y;
            windowManager = (WindowManager) a11y.getSystemService(WINDOW_SERVICE);
            display = displayManager.getDisplay(Display.DEFAULT_DISPLAY);
            mDisplayId = Display.DEFAULT_DISPLAY;
            displayContext = a11y;
        } else {
            windowManager = (WindowManager) displayContext.getSystemService(WINDOW_SERVICE);
        }

        // Inflate Layout using the display context
        LayoutInflater inflater = LayoutInflater.from(displayContext);
        floatView = (ViewGroup) inflater.inflate(R.layout.floating_layout, null);

        // Set Nickname
        TextView tvNickname = (TextView) floatView.findViewById(R.id.textView_Nickname);
        tvNickname.setText(Options.getNickname());

        // Set current date in local format
        String currentDate = DateFormat.getDateInstance().format(Calendar.getInstance().getTime());
        TextView tvDate = (TextView) floatView.findViewById(R.id.textView_Date);
        tvDate.setText(currentDate);

        // Callback for Close button
        ImageButton closeButton = (ImageButton) floatView.findViewById(R.id.imageButton_Close);
        closeButton.setOnClickListener(v -> close());

        // Callback for Edit button — open settings on the same display as the overlay
        ImageButton editButton = (ImageButton) floatView.findViewById(R.id.imageButton_edit);
        editButton.setOnClickListener(v -> {
            Options.setAutostart(false);
            Intent intent = new Intent(this, MainActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ActivityOptions options = ActivityOptions.makeBasic().setLaunchDisplayId(mDisplayId);
            startActivity(intent, options.toBundle());
            close();
        });

        // Layout parameters
        int LAYOUT_TYPE;
        if (useAccessibility) {
            LAYOUT_TYPE = WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY;
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            LAYOUT_TYPE = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
        } else {
            LAYOUT_TYPE = WindowManager.LayoutParams.TYPE_PHONE;
        }

        // Compute floating window width using the target display's metrics
        DisplayMetrics metrics = new DisplayMetrics();
        display.getMetrics(metrics);
        final int floatingWindowWidth = (int) (metrics.widthPixels * Options.getWidth() / 100.0f);
        WindowManager.LayoutParams floatWindowLayoutParam = new WindowManager.LayoutParams(
                floatingWindowWidth,
                (int) (floatingWindowWidth * 0.3f),
                LAYOUT_TYPE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
        );
        floatWindowLayoutParam.gravity = Gravity.TOP | Gravity.START;
        floatWindowLayoutParam.x = 0;
        floatWindowLayoutParam.y = 0;

        // Add the view to the Window Manager
        try {
            windowManager.addView(floatView, floatWindowLayoutParam);
        } catch (WindowManager.BadTokenException e) {
            if (!useAccessibility) throw e;
            // Android can revoke the token before delivering the disconnect callback.
            close();
            return;
        }
        if (accessibilityService != null) {
            accessibilityService.setOnDisconnected(this::close);
        }
        isRunning = true;
        RHTile.refreshState();

        // Move the floating window on drag
        floatView.setOnTouchListener(new View.OnTouchListener() {
            final WindowManager.LayoutParams floatWindowLayoutUpdateParam = floatWindowLayoutParam;
            double x, y, px, py;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        x = floatWindowLayoutUpdateParam.x;
                        y = floatWindowLayoutUpdateParam.y;
                        px = event.getRawX();
                        py = event.getRawY();
                        break;
                    case MotionEvent.ACTION_MOVE:
                        floatWindowLayoutUpdateParam.x = (int) ((x + event.getRawX()) - px);
                        floatWindowLayoutUpdateParam.y = (int) ((y + event.getRawY()) - py);
                        windowManager.updateViewLayout(floatView, floatWindowLayoutUpdateParam);
                        break;
                }
                return false;
            }
        });
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        close();
    }

    public void close() {
        cancelAccessibilityWait();
        if (accessibilityService != null) {
            accessibilityService.setOnDisconnected(null);
            accessibilityService = null;
        }
        stopSelf();
        if (floatView != null && floatView.isAttachedToWindow()) {
            windowManager.removeView(floatView);
        }
        floatView = null;
        isRunning = false;
        RHTile.refreshState();
    }

    private Display getSecondaryDisplay(DisplayManager displayManager) {
        for (Display display : displayManager.getDisplays()) {
            if (display.getDisplayId() != Display.DEFAULT_DISPLAY) {
                return display;
            }
        }
        return displayManager.getDisplay(Display.DEFAULT_DISPLAY);
    }
}
