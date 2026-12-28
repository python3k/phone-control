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
// sparse accessors, other required extensions and pictures that are not JPEG or PNG. Skins, animations and morph
// targets are left out: the static pose is shown.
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
                for (int v = 0; v < position.count; v++) {
                    float x = position.get(v, 0);
                    float y = position.get(v, 1);
                    float z = position.get(v, 2);
                    float[] m = instance.matrix;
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
        return new GlbModel(mesh, materials, images, motion, skipped);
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

        Instance(int mesh, float[] matrix) {
            this.mesh = mesh;
            this.matrix = matrix;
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
            found.add(new Instance(integer(node, "mesh", -1), world));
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
        return new GlbModel.Material(image, factor, unlit, wrapS, wrapT);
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
        if (accessor.containsKey("sparse")) {
            throw new MeshFileException("The GLB uses sparse accessors, which are not supported");
        }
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
