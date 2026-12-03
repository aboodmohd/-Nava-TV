package tv.nava.home;

import java.util.Collections;
import java.util.List;
import java.util.function.Function;

/** Derives a result snapshot only when input or the app catalog changes. */
final class SearchEngine<T> {
    private final Function<T, String> label;
    private final Function<T, String> identity;
    String query = "";
    String normalized = "";
    List<T> matches = Collections.emptyList();

    SearchEngine(Function<T, String> label, Function<T, String> identity) {
        this.label = label;
        this.identity = identity;
    }

    void refresh(List<T> apps, LauncherState state) {
        int result = state.result;
        boolean webSelected = result == matches.size();
        String selected = result >= 0 && result < matches.size() ? identity.apply(matches.get(result)) : null;
        normalized = query.trim();
        matches = LauncherRules.search(apps, label, normalized);
        state.result = webSelected ? matches.size()
                : LauncherRules.restoreIndex(matches, identity, selected, result);
        if (state.row == 0 && normalized.isEmpty()) state.row = 1;
    }
}
