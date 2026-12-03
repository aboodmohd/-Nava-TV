package tv.nava.home;

import android.content.SharedPreferences;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

public final class PreferencesStoreTest {
    public static void main(String[] args) {
        Map<String, Object> values = new HashMap<>();
        values.put("favorites", " com.example.second,com.example.first, com.example.second ");
        values.put("dark", "true");
        values.put("region", 99);
        values.put("playlist", "https:/");
        values.put("unrelated", "retain");

        PreferencesStore store = new PreferencesStore(preferences(values));
        equal(Arrays.asList("com.example.second", "com.example.first"), store.getFavorites());
        equal(false, store.isDark());
        equal(0, store.region(3));
        equal("", store.playlist());
        equal("true", values.get("dark"));
        equal(99, values.get("region"));
        equal("https:/", values.get("playlist"));

        store.setFavorites(Arrays.asList("com.example.first", "com.example.second"));
        store.setDark(true);
        store.setRegion(2);
        store.setPlaylist("https://example.invalid/tv.m3u");
        equal("com.example.first,com.example.second", values.get("favorites"));
        equal(true, values.get("dark"));
        equal(2, values.get("region"));
        equal("https://example.invalid/tv.m3u", values.get("playlist"));
        equal("retain", values.get("unrelated"));

        PreferencesStore recreated = new PreferencesStore(preferences(values));
        equal(Arrays.asList("com.example.first", "com.example.second"), recreated.getFavorites());
        equal(true, recreated.isDark());
        equal(2, recreated.region(3));
        equal("https://example.invalid/tv.m3u", recreated.playlist());

        recreated.setPlaylist("");
        recreated.setFavorites(Collections.emptyList());
        equal("", recreated.playlist());
        equal(Collections.emptyList(), recreated.getFavorites());
        System.out.println("PASS preference schema, malformed values and recreated store");
    }

    private static SharedPreferences preferences(Map<String, Object> values) {
        Class<SharedPreferences> type = SharedPreferences.class;
        return (SharedPreferences) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "getAll": return new HashMap<>(values);
                        case "edit": return editor(values);
                        default: throw new AssertionError("Unexpected preference call: " + method.getName());
                    }
                });
    }

    private static SharedPreferences.Editor editor(Map<String, Object> values) {
        Class<SharedPreferences.Editor> type = SharedPreferences.Editor.class;
        Map<String, Object> pending = new HashMap<>();
        return (SharedPreferences.Editor) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "putString":
                        case "putBoolean":
                        case "putInt":
                            pending.put((String) args[0], args[1]);
                            return proxy;
                        case "apply":
                            values.putAll(pending);
                            return null;
                        default: throw new AssertionError("Unexpected editor call: " + method.getName());
                    }
                });
    }

    private static void equal(Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) {
            throw new AssertionError("Expected " + expected + " but was " + actual);
        }
    }
}
