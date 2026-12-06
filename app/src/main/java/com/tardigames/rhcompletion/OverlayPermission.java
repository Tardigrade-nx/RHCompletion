package com.tardigames.rhcompletion;

import android.content.ComponentName;
import android.content.Context;
import android.provider.Settings;
import android.text.TextUtils;

final class OverlayPermission {
    private OverlayPermission() {}

    /** True if the overlay accessibility service is switched on in system settings. */
    static boolean isAccessibilityEnabled(Context context) {
        String enabled = Settings.Secure.getString(
                context.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (TextUtils.isEmpty(enabled)) return false;
        ComponentName me = new ComponentName(context, OverlayAccessibilityService.class);
        for (String entry : enabled.split(":")) {
            ComponentName cn = ComponentName.unflattenFromString(entry);
            if (me.equals(cn)) return true;
        }
        return false;
    }

    /** Either the normal overlay permission or the accessibility fallback is usable. */
    static boolean canShowOverlay(Context context) {
        return Settings.canDrawOverlays(context) || isAccessibilityEnabled(context);
    }
}
