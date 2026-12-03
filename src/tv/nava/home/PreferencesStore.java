package tv.nava.home;

import android.content.SharedPreferences;
import java.util.List;

/** Reads and writes Nava TV's existing preferences with their original types and keys. */
final class PreferencesStore {
    private final SharedPreferences preferences;

    PreferencesStore(SharedPreferences preferences) {
        this.preferences = preferences;
    }

    List<String> getFavorites() {
        return LauncherRules.favorites(preferences.getAll());
    }

    boolean isDark() {
        return LauncherRules.booleanPreference(preferences.getAll(), "dark");
    }

    int region(int count) {
        return LauncherRules.regionPreference(preferences.getAll(), count);
    }

    String playlist() {
        String value = LauncherRules.stringPreference(preferences.getAll(), "playlist").trim();
        return LauncherRules.validPlaylist(value) ? value : "";
    }

    void setFavorites(List<String> favorites) {
        preferences.edit().putString("favorites", String.join(",", favorites)).apply();
    }

    void setDark(boolean dark) {
        preferences.edit().putBoolean("dark", dark).apply();
    }

    void setRegion(int region) {
        preferences.edit().putInt("region", region).apply();
    }

    void setPlaylist(String playlist) {
        preferences.edit().putString("playlist", playlist).apply();
    }
}
