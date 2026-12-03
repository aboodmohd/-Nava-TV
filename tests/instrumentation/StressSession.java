package tv.nava.home.dev.test;

import android.app.Activity;
import android.app.Application;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Context;
import android.content.Intent;
import android.view.accessibility.AccessibilityManager;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Debug;
import android.os.Handler;
import android.os.SystemClock;
import android.view.View;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** Bounded in-process stress of catalog, theme, recreation and accessibility state. */
public final class StressSession extends Instrumentation {
    private static final String DEV = "tv.nava.home.dev";
    private static final String ACTIVITY = "tv.nava.home.MainActivity";
    private static final int DEFAULT_CYCLES = 20;
    private static final int MAX_CYCLES = 100;
    private static final int LARGE_CATALOG = 240;

    private final StringBuilder report = new StringBuilder();
    private int cycles = DEFAULT_CYCLES;

    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        Bundle args = arguments == null ? new Bundle() : arguments;
        try {
            cycles = Integer.parseInt(args.getString("cycles", String.valueOf(DEFAULT_CYCLES)));
        } catch (NumberFormatException ignored) {
            // Use the bounded default for an invalid argument.
        }
        if (cycles < 1 || cycles > MAX_CYCLES) cycles = DEFAULT_CYCLES;
        start();
    }

    @Override public void onStart() {
        int cycles = this.cycles;
        AtomicReference<Activity> current = new AtomicReference<>();
        Throwable failure = null;
        try {
            expect(DEV.equals(getTargetContext().getPackageName()), "StressSession must target Nava TV Dev");
            Intent launch = new Intent(Intent.ACTION_MAIN).setClassName(DEV, ACTIVITY)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            Activity activity = startActivitySync(launch);
            current.set(activity);
            awaitReady(activity);

            UiAutomation automation = getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
            expect(automation != null, "UiAutomation accessibility connection is unavailable");
            verifyCoalescing(activity, automation);
            report.append("PASS accessibility changes coalesce into one content event\n");

            Object originalHome = onMain(() -> field(current.get(), "home"));
            Object theme = onMain(() -> field(originalHome, "theme"));
            boolean originalDark = onMain(() -> (boolean) field(theme, "dark"));
            Object prefs = onMain(() -> field(originalHome, "prefs"));
            Method isDark = prefs.getClass().getDeclaredMethod("isDark");
            Method setDark = prefs.getClass().getDeclaredMethod("setDark", boolean.class);
            isDark.setAccessible(true);
            setDark.setAccessible(true);
            boolean storedDark = onMain(() -> (boolean) isDark.invoke(prefs));
            List<?> originalApps = onMain(() -> new ArrayList<>((List<?>) field(current.get(), "apps")));
            expect(originalApps.size() > 9, "Stress workload needs ten launchable apps");

            long heapStart = usedHeap();
            long nativeStart = Debug.getNativeHeapAllocatedSize();
            int minNodes = Integer.MAX_VALUE, maxNodes = 0;
            for (int cycle = 1; cycle <= cycles; cycle++) {
                Activity target = current.get();
                replaceCatalog(target, new ArrayList<>());
                waitForIdleSync();
                int emptyNodes = countLauncherNodes(automation);
                expect(emptyNodes > 0, "Empty catalog must still expose accessible navigation");

                List<?> large = largeCatalog(originalApps);
                replaceCatalog(target, large);
                waitForIdleSync();
                int largeNodes = countLauncherNodes(automation);
                expect(largeNodes > 0, "Large catalog must expose accessible controls");

                replaceCatalog(target, new ArrayList<>(originalApps));
                waitForIdleSync();
                int restoredNodes = countLauncherNodes(automation);
                minNodes = Math.min(minNodes, restoredNodes);
                maxNodes = Math.max(maxNodes, restoredNodes);
                expect(restoredNodes > 0, "Restored catalog must expose accessible controls");
                report.append(String.format("METRIC cycle=%d heap=%d KiB native=%d KiB nodes=%d%n",
                        cycle, usedHeap() / 1024, Debug.getNativeHeapAllocatedSize() / 1024, restoredNodes));

                // Two toggles preserve persistence and leave the original theme in place.
                toggleAppearance(target);
                toggleAppearance(target);
                expect(originalDark == onMain(() -> (boolean) field(theme, "dark")),
                        "Theme toggles must return to the original appearance");

                if (cycle % 5 == 0) {
                    current.set(recreate(target, current));
                    Thread.sleep(120);
                }
                if (cycle % 10 == 0) {
                    events("cycle-" + cycle);
                }
            }
            report.append("PASS catalog, theme and accessibility churn across ").append(cycles).append(" cycles\n");

            Activity settled = current.get();
            replaceCatalog(settled, new ArrayList<>(originalApps));
            boolean settledDark = onMain(() -> (boolean) field(field(field(settled, "home"), "theme"), "dark"));
            if (originalDark != settledDark) toggleAppearance(settled);
            Object settledPrefs = onMain(() -> field(field(settled, "home"), "prefs"));
            if (storedDark != onMain(() -> (boolean) isDark.invoke(settledPrefs))) {
                onMain(() -> { setDark.invoke(settledPrefs, storedDark); return null; });
            }
            waitForIdleSync();
            onMain(() -> {
                Object home = field(current.get(), "home");
                Handler handler = (Handler) field(home, "handler");
                expect(!handler.hasCallbacks((Runnable) field(home, "tick"))
                                || current.get().hasWindowFocus(),
                        "Clock callback must be owned by the visible Canvas");
                expect(((View) home).isAttachedToWindow(), "Settled Canvas must be attached");
                return null;
            });

            Runtime runtime = Runtime.getRuntime();
            System.gc();
            Thread.sleep(200);
            long heapEnd = usedHeap();
            long nativeEnd = Debug.getNativeHeapAllocatedSize();
            report.append("PASS settled activity, restored theme and live callbacks\n");
            report.append(String.format("METRIC heap start=%d KiB end=%d KiB; native start=%d KiB end=%d KiB%n",
                    heapStart / 1024, heapEnd / 1024, nativeStart / 1024, nativeEnd / 1024));
            report.append(String.format("METRIC accessible nodes restored min=%d max=%d%n", minNodes, maxNodes));
            runOnMainSync(settled::finish);
        } catch (Throwable error) {
            failure = error;
            report.append("FAIL ").append(android.util.Log.getStackTraceString(error));
        } finally {
            Activity target = current.get();
            if (target != null) runOnMainSync(target::finish);
        }
        Bundle result = new Bundle();
        result.putString("stream", report.toString());
        finish(failure == null ? Activity.RESULT_OK : Activity.RESULT_CANCELED, result);
    }

    private void events(String phase) {
        // Event-buffer capture is done on the host; the marker keeps evidence aligned.
        report.append("MARK ").append(phase).append('\n');
    }

    private void verifyCoalescing(Activity activity, UiAutomation automation) throws Exception {
        AtomicInteger changes = new AtomicInteger();
        automation.setOnAccessibilityEventListener(event -> {
            if (event.getEventType() == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
                    && DEV.equals(String.valueOf(event.getPackageName()))) {
                changes.incrementAndGet();
            }
        });
        waitForIdleSync();
        Thread.sleep(250);
        changes.set(0);
        AccessibilityManager manager = (AccessibilityManager) activity.getSystemService(Context.ACCESSIBILITY_SERVICE);
        report.append("METRIC accessibility manager enabled=").append(manager.isEnabled())
                .append(" touchExploration=").append(manager.isTouchExplorationEnabled()).append('\n');
        Object home = onMain(() -> field(activity, "home"));
        Method provider = home.getClass().getMethod("getAccessibilityNodeProvider");
        onMain(() -> { provider.invoke(home); return null; });
        Method changed = home.getClass().getDeclaredMethod("accessibilityChanged");
        changed.setAccessible(true);
        onMain(() -> {
            for (int i = 0; i < 24; i++) {
                try { changed.invoke(home); } catch (ReflectiveOperationException error) { throw new RuntimeException(error); }
            }
            return null;
        });
        waitForIdleSync();
        Thread.sleep(350);
        automation.setOnAccessibilityEventListener(null);
        expect(changes.get() == 1, "Rapid changes must coalesce to exactly one content event, got " + changes.get());
        report.append("METRIC coalesced content events from 24 changes: ").append(changes.get()).append('\n');
    }

    private void replaceCatalog(Activity activity, List<?> snapshot) throws Exception {
        Method replace = activity.getClass().getDeclaredMethod("replaceCatalog", List.class);
        replace.setAccessible(true);
        runOnMainSync(() -> {
            try { replace.invoke(activity, snapshot); } catch (ReflectiveOperationException error) { throw new RuntimeException(error); }
        });
    }

    private List<?> largeCatalog(List<?> original) throws Exception {
        Object first = original.get(0);
        Drawable icon = (Drawable) field(first, "icon");
        Class<?> type = Class.forName("tv.nava.home.AppRepository$App");
        java.lang.reflect.Constructor<?> constructor = type.getDeclaredConstructor(
                String.class, String.class, Drawable.class, Intent.class);
        constructor.setAccessible(true);
        List<Object> apps = new ArrayList<>();
        for (int i = 0; i < LARGE_CATALOG; i++) {
            Intent launch = new Intent(Intent.ACTION_VIEW, Uri.parse("https://example.invalid/app/" + i));
            apps.add(constructor.newInstance("Stress app " + i, "tv.nava.stress." + i, icon, launch));
        }
        return apps;
    }

    private void toggleAppearance(Activity activity) throws Exception {
        Object home = onMain(() -> field(activity, "home"));
        Method toggle = home.getClass().getDeclaredMethod("toggleAppearance");
        toggle.setAccessible(true);
        onMain(() -> {
            try { toggle.invoke(home); } catch (ReflectiveOperationException error) { throw new RuntimeException(error); }
            return null;
        });
    }

    private Activity recreate(Activity original, AtomicReference<Activity> current) throws Exception {
        AtomicReference<Activity> replacement = new AtomicReference<>();
        Application application = original.getApplication();
        Application.ActivityLifecycleCallbacks callbacks = new Application.ActivityLifecycleCallbacks() {
            @Override public void onActivityCreated(Activity candidate, Bundle state) {
                if (candidate != original && ACTIVITY.equals(candidate.getClass().getName())) {
                    current.set(candidate);
                    replacement.set(candidate);
                }
            }
            @Override public void onActivityStarted(Activity candidate) {}
            @Override public void onActivityResumed(Activity candidate) {}
            @Override public void onActivityPaused(Activity candidate) {}
            @Override public void onActivityStopped(Activity candidate) {}
            @Override public void onActivitySaveInstanceState(Activity candidate, Bundle state) {}
            @Override public void onActivityDestroyed(Activity candidate) {}
        };
        onMain(() -> { application.registerActivityLifecycleCallbacks(callbacks); original.recreate(); return null; });
        await(() -> replacement.get() != null && original.isDestroyed(), "Activity recreation");
        runOnMainSync(() -> application.unregisterActivityLifecycleCallbacks(callbacks));
        Object oldHome = onMain(() -> field(original, "home"));
        expect(onMain(() -> !((View) oldHome).isAttachedToWindow()), "Detached Canvas must not stay attached");
        awaitReady(replacement.get());
        report.append("PASS activity recreation ");
        return replacement.get();
    }

    private int countLauncherNodes(UiAutomation automation) {
        AccessibilityNodeInfo root = automation.getRootInActiveWindow();
        if (root == null) return 0;
        try {
            if (!DEV.equals(String.valueOf(root.getPackageName()))) return 0;
            return count(root);
        } finally {
            root.recycle();
        }
    }

    private static int count(AccessibilityNodeInfo node) {
        int total = 1;
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) {
                try { total += count(child); } finally { child.recycle(); }
            }
        }
        return total;
    }

    private void awaitReady(Activity target) throws Exception {
        await(() -> Boolean.TRUE.equals(field(target, "catalogReady"))
                && !((List<?>) field(target, "apps")).isEmpty(), "Application catalog");
        await(target::hasWindowFocus, "Window focus");
    }

    private static long usedHeap() {
        Runtime runtime = Runtime.getRuntime();
        return runtime.totalMemory() - runtime.freeMemory();
    }

    private static void expect(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static Object field(Object owner, String name) throws Exception {
        Field declared = declaredField(owner, name);
        return declared.get(owner);
    }

    private static Field declaredField(Object owner, String name) throws Exception {
        Class<?> type = owner.getClass();
        while (type != null) {
            try {
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                return field;
            } catch (NoSuchFieldException missing) {
                type = type.getSuperclass();
            }
        }
        throw new NoSuchFieldException(name);
    }

    private <T> T onMain(java.util.concurrent.Callable<T> call) throws Exception {
        AtomicReference<T> result = new AtomicReference<>();
        AtomicReference<Throwable> error = new AtomicReference<>();
        runOnMainSync(() -> {
            try { result.set(call.call()); } catch (Throwable failure) { error.set(failure); }
        });
        if (error.get() != null) throw new Exception(error.get());
        return result.get();
    }

    private static void await(java.util.concurrent.Callable<Boolean> condition, String description) throws Exception {
        long deadline = SystemClock.uptimeMillis() + 15_000;
        do {
            if (Boolean.TRUE.equals(condition.call())) return;
            SystemClock.sleep(50);
        } while (SystemClock.uptimeMillis() < deadline);
        throw new AssertionError(description + " timed out");
    }
}
