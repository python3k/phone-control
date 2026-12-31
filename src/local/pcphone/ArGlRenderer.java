package local.pcphone;

import android.graphics.Bitmap;
import android.opengl.EGLSurface;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.opengl.GLUtils;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

// Draws AR on the AR thread, in its own GL context: in each shown ArScreen, the window of the picture that ARCore's
// camera texture shows fills the pane at the picture's fit, and every placed figure is a flat, alpha-blended sprite
// facing the screen, standing on its anchor's projected feet as tall as its projected height, in the same rectangle
// the overlay's long press tests. A dashed yellow edge marks the figure taps still move. With occlusion on, ARCore's
// depth image is one more texture: the figure program hides the parts of a figure behind real surfaces. A figure with
// a live mesh (FigureMesh, npc-mesh-live) is drawn in 3D instead of its sprite (ArMeshRenderer, or ArSplatRenderer for
// a splat figure), with its shadow, outline and contact band from its front picture as before. A figure from a rigged GLB
// (NpcActor) is drawn skinned and animated by the full-screen viewer's own renderer (NpcGlRenderer: GPU skinning, morphs,
// the same shader) in this context when it is OpenGL ES 3, through the camera model's projection, with the room's light,
// the see-through look while tracking is lost and occlusion; the frame each pane drew it in goes to that pane
// (ArScreen.npcFramesDrawn) for the pose controls.
final class ArGlRenderer {

    // A placed figure for one frame: its feet and head in the picture, the two views it shows from here (the second
    // cross-faded over the first by secondWeight) and whether taps move it.
    static final class Figure {
        final NpcMath.Billboard billboard;
        final Bitmap picture;
        final Bitmap second;
        final double secondWeight;
        final boolean outlined;
        final double leanDegrees;
        final double feetDepthM;
        final double headDepthM;
        final NpcGround.ProjectedShadow shadow;
        // The first view's feet trim, across counted in the quad's width (widthPerHeight), as NpcStage.Sprite.
        final double[] footShift;
        // A live mesh drawn in 3D instead of the views (the blend is then its front picture, for the outline), its model
        // matrix (MeshLive.modelMatrix) and near and far depth (MeshLive.depthRange); null for a sprite.
        final long id;
        final FigureMesh mesh;
        final float[] model;
        final double[] depthRange;
        // An animated figure (drawn skinned instead of mesh or views, model then places its framed GLB), the bones'
        // world matrices of the pose it shows (for the controls' frame) and its pictures (its still mesh's, or null).
        final NpcActor actor;
        final float[] world;
        final FigureTextures pictures;

        Figure(NpcMath.Billboard billboard, NpcFigure.Blend blend, boolean outlined, double leanDegrees, double feetDepthM, double headDepthM,
               NpcGround.ProjectedShadow shadow, double[] footShift) {
            this(billboard, blend, outlined, leanDegrees, feetDepthM, headDepthM, shadow, footShift, 0, null, null, null);
        }

        Figure(NpcMath.Billboard billboard, NpcFigure.Blend blend, boolean outlined, double leanDegrees, double feetDepthM, double headDepthM,
               NpcGround.ProjectedShadow shadow, double[] footShift, long id, FigureMesh mesh, float[] model, double[] depthRange) {
            this(billboard, blend, outlined, leanDegrees, feetDepthM, headDepthM, shadow, footShift, id, mesh, model, depthRange, null, null, null);
        }

        // An animated figure.
        Figure(NpcMath.Billboard billboard, NpcFigure.Blend blend, boolean outlined, double leanDegrees, double feetDepthM, double headDepthM,
               NpcGround.ProjectedShadow shadow, double[] footShift, long id, NpcActor actor, float[] model, double[] depthRange, float[] world,
               FigureTextures pictures) {
            this(billboard, blend, outlined, leanDegrees, feetDepthM, headDepthM, shadow, footShift, id, null, model, depthRange, actor, world, pictures);
        }

        private Figure(NpcMath.Billboard billboard, NpcFigure.Blend blend, boolean outlined, double leanDegrees, double feetDepthM, double headDepthM,
                       NpcGround.ProjectedShadow shadow, double[] footShift, long id, FigureMesh mesh, float[] model, double[] depthRange,
                       NpcActor actor, float[] world, FigureTextures pictures) {
            this.actor = actor;
            this.world = world;
            this.pictures = pictures;
            this.id = id;
            this.mesh = mesh;
            this.model = model;
            this.depthRange = depthRange;
            this.billboard = billboard;
            this.picture = blend.first.picture;
            this.second = blend.second.picture;
            this.secondWeight = blend.blended() ? blend.secondWeight : 0;
            this.outlined = outlined;
            this.leanDegrees = leanDegrees;
            this.feetDepthM = feetDepthM;
            this.headDepthM = headDepthM;
            this.shadow = shadow;
            this.footShift = NpcFeet.inWidth(footShift, NpcStage.Sprite.aspect(picture), widthPerHeight());
        }

        // The wider of the two views: the quad drawn; each view is sampled centred in it at its own width.
        double widthPerHeight() {
            return Math.max(NpcStage.Sprite.aspect(picture), NpcStage.Sprite.aspect(second));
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
        + "attribute vec2 a_depthUv;\n"
        + "attribute float a_depth;\n"
        + "varying vec2 v_uv;\n"
        + "varying vec2 v_depthUv;\n"
        + "varying float v_depth;\n"
        + "void main() {\n"
        + "  v_uv = a_uv;\n"
        + "  v_depthUv = a_depthUv;\n"
        + "  v_depth = a_depth;\n"
        + "  gl_Position = vec4(a_position, 0.0, 1.0);\n"
        + "}\n";
    private static final String FIGURE_FRAGMENT =
        "#ifdef GL_FRAGMENT_PRECISION_HIGH\n"
        + "precision highp float;\n"
        + "#else\n"
        + "precision mediump float;\n"
        + "#endif\n"
        + "uniform sampler2D u_picture;\n"
        + "uniform sampler2D u_second;\n"
        + "uniform float u_mix;\n"
        + "uniform float u_scaleFirst;\n"
        + "uniform float u_scaleSecond;\n"
        + "uniform float u_alpha;\n"
        + "uniform float u_outlined;\n"
        + "uniform vec2 u_size;\n"
        + "uniform vec3 u_dash;\n"
        + "uniform sampler2D u_depth;\n"
        + "uniform float u_occlude;\n"
        + "uniform vec2 u_depthTexel;\n"
        + "uniform vec3 u_light;\n"
        + "uniform float u_soften;\n"
        + "uniform vec2 u_softStep;\n"
        + "uniform float u_showBand;\n"
        + "uniform vec4 u_band;\n"
        + "varying vec2 v_uv;\n"
        + "varying vec2 v_depthUv;\n"
        + "varying float v_depth;\n"
        + "vec4 centredAt(sampler2D picture, float scale, vec2 at) {\n"
        + "  vec2 uv = vec2(0.5 + (at.x - 0.5) * scale, at.y);\n"
        + "  if (uv.x < 0.0 || uv.x > 1.0) {\n"
        + "    return vec4(0.0);\n"
        + "  }\n"
        + "  return texture2D(picture, uv);\n"
        + "}\n"
        + "vec4 centred(sampler2D picture, float scale) {\n"
        + "  return centredAt(picture, scale, v_uv);\n"
        + "}\n"
        + "vec4 softened(sampler2D picture, float scale) {\n"
        + "  vec4 color = centred(picture, scale);\n"
        + "  if (u_soften > 0.5) {\n"
        + "    vec2 across = vec2(u_softStep.x, 0.0);\n"
        + "    vec2 down = vec2(0.0, u_softStep.y);\n"
        + "    color = color * 0.5 + (centredAt(picture, scale, v_uv + across) + centredAt(picture, scale, v_uv - across)\n"
        + "      + centredAt(picture, scale, v_uv + down) + centredAt(picture, scale, v_uv - down)) * 0.125;\n"
        + "  }\n"
        + "  return color;\n"
        + "}\n"
        + "void main() {\n"
        + "  vec4 picture = mix(softened(u_picture, u_scaleFirst), softened(u_second, u_scaleSecond), u_mix);\n"
        + "  picture.rgb = min(picture.rgb * u_light, vec3(picture.a));\n"
        + "  vec4 color = picture * u_alpha;\n"
        + ArOcclusion.shaderLines()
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
        + "  if (u_showBand > 0.5) {\n"
        + "    vec2 at = v_uv * u_size;\n"
        + "    vec2 low = u_band.xy * u_size;\n"
        + "    vec2 high = u_band.zw * u_size;\n"
        + "    bool onBand = all(greaterThan(at, low - u_dash.x)) && all(lessThan(at, high + u_dash.x));\n"
        + "    bool inBand = all(greaterThan(at, low + u_dash.x)) && all(lessThan(at, high - u_dash.x));\n"
        + "    if (onBand && !inBand) {\n"
        + "      color = vec4(0.0, 1.0, 1.0, 1.0);\n"
        + "    }\n"
        + "  }\n"
        + "  gl_FragColor = color;\n"
        + "}\n";
    private static final String SHADOW_FRAGMENT =
        "#ifdef GL_FRAGMENT_PRECISION_HIGH\n"
        + "precision highp float;\n"
        + "#else\n"
        + "precision mediump float;\n"
        + "#endif\n"
        + "uniform float u_alpha;\n"
        + "uniform sampler2D u_mask;\n"
        + "uniform sampler2D u_depth;\n"
        + "uniform float u_occlude;\n"
        + "uniform vec2 u_depthTexel;\n"
        + "varying vec2 v_uv;\n"
        + "varying vec2 v_depthUv;\n"
        + "varying float v_depth;\n"
        + "void main() {\n"
        + "  float shade = texture2D(u_mask, v_uv * 0.5 + 0.5).a;\n"
        + "  vec4 color = vec4(0.0, 0.0, 0.0, shade * u_alpha);\n"
        + ArOcclusion.shaderLines()
        + "  gl_FragColor = color;\n"
        + "}\n";
    private static final float[] FIGURE_UV = {0, 1, 1, 1, 0, 0, 1, 0};
    private static final float LOST_ALPHA = 0.5f;
    private static final float[] NO_LIGHT_CHANGE = {1, 1, 1};
    private static final float OUTLINE_DP = 1.5f;
    private static final float DASH_DP = 6f;
    private static final float GAP_DP = 4f;
    private static final int GIVE_UP_AFTER_FAILURES = 3;
    private static final int FIGURE_STRIDE = 7;

    private final OffscreenGl gl;
    private final int cameraTexture;
    private final int cameraProgram;
    private final int figureProgram;
    private final int shadowProgram;
    private final ArMeshRenderer meshes;
    private final ArSplatRenderer splats;
    private final boolean depthBuffer;
    private final boolean es3;
    private final Map<NpcActor, NpcGlRenderer> skinned = new HashMap<>();
    private final Set<NpcActor> skinnedRefused = new HashSet<>();
    private Set<NpcActor> keptActors = Collections.emptySet();
    private final Set<Long> skinnedDrawn = new HashSet<>();
    private long skinnedNanos;
    private final float[] dash;
    private final FloatBuffer cameraVertices = floats(16);
    private final FloatBuffer figureVertices = floats(4 * FIGURE_STRIDE);
    private final FloatBuffer shadowVertices = floats(NpcGround.SHADOW_CELLS * NpcGround.SHADOW_CELLS * 6 * FIGURE_STRIDE);
    private final float[] cameraUv = {0, 1, 1, 1, 0, 0, 1, 0};
    private final Map<ArScreen.Binding, EGLSurface> bound = new HashMap<>();
    private final Map<Bitmap, Integer> textures = new HashMap<>();
    private final Map<Bitmap, Boolean> usedTextures = new HashMap<>();
    private final Map<NpcGround.ShadowMask, Integer> maskTextures = new HashMap<>();
    private final Map<NpcGround.ShadowMask, Boolean> usedMasks = new HashMap<>();
    private int failures;
    private int depthTexture;
    private int depthWidth;
    private int depthHeight;
    private boolean depthReady;
    private ByteBuffer depthRows;
    private ArDepthCrop depthCrop = ArDepthCrop.WHOLE;
    private float lastFitWidth;
    private float lastFitHeight;
    private float[] viewNow;
    private ArCameraModel cameraNow;
    private Set<FigureMesh> keptMeshes = Collections.emptySet();
    private final Set<Long> meshesDrawn = new HashSet<>();
    private int meshTriangles;
    private long meshNanos;
    private int splatCount;
    private long splatNanos;

    private ArGlRenderer(OffscreenGl gl, int cameraTexture, int cameraProgram, int figureProgram, int shadowProgram, float density,
                         ArMeshRenderer meshes, ArSplatRenderer splats, boolean depthBuffer) {
        this.gl = gl;
        this.es3 = gl.version() >= 3;
        this.cameraTexture = cameraTexture;
        this.cameraProgram = cameraProgram;
        this.figureProgram = figureProgram;
        this.shadowProgram = shadowProgram;
        this.meshes = meshes;
        this.splats = splats;
        this.depthBuffer = depthBuffer;
        this.dash = new float[] {OUTLINE_DP * density, DASH_DP * density, (DASH_DP + GAP_DP) * density};
    }

    // On the AR thread with its context current; throws when this context cannot draw on screen.
    static ArGlRenderer create(OffscreenGl gl, int cameraTexture, float density) {
        if (!gl.drawsWindows()) {
            throw new IllegalStateException("no EGL config draws both offscreen and on screen");
        }
        int camera = program(CAMERA_VERTEX, CAMERA_FRAGMENT);
        int figure = program(FIGURE_VERTEX, FIGURE_FRAGMENT);
        int shadow = program(FIGURE_VERTEX, SHADOW_FRAGMENT);
        int[] depthBits = new int[1];
        GLES20.glGetIntegerv(GLES20.GL_DEPTH_BITS, depthBits, 0);
        return new ArGlRenderer(gl, cameraTexture, camera, figure, shadow, density, ArMeshRenderer.create(depthBits[0]),
            ArSplatRenderer.create(gl.version()), depthBits[0] > 0);
    }

    // Whether this mesh will be drawn in 3D (else its figure shows its views).
    boolean drawsMesh(FigureMesh mesh) {
        return mesh != null && mesh.isSplat() ? splats.draws(mesh) : meshes.drawsMesh(mesh);
    }

    // The meshes of every placed figure, drawn or not this frame: the others' buffers are freed after this frame.
    void keepMeshes(Set<FigureMesh> kept) {
        keptMeshes = kept;
    }

    // Whether this animated figure will be drawn skinned (an OpenGL ES 3 context with a depth buffer, live 3D on, and
    // its upload did not fail); else it stands still as its mesh or views.
    boolean drawsSkinned(NpcActor actor) {
        return es3 && depthBuffer && NpcMeshSettings.live && actor != null && !skinnedRefused.contains(actor);
    }

    // The animated figures still placed: the others' buffers are freed after this frame.
    void keepActors(Set<NpcActor> kept) {
        keptActors = kept;
    }

    // The animated figures drawn in the latest frame and the time their skinned draw calls took.
    Set<Long> skinnedDrawn() {
        return new HashSet<>(skinnedDrawn);
    }

    long skinnedNanos() {
        return skinnedNanos;
    }

    // The figures drawn as live meshes in the latest frame, their triangles and the time their draw calls took.
    Set<Long> meshesDrawn() {
        return new HashSet<>(meshesDrawn);
    }

    int meshTriangles() {
        return meshTriangles;
    }

    long meshNanos() {
        return meshNanos;
    }

    // The splats drawn live in the latest frame and the time their draw calls took.
    int splatCount() {
        return splatCount;
    }

    long splatNanos() {
        return splatNanos;
    }

    // ARCore's 16-bit depth image (little-endian millimetres, rowStride bytes per row) as the depth texture for this
    // frame's figures. Two bytes per pixel go up as luminance (low) and alpha (high).
    void depth(ByteBuffer millimetres, int width, int height, int rowStride) {
        ByteBuffer rows = millimetres;
        if (rowStride != width * 2) {
            if (depthRows == null || depthRows.capacity() < width * height * 2) {
                depthRows = ByteBuffer.allocateDirect(width * height * 2).order(ByteOrder.nativeOrder());
            }
            depthRows.clear();
            for (int row = 0; row < height; row++) {
                ByteBuffer line = millimetres.duplicate();
                line.position(row * rowStride);
                line.limit(row * rowStride + width * 2);
                depthRows.put(line);
            }
            depthRows.flip();
            rows = depthRows;
        } else {
            rows = millimetres.duplicate();
            rows.position(0);
        }
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
        if (depthTexture == 0) {
            int[] names = new int[1];
            GLES20.glGenTextures(1, names, 0);
            depthTexture = names[0];
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, depthTexture);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        } else {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, depthTexture);
        }
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1);
        if (width == depthWidth && height == depthHeight) {
            GLES20.glTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, width, height, GLES20.GL_LUMINANCE_ALPHA, GLES20.GL_UNSIGNED_BYTE, rows);
        } else {
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_LUMINANCE_ALPHA, width, height, 0, GLES20.GL_LUMINANCE_ALPHA, GLES20.GL_UNSIGNED_BYTE, rows);
            depthWidth = width;
            depthHeight = height;
        }
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 4);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        depthReady = true;
    }

    // No depth for this frame (occlusion off, or ARCore has none yet): figures draw whole.
    void noDepth() {
        depthReady = false;
    }

    // Texture coordinates of the window's corners (bottom left, bottom right, top left, top right), cut to 0..1.
    void cameraUv(float[] uv) {
        System.arraycopy(GlGeometry.clampToUnit(uv), 0, cameraUv, 0, 8);
    }

    // Where CPU image points lie in the depth image (ARCore's mapping of this camera config).
    void depthCrop(ArDepthCrop crop) {
        depthCrop = crop;
    }

    // Draws the frame into every shown screen; the number of screens drawn. Throws once screens keep failing.
    // shown: the window of the picture the texture shows (left, top, right, bottom shares); turn: the picture's turn from
    // the sensor image, which depth sampling turns back before its crop; steady: the steady picture's shift and crop (ArSteady), or null.
    // pose and camera: this frame's camera pose and CPU image camera model, for the live meshes.
    int draw(List<Figure> figures, boolean tracking, int pictureWidth, int pictureHeight, float[] shown, int turn, float[] steady,
             float[] pose, ArCameraModel camera) {
        sweep();
        viewNow = MeshLive.viewMatrix(pose);
        cameraNow = camera;
        meshesDrawn.clear();
        meshTriangles = 0;
        meshNanos = 0;
        skinnedDrawn.clear();
        skinnedNanos = 0;
        splatCount = 0;
        splatNanos = 0;
        int drawn = 0;
        boolean chatMeasured = false;
        for (ArScreen screen : ArScreen.live) {
            if (screen.drawable() && drawInto(screen, figures, tracking, pictureWidth, pictureHeight, shown, turn, steady)) {
                drawn++;
                if (!chatMeasured) {
                    ArMeter.shake.scale(lastFitWidth, lastFitHeight);
                    chatMeasured = screen.countsShown;
                }
            }
        }
        gl.backOffscreen();
        forgetUnusedTextures();
        meshes.keepOnly(keptMeshes);
        splats.keepOnly(keptMeshes);
        keepOnlySkinned(keptActors);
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
        meshes.release();
        splats.release();
        keepOnlySkinned(Collections.<NpcActor>emptySet());
        for (int texture : maskTextures.values()) {
            GLES20.glDeleteTextures(1, new int[] {texture}, 0);
        }
        maskTextures.clear();
        if (depthTexture != 0) {
            GLES20.glDeleteTextures(1, new int[] {depthTexture}, 0);
            depthTexture = 0;
        }
        GLES20.glDeleteProgram(cameraProgram);
        GLES20.glDeleteProgram(figureProgram);
        GLES20.glDeleteProgram(shadowProgram);
    }

    private boolean drawInto(ArScreen screen, List<Figure> figures, boolean tracking, int pictureWidth, int pictureHeight, float[] shown, int turn, float[] steady) {
        EGLSurface window = windowFor(screen.binding);
        if (window == null) {
            return false;
        }
        int width = screen.width;
        int height = screen.height;
        PictureFit fit = PictureFit.shown(width, height, 0, pictureWidth, pictureHeight, shown, screen.zoom, steady);
        if (fit == null) {
            return false;
        }
        lastFitWidth = fit.width;
        lastFitHeight = fit.height;
        if (!gl.drawInto(window)) {
            failed("eglMakeCurrent " + OffscreenGl.lastError());
            return false;
        }
        GLES20.glViewport(0, 0, width, height);
        GLES20.glClearColor(0, 0, 0, 1);
        if (depthBuffer) {
            GLES20.glDepthMask(true);
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);
        } else {
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
        }
        drawCamera(fit, width, height, shown);
        drawFigures(screen, fit, width, height, figures, tracking, turn);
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

    private void drawFigures(ArScreen screen, PictureFit fit, int width, int height, List<Figure> figures, boolean tracking, int turn) {
        if (figures.isEmpty()) {
            screen.npcFramesDrawn(Collections.<Long, NpcScreen>emptyMap());
            return;
        }
        Map<Long, NpcScreen> npcFrames = new HashMap<>();
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        drawShadows(fit, width, height, figures, tracking, turn);
        boolean matchLight = NpcGroundSettings.light;
        float[] light = matchLight ? NpcGroundSettings.lightFactors : NO_LIGHT_CHANGE;
        boolean showBand = NpcGroundSettings.debug;
        float alpha = tracking ? 1f : LOST_ALPHA;
        for (Figure figure : figures) {
            boolean asMesh = figure.actor != null ? drawSkinned(figure, fit, width, height, turn, alpha, light, npcFrames)
                : figure.mesh != null && drawMesh(figure, fit, width, height, turn, alpha, light);
            if (asMesh && !figure.outlined && !showBand) {
                continue;
            }
            Integer texture = textureOf(figure.picture);
            Integer secondTexture = figure.secondWeight > 0 ? textureOf(figure.second) : texture;
            if (texture == null || secondTexture == null) {
                continue;
            }
            double widthPerHeight = figure.widthPerHeight();
            float[] sprite = spriteOnSurface(figure.billboard, widthPerHeight,
                figure.leanDegrees, figure.footShift, fit);
            if (sprite == null) {
                continue;
            }
            useFigureProgram(asMesh ? 0f : alpha, light, matchLight);
            float[] at = GlGeometry.pixelsToNdc(sprite, width, height);
            float[] depthUv = ArOcclusion.depthUv(sprite, fit, turn, depthCrop);
            figureVertices.clear();
            for (int corner = 0; corner < 4; corner++) {
                figureVertices.put(at[corner * 2]);
                figureVertices.put(at[corner * 2 + 1]);
                figureVertices.put(FIGURE_UV[corner * 2]);
                figureVertices.put(FIGURE_UV[corner * 2 + 1]);
                figureVertices.put(depthUv[corner * 2]);
                figureVertices.put(depthUv[corner * 2 + 1]);
                figureVertices.put((float) (corner < 2 ? figure.feetDepthM : figure.headDepthM));
            }
            GLES20.glActiveTexture(GLES20.GL_TEXTURE2);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, secondTexture);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
            GLES20.glUniform1f(GLES20.glGetUniformLocation(figureProgram, "u_mix"), (float) figure.secondWeight);
            GLES20.glUniform1f(GLES20.glGetUniformLocation(figureProgram, "u_scaleFirst"), (float) (widthPerHeight / NpcStage.Sprite.aspect(figure.picture)));
            GLES20.glUniform1f(GLES20.glGetUniformLocation(figureProgram, "u_scaleSecond"), (float) (widthPerHeight / NpcStage.Sprite.aspect(figure.second)));
            GLES20.glUniform1f(GLES20.glGetUniformLocation(figureProgram, "u_outlined"), figure.outlined ? 1f : 0f);
            float across = (float) Math.hypot(sprite[2] - sprite[0], sprite[3] - sprite[1]);
            float tall = (float) Math.hypot(sprite[4] - sprite[0], sprite[5] - sprite[1]);
            GLES20.glUniform2f(GLES20.glGetUniformLocation(figureProgram, "u_size"), across, tall);
            GLES20.glUniform2f(GLES20.glGetUniformLocation(figureProgram, "u_softStep"),
                NpcGround.SOFTEN_PX / Math.max(1f, across), NpcGround.SOFTEN_PX / Math.max(1f, tall));
            showBand(showBand ? NpcFeet.known(figure.picture) : null, widthPerHeight / NpcStage.Sprite.aspect(figure.picture));
            drawFigureStrip();
        }
        GLES20.glDisable(GLES20.GL_BLEND);
        screen.npcFramesDrawn(npcFrames);
    }

    // An animated figure skinned through this frame's camera and this pane's fit (NpcGlRenderer, uploaded on its first
    // draw); its frame for the controls goes into frames. False when it could not be drawn (it then shows its views).
    private boolean drawSkinned(Figure figure, PictureFit fit, int width, int height, int turn, float alpha, float[] light,
                                Map<Long, NpcScreen> frames) {
        if (viewNow == null || cameraNow == null || !drawsSkinned(figure.actor)) {
            return false;
        }
        long from = System.nanoTime();
        NpcActor actor = figure.actor;
        NpcGlRenderer skin = skinnedFor(figure.id, actor, figure.pictures);
        if (skin == null) {
            return false;
        }
        float[] glbToWorld = ArNpcMath.glbToWorld(figure.model, actor.fit.matrix);
        float[] modelView = MeshLive.multiply(viewNow, glbToWorld);
        float[] projection = MeshLive.projection(cameraNow, turn, fit, width, height, figure.depthRange[0], figure.depthRange[1]);
        float[] mvp = MeshLive.multiply(projection, modelView);
        float[] texel = depthReady ? new float[] {1f / depthWidth, 1f / depthHeight} : new float[] {0, 0};
        if (depthReady) {
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + NpcGlRenderer.DEPTH_UNIT);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, depthTexture);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        }
        skin.scene(light, alpha, depthReady, texel, MeshLive.depthRows(fit, turn, depthCrop, height));
        GLES20.glDepthMask(true);
        GLES20.glClear(GLES20.GL_DEPTH_BUFFER_BIT);
        NpcPlayer player = actor.animator.player;
        float[] normals = MeshLive.normalMatrix(modelView);
        boolean shaded = NpcMeshSettings.shade && !actor.model.unlit();
        if (alpha < 1) {
            // See-through: its nearest surface only, as ArMeshRenderer does.
            GLES20.glColorMask(false, false, false, false);
            skin.draw(player.palette(), player.morphWeights(), mvp, normals, shaded);
            GLES20.glColorMask(true, true, true, true);
        }
        skin.draw(player.palette(), player.morphWeights(), mvp, normals, shaded);
        // Back to this frame's state for the sprites drawn after it.
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        if (figure.world != null) {
            frames.put(figure.id, new NpcScreen(mvp, width, height, figure.world));
        }
        skinnedDrawn.add(figure.id);
        skinnedNanos += System.nanoTime() - from;
        return true;
    }

    // The actor's renderer, uploaded on its first draw; null when the upload failed (the figure then stands still).
    private NpcGlRenderer skinnedFor(long id, NpcActor actor, FigureTextures pictures) {
        NpcGlRenderer known = skinned.get(actor);
        if (known != null) {
            return known;
        }
        long started = android.os.SystemClock.elapsedRealtime();
        NpcGlRenderer fresh = new NpcGlRenderer();
        try {
            fresh.upload(actor.mesh, actor.rig().paletteSize(), actor.model, NpcGlRenderer.picturesOf(actor.model, pictures));
        } catch (RuntimeException | OutOfMemoryError failed) {
            skinnedRefused.add(actor);
            AppLog.info("npc ar skinned refused id=" + id + ": " + failed.getMessage() + "; the figure stands still");
            try {
                fresh.release();
            } catch (RuntimeException ignored) {
                // Half uploaded: what went up is freed with the context.
            }
            return null;
        }
        skinned.put(actor, fresh);
        AppLog.info(String.format(java.util.Locale.ROOT, "npc ar skinned id=%d upload_ms=%d buffers_mb=%.1f textures_mb=%.1f joints=%d morphs=%d",
            id, android.os.SystemClock.elapsedRealtime() - started, fresh.bufferBytes / 1048576.0, fresh.textureBytes / 1048576.0,
            actor.rig().jointCount, actor.rig().morphs.size()));
        return fresh;
    }

    private void keepOnlySkinned(Set<NpcActor> kept) {
        Iterator<Map.Entry<NpcActor, NpcGlRenderer>> each = skinned.entrySet().iterator();
        while (each.hasNext()) {
            Map.Entry<NpcActor, NpcGlRenderer> entry = each.next();
            if (!kept.contains(entry.getKey())) {
                entry.getValue().release();
                each.remove();
            }
        }
        skinnedRefused.retainAll(kept);
    }

    // The sprite program with this frame's shared values; alpha 0 draws only the outline and the band (over a mesh).
    private void useFigureProgram(float alpha, float[] light, boolean matchLight) {
        GLES20.glUseProgram(figureProgram);
        GLES20.glUniform1f(GLES20.glGetUniformLocation(figureProgram, "u_alpha"), alpha);
        GLES20.glUniform3f(GLES20.glGetUniformLocation(figureProgram, "u_dash"), dash[0], dash[1], dash[2]);
        GLES20.glUniform1i(GLES20.glGetUniformLocation(figureProgram, "u_picture"), 0);
        GLES20.glUniform3f(GLES20.glGetUniformLocation(figureProgram, "u_light"), light[0], light[1], light[2]);
        GLES20.glUniform1f(GLES20.glGetUniformLocation(figureProgram, "u_soften"), matchLight ? 1f : 0f);
        GLES20.glUniform1i(GLES20.glGetUniformLocation(figureProgram, "u_second"), 2);
        useDepth(figureProgram);
    }

    // The figure's mesh in 3D through this frame's camera and this pane's fit; false when it could not be drawn.
    private boolean drawMesh(Figure figure, PictureFit fit, int width, int height, int turn, float alpha, float[] light) {
        if (viewNow == null || cameraNow == null || !drawsMesh(figure.mesh)) {
            return false;
        }
        long from = System.nanoTime();
        float[] modelView = MeshLive.multiply(viewNow, figure.model);
        float[] projection = MeshLive.projection(cameraNow, turn, fit, width, height, figure.depthRange[0], figure.depthRange[1]);
        float[] texel = depthReady ? new float[] {1f / depthWidth, 1f / depthHeight} : new float[] {0, 0};
        if (depthReady) {
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, depthTexture);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        }
        if (figure.mesh.isSplat()) {
            boolean drawn = splats.draw(figure.id, figure.mesh, modelView, projection, width, height, alpha, light, depthReady, texel,
                MeshLive.depthRows(fit, turn, depthCrop, height));
            if (drawn && meshesDrawn.add(figure.id)) {
                splatCount += figure.mesh.splats.count;
            }
            splatNanos += System.nanoTime() - from;
            return drawn;
        }
        boolean drawn = meshes.draw(figure.id, figure.mesh, modelView, projection, alpha, light, depthReady, texel,
            MeshLive.depthRows(fit, turn, depthCrop, height));
        if (drawn && meshesDrawn.add(figure.id)) {
            meshTriangles += figure.mesh.triangleCount();
        }
        meshNanos += System.nanoTime() - from;
        return drawn;
    }

    // The contact band's outline over the figure (debug), as texture coordinates: left, top, right, bottom.
    // The first view is drawn centred in the quad, narrower by scale (quad width over its own width), so the band's
    // left and right move in towards the middle by the same factor.
    private void showBand(NpcGround.Contact contact, double scale) {
        boolean shown = contact != null && contact.found;
        GLES20.glUniform1f(GLES20.glGetUniformLocation(figureProgram, "u_showBand"), shown ? 1f : 0f);
        if (shown) {
            float[] band = bandInQuad(bandRect(contact), scale);
            GLES20.glUniform4f(GLES20.glGetUniformLocation(figureProgram, "u_band"), band[0], band[1], band[2], band[3]);
        }
    }

    // A band in picture shares as shares of a quad scale times as wide, the picture centred in it.
    static float[] bandInQuad(float[] band, double scale) {
        if (scale <= 0) {
            return band;
        }
        return new float[] {(float) (0.5 + (band[0] - 0.5) / scale), band[1], (float) (0.5 + (band[2] - 0.5) / scale), band[3]};
    }

    // The contact band in picture shares from the top left: left, top, right, bottom.
    static float[] bandRect(NpcGround.Contact contact) {
        float bottom = (float) (contact.heightPx - contact.marginPx) / contact.heightPx;
        float top = bottom - (float) contact.bandPx / contact.heightPx;
        return new float[] {(float) contact.leftShare, top, (float) contact.rightShare, bottom};
    }

    // Every figure's contact shadow, before any figure, so no shadow ever covers a figure: a grid over the footprint on
    // the floor, each point where the camera model puts it, so the mask follows the perspective.
    private void drawShadows(PictureFit fit, int width, int height, List<Figure> figures, boolean tracking, int turn) {
        String style = NpcGroundSettings.shadow;
        if (NpcGround.SHADOW_OFF.equals(style)) {
            return;
        }
        GLES20.glUseProgram(shadowProgram);
        GLES20.glUniform1f(GLES20.glGetUniformLocation(shadowProgram, "u_alpha"), tracking ? 1f : LOST_ALPHA);
        GLES20.glUniform1i(GLES20.glGetUniformLocation(shadowProgram, "u_mask"), 0);
        useDepth(shadowProgram);
        for (Figure figure : figures) {
            if (figure.shadow == null || figure.shadow.mask == null) {
                continue;
            }
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, maskTexture(figure.shadow.mask));
            int count = shadowMesh(figure.shadow, fit, width, height, turn);
            drawTriangles(shadowProgram, shadowVertices, count);
        }
    }

    // The shadow's grid cells as triangles (position, footprint coordinates, depth image coordinates, camera depth); the
    // number of vertices.
    private int shadowMesh(NpcGround.ProjectedShadow shadow, PictureFit fit, int width, int height, int turn) {
        int side = shadow.side();
        float[] pixels = new float[side * side * 2];
        for (int at = 0; at < side * side; at++) {
            pixels[at * 2] = fit.x(shadow.shares[at * 2]);
            pixels[at * 2 + 1] = fit.y(shadow.shares[at * 2 + 1]);
        }
        float[] ndc = GlGeometry.pixelsToNdc(pixels, width, height);
        float[] depthUv = ArOcclusion.depthUv(pixels, fit, turn, depthCrop);
        shadowVertices.clear();
        int[] cell = {0, 1, side, 1, side + 1, side};
        for (int row = 0; row < shadow.cells; row++) {
            for (int column = 0; column < shadow.cells; column++) {
                int origin = row * side + column;
                for (int step : cell) {
                    int at = origin + step;
                    shadowVertices.put(ndc[at * 2]);
                    shadowVertices.put(ndc[at * 2 + 1]);
                    shadowVertices.put(-1f + 2f * (at % side) / shadow.cells);
                    shadowVertices.put(-1f + 2f * (at / side) / shadow.cells);
                    shadowVertices.put(depthUv[at * 2]);
                    shadowVertices.put(depthUv[at * 2 + 1]);
                    shadowVertices.put(shadow.depthM[at]);
                }
            }
        }
        return shadow.cells * shadow.cells * 6;
    }

    private void useDepth(int program) {
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "u_depth"), 1);
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "u_occlude"), depthReady ? 1f : 0f);
        if (depthReady) {
            GLES20.glUniform2f(GLES20.glGetUniformLocation(program, "u_depthTexel"), 1f / depthWidth, 1f / depthHeight);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, depthTexture);
        }
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
    }

    // The figure's sprite corners in surface pixels (bottom left, bottom right, top left, top right), leaned around the
    // feet; null when it is under a pixel tall.
    static float[] spriteOnSurface(NpcMath.Billboard b, double widthPerHeight, double leanDegrees, PictureFit fit) {
        return spriteOnSurface(b, widthPerHeight, leanDegrees, NpcFeet.NO_SHIFT, fit);
    }

    // As above, with the picture moved so its real feet (footShift: NpcFeet.shift) stand on the anchor.
    static float[] spriteOnSurface(NpcMath.Billboard b, double widthPerHeight, double leanDegrees, double[] footShift, PictureFit fit) {
        float feetX = fit.x((float) b.feetX);
        float feetY = fit.y((float) b.feetY);
        float headX = fit.x((float) b.headX);
        float headY = fit.y((float) b.headY);
        if (Math.hypot(headX - feetX, headY - feetY) < 1) {
            return null;
        }
        return NpcMath.spriteCorners(feetX, feetY, headX, headY, b.upX, b.upY, widthPerHeight, leanDegrees, footShift[0], footShift[1]);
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

    private void drawFigureStrip() {
        drawFigureVertices(figureProgram, figureVertices, GLES20.GL_TRIANGLE_STRIP, 4);
    }

    private static void drawTriangles(int program, FloatBuffer vertices, int count) {
        drawFigureVertices(program, vertices, GLES20.GL_TRIANGLES, count);
    }

    private static void drawFigureVertices(int program, FloatBuffer vertices, int mode, int count) {
        int position = GLES20.glGetAttribLocation(program, "a_position");
        int uv = GLES20.glGetAttribLocation(program, "a_uv");
        int depthUv = GLES20.glGetAttribLocation(program, "a_depthUv");
        int depth = GLES20.glGetAttribLocation(program, "a_depth");
        int[] attributes = {position, uv, depthUv, depth};
        int[] sizes = {2, 2, 2, 1};
        int offset = 0;
        for (int at = 0; at < attributes.length; at++) {
            if (attributes[at] >= 0) {
                vertices.position(offset);
                GLES20.glVertexAttribPointer(attributes[at], sizes[at], GLES20.GL_FLOAT, false, FIGURE_STRIDE * 4, vertices);
                GLES20.glEnableVertexAttribArray(attributes[at]);
            }
            offset += sizes[at];
        }
        GLES20.glDrawArrays(mode, 0, count);
        for (int attribute : attributes) {
            if (attribute >= 0) {
                GLES20.glDisableVertexAttribArray(attribute);
            }
        }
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

    // The mask as an alpha texture, row 0 (near) at t = 0, made once per mask.
    private int maskTexture(NpcGround.ShadowMask mask) {
        usedMasks.put(mask, Boolean.TRUE);
        Integer known = maskTextures.get(mask);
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
        ByteBuffer alpha = ByteBuffer.allocateDirect(mask.alpha.length).order(ByteOrder.nativeOrder());
        alpha.put(mask.alpha).flip();
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1);
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_ALPHA, mask.width, mask.height, 0, GLES20.GL_ALPHA, GLES20.GL_UNSIGNED_BYTE, alpha);
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 4);
        maskTextures.put(mask, names[0]);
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
        Iterator<Map.Entry<NpcGround.ShadowMask, Integer>> eachMask = maskTextures.entrySet().iterator();
        while (eachMask.hasNext()) {
            Map.Entry<NpcGround.ShadowMask, Integer> entry = eachMask.next();
            if (!usedMasks.containsKey(entry.getKey())) {
                GLES20.glDeleteTextures(1, new int[] {entry.getValue()}, 0);
                eachMask.remove();
            }
        }
        usedMasks.clear();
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
