package tv.nava.home;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Discovers launchable applications off the UI thread and publishes immutable lists on it. */
final class AppRepository implements AutoCloseable {
    private static final String TAG = "NavaTV";
    private static final String[] CATEGORIES = {Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER};

    static final class App {
        final String label;
        final String pkg;
        final Drawable icon;
        final Intent launch;

        App(String label, String pkg, Drawable icon, Intent launch) {
            this.label = label;
            this.pkg = pkg;
            this.icon = icon;
            this.launch = launch;
        }
    }

    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService discovery = Executors.newSingleThreadExecutor();
    private Consumer<List<App>> listener;
    private boolean registered;
    private boolean started;
    private boolean loading;
    private boolean dirty = true;
    private boolean closed;

    private final BroadcastReceiver packageChanges = new BroadcastReceiver() {
        @Override public void onReceive(Context ignored, Intent intent) {
            if (Intent.ACTION_PACKAGE_REMOVED.equals(intent.getAction())
                    && intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return;
            refresh();
        }
    };

    /** A null delivery signals a temporary discovery failure. Keep the previous catalog. */
    AppRepository(Context context, Consumer<List<App>> listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    // Lifecycle methods and callbacks are confined to the Android main thread.
    void start() {
        if (closed || started) return;
        started = true;
        if (!registered) {
            dirty = true;
            registerPackageChanges();
        }
        scheduleDiscovery();
    }

    void stop() {
        started = false;
    }

    void refresh() {
        dirty = true;
        scheduleDiscovery();
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        listener = null;
        if (registered) {
            context.unregisterReceiver(packageChanges);
            registered = false;
        }
        discovery.shutdownNow();
    }

    private void registerPackageChanges() {
        IntentFilter changes = new IntentFilter(Intent.ACTION_PACKAGE_ADDED);
        changes.addAction(Intent.ACTION_PACKAGE_REMOVED);
        changes.addAction(Intent.ACTION_PACKAGE_CHANGED);
        changes.addAction(Intent.ACTION_PACKAGE_REPLACED);
        changes.addDataScheme("package");
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                context.registerReceiver(packageChanges, changes, Context.RECEIVER_EXPORTED);
            } else {
                context.registerReceiver(packageChanges, changes);
            }
            registered = true;
        } catch (SecurityException unavailable) {
            Log.w(TAG, "Package change monitoring unavailable", unavailable);
        }
    }

    private void scheduleDiscovery() {
        if (closed || !started || !dirty || loading) return;
        dirty = false;
        loading = true;
        discovery.execute(() -> {
            List<App> result = null;
            try {
                result = Collections.unmodifiableList(discoverApps(context.getPackageManager()));
            } catch (RuntimeException unavailable) {
                Log.w(TAG, "Application discovery unavailable", unavailable);
            }
            List<App> snapshot = result;
            main.post(() -> completeDiscovery(snapshot));
        });
    }

    private void completeDiscovery(List<App> snapshot) {
        if (closed) return;
        loading = false;
        boolean retryRequested = dirty;
        if (snapshot == null) dirty = true;
        listener.accept(snapshot);
        // A failed discovery retries on the next start or package change unless one is already pending.
        if (retryRequested) scheduleDiscovery();
    }

    private static List<App> discoverApps(PackageManager manager) {
        List<App> apps = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String category : CATEGORIES) {
            Intent query = new Intent(Intent.ACTION_MAIN).addCategory(category);
            for (ResolveInfo info : manager.queryIntentActivities(query, 0)) {
                ActivityInfo activity = info.activityInfo;
                if (activity == null || activity.packageName == null || activity.name == null) continue;
                String pkg = activity.packageName;
                if (pkg.equals("tv.nava.home") || pkg.equals("tv.nava.home.dev")
                        || pkg.equals("com.gathin.tvhome") || !seen.add(pkg)) continue;
                Intent launch = new Intent(Intent.ACTION_MAIN).addCategory(category)
                        .setClassName(pkg, activity.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                CharSequence label = info.loadLabel(manager);
                Drawable icon = info.loadIcon(manager);
                apps.add(new App(label == null ? pkg : label.toString(), pkg,
                        icon == null ? manager.getDefaultActivityIcon() : icon, launch));
            }
        }
        return apps;
    }
}
