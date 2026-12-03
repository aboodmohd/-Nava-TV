package tv.nava.home.dev.test;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;

/** Queries Android's accessibility tree from a separate process during a benchmark. */
public final class AccessibilitySession extends Instrumentation {
    private static final String TEST_PACKAGE = "tv.nava.home.dev.test";
    private static final String LAUNCHER_PACKAGE = "tv.nava.home.dev";
    private static final int QUERY_INTERVAL_MS = 250;
    private static final int MAX_DURATION_MS = 900_000;
    private static final int MAX_NODES = 128;

    private Bundle arguments;

    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        this.arguments = arguments == null ? new Bundle() : arguments;
        start();
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            if (!TEST_PACKAGE.equals(getTargetContext().getPackageName())) {
                throw new IllegalStateException("AccessibilitySession must run in the isolated test package");
            }
            int duration = Integer.parseInt(arguments.getString("durationMs", "300000"));
            if (duration < 1_000 || duration > MAX_DURATION_MS) {
                throw new IllegalArgumentException("durationMs must be between 1000 and 900000");
            }
            UiAutomation automation = getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
            if (automation == null) throw new IllegalStateException("UiAutomation could not connect");
            Bundle ready = new Bundle();
            ready.putString("stream", "ACCESSIBILITY_SESSION_READY\n");
            sendStatus(1, ready);
            long stopAt = SystemClock.uptimeMillis() + duration;
            int queries = 0;
            int launcherQueries = 0;
            int visitedNodes = 0;
            while (SystemClock.uptimeMillis() < stopAt) {
                queries++;
                AccessibilityNodeInfo root = automation.getRootInActiveWindow();
                if (root != null) {
                    try {
                        if (LAUNCHER_PACKAGE.equals(String.valueOf(root.getPackageName()))) {
                            launcherQueries++;
                            visitedNodes += countNodes(root, MAX_NODES);
                        }
                    } finally {
                        root.recycle();
                    }
                }
                long remaining = stopAt - SystemClock.uptimeMillis();
                if (remaining > 0) SystemClock.sleep(Math.min(QUERY_INTERVAL_MS, remaining));
            }
            result.putString("stream", "\nACCESSIBILITY_SESSION_COMPLETE queries=" + queries
                    + " launcherQueries=" + launcherQueries + " visitedNodes=" + visitedNodes + "\n");
            finish(Activity.RESULT_OK, result);
        } catch (Throwable failure) {
            result.putString("stream", "\nACCESSIBILITY_SESSION_FAILED "
                    + android.util.Log.getStackTraceString(failure));
            finish(Activity.RESULT_CANCELED, result);
        }
    }

    private static int countNodes(AccessibilityNodeInfo node, int limit) {
        int count = 1;
        for (int i = 0; i < node.getChildCount() && count < limit; i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) {
                try {
                    count += countNodes(child, limit - count);
                } finally {
                    child.recycle();
                }
            }
        }
        return count;
    }
}
