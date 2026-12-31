package local.pcphone;

import android.graphics.Bitmap;
import android.opengl.GLES20;
import android.opengl.GLES30;
import android.opengl.GLUtils;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

// Draws a rigged GLB (NpcGlMesh) with OpenGL ES 3 on the GL thread of the animated view (NpcView): skinning in the
// vertex shader from a palette of joint matrices in a float texture (PALETTE_UNIT, four texels per matrix, one row per
// entry, so 163 joints and more fit without the uniform limits), morph target offsets from a second float texture
// (MORPH_UNIT) weighted per frame, then MeshRaster's soft two-sided light (MeshLive's, ported to GLSL ES 3.00) and the
// material's picture (TEXTURE_UNIT, mipmapped) with the material's alpha as glTF says (OPAQUE ignores it, MASK cuts
// below alphaCutoff, BLEND groups go in a second pass after the solid ones, back to front by their centres, depth
// tested but not written; pictures with alpha come unpremultiplied and go up as they are). Everything goes up once (upload) and is freed with release or when the
// context goes; a failure is thrown as an IllegalStateException with the reason, so the view can fall back to the
// processor's pictures.
final class NpcGlRenderer {

    static final int TEXTURE_UNIT = 0;
    // Clear of the AR frame's units (ArGlRenderer: 1 the depth image, 2 a sprite's second view; ArMeshRenderer: 4).
    static final int PALETTE_UNIT = 5;
    static final int MORPH_UNIT = 6;
    // ARCore's depth image for occlusion over the camera picture (ArGlRenderer binds it there).
    static final int DEPTH_UNIT = 1;

    static final String VERTEX_SHADER =
        "#version 300 es\n"
        + "precision highp float;\n"
        + "precision highp int;\n"
        + "precision highp sampler2D;\n"
        + "layout(location = 0) in vec3 a_position;\n"
        + "layout(location = 1) in vec3 a_normal;\n"
        + "layout(location = 2) in vec2 a_uv;\n"
        + "layout(location = 3) in vec4 a_colour;\n"
        + "layout(location = 4) in uvec4 a_joints;\n"
        + "layout(location = 5) in vec4 a_weights;\n"
        + "layout(location = 6) in int a_vertex;\n"
        + "uniform sampler2D u_palette;\n"
        + "uniform sampler2D u_morphs;\n"
        + "uniform int u_morphCount;\n"
        + "uniform ivec4 u_morphRange[" + NpcGlMesh.MAX_MORPHS + "];\n"
        + "uniform vec4 u_morphWeight[" + NpcGlMesh.MAX_MORPHS / 4 + "];\n"
        + "uniform mat4 u_mvp;\n"
        + "uniform mat3 u_normalMatrix;\n"
        + "uniform vec3 u_lightDirection;\n"
        + "uniform float u_shade;\n"
        + "out vec2 v_uv;\n"
        + "out vec3 v_colour;\n"
        + "out highp float v_depth;\n"
        + "mat4 joint(uint j) {\n"
        + "  int row = int(j);\n"
        + "  return mat4(texelFetch(u_palette, ivec2(0, row), 0), texelFetch(u_palette, ivec2(1, row), 0),\n"
        + "              texelFetch(u_palette, ivec2(2, row), 0), texelFetch(u_palette, ivec2(3, row), 0));\n"
        + "}\n"
        + "void main() {\n"
        + "  vec3 p = a_position;\n"
        + "  for (int i = 0; i < " + NpcGlMesh.MAX_MORPHS + "; i++) {\n"
        + "    if (i >= u_morphCount) break;\n"
        + "    float w = u_morphWeight[i / 4][i % 4];\n"
        + "    ivec4 range = u_morphRange[i];\n"
        + "    if (w != 0.0 && a_vertex >= range.x && a_vertex < range.y) {\n"
        + "      int at = range.z + a_vertex - range.x;\n"
        + "      p += w * texelFetch(u_morphs, ivec2(at % " + NpcGlMesh.MORPH_TEXTURE_WIDTH + ", at / " + NpcGlMesh.MORPH_TEXTURE_WIDTH + "), 0).xyz;\n"
        + "    }\n"
        + "  }\n"
        + "  mat4 skin = a_weights.x * joint(a_joints.x) + a_weights.y * joint(a_joints.y)\n"
        + "            + a_weights.z * joint(a_joints.z) + a_weights.w * joint(a_joints.w);\n"
        + "  vec4 posed = skin * vec4(p, 1.0);\n"
        + "  vec3 normal = u_normalMatrix * (mat3(skin) * a_normal);\n"
        + "  float facing = abs(dot(normal, u_lightDirection)) / max(length(normal), 0.0001);\n"
        + "  float shade = mix(1.0, " + glsl(MeshRaster.AMBIENT) + " + " + glsl(1 - MeshRaster.AMBIENT) + " * facing, u_shade);\n"
        + "  v_colour = a_colour.rgb * shade;\n"
        + "  v_uv = a_uv;\n"
        + "  gl_Position = u_mvp * posed;\n"
        + "  v_depth = gl_Position.w;\n"
        + "}\n";

    // The colour comes out premultiplied by u_fade (and, over the camera picture, by how much of it real surfaces leave
    // visible: ArOcclusion's test against ARCore's depth image, at the fragment's camera depth v_depth, the clip w of a
    // perspective projection); see-through BLEND groups keep their own alpha unpremultiplied for their blend pass. The
    // full-screen view leaves the defaults (light 1, fade 1, no occlusion), which change nothing.
    static final String FRAGMENT_SHADER =
        "#version 300 es\n"
        + "precision mediump float;\n"
        + "uniform sampler2D u_texture;\n"
        + "uniform float u_textured;\n"
        + "uniform int u_alphaMode;\n"
        + "uniform float u_alphaCutoff;\n"
        + "uniform float u_alpha;\n"
        + "uniform vec3 u_light;\n"
        + "uniform float u_fade;\n"
        + "uniform highp sampler2D u_depth;\n"
        + "uniform float u_occlude;\n"
        + "uniform highp vec2 u_depthTexel;\n"
        + "uniform highp vec3 u_depthAcross;\n"
        + "uniform highp vec3 u_depthDown;\n"
        + "in vec2 v_uv;\n"
        + "in vec3 v_colour;\n"
        + "in highp float v_depth;\n"
        + "out vec4 fragColour;\n"
        + "void main() {\n"
        + "  vec4 texel = u_textured > 0.5 ? texture(u_texture, v_uv) : vec4(1.0);\n"
        + "  vec3 colour = min(v_colour * texel.rgb * u_light, vec3(1.0));\n"
        + "  float alpha = u_alpha * texel.a;\n"
        + "  if (u_alphaMode == " + GlbModel.ALPHA_MASK + " && alpha < u_alphaCutoff) discard;\n"
        + "  float solid = u_alphaMode == " + GlbModel.ALPHA_BLEND + " ? alpha : 1.0;\n"
        + "  vec4 color = vec4(colour, 1.0) * u_fade;\n"
        + "  highp vec3 onSurface = vec3(gl_FragCoord.xy, 1.0);\n"
        + "  highp vec2 v_depthUv = vec2(dot(u_depthAcross, onSurface), dot(u_depthDown, onSurface));\n"
        + ArOcclusion.shaderLines().replace("texture2D(", "texture(").replace("    float tolerance", "    highp float tolerance")
            .replace("        float real", "        highp float real").replace("        vec4 depthTexel", "        highp vec4 depthTexel")
        + "  fragColour = u_alphaMode == " + GlbModel.ALPHA_BLEND + " ? vec4(colour, solid * color.a) : color;\n"
        + "}\n";

    private int program;
    private int vertexArray;
    private int vertexBuffer;
    private int[] indexBuffers = new int[0];
    private int[] indexCounts = new int[0];
    private int[] groupImages = new int[0];
    private int[] groupAlphaModes = new int[0];
    private float[] groupCutoffs = new float[0];
    private float[] groupAlphas = new float[0];
    private float[] groupCentres = new float[0];
    private Integer[] blendOrder = new Integer[0];
    private int[] textures = new int[0];
    private int paletteTexture;
    private int morphTexture;
    private int paletteRows;
    private FloatBuffer paletteData;
    private int morphCount;
    private int[] morphRanges = new int[0];
    private final float[] morphWeights = new float[NpcGlMesh.MAX_MORPHS];
    private int uMvp;
    private int uNormalMatrix;
    private int uLight;
    private int uShade;
    private int uTextured;
    private int uAlphaMode;
    private int uAlphaCutoff;
    private int uAlpha;
    private int uMorphCount;
    private int uMorphWeight;
    private int uLightFactors;
    private int uFade;
    private int uOcclude;
    private int uDepthTexel;
    private int uDepthAcross;
    private int uDepthDown;
    private final float[] sceneLight = {1, 1, 1};
    private float sceneFade = 1;
    private boolean sceneOcclude;
    private final float[] sceneTexel = new float[2];
    private final float[] sceneRows = new float[6];
    long textureBytes;
    long bufferBytes;

    // Decodes picture i of the GLB (on the GL thread when a new context needs them again); null when it cannot.
    interface Pictures {
        Bitmap take(int image);

        int count();

        int[] wrap(int image);
    }

    // The GLB's pictures for an upload: those a still mesh already decoded (FigureTextures, handed out once), else decoded
    // from the file's bytes, unpremultiplied, at most the 3D texture size setting and 4096 px on a side.
    static Pictures picturesOf(GlbModel model, FigureTextures decoded) {
        int maxPx = Math.min(FigureTextureSettings.maxPx, 4096);
        return new Pictures() {
            @Override
            public Bitmap take(int image) {
                Bitmap ready = decoded == null ? null : decoded.take(image, maxPx);
                return ready != null ? ready : FigureTextures.decode(model.images.get(image).bytes, maxPx, false);
            }

            @Override
            public int count() {
                return model.images.size();
            }

            @Override
            public int[] wrap(int image) {
                for (GlbModel.Material material : model.materials) {
                    if (material.image == image) {
                        return new int[] {material.wrapS, material.wrapT};
                    }
                }
                return new int[] {GlbModel.WRAP_REPEAT, GlbModel.WRAP_REPEAT};
            }
        };
    }

    // Builds the program and uploads the mesh, its pictures and the palette and morph textures. On the GL thread.
    void upload(NpcGlMesh mesh, int paletteSize, GlbModel model, Pictures pictures) {
        program = ArMeshRenderer.program("npc skinned", VERTEX_SHADER, FRAGMENT_SHADER);
        uMvp = GLES20.glGetUniformLocation(program, "u_mvp");
        uNormalMatrix = GLES20.glGetUniformLocation(program, "u_normalMatrix");
        uLight = GLES20.glGetUniformLocation(program, "u_lightDirection");
        uShade = GLES20.glGetUniformLocation(program, "u_shade");
        uTextured = GLES20.glGetUniformLocation(program, "u_textured");
        uAlphaMode = GLES20.glGetUniformLocation(program, "u_alphaMode");
        uAlphaCutoff = GLES20.glGetUniformLocation(program, "u_alphaCutoff");
        uAlpha = GLES20.glGetUniformLocation(program, "u_alpha");
        uMorphCount = GLES20.glGetUniformLocation(program, "u_morphCount");
        uMorphWeight = GLES20.glGetUniformLocation(program, "u_morphWeight");
        uLightFactors = GLES20.glGetUniformLocation(program, "u_light");
        uFade = GLES20.glGetUniformLocation(program, "u_fade");
        uOcclude = GLES20.glGetUniformLocation(program, "u_occlude");
        uDepthTexel = GLES20.glGetUniformLocation(program, "u_depthTexel");
        uDepthAcross = GLES20.glGetUniformLocation(program, "u_depthAcross");
        uDepthDown = GLES20.glGetUniformLocation(program, "u_depthDown");
        clearErrors();
        int[] ids = new int[1];
        GLES30.glGenVertexArrays(1, ids, 0);
        vertexArray = ids[0];
        GLES30.glBindVertexArray(vertexArray);
        GLES20.glGenBuffers(1, ids, 0);
        vertexBuffer = ids[0];
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vertexBuffer);
        mesh.vertices.position(0);
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, mesh.vertices.capacity(), mesh.vertices, GLES20.GL_STATIC_DRAW);
        int stride = NpcGlMesh.STRIDE;
        attribute(0, 3, GLES20.GL_FLOAT, false, stride, NpcGlMesh.POSITION_OFFSET);
        attribute(1, 3, GLES20.GL_BYTE, true, stride, NpcGlMesh.NORMAL_OFFSET);
        attribute(2, 2, GLES20.GL_FLOAT, false, stride, NpcGlMesh.UV_OFFSET);
        attribute(3, 4, GLES20.GL_UNSIGNED_BYTE, true, stride, NpcGlMesh.COLOUR_OFFSET);
        GLES30.glVertexAttribIPointer(4, 4, GLES20.GL_UNSIGNED_SHORT, stride, NpcGlMesh.JOINTS_OFFSET);
        GLES20.glEnableVertexAttribArray(4);
        attribute(5, 4, GLES20.GL_UNSIGNED_BYTE, true, stride, NpcGlMesh.WEIGHTS_OFFSET);
        GLES30.glVertexAttribIPointer(6, 1, GLES20.GL_INT, stride, NpcGlMesh.VERTEX_OFFSET);
        GLES20.glEnableVertexAttribArray(6);
        GLES30.glBindVertexArray(0);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0);
        int groups = mesh.groupIndices.length;
        indexBuffers = new int[groups];
        indexCounts = new int[groups];
        groupImages = new int[groups];
        groupAlphaModes = new int[groups];
        groupCutoffs = new float[groups];
        groupAlphas = new float[groups];
        groupCentres = mesh.groupCentres;
        GLES20.glGenBuffers(groups, indexBuffers, 0);
        bufferBytes = mesh.vertices.capacity();
        for (int g = 0; g < groups; g++) {
            GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, indexBuffers[g]);
            mesh.groupIndices[g].position(0);
            GLES20.glBufferData(GLES20.GL_ELEMENT_ARRAY_BUFFER, mesh.groupIndices[g].capacity() * 4, mesh.groupIndices[g], GLES20.GL_STATIC_DRAW);
            indexCounts[g] = mesh.groupIndices[g].capacity();
            bufferBytes += indexCounts[g] * 4L;
            int material = mesh.groupMaterials[g];
            groupImages[g] = material >= 0 && material < model.materials.size() && model.mesh.textured() ? model.materials.get(material).image : -1;
            GlbModel.Material m = material >= 0 && material < model.materials.size() ? model.materials.get(material) : null;
            groupAlphaModes[g] = m == null ? GlbModel.ALPHA_OPAQUE : m.alphaMode;
            groupCutoffs[g] = m == null ? 0.5f : m.alphaCutoff;
            groupAlphas[g] = m == null ? 1f : m.baseColour[3];
        }
        List<Integer> blended = new ArrayList<>();
        for (int g = 0; g < groups; g++) {
            if (groupAlphaModes[g] == GlbModel.ALPHA_BLEND) {
                blended.add(g);
            }
        }
        blendOrder = blended.toArray(new Integer[0]);
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0);
        check("buffers");
        paletteRows = Math.max(1, paletteSize);
        paletteData = ByteBuffer.allocateDirect(paletteRows * 64).order(ByteOrder.nativeOrder()).asFloatBuffer();
        paletteTexture = floatTexture(4, paletteRows, null);
        morphCount = mesh.morphCount;
        morphRanges = mesh.morphRanges;
        mesh.morphTexels.position(0);
        morphTexture = floatTexture(NpcGlMesh.MORPH_TEXTURE_WIDTH, mesh.morphRows, mesh.morphTexels);
        bufferBytes += mesh.morphTexels.capacity() * 4L + paletteRows * 64L;
        check("float textures");
        uploadPictures(pictures);
        GLES20.glUseProgram(program);
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "u_texture"), TEXTURE_UNIT);
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "u_palette"), PALETTE_UNIT);
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "u_morphs"), MORPH_UNIT);
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "u_depth"), DEPTH_UNIT);
        GLES20.glUniform1i(uMorphCount, morphCount);
        int[] ranges = new int[NpcGlMesh.MAX_MORPHS * 4];
        for (int m = 0; m < morphCount; m++) {
            ranges[m * 4] = morphRanges[m * 3];
            ranges[m * 4 + 1] = morphRanges[m * 3 + 1];
            ranges[m * 4 + 2] = morphRanges[m * 3 + 2];
        }
        GLES30.glUniform4iv(GLES20.glGetUniformLocation(program, "u_morphRange"), NpcGlMesh.MAX_MORPHS, ranges, 0);
        float[] light = MeshRaster.LIGHT;
        GLES20.glUniform3f(uLight, light[0], light[1], light[2]);
        check("uniforms");
    }

    private void uploadPictures(Pictures pictures) {
        textures = new int[pictures.count()];
        if (textures.length == 0) {
            return;
        }
        GLES20.glGenTextures(textures.length, textures, 0);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + TEXTURE_UNIT);
        for (int image = 0; image < textures.length; image++) {
            boolean used = false;
            for (int g : groupImages) {
                used |= g == image;
            }
            if (!used) {
                continue;
            }
            Bitmap picture = pictures.take(image);
            if (picture == null) {
                throw new IllegalStateException("picture " + image + " not decoded");
            }
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textures[image]);
            if (picture.hasAlpha() && !picture.isPremultiplied() && picture.getConfig() == Bitmap.Config.ARGB_8888) {
                // As decoded, not premultiplied: the bytes are R, G, B, A per texel.
                ByteBuffer texels = ByteBuffer.allocateDirect(picture.getByteCount()).order(ByteOrder.nativeOrder());
                picture.copyPixelsToBuffer(texels);
                texels.position(0);
                GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, picture.getWidth(), picture.getHeight(), 0, GLES20.GL_RGBA,
                    GLES20.GL_UNSIGNED_BYTE, texels);
            } else {
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, picture, 0);
            }
            textureBytes += 4L * picture.getWidth() * picture.getHeight() * 4 / 3;
            picture.recycle();
            GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            int[] wrap = pictures.wrap(image);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, glWrap(wrap[0]));
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, glWrap(wrap[1]));
            check("picture " + image);
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
    }

    private static void attribute(int location, int size, int type, boolean normalized, int stride, int offset) {
        GLES20.glVertexAttribPointer(location, size, type, normalized, stride, offset);
        GLES20.glEnableVertexAttribArray(location);
    }

    private static int floatTexture(int width, int height, FloatBuffer data) {
        int[] id = new int[1];
        GLES20.glGenTextures(1, id, 0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id[0]);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        GLES30.glTexStorage2D(GLES20.GL_TEXTURE_2D, 1, GLES30.GL_RGBA32F, width, height);
        if (data != null) {
            GLES20.glTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, width, height, GLES20.GL_RGBA, GLES20.GL_FLOAT, data);
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
        return id[0];
    }

    // Over the camera picture (AR), for the next draws: the room's light factors (NpcGroundSettings), the figure's
    // fade (see-through while tracking is lost) and occlusion by ARCore's depth image, bound by the caller to DEPTH_UNIT
    // (depthTexel its texel size, depthRows MeshLive.depthRows), as MeshLive's meshes take them. Never called by the
    // full-screen view: light 1, fade 1, no occlusion.
    void scene(float[] light, float fade, boolean occlude, float[] depthTexel, float[] depthRows) {
        System.arraycopy(light, 0, sceneLight, 0, 3);
        sceneFade = fade;
        sceneOcclude = occlude;
        System.arraycopy(depthTexel, 0, sceneTexel, 0, 2);
        System.arraycopy(depthRows, 0, sceneRows, 0, 6);
    }

    // One frame: palette (16 numbers per entry) and morph weights from NpcPlayer, mvp and lightTurn from NpcFrame.
    void draw(float[] palette, float[] weights, float[] mvp, float[] lightTurn, boolean shaded) {
        paletteData.position(0);
        paletteData.put(palette, 0, Math.min(palette.length, paletteRows * 16));
        paletteData.position(0);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + PALETTE_UNIT);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, paletteTexture);
        GLES20.glTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, 4, paletteRows, GLES20.GL_RGBA, GLES20.GL_FLOAT, paletteData);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + MORPH_UNIT);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, morphTexture);
        GLES20.glUseProgram(program);
        for (int m = 0; m < morphWeights.length; m++) {
            morphWeights[m] = m < morphCount && m < weights.length ? weights[m] : 0;
        }
        GLES20.glUniform4fv(uMorphWeight, NpcGlMesh.MAX_MORPHS / 4, morphWeights, 0);
        GLES20.glUniformMatrix4fv(uMvp, 1, false, mvp, 0);
        GLES20.glUniformMatrix3fv(uNormalMatrix, 1, false, lightTurn, 0);
        GLES20.glUniform1f(uShade, shaded ? 1f : 0f);
        GLES20.glUniform3f(uLightFactors, sceneLight[0], sceneLight[1], sceneLight[2]);
        GLES20.glUniform1f(uFade, sceneFade);
        GLES20.glUniform1f(uOcclude, sceneOcclude ? 1f : 0f);
        GLES20.glUniform2f(uDepthTexel, sceneTexel[0], sceneTexel[1]);
        GLES20.glUniform3f(uDepthAcross, sceneRows[0], sceneRows[1], sceneRows[2]);
        GLES20.glUniform3f(uDepthDown, sceneRows[3], sceneRows[4], sceneRows[5]);
        GLES20.glEnable(GLES20.GL_DEPTH_TEST);
        GLES20.glDepthFunc(GLES20.GL_LEQUAL);
        GLES20.glDisable(GLES20.GL_CULL_FACE);
        GLES30.glBindVertexArray(vertexArray);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + TEXTURE_UNIT);
        for (int g = 0; g < indexBuffers.length; g++) {
            if (groupAlphaModes[g] != GlbModel.ALPHA_BLEND) {
                drawGroup(g);
            }
        }
        if (blendOrder.length > 0) {
            sortBackToFront(blendOrder, groupCentres, mvp);
            GLES20.glEnable(GLES20.GL_BLEND);
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
            GLES20.glDepthMask(false);
            for (int g : blendOrder) {
                drawGroup(g);
            }
            GLES20.glDepthMask(true);
            GLES20.glDisable(GLES20.GL_BLEND);
        }
        GLES30.glBindVertexArray(0);
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0);
    }

    private void drawGroup(int g) {
        int image = groupImages[g];
        boolean textured = image >= 0 && image < textures.length && textures[image] != 0;
        GLES20.glUniform1f(uTextured, textured ? 1f : 0f);
        GLES20.glUniform1i(uAlphaMode, groupAlphaModes[g]);
        GLES20.glUniform1f(uAlphaCutoff, groupCutoffs[g]);
        GLES20.glUniform1f(uAlpha, groupAlphas[g]);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textured ? textures[image] : 0);
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, indexBuffers[g]);
        GLES20.glDrawElements(GLES20.GL_TRIANGLES, indexCounts[g], GLES20.GL_UNSIGNED_INT, 0);
    }

    // The groups ordered farthest first: by the clip-space depth (z / w) of their rest centres through mvp.
    static void sortBackToFront(Integer[] groups, float[] centres, float[] mvp) {
        Arrays.sort(groups, (a, b) -> Double.compare(depth(centres, b, mvp), depth(centres, a, mvp)));
    }

    static double depth(float[] centres, int g, float[] m) {
        double x = centres[g * 3];
        double y = centres[g * 3 + 1];
        double z = centres[g * 3 + 2];
        double cz = m[2] * x + m[6] * y + m[10] * z + m[14];
        double cw = m[3] * x + m[7] * y + m[11] * z + m[15];
        return Math.abs(cw) < 1e-9 ? cz : cz / cw;
    }

    void release() {
        if (program != 0) {
            GLES20.glDeleteProgram(program);
            program = 0;
        }
        GLES30.glDeleteVertexArrays(1, new int[] {vertexArray}, 0);
        GLES20.glDeleteBuffers(1, new int[] {vertexBuffer}, 0);
        GLES20.glDeleteBuffers(indexBuffers.length, indexBuffers, 0);
        GLES20.glDeleteTextures(textures.length, textures, 0);
        GLES20.glDeleteTextures(2, new int[] {paletteTexture, morphTexture}, 0);
    }

    // The chip's limits, for the log.
    static String limits() {
        int[] value = new int[1];
        StringBuilder out = new StringBuilder();
        out.append(GLES20.glGetString(GLES20.GL_RENDERER)).append(" / ").append(GLES20.glGetString(GLES20.GL_VERSION));
        GLES20.glGetIntegerv(GLES20.GL_MAX_VERTEX_UNIFORM_VECTORS, value, 0);
        out.append(" vertex_uniform_vectors=").append(value[0]);
        GLES20.glGetIntegerv(GLES30.GL_MAX_UNIFORM_BLOCK_SIZE, value, 0);
        out.append(" uniform_block_bytes=").append(value[0]);
        GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, value, 0);
        out.append(" max_texture=").append(value[0]);
        GLES20.glGetIntegerv(GLES20.GL_MAX_VERTEX_TEXTURE_IMAGE_UNITS, value, 0);
        out.append(" vertex_texture_units=").append(value[0]);
        clearErrors();
        return out.toString();
    }

    private static int glWrap(int gltf) {
        switch (gltf) {
            case GlbModel.WRAP_CLAMP:
                return GLES20.GL_CLAMP_TO_EDGE;
            case GlbModel.WRAP_MIRROR:
                return GLES20.GL_MIRRORED_REPEAT;
            default:
                return GLES20.GL_REPEAT;
        }
    }

    private static void check(String what) {
        int error = GLES20.glGetError();
        if (error != GLES20.GL_NO_ERROR) {
            clearErrors();
            throw new IllegalStateException(what + " GL error 0x" + Integer.toHexString(error));
        }
    }

    private static void clearErrors() {
        int error = GLES20.glGetError();
        while (error != GLES20.GL_NO_ERROR) {
            error = GLES20.glGetError();
        }
    }

    private static String glsl(double value) {
        return String.format(Locale.ROOT, "%.4f", value);
    }
}
