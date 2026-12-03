package tv.nava.home;

import android.annotation.TargetApi;
import android.graphics.Canvas;
import android.os.Build;

/** Keeps API 29 display-list types outside the renderer loaded on API 26–28. */
abstract class DisplayList {
    abstract Canvas begin();
    abstract void end();
    abstract void draw(Canvas canvas);
    abstract void transform(float alpha, float offsetY);

    static boolean available(Canvas canvas) {
        return Build.VERSION.SDK_INT >= 29 && canvas.isHardwareAccelerated();
    }

    @TargetApi(29)
    static DisplayList create(String name, int width, int height, boolean overlaps) {
        return new Api29(name,width,height,overlaps);
    }

    @TargetApi(29)
    private static final class Api29 extends DisplayList {
        private final android.graphics.RenderNode node;

        Api29(String name, int width, int height, boolean overlaps) {
            node=new android.graphics.RenderNode(name);
            node.setPosition(0,0,width,height);
            if (!overlaps) node.setHasOverlappingRendering(false);
        }

        @Override Canvas begin() { return node.beginRecording(); }
        @Override void end() { node.endRecording(); }
        @Override void draw(Canvas canvas) { canvas.drawRenderNode(node); }
        @Override void transform(float alpha,float offsetY) {
            node.setAlpha(alpha);
            node.setTranslationY(offsetY);
        }
    }
}
