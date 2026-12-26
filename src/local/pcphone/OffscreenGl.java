package local.pcphone;

import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.view.Surface;

final class OffscreenGl {

    private static final int EGL_OPENGL_ES3_BIT = 0x40;
    static final int DEPTH_BITS = 16;

    private final EGLDisplay display;
    private final EGLConfig config;
    private final EGLContext context;
    private final EGLSurface surface;
    private final int version;
    private final boolean windows;
    private int texture;

    private OffscreenGl(EGLDisplay display, EGLConfig config, EGLContext context, EGLSurface surface, int version, boolean windows) {
        this.display = display;
        this.config = config;
        this.context = context;
        this.surface = surface;
        this.version = version;
        this.windows = windows;
    }

    // Must run on the thread that will call Session.update(): the context stays current on it.
    static OffscreenGl create() {
        return create(false);
    }

    // withDepth: the surfaces get a depth buffer of at least DEPTH_BITS when the chip offers one (for the live meshes).
    static OffscreenGl create(boolean withDepth) {
        EGLDisplay display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        if (display == EGL14.EGL_NO_DISPLAY) {
            throw new IllegalStateException("no EGL display");
        }
        int[] versions = new int[2];
        if (!EGL14.eglInitialize(display, versions, 0, versions, 1)) {
            throw new IllegalStateException("eglInitialize failed 0x" + Integer.toHexString(EGL14.eglGetError()));
        }
        if (!EGL14.eglBindAPI(EGL14.EGL_OPENGL_ES_API)) {
            throw new IllegalStateException("eglBindAPI failed 0x" + Integer.toHexString(EGL14.eglGetError()));
        }
        for (int attempt = 0; attempt < 6; attempt++) {
            int version = attempt % 2 == 0 ? 3 : 2;
            boolean windows = attempt < 4;
            int depthBits = withDepth && attempt < 2 ? DEPTH_BITS : 0;
            int surfaceTypes = windows ? EGL14.EGL_PBUFFER_BIT | EGL14.EGL_WINDOW_BIT : EGL14.EGL_PBUFFER_BIT;
            EGLConfig config = chooseConfig(display, version == 3 ? EGL_OPENGL_ES3_BIT : EGL14.EGL_OPENGL_ES2_BIT, surfaceTypes, depthBits);
            if (config == null) {
                continue;
            }
            int[] contextAttributes = {EGL14.EGL_CONTEXT_CLIENT_VERSION, version, EGL14.EGL_NONE};
            EGLContext context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, contextAttributes, 0);
            if (context == EGL14.EGL_NO_CONTEXT) {
                continue;
            }
            int[] surfaceAttributes = {EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE};
            EGLSurface surface = EGL14.eglCreatePbufferSurface(display, config, surfaceAttributes, 0);
            if (surface == EGL14.EGL_NO_SURFACE) {
                EGL14.eglDestroyContext(display, context);
                continue;
            }
            if (!EGL14.eglMakeCurrent(display, surface, surface, context)) {
                EGL14.eglDestroySurface(display, surface);
                EGL14.eglDestroyContext(display, context);
                continue;
            }
            return new OffscreenGl(display, config, context, surface, version, windows);
        }
        throw new IllegalStateException("no GLES 3 or 2 pbuffer context 0x" + Integer.toHexString(EGL14.eglGetError()));
    }

    // depthBits: the least depth buffer the surfaces must have (the live meshes test against it); 0 for none.
    private static EGLConfig chooseConfig(EGLDisplay display, int renderableType, int surfaceTypes, int depthBits) {
        int[] attributes = {
            EGL14.EGL_RENDERABLE_TYPE, renderableType,
            EGL14.EGL_SURFACE_TYPE, surfaceTypes,
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_DEPTH_SIZE, depthBits,
            EGL14.EGL_NONE
        };
        EGLConfig[] configs = new EGLConfig[1];
        int[] found = new int[1];
        if (!EGL14.eglChooseConfig(display, attributes, 0, configs, 0, 1, found, 0) || found[0] == 0) {
            return null;
        }
        return configs[0];
    }

    int version() {
        return version;
    }

    // Whether the context can also draw into on-screen surfaces (the GL path for AR).
    boolean drawsWindows() {
        return windows;
    }

    EGLSurface windowSurface(Surface target) {
        EGLSurface window = EGL14.eglCreateWindowSurface(display, config, target, new int[] {EGL14.EGL_NONE}, 0);
        if (window == null || window == EGL14.EGL_NO_SURFACE) {
            throw new IllegalStateException("eglCreateWindowSurface failed 0x" + Integer.toHexString(EGL14.eglGetError()));
        }
        return window;
    }

    boolean drawInto(EGLSurface window) {
        return EGL14.eglMakeCurrent(display, window, window, context);
    }

    boolean show(EGLSurface window) {
        return EGL14.eglSwapBuffers(display, window);
    }

    void backOffscreen() {
        EGL14.eglMakeCurrent(display, surface, surface, context);
    }

    void destroy(EGLSurface window) {
        EGL14.eglDestroySurface(display, window);
    }

    static String lastError() {
        return "0x" + Integer.toHexString(EGL14.eglGetError());
    }

    int externalTexture() {
        int[] names = new int[1];
        GLES20.glGenTextures(1, names, 0);
        texture = names[0];
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        return texture;
    }

    // The default display is shared with the rest of the process (HWUI), so it is released but never terminated.
    void release() {
        if (texture != 0) {
            GLES20.glDeleteTextures(1, new int[] {texture}, 0);
            texture = 0;
        }
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
        EGL14.eglDestroySurface(display, surface);
        EGL14.eglDestroyContext(display, context);
        EGL14.eglReleaseThread();
    }
}
