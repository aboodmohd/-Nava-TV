package tv.nava.home;

import android.app.Activity;
import tv.nava.home.AppRepository.App;
import tv.nava.home.LauncherState.Screen;
import android.app.AlertDialog;
import android.content.Intent;
import java.util.function.BooleanSupplier;
import android.graphics.*;
import android.net.Uri;
import android.os.Handler;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeProvider;
import tv.nava.home.CanvasAccessibility.Target;
import tv.nava.home.LauncherSemantics.Control;
import java.text.SimpleDateFormat;
import java.util.*;

final class RenderEngine extends View {
    private final List<App> apps;
    private final List<String> favorites;
    private final PreferencesStore prefs;
    private final java.util.function.BiConsumer<Intent, Intent> launch;
    private final Runnable sortApps, reportWhenReady;
    private final BooleanSupplier catalogReady;
    private final ThemeManager theme;
    private final LauncherSemantics semantics;
    private CanvasAccessibility accessibility;
    private List<Target> accessibilitySnapshot;
    private boolean volumeAdjustable;
    private final BitmapCache bitmaps = new BitmapCache();
    final AnimationEngine animation = new AnimationEngine(this);
    private final HomeScreen homeScreen = new HomeScreen();
    private final AppsScreen appsScreen = new AppsScreen();
    private final SearchScreen searchScreen = new SearchScreen();
    private final QuickSettingsScreen quickSettingsScreen = new QuickSettingsScreen();

    private void open(Intent intent) { launch.accept(intent, null); }
    private void open(Intent intent, Intent fallback) { launch.accept(intent, fallback); }

    private final Paint paint = new Paint(3);
    private final Handler handler = new Handler();
    private final Typeface regular = Typeface.create(DesignTokens.FONT_FAMILY, Typeface.NORMAL);
    private final Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private final Typeface bold = Typeface.create(DesignTokens.FONT_FAMILY, Typeface.BOLD);
    private final String[] tabs = {"Home", "Store", "Search", "Settings"};
    private final String[] tiles = {"Wi-Fi", "Region", "Language", "Appearance", "Cursor",
            "Screensaver", "Playlist", "Sound", "About", "Power"};
    private final Typeface light = Typeface.create("sans-serif-light", Typeface.NORMAL);
    private final NetworkMonitor networkMonitor;
    private final String[][] keyboards = {
            {"1234567890", "qwertyuiop", "asdfghjkl@", "zxcvbnm-_."},
            {"1234567890", "йцукенгшщз", "фывапролдж", "ячсмитьбю."},
            {"1234567890", "!?@#$%&*+=", "()[]{}<>:/", "ёхъэ;,-_.'"}
    };
    private final int[] keyboardActionWidths = {79,79,79,126,79,105};
    private final AudioController audio;
    private static final int VOLUME_POLL_MS = 100;
    private static final int VOLUME_MOTION_MS = 140;
    private int volumePercent, maxVolume;
    private float volumeFrom;
    private long volumeChangedAt;
    private final Runnable volumePoll = this::pollVolume;

    private float displayedVolume() {
        float blend = animation.progress(volumeChangedAt, VOLUME_MOTION_MS);
        return volumeFrom + (volumePercent - volumeFrom) * blend;
    }

    private void updateVolume() {
        int next = audio.volumePercent(maxVolume);
        if (next == volumePercent) return;
        volumeFrom = displayedVolume();
        volumePercent = next;
        accessibilityChanged();
        volumeChangedAt = SystemClock.uptimeMillis();
        invalidate();
    }

    private void pollVolume() {
        if (state.screen != Screen.QUICK_SETTINGS || !isAttachedToWindow() || getWindowVisibility() != VISIBLE) return;
        updateVolume();
        long now = SystemClock.uptimeMillis();
        if (now >= networkRefreshAt) {
            String updated = networkMonitor.status();
            if (!updated.equals(networkStatus)) {
                networkStatus = updated;
                accessibilityChanged();
                invalidate();
            }
            networkRefreshAt = now + 1000;
        }
        handler.postDelayed(volumePoll,VOLUME_POLL_MS);
    }

    private void watchVolume() {
        handler.removeCallbacks(volumePoll);
        if (state.screen != Screen.QUICK_SETTINGS || !isAttachedToWindow() || getWindowVisibility() != VISIBLE) return;
        maxVolume = audio.maxVolume();
        volumeAdjustable = audio.canAdjust(maxVolume);
        networkStatus = networkMonitor.status();
        networkRefreshAt = SystemClock.uptimeMillis() + 1000;
        volumeFrom = volumePercent = audio.volumePercent(maxVolume);
        volumeChangedAt = 0;
        handler.postDelayed(volumePoll,VOLUME_POLL_MS);
    }

    private final Runnable tick = this::refreshClock;
    private final Runnable clearNotice = this::invalidate;
    private final SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm", Locale.US);
    private final SimpleDateFormat shortDateFormat = new SimpleDateFormat("EEE, MMM d", Locale.US);
    private final SimpleDateFormat longDateFormat = new SimpleDateFormat("EEEE, MMMM d", Locale.US);
    private String timeText = "", shortDateText = "", longDateText = "";
    private String networkStatus = "Network settings";
    private long networkRefreshAt;

    private void refreshClock() {
        if (!isAttachedToWindow() || getWindowVisibility() != VISIBLE) return;
        Date now = new Date();
        timeText = timeFormat.format(now);
        shortDateText = shortDateFormat.format(now);
        longDateText = longDateFormat.format(now);
        if (state.screen == Screen.CLOCK) accessibilityChanged();
        clearBackdropCache();
        invalidate();
        handler.postDelayed(tick, 60000 - now.getTime() % 60000);
    }


    private final String[] regions = {"United States", "United Arab Emirates", "United Kingdom"};
    private int regionIndex;
    private String playlist;

    final LauncherState state = new LauncherState();
    final SearchEngine<App> search = new SearchEngine<>(app -> app.label, app -> app.pkg);
    private final Rect viewport = new Rect(0, 0, DesignTokens.WIDTH, DesignTokens.HEIGHT);
    private final Path iconClip = new Path();
    private final Path symbolPath = new Path();
    private final RadialGradient settingsBlue = new RadialGradient(819,247,200,
            new int[]{Color.parseColor("#C78DD3F9"),Color.parseColor("#648FCBFE"),Color.TRANSPARENT},
            new float[]{0,.53f,1},Shader.TileMode.CLAMP);
    private final RadialGradient settingsPink = new RadialGradient(1080,390,145,
            Color.parseColor("#66F7A5CC"),Color.TRANSPARENT,Shader.TileMode.CLAMP);
    private final Map<String, Float> labelWidths = new LinkedHashMap<String, Float>() {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Float> eldest) {
            return size() > 128;
        }
    };
    private Canvas canvas;
    private final float[] paletteFrom = new float[2];
    private final float[] palette = new float[2];
    private int paletteTarget = -1;
    private long paletteStarted;
    private long screenStarted, noticeUntil;
    private static final int APPEARANCE_DURATION_MS = 260;
    private Bitmap previousAppearance;
    private long appearanceStarted;
    private String notice = "";
    private DisplayList settingsUnderlay;
    private int settingsUnderlayPalette = -1;
    private final RectF tileDestination = new RectF();
    void setWallpapers(Bitmap light, Bitmap dark) {
        bitmaps.wallpapers[0] = light;
        bitmaps.wallpapers[1] = dark;
        clearBackdropCache();
    }

    void clearBackdropCache() {
        bitmaps.clearSearch();
        settingsUnderlay = null;
    }

    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        clearBackdropCache();
        accessibilityChanged();
    }
    private float scale;

    RenderEngine(Activity activity, List<App> apps, List<String> favorites, PreferencesStore prefs,
                 java.util.function.BiConsumer<Intent, Intent> launch, Runnable sortApps,
                 BooleanSupplier catalogReady, Runnable reportWhenReady) {
        super(activity);
        this.apps = apps;
        this.favorites = favorites;
        this.prefs = prefs;
        this.launch = launch;
        this.sortApps = sortApps;
        this.catalogReady = catalogReady;
        this.reportWhenReady = reportWhenReady;
        theme = new ThemeManager(prefs.isDark());
        regionIndex = prefs.region(regions.length);
        playlist = prefs.playlist();
        networkMonitor = new NetworkMonitor(activity);
        audio = new AudioController(activity);
        semantics = new LauncherSemantics(state, apps, favorites, search, tabs, tiles, keyboards,
                keyboardActionWidths, new LauncherSemantics.Actions() {
                    @Override public void select(Control control, int first, int second, boolean activate) {
                        selectAccessible(control, first, second, activate);
                    }
                    @Override public void scroll(int index, int direction) { scrollAccessible(index, direction); }
                    @Override public void setVolume(float percent) {
                        audio.setPercent(percent, maxVolume);
                        updateVolume();
                    }
                    @Override public void stepVolume(int direction) {
                        audio.adjust(direction);
                        updateVolume();
                    }
                });
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        setFocusableInTouchMode(true);
        requestFocus();
        setContentDescription("Nava TV launcher");
    }

    @Override public AccessibilityNodeProvider getAccessibilityNodeProvider() {
        if (accessibility == null && semantics != null) {
            accessibility = new CanvasAccessibility(this, this::accessibilityTargets);
        }
        return accessibility;
    }

    @Override public boolean dispatchHoverEvent(MotionEvent event) {
        if (accessibility == null) getAccessibilityNodeProvider();
        return (accessibility != null && accessibility.hover(event)) || super.dispatchHoverEvent(event);
    }

    private List<Target> accessibilityTargets() {
        if (accessibilitySnapshot == null) {
            String[] settingValues = state.screen == Screen.QUICK_SETTINGS
                    ? quickSettingsScreen.quickValues(networkStatus) : null;
            accessibilitySnapshot = semantics.targets(getWidth(), getHeight(), animation.appScrollTarget,
                    settingValues, volumePercent, volumeAdjustable, timeText);
        }
        return accessibilitySnapshot;
    }

    void accessibilityChanged() {
        accessibilitySnapshot = null;
        if (accessibility != null) accessibility.changed();
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        accessibilityChanged();
    }

    private void selectAccessible(Control control, int first, int second, boolean activate) {
        switch (control) {
            case TAB: state.zone=0; state.nav=first; break;
            case HOME_ACTION: state.zone=1; state.action=first; break;
            case HOME_APP:
                state.zone=2;
                state.selected=first;
                updateAppScroll(true);
                break;
            case STORE_APP: state.storeSelected=first; state.storeMarket=false; break;
            case MARKET: state.storeMarket=true; break;
            case RESULT: state.row=0; state.result=first; break;
            case KEY: state.row=first; state.key=second; break;
            case SETTING: state.quick=first; break;
            case BACK:
                if (state.screen == Screen.SEARCH) state.row=-1;
                if (activate) handle(KeyEvent.KEYCODE_BACK);
                else { accessibilityChanged(); invalidate(); }
                return;
        }
        if (activate) handle(KeyEvent.KEYCODE_DPAD_CENTER);
        else { accessibilityChanged(); invalidate(); }
    }

    private void scrollAccessible(int index, int direction) {
        if (state.screen == Screen.HOME) {
            state.zone=2;
            state.selected=index;
            handle(direction>0 ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_LEFT);
        } else if (state.screen == Screen.STORE) {
            if (!apps.isEmpty()) {
                state.storeMarket=false;
                state.storeSelected=LauncherRules.clamp(index+direction*18,apps.size()-1);
                animation.focusGroup=-1;
            }
            accessibilityChanged();
            invalidate();
        } else if (state.screen == Screen.SEARCH && !search.normalized.isEmpty()) {
            state.row=0;
            state.result=LauncherRules.clamp(index+direction,search.matches.size());
            accessibilityChanged();
            invalidate();
        }
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        refreshClock();
        watchVolume();
    }

    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        handler.removeCallbacks(tick);
        if (visibility == VISIBLE) refreshClock();
        else clearTransientDrawing();
        watchVolume();
    }

    @Override protected void onDetachedFromWindow() {
        handler.removeCallbacks(tick);
        handler.removeCallbacks(volumePoll);
        handler.removeCallbacks(clearNotice);
        clearTransientDrawing();
        super.onDetachedFromWindow();
    }

    private void clearTransientDrawing() {
        animation.clear();
        homeScreen.outgoingHero = null;
        homeScreen.heroNodes.clear();
        previousAppearance = null;
        clearBackdropCache();
    }

    private int color(String hex) { return theme.color(hex); }
    private int fg() { return theme.fg(); }
    private int secondary() { return theme.secondary(); }
    private int accent() { return theme.accent(); }

    private void rect(float x, float y, float w, float h, float r, int c) {
        paint.setColor(c);
        canvas.drawRoundRect(x, y, x+w, y+h, r, r, paint);
    }

    private void outline(float x, float y, float w, float h, float r, int c, float width) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(width);
        rect(x, y, w, h, r, c);
        paint.setStyle(Paint.Style.FILL);
    }

    private void text(String s, float x, float y, float size, int c, Typeface face) {
        paint.setTypeface(face);
        paint.setTextSize(size);
        paint.setColor(c);
        canvas.drawText(s, x, y, paint);
    }

    private void center(String s, float x, float y, float size, int c, Typeface face) {
        paint.setTypeface(face);
        paint.setTextSize(size);
        if (size != 12 || face != medium) {
            text(s, x - paint.measureText(s)/2, y, size, c, face);
            return;
        }
        Float width = labelWidths.get(s);
        if (width == null) {
            width = paint.measureText(s);
            labelWidths.put(s, width);
        }
        text(s, x - width/2, y, size, c, face);
    }

    private void focus(float x, float y, float w, float h, float r) {
        outline(x - 2, y - 2, w + 4, h + 4, r + 2, accent(), 1.8f);
        outline(x, y, w, h, r, color("#BFFFFFFF"), 1);
    }

    private void drawMovingFocus(int group, float x, float y, float w, float h, float radius) {
        RectF bounds = animation.movingFocus(group, x, y, w, h);
        focus(bounds.left, bounds.top, bounds.width(), bounds.height(), radius);
    }

    String packageAt(int index, List<App> values) {
        return index >= 0 && index < values.size() ? values.get(index).pkg : null;
    }

    private App current() {
        return apps.isEmpty() ? null : apps.get(LauncherRules.clamp(state.selected, apps.size() - 1));
    }

    @Override protected void onDraw(Canvas target) {
        canvas = target;
        scale = Math.min(getWidth()/(float) DesignTokens.WIDTH, getHeight()/(float) DesignTokens.HEIGHT);
        target.drawColor(color(theme.dark ? "#17182A" : "#E7E4F5"));
        target.save();
        target.translate((getWidth()-1100*scale)/2, (getHeight()-619*scale)/2);
        target.scale(scale, scale);
        target.clipRect(0, 0, 1100, 619);
        if (state.screen == Screen.SEARCH) {
            android.os.Trace.beginSection("Nava Search backdrop");
            drawSearchBackdrop();
            android.os.Trace.endSection();
        } else if (state.screen == Screen.QUICK_SETTINGS && DisplayList.available(canvas)) {
            drawSettingsUnderlay();
        } else if (state.screen != Screen.CLOCK) {
            android.os.Trace.beginSection("Nava Home");
            homeScreen.drawHome();
            android.os.Trace.endSection();
        }
        float entrance = animation.progress(screenStarted, 190);
        if (state.screen == Screen.SEARCH) {
            rect(0,0,1100,619,0,color(theme.dark ? "#660D1027" : "#44535567"));
            canvas.save();
            canvas.translate(0, 13 * (1 - entrance));
            searchScreen.drawSearch();
            canvas.restore();
        }
        if (state.screen == Screen.QUICK_SETTINGS) {
            android.os.Trace.beginSection("Nava Quick Settings");
            canvas.save();
            canvas.translate(344 * (1 - entrance), 0);
            quickSettingsScreen.drawSettings();
            canvas.restore();
            android.os.Trace.endSection();
        }
        if (state.screen == Screen.STORE) appsScreen.drawStore();
        if (state.screen == Screen.CLOCK) drawIdleClock();
        drawAppearanceTransition();
        target.restore();
        canvas = null;
        reportWhenReady.run();
    }

    private void drawSearchBackdrop() {
        if (bitmaps.search == null) {
            // Rasterize once below display resolution. The filtered upscale softens the
            // background without a full-screen GPU effect or a second CPU pixel pass.
            Bitmap snapshot = Bitmap.createBitmap(76, 43, Bitmap.Config.ARGB_8888);
            Canvas target = canvas;
            canvas = new Canvas(snapshot);
            canvas.scale(76f/1100, 43f/619);
            homeScreen.drawHome();
            canvas = target;
            bitmaps.search = snapshot;
        }
        paint.setColor(Color.WHITE);
        canvas.drawBitmap(bitmaps.search, null, viewport, paint);
    }

    @android.annotation.TargetApi(29)
    private void drawSettingsUnderlay() {
        int themeIndex = theme.dark ? 1 : 0;
        if (settingsUnderlay == null || settingsUnderlayPalette != themeIndex) {
            settingsUnderlay = DisplayList.create("Nava Quick Settings backdrop",1100,619,true);
            Canvas target = canvas;
            canvas = settingsUnderlay.begin();
            homeScreen.drawHome();
            settingsUnderlay.end();
            canvas = target;
            settingsUnderlayPalette = themeIndex;
        }
        settingsUnderlay.draw(canvas);
    }

    private void drawAppearanceTransition() {
        if (previousAppearance == null) return;
        float elapsed = (SystemClock.uptimeMillis() - appearanceStarted) / (float) APPEARANCE_DURATION_MS;
        if (elapsed >= 1 || !animation.animationsEnabled.getAsBoolean()) {
            previousAppearance = null;
            return;
        }
        paint.setColor(Color.WHITE);
        paint.setAlpha(Math.round(255 * (1 - elapsed)));
        canvas.drawBitmap(previousAppearance, 0, 0, paint);
        paint.setAlpha(255);
        postInvalidateOnAnimation();
    }

    private void toggleAppearance() {
        if (animation.animationsEnabled.getAsBoolean()) {
            Bitmap snapshot = Bitmap.createBitmap(1100, 619, Bitmap.Config.ARGB_8888);
            Canvas savedCanvas = canvas;
            canvas = new Canvas(snapshot);
            homeScreen.drawHome();
            quickSettingsScreen.drawSettings();
            drawAppearanceTransition();
            canvas = savedCanvas;
            previousAppearance = snapshot;
            appearanceStarted = SystemClock.uptimeMillis();
        }
        theme.dark = !theme.dark;
        clearBackdropCache();
        prefs.setDark(theme.dark);
        int next = theme.dark ? 1 : 0;
        Arrays.fill(palette, 0);
        palette[next] = 1;
        System.arraycopy(palette, 0, paletteFrom, 0, palette.length);
        paletteTarget = next;
        paletteStarted = 0;
    }

    void showScreen(Screen next) {
        state.screen = next;
        accessibilityChanged();
        clearBackdropCache();
        previousAppearance = null;
        screenStarted = SystemClock.uptimeMillis();
        watchVolume();
        animation.focusGroup = -1;
        invalidate();
    }

    private void background() {
        int next = theme.dark || state.screen == Screen.CLOCK ? 1 : 0;
        if (paletteTarget == -1) palette[next] = 1;
        if (next != paletteTarget) {
            System.arraycopy(palette, 0, paletteFrom, 0, palette.length);
            paletteTarget = next;
            paletteStarted = SystemClock.uptimeMillis();
        }
        float blend = animation.progress(paletteStarted, 280);
        float total = 0;
        for (int i = 0; i < palette.length; i++) {
            float weight = paletteFrom[i] * (1 - blend) + (i == paletteTarget ? blend : 0);
            palette[i] = weight;
            if (weight <= 0) continue;
            total += weight;
            Bitmap image = bitmaps.wallpapers[i];
            paint.setColor(Color.WHITE);
            paint.setAlpha(Math.round(255 * weight / total));
            if (image != null) canvas.drawBitmap(image, null, viewport, paint);
            else rect(0,0,1100,619,0,color(i == 0 ? "#E7E4F5" : "#242743"));
        }
        paint.setAlpha(255);
    }

    private void drawIdleClock() {
        background();
        text(timeText, 78, 500, 112, Color.WHITE, regular);
        text(longDateText, 84, 548, 21, color("#CFD2EB"), medium);
    }

    private String category(App app) {
        String pkg = app.pkg;
        if (pkg.contains("netflix") || pkg.contains("youtube") || pkg.contains("stremio")
                || pkg.contains("amazonvideo") || pkg.contains("disney") || pkg.contains("osn")) return "MOVIES & TV";
        return "APPS";
    }

    private String description(App app) {
        if (app.pkg.contains("netflix")) return "Series, films and documentaries you can watch anytime.";
        if (app.pkg.contains("disney")) return "Disney, Pixar, Marvel, Star Wars and National Geographic.";
        if (app.pkg.contains("amazonvideo")) return "Movies, series and Amazon Originals.";
        if (app.pkg.contains("youtube")) return "Videos, music and live streams.";
        return "Open " + app.label + " on your TV.";
    }

    private String shorten(String s, int max) {
        return s.length() > max ? s.substring(0,max-1) + "…" : s;
    }

    void clearArtwork() {
        bitmaps.tiles.evictAll();
        homeScreen.heroNodes.clear();
    }

    private void drawCachedTile(App app, float x, float y, float size) {
        if (bitmaps.darkTiles != theme.dark) {
            bitmaps.tiles.evictAll();
            bitmaps.darkTiles = theme.dark;
        }
        Bitmap card = bitmaps.tiles.get(app);
        if (card == null) {
            card = Bitmap.createBitmap(152,152,Bitmap.Config.ARGB_8888);
            Canvas target = canvas;
            canvas = new Canvas(card);
            drawIcon(app,16,16,120,31);
            canvas = target;
            bitmaps.tiles.put(app,card);
        }
        float inset = size*16/120;
        tileDestination.set(x-inset,y-inset,x+size+inset,y+size+inset);
        paint.setColor(Color.WHITE);
        canvas.drawBitmap(card,null,tileDestination,paint);
    }

    private void drawIcon(App app, float x, float y, float size, float radius) {
        paint.setShadowLayer(size/10f, 0, size/15f, 0x40000000);
        rect(x,y,size,size,radius,color(theme.dark ? "#252744" : "#F6F5FC"));
        paint.clearShadowLayer();
        canvas.save();
        iconClip.rewind();
        iconClip.addRoundRect(x,y,x+size,y+size,radius,radius,Path.Direction.CW);
        canvas.clipPath(iconClip);
        if (app.pkg.equals("com.netflix.ninja")) {
            rect(x,y,size,size,radius,color("#141419"));
            center("N", x+size/2f, y+size*.78f, size*.78f, color("#E50914"), bold);
        } else if (app.pkg.equals("com.google.android.youtube.tv")) {
            rect(x,y,size,size,radius,Color.WHITE);
            rect(x+size*.14f,y+size*.25f,size*.72f,size*.5f,size*.14f,color("#FF0033"));
            symbolPath.rewind();
            symbolPath.moveTo(x+size*.43f,y+size*.36f);
            symbolPath.lineTo(x+size*.43f,y+size*.64f);
            symbolPath.lineTo(x+size*.65f,y+size*.5f);
            symbolPath.close();
            paint.setColor(Color.WHITE);
            canvas.drawPath(symbolPath,paint);
        } else {
            app.icon.setBounds((int)(x+size*.1f),(int)(y+size*.1f),
                    (int)(x+size*.9f),(int)(y+size*.9f));
            app.icon.draw(canvas);
        }
        canvas.restore();
    }

    private void button(String label, float x, float y, float w, float h, boolean primary, boolean active) {
        rect(x,y,w,h,h/2, primary ? fg() : color(theme.dark ? "#7034354E" : "#85FFFFFF"));
        if (!primary) outline(x,y,w,h,h/2,color(theme.dark ? "#37626D94" : "#B8FFFFFF"),1);
        center(label,x+w/2,y+h/2+4,12,primary ? (theme.dark ? color("#202134") : Color.WHITE) : fg(),bold);
        if (active && state.screen==Screen.HOME) drawMovingFocus(1,x,y,w,h,h/2);
    }

    void refreshSearch() {
        search.refresh(apps, state);
        accessibilityChanged();
    }

    boolean handle(int code) {
        if (code==KeyEvent.KEYCODE_BACK) {
            if (state.screen != Screen.HOME) showScreen(state.backDestination());
            else state.zone=2;
        } else {
            int x = code==KeyEvent.KEYCODE_DPAD_LEFT ? -1 : code==KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : 0;
            int y = code==KeyEvent.KEYCODE_DPAD_UP ? -1 : code==KeyEvent.KEYCODE_DPAD_DOWN ? 1 : 0;
            boolean ok=code==KeyEvent.KEYCODE_DPAD_CENTER || code==KeyEvent.KEYCODE_ENTER || code==KeyEvent.KEYCODE_BUTTON_A;
            if(x==0 && y==0 && !ok) return false;
            if(state.screen==Screen.SEARCH) searchKey(x,y,ok);
            else if(state.screen==Screen.QUICK_SETTINGS) settingsKey(x,y,ok);
            else if(state.screen==Screen.STORE) {
                if (ok && state.storeMarket) {
                    open(new Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=video&c=apps")));
                } else if (ok && !apps.isEmpty()) {
                    open(apps.get(state.storeSelected).launch);
                } else if (FocusController.moveStore(state, apps.size(), x, y, ok)) {
                    animation.focusGroup = -1;
                }
            } else if (state.screen==Screen.CLOCK) showScreen(state.clockReturnScreen);
            else homeKey(x,y,ok);
        }
        accessibilityChanged();
        invalidate();
        return true;
    }

    private int clamp(int value,int max) { return LauncherRules.clamp(value,max); }

    void updateAppScroll(boolean animate) {
        animation.updateAppScroll(state.selected, animate);
    }

    private void homeKey(int x,int y,boolean ok) {
        if (FocusController.moveHome(state, apps.size(), x, y)) updateAppScroll(true);
        if(!ok) return;
        App app=current();
        if(state.zone==0) {
            if(state.nav==0) state.zone=2;
            if(state.nav==1) { state.storeSelected=state.selected; state.storeMarket=apps.isEmpty(); showScreen(Screen.STORE); }
            if(state.nav==2) { state.row=2; state.key=0; refreshSearch(); showScreen(Screen.SEARCH); }
            if(state.nav==3) { showScreen(Screen.QUICK_SETTINGS); state.quick=0; }
        } else if(app!=null) {
            if(state.zone==2 || state.action==0) open(app.launch);
            else {
                boolean added = !favorites.remove(app.pkg);
                if (added) favorites.add(0,app.pkg);
                notice = app.label + (added ? " added to favorites" : " removed from favorites");
                noticeUntil = SystemClock.uptimeMillis() + 2200;
                handler.removeCallbacks(clearNotice);
                handler.postDelayed(clearNotice, 2200);
                prefs.setFavorites(favorites);
                sortApps.run();
                state.selected=apps.indexOf(app);
                refreshSearch();
                clearBackdropCache();
                updateAppScroll(false);
            }
        }
    }

    private void searchKey(int x,int y,boolean ok) {
        List<App> found=search.matches;
        FocusController.moveSearch(state, found.size(), search.normalized.isEmpty(), x, y);
        if(!ok) return;
        if (state.row==-1) {
            showScreen(Screen.HOME);
        } else if(state.row==0) {
            if(state.result>=found.size()) open(new Intent(Intent.ACTION_VIEW,
                    Uri.parse("https://www.google.com/search?q="+Uri.encode(search.normalized))));
            else {
                App app=found.get(state.result);
                if(app.pkg.equals("com.google.android.youtube.tv")) open(new Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://www.youtube.com/results?search_query="+Uri.encode(search.normalized))).setPackage(app.pkg), app.launch);
                else open(app.launch);
            }
        } else if(state.row==5) {
            if(state.key==0) state.caps=!state.caps;
            if(state.key==1) state.keyboardMode=state.keyboardMode==1 ? 0 : 1;
            if(state.key==2) state.keyboardMode=state.keyboardMode==2 ? 0 : 2;
            if(state.key==3 && search.query.length()<80) search.query+=" ";
            if(state.key==4 && !search.query.isEmpty()) search.query=search.query.substring(0,search.query.length()-1);
            if(state.key==5 && !search.normalized.isEmpty()) state.row=0;
            refreshSearch();
            state.result=0;
        } else if(search.query.length()<80) {
            String letter=String.valueOf(keyboards[state.keyboardMode][state.row-1].charAt(state.key));
            search.query+=state.caps?letter.toUpperCase(Locale.ROOT):letter;
            refreshSearch();
            state.result=0;
        }
    }

    private void settingsKey(int x,int y,boolean ok) {
        if (FocusController.moveSettings(state, x, y)) {
            audio.adjust(x);
            updateVolume();
        }
        if(!ok) return;
        switch(state.quick) {
            case 0: open(new Intent(Settings.ACTION_WIFI_SETTINGS)); break;
            case 1:
                new AlertDialog.Builder(getContext()).setTitle("Region")
                        .setSingleChoiceItems(regions,regionIndex,(dialog,i)-> {
                            regionIndex=i;
                            prefs.setRegion(i);
                            accessibilityChanged();
                            dialog.dismiss();
                            invalidate();
                        }).show();
                break;
            case 2: open(new Intent(Settings.ACTION_LOCALE_SETTINGS)); break;
            case 3: toggleAppearance(); break;
            case 4: open(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); break;
            case 5:
                new AlertDialog.Builder(getContext()).setTitle("Screensaver")
                        .setItems(new String[]{"Preview clock", "System settings"}, (dialog, choice) -> {
                            if (choice == 0) {
                                state.clockReturnScreen = Screen.QUICK_SETTINGS;
                                showScreen(Screen.CLOCK);
                            } else open(new Intent(Settings.ACTION_DREAM_SETTINGS));
                        }).show();
                break;
            case 6: editPlaylist(); break;
            case 7: open(new Intent(Settings.ACTION_SOUND_SETTINGS)); break;
            case 8: new AlertDialog.Builder(getContext()).setTitle("Nava TV")
                    .setMessage("Version 1.3.0").setPositiveButton("OK",null).show(); break;
            case 9: new AlertDialog.Builder(getContext()).setTitle("Power")
                    .setMessage("Use the power button on your TV remote.").setPositiveButton("OK",null).show(); break;
            default: break;
        }
    }

    private void editPlaylist() {
        android.widget.EditText field=new android.widget.EditText(getContext());
        field.setSingleLine(true);
        field.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        field.setHint("https://");
        field.setText(playlist);
        new AlertDialog.Builder(getContext()).setTitle("Save IPTV playlist URL")
                .setMessage("This stores the URL locally. Playback is not available in Nava TV.").setView(field)
                .setNegativeButton("Cancel",null).setPositiveButton("Save",(dialog,which)-> {
                    String value=field.getText().toString().trim();
                    if (!LauncherRules.validPlaylist(value)) {
                        android.widget.Toast.makeText(getContext(),"Enter an HTTP or HTTPS URL",android.widget.Toast.LENGTH_SHORT).show();
                        return;
                    }
                    playlist=value;
                    prefs.setPlaylist(playlist);
                    invalidate();
                }).show();
    }

    private final class HomeScreen {
        private App heroApp, outgoingHero;
        private long heroStarted;

        private void drawNavigation() {
            paint.setShader(new LinearGradient(371,26,729,62,
                    color(theme.dark ? "#B22A2C4B" : "#76FFFFFF"),
                    color(theme.dark ? "#93232541" : "#47FFFFFF"),Shader.TileMode.CLAMP));
            rect(371,26,358,36,18,Color.WHITE);
            paint.setShader(null);
            outline(371,26,358,36,18,color(theme.dark ? "#557F8BC5" : "#B0FFFFFF"),1);
            if (state.zone==0 && state.screen==Screen.HOME) {
                RectF active = animation.movingFocus(0,375 + state.nav*87,30,84,28);
                rect(active.left,active.top,active.width(),active.height(),14,
                        color(theme.dark ? "#74606B9C" : "#AFFAFAFF"));
                outline(active.left,active.top,active.width(),active.height(),14,
                        color(theme.dark ? "#667C8ACB" : "#B4FFFFFF"),1);
            } else {
                rect(375,30,84,28,14,color(theme.dark ? "#74606B9C" : "#AFFAFAFF"));
            }
            for (int i=0; i<tabs.length; i++) {
                float midpoint = 417+i*87;
                int ink = i==(state.zone==0 && state.screen==Screen.HOME ? state.nav : 0) ? fg() : secondary();
                paint.setTypeface(medium);
                paint.setTextSize(12);
                float labelX = midpoint - (paint.measureText(tabs[i])+16)/2 + 16;
                drawNavIcon(i,labelX-16,39,ink);
                text(tabs[i],labelX,48,12,ink,medium);
            }
        }

        private void drawNavIcon(int tab, float x, float y, int color) {
            canvas.save();
            canvas.translate(x,y);
            paint.setColor(color);
            paint.setStrokeWidth(1.05f);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStyle(Paint.Style.STROKE);
            if (tab==0) {
                Path house = new Path();
                house.moveTo(0.7f,5); house.lineTo(5.5f,0.8f); house.lineTo(10.3f,5);
                house.lineTo(10.3f,9.6f); house.lineTo(7,9.6f); house.lineTo(7,6.5f);
                house.lineTo(4,6.5f); house.lineTo(4,9.6f); house.lineTo(.7f,9.6f);
                house.close();
                canvas.drawPath(house,paint);
            } else if (tab==1) {
                canvas.drawRoundRect(1.8f,3.4f,9.2f,9.6f,1,1,paint);
                canvas.drawArc(3.7f,.8f,7.3f,6.4f,180,180,false,paint);
                canvas.drawLine(5.5f,5.2f,5.5f,7.4f,paint);
                canvas.drawLine(4.4f,6.3f,6.6f,6.3f,paint);
            } else if (tab==2) {
                canvas.drawCircle(4.6f,4.5f,3.5f,paint);
                canvas.drawLine(7.2f,7.1f,10.1f,10,paint);
            } else {
                canvas.drawLine(.9f,3,10.1f,3,paint);
                canvas.drawLine(.9f,7.8f,10.1f,7.8f,paint);
                canvas.drawLine(6.6f,1.6f,6.6f,4.4f,paint);
                canvas.drawLine(4,6.4f,4,9.2f,paint);
            }
            paint.setStyle(Paint.Style.FILL);
            canvas.restore();
        }

        private void drawHome() {
            background();
            text("⌁  " + shortDateText, 908, 48, 11, secondary(), medium);
            text(timeText, 997, 49, 14, fg(), medium);
            drawNavigation();
            App app = current();
            if (app != null) {
                if (heroApp == null || !heroApp.pkg.equals(app.pkg)) {
                    outgoingHero = heroApp;
                    heroStarted = SystemClock.uptimeMillis();
                }
                heroApp = app;
                float reveal = outgoingHero == null || state.screen != Screen.HOME ? 1 : animation.progress(heroStarted, 220);
                if (reveal < 1) drawHero(outgoingHero, 1-reveal, -7*reveal);
                else outgoingHero = null;
                drawHero(app, reveal, 9*(1-reveal));
                button("▸  Open", 69, 286, 87, 37, true, state.zone==1 && state.action==0);
                button(favorites.contains(app.pkg) ? "★  Remove favorite" : "☆  Add to favorites",
                        166, 286, 151, 37, false, state.zone==1 && state.action==1);

            } else {
                text(!catalogReady.getAsBoolean() ? "Loading apps…" : "No apps available",69,188,34,fg(),bold);
            }
            text("Apps", 69, 384, 16, fg(), bold);
            text(regions[regionIndex], 115, 384, 11, secondary(), regular);
            canvas.save();
            canvas.clipRect(0, 389, 1100, 536);
            RectF appFocus = state.zone==2 && state.screen==Screen.HOME && !apps.isEmpty()
                    ? animation.movingFocus(2, 64 + state.selected*DesignTokens.APP_PITCH, 394, 108, 108) : null;
            int first = Math.max(0, (int) (animation.appScroll / DesignTokens.APP_PITCH) - 1);
            for (int i = first; i < Math.min(apps.size(), first + 11); i++) {
                float x = 69 + i * DesignTokens.APP_PITCH - animation.appScroll;
                float distance = appFocus == null ? DesignTokens.APP_PITCH : Math.abs(64 + i*DesignTokens.APP_PITCH - appFocus.left);
                float emphasis = Math.max(0, 1 - distance / DesignTokens.APP_PITCH);
                float size = 98 + 10 * emphasis;
                float inset = (98-size)/2f;
                drawCachedTile(apps.get(i), x+inset, 399+inset, size);
                center(shorten(apps.get(i).label, 15), x+49, 518, 12, fg(), medium);
            }
            if (appFocus != null) {
                outline(appFocus.left-animation.appScroll, appFocus.top, appFocus.width(), appFocus.height(),
                        DesignTokens.APP_FOCUS_RADIUS, color(theme.dark ? "#8FA1FF" : "#4857CB"), DesignTokens.APP_FOCUS_STROKE);
            }
            canvas.restore();
            if (SystemClock.uptimeMillis() < noticeUntil && state.screen == Screen.HOME) {
                paint.setTypeface(medium);
                paint.setTextSize(12);
                float width = paint.measureText(notice) + 42;
                rect(550-width/2, 72, width, 28, 14, color(theme.dark ? "#EA222540" : "#EEFFFFFF"));
                center(notice, 550, 90, 12, fg(), medium);
            }
        }

        private void drawHero(App app, float opacity, float offset) {
            if (opacity <= 0) return;
            if (DisplayList.available(canvas) && opacity < 1) {
                drawCachedHero(app, opacity, offset);
                return;
            }
            canvas.save();
            if (opacity < 1) canvas.saveLayerAlpha(38, 66, 1050, 357, Math.round(255*opacity));
            canvas.translate(0, offset);
            drawHeroContent(app);
            if (opacity < 1) canvas.restore();
            canvas.restore();
        }

        private final LinkedHashMap<App, DisplayList> heroNodes = new LinkedHashMap<App, DisplayList>(3, .75f, true) {
            @Override protected boolean removeEldestEntry(Map.Entry<App, DisplayList> eldest) {
                return size() > 2;
            }
        };
        private boolean heroDark;
        private int heroRegion = -1;

        @android.annotation.TargetApi(29)
        private void drawCachedHero(App app, float opacity, float offset) {
            if (heroDark != theme.dark || heroRegion != regionIndex) {
                heroNodes.clear();
                heroDark = theme.dark;
                heroRegion = regionIndex;
            }
            DisplayList node = heroNodes.get(app);
            if (node == null) {
                node = DisplayList.create("Nava hero",1100,360,false);
                Canvas previous = canvas;
                canvas = node.begin();
                drawHeroContent(app);
                node.end();
                canvas = previous;
                heroNodes.put(app, node);
            }
            node.transform(opacity,offset);
            node.draw(canvas);
        }

        private void drawHeroContent(App app) {
            text(category(app), 69, 140, 11, accent(), bold);
            text(shorten(app.label, 31), 66, 188, 46, fg(), bold);
            text(regions[regionIndex] + "  •  TV app", 69, 216, 12, secondary(), regular);
            text(description(app), 69, 242, 13, secondary(), regular);
            drawIcon(app, 774, 98, 218, 58);
        }
    }

    private final class AppsScreen {
        private void drawStore() {
            rect(0,0,1100,619,0,color(theme.dark ? "#EE252642" : "#EAF1F0F9"));
            text("Store",69,68,31,fg(),bold);
            text(apps.size() + " installed apps",166,68,13,secondary(),regular);
            text("Back to Home",956,66,13,secondary(),medium);
            if (apps.isEmpty()) {
                text(!catalogReady.getAsBoolean() ? "Loading apps…" : "No apps available",69,170,26,fg(),bold);
                drawStoreMarket();
                return;
            }
            App app = apps.get(state.storeSelected);
            drawIcon(app,69,101,123,31);
            text(category(app),218,130,11,accent(),bold);
            text(shorten(app.label, 36),216,169,36,fg(),bold);
            text(description(app),218,195,13,secondary(),regular);
            text("Press OK to open",218,220,12,accent(),medium);
            text("Apps",69,269,16,fg(),bold);
            int pageStart = (state.storeSelected / 18) * 18;
            for (int i = pageStart; i < Math.min(apps.size(), pageStart+18); i++) {
                int position = i-pageStart;
                int x = 69 + (position%9)*110;
                int y = 284 + (position/9)*130;
                drawIcon(apps.get(i), x, y, 90, 23);
                center(shorten(apps.get(i).label,13),x+45,y+108,11,fg(),medium);
            }
            int position = state.storeSelected-pageStart;
            if (!state.storeMarket) drawMovingFocus(6,69 + (position%9)*110,284 + (position/9)*130,90,90,23);
            drawStoreMarket();
        }

        private void drawStoreMarket() {
            rect(69,554,138,34,17,color(theme.dark ? "#593E4868" : "#B0FFFFFF"));
            center("Google Play",138,576,12,fg(),medium);
            if (state.storeMarket) drawMovingFocus(7,69,554,138,34,17);
        }
    }

    private final class SearchScreen {
        private void searchPanel(int y, int height) {
            rect(252,y,596,height,18,color(theme.dark ? "#EB262A45" : "#DCEFF1FA"));
            outline(252,y,596,height,18,color(theme.dark ? "#526773AA" : "#B8FFFFFF"),1);
        }

        private float actionKeyX(int index) {
            float x = 263;
            for (int i = 0; i < index; i++) x += keyboardActionWidths[i] + 5.6f;
            return x;
        }

        private void drawSearch() {
            searchPanel(61,55);
            outline(274,82,10,10,5,fg(),1.5f);
            paint.setColor(fg());
            paint.setStrokeWidth(1.5f);
            canvas.drawLine(282,90,286,95,paint);
            text(search.query.isEmpty() ? "Search apps or the web" : shorten(search.query, 48),302,96,19,
                    search.query.isEmpty() ? secondary() : fg(),medium);
            rect(795,80,35,18,5,color(theme.dark ? "#734B5578" : "#ACFFFFFF"));
            center("Back",812.5f,92,8,secondary(),bold);

            searchPanel(125,232);
            text("R E S U L T S",271,148,8,secondary(),bold);
            List<App> found = search.matches;
            int total = search.normalized.isEmpty() ? 0 : found.size() + 1;
            int first = LauncherRules.resultWindow(state.result, total);
            if (total == 0) text("Enter an app name or search term",271,181,13,secondary(),regular);
            else if (found.isEmpty()) text("No matching apps",400,148,10,secondary(),regular);
            else if (total > LauncherRules.RESULTS_VISIBLE)
                text((first + 1) + "–" + Math.min(total, first + LauncherRules.RESULTS_VISIBLE) + " of " + total,
                        754,148,9,secondary(),regular);
            if (state.row==0 && total > 0) {
                RectF selectedResult = animation.movingFocus(3,262,157 + (state.result-first)*48,576,44);
                rect(selectedResult.left,selectedResult.top,selectedResult.width(),selectedResult.height(),12,
                        color(theme.dark ? "#53648EDB" : "#C9FFFFFF"));
                focus(selectedResult.left,selectedResult.top,selectedResult.width(),selectedResult.height(),12);
            }
            for (int i=first; i<Math.min(total, first + LauncherRules.RESULTS_VISIBLE); i++) {
                int y=162+(i-first)*48;
                App app=i<found.size()?found.get(i):null;
                drawSearchBadge(app,y);
                boolean youtube = app!=null && app.pkg.equals("com.google.android.youtube.tv");
                String label = app==null ? "Search the web for “"+search.query+"”"
                        : youtube ? "Search “"+search.query+"” in YouTube" : "Open "+app.label;
                text(shorten(label, 65),344,y+15,14,fg(),bold);
                text(app==null ? "Opens in the browser" : youtube ? "Search inside the app" : "Opens the installed TV app",
                        344,y+29,10,secondary(),regular);
            }

            searchPanel(368,222);
            String[] actions = {"⇧", state.keyboardMode==1 ? "EN" : "РУ", state.keyboardMode==2 ? "ABC" : "#+=", "Space", "⌫", "Done"};
            for (int r=0; r<5; r++) {
                int count=r==4 ? actions.length : 10;
                for (int k=0; k<count; k++) {
                    float x=r==4 ? actionKeyX(k) : 263+k*58.1f;
                    float w=r==4 ? keyboardActionWidths[k] : 52.5f;
                    float y=378+r*41.4f;
                    String label=r==4 ? actions[k] : String.valueOf(keyboards[state.keyboardMode][r].charAt(k));
                    if (state.caps && r<4) label=label.toUpperCase(Locale.ROOT);
                    boolean done=r==4 && k==5;
                    int fill=done ? fg() : color(theme.dark ? "#76444E75" : r==4 ? "#A8FFFFFF" : "#DFFFFFFF");
                    rect(x,y,w,36,9,fill);
                    center(label,x+w/2,y+23,r==4 ? 12 : 15,done ? (theme.dark ? color("#222540") : Color.WHITE) : fg(),bold);
                }
            }
            if (state.row==-1) drawMovingFocus(8,795,80,35,18,5);
            if (state.row>0) {
                float x=state.row==5 ? actionKeyX(state.key) : 263+state.key*58.1f;
                float w=state.row==5 ? keyboardActionWidths[state.key] : 52.5f;
                RectF highlight = animation.movingFocus(4,x,378+(state.row-1)*41.4f,w,36);
                rect(highlight.left,highlight.top,highlight.width(),highlight.height(),9,
                        color(theme.dark ? "#665F79FF" : "#664D60DE"));
                focus(highlight.left,highlight.top,highlight.width(),highlight.height(),9);
            }
        }

        private void drawSearchBadge(App app, int y) {
            if (app==null) {
                    rect(267,y,64,34,8,color("#42AFCB"));
                center("◎",299,y+24,19,Color.WHITE,bold);
                return;
            }
            boolean netflix = app.pkg.equals("com.netflix.ninja");
            boolean youtube = app.pkg.equals("com.google.android.youtube.tv");
            int background = netflix ? color("#141419")
                    : youtube ? Color.WHITE : color(theme.dark ? "#252744" : "#F6F5FC");
            rect(267,y,64,34,8,background);
            if (netflix || youtube) {
                canvas.save();
                canvas.clipRect(281,y,317,y+34);
                drawIcon(app,282,y,34,0);
                canvas.restore();
            } else {
                int width = app.icon.getIntrinsicWidth();
                int height = app.icon.getIntrinsicHeight();
                float scale = width > 0 && height > 0 ? 28f / Math.max(width,height) : 1;
                int iconWidth = width > 0 && height > 0 ? Math.max(1,Math.round(width*scale)) : 28;
                int iconHeight = width > 0 && height > 0 ? Math.max(1,Math.round(height*scale)) : 28;
                int left = 299-iconWidth/2;
                int top = y+17-iconHeight/2;
                app.icon.setBounds(left,top,left+iconWidth,top+iconHeight);
                app.icon.draw(canvas);
            }
        }
    }

    private final class QuickSettingsScreen {
        private String[] quickValues(String networkStatus) {
            return new String[]{networkStatus, regions[regionIndex], "System language",
                    theme.dark ? "Dark" : "Light", "Accessibility", "Preview clock",
                    playlist.isEmpty() ? "URL storage only" : "Saved URL · no player", "TV audio", "Version 1.3.0", "Use TV remote"};
        }

        private void drawSettings() {
            int panelTint = color(theme.dark ? "#FA282843" : "#F6ECE6F3");
            rect(756,18,319,582,24,panelTint);
            if (!theme.dark) {
                paint.setShader(settingsBlue);
                rect(756,18,319,582,24,Color.WHITE);
                paint.setShader(settingsPink);
                rect(756,18,319,582,24,Color.WHITE);
                paint.setShader(null);
            }
            outline(756,18,319,582,24,color(theme.dark ? "#32FFFFFF" : "#D2FFFFFF"),1);
            text(timeText,777,77,44,fg(),light);
            text(longDateText,777,99,12,secondary(),regular);

            String status = networkStatus;
            boolean wifi = status.equals("Connected");
            int tileFill = color(theme.dark ? "#68434D6D" : "#A8FFFFFF");
            for (int i=0; i<tiles.length; i++) {
                rect(777+(i%2)*143,121+(i/2)*64,134,57,15,
                        i==0 && wifi ? color("#4857CB") : tileFill);
            }
            rect(777,455,277,55,15,tileFill);
            RectF highlight = state.quick==10 ? animation.movingFocus(5,777,455,277,55)
                    : animation.movingFocus(5,777+(state.quick%2)*143,121+(state.quick/2)*64,134,57);

            float fillPercent = displayedVolume();
            int percent = volumePercent;
            int track = color(theme.dark ? "#151728" : "#1D202B");
            rect(817,479,182,8,4,track);
            if (fillPercent>0) rect(817,479,182*fillPercent/100f,8,4,color(theme.dark ? "#B1BEFF" : "#F6F7FF"));

            String[] values = quickValues(status);
            for (int i=0; i<tiles.length; i++) {
                int x=777+(i%2)*143, y=121+(i/2)*64;
                boolean connectedTile = i==0 && wifi;
                int main = connectedTile ? Color.WHITE : fg();
                int detail = connectedTile ? color("#ECEFFF") : secondary();
                drawSettingIcon(i,x+11,y+11,main);
                text(tiles[i],x+11,y+37,12,main,bold);
                text(values[i],x+11,y+50,10,detail,regular);
            }
            drawSettingIcon(7,792,477,fg());
            center(Integer.toString(percent),1033,487,11,fg(),bold);
            if (!theme.dark) {
                outline(highlight.left-3,highlight.top-3,highlight.width()+6,highlight.height()+6,
                        18,color("#4857CB"),1.8f);
            }
            outline(highlight.left-.8f,highlight.top-.8f,highlight.width()+1.6f,highlight.height()+1.6f,
                    16,color(theme.dark ? "#A8FFFFFF" : "#D0FFFFFF"),theme.dark ? 1.5f : 1f);
            text("1.3.0",777,576,10,secondary(),regular);
            text("Back to close",982,576,10,secondary(),regular);
        }

        private void drawSettingIcon(int icon, float x, float y, int ink) {
            canvas.save();
            canvas.translate(x,y);
            paint.setColor(ink);
            paint.setStrokeWidth(1.3f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStyle(Paint.Style.STROKE);
            switch (icon) {
                case 0:
                    canvas.drawArc(-1,2,14,14,218,104,false,paint);
                    canvas.drawArc(1.8f,5,11.2f,13.2f,215,110,false,paint);
                    canvas.drawArc(4,8,9,12,215,110,false,paint);
                    canvas.drawPoint(6.5f,11.4f,paint);
                    break;
                case 1:
                    iconPath(3,7,6.5f,12,10,7);
                    canvas.drawArc(2,1,11,10,165,210,false,paint);
                    canvas.drawCircle(6.5f,5.3f,1.4f,paint);
                    break;
                case 2:
                    canvas.drawCircle(6.5f,6.5f,5.9f,paint);
                    canvas.drawOval(4,0.6f,9,12.4f,paint);
                    canvas.drawLine(.8f,6.5f,12.2f,6.5f,paint);
                    break;
                case 3:
                    canvas.drawCircle(6.5f,6.5f,5.8f,paint);
                    paint.setStyle(Paint.Style.FILL);
                    canvas.drawArc(.7f,.7f,12.3f,12.3f,-90,180,true,paint);
                    break;
                case 4:
                    iconPath(2,1,10.8f,7.2f,7.2f,7.7f,9.4f,11.2f,7.6f,12.1f,5.3f,8.6f,2.8f,11,2,1);
                    break;
                case 5:
                    canvas.drawArc(1,0.6f,12.6f,12.2f,25,235,false,paint);
                    canvas.drawArc(4,-1,14,9.9f,38,126,false,paint);
                    break;
                case 6:
                    for (int yLine=3; yLine<=11; yLine+=4) {
                        canvas.drawPoint(1.5f,yLine,paint);
                        canvas.drawLine(4,yLine,12,yLine,paint);
                    }
                    break;
                case 7:
                    iconPath(1,5,3.6f,5,6.6f,2.4f,6.6f,10.6f,3.6f,8,1,8,1,5);
                    canvas.drawArc(4,2.4f,12.2f,10.6f,-50,100,false,paint);
                    break;
                case 8:
                    canvas.drawCircle(6.5f,6.5f,5.9f,paint);
                    canvas.drawPoint(6.5f,3.5f,paint);
                    canvas.drawLine(6.5f,5.5f,6.5f,9.5f,paint);
                    break;
                case 9:
                    canvas.drawArc(1,2,12,12.5f,-51,282,false,paint);
                    canvas.drawLine(6.5f,.8f,6.5f,6.5f,paint);
                    break;
                default: break;
            }
            paint.setStyle(Paint.Style.FILL);
            canvas.restore();
        }

        private void iconPath(float... points) {
            Path path = new Path();
            path.moveTo(points[0],points[1]);
            for (int i=2; i<points.length; i+=2) path.lineTo(points[i],points[i+1]);
            canvas.drawPath(path,paint);
        }
    }

}
