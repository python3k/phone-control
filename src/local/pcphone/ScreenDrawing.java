package local.pcphone;

import android.content.Context;
import android.graphics.PixelFormat;
import android.os.Build;
import android.view.View;
import android.view.WindowManager;

import java.util.List;

// The screen drawing target: a full-screen accessibility overlay, like BorderPulse, that lets every touch through.
// The window exists only while it has shapes. A turn of the screen clears it, since the shapes no longer match.
final class ScreenDrawing implements DrawingBoard.Surface {

    private final WindowManager windowManager;
    private final DrawingLayer layer;
    private boolean added;

    ScreenDrawing(Context context, WindowManager windowManager) {
        this.windowManager = windowManager;
        this.layer = new TurnAwareLayer(context);
    }

    void attach() {
        DrawingBoard.shared.attach(DrawTarget.SCREEN, this);
    }

    void detach() {
        DrawingBoard.shared.detach(DrawTarget.SCREEN, this);
        removeWindow();
    }

    void setHiddenForScreenshot(boolean hidden) {
        layer.setVisibility(hidden ? View.INVISIBLE : View.VISIBLE);
    }

    @Override
    public void show(List<DrawShape> shapes) {
        layer.show(shapes);
        if (shapes.isEmpty()) {
            removeWindow();
        } else if (!added) {
            windowManager.addView(layer, layout());
            added = true;
        }
    }

    private void removeWindow() {
        if (added) {
            windowManager.removeView(layer);
            added = false;
        }
    }

    private static WindowManager.LayoutParams layout() {
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        }
        return params;
    }

    private static final class TurnAwareLayer extends DrawingLayer {
        TurnAwareLayer(Context context) {
            super(context, PictureFit::whole);
        }

        @Override
        protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
            super.onSizeChanged(width, height, oldWidth, oldHeight);
            if (oldWidth > 0 && oldHeight > 0 && (width > height) != (oldWidth > oldHeight)) {
                post(() -> DrawingBoard.shared.clear(DrawTarget.SCREEN, "rotation"));
            }
        }
    }
}
