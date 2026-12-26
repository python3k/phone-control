package local.pcphone;

import android.graphics.Bitmap;
import android.opengl.EGLSurface;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.opengl.GLUtils;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

// Draws AR on the AR thread, in its own GL context: in each shown ArScreen, the window of the picture that ARCore's
// camera texture shows fills the pane at the picture's fit, and every placed figure is a flat, alpha-blended sprite
// facing the screen, standing on its anchor's projected feet as tall as its projected height, in the same rectangle
// the overlay's long press tests. A dashed yellow edge marks the figure taps still move. Depth for occlusion can later
// be one more texture sampled by the figure program.
final class ArGlRenderer {

    // A placed figure for one frame: its feet and head in the picture, the picture it shows from here and whether taps
    // move it.
    static final class Figure {
        final NpcMath.Billboard billboard;
        final Bitmap picture;
        final boolean outlined;
        final double leanDegrees;

        Figure(NpcMath.Billboard billboard, Bitmap picture, boolean outlined, double leanDegrees) {
            this.billboard = billboard;
            this.picture = picture;
            this.outlined = outlined;
            this.leanDegrees = leanDegrees;
        }
    }

    private static final String CAMERA_VERTEX =
        "attribute vec2 a_position;\n"
        + "attribute vec2 a_uv;\n"
        + "varying vec2 v_uv;\n"
        + "void main() {\n"
        + "  v_uv = a_uv;\n"
        + "  gl_Position = vec4(a_position, 0.0, 1.0);\n"
        + "}\n";
    private static final String CAMERA_FRAGMENT =
        "#extension GL_OES_EGL_image_external : require\n"
        + "precision mediump float;\n"
        + "uniform samplerExternalOES u_camera;\n"
        + "varying vec2 v_uv;\n"
        + "void main() {\n"
        + "  gl_FragColor = texture2D(u_camera, v_uv);\n"
        + "}\n";
    private static final String FIGURE_VERTEX =
        "attribute vec2 a_position;\n"
        + "attribute vec2 a_uv;\n"
        + "varying vec2 v_uv;\n"
        + "void main() {\n"
        + "  v_uv = a_uv;\n"
        + "  gl_Position = vec4(a_position, 0.0, 1.0);\n"
        + "}\n";
    private static final String FIGURE_FRAGMENT =
        "#ifdef GL_FRAGMENT_PRECISION_HIGH\n"
        + "precision highp float;\n"
        + "#else\n"
        + "precision mediump float;\n"
        + "#endif\n"
        + "uniform sampler2D u_picture;\n"
        + "uniform float u_alpha;\n"
        + "uniform float u_outlined;\n"
        + "uniform vec2 u_size;\n"
        + "uniform vec3 u_dash;\n"
        + "varying vec2 v_uv;\n"
        + "void main() {\n"
        + "  vec4 color = texture2D(u_picture, v_uv) * u_alpha;\n"
        + "  if (u_outlined > 0.5) {\n"
        + "    vec2 fromStart = v_uv * u_size;\n"
        + "    vec2 toEnd = u_size - fromStart;\n"
        + "    float acrossEdge = min(fromStart.x, toEnd.x);\n"
        + "    float downEdge = min(fromStart.y, toEnd.y);\n"
        + "    float along = acrossEdge < downEdge ? fromStart.y : fromStart.x;\n"
        + "    if (min(acrossEdge, downEdge) < u_dash.x && mod(along, u_dash.z) < u_dash.y) {\n"
        + "      color = vec4(1.0, 0.831, 0.0, 1.0);\n"
        + "    }\n"
        + "  }\n"
        + "  gl_FragColor = color;\n"
        + "}\n";
    private static final float[] FIGURE_UV = {0, 1, 1, 1, 0, 0, 1, 0};
    private static final float LOST_ALPHA = 0.5f;
    private static final float OUTLINE_DP = 1.5f;
    private static final float DASH_DP = 6f;
    private static final float GAP_DP = 4f;
    private static final int GIVE_UP_AFTER_FAILURES = 3;

    private final OffscreenGl gl;
    private final int cameraTexture;
    private final int cameraProgram;
    private final int figureProgram;
    private final float[] dash;
    private final FloatBuffer cameraVertices = floats(16);
    private final FloatBuffer figureVertices = floats(16);
    private final float[] cameraUv = {0, 1, 1, 1, 0, 0, 1, 0};
    private final Map<ArScreen.Binding, EGLSurface> bound = new HashMap<>();
    private final Map<Bitmap, Integer> textures = new HashMap<>();
    private final Map<Bitmap, Boolean> usedTextures = new HashMap<>();
    private int failures;

    private ArGlRenderer(OffscreenGl gl, int cameraTexture, int cameraProgram, int figureProgram, float density) {
        this.gl = gl;
        this.cameraTexture = cameraTexture;
        this.cameraProgram = cameraProgram;
        this.figureProgram = figureProgram;
        this.dash = new float[] {OUTLINE_DP * density, DASH_DP * density, (DASH_DP + GAP_DP) * density};
    }

    // On the AR thread with its context current; throws when this context cannot draw on screen.
    static ArGlRenderer create(OffscreenGl gl, int cameraTexture, float density) {
        if (!gl.drawsWindows()) {
            throw new IllegalStateException("no EGL config draws both offscreen and on screen");
        }
        int camera = program(CAMERA_VERTEX, CAMERA_FRAGMENT);
        int figure = program(FIGURE_VERTEX, FIGURE_FRAGMENT);
        return new ArGlRenderer(gl, cameraTexture, camera, figure, density);
    }

    // Texture coordinates of the window's corners (bottom left, bottom right, top left, top right), cut to 0..1.
    void cameraUv(float[] uv) {
        System.arraycopy(GlGeometry.clampToUnit(uv), 0, cameraUv, 0, 8);
    }

    // Draws the frame into every shown screen; the number of screens drawn. Throws once screens keep failing.
    // shown: the window of the picture the texture shows (left, top, right, bottom shares).
    int draw(List<Figure> figures, boolean tracking, int pictureWidth, int pictureHeight, float[] shown) {
        sweep();
        int drawn = 0;
        for (ArScreen screen : ArScreen.live) {
            if (screen.drawable() && drawInto(screen, figures, tracking, pictureWidth, pictureHeight, shown)) {
                drawn++;
            }
        }
        gl.backOffscreen();
        forgetUnusedTextures();
        return drawn;
    }

    // Unbinds surfaces whose view let go of them or got a new one, releasing those the view left to us.
    void sweep() {
        Iterator<Map.Entry<ArScreen.Binding, EGLSurface>> each = bound.entrySet().iterator();
        while (each.hasNext()) {
            Map.Entry<ArScreen.Binding, EGLSurface> entry = each.next();
            ArScreen.Binding binding = entry.getKey();
            boolean gone;
            synchronized (binding) {
                gone = binding.gone;
            }
            if (gone || !stillShown(binding)) {
                unbind(binding, entry.getValue());
                each.remove();
            }
        }
    }

    void release() {
        gl.backOffscreen();
        for (Map.Entry<ArScreen.Binding, EGLSurface> entry : bound.entrySet()) {
            unbind(entry.getKey(), entry.getValue());
        }
        bound.clear();
        for (int texture : textures.values()) {
            GLES20.glDeleteTextures(1, new int[] {texture}, 0);
        }
        textures.clear();
        GLES20.glDeleteProgram(cameraProgram);
        GLES20.glDeleteProgram(figureProgram);
    }

    private boolean drawInto(ArScreen screen, List<Figure> figures, boolean tracking, int pictureWidth, int pictureHeight, float[] shown) {
        EGLSurface window = windowFor(screen.binding);
        if (window == null) {
            return false;
        }
        int width = screen.width;
        int height = screen.height;
        PictureFit fit = PictureFit.shown(width, height, 0, pictureWidth, pictureHeight, shown, screen.zoom);
        if (fit == null) {
            return false;
        }
        if (!gl.drawInto(window)) {
            failed("eglMakeCurrent " + OffscreenGl.lastError());
            return false;
        }
        GLES20.glViewport(0, 0, width, height);
        GLES20.glClearColor(0, 0, 0, 1);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
        drawCamera(fit, width, height, shown);
        drawFigures(fit, width, height, figures, tracking);
        if (!gl.show(window)) {
            failed("eglSwapBuffers " + OffscreenGl.lastError());
            return false;
        }
        failures = 0;
        if (screen.countsShown) {
            ArMeter.frameShown();
        }
        return true;
    }

    private void drawCamera(PictureFit fit, int width, int height, float[] window) {
        float[] at = GlGeometry.pixelsToNdc(GlGeometry.sharesToPixels(GlGeometry.windowCorners(window), fit), width, height);
        cameraVertices.clear();
        for (int corner = 0; corner < 4; corner++) {
            cameraVertices.put(at[corner * 2]);
            cameraVertices.put(at[corner * 2 + 1]);
            cameraVertices.put(cameraUv[corner * 2]);
            cameraVertices.put(cameraUv[corner * 2 + 1]);
        }
        GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glUseProgram(cameraProgram);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTexture);
        GLES20.glUniform1i(GLES20.glGetUniformLocation(cameraProgram, "u_camera"), 0);
        drawStrip(cameraProgram, cameraVertices, 2, 4);
    }

    private void drawFigures(PictureFit fit, int width, int height, List<Figure> figures, boolean tracking) {
        if (figures.isEmpty()) {
            return;
        }
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        GLES20.glUseProgram(figureProgram);
        GLES20.glUniform1f(GLES20.glGetUniformLocation(figureProgram, "u_alpha"), tracking ? 1f : LOST_ALPHA);
        GLES20.glUniform3f(GLES20.glGetUniformLocation(figureProgram, "u_dash"), dash[0], dash[1], dash[2]);
        GLES20.glUniform1i(GLES20.glGetUniformLocation(figureProgram, "u_picture"), 0);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        for (Figure figure : figures) {
            Integer texture = textureOf(figure.picture);
            if (texture == null) {
                continue;
            }
            float[] sprite = spriteOnSurface(figure.billboard, (double) figure.picture.getWidth() / figure.picture.getHeight(),
                figure.leanDegrees, fit);
            if (sprite == null) {
                continue;
            }
            float[] at = GlGeometry.pixelsToNdc(sprite, width, height);
            figureVertices.clear();
            for (int corner = 0; corner < 4; corner++) {
                figureVertices.put(at[corner * 2]);
                figureVertices.put(at[corner * 2 + 1]);
                figureVertices.put(FIGURE_UV[corner * 2]);
                figureVertices.put(FIGURE_UV[corner * 2 + 1]);
            }
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
            GLES20.glUniform1f(GLES20.glGetUniformLocation(figureProgram, "u_outlined"), figure.outlined ? 1f : 0f);
            GLES20.glUniform2f(GLES20.glGetUniformLocation(figureProgram, "u_size"),
                (float) Math.hypot(sprite[2] - sprite[0], sprite[3] - sprite[1]), (float) Math.hypot(sprite[4] - sprite[0], sprite[5] - sprite[1]));
            drawStrip(figureProgram, figureVertices, 2, 4);
        }
        GLES20.glDisable(GLES20.GL_BLEND);
    }

    // The figure's sprite corners in surface pixels (bottom left, bottom right, top left, top right), leaned around the
    // feet; null when it is under a pixel tall.
    static float[] spriteOnSurface(NpcMath.Billboard b, double widthPerHeight, double leanDegrees, PictureFit fit) {
        float feetX = fit.x((float) b.feetX);
        float feetY = fit.y((float) b.feetY);
        float headX = fit.x((float) b.headX);
        float headY = fit.y((float) b.headY);
        if (Math.hypot(headX - feetX, headY - feetY) < 1) {
            return null;
        }
        return NpcMath.spriteCorners(feetX, feetY, headX, headY, b.upX, b.upY, widthPerHeight, leanDegrees);
    }

    private static void drawStrip(int program, FloatBuffer vertices, int positionSize, int stride) {
        int position = GLES20.glGetAttribLocation(program, "a_position");
        int uv = GLES20.glGetAttribLocation(program, "a_uv");
        vertices.position(0);
        GLES20.glVertexAttribPointer(position, positionSize, GLES20.GL_FLOAT, false, stride * 4, vertices);
        GLES20.glEnableVertexAttribArray(position);
        vertices.position(positionSize);
        GLES20.glVertexAttribPointer(uv, 2, GLES20.GL_FLOAT, false, stride * 4, vertices);
        GLES20.glEnableVertexAttribArray(uv);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        GLES20.glDisableVertexAttribArray(position);
        GLES20.glDisableVertexAttribArray(uv);
    }

    private Integer textureOf(Bitmap picture) {
        if (picture == null || picture.isRecycled()) {
            return null;
        }
        usedTextures.put(picture, Boolean.TRUE);
        Integer known = textures.get(picture);
        if (known != null) {
            return known;
        }
        int[] names = new int[1];
        GLES20.glGenTextures(1, names, 0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, names[0]);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, picture, 0);
        textures.put(picture, names[0]);
        return names[0];
    }

    private void forgetUnusedTextures() {
        Iterator<Map.Entry<Bitmap, Integer>> each = textures.entrySet().iterator();
        while (each.hasNext()) {
            Map.Entry<Bitmap, Integer> entry = each.next();
            if (!usedTextures.containsKey(entry.getKey())) {
                GLES20.glDeleteTextures(1, new int[] {entry.getValue()}, 0);
                each.remove();
            }
        }
        usedTextures.clear();
    }

    private EGLSurface windowFor(ArScreen.Binding binding) {
        if (binding == null) {
            return null;
        }
        EGLSurface window = bound.get(binding);
        if (window != null) {
            return window;
        }
        synchronized (binding) {
            if (binding.gone) {
                return null;
            }
            try {
                window = gl.windowSurface(binding.surface);
            } catch (RuntimeException problem) {
                failed(problem.getMessage());
                return null;
            }
            binding.bound = true;
        }
        bound.put(binding, window);
        AppLog.info("ar gpu screen bound");
        return window;
    }

    private void unbind(ArScreen.Binding binding, EGLSurface window) {
        gl.backOffscreen();
        gl.destroy(window);
        synchronized (binding) {
            binding.bound = false;
            if (binding.gone) {
                binding.release();
            }
        }
    }

    private static boolean stillShown(ArScreen.Binding binding) {
        for (ArScreen screen : ArScreen.live) {
            if (screen.binding == binding) {
                return true;
            }
        }
        return false;
    }

    private void failed(String why) {
        failures++;
        AppLog.info("ar gpu screen failed (" + failures + "): " + why);
        if (failures >= GIVE_UP_AFTER_FAILURES) {
            throw new IllegalStateException("GL screens keep failing: " + why);
        }
    }

    private static FloatBuffer floats(int count) {
        return ByteBuffer.allocateDirect(count * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
    }

    private static int program(String vertexSource, String fragmentSource) {
        int vertex = shader(GLES20.GL_VERTEX_SHADER, vertexSource);
        int fragment = shader(GLES20.GL_FRAGMENT_SHADER, fragmentSource);
        int program = GLES20.glCreateProgram();
        GLES20.glAttachShader(program, vertex);
        GLES20.glAttachShader(program, fragment);
        GLES20.glLinkProgram(program);
        int[] linked = new int[1];
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linked, 0);
        GLES20.glDeleteShader(vertex);
        GLES20.glDeleteShader(fragment);
        if (linked[0] == 0) {
            String log = GLES20.glGetProgramInfoLog(program);
            GLES20.glDeleteProgram(program);
            throw new IllegalStateException("GL program did not link: " + log);
        }
        return program;
    }

    private static int shader(int type, String source) {
        int shader = GLES20.glCreateShader(type);
        GLES20.glShaderSource(shader, source);
        GLES20.glCompileShader(shader);
        int[] compiled = new int[1];
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0);
        if (compiled[0] == 0) {
            String log = GLES20.glGetShaderInfoLog(shader);
            GLES20.glDeleteShader(shader);
            throw new IllegalStateException("GL shader did not compile: " + log);
        }
        return shader;
    }
}
