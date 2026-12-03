package tv.nava.home;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.KeyEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import tv.nava.home.AppRepository.App;
import tv.nava.home.LauncherState.Screen;

public final class MainActivity extends Activity {
    private final List<App> apps = new ArrayList<>();
    private final List<String> favorites = new ArrayList<>();
    private PreferencesStore prefs;
    private AppRepository repository;
    private AppLaunchController appLauncher;
    private RenderEngine home;
    private final ExecutorService loader = Executors.newSingleThreadExecutor();
    private boolean destroyed;
    private boolean catalogReady, wallpaperReady, fullyDrawn;
    private String restoredHomePackage;
    private static final List<String> PREFERRED = Arrays.asList("com.netflix.ninja", "com.hulu.livingroomplus",
            "com.amazon.amazonvideo.livingroom", "com.disney.disneyplus", "com.wbd.stream",
            "com.peacocktv.peacockandroid", "com.cbs.ott", "com.apple.atve.androidtv.appletv",
            "com.google.android.youtube.tv");

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = new PreferencesStore(getSharedPreferences("nava", MODE_PRIVATE));
        appLauncher = new AppLaunchController(this);
        repository = new AppRepository(this, snapshot -> {
            catalogReady = true;
            if (snapshot != null) replaceCatalog(snapshot);
            else if (home.isShown()) home.invalidate();
        });
        favorites.addAll(prefs.getFavorites());
        if (state != null) restoredHomePackage = state.getString("selectedApp");
        home = new RenderEngine(this, apps, favorites, prefs, this::open, this::sortApps,
                () -> catalogReady, this::reportWhenReady);
        setContentView(home);
        getWindow().getDecorView().setSystemUiVisibility(5894);
        loader.execute(() -> {
            Bitmap light = ThemeManager.loadLightWallpaper(this);
            Bitmap dark = ThemeManager.makeBackdrop(true);
            runOnUiThread(() -> {
                if (destroyed) return;
                home.setWallpapers(light, dark);
                wallpaperReady = true;
                if (home.isShown()) home.invalidate();
            });
        });
    }

    @Override protected void onStart() {
        super.onStart();
        repository.start();
    }

    @Override protected void onStop() {
        repository.stop();
        super.onStop();
    }

    @Override protected void onDestroy() {
        destroyed = true;
        repository.close();
        loader.shutdownNow();
        super.onDestroy();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("selectedApp", home.packageAt(home.state.selected, apps));
    }

    private void replaceCatalog(List<App> snapshot) {
        String selectedPackage = restoredHomePackage != null ? restoredHomePackage : home.packageAt(home.state.selected, apps);
        String storePackage = home.packageAt(home.state.storeSelected, apps);
        restoredHomePackage = null;
        apps.clear();
        apps.addAll(snapshot);
        sortApps();
        home.state.restoreSelections(apps, app -> app.pkg, selectedPackage, storePackage);
        home.refreshSearch();
        home.clearArtwork();
        home.clearBackdropCache();
        home.updateAppScroll(false);
        if (home.isShown()) home.invalidate();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        home.showScreen(Screen.HOME);
        home.state.zone = 2;
        home.invalidate();
    }

    private void sortApps() {
        apps.sort(Comparator.comparingInt((App app) -> {
            int f = favorites.indexOf(app.pkg);
            int p = PREFERRED.indexOf(app.pkg);
            return f >= 0 ? f : p >= 0 ? favorites.size() + p : favorites.size() + PREFERRED.size();
        }).thenComparing(app -> app.label, String.CASE_INSENSITIVE_ORDER).thenComparing(app -> app.pkg));
    }

    private void reportWhenReady() {
        if (!fullyDrawn && catalogReady && wallpaperReady) {
            fullyDrawn = true;
            home.post(this::reportFullyDrawn);
        }
    }

    private void open(Intent intent) {
        open(intent, null);
    }

    private void open(Intent intent, Intent fallback) {
        if (appLauncher.launch(intent, fallback)) return;
        Intent attempted = fallback == null ? intent : fallback;
        if (attempted.getComponent() != null
                && apps.stream().anyMatch(app -> app.launch.getComponent().equals(attempted.getComponent()))) {
            repository.refresh();
        }
    }

    @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (event.getRepeatCount() > 0 && (keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                || keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_BUTTON_A)) return true;
        if (home.handle(keyCode)) return true;
        return super.onKeyDown(keyCode,event);
    }

    @Override public void onBackPressed() { home.handle(KeyEvent.KEYCODE_BACK); }
}
