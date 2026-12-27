package local.pcphone;

import android.opengl.GLES20;
import android.opengl.GLES30;
import android.os.SystemClock;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

// Draws splat figures live on the AR thread, inside ArGlRenderer's frame and GL context (SplatLive for the maths and
// shaders). Needs an OpenGL ES 3 context: the splats go up once into an integer texture (texelFetch) and are drawn as
// one instanced quad each, in the order SplatSorter keeps fresh (an index per instance in a buffer that is replaced
// whenever a new order is ready; the previous order is drawn until then). A splat figure goes up the first time it is
// drawn and stays until its figure is gone (keepOnly), AR ends or the context goes (release). When the context is
// OpenGL ES 2, the program does not build, or the splats do not fit (texture too tall, GL error, memory), that figure
// shows its pictures instead (draws false), with the reason in the log.
final class ArSplatRenderer {

    static final int SPLAT_TEXTURE_UNIT = 3;

    private static final class Uploaded {
        final int texture;
        final int indexBuffer;
        final SplatSorter sorter;

        Uploaded(int texture, int indexBuffer, SplatSorter sorter) {
            this.texture = texture;
            this.indexBuffer = indexBuffer;
            this.sorter = sorter;
        }
    }

    private final int program;
    private final int cornerBuffer;
    private final int maxTextureSize;
    private final int corner;
    private final int index;
    private final Map<FigureMesh, Uploaded> uploaded = new HashMap<>();
    private final Map<FigureMesh, Boolean> refused = new HashMap<>();

    private ArSplatRenderer(int program, int cornerBuffer, int maxTextureSize) {
        this.program = program;
        this.cornerBuffer = cornerBuffer;
        this.maxTextureSize = maxTextureSize;
        corner = program == 0 ? -1 : GLES20.glGetAttribLocation(program, "a_corner");
        index = program == 0 ? -1 : GLES20.glGetAttribLocation(program, "a_index");
    }

    // On the AR thread with the context current. glVersion: the context's OpenGL ES major version.
    static ArSplatRenderer create(int glVersion) {
        if (glVersion < 3) {
            AppLog.info("npc splat live unavailable: needs OpenGL ES 3, the context is " + glVersion + "; splats show their pictures");
            return new ArSplatRenderer(0, 0, 0);
        }
        int program;
        try {
            program = ArMeshRenderer.program("splat", SplatLive.VERTEX_SHADER, SplatLive.FRAGMENT_SHADER);
        } catch (IllegalStateException failed) {
            AppLog.info("npc splat live unavailable: " + failed.getMessage() + "; splats show their pictures");
            return new ArSplatRenderer(0, 0, 0);
        }
        int[] buffer = new int[1];
        GLES20.glGenBuffers(1, buffer, 0);
        FloatBuffer corners = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        corners.put(new float[] {-1, -1, 1, -1, -1, 1, 1, 1}).position(0);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, buffer[0]);
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, 8 * 4, corners, GLES20.GL_STATIC_DRAW);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
        int[] size = new int[1];
        GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, size, 0);
        return new ArSplatRenderer(program, buffer[0], size[0]);
    }

    boolean draws(FigureMesh mesh) {
        return program != 0 && mesh != null && mesh.isSplat() && !refused.containsKey(mesh);
    }

    // One splat figure. modelView: view times model; projection: MeshLive.projection; width and height: the surface;
    // occlude: the depth texture is bound to unit 1 for this frame (depthTexel its texel size); depthRows:
    // MeshLive.depthRows. True when drawn.
    boolean draw(long id, FigureMesh mesh, float[] modelView, float[] projection, int width, int height, float alpha, float[] light,
                 boolean occlude, float[] depthTexel, float[] depthRows) {
        double[] axis = SplatLive.sortAxis(modelView);
        Uploaded splats = uploadedFor(id, mesh, axis);
        if (splats == null) {
            return false;
        }
        splats.sorter.request(axis);
        IntBuffer order = splats.sorter.take();
        if (order != null) {
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, splats.indexBuffer);
            GLES20.glBufferSubData(GLES20.GL_ARRAY_BUFFER, 0, splats.sorter.count() * 4, order);
            splats.sorter.done(order);
        }
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glDepthMask(false);
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        GLES20.glUseProgram(program);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + SPLAT_TEXTURE_UNIT);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, splats.texture);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "u_splats"), SPLAT_TEXTURE_UNIT);
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "u_modelView"), 1, false, modelView, 0);
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "u_projection"), 1, false, projection, 0);
        GLES20.glUniform2f(GLES20.glGetUniformLocation(program, "u_viewport"), width, height);
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "u_near"), (float) MeshLive.NEAR_M);
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "u_blur"), mesh.splats.mip ? SplatLive.MIP_BLUR_PX : SplatLive.BLUR_PX);
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "u_mip"), mesh.splats.mip ? 1f : 0f);
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "u_alpha"), alpha);
        GLES20.glUniform3f(GLES20.glGetUniformLocation(program, "u_light"), light[0], light[1], light[2]);
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "u_depth"), 1);
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "u_occlude"), occlude ? 1f : 0f);
        GLES20.glUniform2f(GLES20.glGetUniformLocation(program, "u_depthTexel"), depthTexel[0], depthTexel[1]);
        GLES20.glUniform3f(GLES20.glGetUniformLocation(program, "u_depthAcross"), depthRows[0], depthRows[1], depthRows[2]);
        GLES20.glUniform3f(GLES20.glGetUniformLocation(program, "u_depthDown"), depthRows[3], depthRows[4], depthRows[5]);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, cornerBuffer);
        GLES20.glVertexAttribPointer(corner, 2, GLES20.GL_FLOAT, false, 0, 0);
        GLES20.glEnableVertexAttribArray(corner);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, splats.indexBuffer);
        GLES30.glVertexAttribIPointer(index, 1, GLES20.GL_UNSIGNED_INT, 4, 0);
        GLES20.glEnableVertexAttribArray(index);
        GLES30.glVertexAttribDivisor(index, 1);
        GLES30.glDrawArraysInstanced(GLES20.GL_TRIANGLE_STRIP, 0, 4, splats.sorter.count());
        GLES30.glVertexAttribDivisor(index, 0);
        GLES20.glDisableVertexAttribArray(index);
        GLES20.glDisableVertexAttribArray(corner);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
        GLES20.glDepthMask(true);
        return true;
    }

    // The figure's texture and order buffer, uploaded on its first draw with its first order sorted at once; null when
    // the chip refused them (the figure then shows its pictures).
    private Uploaded uploadedFor(long id, FigureMesh mesh, double[] axis) {
        Uploaded known = uploaded.get(mesh);
        if (known != null) {
            return known;
        }
        if (corner < 0 || index < 0) {
            refuse(id, mesh, "the program has no a_corner or a_index");
            return null;
        }
        SplatCloud cloud = mesh.splats;
        int rows = SplatLive.rows(cloud.count);
        if (rows > maxTextureSize || SplatLive.TEXTURE_WIDTH > maxTextureSize) {
            refuse(id, mesh, "needs a " + SplatLive.TEXTURE_WIDTH + "x" + rows + " texture, the chip allows " + maxTextureSize);
            return null;
        }
        long started = SystemClock.elapsedRealtime();
        ByteBuffer packed;
        SplatSorter sorter;
        try {
            packed = mesh.takePackedSplats();
            sorter = new SplatSorter(cloud, ArMeter.splatSort);
        } catch (OutOfMemoryError tooBig) {
            refuse(id, mesh, "out of memory packing");
            return null;
        }
        clearErrors();
        int[] texture = new int[1];
        GLES20.glGenTextures(1, texture, 0);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + SPLAT_TEXTURE_UNIT);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture[0]);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 4);
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES30.GL_RGBA32UI, SplatLive.TEXTURE_WIDTH, rows, 0, GLES30.GL_RGBA_INTEGER,
            GLES20.GL_UNSIGNED_INT, packed);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        long sortStarted = System.nanoTime();
        IntBuffer first = sorter.sortNow(axis);
        long sortMs = (System.nanoTime() - sortStarted) / 1_000_000;
        int[] buffer = new int[1];
        GLES20.glGenBuffers(1, buffer, 0);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, buffer[0]);
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, cloud.count * 4, first, GLES20.GL_DYNAMIC_DRAW);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
        sorter.done(first);
        int error = GLES20.glGetError();
        Uploaded splats = new Uploaded(texture[0], buffer[0], sorter);
        if (error != GLES20.GL_NO_ERROR) {
            delete(splats);
            refuse(id, mesh, "GL error 0x" + Integer.toHexString(error));
            return null;
        }
        uploaded.put(mesh, splats);
        AppLog.info(String.format(Locale.ROOT, "npc splat live id=%d splats=%d upload_ms=%d sort_ms=%d vram_mb=%.1f",
            id, cloud.count, SystemClock.elapsedRealtime() - started, sortMs,
            (packed.capacity() + cloud.count * 4L) / 1048576.0));
        return splats;
    }

    private static void clearErrors() {
        int error = GLES20.glGetError();
        while (error != GLES20.GL_NO_ERROR) {
            error = GLES20.glGetError();
        }
    }

    private void refuse(long id, FigureMesh mesh, String why) {
        refused.put(mesh, Boolean.TRUE);
        AppLog.info("npc splat live refused id=" + id + ": " + why + "; the figure shows its pictures");
    }

    // Frees the texture and buffer of every splat figure not in the set (its figure was removed, wiped or replaced).
    void keepOnly(Set<FigureMesh> meshes) {
        Iterator<Map.Entry<FigureMesh, Uploaded>> each = uploaded.entrySet().iterator();
        while (each.hasNext()) {
            Map.Entry<FigureMesh, Uploaded> entry = each.next();
            if (!meshes.contains(entry.getKey())) {
                delete(entry.getValue());
                each.remove();
            }
        }
        refused.keySet().retainAll(meshes);
    }

    void release() {
        for (Uploaded splats : uploaded.values()) {
            delete(splats);
        }
        uploaded.clear();
        refused.clear();
        if (program != 0) {
            GLES20.glDeleteProgram(program);
            GLES20.glDeleteBuffers(1, new int[] {cornerBuffer}, 0);
        }
    }

    private static void delete(Uploaded splats) {
        splats.sorter.close();
        GLES20.glDeleteTextures(1, new int[] {splats.texture}, 0);
        GLES20.glDeleteBuffers(1, new int[] {splats.indexBuffer}, 0);
    }
}
