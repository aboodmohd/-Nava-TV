package tv.nava.home;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ResolveInfo;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.media.AudioManager;
import android.net.Uri;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.View;
import android.view.animation.PathInterpolator;
import java.text.SimpleDateFormat;
import java.util.*;

public final class MainActivity extends Activity {
    private final List<App> apps = new ArrayList<>();
    private final List<String> favorites = new ArrayList<>();
    private SharedPreferences prefs;
    private Home home;

    private static final class App {
        final String label, pkg;
        final Drawable icon;
        final Intent launch;
        App(String label, String pkg, Drawable icon, Intent launch) {
            this.label = label;
            this.pkg = pkg;
            this.icon = icon;
            this.launch = launch;
        }
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("nava", MODE_PRIVATE);
        for (String pkg : prefs.getString("favorites", "").split(",")) {
            if (!pkg.isEmpty()) favorites.add(pkg);
        }
        home = new Home();
        setContentView(home);
        getWindow().getDecorView().setSystemUiVisibility(5894);
    }

    @Override protected void onResume() {
        super.onResume();
        apps.clear();
        Set<String> seen = new HashSet<>();
        for (String category : new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
            Intent query = new Intent(Intent.ACTION_MAIN).addCategory(category);
            for (ResolveInfo info : getPackageManager().queryIntentActivities(query, 0)) {
                String pkg = info.activityInfo.packageName;
                if (pkg.equals(getPackageName()) || pkg.equals("com.gathin.tvhome") || !seen.add(pkg)) continue;
                Intent launch = new Intent(Intent.ACTION_MAIN).addCategory(category)
                        .setClassName(pkg, info.activityInfo.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                apps.add(new App(info.loadLabel(getPackageManager()).toString(), pkg,
                        info.loadIcon(getPackageManager()), launch));
            }
        }
        sortApps();
        home.selected = home.clamp(home.selected, apps.size() - 1);
        home.updateAppScroll(false);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        home.showScreen(0);
        home.zone = 2;
        home.invalidate();
    }

    private void sortApps() {
        List<String> preferred = Arrays.asList("com.netflix.ninja", "com.hulu.livingroomplus",
                "com.amazon.amazonvideo.livingroom", "com.disney.disneyplus", "com.wbd.stream",
                "com.peacocktv.peacockandroid", "com.cbs.ott", "com.apple.atve.androidtv.appletv",
                "com.google.android.youtube.tv");
        apps.sort(Comparator.comparingInt((App app) -> {
            int f = favorites.indexOf(app.pkg);
            int p = preferred.indexOf(app.pkg);
            return f >= 0 ? f : p >= 0 ? 100 + p : 200;
        }).thenComparing(app -> app.label, String.CASE_INSENSITIVE_ORDER));
    }

    private void open(Intent intent) {
        try {
            startActivity(intent);
        } catch (android.content.ActivityNotFoundException | SecurityException unavailable) {
            android.widget.Toast.makeText(this, "This action is unavailable on this TV", android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    private final class Home extends View {
        private static final float APP_PITCH = 117f;
        private static final int APP_SCROLL_DURATION_MS = 160;
        private float appScroll;
        private float appScrollTarget;
        private ValueAnimator appScrollAnimator;
        private final PathInterpolator focusEasing = new PathInterpolator(.23f, 1f, .32f, 1f);
        private final RectF focusFrom = new RectF();
        private final RectF focusTarget = new RectF();
        private final RectF focusBounds = new RectF();
        private int focusGroup = -1;
        private long focusStarted;
        private final Paint paint = new Paint(3);
        private final Handler handler = new Handler();
        private final Typeface regular = Typeface.create("sans-serif", Typeface.NORMAL);
        private final Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
        private final Typeface bold = Typeface.create("sans-serif", Typeface.BOLD);
        private final String[] tabs = {"Home", "Store", "Search", "Settings"};
        private final String[] tiles = {"Wi-Fi", "Region", "Language", "Appearance", "Cursor",
                "Screensaver", "Playlist", "Sound", "About", "Power"};
        private final Typeface light = Typeface.create("sans-serif-light", Typeface.NORMAL);
        private final ConnectivityManager connectivity = getSystemService(ConnectivityManager.class);
        private final String[][] keyboards = {
                {"1234567890", "qwertyuiop", "asdfghjkl@", "zxcvbnm-_."},
                {"1234567890", "йцукенгшщз", "фывапролдж", "ячсмитьбю."},
                {"1234567890", "!?@#$%&*+=", "()[]{}<>:/", "ёхъэ;,-_.'"}
        };
        private final int[] keyboardActionWidths = {79,79,79,126,79,105};
        private int keyboardMode;
        private final AudioManager audio = getSystemService(AudioManager.class);
        private static final int VOLUME_POLL_MS = 100;
        private static final int VOLUME_MOTION_MS = 140;
        private int volumePercent;
        private float volumeFrom;
        private long volumeChangedAt;
        private final Runnable volumePoll = this::pollVolume;

        private int readVolumePercent() {
            int max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            if (max == 0 || audio.isStreamMute(AudioManager.STREAM_MUSIC)) return 0;
            return Math.round(100f * audio.getStreamVolume(AudioManager.STREAM_MUSIC) / max);
        }

        private float displayedVolume() {
            float blend = progress(volumeChangedAt, VOLUME_MOTION_MS);
            return volumeFrom + (volumePercent - volumeFrom) * blend;
        }

        private void updateVolume() {
            int next = readVolumePercent();
            if (next == volumePercent) return;
            volumeFrom = displayedVolume();
            volumePercent = next;
            volumeChangedAt = SystemClock.uptimeMillis();
            invalidate();
        }

        private void pollVolume() {
            if (screen != 2 || !isAttachedToWindow() || getWindowVisibility() != VISIBLE) return;
            updateVolume();
            handler.postDelayed(volumePoll,VOLUME_POLL_MS);
        }

        private void watchVolume() {
            handler.removeCallbacks(volumePoll);
            if (screen != 2 || !isAttachedToWindow() || getWindowVisibility() != VISIBLE) return;
            volumeFrom = volumePercent = readVolumePercent();
            volumeChangedAt = 0;
            handler.postDelayed(volumePoll,VOLUME_POLL_MS);
        }

        private final Runnable tick = this::refreshClock;

        private void refreshClock() {
            invalidate();
            handler.postDelayed(tick, 15000);
        }
        private boolean dark = prefs.getBoolean("dark", false);
        private boolean caps;
        private int regionIndex = prefs.getInt("region", 0);
        private final String[] regions = {"United States", "United Arab Emirates", "United Kingdom"};
        private String playlist = prefs.getString("playlist", "");
        private int selected, zone = 2, nav, action, screen, quick, row = 2, key, result;
        private String query = "";
        private Canvas canvas;
        private final Bitmap[] backdrops = new Bitmap[2];
        private final float[] paletteFrom = new float[2];
        private final float[] palette = new float[2];
        private int paletteTarget = -1;
        private long paletteStarted;
        private App heroApp, outgoingHero;
        private long heroStarted, screenStarted, noticeUntil;
        private static final int APPEARANCE_DURATION_MS = 260;
        private Bitmap previousAppearance;
        private long appearanceStarted;
        private String notice = "";
        private int storeSelected;
        private boolean storeMarket;
        private int clockReturnScreen;
        private RenderNode blurred;
        private int blurKey = -1;
        private float scale;

        Home() {
            super(MainActivity.this);
            setFocusableInTouchMode(true);
            requestFocus();
            setContentDescription("Nava TV launcher");
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            handler.post(tick);
            watchVolume();
        }

        @Override protected void onWindowVisibilityChanged(int visibility) {
            super.onWindowVisibilityChanged(visibility);
            watchVolume();
        }

        @Override protected void onDetachedFromWindow() {
            handler.removeCallbacks(tick);
            handler.removeCallbacks(volumePoll);
            updateAppScroll(false);
            super.onDetachedFromWindow();
        }

        private int color(String hex) { return Color.parseColor(hex); }
        private int fg() { return color(dark ? "#F1F1FC" : "#1D202D"); }
        private int secondary() { return color(dark ? "#BCBED9" : "#53576D"); }
        private int accent() { return color(dark ? "#AFB9FF" : "#444EC3"); }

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
            text(s, x - paint.measureText(s)/2, y, size, c, face);
        }

        private void focus(float x, float y, float w, float h, float r) {
            outline(x - 2, y - 2, w + 4, h + 4, r + 2, accent(), 1.8f);
            outline(x, y, w, h, r, color("#BFFFFFFF"), 1);
        }

        private RectF movingFocus(int group, float x, float y, float w, float h) {
            long now = SystemClock.uptimeMillis();
            float fraction = Math.min(1f, (now - focusStarted) / (float) APP_SCROLL_DURATION_MS);
            float eased = focusEasing.getInterpolation(fraction);
            if (fraction == 1f) focusBounds.set(focusTarget);
            else focusBounds.set(
                    focusFrom.left + (focusTarget.left - focusFrom.left) * eased,
                    focusFrom.top + (focusTarget.top - focusFrom.top) * eased,
                    focusFrom.right + (focusTarget.right - focusFrom.right) * eased,
                    focusFrom.bottom + (focusTarget.bottom - focusFrom.bottom) * eased);
            if (group != focusGroup || !ValueAnimator.areAnimatorsEnabled()) {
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
            if (!focusBounds.equals(focusTarget)) postInvalidateOnAnimation();
            return focusBounds;
        }

        private void drawMovingFocus(int group, float x, float y, float w, float h, float radius) {
            RectF bounds = movingFocus(group, x, y, w, h);
            focus(bounds.left, bounds.top, bounds.width(), bounds.height(), radius);
        }

        private App current() { return apps.isEmpty() ? null : apps.get(Math.min(selected, apps.size()-1)); }
        private String clock(String pattern) {
            return new SimpleDateFormat(pattern, Locale.US).format(new Date());
        }

        @Override protected void onDraw(Canvas target) {
            canvas = target;
            scale = Math.min(getWidth()/1100f, getHeight()/619f);
            target.drawColor(color(dark ? "#17182A" : "#E7E4F5"));
            target.save();
            target.translate((getWidth()-1100*scale)/2, (getHeight()-619*scale)/2);
            target.scale(scale, scale);
            target.clipRect(0, 0, 1100, 619);
            if (screen == 1 && android.os.Build.VERSION.SDK_INT >= 31 && canvas.isHardwareAccelerated()) {
                int frameKey = Objects.hash(selected, dark, favorites, regionIndex, apps.size());
                if (blurred == null || blurKey != frameKey) {
                    blurred = new RenderNode("Search backdrop");
                    blurred.setPosition(0, 0, 1100, 619);
                    canvas = blurred.beginRecording();
                    drawHome();
                    blurred.endRecording();
                    blurred.setRenderEffect(RenderEffect.createBlurEffect(12, 12, Shader.TileMode.CLAMP));
                    canvas = target;
                    blurKey = frameKey;
                }
                canvas.drawRenderNode(blurred);
            } else if (screen != 4) {
                drawHome();
            }
            float entrance = progress(screenStarted, 190);
            if (screen == 1) {
                rect(0,0,1100,619,0,color(dark ? "#660D1027" : "#44535567"));
                canvas.save();
                canvas.translate(0, 13 * (1 - entrance));
                drawSearch();
                canvas.restore();
            }
            if (screen == 2) {
                canvas.save();
                canvas.translate(344 * (1 - entrance), 0);
                drawSettings();
                canvas.restore();
            }
            if (screen == 3) drawStore();
            if (screen == 4) drawIdleClock();
            drawAppearanceTransition();
            target.restore();
        }

        private void drawAppearanceTransition() {
            if (previousAppearance == null) return;
            float elapsed = (SystemClock.uptimeMillis() - appearanceStarted) / (float) APPEARANCE_DURATION_MS;
            if (elapsed >= 1 || !ValueAnimator.areAnimatorsEnabled()) {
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
            if (ValueAnimator.areAnimatorsEnabled()) {
                Bitmap snapshot = Bitmap.createBitmap(1100, 619, Bitmap.Config.ARGB_8888);
                Canvas savedCanvas = canvas;
                canvas = new Canvas(snapshot);
                drawHome();
                drawSettings();
                drawAppearanceTransition();
                canvas = savedCanvas;
                previousAppearance = snapshot;
                appearanceStarted = SystemClock.uptimeMillis();
            }
            dark = !dark;
            prefs.edit().putBoolean("dark",dark).apply();
            int next = dark ? 1 : 0;
            Arrays.fill(palette, 0);
            palette[next] = 1;
            System.arraycopy(palette, 0, paletteFrom, 0, palette.length);
            paletteTarget = next;
            paletteStarted = 0;
        }

        private float progress(long started, int duration) {
            if (!ValueAnimator.areAnimatorsEnabled()) return 1;
            float elapsed = Math.min(1f, (SystemClock.uptimeMillis() - started) / (float) duration);
            if (elapsed < 1) postInvalidateOnAnimation();
            return focusEasing.getInterpolation(elapsed);
        }

        private void showScreen(int next) {
            screen = next;
            previousAppearance = null;
            screenStarted = SystemClock.uptimeMillis();
            watchVolume();
            focusGroup = -1;
            invalidate();
        }

        private void background() {
            int next = dark || screen == 4 ? 1 : 0;
            if (paletteTarget == -1) palette[next] = 1;
            if (next != paletteTarget) {
                System.arraycopy(palette, 0, paletteFrom, 0, palette.length);
                paletteTarget = next;
                paletteStarted = SystemClock.uptimeMillis();
            }
            float blend = progress(paletteStarted, 280);
            float total = 0;
            for (int i = 0; i < palette.length; i++) {
                float weight = paletteFrom[i] * (1 - blend) + (i == paletteTarget ? blend : 0);
                palette[i] = weight;
                if (weight <= 0) continue;
                total += weight;
                Bitmap image = backdrop(i);
                paint.setColor(Color.WHITE);
                paint.setAlpha(Math.round(255 * weight / total));
                canvas.drawBitmap(image, null, new Rect(0,0,1100,619), paint);
            }
            paint.setAlpha(255);
        }

        private Bitmap backdrop(int key) {
            Bitmap backdrop = backdrops[key];
            if (backdrop != null) return backdrop;
            if (key == 0) {
                try (java.io.InputStream image = getAssets().open("background.png")) {
                    backdrop = BitmapFactory.decodeStream(image);
                    if (backdrop != null) {
                        backdrops[key] = backdrop;
                        return backdrop;
                    }
                } catch (java.io.IOException unavailable) {
                    android.util.Log.w("NavaTV", "Could not load wallpaper", unavailable);
                }
            }
            boolean night = key == 1;
            Canvas target = canvas;
            backdrop = Bitmap.createBitmap(1100, 619, Bitmap.Config.ARGB_8888);
            canvas = new Canvas(backdrop);
            backdrops[key] = backdrop;
            paint.setShader(new LinearGradient(0, 580, 1100, 25,
                    night ? new int[]{color("#363D70"), color("#292543"), color("#603C5E")}
                         : new int[]{color("#D9E3F9"), color("#E3D9EF"), color("#F1D897")},
                    null, Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, 1100, 619, paint);
            paint.setShader(new RadialGradient(965, 584, 545,
                    night ? color("#445B3D6C") : color("#E6FFF0D9"), Color.TRANSPARENT, Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, 1100, 619, paint);
            paint.setShader(null);
            Path silk = new Path();
            silk.moveTo(-10, 370);
            silk.cubicTo(300, 335, 470, 508, 1120, 366);
            silk.lineTo(1120, 520);
            silk.cubicTo(780, 548, 360, 437, -10, 472);
            silk.close();
            paint.setColor(color(night ? "#205A80DE" : "#35FFFFFF"));
            canvas.drawPath(silk, paint);
            curve(-12, 370, 265, 335, 540, 502, 1120, 366, night);
            curve(-10, 472, 382, 414, 624, 470, 1120, 250, night);
            curve(370, 209, 680, -155, 686, 230, 1110, 178, night);
            curve(600, 530, 764, 309, 796, 201, 1124, 253, night);
            canvas = target;
            return backdrop;
        }

        private void curve(float x, float y, float a, float b, float c, float d, float endX, float endY, boolean night) {
            Path line = new Path();
            line.moveTo(x,y);
            line.cubicTo(a,b,c,d,endX,endY);
            paint.setColor(color(night ? "#467D8BC9" : "#ACFFFFFF"));
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2);
            canvas.drawPath(line, paint);
            paint.setStyle(Paint.Style.FILL);
        }

        private void drawNavigation() {
            paint.setShader(new LinearGradient(371,26,729,62,
                    color(dark ? "#B22A2C4B" : "#76FFFFFF"),
                    color(dark ? "#93232541" : "#47FFFFFF"),Shader.TileMode.CLAMP));
            rect(371,26,358,36,18,Color.WHITE);
            paint.setShader(null);
            outline(371,26,358,36,18,color(dark ? "#557F8BC5" : "#B0FFFFFF"),1);
            if (zone==0 && screen==0) {
                RectF active = movingFocus(0,375 + nav*87,30,84,28);
                rect(active.left,active.top,active.width(),active.height(),14,
                        color(dark ? "#74606B9C" : "#AFFAFAFF"));
                outline(active.left,active.top,active.width(),active.height(),14,
                        color(dark ? "#667C8ACB" : "#B4FFFFFF"),1);
            } else {
                rect(375,30,84,28,14,color(dark ? "#74606B9C" : "#AFFAFAFF"));
            }
            for (int i=0; i<tabs.length; i++) {
                float midpoint = 417+i*87;
                int ink = i==(zone==0 && screen==0 ? nav : 0) ? fg() : secondary();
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
            text("⌁  " + clock("EEE, MMM d"), 908, 48, 11, secondary(), medium);
            text(clock("HH:mm"), 997, 49, 14, fg(), medium);
            drawNavigation();
            App app = current();
            if (app != null) {
                if (heroApp == null || !heroApp.pkg.equals(app.pkg)) {
                    outgoingHero = heroApp;
                    heroStarted = SystemClock.uptimeMillis();
                }
                heroApp = app;
                float reveal = outgoingHero == null ? 1 : progress(heroStarted, 220);
                if (reveal < 1) drawHero(outgoingHero, 1-reveal, -7*reveal);
                drawHero(app, reveal, 9*(1-reveal));
                button("▸  Open", 69, 286, 87, 37, true, zone==1 && action==0);
                button(favorites.contains(app.pkg) ? "★  Remove favorite" : "☆  Add to favorites",
                        166, 286, 151, 37, false, zone==1 && action==1);

            }
            text("Apps", 69, 384, 16, fg(), bold);
            text(regions[regionIndex], 115, 384, 11, secondary(), regular);
            canvas.save();
            canvas.clipRect(0, 389, 1100, 536);
            RectF appFocus = zone==2 && screen==0 && !apps.isEmpty()
                    ? movingFocus(2, 64 + selected*APP_PITCH, 394, 108, 108) : null;
            int first = Math.max(0, (int) (appScroll / APP_PITCH) - 1);
            for (int i = first; i < Math.min(apps.size(), first + 11); i++) {
                float x = 69 + i * APP_PITCH - appScroll;
                float distance = appFocus == null ? APP_PITCH : Math.abs(64 + i*APP_PITCH - appFocus.left);
                float emphasis = Math.max(0, 1 - distance / APP_PITCH);
                float size = 98 + 10 * emphasis;
                float inset = (98-size)/2f;
                drawIcon(apps.get(i), x+inset, 399+inset, size, 25 + 4*emphasis);
                center(shorten(apps.get(i).label, 15), x+49, 518, 12, fg(), medium);
            }
            if (appFocus != null) {
                outline(appFocus.left-appScroll, appFocus.top, appFocus.width(), appFocus.height(),
                        29, color(dark ? "#8FA1FF" : "#4857CB"), 1.5f);
            }
            canvas.restore();
            if (SystemClock.uptimeMillis() < noticeUntil && screen == 0) {
                paint.setTypeface(medium);
                paint.setTextSize(12);
                float width = paint.measureText(notice) + 42;
                rect(550-width/2, 72, width, 28, 14, color(dark ? "#EA222540" : "#EEFFFFFF"));
                center(notice, 550, 90, 12, fg(), medium);
            }
        }

        private void drawHero(App app, float opacity, float offset) {
            if (opacity <= 0) return;
            canvas.save();
            if (opacity < 1) canvas.saveLayerAlpha(38, 66, 1050, 357, Math.round(255*opacity));
            canvas.translate(0, offset);
            text(category(app), 69, 140, 11, accent(), bold);
            text(shorten(app.label, 31), 66, 188, 46, fg(), bold);
            text(regions[regionIndex] + "  •  TV app", 69, 216, 12, secondary(), regular);
            text(description(app), 69, 242, 13, secondary(), regular);
            drawIcon(app, 774, 98, 218, 58);
            if (opacity < 1) canvas.restore();
            canvas.restore();
        }

        private void drawStore() {
            rect(0,0,1100,619,0,color(dark ? "#EE252642" : "#EAF1F0F9"));
            text("Store",69,68,31,fg(),bold);
            text(apps.size() + " installed apps",166,68,13,secondary(),regular);
            text("Back to Home",956,66,13,secondary(),medium);
            if (apps.isEmpty()) return;
            App app = apps.get(Math.min(storeSelected, apps.size()-1));
            drawIcon(app,69,101,123,31);
            text(category(app),218,130,11,accent(),bold);
            text(shorten(app.label, 36),216,169,36,fg(),bold);
            text(description(app),218,195,13,secondary(),regular);
            text("Press OK to open",218,220,12,accent(),medium);
            text("Apps",69,269,16,fg(),bold);
            int pageStart = (storeSelected / 18) * 18;
            for (int i = pageStart; i < Math.min(apps.size(), pageStart+18); i++) {
                int position = i-pageStart;
                int x = 69 + (position%9)*110;
                int y = 284 + (position/9)*130;
                drawIcon(apps.get(i), x, y, 90, 23);
                center(shorten(apps.get(i).label,13),x+45,y+108,11,fg(),medium);
            }
            int position = storeSelected-pageStart;
            if (!storeMarket) drawMovingFocus(6,69 + (position%9)*110,284 + (position/9)*130,90,90,23);
            rect(69,554,138,34,17,color(dark ? "#593E4868" : "#B0FFFFFF"));
            center("Google Play",138,576,12,fg(),medium);
            if (storeMarket) drawMovingFocus(7,69,554,138,34,17);
        }

        private void drawIdleClock() {
            background();
            text(clock("HH:mm"), 78, 500, 112, Color.WHITE, regular);
            text(clock("EEEE, MMMM d"), 84, 548, 21, color("#CFD2EB"), medium);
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

        private void drawIcon(App app, float x, float y, float size, float radius) {
            paint.setShadowLayer(size/10f, 0, size/15f, 0x40000000);
            rect(x,y,size,size,radius,color(dark ? "#252744" : "#F6F5FC"));
            paint.clearShadowLayer();
            canvas.save();
            Path clip = new Path();
            clip.addRoundRect(x,y,x+size,y+size,radius,radius,Path.Direction.CW);
            canvas.clipPath(clip);
            if (app.pkg.equals("com.netflix.ninja")) {
                rect(x,y,size,size,radius,color("#141419"));
                center("N", x+size/2f, y+size*.78f, size*.78f, color("#E50914"), bold);
            } else if (app.pkg.equals("com.google.android.youtube.tv")) {
                rect(x,y,size,size,radius,Color.WHITE);
                rect(x+size*.14f,y+size*.25f,size*.72f,size*.5f,size*.14f,color("#FF0033"));
                Path play = new Path();
                play.moveTo(x+size*.43f,y+size*.36f);
                play.lineTo(x+size*.43f,y+size*.64f);
                play.lineTo(x+size*.65f,y+size*.5f);
                play.close();
                paint.setColor(Color.WHITE);
                canvas.drawPath(play,paint);
            } else {
                app.icon.setBounds((int)(x+size*.1f),(int)(y+size*.1f),
                        (int)(x+size*.9f),(int)(y+size*.9f));
                app.icon.draw(canvas);
            }
            canvas.restore();
        }

        private void button(String label, float x, float y, float w, float h, boolean primary, boolean active) {
            rect(x,y,w,h,h/2, primary ? fg() : color(dark ? "#7034354E" : "#85FFFFFF"));
            if (!primary) outline(x,y,w,h,h/2,color(dark ? "#37626D94" : "#B8FFFFFF"),1);
            center(label,x+w/2,y+h/2+4,12,primary ? (dark ? color("#202134") : Color.WHITE) : fg(),bold);
            if (active && screen==0) drawMovingFocus(1,x,y,w,h,h/2);
        }

        private List<App> matches() {
            List<App> found = new ArrayList<>();
            String term = query.toLowerCase(Locale.ROOT);
            if (!term.trim().isEmpty()) {
                for (App app : apps) if (app.label.toLowerCase(Locale.ROOT).contains(term) && found.size()<3) found.add(app);
                for (App app : apps) {
                    if (found.size() == 3) break;
                    if (!found.contains(app) && category(app).equals("MOVIES & TV")) found.add(app);
                }
            }
            return found;
        }

        private void searchPanel(int y, int height) {
            rect(252,y,596,height,18,color(dark ? "#EB262A45" : "#DCEFF1FA"));
            outline(252,y,596,height,18,color(dark ? "#526773AA" : "#B8FFFFFF"),1);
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
            text(query.isEmpty() ? "Search apps or the web" : shorten(query, 48),302,96,19,
                    query.isEmpty() ? secondary() : fg(),medium);
            rect(795,80,35,18,5,color(dark ? "#734B5578" : "#ACFFFFFF"));
            center("Back",812.5f,92,8,secondary(),bold);

            searchPanel(125,232);
            text("R E S U L T S",271,148,8,secondary(),bold);
            List<App> found = matches();
            if (query.trim().isEmpty()) text("Enter an app name or search term",271,181,13,secondary(),regular);
            if (row==0 && !query.trim().isEmpty()) {
                RectF selectedResult = movingFocus(3,262,157 + result*48,576,44);
                rect(selectedResult.left,selectedResult.top,selectedResult.width(),selectedResult.height(),12,
                        color(dark ? "#53648EDB" : "#C9FFFFFF"));
                focus(selectedResult.left,selectedResult.top,selectedResult.width(),selectedResult.height(),12);
            }
            for (int i=0; i<found.size() + (query.trim().isEmpty() ? 0 : 1); i++) {
                int y=162+i*48;
                App app=i<found.size()?found.get(i):null;
                drawSearchBadge(app,y);
                boolean youtube = app!=null && app.pkg.equals("com.google.android.youtube.tv");
                String label = app==null ? "Search the web for “"+query+"”"
                        : youtube ? "Search “"+query+"” in YouTube" : "Open "+app.label;
                text(shorten(label, 65),344,y+15,14,fg(),bold);
                text(app==null ? "Opens in the browser" : youtube ? "Search inside the app" : "Opens the installed TV app",
                        344,y+29,10,secondary(),regular);
            }

            searchPanel(368,222);
            String[] actions = {"⇧", keyboardMode==1 ? "EN" : "РУ", keyboardMode==2 ? "ABC" : "#+=", "Space", "⌫", "Done"};
            for (int r=0; r<5; r++) {
                int count=r==4 ? actions.length : 10;
                for (int k=0; k<count; k++) {
                    float x=r==4 ? actionKeyX(k) : 263+k*58.1f;
                    float w=r==4 ? keyboardActionWidths[k] : 52.5f;
                    float y=378+r*41.4f;
                    String label=r==4 ? actions[k] : String.valueOf(keyboards[keyboardMode][r].charAt(k));
                    if (caps && r<4) label=label.toUpperCase(Locale.ROOT);
                    boolean done=r==4 && k==5;
                    int fill=done ? fg() : color(dark ? "#76444E75" : r==4 ? "#A8FFFFFF" : "#DFFFFFFF");
                    rect(x,y,w,36,9,fill);
                    center(label,x+w/2,y+23,r==4 ? 12 : 15,done ? (dark ? color("#222540") : Color.WHITE) : fg(),bold);
                }
            }
            if (row==-1) drawMovingFocus(8,795,80,35,18,5);
            if (row>0) {
                float x=row==5 ? actionKeyX(key) : 263+key*58.1f;
                float w=row==5 ? keyboardActionWidths[key] : 52.5f;
                RectF highlight = movingFocus(4,x,378+(row-1)*41.4f,w,36);
                rect(highlight.left,highlight.top,highlight.width(),highlight.height(),9,
                        color(dark ? "#665F79FF" : "#664D60DE"));
                focus(highlight.left,highlight.top,highlight.width(),highlight.height(),9);
            }
        }

        private void drawSearchBadge(App app, int y) {
            if (app==null) {
                paint.setShader(new LinearGradient(267,y,331,y+34,color("#71DBEA"),color("#2BA4C9"),Shader.TileMode.CLAMP));
                rect(267,y,64,34,8,Color.WHITE);
                paint.setShader(null);
                center("◎",299,y+24,19,Color.WHITE,bold);
                return;
            }
            boolean netflix = app.pkg.equals("com.netflix.ninja");
            boolean youtube = app.pkg.equals("com.google.android.youtube.tv");
            int background = netflix ? color("#141419")
                    : youtube ? Color.WHITE : color(dark ? "#252744" : "#F6F5FC");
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

        private String networkStatus() {
            NetworkCapabilities network = connectivity.getNetworkCapabilities(connectivity.getActiveNetwork());
            if (network == null) return "Disconnected";
            if (network.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return "Connected";
            if (network.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return "Ethernet";
            return "Network settings";
        }

        private String[] quickValues(String networkStatus) {
            return new String[]{networkStatus, regions[regionIndex], "System language",
                    dark ? "Dark" : "Light", "Accessibility", "Preview clock",
                    playlist.isEmpty() ? "Add IPTV URL" : "IPTV configured", "TV audio", "Version 1.2.1", "Power options"};
        }

        private void drawSettings() {
            int panelTint = color(dark ? "#FA282843" : "#F6ECE6F3");
            rect(756,18,319,582,24,panelTint);
            if (!dark) {
                paint.setShader(new RadialGradient(819,247,200,
                        new int[]{color("#C78DD3F9"),color("#648FCBFE"),Color.TRANSPARENT},
                        new float[]{0,.53f,1},Shader.TileMode.CLAMP));
                rect(756,18,319,582,24,Color.WHITE);
                paint.setShader(new RadialGradient(1080,390,145,color("#66F7A5CC"),
                        Color.TRANSPARENT,Shader.TileMode.CLAMP));
                rect(756,18,319,582,24,Color.WHITE);
                paint.setShader(null);
            }
            outline(756,18,319,582,24,color(dark ? "#32FFFFFF" : "#D2FFFFFF"),1);
            text(clock("HH:mm"),777,77,44,fg(),light);
            text(clock("EEEE, MMMM d"),777,99,12,secondary(),regular);

            String status = networkStatus();
            boolean wifi = status.equals("Connected");
            int tileFill = color(dark ? "#68434D6D" : "#A8FFFFFF");
            for (int i=0; i<tiles.length; i++) {
                rect(777+(i%2)*143,121+(i/2)*64,134,57,15,
                        i==0 && wifi ? color("#4857CB") : tileFill);
            }
            rect(777,455,277,55,15,tileFill);
            RectF highlight = quick==10 ? movingFocus(5,777,455,277,55)
                    : movingFocus(5,777+(quick%2)*143,121+(quick/2)*64,134,57);

            float fillPercent = displayedVolume();
            int percent = volumePercent;
            int track = color(dark ? "#151728" : "#1D202B");
            rect(817,479,182,8,4,track);
            if (fillPercent>0) rect(817,479,182*fillPercent/100f,8,4,color(dark ? "#B1BEFF" : "#F6F7FF"));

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
            if (!dark) {
                outline(highlight.left-3,highlight.top-3,highlight.width()+6,highlight.height()+6,
                        18,color("#4857CB"),1.8f);
            }
            outline(highlight.left-.8f,highlight.top-.8f,highlight.width()+1.6f,highlight.height()+1.6f,
                    16,color(dark ? "#A8FFFFFF" : "#D0FFFFFF"),dark ? 1.5f : 1f);
            text("1.2.1",777,576,10,secondary(),regular);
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

        boolean handle(int code) {
            if (code==KeyEvent.KEYCODE_BACK) {
                if (screen == 4) showScreen(clockReturnScreen);
                else if (screen != 0) showScreen(0);
                else zone=2;
            } else {
                int x = code==KeyEvent.KEYCODE_DPAD_LEFT ? -1 : code==KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : 0;
                int y = code==KeyEvent.KEYCODE_DPAD_UP ? -1 : code==KeyEvent.KEYCODE_DPAD_DOWN ? 1 : 0;
                boolean ok=code==KeyEvent.KEYCODE_DPAD_CENTER || code==KeyEvent.KEYCODE_ENTER || code==KeyEvent.KEYCODE_BUTTON_A;
                if(x==0 && y==0 && !ok) return false;
                if(screen==1) searchKey(x,y,ok);
                else if(screen==2) settingsKey(x,y,ok);
                else if(screen==3) {
                    if (ok && storeMarket) {
                        open(new Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=video&c=apps")));
                    } else if (ok && !apps.isEmpty()) {
                        open(apps.get(storeSelected).launch);
                    } else if (storeMarket) {
                        if (y < 0) storeMarket = false;
                    } else if (y > 0 && storeSelected + 9 >= apps.size()) {
                        storeMarket = true;
                    } else {
                        int before = storeSelected;
                        storeSelected = clamp(storeSelected + x + 9*y, apps.size()-1);
                        if (before / 18 != storeSelected / 18) focusGroup = -1;
                    }
                } else if (screen==4) showScreen(clockReturnScreen);
                else homeKey(x,y,ok);
            }
            invalidate();
            return true;
        }

        private int clamp(int value,int max) { return Math.max(0,Math.min(value,max)); }

        private void updateAppScroll(boolean animate) {
            float target = Math.max(0, selected - 7) * APP_PITCH;
            if (animate && target == appScrollTarget) return;
            appScrollTarget = target;
            if (appScrollAnimator != null) appScrollAnimator.cancel();
            if (!animate || !ValueAnimator.areAnimatorsEnabled() || target == appScroll) {
                appScroll = target;
                invalidate();
                return;
            }
            appScrollAnimator = ValueAnimator.ofFloat(appScroll, target);
            appScrollAnimator.setDuration(APP_SCROLL_DURATION_MS);
            appScrollAnimator.setInterpolator(focusEasing);
            appScrollAnimator.addUpdateListener(animation -> {
                appScroll = (float) animation.getAnimatedValue();
                invalidate();
            });
            appScrollAnimator.start();
        }

        private void homeKey(int x,int y,boolean ok) {
            if(y!=0) {
                zone=clamp(zone+y,2);
                if(zone==1) action=0;
            }
            if(x!=0) {
                if(zone==0) nav=clamp(nav+x,3);
                if(zone==1) action=clamp(action+x,1);
                if (zone == 2) {
                    selected = clamp(selected + x, apps.size() - 1);
                    updateAppScroll(true);
                }
            }
            if(!ok) return;
            App app=current();
            if(zone==0) {
                if(nav==0) zone=2;
                if(nav==1) { storeSelected=selected; storeMarket=false; showScreen(3); }
                if(nav==2) { showScreen(1); row=2; key=0; }
                if(nav==3) { showScreen(2); quick=0; }
            } else if(app!=null) {
                if(zone==2 || action==0) open(app.launch);
                else {
                    boolean added = !favorites.remove(app.pkg);
                    if (added) favorites.add(0,app.pkg);
                    notice = app.label + (added ? " added to favorites" : " removed from favorites");
                    noticeUntil = SystemClock.uptimeMillis() + 2200;
                    handler.postDelayed(this::invalidate, 2200);
                    prefs.edit().putString("favorites",String.join(",",favorites)).apply();
                    sortApps();
                    selected=apps.indexOf(app);
                    updateAppScroll(false);
                }
            }
        }

        private void searchKey(int x,int y,boolean ok) {
            List<App> found=matches();
            if(y!=0) {
                if (row==0 && y==1 && result<found.size()) result++;
                else if (row==0 && y==-1 && result>0) result--;
                else {
                    row=Math.max(-1,Math.min(5,row+y));
                    if (row==0 && query.trim().isEmpty()) row+=y;
                    if (row==0) result=y<0 ? found.size() : 0;
                }
            }
            key=clamp(key+x,row==5?5:9);
            if(!ok) return;
            if (row==-1) {
                showScreen(0);
            } else if(row==0) {
                if(result>=found.size()) open(new Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://www.google.com/search?q="+Uri.encode(query))));
                else {
                    App app=found.get(result);
                    if(app.pkg.equals("com.google.android.youtube.tv")) open(new Intent(Intent.ACTION_VIEW,
                            Uri.parse("https://www.youtube.com/results?search_query="+Uri.encode(query))).setPackage(app.pkg));
                    else open(app.launch);
                }
            } else if(row==5) {
                if(key==0) caps=!caps;
                if(key==1) keyboardMode=keyboardMode==1 ? 0 : 1;
                if(key==2) keyboardMode=keyboardMode==2 ? 0 : 2;
                if(key==3 && query.length()<80) query+=" ";
                if(key==4 && !query.isEmpty()) query=query.substring(0,query.length()-1);
                if(key==5 && !query.trim().isEmpty()) row=0;
                result=0;
            } else if(query.length()<80) {
                String letter=String.valueOf(keyboards[keyboardMode][row-1].charAt(key));
                query+=caps?letter.toUpperCase(Locale.ROOT):letter;
                result=0;
            }
        }

        private void settingsKey(int x,int y,boolean ok) {
            if(y!=0) quick=clamp(quick+2*y,10);
            if(x!=0 && quick==10) {
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC,x,0);
                updateVolume();
            }
            else if(x!=0) quick=(quick/2)*2+clamp(quick%2+x,1);
            if(!ok) return;
            switch(quick) {
                case 0: open(new Intent(Settings.ACTION_WIFI_SETTINGS)); break;
                case 1:
                    new AlertDialog.Builder(MainActivity.this).setTitle("Region")
                            .setSingleChoiceItems(regions,regionIndex,(dialog,i)-> {
                                regionIndex=i;
                                prefs.edit().putInt("region",i).apply();
                                dialog.dismiss();
                                invalidate();
                            }).show();
                    break;
                case 2: open(new Intent(Settings.ACTION_LOCALE_SETTINGS)); break;
                case 3: toggleAppearance(); break;
                case 4: open(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); break;
                case 5:
                    new AlertDialog.Builder(MainActivity.this).setTitle("Screensaver")
                            .setItems(new String[]{"Preview clock", "System settings"}, (dialog, choice) -> {
                                if (choice == 0) {
                                    clockReturnScreen = 2;
                                    showScreen(4);
                                } else open(new Intent(Settings.ACTION_DREAM_SETTINGS));
                            }).show();
                    break;
                case 6: editPlaylist(); break;
                case 7: open(new Intent(Settings.ACTION_SOUND_SETTINGS)); break;
                case 8: new AlertDialog.Builder(MainActivity.this).setTitle("Nava TV")
                        .setMessage("Version 1.2.1").setPositiveButton("OK",null).show(); break;
                case 9: new AlertDialog.Builder(MainActivity.this).setTitle("Power")
                        .setMessage("Use the power button on your TV remote.").setPositiveButton("OK",null).show(); break;
                default: break;
            }
        }

        private void editPlaylist() {
            android.widget.EditText field=new android.widget.EditText(MainActivity.this);
            field.setSingleLine(true);
            field.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
            field.setHint("https://");
            field.setText(playlist);
            new AlertDialog.Builder(MainActivity.this).setTitle("IPTV playlist").setView(field)
                    .setNegativeButton("Cancel",null).setPositiveButton("Save",(dialog,which)-> {
                        String value=field.getText().toString().trim();
                        String scheme=Uri.parse(value).getScheme();
                        if(!value.isEmpty() && !("https".equals(scheme) || "http".equals(scheme))) {
                            android.widget.Toast.makeText(MainActivity.this,"Enter an HTTP or HTTPS URL",android.widget.Toast.LENGTH_SHORT).show();
                            return;
                        }
                        playlist=value;
                        prefs.edit().putString("playlist",playlist).apply();
                        invalidate();
                    }).show();
        }
    }

    @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (home.handle(keyCode)) return true;
        return super.onKeyDown(keyCode,event);
    }

    @Override public void onBackPressed() { home.handle(KeyEvent.KEYCODE_BACK); }
}
