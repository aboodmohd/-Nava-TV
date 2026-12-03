package tv.nava.home;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class ArchitectureRulesTest {
    public static void main(String[] args) {
        LauncherState state = new LauncherState();
        check(state.screen == LauncherState.Screen.HOME, "Initial Home");
        state.screen = LauncherState.Screen.CLOCK;
        check(state.backDestination() == LauncherState.Screen.QUICK_SETTINGS, "Clock returns to Settings");
        state.screen = LauncherState.Screen.STORE;
        check(state.backDestination() == LauncherState.Screen.HOME, "Store returns to Home");

        List<String> apps = Arrays.asList("Netflix", "Play Games", "Play Store", "Player", "Media Player");
        state.restoreSelections(apps, item -> item, "Play Store", "Netflix");
        check(state.selected == 2 && state.storeSelected == 0, "Selections restore by package identity");
        state.restoreSelections(Collections.singletonList("Netflix"), item -> item, "Play Store", "Netflix");
        check(state.selected == 0, "Removed selection falls back to a valid position");

        state.storeSelected = 8;
        FocusController.moveStore(state, 21, 1, 0, false);
        check(state.storeSelected == 8, "Store Right stops at row edge");
        FocusController.moveStore(state, 21, 0, 1, false);
        check(state.storeSelected == 17, "Vertical move preserves column");
        FocusController.moveStore(state, 21, 0, 1, false);
        check(state.storeSelected == 20, "Short final row clamps to the last tile");
        state.storeMarket = true;
        FocusController.moveStore(state, 0, 0, -1, false);
        check(state.storeMarket, "Marketplace focus survives empty catalog");

        state.zone = 2;
        for (int i = 0; i < 1000; i++) FocusController.moveHome(state, apps.size(), 1, 0);
        check(state.selected == apps.size()-1, "Rapid input never exceeds catalog");

        SearchEngine<String> engine = new SearchEngine<>(item -> item, item -> item);
        engine.query = " PLAY ";
        engine.refresh(apps, state);
        check(engine.matches.size() == 4, "Search keeps every match");
        state.result = 0;
        engine.refresh(Arrays.asList("Player", "Play Games"), state);
        check(state.result == 1, "Search restores a surviving result across reorder");
        engine.query = "missing";
        engine.refresh(apps, state);
        check(engine.matches.isEmpty(), "Unmatched query never offers unrelated apps");
        state.row = 1;
        FocusController.moveSearch(state, 0, false, 0, -1);
        check(state.row == 0 && state.result == 0, "Web action remains reachable with no app results");
        System.out.println("Architecture rules passed");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
