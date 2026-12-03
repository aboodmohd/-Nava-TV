package tv.nava.home;

import java.util.List;
import java.util.function.Function;

/** UI-thread navigation state. Saved selection is a package identity, never a catalog position. */
final class LauncherState {
    enum Screen { HOME, SEARCH, QUICK_SETTINGS, STORE, CLOCK }

    Screen screen = Screen.HOME;
    Screen clockReturnScreen = Screen.QUICK_SETTINGS;
    int selected, zone = 2, nav, action, quick;
    int storeSelected;
    boolean storeMarket;
    int row = 2, key, result, keyboardMode;
    boolean caps;

    Screen backDestination() {
        return screen == Screen.CLOCK ? clockReturnScreen : Screen.HOME;
    }

    <T> void restoreSelections(List<T> catalog, Function<T, String> identity,
                               String homePackage, String storePackage) {
        selected = LauncherRules.restoreIndex(catalog, identity, homePackage, selected);
        storeSelected = LauncherRules.restoreIndex(catalog, identity, storePackage, storeSelected);
    }
}
