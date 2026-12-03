package tv.nava.home;

import android.graphics.Bitmap;
import android.util.LruCache;
import tv.nava.home.AppRepository.App;

/** UI-thread cache for the bundled wallpaper pair and transient raster artwork. */
final class BitmapCache {
    final Bitmap[] wallpapers = new Bitmap[2];
    final LruCache<App, Bitmap> tiles = new LruCache<>(24);
    Bitmap search;
    boolean darkTiles;

    void clearSearch() { search = null; }
}
