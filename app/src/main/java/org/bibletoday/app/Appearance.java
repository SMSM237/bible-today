package org.bibletoday.app;

import android.app.Activity;
import android.app.UiModeManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.os.Build;

enum Appearance {
    SYSTEM("시스템 설정 따르기", UiModeManager.MODE_NIGHT_AUTO, Configuration.UI_MODE_NIGHT_UNDEFINED),
    LIGHT("라이트", UiModeManager.MODE_NIGHT_NO, Configuration.UI_MODE_NIGHT_NO),
    DARK("다크", UiModeManager.MODE_NIGHT_YES, Configuration.UI_MODE_NIGHT_YES);

    private static final String MODE_KEY = "night_mode";
    final String label;
    private final int applicationMode;
    private final int configNight;

    Appearance(String label, int applicationMode, int configNight) {
        this.label = label;
        this.applicationMode = applicationMode;
        this.configNight = configNight;
    }

    static Appearance current(Context context) {
        String saved = preferences(context).getString(MODE_KEY, SYSTEM.name());
        for (Appearance option : values()) {
            if (option.name().equals(saved)) return option;
        }
        return SYSTEM;
    }

    void applyBeforeAndroid12(Activity activity) {
        if (Build.VERSION.SDK_INT >= 31 || this == SYSTEM) return;
        // A night-mode-only override leaves the size, language and font scale to Android.
        Configuration override = new Configuration();
        override.uiMode = configNight;
        activity.applyOverrideConfiguration(override);
    }

    void select(Activity activity) {
        preferences(activity).edit().putString(MODE_KEY, name()).apply();
        if (Build.VERSION.SDK_INT >= 31) {
            activity.getSystemService(UiModeManager.class).setApplicationNightMode(applicationMode);
        } else {
            activity.recreate();
        }
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("appearance", Context.MODE_PRIVATE);
    }
}
