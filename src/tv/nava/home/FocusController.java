package tv.nava.home;

/** D-pad focus transitions that do not launch activities or trigger drawing. */
final class FocusController {
    private FocusController() {}

    static boolean moveHome(LauncherState state, int size, int x, int y) {
        if (y != 0) {
            state.zone = LauncherRules.clamp(state.zone+y,2);
            if (state.zone == 1) state.action = 0;
        }
        if (x == 0) return false;
        if (state.zone == 0) state.nav = LauncherRules.clamp(state.nav+x,3);
        if (state.zone == 1) state.action = LauncherRules.clamp(state.action+x,1);
        if (state.zone == 2) {
            state.selected = LauncherRules.clamp(state.selected+x,size-1);
            return true;
        }
        return false;
    }

    static boolean moveStore(LauncherState state, int size, int x, int y, boolean activate) {
        if (state.storeMarket) {
            if (y < 0 && size > 0) state.storeMarket = false;
            return false;
        }
        if ((size == 0 && (y > 0 || activate))
                || (y > 0 && state.storeSelected / 9 >= (size - 1) / 9)) {
            state.storeMarket = true;
            return false;
        }
        int previous = state.storeSelected;
        state.storeSelected = LauncherRules.moveGrid(previous,size,x,y);
        return previous / 18 != state.storeSelected / 18;
    }

    static void moveSearch(LauncherState state, int count, boolean emptyQuery, int x, int y) {
        if (y != 0) {
            if (state.row == 0 && y == 1 && state.result < count) state.result++;
            else if (state.row == 0 && y == -1 && state.result > 0) state.result--;
            else {
                state.row = Math.max(-1,Math.min(5,state.row+y));
                if (state.row == 0 && emptyQuery) state.row += y;
                if (state.row == 0) state.result = y < 0 ? count : 0;
            }
        }
        state.key = LauncherRules.clamp(state.key+x,state.row == 5 ? 5 : 9);
    }

    static boolean moveSettings(LauncherState state, int x, int y) {
        if (y != 0) state.quick = LauncherRules.clamp(state.quick+2*y,10);
        if (x == 0) return false;
        if (state.quick == 10) return true;
        state.quick = (state.quick/2)*2 + LauncherRules.clamp(state.quick%2+x,1);
        return false;
    }
}
