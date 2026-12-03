package tv.nava.home;

import android.content.Context;
import android.graphics.*;
import android.util.Log;
import java.util.HashMap;
import java.util.Map;

/** Appearance and wallpaper generation, isolated from rendering and disk access during draws. */
final class ThemeManager {
    boolean dark;
    private final Map<String, Integer> colors = new HashMap<>();

    ThemeManager(boolean dark) { this.dark = dark; }

    int color(String hex) {
        Integer cached = colors.get(hex);
        if (cached != null) return cached;
        int parsed = Color.parseColor(hex);
        colors.put(hex, parsed);
        return parsed;
    }
    int fg() { return color(dark ? "#F1F1FC" : "#1D202D"); }
    int secondary() { return color(dark ? "#BCBED9" : "#53576D"); }
    int accent() { return color(dark ? "#AFB9FF" : "#444EC3"); }

    static Bitmap loadLightWallpaper(Context context) {
        try (java.io.InputStream image = context.getAssets().open("background.png")) {
            Bitmap source = BitmapFactory.decodeStream(image);
            if (source == null || (source.getWidth() <= 1100 && source.getHeight() <= 619)) return source;
            float scale = Math.min(1100f / source.getWidth(), 619f / source.getHeight());
            Bitmap scaled = Bitmap.createScaledBitmap(source, Math.round(source.getWidth() * scale),
                    Math.round(source.getHeight() * scale), true);
            if (scaled != source) source.recycle();
            return scaled;
        } catch (java.io.IOException | RuntimeException unavailable) {
            Log.w("NavaTV", "Could not load wallpaper", unavailable);
            return null;
        }
    }

    static Bitmap makeBackdrop(boolean night) {
        Bitmap backdrop = Bitmap.createBitmap(1100, 619, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(backdrop);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setShader(new LinearGradient(0, 580, 1100, 25,
                night ? new int[]{Color.parseColor("#363D70"), Color.parseColor("#292543"), Color.parseColor("#603C5E")}
                     : new int[]{Color.parseColor("#D9E3F9"), Color.parseColor("#E3D9EF"), Color.parseColor("#F1D897")},
                null, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, 1100, 619, paint);
        paint.setShader(new RadialGradient(965, 584, 545,
                night ? Color.parseColor("#445B3D6C") : Color.parseColor("#E6FFF0D9"), Color.TRANSPARENT, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, 1100, 619, paint);
        paint.setShader(null);
        Path silk = new Path();
        silk.moveTo(-10, 370);
        silk.cubicTo(300, 335, 470, 508, 1120, 366);
        silk.lineTo(1120, 520);
        silk.cubicTo(780, 548, 360, 437, -10, 472);
        silk.close();
        paint.setColor(Color.parseColor(night ? "#205A80DE" : "#35FFFFFF"));
        canvas.drawPath(silk, paint);
        curve(canvas, paint, -12, 370, 265, 335, 540, 502, 1120, 366, night);
        curve(canvas, paint, -10, 472, 382, 414, 624, 470, 1120, 250, night);
        curve(canvas, paint, 370, 209, 680, -155, 686, 230, 1110, 178, night);
        curve(canvas, paint, 600, 530, 764, 309, 796, 201, 1124, 253, night);
        return backdrop;
    }

    private static void curve(Canvas canvas, Paint paint, float x, float y, float a, float b, float c, float d, float endX, float endY, boolean night) {
        Path line = new Path();
        line.moveTo(x,y);
        line.cubicTo(a,b,c,d,endX,endY);
        paint.setColor(Color.parseColor(night ? "#467D8BC9" : "#ACFFFFFF"));
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2);
        canvas.drawPath(line, paint);
        paint.setStyle(Paint.Style.FILL);
    }

}
