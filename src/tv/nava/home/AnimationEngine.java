package tv.nava.home;

import android.animation.ValueAnimator;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.View;
import android.view.animation.PathInterpolator;
import java.util.function.BooleanSupplier;

/** Reusable focus interpolation and Home scroll motion. */
final class AnimationEngine {
    private final View view;

    AnimationEngine(View view) { this.view = view; }

    void clear() {
        if (appScrollAnimator != null) appScrollAnimator.cancel();
        appScroll = appScrollTarget;
        focusGroup = -1;
    }

    BooleanSupplier animationsEnabled = ValueAnimator::areAnimatorsEnabled;
    float appScroll;
    float appScrollTarget;
    private ValueAnimator appScrollAnimator;
    private final PathInterpolator focusEasing = new PathInterpolator(.23f, 1f, .32f, 1f);
    private final RectF focusFrom = new RectF();
    private final RectF focusTarget = new RectF();
    private final RectF focusBounds = new RectF();
    int focusGroup = -1;
    private long focusStarted;
    RectF movingFocus(int group, float x, float y, float w, float h) {
        long now = SystemClock.uptimeMillis();
        float fraction = Math.min(1f, (now - focusStarted) / (float) DesignTokens.FOCUS_MS);
        float eased = focusEasing.getInterpolation(fraction);
        if (fraction == 1f) focusBounds.set(focusTarget);
        else focusBounds.set(
                focusFrom.left + (focusTarget.left - focusFrom.left) * eased,
                focusFrom.top + (focusTarget.top - focusFrom.top) * eased,
                focusFrom.right + (focusTarget.right - focusFrom.right) * eased,
                focusFrom.bottom + (focusTarget.bottom - focusFrom.bottom) * eased);
        if (group != focusGroup || !animationsEnabled.getAsBoolean()) {
            focusGroup = group;
            focusBounds.set(x, y, x+w, y+h);
            focusFrom.set(focusBounds);
            focusTarget.set(focusBounds);
        } else if (focusTarget.left != x || focusTarget.top != y
                || focusTarget.right != x+w || focusTarget.bottom != y+h) {
            focusFrom.set(focusBounds);
            focusTarget.set(x, y, x+w, y+h);
            focusStarted = now;
        }
        if (!focusBounds.equals(focusTarget)) view.postInvalidateOnAnimation();
        return focusBounds;
    }

    float progress(long started, int duration) {
        if (!animationsEnabled.getAsBoolean()) return 1;
        float elapsed = Math.min(1f, (SystemClock.uptimeMillis() - started) / (float) duration);
        if (elapsed < 1 && view.isShown()) view.postInvalidateOnAnimation();
        return focusEasing.getInterpolation(elapsed);
    }

    void updateAppScroll(int selected, boolean animate) {
        float target = Math.max(0, selected - 7) * DesignTokens.APP_PITCH;
        if (animate && target == appScrollTarget) return;
        appScrollTarget = target;
        if (appScrollAnimator != null) appScrollAnimator.cancel();
        if (!animate || !animationsEnabled.getAsBoolean() || target == appScroll) {
            appScroll = target;
            view.invalidate();
            return;
        }
        appScrollAnimator = ValueAnimator.ofFloat(appScroll, target);
        appScrollAnimator.setDuration(DesignTokens.FOCUS_MS);
        appScrollAnimator.setInterpolator(focusEasing);
        appScrollAnimator.addUpdateListener(animation -> {
            appScroll = (float) animation.getAnimatedValue();
            view.invalidate();
        });
        appScrollAnimator.start();
    }

}
