package tv.nava.home.dev.test;

import android.app.Activity;
import android.app.Application;
import android.app.UiAutomation;
import android.app.Instrumentation;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.ContextWrapper;
import android.content.Intent;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

public final class DeviceRegression extends Instrumentation {
    private static final String DEV = "tv.nava.home.dev";
    private static final String ACTIVITY = "tv.nava.home.MainActivity";
    private final StringBuilder report = new StringBuilder();

    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        start();
    }

    @Override public void onStart() {
        AtomicReference<Activity> activity = new AtomicReference<>();
        Throwable failure = null;
        try {
            expect(DEV.equals(getTargetContext().getPackageName()), "Instrumentation must target Nava TV Dev");
            Intent launch = new Intent(Intent.ACTION_MAIN).setClassName(DEV, ACTIVITY)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            Activity initial = startActivitySync(launch);
            activity.set(initial);
            awaitReady(initial);

            verifyUnavailableActivity(initial);
            report.append("PASS unavailable activity keeps Nava TV Dev in focus\n");
            verifyAccessibility(initial);
            report.append("PASS accessibility tree, D-pad focus and virtual control actions\n");
            Activity target = verifyRecreation(initial, activity);
            report.append("PASS activity recreation restores selection and clears detached callbacks\n");
            verifyReducedMotion(target);
            report.append("PASS reduced motion snaps transitions and app scrolling\n");
            verifyEmptyCatalog(target);
            report.append("PASS empty catalog tolerates rapid Home input, Store navigation and Search\n");
        } catch (Throwable error) {
            failure = error;
        } finally {
            Activity target = activity.get();
            if (target != null) runOnMainSync(target::finish);
        }
        Bundle results = new Bundle();
        if (failure != null) report.append("FAIL ").append(android.util.Log.getStackTraceString(failure));
        results.putString("stream", "\n" + report);
        finish(failure == null ? Activity.RESULT_OK : Activity.RESULT_CANCELED, results);
    }

    private void awaitReady(Activity target) throws Exception {
        await(() -> Boolean.TRUE.equals(field(target, "catalogReady"))
                && !((List<?>) field(target, "apps")).isEmpty(), "Application catalog");
        await(target::hasWindowFocus, "Window focus");
    }

    private void verifyAccessibility(Activity target) throws Exception {
        expect(onMain(() -> ((View) field(target, "home")).getAccessibilityNodeProvider() != null),
                "The Canvas host must expose its virtual node provider");
        UiAutomation automation = getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
        expect(automation != null, "UiAutomation accessibility connection is unavailable");

        String originalApp = onMain(() -> selectedAppValue(target, "label"));
        AccessibilityNodeInfo first = awaitNode(automation, named(originalApp).and(AccessibilityNodeInfo::isFocused),
                "D-pad focused app on Home");
        Rect bounds = new Rect();
        first.getBoundsInScreen(bounds);
        expect(!bounds.isEmpty() && first.isVisibleToUser() && first.isClickable(),
                "Focused Home app must expose visible, actionable screen bounds");
        try {
            onMain(() -> {
                Method replace = target.getClass().getDeclaredMethod("replaceCatalog", List.class);
                replace.setAccessible(true);
                replace.invoke(target, new ArrayList<>((List<?>) field(target, "apps")));
                return null;
            });
            waitForIdleSync();
            AccessibilityNodeInfo refreshed = awaitNode(automation,
                    named(originalApp).and(AccessibilityNodeInfo::isFocused), "Home app after catalog refresh");
            try {
                expect(first.equals(refreshed), "A benign catalog refresh must preserve the virtual node identity");
            } finally {
                refreshed.recycle();
            }
        } finally {
            first.recycle();
        }
        report.append("PASS virtual Home node identity survives a catalog refresh\n");

        keys(KeyEvent.KEYCODE_DPAD_RIGHT);
        String nextApp = onMain(() -> selectedAppValue(target, "label"));
        expect(!originalApp.equals(nextApp), "The app row must move Right to a different app");
        awaitNode(automation, named(nextApp).and(AccessibilityNodeInfo::isFocused),
                "D-pad movement updates virtual input focus").recycle();

        AccessibilityNodeInfo previousApp = awaitNode(automation,
                named(originalApp).and(AccessibilityNodeInfo::isClickable), "Previous app remains visible");
        try {
            if (previousApp.isAccessibilityFocused()) {
                expect(previousApp.performAction(AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS),
                        "Unable to clear pre-existing accessibility focus");
            }
            expect(previousApp.performAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS),
                    "Unable to accessibility-focus the previous app");
        } finally {
            previousApp.recycle();
        }
        awaitNode(automation, named(originalApp).and(AccessibilityNodeInfo::isAccessibilityFocused),
                "Accessibility focus on previous app").recycle();
        expect(onMain(() -> nextApp.equals(selectedAppValue(target, "label"))),
                "Accessibility focus must not move remote input selection");

        perform(automation, named(originalApp).and(AccessibilityNodeInfo::isFocusable),
                AccessibilityNodeInfo.ACTION_FOCUS, "input-focus the previous app");
        await(() -> originalApp.equals(selectedAppValue(target, "label")), "Virtual ACTION_FOCUS moves D-pad selection");
        awaitNode(automation, named(originalApp).and(AccessibilityNodeInfo::isFocused),
                "Virtual ACTION_FOCUS updates input focus").recycle();

        verifyStore(target, automation);
        report.append("PASS Store grid boundaries and virtual/remote app launch dispatch\n");
        perform(automation, named("Search"), AccessibilityNodeInfo.ACTION_CLICK, "open Search");
        awaitNode(automation, hasLabelPrefix("Search query"), "Search query node").recycle();
        expectMissing(automation, named("Open " + originalApp), "Search exposes a covered Home action");
        perform(automation, named("q"), AccessibilityNodeInfo.ACTION_CLICK, "type q from virtual keyboard");
        await(() -> "q".equals(field(field(field(target, "home"), "search"), "query")), "Virtual keyboard updates query");
        perform(automation, named("Delete"), AccessibilityNodeInfo.ACTION_CLICK, "delete query character");
        await(() -> "".equals(field(field(field(target, "home"), "search"), "query")), "Virtual Delete clears query");
        keys(KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_BACK);
        awaitNode(automation, named("Open " + originalApp), "Remote Back restores accessible Home controls").recycle();
        expectMissing(automation, hasLabelPrefix("Search query"), "Closed Search exposes a stale query node");

        keys(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_UP,
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_LEFT,
                KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_RIGHT,
                KeyEvent.KEYCODE_DPAD_CENTER);
        awaitNode(automation, named("Close Quick Settings"), "Quick Settings close node").recycle();
        expectMissing(automation, named("Open " + originalApp), "Quick Settings exposes a covered Home action");
        AccessibilityNodeInfo volume = awaitNode(automation, DeviceRegression::isVolumeNode, "Volume seek bar");
        AccessibilityNodeInfo.RangeInfo range = volume.getRangeInfo();
        expect(range != null && range.getMin() == 0 && range.getMax() == 100
                        && range.getCurrent() >= 0 && range.getCurrent() <= 100,
                "Volume seek bar must expose a valid range and current value");
        volume.recycle();
        verifyFixedVolumeAndNetwork(target, automation);
        verifyUnavailableSystemAction(target, automation, hasLabelPrefix("Wi-Fi, "),
                Settings.ACTION_WIFI_SETTINGS, true);
        report.append("PASS fixed volume, network labels and restricted Wi-Fi action\n");
    }

    private static boolean isVolumeNode(AccessibilityNodeInfo node) {
        return "android.widget.SeekBar".equals(String.valueOf(node.getClassName()));
    }

    private static boolean hasVolumeAdjustment(AccessibilityNodeInfo node) {
        return node.getActionList().stream().anyMatch(action ->
                action.getId() == AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.getId()
                || action.getId() == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                || action.getId() == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
    }

    private void verifyFixedVolumeAndNetwork(Activity target, UiAutomation automation) throws Exception {
        Object home = onMain(() -> field(target, "home"));
        Field volumeAdjustable = declaredField(home, "volumeAdjustable");
        Field networkStatus = declaredField(home, "networkStatus");
        Field networkRefreshAt = declaredField(home, "networkRefreshAt");
        Method changed = home.getClass().getDeclaredMethod("accessibilityChanged");
        changed.setAccessible(true);
        boolean initialVolumeAdjustable = onMain(() -> volumeAdjustable.getBoolean(home));
        String initialNetworkStatus = onMain(() -> (String) networkStatus.get(home));
        long initialNetworkRefreshAt = onMain(() -> networkRefreshAt.getLong(home));
        try {
            onMain(() -> {
                volumeAdjustable.setBoolean(home, false);
                networkRefreshAt.setLong(home, Long.MAX_VALUE);
                changed.invoke(home);
                return null;
            });
            waitForIdleSync();
            AccessibilityNodeInfo volume = awaitNode(automation,
                    node -> isVolumeNode(node) && !hasVolumeAdjustment(node),
                    "Fixed volume has no adjustment actions");
            try {
                expect(volume.getRangeInfo() != null && volume.getRangeInfo().getMax() == 100,
                        "Fixed volume still exposes a readable range");
            } finally {
                volume.recycle();
            }
            for (String status : new String[]{"Disconnected", "Ethernet", "Connected"}) {
                onMain(() -> {
                    networkStatus.set(home, status);
                    changed.invoke(home);
                    return null;
                });
                awaitNode(automation, named("Wi-Fi, " + status), "Accessible network status " + status).recycle();
            }
        } finally {
            onMain(() -> {
                volumeAdjustable.setBoolean(home, initialVolumeAdjustable);
                networkStatus.set(home, initialNetworkStatus);
                networkRefreshAt.setLong(home, initialNetworkRefreshAt);
                changed.invoke(home);
                return null;
            });
        }
    }

    private void verifyUnavailableSystemAction(Activity target, UiAutomation automation,
                                               Predicate<AccessibilityNodeInfo> control,
                                               String expectedAction, boolean restricted) throws Exception {
        Object launcher = onMain(() -> field(target, "appLauncher"));
        Field context = declaredField(launcher, "context");
        AtomicReference<Intent> attempted = new AtomicReference<>();
        Object original = onMain(() -> {
            Object saved = context.get(launcher);
            context.set(launcher, new ContextWrapper(target) {
                @Override public void startActivity(Intent intent) {
                    attempted.set(intent);
                    if (restricted) throw new SecurityException("Restricted test activity");
                    throw new ActivityNotFoundException("Unavailable test activity");
                }
            });
            return saved;
        });
        try {
            perform(automation, control, AccessibilityNodeInfo.ACTION_CLICK, "activate the unavailable system action");
            await(() -> {
                Intent request = attempted.get();
                return request != null && expectedAction.equals(request.getAction()) && target.hasWindowFocus();
            }, "Nava TV retains focus when the system activity is unavailable");
            if (Intent.ACTION_VIEW.equals(expectedAction)) {
                expect("market".equals(attempted.get().getScheme()), "Google Play action should attempt a market URI");
            }
        } finally {
            onMain(() -> { context.set(launcher, original); return null; });
        }
    }

    private void verifyStore(Activity target, UiAutomation automation) throws Exception {
        Object home = onMain(() -> field(target, "home"));
        Object state = onMain(() -> field(home, "state"));
        List<?> catalog = onMain(() -> new ArrayList<>((List<?>) field(target, "apps")));
        expect(catalog.size() > 9, "Store traversal needs at least ten launchable apps");
        perform(automation, named("Store"), AccessibilityNodeInfo.ACTION_CLICK, "open Store");
        awaitNode(automation, named("Back to Home"), "Store heading action").recycle();

        int startingRow = onMain(() -> (int) field(state, "storeSelected")) / 9;
        for (int i = 0; i <= startingRow; i++) keys(KeyEvent.KEYCODE_DPAD_UP);
        for (int i = 0; i < 8; i++) keys(KeyEvent.KEYCODE_DPAD_LEFT);
        await(() -> (int) field(state, "storeSelected") == 0, "Store clamps at the first column and row");
        assertFocusedStoreCard(automation, catalog.get(0)).recycle();
        for (int i = 0; i < 8; i++) keys(KeyEvent.KEYCODE_DPAD_RIGHT);
        await(() -> (int) field(state, "storeSelected") == 8, "Store moves across its first row");
        AccessibilityNodeInfo edge = assertFocusedStoreCard(automation, catalog.get(8));
        Rect firstRow = new Rect();
        edge.getBoundsInScreen(firstRow);
        edge.recycle();

        keys(KeyEvent.KEYCODE_DPAD_RIGHT);
        await(() -> (int) field(state, "storeSelected") == 8, "Store right-edge press does not wrap into next row");
        assertFocusedStoreCard(automation, catalog.get(8)).recycle();
        keys(KeyEvent.KEYCODE_DPAD_DOWN);
        int below = Math.min(17, catalog.size() - 1);
        await(() -> (int) field(state, "storeSelected") == below, "Store Down selects the corresponding next row tile");
        AccessibilityNodeInfo lower = assertFocusedStoreCard(automation, catalog.get(below));
        try {
            Rect secondRow = new Rect();
            lower.getBoundsInScreen(secondRow);
            expect(secondRow.top > firstRow.top, "The virtual Store row must move down on screen");
            ComponentName expected = ((Intent) field(catalog.get(below), "launch")).getComponent();
            AtomicInteger launches = new AtomicInteger();
            AtomicReference<ComponentName> attempted = new AtomicReference<>();
            Field launch = declaredField(home, "launch");
            Object previous = onMain(() -> {
                Object original = launch.get(home);
                launch.set(home, (BiConsumer<Intent, Intent>) (intent, fallback) -> {
                    attempted.set(intent.getComponent());
                    launches.incrementAndGet();
                });
                return original;
            });
            // Intercept before startActivity so the test can prove dispatch without opening another app.
            try {
                expect(lower.performAction(AccessibilityNodeInfo.ACTION_CLICK), "Virtual Store row accepts ACTION_CLICK");
                await(() -> launches.get() == 1 && expected.equals(attempted.get()),
                        "Virtual Store row dispatches its selected app");
                keys(KeyEvent.KEYCODE_ENTER);
                await(() -> launches.get() == 2 && expected.equals(attempted.get()), "Enter dispatches the selected app");
                keys(KeyEvent.KEYCODE_BUTTON_A);
                await(() -> launches.get() == 3 && expected.equals(attempted.get()), "Gamepad A dispatches the selected app");
                keys(KeyEvent.KEYCODE_DPAD_CENTER);
                await(() -> launches.get() == 4 && expected.equals(attempted.get()), "D-pad OK dispatches the selected app");
            } finally {
                onMain(() -> { launch.set(home, previous); return null; });
            }
        } finally {
            lower.recycle();
        }
        verifyUnavailableSystemAction(target, automation, named("Google Play"), Intent.ACTION_VIEW, false);
        report.append("PASS unavailable marketplace keeps Nava TV Dev in focus\n");
        keys(KeyEvent.KEYCODE_BACK);
        awaitNode(automation, named("Store"), "Remote Back restores Home tabs").recycle();
        expectMissing(automation, named("Back to Home"), "Closed Store exposes a stale Back node");
    }

    private AccessibilityNodeInfo assertFocusedStoreCard(UiAutomation automation, Object app) throws Exception {
        String name = (String) field(app, "label");
        return awaitNode(automation, named(name).and(AccessibilityNodeInfo::isFocused)
                .and(AccessibilityNodeInfo::isClickable).and(AccessibilityNodeInfo::isVisibleToUser),
                "Visible, clickable Store card " + name);
    }

    private Activity verifyRecreation(Activity original, AtomicReference<Activity> activity) throws Exception {
        Application application = original.getApplication();
        Object previousHome = onMain(() -> field(original, "home"));
        Object previousRepository = onMain(() -> field(original, "repository"));
        String selectedPackage = onMain(() -> selectedAppValue(original, "pkg"));
        AtomicReference<Activity> replacement = new AtomicReference<>();
        Application.ActivityLifecycleCallbacks callbacks = new Application.ActivityLifecycleCallbacks() {
            @Override public void onActivityCreated(Activity candidate, Bundle state) {
                if (candidate != original && ACTIVITY.equals(candidate.getClass().getName())) {
                    activity.set(candidate);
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
        onMain(() -> {
            if (Build.VERSION.SDK_INT >= 29) {
                Handler handler = (Handler) field(previousHome, "handler");
                expect(handler.hasCallbacks((Runnable) field(previousHome, "volumePoll")),
                        "The visible Quick Settings view must be polling before recreation");
            }
            application.registerActivityLifecycleCallbacks(callbacks);
            original.recreate();
            return null;
        });
        try {
            await(() -> replacement.get() != null && original.isDestroyed(), "Activity recreation");
            Activity fresh = replacement.get();
            awaitReady(fresh);
            expect(onMain(() -> selectedPackage.equals(selectedAppValue(fresh, "pkg"))),
                    "The recreated activity must restore the selected package identity");
            onMain(() -> {
                expect(!((View) previousHome).isAttachedToWindow(), "The old Canvas must have detached");
                expect((boolean) field(previousRepository, "closed"), "The old application repository must be closed");
                if (Build.VERSION.SDK_INT >= 29) {
                    Handler handler = (Handler) field(previousHome, "handler");
                    expect(!handler.hasCallbacks((Runnable) field(previousHome, "tick"))
                                    && !handler.hasCallbacks((Runnable) field(previousHome, "volumePoll")),
                            "The detached Canvas must release clock and volume callbacks");
                }
                expect("HOME".equals(field(field(field(fresh, "home"), "state"), "screen").toString()),
                        "Recreation must return to Home");
                return null;
            });
            keys(KeyEvent.KEYCODE_DPAD_RIGHT);
            expect(onMain(() -> !selectedPackage.equals(selectedAppValue(fresh, "pkg"))),
                    "The recreated activity must accept D-pad navigation");
            return fresh;
        } finally {
            runOnMainSync(() -> application.unregisterActivityLifecycleCallbacks(callbacks));
        }
    }

    private static String selectedAppValue(Activity target, String attribute) throws Exception {
        int selected = (int) field(field(field(target, "home"), "state"), "selected");
        List<?> apps = (List<?>) field(target, "apps");
        return (String) field(apps.get(selected), attribute);
    }

    private static Predicate<AccessibilityNodeInfo> named(String name) {
        return node -> labelMatches(node.getText(), name, false) || labelMatches(node.getContentDescription(), name, false);
    }

    private static Predicate<AccessibilityNodeInfo> hasLabelPrefix(String prefix) {
        return node -> labelMatches(node.getText(), prefix, true) || labelMatches(node.getContentDescription(), prefix, true);
    }

    private static boolean labelMatches(CharSequence value, String expected, boolean prefix) {
        return value != null && (prefix ? value.toString().startsWith(expected) : expected.contentEquals(value));
    }

    private static AccessibilityNodeInfo findNode(AccessibilityNodeInfo node,
                                                  Predicate<AccessibilityNodeInfo> match) {
        if (node == null || match.test(node)) return node;
        AccessibilityNodeInfo result = null;
        for (int i = 0; result == null && i < node.getChildCount(); i++) result = findNode(node.getChild(i), match);
        node.recycle();
        return result;
    }

    private static AccessibilityNodeInfo awaitNode(UiAutomation automation, Predicate<AccessibilityNodeInfo> match,
                                                   String description) {
        long deadline = SystemClock.uptimeMillis() + 8_000;
        do {
            AccessibilityNodeInfo node = findNode(automation.getRootInActiveWindow(), match);
            if (node != null) return node;
            SystemClock.sleep(50);
        } while (SystemClock.uptimeMillis() < deadline);
        throw new AssertionError(description + " timed out");
    }

    private static void perform(UiAutomation automation, Predicate<AccessibilityNodeInfo> match,
                                int action, String description) {
        AccessibilityNodeInfo node = awaitNode(automation, match, description);
        try {
            expect(node.performAction(action), "Unable to " + description);
        } finally {
            node.recycle();
        }
    }

    private static void expectMissing(UiAutomation automation, Predicate<AccessibilityNodeInfo> match, String failure) {
        AccessibilityNodeInfo node = findNode(automation.getRootInActiveWindow(), match);
        if (node == null) return;
        node.recycle();
        throw new AssertionError(failure);
    }

    private void verifyUnavailableActivity(Activity target) throws Exception {
        Intent missing = new Intent().setClassName(DEV, DEV + ".MissingRegressionActivity");
        expect(target.getPackageManager().resolveActivity(missing, 0) == null, "Fixture must be unavailable");
        onMain(() -> {
            Method open = target.getClass().getDeclaredMethod("open", Intent.class);
            open.setAccessible(true);
            open.invoke(target, missing);
            return null;
        });
        waitForIdleSync();
        await(() -> target.hasWindowFocus() && !target.isFinishing() && !target.isDestroyed(),
                "Nava TV Dev after unavailable launch");
    }

    private void verifyReducedMotion(Activity target) throws Exception {
        onMain(() -> {
            Object home = field(target, "home");
            List<?> apps = (List<?>) field(target, "apps");
            expect(apps.size() > 8, "Reduced-motion test needs a scrollable application row");
            Object animation = field(home, "animation");
            Object state = field(home, "state");
            Field animations = declaredField(animation, "animationsEnabled");
            Object originalSupplier = animations.get(animation);
            Field selection = declaredField(state, "selected");
            int originalSelection = selection.getInt(state);
            try {
                animations.set(animation, (BooleanSupplier) () -> false);
                Method progress = animation.getClass().getDeclaredMethod("progress", long.class, int.class);
                progress.setAccessible(true);
                float position = (float) progress.invoke(animation, SystemClock.uptimeMillis(), 60_000);
                expect(position == 1f, "Reduced motion must snap transition progress");
                for (int i = 0; i < apps.size(); i++) key(target, KeyEvent.KEYCODE_DPAD_RIGHT, i);
                float scroll = (float) field(animation, "appScroll");
                expect(scroll > 0 && scroll == (float) field(animation, "appScrollTarget"),
                        "Reduced motion must snap app scrolling to the target");
            } finally {
                animations.set(animation, originalSupplier);
                selection.setInt(state, originalSelection);
                Method update = home.getClass().getDeclaredMethod("updateAppScroll", boolean.class);
                update.setAccessible(true);
                update.invoke(home, false);
            }
            return null;
        });
    }

    private void verifyEmptyCatalog(Activity target) throws Exception {
        Object home = onMain(() -> {
            Method replaceCatalog = target.getClass().getDeclaredMethod("replaceCatalog", List.class);
            replaceCatalog.setAccessible(true);
            replaceCatalog.invoke(target, Collections.emptyList());
            expect(((List<?>) field(target, "apps")).isEmpty(), "Catalog injection");
            return field(target, "home");
        });
        onMain(() -> {
            for (int i = 1; i <= 64; i++) {
                key(target, KeyEvent.KEYCODE_DPAD_RIGHT, i);
                key(target, KeyEvent.KEYCODE_DPAD_LEFT, i);
            }
            key(target, KeyEvent.KEYCODE_DPAD_CENTER, 1);
            expect((int) field(field(home, "state"), "selected") == 0, "Empty Home selection remains bounded");
            return null;
        });
        waitForIdleSync();
        keys(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_RIGHT,
                KeyEvent.KEYCODE_DPAD_CENTER);
        onMain(() -> {
            expect("STORE".equals(field(field(home, "state"), "screen").toString()), "Store opens on an empty catalog");
            expect((boolean) field(field(home, "state"), "storeMarket"), "Store selects its marketplace fallback");
            return null;
        });
        keys(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_LEFT);
        onMain(() -> {
            expect((boolean) field(field(home, "state"), "storeMarket"), "Focus stays on Google Play when the grid is empty");
            return null;
        });
        keys(KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_DPAD_CENTER);
        onMain(() -> {
            expect("SEARCH".equals(field(field(home, "state"), "screen").toString()), "Search opens on an empty catalog");
            key(target, KeyEvent.KEYCODE_DPAD_CENTER, 1);
            expect("q".equals(field(field(home, "search"), "query")), "Holding OK must not type another character");
            expect(((List<?>) field(field(home, "search"), "matches")).isEmpty(), "Search returns no app matches");
            return null;
        });
        keys(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_UP);
        onMain(() -> {
            expect((int) field(field(home, "state"), "row") == 0 && (int) field(field(home, "state"), "result") == 0,
                    "Only the explicit web action is navigable");
            expect(target.hasWindowFocus(), "Nava TV Dev remains in focus");
            return null;
        });
        keys(KeyEvent.KEYCODE_BACK);
        onMain(() -> {
            expect("HOME".equals(field(field(home, "state"), "screen").toString()), "Back returns to Home");
            return null;
        });
    }

    private void keys(int... codes) {
        for (int code : codes) sendKeyDownUpSync(code);
        waitForIdleSync();
    }

    private static void key(Activity target, int code, int repeat) {
        long now = SystemClock.uptimeMillis();
        expect(target.onKeyDown(code, new KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, repeat)),
                "D-pad key " + code + " was not consumed");
    }

    private static Object field(Object owner, String name) throws Exception {
        return declaredField(owner, name).get(owner);
    }

    private static Field declaredField(Object owner, String name) throws NoSuchFieldException {
        Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private void await(Callable<Boolean> condition, String description) throws Exception {
        long deadline = SystemClock.uptimeMillis() + 8_000;
        do {
            if (onMain(condition)) return;
            SystemClock.sleep(50);
        } while (SystemClock.uptimeMillis() < deadline);
        throw new AssertionError(description + " timed out");
    }

    private <T> T onMain(Callable<T> operation) throws Exception {
        AtomicReference<T> result = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        runOnMainSync(() -> {
            try {
                result.set(operation.call());
            } catch (Throwable error) {
                failure.set(error);
            }
        });
        Throwable error = failure.get();
        if (error instanceof Exception) throw (Exception) error;
        if (error instanceof Error) throw (Error) error;
        if (error != null) throw new RuntimeException(error);
        return result.get();
    }

    private static void expect(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
