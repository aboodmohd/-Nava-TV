package tv.nava.home;

import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.MotionEvent;
import android.view.ViewParent;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction;
import android.view.accessibility.AccessibilityNodeProvider;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Projects the Canvas workspace into Android accessibility's virtual view tree. */
final class CanvasAccessibility extends AccessibilityNodeProvider {
    static final class Target {
        final String key;
        final String label;
        final String role;
        final Rect bounds;
        final boolean selected;
        final boolean inputFocused;
        final Runnable focus;
        final Runnable click;
        private boolean hasRange;
        private float min;
        private float max;
        private float current;
        private Consumer<Float> setProgress;
        private Runnable backward;
        private Runnable forward;

        Target(String key, String label, String role, Rect bounds, boolean selected,
               boolean inputFocused, Runnable focus, Runnable click) {
            this.key = key;
            this.label = label;
            this.role = role;
            this.bounds = new Rect(bounds);
            this.selected = selected;
            this.inputFocused = inputFocused;
            this.focus = focus;
            this.click = click;
        }

        Target range(float min, float max, float current, Consumer<Float> setProgress) {
            hasRange = true;
            this.min = min;
            this.max = max;
            this.current = current;
            this.setProgress = setProgress;
            return this;
        }

        Target scroll(Runnable backward, Runnable forward) {
            this.backward = backward;
            this.forward = forward;
            return this;
        }
    }

    private static final int NO_FOCUS = Integer.MIN_VALUE;

    private final View host;
    private final Supplier<List<Target>> targets;
    private final AccessibilityManager manager;
    private final Map<String, Integer> ids = new HashMap<>();
    private int nextId = 1;
    private int accessibilityFocus = NO_FOCUS;
    private int lastInputFocus = NO_FOCUS;
    private int hovered = NO_FOCUS;
    private boolean changePending;

    CanvasAccessibility(View host, Supplier<List<Target>> targets) {
        this.host = host;
        this.targets = targets;
        manager = host.getContext().getSystemService(AccessibilityManager.class);
    }

    @Override public AccessibilityNodeInfo createAccessibilityNodeInfo(int virtualId) {
        List<Target> visible = targets.get();
        if (virtualId == HOST_VIEW_ID) {
            AccessibilityNodeInfo root = AccessibilityNodeInfo.obtain(host);
            host.onInitializeAccessibilityNodeInfo(root);
            for (Target target : visible) root.addChild(host, id(target));
            return root;
        }
        Target target = findTarget(visible, virtualId);
        if (target == null) return null;
        AccessibilityNodeInfo result = node(target);
        int index = visible.indexOf(target);
        if (index > 0) result.setTraversalAfter(host, id(visible.get(index-1)));
        return result;
    }

    @Override public AccessibilityNodeInfo findFocus(int focusType) {
        List<Target> visible = targets.get();
        if (focusType == AccessibilityNodeInfo.FOCUS_ACCESSIBILITY) {
            Target target = findTarget(visible, accessibilityFocus);
            return target == null ? null : node(target);
        }
        if (focusType == AccessibilityNodeInfo.FOCUS_INPUT && host.hasFocus()) {
            for (Target target : visible) if (target.inputFocused) return node(target);
        }
        return null;
    }

    @Override public List<AccessibilityNodeInfo> findAccessibilityNodeInfosByText(String text, int virtualId) {
        if (text == null || text.isEmpty()) return Collections.emptyList();
        String query = text.toLowerCase(Locale.ROOT);
        List<AccessibilityNodeInfo> matches = new ArrayList<>();
        for (Target target : targets.get()) {
            if ((virtualId == HOST_VIEW_ID || virtualId == id(target))
                    && target.label.toLowerCase(Locale.ROOT).contains(query)) {
                matches.add(node(target));
            }
        }
        return matches;
    }

    @Override public boolean performAction(int virtualId, int action, Bundle arguments) {
        if (virtualId == HOST_VIEW_ID) return host.performAccessibilityAction(action, arguments);
        Target target = findTarget(targets.get(), virtualId);
        if (target == null || !host.isEnabled()) return false;

        switch (action) {
            case AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS:
                return setAccessibilityFocus(virtualId, target);
            case AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS:
                if (accessibilityFocus != virtualId) return false;
                accessibilityFocus = NO_FOCUS;
                send(AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED, virtualId, target);
                return true;
            case AccessibilityNodeInfo.ACTION_FOCUS:
                if (target.focus == null || (target.inputFocused && host.hasFocus())) return false;
                if (!host.hasFocus() && !host.requestFocus()) return false;
                target.focus.run();
                changed();
                return true;
            case AccessibilityNodeInfo.ACTION_CLEAR_FOCUS:
                if (!target.inputFocused || !host.hasFocus()) return false;
                host.clearFocus();
                changed();
                return !host.hasFocus();
            case AccessibilityNodeInfo.ACTION_CLICK:
                if (target.click == null) return false;
                target.click.run();
                send(AccessibilityEvent.TYPE_VIEW_CLICKED, virtualId, target);
                changed();
                return true;
            case AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD:
                return runScroll(target.backward, virtualId, target);
            case AccessibilityNodeInfo.ACTION_SCROLL_FORWARD:
                return runScroll(target.forward, virtualId, target);
            default:
                if (action != AccessibilityAction.ACTION_SET_PROGRESS.getId() || target.setProgress == null
                        || arguments == null
                        || !arguments.containsKey(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE)) return false;
                float value = arguments.getFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, Float.NaN);
                if (Float.isNaN(value) || Float.isInfinite(value)) return false;
                target.setProgress.accept(Math.max(target.min, Math.min(value, target.max)));
                changed();
                return true;
        }
    }

    boolean hover(MotionEvent event) {
        if (!isEnabled() || !manager.isTouchExplorationEnabled()) return false;
        int action = event.getActionMasked();
        if (action != MotionEvent.ACTION_HOVER_ENTER && action != MotionEvent.ACTION_HOVER_MOVE
                && action != MotionEvent.ACTION_HOVER_EXIT) return false;
        List<Target> visible = targets.get();
        Target hit = null;
        if (action != MotionEvent.ACTION_HOVER_EXIT) {
            for (Target target : visible) {
                if (target.bounds.contains((int)event.getX(),(int)event.getY())) {
                    hit=target;
                    break;
                }
            }
        }
        int next = hit == null ? NO_FOCUS : id(hit);
        int previous = hovered;
        if (previous != next) {
            hovered = next;
            if (next != NO_FOCUS) send(AccessibilityEvent.TYPE_VIEW_HOVER_ENTER,next,hit);
            if (previous != NO_FOCUS)
                send(AccessibilityEvent.TYPE_VIEW_HOVER_EXIT,previous,findTarget(visible,previous));
        }
        return next != NO_FOCUS || previous != NO_FOCUS;
    }

    /** Coalesces state changes made in the same frame. Disabled services incur no target work. */
    void changed() {
        if (!isEnabled() || changePending || !host.isAttachedToWindow()) return;
        changePending = true;
        host.postOnAnimation(() -> {
            changePending = false;
            if (!isEnabled() || !host.isAttachedToWindow()) return;
            List<Target> visible = targets.get();
            if (accessibilityFocus != NO_FOCUS && findTarget(visible, accessibilityFocus) == null) {
                int previous = accessibilityFocus;
                accessibilityFocus = NO_FOCUS;
                send(AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED, previous, null);
            }
            Target focused = null;
            if (host.hasFocus()) {
                for (Target target : visible) {
                    if (target.inputFocused) {
                        focused = target;
                        break;
                    }
                }
            }
            int current = focused == null ? NO_FOCUS : id(focused);
            if (current != lastInputFocus) {
                lastInputFocus = current;
                if (focused != null) send(AccessibilityEvent.TYPE_VIEW_FOCUSED, current, focused);
            }
            send(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED, HOST_VIEW_ID, null);
        });
    }

    private int id(Target target) {
        return ids.computeIfAbsent(target.key, key -> nextId++);
    }

    private Target findTarget(List<Target> visible, int virtualId) {
        if (virtualId == NO_FOCUS) return null;
        for (Target target : visible) if (id(target) == virtualId) return target;
        return null;
    }

    private AccessibilityNodeInfo node(Target target) {
        int id = id(target);
        AccessibilityNodeInfo info = AccessibilityNodeInfo.obtain();
        info.setSource(host, id);
        info.setParent(host);
        info.setPackageName(host.getContext().getPackageName());
        info.setClassName(target.role);
        info.setText(target.label);
        info.setEnabled(host.isEnabled());
        info.setSelected(target.selected);
        if (Build.VERSION.SDK_INT >= 28) info.setScreenReaderFocusable(true);
        info.setFocusable(target.focus != null);
        boolean inputFocused = target.inputFocused && host.hasFocus();
        info.setFocused(inputFocused);
        if (target.focus != null) {
            info.addAction(inputFocused ? AccessibilityAction.ACTION_CLEAR_FOCUS : AccessibilityAction.ACTION_FOCUS);
        }
        boolean focused = accessibilityFocus == id;
        info.setAccessibilityFocused(focused);
        info.addAction(focused ? AccessibilityAction.ACTION_CLEAR_ACCESSIBILITY_FOCUS
                : AccessibilityAction.ACTION_ACCESSIBILITY_FOCUS);
        info.setClickable(target.click != null);
        if (target.click != null) info.addAction(AccessibilityAction.ACTION_CLICK);
        info.setScrollable(target.backward != null || target.forward != null);
        if (target.backward != null) info.addAction(AccessibilityAction.ACTION_SCROLL_BACKWARD);
        if (target.forward != null) info.addAction(AccessibilityAction.ACTION_SCROLL_FORWARD);
        if (target.hasRange) {
            info.setRangeInfo(AccessibilityNodeInfo.RangeInfo.obtain(AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_FLOAT,
                    target.min, target.max, target.current));
            if (target.setProgress != null) info.addAction(AccessibilityAction.ACTION_SET_PROGRESS);
        }

        info.setBoundsInParent(target.bounds);
        Rect screenBounds = new Rect(target.bounds);
        Rect localVisible = new Rect();
        boolean visible = host.isShown() && host.getWindowVisibility() == View.VISIBLE
                && host.getLocalVisibleRect(localVisible) && screenBounds.intersect(localVisible);
        int[] offset = new int[2];
        host.getLocationOnScreen(offset);
        screenBounds.offset(offset[0], offset[1]);
        info.setBoundsInScreen(screenBounds);
        info.setVisibleToUser(visible);
        return info;
    }

    private boolean setAccessibilityFocus(int virtualId, Target target) {
        if (!isEnabled() || accessibilityFocus == virtualId) return false;
        int previous = accessibilityFocus;
        accessibilityFocus = virtualId;
        if (previous != NO_FOCUS) {
            send(AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED, previous, findTarget(targets.get(), previous));
        }
        send(AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED, virtualId, target);
        return true;
    }

    private boolean runScroll(Runnable scroll, int virtualId, Target target) {
        if (scroll == null) return false;
        scroll.run();
        send(AccessibilityEvent.TYPE_VIEW_SCROLLED, virtualId, target);
        changed();
        return true;
    }

    private boolean isEnabled() {
        return manager != null && manager.isEnabled();
    }

    private void send(int type, int virtualId, Target target) {
        ViewParent parent = host.getParent();
        if (!isEnabled() || parent == null) return;
        AccessibilityEvent event = AccessibilityEvent.obtain(type);
        event.setPackageName(host.getContext().getPackageName());
        event.setClassName(target == null ? host.getAccessibilityClassName() : target.role);
        event.setEnabled(host.isEnabled());
        if (target != null) event.getText().add(target.label);
        if (virtualId == HOST_VIEW_ID) event.setSource(host);
        else event.setSource(host, virtualId);
        if (type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            event.setContentChangeTypes(AccessibilityEvent.CONTENT_CHANGE_TYPE_SUBTREE);
        }
        parent.requestSendAccessibilityEvent(host, event);
    }
}
