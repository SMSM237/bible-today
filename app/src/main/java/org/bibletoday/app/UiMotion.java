package org.bibletoday.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.view.View;
import android.view.animation.PathInterpolator;
import android.widget.Button;

/** Short, touch-initiated transitions shared across the app. */
final class UiMotion {
    private static final PathInterpolator EASE_OUT = new PathInterpolator(0.23f, 1f, 0.32f, 1f);
    private static final PathInterpolator TRACK = new PathInterpolator(0.22f, 0.78f, 0.27f, 1f);

    private UiMotion() {}

    static boolean enabled(View view) {
        return view.isInTouchMode() && ValueAnimator.areAnimatorsEnabled();
    }

    static void enter(View view, float x, float y, float initialAlpha, long duration) {
        if (!enabled(view)) return;
        view.setTranslationX(x);
        view.setTranslationY(y);
        view.setAlpha(initialAlpha);
        view.animate().translationX(0).translationY(0).alpha(1)
                .setInterpolator(EASE_OUT).setDuration(duration).start();
    }

    static void moveSelection(View marker, float distance) {
        if (!enabled(marker)) return;
        marker.setTranslationX(distance);
        marker.animate().translationX(0).setInterpolator(TRACK).setDuration(230).start();
    }

    static void check(View mark, boolean visible) {
        mark.animate().cancel();
        float alpha = visible ? 1f : 0f;
        float scale = visible ? 1f : 0.8f;
        if (!enabled(mark)) {
            mark.setAlpha(alpha);
            mark.setScaleX(scale);
            mark.setScaleY(scale);
            return;
        }
        mark.animate().alpha(alpha).scaleX(scale).scaleY(scale)
                .setDuration(visible ? 145 : 90).setInterpolator(EASE_OUT).start();
    }

    static final class PressButton extends Button {
        PressButton(Context context) { super(context); }

        @Override public void setPressed(boolean pressed) {
            if (isPressed() == pressed) return;
            super.setPressed(pressed);
            if (!enabled(this)) {
                animate().cancel();
                setScaleX(1f);
                setScaleY(1f);
                return;
            }
            float scale = pressed ? 0.96f : 1f;
            animate().scaleX(scale).scaleY(scale).setInterpolator(EASE_OUT)
                    .setDuration(pressed ? 135 : 95).start();
        }
    }
}
