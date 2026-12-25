package local.pcphone;

import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;

final class OffscreenGl {

    private static final int EGL_OPENGL_ES3_BIT = 0x40;

    private final EGLDisplay display;
    private final EGLContext context;
    private final EGLSurface surface;
    private final int version;
    private int texture;

    private OffscreenGl(EGLDisplay display, EGLContext context, EGLSurface surface, int version) {
        this.display = display;
        this.context = context;
        this.surface = surface;
        this.version = version;
    }

    // Must run on the thread that will call Session.update(): the context stays current on it.
    static OffscreenGl create() {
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
        for (int version : new int[] {3, 2}) {
            EGLConfig config = chooseConfig(display, version == 3 ? EGL_OPENGL_ES3_BIT : EGL14.EGL_OPENGL_ES2_BIT);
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
            return new OffscreenGl(display, context, surface, version);
        }
        throw new IllegalStateException("no GLES 3 or 2 pbuffer context 0x" + Integer.toHexString(EGL14.eglGetError()));
    }

    private static EGLConfig chooseConfig(EGLDisplay display, int renderableType) {
        int[] attributes = {
            EGL14.EGL_RENDERABLE_TYPE, renderableType,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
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
