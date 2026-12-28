package local.pcphone;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;

public final class GlbCheck {

    private static final Path REAL_FILE = Paths.get("/mnt/sdcard/Pictures/converge_best.glb");
    private static final byte[] FAKE_JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 1, 2, 3, (byte) 0xFF, (byte) 0xD9};

    private static int checks;
    private static int failures;

    public static void main(String[] args) throws IOException {
        indexedTriangleWithTexture();
        interleavedAndNestedNodes();
        primitivesAndMaterials();
        unindexedAndQuantized();
        motionIgnored();
        refusals();
        throughMeshFiles();
        texels();
        rasterUsesTexture();
        texturedPacking();
        shaders();
        setting();
        realFile();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    // A little-endian buffer for a test BIN chunk.
    static final class Bin {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        int at() {
            return bytes.size();
        }

        Bin floats(float... values) {
            ByteBuffer b = ByteBuffer.allocate(values.length * 4).order(ByteOrder.LITTLE_ENDIAN);
            for (float v : values) {
                b.putFloat(v);
            }
            bytes.write(b.array(), 0, b.capacity());
            return this;
        }

        Bin shorts(int... values) {
            ByteBuffer b = ByteBuffer.allocate(values.length * 2).order(ByteOrder.LITTLE_ENDIAN);
            for (int v : values) {
                b.putShort((short) v);
            }
            bytes.write(b.array(), 0, b.capacity());
            return this;
        }

        Bin ints(int... values) {
            ByteBuffer b = ByteBuffer.allocate(values.length * 4).order(ByteOrder.LITTLE_ENDIAN);
            for (int v : values) {
                b.putInt(v);
            }
            bytes.write(b.array(), 0, b.capacity());
            return this;
        }

        Bin raw(byte... values) {
            bytes.write(values, 0, values.length);
            return this;
        }

        Bin pad() {
            while (bytes.size() % 4 != 0) {
                bytes.write(0);
            }
            return this;
        }
    }

    static byte[] glb(String json, byte[] bin) {
        byte[] text = json.getBytes(StandardCharsets.UTF_8);
        int jsonLength = (text.length + 3) & ~3;
        int binLength = bin == null ? 0 : (bin.length + 3) & ~3;
        int total = 12 + 8 + jsonLength + (bin == null ? 0 : 8 + binLength);
        ByteBuffer out = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN);
        out.putInt(GlbReader.MAGIC).putInt(2).putInt(total);
        out.putInt(jsonLength).putInt(GlbReader.JSON_CHUNK).put(text);
        for (int i = text.length; i < jsonLength; i++) {
            out.put((byte) ' ');
        }
        if (bin != null) {
            out.putInt(binLength).putInt(GlbReader.BIN_CHUNK).put(bin);
            for (int i = bin.length; i < binLength; i++) {
                out.put((byte) 0);
            }
        }
        return out.array();
    }

    static GlbModel read(byte[] file) throws IOException {
        return MeshFiles.read(new ByteArrayInputStream(file), "test.glb", file.length, null).glb;
    }

    // One triangle: positions, uvs, ushort indices, a textured unlit material, a node with translation and scale.
    static byte[] triangle(String extraTop, String nodeTransform, String materialExtras, String imageType) {
        Bin bin = new Bin();
        bin.floats(0, 0, 0, 1, 0, 0, 0, 1, 0);
        bin.floats(0, 1, 1, 1, 0, 0);
        bin.shorts(0, 1, 2).pad();
        int imageAt = bin.at();
        bin.raw(FAKE_JPEG).pad();
        String json = "{\"asset\":{\"version\":\"2.0\"}," + extraTop + "\"scene\":0,\"scenes\":[{\"nodes\":[0]}],"
            + "\"nodes\":[{\"mesh\":0" + nodeTransform + "}],"
            + "\"meshes\":[{\"primitives\":[{\"attributes\":{\"POSITION\":0,\"TEXCOORD_0\":1},\"indices\":2,\"material\":0,\"mode\":4}]}],"
            + "\"materials\":[{\"pbrMetallicRoughness\":{\"baseColorTexture\":{\"index\":0},\"baseColorFactor\":[1,0.5,0.25,1]}" + materialExtras + "}],"
            + "\"textures\":[{\"source\":0,\"sampler\":0}],\"samplers\":[{\"wrapS\":33071,\"wrapT\":33648}],"
            + "\"images\":[{\"bufferView\":3,\"mimeType\":\"" + imageType + "\"}],"
            + "\"buffers\":[{\"byteLength\":" + bin.at() + "}],"
            + "\"bufferViews\":[{\"buffer\":0,\"byteOffset\":0,\"byteLength\":36},{\"buffer\":0,\"byteOffset\":36,\"byteLength\":24},"
            + "{\"buffer\":0,\"byteOffset\":60,\"byteLength\":6},{\"buffer\":0,\"byteOffset\":" + imageAt + ",\"byteLength\":" + FAKE_JPEG.length + "}],"
            + "\"accessors\":[{\"bufferView\":0,\"componentType\":5126,\"count\":3,\"type\":\"VEC3\"},"
            + "{\"bufferView\":1,\"componentType\":5126,\"count\":3,\"type\":\"VEC2\"},"
            + "{\"bufferView\":2,\"componentType\":5123,\"count\":3,\"type\":\"SCALAR\"}]}";
        return glb(json, bin.bytes.toByteArray());
    }

    private static void indexedTriangleWithTexture() throws IOException {
        GlbModel model = read(triangle("", ",\"translation\":[10,20,30],\"scale\":[2,2,2]", ",\"extensions\":{\"KHR_materials_unlit\":{}}", "image/jpeg"));
        Mesh mesh = model.mesh;
        expect("vertices", 3, mesh.vertexCount());
        expect("triangles", "[0, 1, 2]", Arrays.toString(mesh.triangles));
        expect("scaled then moved", "[10.0, 20.0, 30.0, 12.0, 20.0, 30.0, 10.0, 22.0, 30.0]", Arrays.toString(mesh.positions));
        expect("uvs as written (v = 0 the top row)", "[0.0, 1.0, 1.0, 1.0, 0.0, 0.0]", Arrays.toString(mesh.uvs));
        expect("factor in the vertex colours", "[1.0, 0.5, 0.25]", Arrays.toString(Arrays.copyOf(mesh.colours, 3)));
        expect("one group with material 0", "[0]/[0]", Arrays.toString(mesh.groupStarts) + "/" + Arrays.toString(mesh.groupMaterials));
        expect("image bytes found", true, Arrays.equals(FAKE_JPEG, model.images.get(0).bytes));
        expect("mime type", "image/jpeg", model.images.get(0).mimeType);
        expect("textured", true, model.textured());
        expect("unlit", true, model.unlit());
        expect("wrap s clamp", GlbModel.WRAP_CLAMP, model.materials.get(0).wrapS);
        expect("wrap t mirror", GlbModel.WRAP_MIRROR, model.materials.get(0).wrapT);
        GlbModel lit = read(triangle("", "", "", "image/png"));
        expect("without the unlit extension it is lit", false, lit.unlit());
        expect("png accepted", "image/png", lit.images.get(0).mimeType);
        GlbModel rotated = read(triangle("", ",\"rotation\":[0,0,0.7071068,0.7071068]", "", "image/jpeg"));
        expect("rotation 90 degrees about z turns +x to +y", "0.0 1.0", round(rotated.mesh.positions[3]) + " " + round(rotated.mesh.positions[4]));
    }

    // Positions and uvs interleaved in one strided view, ubyte indices, a parent with a matrix and a child with
    // translation.
    private static void interleavedAndNestedNodes() throws IOException {
        Bin bin = new Bin();
        bin.floats(0, 0, 0, 0.25f, 0.75f);
        bin.floats(1, 0, 0, 0.5f, 0.5f);
        bin.floats(0, 0, 1, 1, 0);
        int indexAt = bin.at();
        bin.raw((byte) 2, (byte) 1, (byte) 0).pad();
        int imageAt = bin.at();
        bin.raw(FAKE_JPEG).pad();
        String json = "{\"asset\":{\"version\":\"2.0\"},\"scenes\":[{\"nodes\":[0]}],"
            + "\"nodes\":[{\"matrix\":[1,0,0,0, 0,1,0,0, 0,0,1,0, 5,0,0,1],\"children\":[1]},{\"mesh\":0,\"translation\":[0,3,0]}],"
            + "\"meshes\":[{\"primitives\":[{\"attributes\":{\"POSITION\":0,\"TEXCOORD_0\":1},\"indices\":2,\"material\":0}]}],"
            + "\"materials\":[{\"pbrMetallicRoughness\":{\"baseColorTexture\":{\"index\":0}}}],"
            + "\"textures\":[{\"source\":0}],\"images\":[{\"bufferView\":2,\"mimeType\":\"image/jpeg\"}],"
            + "\"buffers\":[{\"byteLength\":" + bin.at() + "}],"
            + "\"bufferViews\":[{\"buffer\":0,\"byteOffset\":0,\"byteLength\":60,\"byteStride\":20},"
            + "{\"buffer\":0,\"byteOffset\":" + indexAt + ",\"byteLength\":3},{\"buffer\":0,\"byteOffset\":" + imageAt + ",\"byteLength\":" + FAKE_JPEG.length + "}],"
            + "\"accessors\":[{\"bufferView\":0,\"componentType\":5126,\"count\":3,\"type\":\"VEC3\"},"
            + "{\"bufferView\":0,\"byteOffset\":12,\"componentType\":5126,\"count\":3,\"type\":\"VEC2\"},"
            + "{\"bufferView\":1,\"componentType\":5121,\"count\":3,\"type\":\"SCALAR\"}]}";
        GlbModel model = read(glb(json, bin.bytes.toByteArray()));
        expect("parent matrix and child translation", "[5.0, 3.0, 0.0, 6.0, 3.0, 0.0, 5.0, 3.0, 1.0]", Arrays.toString(model.mesh.positions));
        expect("strided uvs", "[0.25, 0.75, 0.5, 0.5, 1.0, 0.0]", Arrays.toString(model.mesh.uvs));
        expect("ubyte indices", "[2, 1, 0]", Arrays.toString(model.mesh.triangles));
        expect("default wrap repeats", GlbModel.WRAP_REPEAT, model.materials.get(0).wrapS);
    }

    // Two primitives with their own materials (one textured, one a plain colour), uint indices, a mesh used by two
    // nodes.
    private static void primitivesAndMaterials() throws IOException {
        Bin bin = new Bin();
        bin.floats(0, 0, 0, 1, 0, 0, 0, 1, 0);
        bin.floats(0, 0, 1, 0, 0, 1);
        bin.ints(0, 1, 2);
        int imageAt = bin.at();
        bin.raw(FAKE_JPEG).pad();
        String json = "{\"asset\":{\"version\":\"2.0\"},\"scene\":0,\"scenes\":[{\"nodes\":[0,1]}],"
            + "\"nodes\":[{\"mesh\":0},{\"mesh\":0,\"translation\":[0,0,5]}],"
            + "\"meshes\":[{\"primitives\":[{\"attributes\":{\"POSITION\":0,\"TEXCOORD_0\":1},\"indices\":2,\"material\":0},"
            + "{\"attributes\":{\"POSITION\":0},\"indices\":2,\"material\":1}]}],"
            + "\"materials\":[{\"pbrMetallicRoughness\":{\"baseColorTexture\":{\"index\":0}}},{\"pbrMetallicRoughness\":{\"baseColorFactor\":[0,1,0,1]}}],"
            + "\"textures\":[{\"source\":0}],\"images\":[{\"bufferView\":3,\"mimeType\":\"image/jpeg\"}],"
            + "\"buffers\":[{\"byteLength\":" + bin.at() + "}],"
            + "\"bufferViews\":[{\"buffer\":0,\"byteOffset\":0,\"byteLength\":36},{\"buffer\":0,\"byteOffset\":36,\"byteLength\":24},"
            + "{\"buffer\":0,\"byteOffset\":60,\"byteLength\":12},{\"buffer\":0,\"byteOffset\":" + imageAt + ",\"byteLength\":" + FAKE_JPEG.length + "}],"
            + "\"accessors\":[{\"bufferView\":0,\"componentType\":5126,\"count\":3,\"type\":\"VEC3\"},"
            + "{\"bufferView\":1,\"componentType\":5126,\"count\":3,\"type\":\"VEC2\"},"
            + "{\"bufferView\":2,\"componentType\":5125,\"count\":3,\"type\":\"SCALAR\"}]}";
        GlbModel model = read(glb(json, bin.bytes.toByteArray()));
        Mesh mesh = model.mesh;
        expect("two nodes, two primitives: 12 vertices", 12, mesh.vertexCount());
        expect("4 triangles", 4, mesh.triangleCount());
        expect("groups alternate material", "[0, 1, 2, 3]/[0, 1, 0, 1]", Arrays.toString(mesh.groupStarts) + "/" + Arrays.toString(mesh.groupMaterials));
        expect("second primitive's vertices are its own", "[3, 4, 5]", Arrays.toString(mesh.groupTriangles(1)));
        expect("plain colour material", "[0.0, 1.0, 0.0]", Arrays.toString(Arrays.copyOfRange(mesh.colours, 9, 12)));
        expect("the second node is moved", 5.0f, mesh.positions[6 * 3 + 2]);
        expect("triangle materials", "[0, 1, 0, 1]", Arrays.toString(mesh.triangleMaterials()));
        expect("still textured", true, model.textured());
        expect("mixed lit", false, model.unlit());
    }

    // No indices, no scenes (root nodes found), normalized ushort uvs (KHR_mesh_quantization), no texture at all.
    private static void unindexedAndQuantized() throws IOException {
        Bin bin = new Bin();
        bin.floats(0, 0, 0, 1, 0, 0, 0, 2, 0, 0, 0, 0, 1, 0, 0, 0, 2, 0);
        String json = "{\"asset\":{\"version\":\"2.0\"},\"extensionsRequired\":[\"KHR_mesh_quantization\"],"
            + "\"nodes\":[{\"mesh\":0}],\"meshes\":[{\"primitives\":[{\"attributes\":{\"POSITION\":0}},{\"attributes\":{\"POSITION\":0},\"mode\":0}]}],"
            + "\"buffers\":[{\"byteLength\":72}],\"bufferViews\":[{\"buffer\":0,\"byteLength\":72}],"
            + "\"accessors\":[{\"bufferView\":0,\"componentType\":5126,\"count\":6,\"type\":\"VEC3\"}]}";
        GlbModel model = read(glb(json, bin.bytes.toByteArray()));
        expect("sequential triangles of the points (one primitive skipped)", "[0, 1, 2, 3, 4, 5]", Arrays.toString(model.mesh.triangles));
        expect("points primitive skipped", 1, model.primitivesSkipped);
        expect("no uvs without texture", 0, model.mesh.uvs.length);
        expect("not textured", false, model.textured());
        expect("default white", "[1.0, 1.0, 1.0]", Arrays.toString(Arrays.copyOf(model.mesh.colours, 3)));
        Bin q = new Bin();
        q.floats(0, 0, 0, 1, 0, 0, 0, 1, 0);
        q.shorts(0, 0, 65535, 0, 0, 65535);
        q.raw(FAKE_JPEG).pad();
        String quantized = "{\"asset\":{\"version\":\"2.0\"},\"nodes\":[{\"mesh\":0}],"
            + "\"meshes\":[{\"primitives\":[{\"attributes\":{\"POSITION\":0,\"TEXCOORD_0\":1},\"material\":0}]}],"
            + "\"materials\":[{\"pbrMetallicRoughness\":{\"baseColorTexture\":{\"index\":0}}}],"
            + "\"textures\":[{\"source\":0}],\"images\":[{\"bufferView\":2,\"mimeType\":\"image/jpeg\"}],"
            + "\"buffers\":[{\"byteLength\":" + q.at() + "}],"
            + "\"bufferViews\":[{\"buffer\":0,\"byteLength\":36},{\"buffer\":0,\"byteOffset\":36,\"byteLength\":12},{\"buffer\":0,\"byteOffset\":48,\"byteLength\":" + FAKE_JPEG.length + "}],"
            + "\"accessors\":[{\"bufferView\":0,\"componentType\":5126,\"count\":3,\"type\":\"VEC3\"},"
            + "{\"bufferView\":1,\"componentType\":5123,\"normalized\":true,\"count\":3,\"type\":\"VEC2\"}]}";
        GlbModel small = read(glb(quantized, q.bytes.toByteArray()));
        expect("normalized ushort uvs", "[0.0, 0.0, 1.0, 0.0, 0.0, 1.0]", Arrays.toString(small.mesh.uvs));
    }

    private static void motionIgnored() throws IOException {
        GlbModel model = read(triangle("\"animations\":[{\"channels\":[],\"samplers\":[]}],", "", "", "image/jpeg"));
        expect("animations do not stop the read", 3, model.mesh.vertexCount());
        expect("animations noted", true, model.motionIgnored);
        expect("a still file has none", false, read(triangle("", "", "", "image/jpeg")).motionIgnored);
    }

    private static void refusals() {
        refused("draco", () -> read(triangle("\"extensionsUsed\":[\"KHR_draco_mesh_compression\"],", "", "", "image/jpeg")), "Draco");
        refused("meshopt", () -> read(triangle("\"extensionsUsed\":[\"EXT_meshopt_compression\"],", "", "", "image/jpeg")), "meshopt");
        refused("unknown required extension", () -> read(triangle("\"extensionsRequired\":[\"KHR_texture_basisu\"],", "", "", "image/jpeg")),
            "KHR_texture_basisu");
        refused("webp picture", () -> read(triangle("", "", "", "image/webp")), "only JPEG and PNG");
        String external = "{\"asset\":{\"version\":\"2.0\"},\"buffers\":[{\"byteLength\":36,\"uri\":\"model.bin\"}],\"meshes\":[]}";
        refused("external bin", () -> read(glb(external, null)), "external files");
        String externalImage = "{\"asset\":{\"version\":\"2.0\"},\"images\":[{\"uri\":\"atlas.jpg\"}],\"meshes\":[]}";
        refused("external picture", () -> read(glb(externalImage, null)), "external files");
        String sparse = "{\"asset\":{\"version\":\"2.0\"},\"meshes\":[{\"primitives\":[{\"attributes\":{\"POSITION\":0}}]}],"
            + "\"accessors\":[{\"componentType\":5126,\"count\":3,\"type\":\"VEC3\",\"sparse\":{\"count\":1}}]}";
        refused("sparse accessor", () -> read(glb(sparse, new byte[4])), "sparse");
        String points = "{\"asset\":{\"version\":\"2.0\"},\"meshes\":[{\"primitives\":[{\"attributes\":{\"POSITION\":0},\"mode\":0}]}],"
            + "\"buffers\":[{\"byteLength\":36}],\"bufferViews\":[{\"buffer\":0,\"byteLength\":36}],"
            + "\"accessors\":[{\"bufferView\":0,\"componentType\":5126,\"count\":3,\"type\":\"VEC3\"}]}";
        refused("points only", () -> read(glb(points, new byte[36])), "only meshes are supported");
        String pastView = points.replace(",\"mode\":0", "").replace("\"count\":3", "\"count\":4");
        refused("accessor past its view", () -> read(glb(pastView, new byte[36])), "runs past");
        String badIndex = "{\"asset\":{\"version\":\"2.0\"},\"meshes\":[{\"primitives\":[{\"attributes\":{\"POSITION\":0},\"indices\":1}]}],"
            + "\"buffers\":[{\"byteLength\":44}],\"bufferViews\":[{\"buffer\":0,\"byteLength\":36},{\"buffer\":0,\"byteOffset\":36,\"byteLength\":6}],"
            + "\"accessors\":[{\"bufferView\":0,\"componentType\":5126,\"count\":3,\"type\":\"VEC3\"},{\"bufferView\":1,\"componentType\":5123,\"count\":3,\"type\":\"SCALAR\"}]}";
        Bin indices = new Bin().floats(new float[9]).shorts(0, 1, 7).pad();
        refused("index out of range", () -> read(glb(badIndex, indices.bytes.toByteArray())), "names vertex 7");
        byte[] version1 = glb("{}", null);
        ByteBuffer.wrap(version1).order(ByteOrder.LITTLE_ENDIAN).putInt(4, 1);
        refused("glTF 1", () -> read(version1), "glTF 2.0");
        refused("not json", () -> read(glb("{nope", null)), "JSON");
        byte[] big = glb("{}", null);
        ByteBuffer.wrap(big).order(ByteOrder.LITTLE_ENDIAN).putInt(8, (int) (MeshFiles.MAX_BYTES + 1));
        refused("too big by its header", () -> read(big), "the limit is");
    }

    private static void throughMeshFiles() throws IOException {
        byte[] file = triangle("", "", ",\"extensions\":{\"KHR_materials_unlit\":{}}", "image/jpeg");
        MeshFiles.Result sniffed = MeshFiles.read(new ByteArrayInputStream(file), "download.bin", file.length, null);
        expect("glTF magic wins over the name", MeshFiles.Format.GLB, sniffed.format);
        expect("result carries the model", true, sniffed.glb != null && sniffed.mesh == sniffed.glb.mesh);
        Mesh fitted = MeshFit.fit(sniffed.mesh, MeshFit.Up.Y);
        expect("fit keeps the uvs", true, fitted.uvs == sniffed.mesh.uvs);
        expect("fit keeps the groups", true, fitted.groupMaterials == sniffed.mesh.groupMaterials);
        expect("fitted height 1", 1.0f, max(fitted.positions, 1));
        Mesh framed = FigureMesh.framed(fitted);
        expect("framing keeps the uvs", true, framed.textured());
        MeshFiles.Result obj = MeshFiles.read(new ByteArrayInputStream("g part\nv 0 0 0\nv 1 0 0\nv 0 1 0\nf 1 2 3\n".getBytes(StandardCharsets.US_ASCII)),
            "part.obj", -1, null);
        expect("an OBJ that starts with a group line stays OBJ", MeshFiles.Format.OBJ, obj.format);
    }

    private static void texels() {
        int red = 0xFFFF0000;
        int blue = 0xFF0000FF;
        MeshTexels.Picture picture = new MeshTexels.Picture(new int[] {red, red, blue, blue}, 2, 2);
        GlbModel.Material clamp = new GlbModel.Material(0, new float[] {1, 1, 1, 1}, true, GlbModel.WRAP_CLAMP, GlbModel.WRAP_CLAMP);
        GlbModel.Material repeat = new GlbModel.Material(0, new float[] {1, 1, 1, 1}, true, GlbModel.WRAP_REPEAT, GlbModel.WRAP_REPEAT);
        GlbModel.Material none = new GlbModel.Material(-1, new float[] {1, 1, 1, 1}, true, GlbModel.WRAP_REPEAT, GlbModel.WRAP_REPEAT);
        MeshTexels texels = new MeshTexels(new MeshTexels.Picture[] {picture}, Arrays.asList(clamp, repeat, none));
        expect("v = 0 is the top row", 0xFF0000, texels.rgb(0, 0.5f, 0.0f));
        expect("v = 1 is the bottom row", 0x0000FF, texels.rgb(0, 0.5f, 1.0f));
        expect("bilinear in the middle", 0x800080, texels.rgb(0, 0.5f, 0.5f));
        expect("clamp beyond 1", 0x0000FF, texels.rgb(0, 0.5f, 3.0f));
        expect("repeat beyond 1", 0xFF0000, texels.rgb(1, 0.5f, 1.25f));
        expect("no picture is white", 0xFFFFFF, texels.rgb(2, 0.5f, 0.5f));
        expect("mirror flips odd tiles", 0.25f, MeshTexels.wrap(1.75f, GlbModel.WRAP_MIRROR));
        expect("repeat keeps the fraction", 0.75f, MeshTexels.wrap(-0.25f, GlbModel.WRAP_REPEAT));
        expect("sample size 4096 -> 2048", 2, MeshTexels.sampleSize(4096, 4096, 2048));
        expect("sample size 4096 -> 4096", 1, MeshTexels.sampleSize(4096, 4096, 4096));
        expect("sample size 4096 -> 1024", 4, MeshTexels.sampleSize(4096, 2048, 1024));
        expect("sample size 3000 -> 2048 stays 1 (then scaled)", 1, MeshTexels.sampleSize(3000, 3000, 2048));
        expect("scaled keeps the shape", "[2048, 1024]", Arrays.toString(MeshTexels.scaledSize(4096, 2048, 2048)));
        expect("small stays", "[512, 300]", Arrays.toString(MeshTexels.scaledSize(512, 300, 2048)));
        expect("power of two below", 2048, MeshTexels.powerOfTwoBelow(3000));
    }

    // A square facing the front with a picture red on top, blue below: the view at angle 0 shows red above blue.
    private static void rasterUsesTexture() {
        float[] positions = {-0.5f, 0, 0, 0.5f, 0, 0, 0.5f, 1, 0, -0.5f, 1, 0};
        float[] uvs = {0, 1, 1, 1, 1, 0, 0, 0};
        float[] white = new float[12];
        Arrays.fill(white, 1);
        Mesh square = new Mesh(positions, white, new int[] {0, 1, 2, 0, 2, 3}, uvs, new int[] {0}, new int[] {0});
        int red = 0xFFFF0000;
        int blue = 0xFF0000FF;
        int[] pixels = new int[16 * 16];
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = i < pixels.length / 2 ? red : blue;
        }
        GlbModel.Material material = new GlbModel.Material(0, new float[] {1, 1, 1, 1}, true, GlbModel.WRAP_CLAMP, GlbModel.WRAP_CLAMP);
        MeshTexels texels = new MeshTexels(new MeshTexels.Picture[] {new MeshTexels.Picture(pixels, 16, 16)}, Collections.singletonList(material));
        MeshRaster.Picture view = new MeshRaster(square, false, texels).draw(0, 0, 40, 40);
        int top = view.argb[8 * view.width + view.width / 2];
        int bottom = view.argb[32 * view.width + view.width / 2];
        expect("upper half red", 0xFFFF0000, top);
        expect("lower half blue", 0xFF0000FF, bottom);
        MeshRaster.Picture plain = new MeshRaster(square, false, null).draw(0, 0, 40, 40);
        expect("without pictures the vertex colour shows", 0xFFFFFFFF, plain.argb[8 * plain.width + plain.width / 2]);
        MeshRaster.Picture lit = new MeshRaster(square, true, texels).draw(0, 0, 40, 40);
        int litRed = (lit.argb[8 * lit.width + lit.width / 2] >> 16) & 0xFF;
        expect("lit pictures are shaded, never black", true, litRed > 80 && litRed < 255);
    }

    private static void texturedPacking() {
        float[] positions = {0, 0, 0, 1, 0, 0, 0, 1, 0};
        float[] colours = {1, 1, 1, 1, 1, 1, 1, 1, 1};
        float[] normals = {0, 0, 1, 0, 0, 1, 0, 0, 1};
        float[] uvs = {0.25f, 0.5f, 1, 0, 0, 1};
        MeshChunks.Chunk chunk = MeshChunks.split(new int[] {0, 1, 2}, 3, MeshChunks.MAX_VERTICES).get(0);
        MeshChunks.Packed packed = MeshChunks.pack(chunk, positions, colours, normals, uvs, 2);
        expect("textured stride", MeshChunks.TEXTURED_STRIDE, packed.stride);
        expect("textured bytes", 3 * MeshChunks.TEXTURED_STRIDE, packed.vertices.capacity());
        expect("material kept", 2, packed.material);
        expect("uv at its offset", 0.5f, packed.vertices.order(ByteOrder.nativeOrder()).getFloat(MeshChunks.UV_OFFSET + 4));
        MeshChunks.Packed plain = MeshChunks.pack(chunk, positions, colours, normals);
        expect("plain stride", MeshChunks.STRIDE, plain.stride);
        expect("plain has no material", false, plain.textured());
    }

    private static void shaders() {
        expect("textured vertex shader passes uvs", true, MeshLive.TEXTURED_VERTEX_SHADER.contains("attribute vec2 a_uv;")
            && MeshLive.TEXTURED_VERTEX_SHADER.contains("v_uv = a_uv;"));
        expect("textured fragment shader samples", true, MeshLive.TEXTURED_FRAGMENT_SHADER.contains("texture2D(u_texture, v_uv).rgb * v_colour"));
        expect("plain shaders unchanged", false, MeshLive.FRAGMENT_SHADER.contains("u_texture"));
        expect("occlusion kept in the textured shader", true, MeshLive.TEXTURED_FRAGMENT_SHADER.contains(ArOcclusion.shaderLines()));
    }

    private static void setting() throws IOException {
        expect("4096 parses", 4096, FigureTextureSettings.parse(" 4096 "));
        expect("2048 parses", 2048, FigureTextureSettings.parse("2048"));
        expect("1024 refused", null, FigureTextureSettings.parse("1024"));
        expect("default 4096", 4096, FigureTextureSettings.DEFAULT_PX);
        String voice = text("src/local/pcphone/VoiceService.java");
        expect("config line", true, voice.contains("\"config \" + FigureTextureSettings.COMMAND + \" \"") && voice.contains("FigureTextureSettings.set(this, value)"));
        expect("status shows it", true, voice.contains("\"figure_texture_px\""));
        String settings = text("src/local/pcphone/SettingsActivity.java");
        expect("settings screen row", true, settings.contains("choiceRow(TEXTURE_SIZE_TITLE") && settings.contains("\"3D texture size\""));
        expect("loaded with the stage", true, text("src/local/pcphone/NpcStage.java").contains("FigureTextureSettings.load(context)"));
        expect("builder reads it", true, text("src/local/pcphone/MeshFileBuilder.java").contains("FigureTextureSettings.maxPx"));
        expect("renderer caps it", true, text("src/local/pcphone/ArMeshRenderer.java").contains("Math.min(FigureTextureSettings.maxPx, maxTexturePx)"));
        expect("client help", true, text("client/pcphone.js").contains("figure-texture 4096|2048"));
        expect("picker offers glb", true, text("src/local/pcphone/ConversationActivity.java").contains("\"application/ply\", \"model/gltf-binary\""));
    }

    private static void realFile() throws IOException {
        if (!Files.isReadable(REAL_FILE)) {
            System.out.println("NOTE " + REAL_FILE + " not readable; real file skipped");
            return;
        }
        long started = System.nanoTime();
        MeshFiles.Result read;
        try (InputStream in = Files.newInputStream(REAL_FILE)) {
            read = MeshFiles.read(in, REAL_FILE.getFileName().toString(), Files.size(REAL_FILE), null);
        }
        long ms = (System.nanoTime() - started) / 1_000_000;
        GlbModel model = read.glb;
        expect("real: vertices", 900000, model.mesh.vertexCount());
        expect("real: triangles", 300000, model.mesh.triangleCount());
        expect("real: one group, material 0", "[0]", Arrays.toString(model.mesh.groupMaterials));
        expect("real: one picture", 1, model.images.size());
        byte[] jpeg = model.images.get(0).bytes;
        expect("real: picture bytes", 11083660, jpeg.length);
        expect("real: a JPEG", true, (jpeg[0] & 0xFF) == 0xFF && (jpeg[1] & 0xFF) == 0xD8);
        expect("real: JPEG ends", true, endsJpeg(jpeg));
        int[] size = jpegSize(jpeg);
        expect("real: the atlas size (not a power of two)", "3880x3870", size[0] + "x" + size[1]);
        expect("real: textured", true, model.textured());
        expect("real: unlit", true, model.unlit());
        float minUv = Float.MAX_VALUE;
        float maxUv = -Float.MAX_VALUE;
        for (float uv : model.mesh.uvs) {
            minUv = Math.min(minUv, uv);
            maxUv = Math.max(maxUv, uv);
        }
        expect("real: uvs within 0..1", true, minUv >= 0 && maxUv <= 1);
        expect("real: height about 1.7 m", true, Math.abs(max(model.mesh.positions, 1) - 1.6959f) < 1e-3);
        Mesh fitted = MeshFit.fit(model.mesh, MeshFit.Up.Y);
        expect("real: fits", 1.0f, Math.round(max(fitted.positions, 1) * 1000) / 1000f);
        System.out.println("real file read in " + ms + " ms");
    }

    private static boolean endsJpeg(byte[] jpeg) {
        for (int i = jpeg.length - 1; i > jpeg.length - 8 && i > 0; i--) {
            if ((jpeg[i - 1] & 0xFF) == 0xFF && (jpeg[i] & 0xFF) == 0xD9) {
                return true;
            }
        }
        return false;
    }

    // {width, height} from the JPEG's start-of-frame marker.
    private static int[] jpegSize(byte[] jpeg) {
        int at = 2;
        while (at + 9 < jpeg.length) {
            int marker = jpeg[at + 1] & 0xFF;
            int length = ((jpeg[at + 2] & 0xFF) << 8) | (jpeg[at + 3] & 0xFF);
            if (marker >= 0xC0 && marker <= 0xC3) {
                return new int[] {((jpeg[at + 7] & 0xFF) << 8) | (jpeg[at + 8] & 0xFF), ((jpeg[at + 5] & 0xFF) << 8) | (jpeg[at + 6] & 0xFF)};
            }
            at += 2 + length;
        }
        return new int[] {0, 0};
    }

    private static float max(float[] positions, int axis) {
        float most = -Float.MAX_VALUE;
        for (int i = axis; i < positions.length; i += 3) {
            most = Math.max(most, positions[i]);
        }
        return most;
    }

    private static float round(float value) {
        return Math.round(value * 1000) / 1000f + 0.0f;
    }

    private static String text(String path) throws IOException {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }

    private interface Reading {
        Object run() throws IOException;
    }

    private static void refused(String name, Reading reading, String part) {
        checks++;
        try {
            reading.run();
            failures++;
            System.out.println("FAIL " + name + ": not refused");
        } catch (MeshFileException refused) {
            String message = String.valueOf(refused.getMessage());
            if (!message.contains(part)) {
                failures++;
                System.out.println("FAIL " + name + ": message \"" + message + "\" lacks \"" + part + "\"");
            }
        } catch (IOException | RuntimeException other) {
            failures++;
            System.out.println("FAIL " + name + ": " + other);
        }
    }

    private static void expect(String name, Object wanted, Object got) {
        checks++;
        if (wanted == null ? got != null : !wanted.equals(got)) {
            failures++;
            System.out.println("FAIL " + name + ": wanted " + wanted + ", got " + got);
        }
    }
}
