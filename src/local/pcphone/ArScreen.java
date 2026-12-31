package local.pcphone;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;

import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.atomic.AtomicBoolean;

// A camera pane's GL surface for AR: a TextureView the AR thread draws the camera picture and the figures into. The
// pane says how big it is, how far it is zoomed and whether it shows; the AR thread binds an EGL window surface to it.
// A SurfaceTexture still bound when the view lets go of it is released by the AR thread after it unbinds. The animated
// figures' frames as this pane drew them last (NpcScreen by figure id) wait here for the pose controls, which hear of
// each new one on the main thread (at most one waiting message at a time).
final class ArScreen implements TextureView.SurfaceTextureListener {

    static final class Binding {
        final SurfaceTexture texture;
        final Surface surface;
        boolean gone;
        boolean bound;

        Binding(SurfaceTexture texture) {
            this.texture = texture;
            this.surface = new Surface(texture);
        }

        void release() {
            surface.release();
            texture.release();
        }
    }

    static final Set<ArScreen> live = new CopyOnWriteArraySet<>();

    final TextureView view;
    final boolean countsShown;
    volatile Binding binding;
    volatile int width;
    volatile int height;
    volatile float zoom = 1f;
    volatile boolean showing;
    volatile Runnable npcFrameListener;
    private volatile Map<Long, NpcScreen> npcFrames = Collections.emptyMap();
    private final AtomicBoolean npcFramePosted = new AtomicBoolean();

    ArScreen(Context context, boolean countsShown) {
        this.countsShown = countsShown;
        view = new TextureView(context);
        view.setSurfaceTextureListener(this);
        view.setVisibility(View.INVISIBLE);
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    // Main thread: shown while AR frames are drawn by GL, hidden otherwise so an old GL picture never stays.
    void show(boolean on) {
        if (showing != on) {
            showing = on;
            view.setVisibility(on ? View.VISIBLE : View.INVISIBLE);
        }
    }

    boolean drawable() {
        Binding now = binding;
        return showing && now != null && width > 0 && height > 0;
    }

    @Override
    public void onSurfaceTextureAvailable(SurfaceTexture texture, int newWidth, int newHeight) {
        binding = new Binding(texture);
        resized(newWidth, newHeight);
        live.add(this);
    }

    @Override
    public void onSurfaceTextureSizeChanged(SurfaceTexture texture, int newWidth, int newHeight) {
        resized(newWidth, newHeight);
    }

    @Override
    public boolean onSurfaceTextureDestroyed(SurfaceTexture texture) {
        live.remove(this);
        Binding old = binding;
        binding = null;
        if (old == null) {
            return true;
        }
        synchronized (old) {
            old.gone = true;
            if (old.bound) {
                return false;
            }
        }
        old.surface.release();
        return true;
    }

    @Override
    public void onSurfaceTextureUpdated(SurfaceTexture texture) {
    }

    // AR thread: the animated figures this pane just drew, each with its frame.
    void npcFramesDrawn(Map<Long, NpcScreen> frames) {
        npcFrames = frames;
        Runnable listener = npcFrameListener;
        if (listener != null && !frames.isEmpty() && npcFramePosted.compareAndSet(false, true)) {
            view.post(() -> {
                npcFramePosted.set(false);
                listener.run();
            });
        }
    }

    // The frame this pane drew the animated figure id in last, or null.
    NpcScreen npcFrame(long id) {
        return npcFrames.get(id);
    }

    private void resized(int newWidth, int newHeight) {
        width = newWidth;
        height = newHeight;
    }
}
