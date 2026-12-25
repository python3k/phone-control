package local.pcphone;

import android.graphics.Rect;
import android.os.Build;
import android.view.View;
import android.view.WindowInsets;

final class KeyboardWatch {

    interface Listener {
        void keyboardShown(boolean shown);
    }

    private final View root;
    private final Listener listener;
    private boolean shown;

    private KeyboardWatch(View root, Listener listener) {
        this.root = root;
        this.listener = listener;
    }

    static void attach(View root, Listener listener) {
        KeyboardWatch watch = new KeyboardWatch(root, listener);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            watch.update(insets);
            return view.onApplyWindowInsets(insets);
        });
        root.addOnLayoutChangeListener((view, l, t, r, b, oldL, oldT, oldR, oldB) -> watch.update(view.getRootWindowInsets()));
    }

    private void update(WindowInsets insets) {
        boolean now = keyboardShown(insets);
        if (now != shown) {
            shown = now;
            listener.keyboardShown(now);
        }
    }

    private boolean keyboardShown(WindowInsets insets) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && insets != null) {
            return insets.isVisible(WindowInsets.Type.ime());
        }
        Rect visible = new Rect();
        root.getWindowVisibleDisplayFrame(visible);
        return PaneFoldRule.keyboardByVisibleFrame(root.getRootView().getHeight(), visible.height());
    }
}
