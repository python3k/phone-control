package local.pcphone;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

// One GLB file (glTF 2.0 binary: a 12-byte header, a JSON chunk and a BIN chunk) read into a textured mesh, without a
// library: the triangle primitives of every mesh the default scene's nodes reach, each in its node's pose (matrix or
// translation, rotation, scale, down the node tree), with POSITION, TEXCOORD_n of its base colour texture (glTF's
// frame: v = 0 is the picture's top row) and COLOR_0, indexed by UNSIGNED_BYTE, UNSIGNED_SHORT or UNSIGNED_INT or not
// at all, through accessors and buffer views with offsets and strides. NORMAL is not read: the normals come from the
// triangles, as for OBJ and PLY. Each material gives its base colour factor (folded into the vertex colours), its
// base colour texture (an embedded JPEG or PNG) and whether it is unlit (KHR_materials_unlit, as the texture bake
// writes). Refused with a message for the user: compressed meshes (Draco, meshopt), external files (.bin, pictures),
// other required extensions and pictures that are not JPEG or PNG. The mesh is the rest pose (a
// skinned primitive in its bind pose, without its node's transform, as glTF says). A file with skins or animations
// also gives a GlbRig: nodes, palette, joints and weights per vertex, its NORMALs, morph targets and animations, for the
// animated GPU view (NpcView); the processor's views show the rest pose.
final class GlbReader {

    static final int MAGIC = 0x46546C67;
    static final int JSON_CHUNK = 0x4E4F534A;
    static final int BIN_CHUNK = 0x004E4942;
    static final int MODE_TRIANGLES = 4;
    private static final Set<String> KNOWN_EXTENSIONS = new HashSet<>(Arrays.asList("KHR_materials_unlit", "KHR_mesh_quantization"));

    private final Map<String, Object> json;
    private final ByteBuffer bin;
    private final int maxVertices;
    private final int maxTriangles;

    private GlbReader(Map<String, Object> json, ByteBuffer bin, int maxVertices, int maxTriangles) {
        this.json = json;
        this.bin = bin;
        this.maxVertices = maxVertices;
        this.maxTriangles = maxTriangles;
    }

    // The file from its first byte; at most maxBytes long.
    static GlbModel read(ByteSource source, long maxBytes, int maxVertices, int maxTriangles) throws IOException {
        byte[] head = new byte[12];
        source.fully(head, head.length);
        ByteBuffer header = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN);
        if (header.getInt(0) != MAGIC) {
            throw new MeshFileException("Not a GLB file");
        }
        int version = header.getInt(4);
        if (version != 2) {
            throw new MeshFileException("Only glTF 2.0 GLB files are supported (this one is version " + version + ")");
        }
        long length = header.getInt(8) & 0xFFFFFFFFL;
        if (length > maxBytes) {
            throw new MeshFileException("The file is " + ((length + (1 << 20) - 1) >> 20) + " MB; the limit is " + (maxBytes >> 20) + " MB");
        }
        if (length < 20) {
            throw broken("too short for a JSON chunk");
        }
        byte[] rest = new byte[(int) (length - 12)];
        source.fully(rest, rest.length);
        ByteBuffer chunks = ByteBuffer.wrap(rest).order(ByteOrder.LITTLE_ENDIAN);
        Map<String, Object> json = null;
        ByteBuffer bin = null;
        int at = 0;
        while (at + 8 <= rest.length) {
            long chunkLength = chunks.getInt(at) & 0xFFFFFFFFL;
            int type = chunks.getInt(at + 4);
            if (at + 8 + chunkLength > rest.length) {
                throw broken("a chunk runs past the end of the file");
            }
            if (type == JSON_CHUNK && json == null) {
                json = parseJson(new String(rest, at + 8, (int) chunkLength, StandardCharsets.UTF_8));
            } else if (type == BIN_CHUNK && bin == null) {
                ByteBuffer slice = ByteBuffer.wrap(rest, at + 8, (int) chunkLength).slice();
                bin = slice.order(ByteOrder.LITTLE_ENDIAN);
            }
            at += 8 + (int) ((chunkLength + 3) & ~3L);
        }
        if (json == null) {
            throw broken("no JSON chunk");
        }
        return new GlbReader(json, bin, maxVertices, maxTriangles).model();
    }

    // Whether a GLB file has skins or animations, from its JSON chunk only (the binary part is not read).
    static boolean moves(java.io.File file) throws IOException {
        try (java.io.DataInputStream in = new java.io.DataInputStream(new java.io.BufferedInputStream(new java.io.FileInputStream(file)))) {
            byte[] head = new byte[20];
            in.readFully(head);
            ByteBuffer header = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN);
            if (header.getInt(0) != MAGIC || header.getInt(16) != JSON_CHUNK) {
                return false;
            }
            long length = header.getInt(12) & 0xFFFFFFFFL;
            if (length > 16L << 20) {
                return false;
            }
            byte[] text = new byte[(int) length];
            in.readFully(text);
            Map<String, Object> json = parseJson(new String(text, StandardCharsets.UTF_8));
            return !list(json, "skins").isEmpty() || !list(json, "animations").isEmpty();
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> parseJson(String text) throws MeshFileException {
        try {
            Object parsed = JsonText.parse(text.trim());
            if (parsed instanceof Map) {
                return (Map<String, Object>) parsed;
            }
        } catch (IllegalArgumentException wrong) {
            throw broken("its JSON does not parse (" + wrong.getMessage() + ")");
        }
        throw broken("its JSON is not an object");
    }

    private GlbModel model() throws MeshFileException {
        checkExtensions();
        checkBuffers();
        List<Instance> instances = instances();
        List<Object> meshes = list(json, "meshes");
        List<GlbModel.Material> materials = new ArrayList<>();
        for (Object material : list(json, "materials")) {
            materials.add(material(map(material)));
        }
        List<GlbModel.Image> images = new ArrayList<>();
        for (Object image : list(json, "images")) {
            images.add(image(map(image)));
        }
        boolean motion = !list(json, "animations").isEmpty() || !list(json, "skins").isEmpty();
        long vertices = 0;
        long triangles = 0;
        int skipped = 0;
        boolean anyTexture = false;
        for (Instance instance : instances) {
            for (Object primitive : list(map(at(meshes, instance.mesh, "mesh")), "primitives")) {
                Map<String, Object> one = map(primitive);
                checkPrimitive(one);
                if (integer(one, "mode", MODE_TRIANGLES) != MODE_TRIANGLES) {
                    skipped++;
                    continue;
                }
                if (!list(one, "targets").isEmpty()) {
                    motion = true;
                }
                Accessor position = accessor(attribute(one, "POSITION", true));
                int corners = one.containsKey("indices") ? accessor(integer(one, "indices", -1)).count : position.count;
                vertices += position.count;
                triangles += corners / 3;
                int material = integer(one, "material", -1);
                anyTexture |= material >= 0 && at(materials, material, "material").image >= 0;
            }
        }
        if (vertices > maxVertices) {
            throw new MeshFileException("The model has " + vertices + " vertices; the limit is " + maxVertices);
        }
        if (triangles > maxTriangles) {
            throw new MeshFileException("The model has " + triangles + " triangles; the limit is " + maxTriangles);
        }
        if (triangles == 0) {
            throw new MeshFileException("The GLB has no triangles; only meshes are supported");
        }
        float[] positions = new float[(int) vertices * 3];
        float[] colours = new float[(int) vertices * 3];
        float[] uvs = anyTexture ? new float[(int) vertices * 2] : new float[0];
        int[] corners = new int[(int) triangles * 3];
        List<int[]> groups = new ArrayList<>();
        RigBuilder rig = motion && !list(json, "nodes").isEmpty() ? new RigBuilder((int) vertices) : null;
        int vertexAt = 0;
        int cornerAt = 0;
        for (Instance instance : instances) {
            for (Object primitive : list(map(at(meshes, instance.mesh, "mesh")), "primitives")) {
                Map<String, Object> one = map(primitive);
                if (integer(one, "mode", MODE_TRIANGLES) != MODE_TRIANGLES) {
                    continue;
                }
                int materialIndex = integer(one, "material", -1);
                GlbModel.Material material = materialIndex >= 0 ? materials.get(materialIndex) : null;
                Accessor position = accessor(attribute(one, "POSITION", true));
                boolean skinned = skinned(instance, one);
                float[] m = skinned ? identity() : instance.matrix;
                if (rig != null) {
                    rig.primitive(instance, one, skinned, m, vertexAt, position.count);
                }
                for (int v = 0; v < position.count; v++) {
                    float x = position.get(v, 0);
                    float y = position.get(v, 1);
                    float z = position.get(v, 2);
                    int out = (vertexAt + v) * 3;
                    positions[out] = m[0] * x + m[4] * y + m[8] * z + m[12];
                    positions[out + 1] = m[1] * x + m[5] * y + m[9] * z + m[13];
                    positions[out + 2] = m[2] * x + m[6] * y + m[10] * z + m[14];
                }
                float[] factor = material == null ? new float[] {1, 1, 1, 1} : material.baseColour;
                Map<String, Object> attributes = map(one.get("attributes"));
                Accessor colour = attributes.containsKey("COLOR_0") ? accessor(integer(attributes, "COLOR_0", -1)) : null;
                if (colour != null && colour.components < 3) {
                    throw broken("COLOR_0 has " + colour.components + " components");
                }
                for (int v = 0; v < position.count; v++) {
                    int out = (vertexAt + v) * 3;
                    for (int c = 0; c < 3; c++) {
                        colours[out + c] = factor[c] * (colour == null || v >= colour.count ? 1 : colour.get(v, c));
                    }
                }
                if (anyTexture) {
                    int set = material == null ? 0 : textureSet(materialIndex);
                    Accessor uv = attributes.containsKey("TEXCOORD_" + set) ? accessor(integer(attributes, "TEXCOORD_" + set, -1)) : null;
                    if (uv != null) {
                        if (uv.components != 2) {
                            throw broken("TEXCOORD_" + set + " is not VEC2");
                        }
                        for (int v = 0; v < Math.min(uv.count, position.count); v++) {
                            uvs[(vertexAt + v) * 2] = uv.get(v, 0);
                            uvs[(vertexAt + v) * 2 + 1] = uv.get(v, 1);
                        }
                    }
                }
                int startTriangle = cornerAt / 3;
                if (one.containsKey("indices")) {
                    Accessor indices = accessor(integer(one, "indices", -1));
                    if (indices.components != 1 || indices.componentType == Accessor.FLOAT || indices.componentType == Accessor.BYTE
                        || indices.componentType == Accessor.SHORT) {
                        throw broken("indices must be unsigned byte, short or int scalars");
                    }
                    int usable = indices.count / 3 * 3;
                    for (int i = 0; i < usable; i++) {
                        long index = indices.index(i);
                        if (index >= position.count) {
                            throw broken("an index names vertex " + index + " of " + position.count);
                        }
                        corners[cornerAt++] = vertexAt + (int) index;
                    }
                } else {
                    int usable = position.count / 3 * 3;
                    for (int i = 0; i < usable; i++) {
                        corners[cornerAt++] = vertexAt + i;
                    }
                }
                vertexAt += position.count;
                int endTriangle = cornerAt / 3;
                if (endTriangle > startTriangle) {
                    int[] last = groups.isEmpty() ? null : groups.get(groups.size() - 1);
                    if (last == null || last[1] != materialIndex) {
                        groups.add(new int[] {startTriangle, materialIndex});
                    }
                }
            }
        }
        int[] groupStarts = new int[groups.size()];
        int[] groupMaterials = new int[groups.size()];
        for (int g = 0; g < groups.size(); g++) {
            groupStarts[g] = groups.get(g)[0];
            groupMaterials[g] = groups.get(g)[1];
        }
        Mesh mesh = new Mesh(positions, colours, corners, uvs, groupStarts, groupMaterials);
        return new GlbModel(mesh, materials, images, motion, skipped, rig == null ? null : rig.build());
    }

    // A primitive bound to its node's skin: the node has one and the primitive has JOINTS_0 and WEIGHTS_0.
    private boolean skinned(Instance instance, Map<String, Object> primitive) {
        Map<String, Object> attributes = map(primitive.get("attributes"));
        return instance.skin >= 0 && attributes.containsKey("JOINTS_0") && attributes.containsKey("WEIGHTS_0");
    }

    // Gathers GlbRig while the primitives are read: vertex joints and weights (a primitive that is not skinned is bound
    // wholly to its node's own palette entry), normals, morph targets; then the nodes, skins and animations.
    private final class RigBuilder {
        final List<Object> nodes = list(json, "nodes");
        final List<Object> skins = list(json, "skins");
        final int[] skinOffset = new int[skins.size()];
        final int jointCount;
        final List<Integer> paletteNodes = new ArrayList<>();
        final List<float[]> inverses = new ArrayList<>();
        final List<Boolean> rigid = new ArrayList<>();
        final Map<Integer, Integer> rigidEntry = new java.util.HashMap<>();
        final short[] joints;
        final float[] weights;
        final float[] normals;
        boolean allNormals = true;
        final List<String> morphNames = new ArrayList<>();
        final List<List<Object[]>> morphPieces = new ArrayList<>();
        final List<Float> morphDefaults = new ArrayList<>();
        final int[] nodeMorphStart;
        final int[] nodeMorphCount;

        RigBuilder(int vertices) throws MeshFileException {
            joints = new short[vertices * 4];
            weights = new float[vertices * 4];
            normals = new float[vertices * 3];
            nodeMorphStart = new int[nodes.size()];
            nodeMorphCount = new int[nodes.size()];
            Arrays.fill(nodeMorphStart, -1);
            int total = 0;
            for (int s = 0; s < skins.size(); s++) {
                Map<String, Object> skin = map(skins.get(s));
                List<Object> skinJoints = list(skin, "joints");
                skinOffset[s] = total;
                Accessor inverse = skin.containsKey("inverseBindMatrices") ? accessor(integer(skin, "inverseBindMatrices", -1)) : null;
                if (inverse != null && (inverse.components != 16 || inverse.count < skinJoints.size())) {
                    throw broken("skin " + s + " has " + (inverse.components != 16 ? "inverse bind matrices that are not MAT4" : "too few inverse bind matrices"));
                }
                for (int j = 0; j < skinJoints.size(); j++) {
                    int node = number(skinJoints.get(j));
                    at(nodes, node, "node");
                    float[] m = identity();
                    if (inverse != null) {
                        for (int i = 0; i < 16; i++) {
                            m[i] = inverse.get(j, i);
                        }
                    }
                    paletteNodes.add(node);
                    inverses.add(m);
                    rigid.add(false);
                }
                total += skinJoints.size();
            }
            jointCount = total;
        }

        void primitive(Instance instance, Map<String, Object> primitive, boolean skinned, float[] m, int first, int count) throws MeshFileException {
            Map<String, Object> attributes = map(primitive.get("attributes"));
            if (skinned) {
                Accessor j = accessor(integer(attributes, "JOINTS_0", -1));
                Accessor w = accessor(integer(attributes, "WEIGHTS_0", -1));
                if (j.components != 4 || w.components != 4 || j.count < count || w.count < count) {
                    throw broken("JOINTS_0 or WEIGHTS_0 is not VEC4 for every vertex");
                }
                int size = list(map(skins.get(instance.skin)), "joints").size();
                for (int v = 0; v < count; v++) {
                    float sum = 0;
                    for (int k = 0; k < 4; k++) {
                        sum += Math.max(0, w.get(v, k));
                    }
                    for (int k = 0; k < 4; k++) {
                        float weight = sum > 0 ? Math.max(0, w.get(v, k)) / sum : (k == 0 ? 1 : 0);
                        int joint = (int) j.get(v, k);
                        if (joint < 0 || joint >= size) {
                            if (weight > 0) {
                                throw broken("a vertex names joint " + joint + " of " + size);
                            }
                            joint = 0;
                        }
                        joints[(first + v) * 4 + k] = (short) (skinOffset[instance.skin] + joint);
                        weights[(first + v) * 4 + k] = weight;
                    }
                }
            } else {
                Integer entry = rigidEntry.get(instance.node);
                if (entry == null) {
                    entry = paletteNodes.size();
                    rigidEntry.put(instance.node, entry);
                    paletteNodes.add(instance.node);
                    inverses.add(identity());
                    rigid.add(true);
                }
                for (int v = 0; v < count; v++) {
                    joints[(first + v) * 4] = (short) (int) entry;
                    weights[(first + v) * 4] = 1;
                }
            }
            if (attributes.containsKey("NORMAL")) {
                Accessor n = accessor(integer(attributes, "NORMAL", -1));
                for (int v = 0; v < Math.min(count, n.count); v++) {
                    float x = n.get(v, 0);
                    float y = n.get(v, 1);
                    float z = n.get(v, 2);
                    float nx = m[0] * x + m[4] * y + m[8] * z;
                    float ny = m[1] * x + m[5] * y + m[9] * z;
                    float nz = m[2] * x + m[6] * y + m[10] * z;
                    float length = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
                    if (length > 0) {
                        normals[(first + v) * 3] = nx / length;
                        normals[(first + v) * 3 + 1] = ny / length;
                        normals[(first + v) * 3 + 2] = nz / length;
                    }
                }
            } else {
                allNormals = false;
            }
            List<Object> targets = list(primitive, "targets");
            if (targets.isEmpty() || instance.node < 0) {
                return;
            }
            if (nodeMorphStart[instance.node] < 0) {
                Map<String, Object> mesh = map(list(json, "meshes").get(instance.mesh));
                List<Object> names = list(map(mesh.get("extras")), "targetNames");
                float[] defaults = floats(map(nodes.get(instance.node)), "weights", floats(mesh, "weights", new float[0]));
                nodeMorphStart[instance.node] = morphNames.size();
                nodeMorphCount[instance.node] = targets.size();
                String meshName = mesh.get("name") == null ? "mesh" + instance.mesh : String.valueOf(mesh.get("name"));
                for (int t = 0; t < targets.size(); t++) {
                    morphNames.add(t < names.size() ? String.valueOf(names.get(t)) : meshName + "." + t);
                    morphPieces.add(new ArrayList<>());
                    morphDefaults.add(t < defaults.length ? defaults[t] : 0f);
                }
            }
            int base = nodeMorphStart[instance.node];
            for (int t = 0; t < Math.min(targets.size(), nodeMorphCount[instance.node]); t++) {
                Map<String, Object> target = map(targets.get(t));
                if (!target.containsKey("POSITION")) {
                    continue;
                }
                Accessor d = accessor(integer(target, "POSITION", -1));
                float[] deltas = new float[count * 3];
                for (int v = 0; v < Math.min(count, d.count); v++) {
                    float x = d.get(v, 0);
                    float y = d.get(v, 1);
                    float z = d.get(v, 2);
                    deltas[v * 3] = m[0] * x + m[4] * y + m[8] * z;
                    deltas[v * 3 + 1] = m[1] * x + m[5] * y + m[9] * z;
                    deltas[v * 3 + 2] = m[2] * x + m[6] * y + m[10] * z;
                }
                morphPieces.get(base + t).add(new Object[] {first, deltas});
            }
        }

        GlbRig build() throws MeshFileException {
            int count = nodes.size();
            String[] names = new String[count];
            int[] parents = new int[count];
            Arrays.fill(parents, -1);
            float[] t = new float[count * 3];
            float[] r = new float[count * 4];
            float[] s = new float[count * 3];
            float[][] fixed = new float[count][];
            for (int n = 0; n < count; n++) {
                Map<String, Object> node = map(nodes.get(n));
                names[n] = node.get("name") == null ? "node" + n : String.valueOf(node.get("name"));
                for (Object child : list(node, "children")) {
                    int c = number(child);
                    at(nodes, c, "node");
                    parents[c] = n;
                }
                if (!list(node, "matrix").isEmpty()) {
                    fixed[n] = local(node);
                }
                float[] tn = floats(node, "translation", new float[] {0, 0, 0});
                float[] rn = floats(node, "rotation", new float[] {0, 0, 0, 1});
                float[] sn = floats(node, "scale", new float[] {1, 1, 1});
                if (tn.length != 3 || rn.length != 4 || sn.length != 3) {
                    throw broken("node " + n + " has a transform of the wrong size");
                }
                System.arraycopy(tn, 0, t, n * 3, 3);
                System.arraycopy(rn, 0, r, n * 4, 4);
                NpcPose.normalize(r, n * 4);
                System.arraycopy(sn, 0, s, n * 3, 3);
            }
            int entries = paletteNodes.size();
            int[] palette = new int[entries];
            float[] inverse = new float[entries * 16];
            boolean[] rigidEntries = new boolean[entries];
            for (int e = 0; e < entries; e++) {
                palette[e] = paletteNodes.get(e);
                System.arraycopy(inverses.get(e), 0, inverse, e * 16, 16);
                rigidEntries[e] = rigid.get(e);
            }
            List<GlbRig.Morph> morphs = new ArrayList<>();
            float[] defaults = new float[morphNames.size()];
            for (int i = 0; i < morphNames.size(); i++) {
                defaults[i] = morphDefaults.get(i);
                int start = Integer.MAX_VALUE;
                int end = 0;
                for (Object[] piece : morphPieces.get(i)) {
                    start = Math.min(start, (Integer) piece[0]);
                    end = Math.max(end, (Integer) piece[0] + ((float[]) piece[1]).length / 3);
                }
                if (end <= start) {
                    start = 0;
                    end = 0;
                }
                float[] deltas = new float[(end - start) * 3];
                for (Object[] piece : morphPieces.get(i)) {
                    float[] d = (float[]) piece[1];
                    System.arraycopy(d, 0, deltas, ((Integer) piece[0] - start) * 3, d.length);
                }
                morphs.add(new GlbRig.Morph(morphNames.get(i), start, end, deltas));
            }
            return new GlbRig(names, parents, t, r, s, fixed, palette, inverse, rigidEntries, jointCount, joints, weights,
                allNormals ? normals : null, morphs, defaults, nodeMorphStart, nodeMorphCount, clips(count));
        }

        private List<GlbClip> clips(int nodeCount) throws MeshFileException {
            List<GlbClip> clips = new ArrayList<>();
            List<Object> animations = list(json, "animations");
            for (int a = 0; a < animations.size(); a++) {
                Map<String, Object> animation = map(animations.get(a));
                List<Object> samplers = list(animation, "samplers");
                List<GlbClip.Channel> channels = new ArrayList<>();
                for (Object item : list(animation, "channels")) {
                    Map<String, Object> channel = map(item);
                    Map<String, Object> target = map(channel.get("target"));
                    int path = path(target.get("path") == null ? "" : String.valueOf(target.get("path")));
                    int node = integer(target, "node", -1);
                    if (path < 0 || node < 0 || node >= nodeCount) {
                        continue;
                    }
                    Map<String, Object> sampler = map(at(samplers, integer(channel, "sampler", -1), "sampler"));
                    String how = sampler.get("interpolation") == null ? "LINEAR" : String.valueOf(sampler.get("interpolation"));
                    int interpolation = "STEP".equals(how) ? GlbClip.STEP : "CUBICSPLINE".equals(how) ? GlbClip.CUBICSPLINE : GlbClip.LINEAR;
                    Accessor input = accessor(integer(sampler, "input", -1));
                    Accessor output = accessor(integer(sampler, "output", -1));
                    float[] times = new float[input.count];
                    for (int k = 0; k < times.length; k++) {
                        times[k] = input.get(k, 0);
                    }
                    float[] values = new float[output.count * output.components];
                    for (int k = 0; k < output.count; k++) {
                        for (int c = 0; c < output.components; c++) {
                            values[k * output.components + c] = output.get(k, c);
                        }
                    }
                    int per = interpolation == GlbClip.CUBICSPLINE ? 3 : 1;
                    int width = path == GlbClip.ROTATION ? 4 : path == GlbClip.WEIGHTS ? (times.length == 0 ? 0 : values.length / (times.length * per)) : 3;
                    if (times.length == 0 || values.length < times.length * per * width || (path != GlbClip.WEIGHTS && output.components != width)) {
                        throw broken("animation " + a + " has a sampler whose values do not match its times");
                    }
                    for (int k = 1; k < times.length; k++) {
                        if (times[k] < times[k - 1]) {
                            throw broken("animation " + a + " has key times that go back");
                        }
                    }
                    channels.add(new GlbClip.Channel(node, path, interpolation, width, times, values));
                }
                String name = animation.get("name") == null ? "animation" + a : String.valueOf(animation.get("name"));
                clips.add(new GlbClip(name, channels));
            }
            return clips;
        }
    }

    private static int path(String name) {
        switch (name) {
            case "translation":
                return GlbClip.TRANSLATION;
            case "rotation":
                return GlbClip.ROTATION;
            case "scale":
                return GlbClip.SCALE;
            case "weights":
                return GlbClip.WEIGHTS;
            default:
                return -1;
        }
    }

    private void checkExtensions() throws MeshFileException {
        Set<String> used = new HashSet<>();
        for (Object name : list(json, "extensionsUsed")) {
            used.add(String.valueOf(name));
        }
        for (Object name : list(json, "extensionsRequired")) {
            used.add(String.valueOf(name));
        }
        if (used.contains("KHR_draco_mesh_compression")) {
            throw new MeshFileException("Compressed GLB (Draco) is not supported; export it without mesh compression");
        }
        if (used.contains("EXT_meshopt_compression") || used.contains("KHR_meshopt_compression")) {
            throw new MeshFileException("Compressed GLB (meshopt) is not supported; export it without compression");
        }
        for (Object name : list(json, "extensionsRequired")) {
            if (!KNOWN_EXTENSIONS.contains(String.valueOf(name))) {
                throw new MeshFileException("The GLB needs the extension " + name + ", which is not supported");
            }
        }
    }

    private void checkBuffers() throws MeshFileException {
        for (Object buffer : list(json, "buffers")) {
            if (map(buffer).containsKey("uri")) {
                throw external();
            }
        }
        for (Object image : list(json, "images")) {
            if (map(image).containsKey("uri")) {
                throw external();
            }
        }
    }

    private static MeshFileException external() {
        return new MeshFileException("The GLB uses external files (a .bin or picture next to it); export it as one self-contained .glb");
    }

    private void checkPrimitive(Map<String, Object> primitive) throws MeshFileException {
        Map<String, Object> extensions = map(primitive.get("extensions"));
        if (extensions.containsKey("KHR_draco_mesh_compression")) {
            throw new MeshFileException("Compressed GLB (Draco) is not supported; export it without mesh compression");
        }
    }

    private static final class Instance {
        final int mesh;
        final float[] matrix;
        final int node;
        final int skin;

        Instance(int mesh, float[] matrix) {
            this(mesh, matrix, -1, -1);
        }

        Instance(int mesh, float[] matrix, int node, int skin) {
            this.mesh = mesh;
            this.matrix = matrix;
            this.node = node;
            this.skin = skin;
        }
    }

    // Every mesh the default scene reaches, with its node's whole transform; without scenes, the nodes no other node
    // names as a child; without nodes, every mesh as it is.
    private List<Instance> instances() throws MeshFileException {
        List<Object> nodes = list(json, "nodes");
        List<Instance> found = new ArrayList<>();
        if (nodes.isEmpty()) {
            for (int m = 0; m < list(json, "meshes").size(); m++) {
                found.add(new Instance(m, identity()));
            }
            return found;
        }
        List<Integer> roots = new ArrayList<>();
        List<Object> scenes = list(json, "scenes");
        if (!scenes.isEmpty()) {
            int scene = integer(json, "scene", 0);
            for (Object node : list(map(at(scenes, scene, "scene")), "nodes")) {
                roots.add(number(node));
            }
        } else {
            boolean[] child = new boolean[nodes.size()];
            for (Object node : nodes) {
                for (Object index : list(map(node), "children")) {
                    int c = number(index);
                    if (c >= 0 && c < child.length) {
                        child[c] = true;
                    }
                }
            }
            for (int n = 0; n < nodes.size(); n++) {
                if (!child[n]) {
                    roots.add(n);
                }
            }
        }
        boolean[] visited = new boolean[nodes.size()];
        for (int root : roots) {
            visit(nodes, root, identity(), visited, found);
        }
        return found;
    }

    private void visit(List<Object> nodes, int index, float[] parent, boolean[] visited, List<Instance> found) throws MeshFileException {
        if (index < 0 || index >= nodes.size()) {
            throw broken("a scene names node " + index + " of " + nodes.size());
        }
        if (visited[index]) {
            throw broken("node " + index + " appears twice in the node tree");
        }
        visited[index] = true;
        Map<String, Object> node = map(nodes.get(index));
        float[] world = multiply(parent, local(node));
        if (node.containsKey("mesh")) {
            found.add(new Instance(integer(node, "mesh", -1), world, index, integer(node, "skin", -1)));
        }
        for (Object child : list(node, "children")) {
            visit(nodes, number(child), world, visited, found);
        }
    }

    // A node's own transform, column-major: its matrix, else translation * rotation * scale.
    static float[] local(Map<String, Object> node) throws MeshFileException {
        List<Object> matrix = list(node, "matrix");
        if (!matrix.isEmpty()) {
            if (matrix.size() != 16) {
                throw broken("a node matrix has " + matrix.size() + " numbers");
            }
            float[] m = new float[16];
            for (int i = 0; i < 16; i++) {
                m[i] = floatOf(matrix.get(i));
            }
            return m;
        }
        float[] t = floats(node, "translation", new float[] {0, 0, 0});
        float[] r = floats(node, "rotation", new float[] {0, 0, 0, 1});
        float[] s = floats(node, "scale", new float[] {1, 1, 1});
        float x = r[0];
        float y = r[1];
        float z = r[2];
        float w = r[3];
        float[] m = new float[16];
        m[0] = (1 - 2 * (y * y + z * z)) * s[0];
        m[1] = (2 * (x * y + z * w)) * s[0];
        m[2] = (2 * (x * z - y * w)) * s[0];
        m[4] = (2 * (x * y - z * w)) * s[1];
        m[5] = (1 - 2 * (x * x + z * z)) * s[1];
        m[6] = (2 * (y * z + x * w)) * s[1];
        m[8] = (2 * (x * z + y * w)) * s[2];
        m[9] = (2 * (y * z - x * w)) * s[2];
        m[10] = (1 - 2 * (x * x + y * y)) * s[2];
        m[12] = t[0];
        m[13] = t[1];
        m[14] = t[2];
        m[15] = 1;
        return m;
    }

    static float[] identity() {
        float[] m = new float[16];
        m[0] = 1;
        m[5] = 1;
        m[10] = 1;
        m[15] = 1;
        return m;
    }

    static float[] multiply(float[] a, float[] b) {
        float[] out = new float[16];
        for (int column = 0; column < 4; column++) {
            for (int row = 0; row < 4; row++) {
                float sum = 0;
                for (int k = 0; k < 4; k++) {
                    sum += a[k * 4 + row] * b[column * 4 + k];
                }
                out[column * 4 + row] = sum;
            }
        }
        return out;
    }

    private GlbModel.Material material(Map<String, Object> material) throws MeshFileException {
        Map<String, Object> pbr = map(material.get("pbrMetallicRoughness"));
        float[] factor = floats(pbr, "baseColorFactor", new float[] {1, 1, 1, 1});
        if (factor.length != 4) {
            throw broken("a baseColorFactor has " + factor.length + " numbers");
        }
        boolean unlit = map(material.get("extensions")).containsKey("KHR_materials_unlit");
        int image = -1;
        int wrapS = GlbModel.WRAP_REPEAT;
        int wrapT = GlbModel.WRAP_REPEAT;
        Map<String, Object> base = map(pbr.get("baseColorTexture"));
        if (base.containsKey("index")) {
            Map<String, Object> texture = map(at(list(json, "textures"), integer(base, "index", -1), "texture"));
            if (!texture.containsKey("source")) {
                throw new MeshFileException("The GLB's texture is in a format other than JPEG or PNG (an extension); not supported");
            }
            image = integer(texture, "source", -1);
            at(list(json, "images"), image, "image");
            if (texture.containsKey("sampler")) {
                Map<String, Object> sampler = map(at(list(json, "samplers"), integer(texture, "sampler", -1), "sampler"));
                wrapS = integer(sampler, "wrapS", GlbModel.WRAP_REPEAT);
                wrapT = integer(sampler, "wrapT", GlbModel.WRAP_REPEAT);
            }
        }
        Object cutoff = material.get("alphaCutoff");
        return new GlbModel.Material(image, factor, unlit, wrapS, wrapT, GlbModel.alphaMode(material.get("alphaMode")),
            cutoff instanceof Double ? ((Double) cutoff).floatValue() : 0.5f);
    }

    private int textureSet(int materialIndex) throws MeshFileException {
        Map<String, Object> material = map(list(json, "materials").get(materialIndex));
        return integer(map(map(material.get("pbrMetallicRoughness")).get("baseColorTexture")), "texCoord", 0);
    }

    private GlbModel.Image image(Map<String, Object> image) throws MeshFileException {
        String type = image.get("mimeType") == null ? "" : String.valueOf(image.get("mimeType"));
        if (!"image/jpeg".equals(type) && !"image/png".equals(type)) {
            throw new MeshFileException("The GLB's picture is " + (type.isEmpty() ? "of no stated type" : type) + "; only JPEG and PNG are supported");
        }
        if (!image.containsKey("bufferView")) {
            throw broken("a picture has no buffer view");
        }
        int[] range = view(integer(image, "bufferView", -1));
        byte[] bytes = new byte[range[1]];
        ByteBuffer copy = bin.duplicate();
        copy.position(range[0]);
        copy.get(bytes);
        return new GlbModel.Image(bytes, type);
    }

    // {start in BIN, length, stride or 0} of a buffer view.
    private int[] view(int index) throws MeshFileException {
        Map<String, Object> view = map(at(list(json, "bufferViews"), index, "bufferView"));
        if (map(view.get("extensions")).containsKey("EXT_meshopt_compression")) {
            throw new MeshFileException("Compressed GLB (meshopt) is not supported; export it without compression");
        }
        if (integer(view, "buffer", 0) != 0 || bin == null) {
            throw external();
        }
        long start = integer(view, "byteOffset", 0);
        long length = integer(view, "byteLength", -1);
        if (start < 0 || length < 0 || start + length > bin.capacity()) {
            throw broken("buffer view " + index + " runs past the BIN chunk");
        }
        return new int[] {(int) start, (int) length, integer(view, "byteStride", 0)};
    }

    private int attribute(Map<String, Object> primitive, String name, boolean required) throws MeshFileException {
        Map<String, Object> attributes = map(primitive.get("attributes"));
        if (!attributes.containsKey(name)) {
            if (required) {
                throw broken("a primitive has no " + name);
            }
            return -1;
        }
        return integer(attributes, name, -1);
    }

    // One accessor's numbers as floats (normalized integers scaled to 0..1 or -1..1) or as indices.
    final class Accessor {
        static final int BYTE = 5120;
        static final int UNSIGNED_BYTE = 5121;
        static final int SHORT = 5122;
        static final int UNSIGNED_SHORT = 5123;
        static final int UNSIGNED_INT = 5125;
        static final int FLOAT = 5126;

        final int count;
        final int components;
        final int componentType;
        final boolean normalized;
        final int start;
        final int stride;
        final boolean zeros;
        // A sparse accessor's numbers, all of them, as floats (its base with the sparse values written over it).
        float[] dense;

        Accessor(int count, int components, int componentType, boolean normalized, int start, int stride, boolean zeros) {
            this.count = count;
            this.components = components;
            this.componentType = componentType;
            this.normalized = normalized;
            this.start = start;
            this.stride = stride;
            this.zeros = zeros;
        }

        float get(int element, int component) {
            if (dense != null) {
                return dense[element * components + component];
            }
            if (zeros) {
                return 0;
            }
            int at = start + element * stride + component * size(componentType);
            switch (componentType) {
                case FLOAT:
                    return bin.getFloat(at);
                case UNSIGNED_BYTE:
                    return normalized ? (bin.get(at) & 0xFF) / 255f : bin.get(at) & 0xFF;
                case BYTE:
                    return normalized ? Math.max(bin.get(at) / 127f, -1) : bin.get(at);
                case UNSIGNED_SHORT:
                    return normalized ? (bin.getShort(at) & 0xFFFF) / 65535f : bin.getShort(at) & 0xFFFF;
                case SHORT:
                    return normalized ? Math.max(bin.getShort(at) / 32767f, -1) : bin.getShort(at);
                default:
                    return bin.getInt(at) & 0xFFFFFFFFL;
            }
        }

        long index(int element) {
            if (zeros) {
                return 0;
            }
            int at = start + element * stride;
            switch (componentType) {
                case UNSIGNED_BYTE:
                    return bin.get(at) & 0xFF;
                case UNSIGNED_SHORT:
                    return bin.getShort(at) & 0xFFFF;
                default:
                    return bin.getInt(at) & 0xFFFFFFFFL;
            }
        }
    }

    Accessor accessor(int index) throws MeshFileException {
        Map<String, Object> accessor = map(at(list(json, "accessors"), index, "accessor"));
        int type = integer(accessor, "componentType", -1);
        int size = size(type);
        if (size == 0) {
            throw broken("accessor " + index + " has component type " + type);
        }
        int components = components(accessor.get("type") == null ? "" : String.valueOf(accessor.get("type")));
        if (components == 0) {
            throw broken("accessor " + index + " has type " + accessor.get("type"));
        }
        int count = integer(accessor, "count", -1);
        if (count < 0) {
            throw broken("accessor " + index + " has no count");
        }
        boolean normalized = Boolean.TRUE.equals(accessor.get("normalized"));
        if (accessor.containsKey("sparse")) {
            return sparse(accessor, index, count, components, type, normalized);
        }
        if (!accessor.containsKey("bufferView")) {
            return new Accessor(count, components, type, normalized, 0, 0, true);
        }
        int[] view = view(integer(accessor, "bufferView", -1));
        int element = size * components;
        int stride = view[2] > 0 ? view[2] : element;
        long start = (long) view[0] + integer(accessor, "byteOffset", 0);
        long end = count == 0 ? start : start + (long) stride * (count - 1) + element;
        if (end > (long) view[0] + view[1]) {
            throw broken("accessor " + index + " runs past its buffer view");
        }
        return new Accessor(count, components, type, normalized, (int) start, stride, false);
    }

    // A sparse accessor (as Blender writes morph targets): the base (its buffer view, or zeros) with the listed elements
    // replaced, read whole into floats; only used for vertex data and morph offsets, not for indices.
    private Accessor sparse(Map<String, Object> accessor, int index, int count, int components, int type, boolean normalized) throws MeshFileException {
        Map<String, Object> base = new java.util.HashMap<>(accessor);
        base.remove("sparse");
        if ((long) count * components > (long) maxVertices * 16) {
            throw broken("sparse accessor " + index + " is too large");
        }
        float[] dense = new float[count * components];
        if (base.containsKey("bufferView")) {
            Accessor plain = accessorOf(base, index, count, components, type, normalized);
            for (int e = 0; e < count; e++) {
                for (int c = 0; c < components; c++) {
                    dense[e * components + c] = plain.get(e, c);
                }
            }
        }
        Map<String, Object> sparse = map(accessor.get("sparse"));
        int listed = integer(sparse, "count", -1);
        Map<String, Object> indices = map(sparse.get("indices"));
        Map<String, Object> values = map(sparse.get("values"));
        if (listed < 0 || !indices.containsKey("bufferView") || !values.containsKey("bufferView")) {
            throw broken("sparse accessor " + index + " is incomplete");
        }
        int indexType = integer(indices, "componentType", -1);
        Accessor where = new Accessor(listed, 1, indexType, false, viewStart(indices, listed * size(indexType), index), size(indexType), false);
        Accessor what = new Accessor(listed, components, type, normalized, viewStart(values, listed * size(type) * components, index),
            size(type) * components, false);
        for (int i = 0; i < listed; i++) {
            long element = where.index(i);
            if (element >= count) {
                throw broken("sparse accessor " + index + " names element " + element + " of " + count);
            }
            for (int c = 0; c < components; c++) {
                dense[(int) element * components + c] = what.get(i, c);
            }
        }
        Accessor out = new Accessor(count, components, type, normalized, 0, 0, true);
        out.dense = dense;
        return out;
    }

    // Where a sparse part's numbers start in BIN, checked to fit its buffer view.
    private int viewStart(Map<String, Object> part, int length, int index) throws MeshFileException {
        if (size(integer(part, "componentType", Accessor.FLOAT)) == 0) {
            throw broken("sparse accessor " + index + " has a bad component type");
        }
        int[] view = view(integer(part, "bufferView", -1));
        long start = (long) view[0] + integer(part, "byteOffset", 0);
        if (start + length > (long) view[0] + view[1]) {
            throw broken("sparse accessor " + index + " runs past its buffer view");
        }
        return (int) start;
    }

    private Accessor accessorOf(Map<String, Object> accessor, int index, int count, int components, int type, boolean normalized) throws MeshFileException {
        int size = size(type);
        int[] view = view(integer(accessor, "bufferView", -1));
        int element = size * components;
        int stride = view[2] > 0 ? view[2] : element;
        long start = (long) view[0] + integer(accessor, "byteOffset", 0);
        long end = count == 0 ? start : start + (long) stride * (count - 1) + element;
        if (end > (long) view[0] + view[1]) {
            throw broken("accessor " + index + " runs past its buffer view");
        }
        return new Accessor(count, components, type, normalized, (int) start, stride, false);
    }

    static int size(int componentType) {
        switch (componentType) {
            case Accessor.BYTE:
            case Accessor.UNSIGNED_BYTE:
                return 1;
            case Accessor.SHORT:
            case Accessor.UNSIGNED_SHORT:
                return 2;
            case Accessor.UNSIGNED_INT:
            case Accessor.FLOAT:
                return 4;
            default:
                return 0;
        }
    }

    static int components(String type) {
        switch (type) {
            case "SCALAR":
                return 1;
            case "VEC2":
                return 2;
            case "VEC3":
                return 3;
            case "VEC4":
                return 4;
            case "MAT4":
                return 16;
            default:
                return 0;
        }
    }

    private static MeshFileException broken(String why) {
        return new MeshFileException("The GLB is broken: " + why);
    }

    private static <T> T at(List<T> items, int index, String what) throws MeshFileException {
        if (index < 0 || index >= items.size()) {
            throw broken("it names " + what + " " + index + " of " + items.size());
        }
        return items.get(index);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object value) {
        return value instanceof Map ? (Map<String, Object>) value : java.util.Collections.emptyMap();
    }

    @SuppressWarnings("unchecked")
    private static List<Object> list(Map<String, Object> object, String key) {
        Object value = object.get(key);
        return value instanceof List ? (List<Object>) value : java.util.Collections.emptyList();
    }

    private static int integer(Map<String, Object> object, String key, int fallback) throws MeshFileException {
        Object value = object.get(key);
        return value == null ? fallback : number(value);
    }

    private static int number(Object value) throws MeshFileException {
        if (!(value instanceof Double)) {
            throw broken("a number is " + value);
        }
        double number = (Double) value;
        if (number != Math.rint(number) || Math.abs(number) > Integer.MAX_VALUE) {
            throw broken(String.format(Locale.ROOT, "%s is not a whole number", value));
        }
        return (int) number;
    }

    private static float floatOf(Object value) throws MeshFileException {
        if (!(value instanceof Double)) {
            throw broken("a number is " + value);
        }
        return ((Double) value).floatValue();
    }

    private static float[] floats(Map<String, Object> object, String key, float[] fallback) throws MeshFileException {
        List<Object> values = list(object, key);
        if (values.isEmpty()) {
            return fallback;
        }
        float[] out = new float[values.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = floatOf(values.get(i));
        }
        return out;
    }
}
