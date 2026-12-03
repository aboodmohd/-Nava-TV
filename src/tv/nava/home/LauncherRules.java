package tv.nava.home;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

final class LauncherRules {
    static final int STORE_COLUMNS = 9;
    static final int RESULTS_VISIBLE = 4;

    private LauncherRules() {}

    static int clamp(int value, int max) {
        return Math.max(0, Math.min(value, max));
    }

    static int moveGrid(int index, int size, int horizontal, int vertical) {
        if (size <= 0) return 0;
        int current = clamp(index, size - 1);
        int row = current / STORE_COLUMNS;
        if (vertical != 0) {
            int nextRow = Math.max(0, Math.min(row + vertical, (size - 1) / STORE_COLUMNS));
            return Math.min(nextRow * STORE_COLUMNS + current % STORE_COLUMNS, size - 1);
        }
        int first = row * STORE_COLUMNS;
        return first + clamp(current - first + horizontal, Math.min(STORE_COLUMNS, size - first) - 1);
    }

    static <T> int restoreIndex(List<T> values, Function<T, String> identity, String selected, int previous) {
        if (selected != null) {
            for (int i = 0; i < values.size(); i++) {
                if (selected.equals(identity.apply(values.get(i)))) return i;
            }
        }
        return clamp(previous, values.size() - 1);
    }

    static <T> List<T> search(List<T> values, Function<T, String> label, String query) {
        String term = query.trim().toLowerCase(Locale.ROOT);
        List<T> matches = new ArrayList<>();
        if (!term.isEmpty()) {
            for (T value : values) {
                if (label.apply(value).toLowerCase(Locale.ROOT).contains(term)) matches.add(value);
            }
        }
        return matches;
    }

    static int resultWindow(int selected, int total) {
        return clamp(selected - RESULTS_VISIBLE + 1, total - RESULTS_VISIBLE);
    }

    static boolean booleanPreference(Map<String, ?> values, String key) {
        return Boolean.TRUE.equals(values.get(key));
    }

    static int regionPreference(Map<String, ?> values, int count) {
        Object value = values.get("region");
        return value instanceof Integer && (int) value >= 0 && (int) value < count ? (int) value : 0;
    }

    static String stringPreference(Map<String, ?> values, String key) {
        Object value = values.get(key);
        return value instanceof String ? (String) value : "";
    }

    static List<String> favorites(Map<String, ?> values) {
        LinkedHashSet<String> packages = new LinkedHashSet<>();
        for (String entry : stringPreference(values, "favorites").split(",")) {
            if (!entry.trim().isEmpty()) packages.add(entry.trim());
        }
        return new ArrayList<>(packages);
    }

    static boolean validPlaylist(String value) {
        if (value.isEmpty()) return true;
        try {
            URI uri = new URI(value);
            return ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                    && uri.getHost() != null;
        } catch (URISyntaxException invalid) {
            return false;
        }
    }
}
