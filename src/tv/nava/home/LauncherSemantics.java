package tv.nava.home;

import android.graphics.Rect;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import tv.nava.home.AppRepository.App;
import tv.nava.home.CanvasAccessibility.Target;

/** Projects the existing launcher state into an ordered, screen-local accessibility tree. */
final class LauncherSemantics {
    private static final String BUTTON = "android.widget.Button";
    private static final String TEXT = "android.widget.TextView";
    private final LauncherState state;
    private final List<App> apps;
    private final List<String> favorites;
    private final SearchEngine<App> search;
    private final Actions actions;
    private final String[] tabs, settings;
    private final String[][] keyboards;
    private final int[] actionWidths;

    enum Control { TAB, HOME_ACTION, HOME_APP, STORE_APP, MARKET, RESULT, KEY, SETTING, BACK }

    interface Actions {
        void select(Control control, int first, int second, boolean activate);
        void scroll(int index, int direction);
        void setVolume(float percent);
        void stepVolume(int direction);
    }

    LauncherSemantics(LauncherState state, List<App> apps, List<String> favorites, SearchEngine<App> search,
                      String[] tabs, String[] settings, String[][] keyboards, int[] actionWidths, Actions actions) {
        this.state = state;
        this.apps = apps;
        this.favorites = favorites;
        this.search = search;
        this.tabs = tabs;
        this.settings = settings;
        this.keyboards = keyboards;
        this.actionWidths = actionWidths;
        this.actions = actions;
    }

    List<Target> targets(int width, int height, float homeScroll, String[] values,
                         int volume, boolean adjustable, String clock) {
        List<Target> targets = new ArrayList<>();
        Geometry geometry = new Geometry(width, height);
        if (width <= 0 || height <= 0) return targets;
        switch (state.screen) {
            case HOME: home(targets, geometry, homeScroll); break;
            case STORE: store(targets, geometry); break;
            case SEARCH: search(targets, geometry); break;
            case QUICK_SETTINGS: settings(targets, geometry, values, volume, adjustable); break;
            case CLOCK:
                label(targets, geometry, "clock.time", "Clock preview, " + clock, 75, 390, 550, 162);
                back(targets, geometry, "clock.close", "Close clock preview", 0, 556, 1100, 63, false);
                break;
        }
        return targets;
    }

    private void home(List<Target> out, Geometry g, float scroll) {
        for (int i = 0; i < tabs.length; i++) {
            boolean focused = state.zone == 0 && state.nav == i;
            add(out, g, "tab." + i, tabs[i], 375+i*87, 30, 84, 28, focused || (i==0 && state.zone!=0),
                    focused, Control.TAB, i, 0);
        }
        if (apps.isEmpty()) return;
        App app = apps.get(LauncherRules.clamp(state.selected, apps.size()-1));
        add(out, g, "hero.open." + app.pkg, "Open " + app.label, 69, 286, 87, 37,
                state.zone == 1 && state.action == 0, state.zone == 1 && state.action == 0, Control.HOME_ACTION, 0, 0);
        String favorite = favorites.contains(app.pkg) ? "Remove " + app.label + " from favorites" : "Add " + app.label + " to favorites";
        add(out, g, "hero.favorite." + app.pkg, favorite, 166, 286, 151, 37, favorites.contains(app.pkg),
                state.zone == 1 && state.action == 1, Control.HOME_ACTION, 1, 0);
        int first = Math.max(0, (int)(scroll / DesignTokens.APP_PITCH)-1);
        for (int i=first; i<Math.min(apps.size(),first+11); i++) {
            float x = 69 + i * DesignTokens.APP_PITCH - scroll;
            boolean selected = state.selected == i;
            Target node = add(out, g, "home.app." + apps.get(i).pkg, apps.get(i).label,
                    x-(selected ? 5 : 0), 394, selected ? 108 : 98, 129, selected, selected && state.zone==2, Control.HOME_APP, i, 0);
            if (node != null) node.scroll(i > 0 ? move(i,-1) : null, i+1 < apps.size() ? move(i,1) : null);
        }
    }

    private void store(List<Target> out, Geometry g) {
        back(out, g, "store.back", "Back to Home", 946, 46, 122, 31, false);
        int page = (state.storeSelected / 18) * 18;
        for (int i=page; i<Math.min(apps.size(),page+18); i++) {
            int position=i-page;
            boolean focused = !state.storeMarket && state.storeSelected==i;
            Target node = add(out, g, "store.app." + apps.get(i).pkg, apps.get(i).label,
                    69+(position%9)*110,284+(position/9)*130,90,113,focused,focused,Control.STORE_APP,i,0);
            if (node != null) node.scroll(page>0 ? move(i,-1) : null, page+18<apps.size() ? move(i,1) : null);
        }
        add(out, g, "store.market", "Google Play", 69,554,138,34,state.storeMarket,state.storeMarket,Control.MARKET,0,0);
    }

    private void search(List<Target> out, Geometry g) {
        label(out, g, "search.query", search.query.isEmpty() ? "Search query, empty" : "Search query, " + search.query,
                267, 74, 514, 29);
        back(out,g,"search.back","Back",795,80,35,18,state.row==-1);
        int total = search.normalized.isEmpty() ? 0 : search.matches.size()+1;
        int first = LauncherRules.resultWindow(state.result,total);
        if (total == 0) label(out,g,"search.empty","Enter an app name or search term",269,151,550,36);
        else if (search.matches.isEmpty()) label(out,g,"search.no-matches","No matching apps",399,137,200,18);
        for (int i=first;i<Math.min(total,first+LauncherRules.RESULTS_VISIBLE);i++) {
            App app = i<search.matches.size() ? search.matches.get(i) : null;
            String label = app==null ? "Search the web for " + search.query
                    : app.pkg.equals("com.google.android.youtube.tv") ? "Search YouTube for " + search.query : "Open " + app.label;
            boolean focused = state.row==0 && state.result==i;
            Target node = add(out,g,app==null ? "search.web" : "search.app."+app.pkg,label,
                    262,157+(i-first)*48,576,44,focused,focused,Control.RESULT,i,0);
            if (node != null) node.scroll(i>0 ? move(i,-1) : null, i+1<total ? move(i,1) : null);
        }
        String[] actionLabels = {"Shift", state.keyboardMode==1 ? "Switch to English" : "Switch to Cyrillic",
                state.keyboardMode==2 ? "Switch to letters" : "Switch to symbols", "Space", "Delete", "Done"};
        for (int row=0;row<5;row++) {
            float actionX=263;
            for (int key=0;key<(row==4 ? actionLabels.length : 10);key++) {
                float width=row==4?actionWidths[key]:52.5f;
                float x=row==4?actionX:263+key*58.1f;
                String label=row==4?actionLabels[key]:String.valueOf(keyboards[state.keyboardMode][row].charAt(key));
                if (state.caps && row<4) label=label.toUpperCase(Locale.ROOT);
                boolean focused=state.row==row+1 && state.key==key;
                add(out,g,"search.key."+row+"."+key,label,x,378+row*41.4f,width,36,
                        focused || (row==4 && key==0 && state.caps),focused,Control.KEY,row+1,key);
                actionX+=width+5.6f;
            }
        }
    }

    private void settings(List<Target> out, Geometry g, String[] values, int volume, boolean adjustable) {
        for (int i=0;i<settings.length;i++) {
            boolean focused=state.quick==i;
            add(out,g,"settings."+i,settings[i]+", "+values[i],
                    777+(i%2)*143,121+(i/2)*64,134,57,focused,focused,Control.SETTING,i,0);
        }
        Rect bounds=g.bounds(777,455,277,55);
        if (bounds!=null) {
            boolean focused=state.quick==10;
            Target node=new Target("settings.volume","Volume, "+volume+" percent","android.widget.SeekBar",
                    bounds,focused,focused,() -> actions.select(Control.SETTING,10,0,false),null)
                    .range(0,100,volume,adjustable ? actions::setVolume : null);
            if (adjustable) node.scroll(volume>0 ? () -> actions.stepVolume(-1) : null,
                    volume<100 ? () -> actions.stepVolume(1) : null);
            out.add(node);
        }
        back(out,g,"settings.close","Close Quick Settings",957,552,104,38,false);
    }

    private Runnable move(int index, int direction) {
        return () -> actions.scroll(index, direction);
    }

    private void label(List<Target> out,Geometry g,String id,String name,float x,float y,float w,float h) {
        Rect bounds=g.bounds(x,y,w,h);
        if (bounds!=null) out.add(new Target(id,name,TEXT,bounds,false,false,null,null));
    }

    private void back(List<Target> out,Geometry g,String id,String name,float x,float y,float w,float h,boolean focused) {
        Rect bounds = g.bounds(x,y,w,h);
        if (bounds != null) out.add(new Target(id,name,BUTTON,bounds,focused,focused,
                state.screen == LauncherState.Screen.SEARCH
                        ? () -> actions.select(Control.BACK,0,0,false) : null,
                () -> actions.select(Control.BACK,0,0,true)));
    }

    private Target add(List<Target> out, Geometry g, String id, String name, float x, float y, float w, float h,
                       boolean selected, boolean focused, Control control, int first, int second) {
        Rect bounds=g.bounds(x,y,w,h);
        if (bounds==null) return null;
        Target target=new Target(id,name,BUTTON,bounds,selected,focused,
                () -> actions.select(control,first,second,false),() -> actions.select(control,first,second,true));
        out.add(target);
        return target;
    }

    private static final class Geometry {
        private final int width, height;
        private final float scale, xOffset, yOffset;

        Geometry(int width,int height) {
            this.width=width;
            this.height=height;
            scale=Math.min(width/(float)DesignTokens.WIDTH,height/(float)DesignTokens.HEIGHT);
            xOffset=(width-DesignTokens.WIDTH*scale)/2;
            yOffset=(height-DesignTokens.HEIGHT*scale)/2;
        }

        Rect bounds(float x,float y,float w,float h) {
            Rect rect=new Rect(Math.round(xOffset+x*scale),Math.round(yOffset+y*scale),
                    Math.round(xOffset+(x+w)*scale),Math.round(yOffset+(y+h)*scale));
            int right=Math.min(width,Math.round(xOffset+DesignTokens.WIDTH*scale));
            int bottom=Math.min(height,Math.round(yOffset+DesignTokens.HEIGHT*scale));
            return rect.intersect(Math.max(0,Math.round(xOffset)),Math.max(0,Math.round(yOffset)),right,bottom) ? rect : null;
        }
    }
}
