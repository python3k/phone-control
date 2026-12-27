package local.pcphone;

import android.opengl.GLES20;
import android.os.SystemClock;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

// Draws figures' meshes in 3D on the AR thread, inside ArGlRenderer's frame and GL context (MeshLive for the maths and
// the shaders): each mesh goes up once into vertex and index buffers (MeshChunks parts, 16-bit indices) the first time
// it is drawn and stays until its figure is gone (keepOnly), AR ends or the context goes (release; a new context at the
// next AR start uploads again). A mesh is drawn with the depth test against itself only (the depth buffer is cleared
// before each), blended over the camera picture, with the occlusion and light rules of the sprites. When the program
// does not build, the surface has no depth buffer, or a mesh does not fit on the chip, that figure is shown with its
// pictures instead (drawsMesh false).
final class ArMeshRenderer {

    private static final class Uploaded {
        final int[] vertexBuffers;
        final int[] indexBuffers;
        final int[] indexCounts;

        Uploaded(int parts) {
            vertexBuffers = new int[parts];
            indexBuffers = new int[parts];
            indexCounts = new int[parts];
        }
    }

    private final int program;
    private final boolean depthBuffer;
    private final Map<FigureMesh, Uploaded> uploaded = new HashMap<>();
    private final Map<FigureMesh, Boolean> refused = new HashMap<>();
    private final int position;
    private final int colour;
    private final int normal;

    private ArMeshRenderer(int program, boolean depthBuffer) {
        this.program = program;
        this.depthBuffer = depthBuffer;
        position = program == 0 ? -1 : GLES20.glGetAttribLocation(program, "a_position");
        colour = program == 0 ? -1 : GLES20.glGetAttribLocation(program, "a_colour");
        normal = program == 0 ? -1 : GLES20.glGetAttribLocation(program, "a_normal");
    }

    // On the AR thread with the context current. depthBits: the depth buffer of the context's surfaces.
    static ArMeshRenderer create(int depthBits) {
        if (!NpcMeshSettings.live) {
            AppLog.info("npc mesh live off (switch): meshes show their pictures");
        }
        if (depthBits <= 0) {
            AppLog.info("npc mesh live unavailable: no depth buffer, meshes show their pictures");
            return new ArMeshRenderer(0, false);
        }
        try {
            return new ArMeshRenderer(program(MeshLive.VERTEX_SHADER, MeshLive.FRAGMENT_SHADER), true);
        } catch (IllegalStateException failed) {
            AppLog.info("npc mesh live unavailable: " + failed.getMessage() + "; meshes show their pictures");
            return new ArMeshRenderer(0, false);
        }
    }

    boolean drawsMesh(FigureMesh mesh) {
        return program != 0 && depthBuffer && mesh != null && !mesh.isSplat() && !refused.containsKey(mesh);
    }

    // One figure's mesh. modelView: view times model; projection: MeshLive.projection; depthRows: MeshLive.depthRows;
    // occlude: the depth texture is bound to unit 1 for this frame (depthTexel its texel size). True when drawn.
    boolean draw(long id, FigureMesh mesh, float[] modelView, float[] projection, float alpha, float[] light, boolean occlude,
                 float[] depthTexel, float[] depthRows) {
        Uploaded parts = uploadedFor(id, mesh);
        if (parts == null) {
            return false;
        }
        GLES20.glDepthMask(true);
        GLES20.glClear(GLES20.GL_DEPTH_BUFFER_BIT);
        GLES20.glEnable(GLES20.GL_DEPTH_TEST);
        GLES20.glDepthFunc(GLES20.GL_LEQUAL);
        GLES20.glUseProgram(program);
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "u_modelView"), 1, false, modelView, 0);
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "u_projection"), 1, false, projection, 0);
        GLES20.glUniformMatrix3fv(GLES20.glGetUniformLocation(program, "u_normalMatrix"), 1, false, MeshLive.normalMatrix(modelView), 0);
        float[] towardLight = MeshRaster.LIGHT;
        GLES20.glUniform3f(GLES20.glGetUniformLocation(program, "u_lightDirection"), towardLight[0], towardLight[1], towardLight[2]);
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "u_shade"), NpcMeshSettings.shade && mesh.lit ? 1f : 0f);
        GLES20.glUniform3f(GLES20.glGetUniformLocation(program, "u_light"), light[0], light[1], light[2]);
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "u_alpha"), alpha);
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "u_depth"), 1);
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "u_occlude"), occlude ? 1f : 0f);
        GLES20.glUniform2f(GLES20.glGetUniformLocation(program, "u_depthTexel"), depthTexel[0], depthTexel[1]);
        GLES20.glUniform3f(GLES20.glGetUniformLocation(program, "u_depthAcross"), depthRows[0], depthRows[1], depthRows[2]);
        GLES20.glUniform3f(GLES20.glGetUniformLocation(program, "u_depthDown"), depthRows[3], depthRows[4], depthRows[5]);
        if (alpha < 1) {
            GLES20.glColorMask(false, false, false, false);
            drawParts(parts);
            GLES20.glColorMask(true, true, true, true);
        }
        drawParts(parts);
        for (int attribute : new int[] {position, colour, normal}) {
            if (attribute >= 0) {
                GLES20.glDisableVertexAttribArray(attribute);
            }
        }
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0);
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        return true;
    }

    // Every part once. A see-through mesh (tracking lost) is drawn twice, first into the depth buffer only, so only its
    // nearest surface shows through, not the ones behind it.
    private void drawParts(Uploaded parts) {
        for (int part = 0; part < parts.vertexBuffers.length; part++) {
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, parts.vertexBuffers[part]);
            GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, parts.indexBuffers[part]);
            attribute(position, 3, GLES20.GL_FLOAT, false, MeshChunks.POSITION_OFFSET);
            attribute(colour, 4, GLES20.GL_UNSIGNED_BYTE, true, MeshChunks.COLOUR_OFFSET);
            attribute(normal, 3, GLES20.GL_BYTE, true, MeshChunks.NORMAL_OFFSET);
            GLES20.glDrawElements(GLES20.GL_TRIANGLES, parts.indexCounts[part], GLES20.GL_UNSIGNED_SHORT, 0);
        }
    }

    private static void attribute(int location, int size, int type, boolean normalized, int offset) {
        if (location < 0) {
            return;
        }
        GLES20.glVertexAttribPointer(location, size, type, normalized, MeshChunks.STRIDE, offset);
        GLES20.glEnableVertexAttribArray(location);
    }

    // The mesh's buffers, uploaded on its first draw; null when the chip refused them (the figure then shows pictures).
    private Uploaded uploadedFor(long id, FigureMesh mesh) {
        Uploaded known = uploaded.get(mesh);
        if (known != null) {
            return known;
        }
        long started = SystemClock.elapsedRealtime();
        java.util.List<MeshChunks.Packed> packed;
        try {
            packed = mesh.takePacked();
        } catch (OutOfMemoryError tooBig) {
            refuse(id, mesh, "out of memory packing");
            return null;
        }
        Uploaded parts = new Uploaded(packed.size());
        GLES20.glGenBuffers(parts.vertexBuffers.length, parts.vertexBuffers, 0);
        GLES20.glGenBuffers(parts.indexBuffers.length, parts.indexBuffers, 0);
        clearErrors();
        for (int part = 0; part < packed.size(); part++) {
            MeshChunks.Packed one = packed.get(part);
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, parts.vertexBuffers[part]);
            GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, one.vertices.capacity(), one.vertices, GLES20.GL_STATIC_DRAW);
            GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, parts.indexBuffers[part]);
            GLES20.glBufferData(GLES20.GL_ELEMENT_ARRAY_BUFFER, one.indices.capacity(), one.indices, GLES20.GL_STATIC_DRAW);
            parts.indexCounts[part] = one.indexCount;
        }
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0);
        int error = GLES20.glGetError();
        if (error != GLES20.GL_NO_ERROR) {
            delete(parts);
            refuse(id, mesh, "GL error 0x" + Integer.toHexString(error));
            return null;
        }
        uploaded.put(mesh, parts);
        AppLog.info(String.format(Locale.ROOT, "npc mesh live id=%d triangles=%d parts=%d upload_ms=%d vram_mb=%.1f",
            id, mesh.triangleCount(), packed.size(), SystemClock.elapsedRealtime() - started, FigureMesh.bytes(packed) / 1048576.0));
        return parts;
    }

    private static void clearErrors() {
        int error = GLES20.glGetError();
        while (error != GLES20.GL_NO_ERROR) {
            error = GLES20.glGetError();
        }
    }

    private void refuse(long id, FigureMesh mesh, String why) {
        refused.put(mesh, Boolean.TRUE);
        AppLog.info("npc mesh live refused id=" + id + ": " + why + "; the figure shows its pictures");
    }

    // Frees the buffers of every mesh not in the set (its figure was removed, wiped or replaced).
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

    int uploadedCount() {
        return uploaded.size();
    }

    void release() {
        for (Uploaded parts : uploaded.values()) {
            delete(parts);
        }
        uploaded.clear();
        refused.clear();
        if (program != 0) {
            GLES20.glDeleteProgram(program);
        }
    }

    private static void delete(Uploaded parts) {
        GLES20.glDeleteBuffers(parts.vertexBuffers.length, parts.vertexBuffers, 0);
        GLES20.glDeleteBuffers(parts.indexBuffers.length, parts.indexBuffers, 0);
    }

    // The program, or an IllegalStateException with the compile or link log.
    static int program(String vertexSource, String fragmentSource) {
        return program("mesh", vertexSource, fragmentSource);
    }

    // As program, the messages naming what it is for (mesh, splat).
    static int program(String label, String vertexSource, String fragmentSource) {
        int vertex = shader(label, GLES20.GL_VERTEX_SHADER, vertexSource);
        int fragment;
        try {
            fragment = shader(label, GLES20.GL_FRAGMENT_SHADER, fragmentSource);
        } catch (IllegalStateException failed) {
            GLES20.glDeleteShader(vertex);
            throw failed;
        }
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
            throw new IllegalStateException(label + " program did not link: " + log);
        }
        return program;
    }

    private static int shader(String label, int type, String source) {
        int shader = GLES20.glCreateShader(type);
        GLES20.glShaderSource(shader, source);
        GLES20.glCompileShader(shader);
        int[] compiled = new int[1];
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0);
        if (compiled[0] == 0) {
            String log = GLES20.glGetShaderInfoLog(shader);
            GLES20.glDeleteShader(shader);
            throw new IllegalStateException(label + " " + (type == GLES20.GL_VERTEX_SHADER ? "vertex" : "fragment") + " shader did not compile: " + log);
        }
        return shader;
    }
}
