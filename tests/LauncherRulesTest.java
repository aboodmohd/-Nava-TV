package tv.nava.home;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class LauncherRulesTest {
    private static int assertions;

    public static void main(String[] args) {
        gridNavigation();
        catalogChanges();
        search();
        preferences();
        System.out.println("LauncherRules: " + assertions + " assertions passed");
    }

    private static void gridNavigation() {
        equal(8, LauncherRules.moveGrid(8, 21, 1, 0));
        equal(9, LauncherRules.moveGrid(9, 21, -1, 0));
        equal(17, LauncherRules.moveGrid(8, 21, 0, 1));
        equal(20, LauncherRules.moveGrid(17, 21, 0, 1));
        equal(11, LauncherRules.moveGrid(20, 21, 0, -1));
        equal(0, LauncherRules.moveGrid(0, 0, 0, 1));
        equal(2, LauncherRules.moveGrid(2, 3, 1, 0));
        int at = 0;
        for (int event = 0; event < 1000; event++) {
            at = LauncherRules.moveGrid(at, 21, 1, 0);
        }
        equal(8, at);
    }

    private static void catalogChanges() {
        List<String> afterInstall = Arrays.asList("a", "b", "c");
        equal(1, LauncherRules.restoreIndex(afterInstall, value -> value, "b", 0));
        List<String> afterReorder = Arrays.asList("c", "a", "b");
        equal(2, LauncherRules.restoreIndex(afterReorder, value -> value, "b", 1));
        equal(0, LauncherRules.restoreIndex(Collections.singletonList("a"), value -> value, "b", 2));
        equal(0, LauncherRules.restoreIndex(Collections.<String>emptyList(), value -> value, "b", 2));
        equal(1, LauncherRules.restoreIndex(afterInstall, value -> value, null, 1));
    }

    private static void search() {
        List<String> titles = Arrays.asList("Play Games", "Play Store", "Media Player", "A Player", "Another Player", "Netflix");
        equal(titles.subList(0, 5), LauncherRules.search(titles, value -> value, "  pLaY  "));
        equal(Collections.emptyList(), LauncherRules.search(titles, value -> value, "qwsa"));
        equal(Collections.emptyList(), LauncherRules.search(titles, value -> value, "  "));
        equal(Collections.emptyList(), LauncherRules.search(Collections.<String>emptyList(), value -> value, "play"));
        equal(0, LauncherRules.resultWindow(3, 6));
        equal(1, LauncherRules.resultWindow(4, 6));
        equal(2, LauncherRules.resultWindow(5, 6));
        equal(0, LauncherRules.resultWindow(0, 0));
    }

    private static void preferences() {
        Map<String, Object> values = new HashMap<>();
        values.put("region", Integer.MAX_VALUE);
        values.put("dark", "true");
        values.put("playlist", 12);
        values.put("favorites", "pkg.a,pkg.b,,pkg.a");
        equal(0, LauncherRules.regionPreference(values, 3));
        equal(false, LauncherRules.booleanPreference(values, "dark"));
        equal("", LauncherRules.stringPreference(values, "playlist"));
        equal(Arrays.asList("pkg.a", "pkg.b"), LauncherRules.favorites(values));
        values.put("region", 2);
        values.put("dark", true);
        equal(2, LauncherRules.regionPreference(values, 3));
        equal(true, LauncherRules.booleanPreference(values, "dark"));
        for (String invalid : Arrays.asList("https:", "https:/path", "https://", "https://bad host/a", "file:///tmp/x")) {
            equal(false, LauncherRules.validPlaylist(invalid));
        }
        equal(true, LauncherRules.validPlaylist("https://example.org/list.m3u"));
        equal(true, LauncherRules.validPlaylist(""));
    }

    private static void equal(Object expected, Object actual) {
        assertions++;
        if (!expected.equals(actual)) throw new AssertionError("Expected " + expected + ", got " + actual);
    }
}
