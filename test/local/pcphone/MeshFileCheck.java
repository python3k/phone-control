package local.pcphone;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;

public final class MeshFileCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] args) throws IOException {
        objFromResource();
        objForms();
        objColours();
        objBroken();
        plyAsciiFromResource();
        plyBinary();
        plySplat();
        plyBroken();
        limits();
        formatChoice();
        fitYUp();
        fitZUp();
        viewSet();
        rasterElevation();
        builderChoice();
        flowIsWired();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void objFromResource() throws IOException {
        MeshFiles.Result box = MeshFiles.read(Files.newInputStream(Paths.get("test/resources/mesh/box-quads.obj")), "box-quads.obj", -1, null);
        expect("obj: format", MeshFiles.Format.OBJ, box.format);
        expect("obj: eight vertices", 8, box.mesh.vertexCount());
        expect("obj: six quads are twelve triangles", 12, box.mesh.triangleCount());
        expect("obj: no colours", 0, box.mesh.colours.length);
        expect("obj: texture lines noticed", true, box.textureIgnored);
        expect("obj: negative indices resolved", "[0, 4, 7, 0, 7, 3]", Arrays.toString(Arrays.copyOfRange(box.mesh.triangles, 24, 30)));
    }

    private static void objForms() throws IOException {
        Mesh triangle = obj("v 0 0 0\nv 1 0 0\nv 0 1 0\nf 1 2 3\n");
        expect("triangle", "[0, 1, 2]", Arrays.toString(triangle.triangles));
        Mesh quad = obj("v 0 0 0\nv 1 0 0\nv 1 1 0\nv 0 1 0\nf 1 2 3 4\n");
        expect("quad as a fan", "[0, 1, 2, 0, 2, 3]", Arrays.toString(quad.triangles));
        Mesh pentagon = obj("v 0 0 0\nv 1 0 0\nv 2 1 0\nv 1 2 0\nv 0 1 0\nf 1 2 3 4 5\n");
        expect("ngon as a fan", "[0, 1, 2, 0, 2, 3, 0, 3, 4]", Arrays.toString(pentagon.triangles));
        Mesh forms = obj("v 0 0 0\nv 1 0 0\nv 0 1 0\nvt 0 0\nvn 0 0 1\nf 1/1 2/1/1 3//1\n");
        expect("v/vt, v/vt/vn and v//vn", "[0, 1, 2]", Arrays.toString(forms.triangles));
        Mesh negative = obj("v 0 0 0\nv 1 0 0\nv 0 1 0\nf -3 -2 -1\nv 1 1 0\nf -3 -2 -1\n");
        expect("negative indices count back from the latest vertex", "[0, 1, 2, 1, 2, 3]", Arrays.toString(negative.triangles));
        Mesh comments = obj("# a comment\n\nv 0 0 0 # here\r\nv 1 0 0\r\nv 0 1 0\r\ng part\ns off\nl 1 2\nf 1 2 3\n");
        expect("comments, CRLF and other lines", 1, comments.triangleCount());
        Mesh weighted = obj("v 0 0 0 1\nv 1 0 0 1\nv 0 1 0 1\nf 1 2 3\n");
        expect("v with w is not a colour", 0, weighted.colours.length);
        Mesh line = obj("v 0 0 0\nv 1 0 0\nv 0 1 0\nf 1 2\nf 1 2 3\n");
        expect("a face of two corners is skipped", 1, line.triangleCount());
    }

    private static void objColours() throws IOException {
        Mesh coloured = obj("v 0 0 0 1 0 0\nv 1 0 0 0 1 0\nv 0 1 0 0 0 0.5\nf 1 2 3\n");
        near("vertex colour red", 1, coloured.colours[0]);
        near("vertex colour green", 1, coloured.colours[4]);
        near("vertex colour blue half", 0.5, coloured.colours[8]);
        Mesh bytes = obj("v 0 0 0 255 0 0\nv 1 0 0 0 255 0\nv 0 1 0 0 0 51\nf 1 2 3\n");
        near("0 to 255 colours scaled", 0.2, bytes.colours[8]);
        Mesh mixed = obj("v 0 0 0\nv 1 0 0 1 0 0\nv 0 1 0\nf 1 2 3\n");
        expect("mixed: one colour per vertex", 9, mixed.colours.length);
        near("mixed: a missing colour before is grey", MeshAccumulator.GREY, mixed.colours[0]);
        near("mixed: the given one kept", 1, mixed.colours[3]);
        near("mixed: a missing colour after is grey", MeshAccumulator.GREY, mixed.colours[7]);
    }

    private static void objBroken() {
        refused("index 0", () -> obj("v 0 0 0\nv 1 0 0\nv 0 1 0\nf 0 1 2\n"), "OBJ counts from 1");
        refused("bad number", () -> obj("v 0 x 0\n"), "line 1: \"x\" is not a number");
        refused("missing vertex", () -> obj("v 0 0 0\nv 1 0 0\nv 0 1 0\nf 1 2 9\n"), "names vertex 9 of 3");
        refused("negative before the first", () -> obj("v 0 0 0\nf -1 -2 -3\n"), "goes before the first vertex");
        refused("vertex with two numbers", () -> obj("v 0 0\n"), "needs x, y and z");
        refused("no faces", () -> obj("v 0 0 0\nv 1 0 0\n"), "no faces");
        refused("nothing in it", () -> obj("# only a comment\n"), "no vertices");
        refused("empty file", () -> MeshFiles.read(new ByteArrayInputStream(new byte[0]), "x.obj", -1, null), "The file is empty");
        refused("size 0", () -> MeshFiles.read(new ByteArrayInputStream(new byte[0]), "x.obj", 0, null), "The file is empty");
        refused("not a number at all", () -> obj("v 0 0 NaN\nv 1 0 0\nv 0 1 0\nf 1 2 3\n"), "is not a number");
    }

    private static void plyAsciiFromResource() throws IOException {
        MeshFiles.Result cube = MeshFiles.read(Files.newInputStream(Paths.get("test/resources/mesh/cube-coloured.ply")), "cube-coloured.ply", -1, null);
        expect("ply ascii: format", MeshFiles.Format.PLY, cube.format);
        expect("ply ascii: eight vertices", 8, cube.mesh.vertexCount());
        expect("ply ascii: six quads are twelve triangles", 12, cube.mesh.triangleCount());
        expect("ply ascii: colours", 24, cube.mesh.colours.length);
        near("ply ascii: uchar red is 1", 1, cube.mesh.colours[0]);
        near("ply ascii: uchar green 0", 0, cube.mesh.colours[1]);
        near("ply ascii: corner 7 black", 0, cube.mesh.colours[21]);
        expect("ply ascii: first quad as a fan", "[0, 3, 2, 0, 2, 1]", Arrays.toString(Arrays.copyOf(cube.mesh.triangles, 6)));
        Mesh plain = ply(("ply\nformat ascii 1.0\nelement vertex 3\nproperty float x\nproperty float y\nproperty float z\n"
            + "element face 1\nproperty list uchar uint vertex_index\nend_header\n0 0 0\n1 0 0\n0 1 0\n3 0 1 2\n").getBytes(StandardCharsets.US_ASCII));
        expect("ply ascii without colours, vertex_index", 0, plain.colours.length);
        expect("ply ascii without colours: one triangle", 1, plain.triangleCount());
    }

    private static void plyBinary() throws IOException {
        Mesh little = ply(binaryPly(ByteOrder.LITTLE_ENDIAN, "uchar", "uchar"));
        expect("binary little: vertices", 4, little.vertexCount());
        expect("binary little: quad and triangle", 3, little.triangleCount());
        near("binary little: x", 2.5, little.positions[3]);
        near("binary little: uchar colour", 128 / 255.0, little.colours[3]);
        expect("binary little: indices", "[0, 1, 2, 0, 2, 3, 1, 2, 3]", Arrays.toString(little.triangles));
        Mesh big = ply(binaryPly(ByteOrder.BIG_ENDIAN, "uchar", "uchar"));
        near("binary big: x", 2.5, big.positions[3]);
        expect("binary big: indices", "[0, 1, 2, 0, 2, 3, 1, 2, 3]", Arrays.toString(big.triangles));
        Mesh floats = ply(binaryPly(ByteOrder.LITTLE_ENDIAN, "float", "int"));
        near("binary: float colour as it is", 0.5, floats.colours[3]);
        expect("binary: int list counts", 3, floats.triangleCount());
        Mesh none = ply(binaryPly(ByteOrder.LITTLE_ENDIAN, null, "uchar"));
        expect("binary without colours", 0, none.colours.length);
        expect("binary without colours: faces", 3, none.triangleCount());
        near("ushort colour", 1, PlyReader.colour(65535, "ushort"));
        near("float above 1 read as 0 to 255", 1, PlyReader.colour(255, "float"));
    }

    // Four vertices (x, y, z, an extra short, colours of colourType or none) and two faces (a quad, a triangle) with
    // countType list counts, plus a face property before the list and an extra element after.
    private static byte[] binaryPly(ByteOrder order, String colourType, String countType) {
        StringBuilder header = new StringBuilder("ply\nformat ").append(order == ByteOrder.LITTLE_ENDIAN ? "binary_little_endian" : "binary_big_endian")
            .append(" 1.0\ncomment made by the check\nelement vertex 4\nproperty float x\nproperty float y\nproperty float z\nproperty short extra\n");
        if (colourType != null) {
            header.append("property ").append(colourType).append(" red\nproperty ").append(colourType).append(" green\nproperty ").append(colourType).append(" blue\n");
        }
        header.append("element face 2\nproperty uchar flags\nproperty list ").append(countType).append(" int vertex_indices\n")
            .append("element material 1\nproperty list uchar float values\nend_header\n");
        ByteBuffer body = ByteBuffer.allocate(512).order(order);
        float[][] corners = {{0, 0, 0}, {2.5f, 0, 0}, {2.5f, 1, 0}, {0, 1, 0}};
        for (float[] corner : corners) {
            body.putFloat(corner[0]).putFloat(corner[1]).putFloat(corner[2]).putShort((short) -7);
            if ("uchar".equals(colourType)) {
                body.put((byte) 128).put((byte) 0).put((byte) 255);
            } else if ("float".equals(colourType)) {
                body.putFloat(0.5f).putFloat(0).putFloat(1);
            }
        }
        int[][] faces = {{0, 1, 2, 3}, {1, 2, 3}};
        for (int[] face : faces) {
            body.put((byte) 9);
            if ("int".equals(countType)) {
                body.putInt(face.length);
            } else {
                body.put((byte) face.length);
            }
            for (int index : face) {
                body.putInt(index);
            }
        }
        body.put((byte) 2).putFloat(1).putFloat(2);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] text = header.toString().getBytes(StandardCharsets.US_ASCII);
        out.write(text, 0, text.length);
        out.write(body.array(), 0, body.position());
        return out.toByteArray();
    }

    private static void plySplat() throws IOException {
        String splat = "ply\nformat ascii 1.0\nelement vertex 1\nproperty float x\nproperty float y\nproperty float z\n"
            + "property float f_dc_0\nproperty float f_dc_1\nproperty float f_dc_2\nproperty float opacity\nproperty float scale_0\n"
            + "property float scale_1\nproperty float scale_2\nproperty float rot_0\nproperty float rot_1\nproperty float rot_2\n"
            + "property float rot_3\nend_header\n0 0 0 0 0 0 3 -2 -2 -2 1 0 0 0\n";
        MeshFiles.Result read = MeshFiles.read(stream(splat), "test.ply", -1, null);
        expect("a Gaussian splat is read as splats, not refused", 1, read.splats == null ? -1 : read.splats.count);
        expect("a splat has no mesh", null, read.mesh);
        String opacityOnly = "ply\nformat ascii 1.0\nelement vertex 1\nproperty float x\nproperty float y\nproperty float z\n"
            + "property float opacity\nproperty float scale_0\nend_header\n0 0 0 1 1\n";
        refused("opacity and scale without faces is a splat, refused without the full layout", () -> ply(opacityOnly.getBytes(StandardCharsets.US_ASCII)), "has no f_dc_0");
        String meshWithOpacity = "ply\nformat ascii 1.0\nelement vertex 3\nproperty float x\nproperty float y\nproperty float z\n"
            + "property float opacity\nproperty float scale_0\nelement face 1\nproperty list uchar int vertex_indices\nend_header\n"
            + "0 0 0 1 1\n1 0 0 1 1\n0 1 0 1 1\n3 0 1 2\n";
        expect("a mesh with such properties and faces is still a mesh", 1, ply(meshWithOpacity.getBytes(StandardCharsets.US_ASCII)).triangleCount());
        String cloud = "ply\nformat ascii 1.0\nelement vertex 2\nproperty float x\nproperty float y\nproperty float z\nend_header\n0 0 0\n1 1 1\n";
        refused("a point cloud is refused", () -> ply(cloud.getBytes(StandardCharsets.US_ASCII)), "no faces");
    }

    private static void plyBroken() {
        refused("no end_header", () -> ply("ply\nformat ascii 1.0\nelement vertex 1\n".getBytes(StandardCharsets.US_ASCII)), "no end_header");
        refused("unknown format", () -> ply("ply\nformat binary_middle 1.0\nend_header\n".getBytes(StandardCharsets.US_ASCII)), "unknown format");
        refused("unknown type", () -> ply("ply\nformat ascii 1.0\nelement vertex 1\nproperty float128 x\nend_header\n".getBytes(StandardCharsets.US_ASCII)), "unknown type");
        refused("no x y z", () -> ply(("ply\nformat ascii 1.0\nelement vertex 1\nproperty float a\nelement face 1\n"
            + "property list uchar int vertex_indices\nend_header\n0\n3 0 0 0\n").getBytes(StandardCharsets.US_ASCII)), "no x, y and z");
        byte[] whole = binaryPly(ByteOrder.LITTLE_ENDIAN, "uchar", "uchar");
        refused("binary cut short", () -> ply(Arrays.copyOf(whole, whole.length - 20)), "ends too early");
        refused("ascii not a number", () -> ply(("ply\nformat ascii 1.0\nelement vertex 1\nproperty float x\nproperty float y\nproperty float z\n"
            + "element face 1\nproperty list uchar int vertex_indices\nend_header\n0 zero 0\n3 0 0 0\n").getBytes(StandardCharsets.US_ASCII)), "is not a number");
        refused("a face naming a missing vertex", () -> ply(("ply\nformat ascii 1.0\nelement vertex 3\nproperty float x\nproperty float y\nproperty float z\n"
            + "element face 1\nproperty list uchar int vertex_indices\nend_header\n0 0 0\n1 0 0\n0 1 0\n3 0 1 5\n").getBytes(StandardCharsets.US_ASCII)), "names vertex 6 of 3");
        refused(".ply without the ply header", () -> MeshFiles.read(stream("solid x\n"), "x.ply", -1, null), "does not start with \"ply\"");
    }

    private static void limits() {
        expect("64 MB", 64L << 20, MeshFiles.MAX_BYTES);
        expect("1.5 million triangles", 1_500_000, MeshFiles.MAX_TRIANGLES);
        refused("a file over the size limit is refused unread", () -> MeshFiles.read(stream(""), "big.obj", MeshFiles.MAX_BYTES + 1, null), "the limit is 64 MB");
        refused("a stream over the size limit is refused while read", () -> MeshFiles.read(endlessComments(), "big.obj", -1, null), "the limit is 64 MB");
        refused("too many faces in a PLY header", () -> ply(("ply\nformat binary_little_endian 1.0\nelement vertex 3\nproperty float x\nproperty float y\n"
            + "property float z\nelement face 2000000\nproperty list uchar int vertex_indices\nend_header\n").getBytes(StandardCharsets.US_ASCII)), "the limit is 1500000 triangles");
        MeshAccumulator small = new MeshAccumulator(10, 2);
        refused("too many triangles while read", () -> {
            for (int i = 0; i < 4; i++) {
                small.vertex(i, i, 0);
            }
            small.polygon(new int[] {0, 1, 2, 3}, 4);
            small.polygon(new int[] {0, 1, 2}, 3);
            return small.finish();
        }, "more than 2 triangles");
        MeshAccumulator few = new MeshAccumulator(2, 10);
        refused("too many vertices", () -> {
            for (int i = 0; i < 3; i++) {
                few.vertex(i, 0, 0);
            }
            return few.finish();
        }, "more than 2 vertices");
        long[] seen = {0};
        refused("the listener can stop the read (cancel)", () -> MeshFiles.read(endlessComments(), "x.obj", -1, bytes -> {
            seen[0] = bytes;
            throw new IOException("cancelled");
        }), "cancelled");
        expect("the listener heard about a megabyte", true, seen[0] >= ByteSource.CALLBACK_BYTES);
    }

    private static void formatChoice() throws IOException {
        expect("obj by name", MeshFiles.Format.OBJ, MeshFiles.formatOf("Scan.OBJ"));
        expect("ply by name", MeshFiles.Format.PLY, MeshFiles.formatOf("a.ply"));
        expect("glb by name", MeshFiles.Format.GLB, MeshFiles.formatOf("a.GLB"));
        expect("neither", null, MeshFiles.formatOf("a.fbx"));
        expect("no name", null, MeshFiles.formatOf(null));
        refused("other files are refused", () -> MeshFiles.read(stream("Kaydara FBX"), "model.fbx", -1, null), "Not an OBJ, PLY or GLB file");
        refused("a cut-off glb is refused", () -> MeshFiles.read(stream("glTF"), "model.glb", -1, null), "ends too early");
        MeshFiles.Result sniffed = MeshFiles.read(Files.newInputStream(Paths.get("test/resources/mesh/cube-coloured.ply")), "download.bin", -1, null);
        expect("a ply header wins over the name", MeshFiles.Format.PLY, sniffed.format);
    }

    private static void fitYUp() throws IOException {
        Mesh box = obj(read("test/resources/mesh/box-quads.obj"));
        Mesh shifted = moved(box, 10, 5, -3);
        Mesh fitted = MeshFit.fit(shifted, MeshFit.Up.Y);
        float[] b = bounds(fitted);
        near("y-up: feet at 0", 0, b[2]);
        near("y-up: height 1", 1, b[3]);
        near("y-up: centred in x", 0, (b[0] + b[1]) / 2);
        near("y-up: centred in z", 0, (b[4] + b[5]) / 2);
        near("y-up: scaled with the height (width 0.5)", 0.5, b[1] - b[0]);
        near("y-up: the front (+z) faces the camera (-z)", -0.25, fitted.positions[4 * 3 + 2]);
        expect("colours and triangles kept", true, fitted.triangles == shifted.triangles && fitted.colours == shifted.colours);
        refused("a flat model has no height", () -> MeshFit.fit(obj("v 0 0 0\nv 1 0 0\nv 0 0 1\nf 1 2 3\n"), MeshFit.Up.Y), "figure-file-up z");
    }

    private static void fitZUp() throws IOException {
        Mesh tall = obj("v 0 0 0\nv 1 0 0\nv 1 2 0\nv 0 2 4\nf 1 2 3\nf 1 3 4\n");
        Mesh fitted = MeshFit.fit(tall, MeshFit.Up.Z);
        float[] b = bounds(fitted);
        near("z-up: z becomes the height", 1, b[3]);
        near("z-up: feet at 0", 0, b[2]);
        near("z-up: depth was y (0.5 after scaling)", 0.5, b[5] - b[4]);
        near("z-up: the top vertex is at height 1", 1, fitted.positions[3 * 3 + 1]);
        near("z-up: the front (-y) faces the camera (-z)", -0.25, fitted.positions[2]);
        expect("up axis codes", MeshFit.Up.Z, MeshFit.Up.of(" Z "));
        expect("anything else refused", null, MeshFit.Up.of("x"));
    }

    private static void viewSet() {
        double[][] angles = MeshFileBuilder.viewAngles();
        expect("24 around times 4 heights", 96, angles.length);
        expect("the first view is the level front", "[0.0, 0.0]", Arrays.toString(angles[0]));
        expect("every 15 degrees", "[15.0, 0.0]", Arrays.toString(angles[1]));
        ArrayList<Double> heights = new ArrayList<>();
        for (double[] angle : angles) {
            if (!heights.contains(angle[1])) {
                heights.add(angle[1]);
            }
        }
        expect("heights", "[0.0, -15.0, 30.0, 60.0]", heights.toString());
        int[] square = MeshFileBuilder.viewSize(height -> height, angles.length);
        expect("a square figure fits the memory budget", true, MeshFileBuilder.viewBytes(square[1], square[0], 96) <= MeshFileBuilder.VIEWS_BUDGET_BYTES);
        expect("and is as tall as the budget allows", true, MeshFileBuilder.viewBytes(square[1] + 8, square[0] + 8, 96) > MeshFileBuilder.VIEWS_BUDGET_BYTES);
        int[] slim = MeshFileBuilder.viewSize(height -> height / 3, angles.length);
        expect("a slim figure gets the full 512 px", 512, slim[0]);
        int[] wide = MeshFileBuilder.viewSize(height -> height * 8, angles.length);
        expect("a wide figure stays within 1024 px", true, wide[1] <= MeshFileBuilder.MAX_WIDTH_PX);
        expect("never under the minimum", true, MeshFileBuilder.viewSize(height -> height * 100, angles.length)[0] >= MeshFileBuilder.MIN_HEIGHT_PX);
    }

    private static void rasterElevation() throws IOException {
        Mesh cube = MeshFit.fit(ply(read("test/resources/mesh/cube-coloured.ply")), MeshFit.Up.Y);
        MeshRaster raster = new MeshRaster(cube);
        int width = raster.widthFor(64, MeshFileBuilder.ELEVATIONS);
        expect("level draw unchanged", Arrays.toString(raster.draw(30, 64).argb), Arrays.toString(raster.draw(30, 0, 64, raster.widthFor(64)).argb));
        expect("the shared width holds the level view", true, width >= raster.widthFor(64));
        for (double elevation : MeshFileBuilder.ELEVATIONS) {
            MeshRaster.Picture picture = raster.draw(45, elevation, 64, width);
            expect("elevation " + elevation + ": shared size", width + "x64", picture.width + "x" + picture.height);
            expect("elevation " + elevation + ": reaches the top", true, covered(picture, 0, 2));
            expect("elevation " + elevation + ": reaches the bottom", true, covered(picture, 61, 63));
            expect("elevation " + elevation + ": centred", true, centredRow(picture, 32));
        }
        Mesh layers = obj("v -1 1 -1 1 0 0\nv 1 1 -1 1 0 0\nv 1 1 1 1 0 0\nv -1 1 1 1 0 0\n"
            + "v -1 0 -1 0 0 1\nv 1 0 -1 0 0 1\nv 1 0 1 0 0 1\nv -1 0 1 0 0 1\nf 1 2 3 4\nf 5 6 7 8\n");
        MeshRaster stacked = new MeshRaster(MeshFit.fit(layers, MeshFit.Up.Y));
        MeshRaster.Picture above = stacked.draw(0, 89, 64, stacked.widthFor(64, new double[] {89}));
        MeshRaster.Picture below = stacked.draw(0, -89, 64, stacked.widthFor(64, new double[] {-89}));
        int top = above.argb[32 * above.width + above.width / 2];
        int bottom = below.argb[32 * below.width + below.width / 2];
        expect("from above the upper (red) layer hides the lower", true, red(top) > blue(top));
        expect("from below the lower (blue) layer hides the upper", true, blue(bottom) > red(bottom));
    }

    private static void builderChoice() {
        FigureInput file = FigureInput.file("a.ply", 10, () -> stream(""));
        FigureInput pictures = FigureInput.pictures(new ArrayList<>());
        expect("a file goes to the mesh file builder", true, FigureBuilders.create(FigureBuilders.Kind.VIEWS, null, file, MeshFit.Up.Y) instanceof MeshFileBuilder);
        expect("also with triposr chosen", true, FigureBuilders.create(FigureBuilders.Kind.TRIPOSR, null, file, MeshFit.Up.Y) instanceof MeshFileBuilder);
        expect("pictures go to the view set", true, FigureBuilders.create(FigureBuilders.Kind.VIEWS, null, pictures, MeshFit.Up.Y) instanceof ViewSetBuilder);
        expect("or to TripoSR", true, FigureBuilders.create(FigureBuilders.Kind.TRIPOSR, null, pictures, MeshFit.Up.Y) instanceof TriposrBuilder);
        expect("source kinds", "file pictures", file.kind() + " " + pictures.kind());
    }

    private static void flowIsWired() {
        String page = read("src/local/pcphone/ConversationActivity.java");
        String pane = body(page, "private View cameraPane()");
        expect("3D+ long press picks a file", true, pane.contains("npc3dButton.setOnLongClickListener(view -> {\n            pickNpcMeshFile();\n            return true;"));
        expect("3D+ tap still picks pictures", true, pane.contains("npc3dButton.setOnClickListener(view -> pickNpcViews())"));
        String pick = body(page, "private void pickNpcMeshFile()");
        expect("the document picker for any type with mesh types offered", true, pick.contains("Intent.ACTION_OPEN_DOCUMENT") && pick.contains("setType(\"*/*\")")
            && pick.contains("Intent.EXTRA_MIME_TYPES, MESH_FILE_TYPES") && pick.contains("CameraService.modeOn()"));
        expect("mesh types", true, page.contains("\"model/obj\"") && page.contains("\"application/x-ply\"") && page.contains("\"application/octet-stream\""));
        String result = body(page, "protected void onActivityResult(");
        expect("the picked file starts the build", true, result.contains("requestCode == PICK_NPC_FILE") && result.contains("openMeshFile(data.getData())"));
        expect("name and size read off the main thread", true, body(page, "private void openMeshFile(").contains("new Thread(")
            && body(page, "private void openMeshFile(").contains("NpcStage.shared.uploadFile(file, name, bytes)"));
        String stage = read("src/local/pcphone/NpcStage.java");
        expect("the file is built like the pictures", true, body(stage, "void uploadFile(").contains("build(FigureInput.file(name, bytes,"));
        String build = body(stage, "private void build(FigureInput input, String what, FigureBuilders.Kind kind)");
        expect("status: source and triangles", true, build.contains("buildSourceNow = input.kind();") && build.contains("((MeshFileBuilder) builder).triangles()"));
        String voice = read("src/local/pcphone/VoiceService.java");
        expect("config line", true, voice.contains("trimmed.startsWith(\"config figure-file-up \")") && body(voice, "private void setFigureFileUp(").contains("MeshFit.store(this, up)"));
        expect("status fields", true, voice.contains("builder.put(\"figure_file_up\", MeshFit.stored(this).code())")
            && voice.contains("builder.put(\"npc_3d_source\", NpcStage.shared.buildSource())")
            && voice.contains("builder.put(\"npc_3d_triangles\", NpcStage.shared.buildTriangles())")
            && voice.contains("builder.put(\"npc_3d_views\", NpcStage.shared.buildViews())"));
        String npc = read("src/local/pcphone/NpcCommand.java");
        expect("npc status fields", true, npc.contains(".put(\"npc_3d_source\", stage.buildSource())") && npc.contains(".put(\"npc_3d_triangles\", stage.buildTriangles())"));
        String builder = read("src/local/pcphone/MeshFileBuilder.java");
        expect("views drawn with MeshRaster at azimuth and elevation", true, builder.contains("MeshFigures.around(id, fitted, null, plan, progress, READ_PERCENT)")
            && read("src/local/pcphone/MeshFigures.java").contains("raster.draw(angles[i][0], angles[i][1], height, width)"));
        expect("cancellable", true, builder.contains("if (progress.cancelled()) {\n                    throw new IOException(\"cancelled\");"));
        expect("texture ignored is logged", true, builder.contains("texture ignored"));
        expect("default up axis y", true, body(read("src/local/pcphone/MeshFit.java"), "static Up stored(").contains("getString(UP_KEY, Up.Y.code())"));
        String help = read("client/pcphone.js");
        expect("client help names the setting", true, help.contains("figure-file-up y|z"));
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
        } catch (IOException refused) {
            String message = String.valueOf(refused.getMessage());
            if (!message.contains(part)) {
                failures++;
                System.out.println("FAIL " + name + ": message \"" + message + "\" lacks \"" + part + "\"");
            }
        } catch (RuntimeException crash) {
            failures++;
            System.out.println("FAIL " + name + ": crashed with " + crash);
        }
    }

    private static Mesh obj(String text) throws IOException {
        return MeshFiles.read(stream(text), "test.obj", -1, null).mesh;
    }

    private static Mesh ply(byte[] bytes) throws IOException {
        return MeshFiles.read(new ByteArrayInputStream(bytes), "test.ply", bytes.length, null).mesh;
    }

    private static Mesh ply(String text) throws IOException {
        return ply(text.getBytes(StandardCharsets.US_ASCII));
    }

    private static InputStream stream(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.US_ASCII));
    }

    // Comment lines without end, so only the size limit stops the read.
    private static InputStream endlessComments() {
        byte[] line = new byte[1024];
        Arrays.fill(line, (byte) 'x');
        line[0] = '#';
        line[line.length - 1] = '\n';
        return new InputStream() {
            private int at;

            @Override
            public int read() {
                int b = line[at] & 0xff;
                at = (at + 1) % line.length;
                return b;
            }

            @Override
            public int read(byte[] into, int offset, int length) {
                for (int i = 0; i < length; i++) {
                    into[offset + i] = line[at];
                    at = (at + 1) % line.length;
                }
                return length;
            }
        };
    }

    private static Mesh moved(Mesh mesh, float dx, float dy, float dz) {
        float[] p = mesh.positions.clone();
        for (int i = 0; i < p.length; i += 3) {
            p[i] += dx;
            p[i + 1] += dy;
            p[i + 2] += dz;
        }
        return new Mesh(p, mesh.colours, mesh.triangles);
    }

    // minX, maxX, minY, maxY, minZ, maxZ
    private static float[] bounds(Mesh mesh) {
        float[] b = {Float.MAX_VALUE, -Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE};
        float[] p = mesh.positions;
        for (int i = 0; i < p.length; i += 3) {
            for (int axis = 0; axis < 3; axis++) {
                b[axis * 2] = Math.min(b[axis * 2], p[i + axis]);
                b[axis * 2 + 1] = Math.max(b[axis * 2 + 1], p[i + axis]);
            }
        }
        return b;
    }

    // True when the drawn part of the row has as much room on its left as on its right (within a pixel).
    private static boolean centredRow(MeshRaster.Picture picture, int row) {
        int left = -1;
        int right = -1;
        for (int x = 0; x < picture.width; x++) {
            if ((picture.argb[row * picture.width + x] >>> 24) > 0) {
                left = left < 0 ? x : left;
                right = x;
            }
        }
        return left >= 0 && Math.abs(left - (picture.width - 1 - right)) <= 1;
    }

    // True when any pixel from row first to row last (inclusive) is drawn.
    private static boolean covered(MeshRaster.Picture picture, int first, int last) {
        for (int row = first; row <= last; row++) {
            for (int x = 0; x < picture.width; x++) {
                if ((picture.argb[row * picture.width + x] >>> 24) > 0) {
                    return true;
                }
            }
        }
        return false;
    }

    private static int red(int argb) {
        return (argb >> 16) & 0xff;
    }

    private static int blue(int argb) {
        return argb & 0xff;
    }

    private static String body(String source, String signature) {
        int start = source.indexOf(signature);
        if (start < 0) {
            return "";
        }
        int depth = 0;
        for (int i = source.indexOf('{', start); i >= 0 && i < source.length(); i++) {
            char c = source.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}' && --depth == 0) {
                return source.substring(start, i + 1);
            }
        }
        return source.substring(start);
    }

    private static String read(String path) {
        try {
            return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void near(String name, double wanted, double actual) {
        checks++;
        if (Math.abs(wanted - actual) > 1e-3) {
            failures++;
            System.out.println("FAIL " + name + ": wanted " + wanted + ", got " + actual);
        }
    }

    private static void expect(String name, Object wanted, Object actual) {
        checks++;
        if (wanted == null ? actual != null : !wanted.equals(actual)) {
            failures++;
            System.out.println("FAIL " + name + ": wanted " + wanted + ", got " + actual);
        }
    }
}
