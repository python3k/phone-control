package local.pcphone;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

public final class SplatPlyCheck {

    private static int checks;
    private static int failures;

    // Brush's export order (crates/brush-serde/src/export.rs): x y z, scale_0..2, opacity, rot_0..3, f_dc_0..2, f_rest_*.
    static final String[] BRUSH_CORE = {"x", "y", "z", "scale_0", "scale_1", "scale_2", "opacity", "rot_0", "rot_1", "rot_2", "rot_3",
        "f_dc_0", "f_dc_1", "f_dc_2"};
    // The original training code's order: x y z, nx ny nz, f_dc_0..2, f_rest_*, opacity, scale_0..2, rot_0..3.
    static final String[] INRIA_HEAD = {"x", "y", "z", "nx", "ny", "nz", "f_dc_0", "f_dc_1", "f_dc_2"};
    static final String[] INRIA_TAIL = {"opacity", "scale_0", "scale_1", "scale_2", "rot_0", "rot_1", "rot_2", "rot_3"};

    public static void main(String[] args) throws IOException {
        conversions();
        brushHeader();
        brushValues();
        inriaLayout();
        bigEndianAndAscii();
        dropped();
        refusals();
        limits();
        comments();
        fitting();
        readSpeed();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    // One splat as named values, written in a file's property order.
    static final class Splat {
        final double[] values = new double[BRUSH_CORE.length];

        Splat(double x, double y, double z, double[] logScale, double logitOpacity, double[] quaternion, double[] dc) {
            values[0] = x;
            values[1] = y;
            values[2] = z;
            System.arraycopy(logScale, 0, values, 3, 3);
            values[6] = logitOpacity;
            System.arraycopy(quaternion, 0, values, 7, 4);
            System.arraycopy(dc, 0, values, 11, 3);
        }

        double get(String name) {
            for (int i = 0; i < BRUSH_CORE.length; i++) {
                if (BRUSH_CORE[i].equals(name)) {
                    return values[i];
                }
            }
            if (name.startsWith("f_rest_")) {
                return 0.25;
            }
            return 0;
        }
    }

    static List<String> brushProperties(int shDegree) {
        List<String> names = new ArrayList<>(Arrays.asList(BRUSH_CORE));
        int rest = ((shDegree + 1) * (shDegree + 1) - 1) * 3;
        for (int i = 0; i < rest; i++) {
            names.add("f_rest_" + i);
        }
        return names;
    }

    static List<String> inriaProperties() {
        List<String> names = new ArrayList<>(Arrays.asList(INRIA_HEAD));
        for (int i = 0; i < 45; i++) {
            names.add("f_rest_" + i);
        }
        names.addAll(Arrays.asList(INRIA_TAIL));
        return names;
    }

    // Brush's header as serde_ply writes it for splat_to_ply(splats, None).
    static String brushHeader(int count, int shDegree, String mode, List<String> names) {
        StringBuilder header = new StringBuilder("ply\nformat binary_little_endian 1.0\ncomment Exported from Brush\n"
            + "comment Vertical axis: y\ncomment SH degree: " + shDegree + "\ncomment SplatRenderMode: " + mode + "\n"
            + "element vertex " + count + "\n");
        for (String name : names) {
            header.append("property float ").append(name).append('\n');
        }
        return header.append("end_header\n").toString();
    }

    static byte[] binary(String header, List<String> names, List<Splat> splats, ByteOrder order) {
        ByteBuffer body = ByteBuffer.allocate(splats.size() * names.size() * 4).order(order);
        for (Splat splat : splats) {
            for (String name : names) {
                body.putFloat((float) splat.get(name));
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] text = header.getBytes(StandardCharsets.US_ASCII);
        out.write(text, 0, text.length);
        out.write(body.array(), 0, body.position());
        return out.toByteArray();
    }

    static Splat sample() {
        double turn = Math.toRadians(90) / 2;
        return new Splat(1, 2, 3, new double[] {Math.log(0.1), Math.log(0.2), Math.log(0.3)}, 0,
            new double[] {Math.cos(turn), 0, 0, Math.sin(turn)}, new double[] {1, 0, -1});
    }

    private static void conversions() {
        near("sigmoid(0) is a half", 0.5, SplatMath.sigmoid(0));
        near("sigmoid of a large logit nears 1", 1, SplatMath.sigmoid(20));
        near("exp of the log scale", 2, SplatMath.scale(Math.log(2)));
        expect("a huge log scale is capped", true, SplatMath.scale(1e9) < 1e5);
        near("colour from f_dc 0 is mid grey", 0.5, SplatMath.colour(0));
        near("colour 0.5 + SH_C0 * f_dc", 0.5 + 0.28209479 * 1.2, SplatMath.colour(1.2));
        near("colour clamped at 1", 1, SplatMath.colour(10));
        near("colour clamped at 0", 0, SplatMath.colour(-10));
        double[] identity = SplatMath.rotation(2, 0, 0, 0);
        expect("an unnormalised identity quaternion is the identity", "[1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0]", Arrays.toString(identity));
        double[] zero = SplatMath.rotation(0, 0, 0, 0);
        near("a zero quaternion is the identity", 1, zero[0] * zero[4] * zero[8]);
        double half = Math.sqrt(0.5);
        double[] quarter = SplatMath.rotation(half, 0, 0, half);
        near("w first: a quarter turn about z takes x to y", 1, quarter[3]);
        float[] cov = new float[6];
        SplatMath.covariance(quarter, 0.1, 0.2, 0.3, cov, 0);
        near("turned covariance xx (the y scale)", 0.04, cov[0]);
        near("turned covariance yy (the x scale)", 0.01, cov[3]);
        near("covariance zz", 0.09, cov[5]);
        near("covariance xy 0", 0, cov[1]);
        int rgba = SplatMath.packRgba(1, 0.5f, 0, 0.25f);
        expect("rgba packed low byte first", 0xFF, rgba & 0xFF);
        expect("rgba alpha in the high byte", 64, rgba >>> 24);
    }

    private static void brushHeader() throws IOException {
        List<String> names = brushProperties(3);
        expect("SH degree 3 writes 45 f_rest", 14 + 45, names.size());
        String header = brushHeader(2, 3, "default", names);
        byte[] file = binary(header, names, Arrays.asList(sample(), sample()), ByteOrder.LITTLE_ENDIAN);
        PlyReader.Header parsed = PlyReader.header(new ByteSource(new ByteArrayInputStream(file), null));
        expect("Brush's file is a splat", true, PlyReader.isSplat(parsed));
        expect("its comments are kept", "[Exported from Brush, Vertical axis: y, SH degree: 3, SplatRenderMode: default]", parsed.comments.toString());
        expect("four spherical-harmonic bands", 4, SplatPlyReader.shBands(parsed.element("vertex")));
        MeshFiles.Result read = MeshFiles.read(new ByteArrayInputStream(file), "brush.ply", file.length, null);
        expect("two splats", 2, read.splats.count);
        expect("no mesh", null, read.mesh);
        expect("sh bands", 4, read.splats.shBands);
        expect("not mip", false, read.splats.mip);
        expect("Brush's \"Vertical axis: y\" is -y", "[0.0, -1.0, 0.0]", Arrays.toString(read.splats.up));
        List<String> dcOnly = brushProperties(0);
        byte[] small = binary(brushHeader(1, 0, "mip", dcOnly), dcOnly, Arrays.asList(sample()), ByteOrder.LITTLE_ENDIAN);
        MeshFiles.Result mip = MeshFiles.read(new ByteArrayInputStream(small), "x.ply", -1, null);
        expect("SH degree 0: one band", 1, mip.splats.shBands);
        expect("SplatRenderMode: mip", true, mip.splats.mip);
        List<String> one = brushProperties(1);
        expect("SH degree 1: nine f_rest, two bands", 2, SplatPlyReader.shBands(header(brushHeader(1, 1, "default", one))));
    }

    private static PlyReader.Element header(String text) throws IOException {
        return PlyReader.header(new ByteSource(new ByteArrayInputStream(text.getBytes(StandardCharsets.US_ASCII)), null)).element("vertex");
    }

    private static void brushValues() throws IOException {
        List<String> names = brushProperties(1);
        byte[] file = binary(brushHeader(1, 1, "default", names), names, Arrays.asList(sample()), ByteOrder.LITTLE_ENDIAN);
        SplatCloud cloud = MeshFiles.read(new ByteArrayInputStream(file), "a.ply", -1, null).splats;
        near("x", 1, cloud.positions[0]);
        near("y", 2, cloud.positions[1]);
        near("z", 3, cloud.positions[2]);
        nearByte("opacity logit 0 is a half", 0.5, cloud.opacity(0));
        nearByte("red from f_dc_0", 0.5 + 0.28209479, (cloud.rgba[0] & 0xFF) / 255.0);
        nearByte("green from f_dc_1 0", 0.5, ((cloud.rgba[0] >> 8) & 0xFF) / 255.0);
        nearByte("blue from f_dc_2", 0.5 - 0.28209479, ((cloud.rgba[0] >> 16) & 0xFF) / 255.0);
        near("covariance xx from scale and rot", 0.04, cloud.covariances[0]);
        near("covariance yy", 0.01, cloud.covariances[3]);
        near("covariance zz", 0.09, cloud.covariances[5]);
    }

    private static void inriaLayout() throws IOException {
        List<String> names = inriaProperties();
        StringBuilder header = new StringBuilder("ply\nformat binary_little_endian 1.0\nelement vertex 1\n");
        for (String name : names) {
            header.append("property float ").append(name).append('\n');
        }
        header.append("end_header\n");
        byte[] file = binary(header.toString(), names, Arrays.asList(sample()), ByteOrder.LITTLE_ENDIAN);
        SplatCloud cloud = MeshFiles.read(new ByteArrayInputStream(file), "point_cloud.ply", -1, null).splats;
        expect("the original layout reads too", 1, cloud.count);
        near("its covariance", 0.04, cloud.covariances[0]);
        nearByte("its opacity", 0.5, cloud.opacity(0));
        expect("its four bands", 4, cloud.shBands);
        expect("no vertical axis comment", null, cloud.up);
    }

    private static void bigEndianAndAscii() throws IOException {
        List<String> names = brushProperties(0);
        String header = brushHeader(1, 0, "default", names).replace("binary_little_endian", "binary_big_endian");
        SplatCloud big = MeshFiles.read(new ByteArrayInputStream(binary(header, names, Arrays.asList(sample()), ByteOrder.BIG_ENDIAN)), "b.ply", -1, null).splats;
        near("big endian x", 1, big.positions[0]);
        near("big endian covariance", 0.04, big.covariances[0]);
        StringBuilder ascii = new StringBuilder("ply\nformat ascii 1.0\nelement vertex 1\n");
        for (String name : names) {
            ascii.append("property float ").append(name).append('\n');
        }
        ascii.append("end_header\n");
        Splat one = sample();
        for (String name : names) {
            ascii.append(one.get(name)).append(' ');
        }
        ascii.append('\n');
        byte[] text = ascii.toString().getBytes(StandardCharsets.US_ASCII);
        SplatCloud read = MeshFiles.read(new ByteArrayInputStream(text), "a.ply", -1, null).splats;
        near("ascii z", 3, read.positions[2]);
        near("ascii covariance zz", 0.09, read.covariances[5]);
        String doubles = brushHeader(1, 0, "default", names).replace("property float ", "property double ");
        ByteBuffer body = ByteBuffer.allocate(names.size() * 8).order(ByteOrder.LITTLE_ENDIAN);
        for (String name : names) {
            body.putDouble(one.get(name));
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(doubles.getBytes(StandardCharsets.US_ASCII), 0, doubles.length());
        out.write(body.array(), 0, body.position());
        near("double properties", 2, MeshFiles.read(new ByteArrayInputStream(out.toByteArray()), "d.ply", -1, null).splats.positions[1]);
    }

    private static void dropped() throws IOException {
        List<String> names = brushProperties(0);
        Splat faint = new Splat(5, 5, 5, new double[] {-3, -3, -3}, -10, new double[] {1, 0, 0, 0}, new double[] {0, 0, 0});
        Splat broken = new Splat(Double.NaN, 0, 0, new double[] {-3, -3, -3}, 2, new double[] {1, 0, 0, 0}, new double[] {0, 0, 0});
        byte[] file = binary(brushHeader(4, 0, "default", names), names, Arrays.asList(sample(), faint, broken, sample()), ByteOrder.LITTLE_ENDIAN);
        MeshFiles.Result read = MeshFiles.read(new ByteArrayInputStream(file), "a.ply", -1, null);
        expect("faint and broken splats dropped", 2, read.splats.count);
        expect("dropped counted", 2, read.splatsDropped);
        near("the kept ones packed to the front", 1, read.splats.positions[3]);
        byte[] allFaint = binary(brushHeader(1, 0, "default", names), names, Arrays.asList(faint), ByteOrder.LITTLE_ENDIAN);
        refused("nothing visible", () -> MeshFiles.read(new ByteArrayInputStream(allFaint), "a.ply", -1, null), "no visible splats");
    }

    private static void refusals() {
        String noRot = "ply\nformat binary_little_endian 1.0\nelement vertex 1\nproperty float x\nproperty float y\nproperty float z\n"
            + "property float f_dc_0\nproperty float f_dc_1\nproperty float f_dc_2\nproperty float opacity\nproperty float scale_0\n"
            + "property float scale_1\nproperty float scale_2\nend_header\n";
        refused("a splat without rotation is refused by name", () -> read(noRot), "has no rot_0");
        String list = "ply\nformat binary_little_endian 1.0\nelement vertex 1\n" + properties(brushProperties(0))
            + "property list uchar float extra\nend_header\n";
        refused("a list property is an unknown layout", () -> read(list), "list property");
        String compressed = "ply\nformat binary_little_endian 1.0\nelement chunk 1\nproperty float min_x\nelement vertex 256\n"
            + "property uint packed_position\nproperty uint packed_rotation\nproperty uint packed_scale\nproperty uint packed_color\nend_header\n";
        refused("a compressed splat says so", () -> read(compressed), PlyReader.COMPRESSED_MESSAGE);
        String cut = brushHeader(3, 0, "default", brushProperties(0));
        refused("a body cut short", () -> read(cut + "\u0001\u0002"), "ends too early");
        String before = "ply\nformat binary_little_endian 1.0\nelement camera 1\nproperty float fov\nelement vertex 1\n"
            + properties(brushProperties(0)) + "end_header\n";
        checks++;
        try {
            List<String> names = brushProperties(0);
            byte[] file = binary(before, names, Arrays.asList(sample()), ByteOrder.LITTLE_ENDIAN);
            byte[] withCamera = new byte[file.length + 4];
            int bodyAt = before.length();
            System.arraycopy(file, 0, withCamera, 0, bodyAt);
            System.arraycopy(file, bodyAt, withCamera, bodyAt + 4, file.length - bodyAt);
            SplatCloud cloud = MeshFiles.read(new ByteArrayInputStream(withCamera), "c.ply", -1, null).splats;
            if (Math.abs(cloud.positions[0] - 1) > 1e-6) {
                failures++;
                System.out.println("FAIL an element before the vertices is read past: x " + cloud.positions[0]);
            }
        } catch (IOException problem) {
            failures++;
            System.out.println("FAIL an element before the vertices: " + problem.getMessage());
        }
    }

    private static String properties(List<String> names) {
        StringBuilder out = new StringBuilder();
        for (String name : names) {
            out.append("property float ").append(name).append('\n');
        }
        return out.toString();
    }

    private static MeshFiles.Result read(String text) throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.ISO_8859_1);
        return MeshFiles.read(new ByteArrayInputStream(bytes), "s.ply", bytes.length, null);
    }

    private static void limits() throws IOException {
        expect("at most a million splats", 1_000_000, MeshFiles.MAX_SPLATS);
        expect("splat files up to 320 MB", 320L << 20, MeshFiles.MAX_SPLAT_BYTES);
        expect("enough for a million splats with all 62 values", true, MeshFiles.MAX_SPLAT_BYTES > 1_000_000L * 62 * 4 + 4096);
        refused("too many splats refused from the header", () -> read(brushHeader(1_000_001, 0, "default", brushProperties(0))), "the limit is 1000000");
        List<String> names = brushProperties(0);
        byte[] file = binary(brushHeader(1, 0, "default", names), names, Arrays.asList(sample()), ByteOrder.LITTLE_ENDIAN);
        expect("a splat file over the mesh limit is still read", 1,
            MeshFiles.read(new ByteArrayInputStream(file), "big.ply", MeshFiles.MAX_BYTES + 1, null).splats.count);
        refused("a splat file over its own limit is refused unread", () -> MeshFiles.read(new ByteArrayInputStream(file), "big.ply",
            MeshFiles.MAX_SPLAT_BYTES + 1, null), "the limit is 320 MB");
        byte[] mesh = Files.readAllBytes(Paths.get("test/resources/mesh/cube-coloured.ply"));
        refused("a mesh PLY over the mesh limit is refused after its header", () -> MeshFiles.read(new ByteArrayInputStream(mesh), "cube.ply",
            MeshFiles.MAX_BYTES + 1, null), "the limit is 64 MB");
        refused("an OBJ over the mesh limit is refused unread", () -> MeshFiles.read(new ByteArrayInputStream(new byte[1]), "a.obj",
            MeshFiles.MAX_BYTES + 1, null), "the limit is 64 MB");
    }

    private static void comments() {
        expect("Vertical axis: y is -y", "[0.0, -1.0, 0.0]", Arrays.toString(SplatMath.upFromComments(Arrays.asList("Vertical axis: y"))));
        expect("Vertical axis: x is +x", "[1.0, 0.0, 0.0]", Arrays.toString(SplatMath.upFromComments(Arrays.asList("vertical axis: X"))));
        expect("Vertical axis: z is -z", "[0.0, 0.0, -1.0]", Arrays.toString(SplatMath.upFromComments(Arrays.asList("Vertical axis: z"))));
        expect("three numbers are the direction", "[0.0, 0.0, 1.0]", Arrays.toString(SplatMath.upFromComments(Arrays.asList("Vertical axis: 0 0 2"))));
        expect("Brush's own vector form", "[0.0, 1.0, 0.0]", Arrays.toString(SplatMath.upFromComments(Arrays.asList("Vertical axis: [0, 1, 0]"))));
        expect("the last one counts", "[1.0, 0.0, 0.0]", Arrays.toString(SplatMath.upFromComments(Arrays.asList("Vertical axis: y", "Vertical axis: x"))));
        expect("no comment, no axis", null, SplatMath.upFromComments(Arrays.asList("Exported from Brush")));
        expect("broken numbers ignored", null, SplatMath.upFromComments(Arrays.asList("Vertical axis: a b c")));
        expect("mip", true, SplatMath.mipFromComments(Arrays.asList("SplatRenderMode: mip")));
        expect("default", false, SplatMath.mipFromComments(Arrays.asList("SplatRenderMode: default")));
        SplatCloud none = new SplatCloud(0, new float[0], new float[0], new int[0], 1, false, null);
        expect("without a comment, figure-file-up y means the training frame's -y", "[0.0, -1.0, 0.0]", Arrays.toString(SplatMath.upOf(none, MeshFit.Up.Y)));
        expect("figure-file-up z means +z", "[0.0, 0.0, 1.0]", Arrays.toString(SplatMath.upOf(none, MeshFit.Up.Z)));
    }

    private static void fitting() throws IOException {
        Random random = new Random(7);
        for (int k = 0; k < 20; k++) {
            float[] up = {(float) random.nextGaussian(), (float) random.nextGaussian(), (float) random.nextGaussian()};
            double length = Math.sqrt(up[0] * up[0] + up[1] * up[1] + up[2] * up[2]);
            double[] r = SplatMath.fitRotation(up);
            double[] turned = apply(r, up[0] / length, up[1] / length, up[2] / length);
            near("up goes to +y (" + k + ")", 1, turned[1]);
            near("a turn, not a mirror (" + k + ")", 1, determinant(r));
        }
        double[] negative = SplatMath.fitRotation(new float[] {0, -1, 0});
        near("-y up turns to +y", 1, apply(negative, 0, -1, 0)[1]);
        near("a turn for -y too", 1, determinant(negative));
        double[] yUp = SplatMath.fitRotation(new float[] {0, 1, 0});
        expect("y up as MeshFit turns a y-up file (x and z negated)", "[-1.0, 2.0, -3.0]", Arrays.toString(round(apply(yUp, 1, 2, 3))));
        double[] zUp = SplatMath.fitRotation(new float[] {0, 0, 1});
        expect("z up as MeshFit turns a z-up file (-x, z, y)", "[-1.0, 3.0, 2.0]", Arrays.toString(round(apply(zUp, 1, 2, 3))));

        float[] positions = {0, 0, 0, 0, -2, 0, 1, -1, 0};
        float[] covariances = new float[18];
        SplatMath.covariance(SplatMath.rotation(1, 0, 0, 0), 0.01, 0.1, 0.01, covariances, 0);
        SplatMath.covariance(SplatMath.rotation(1, 0, 0, 0), 0.01, 0.01, 0.01, covariances, 6);
        SplatMath.covariance(SplatMath.rotation(1, 0, 0, 0), 0.01, 0.01, 0.01, covariances, 12);
        SplatCloud cloud = new SplatCloud(3, positions, covariances, new int[3], 1, false, new float[] {0, -1, 0});
        SplatCloud fitted = SplatMath.fit(cloud, SplatMath.fitRotation(SplatMath.upOf(cloud, MeshFit.Up.Y)));
        near("feet at y 0", 0, fitted.positions[1]);
        near("the splat at y -2 (up is -y) is the top", 1, fitted.positions[4]);
        near("centred in x", 0, (fitted.positions[0] + fitted.positions[6]) / 2);
        near("the splat long along the file's y stays long along the height, scaled by the height squared", 0.01 / 4, fitted.covariances[3]);
        near("its width shrinks with the height", 0.0001 / 4, fitted.covariances[0]);
        near("reach", 0.25, fitted.reach());
        refused("a flat splat has no height", () -> SplatMath.fit(new SplatCloud(2, new float[] {0, 0, 0, 1, 0, 0}, new float[12], new int[2], 1, false, null),
            SplatMath.fitRotation(new float[] {0, 1, 0})), "no height");
    }

    // A Brush-like file of 200k splats with SH degree 3 (about 50 MB) through the whole read: the time, for the report.
    private static void readSpeed() throws IOException {
        int count = 200_000;
        List<String> names = brushProperties(3);
        Random random = new Random(3);
        ByteBuffer body = ByteBuffer.allocate(count * names.size() * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < count; i++) {
            for (String name : names) {
                body.putFloat(name.equals("opacity") ? 2f : (float) random.nextGaussian());
            }
        }
        byte[] header = brushHeader(count, 3, "default", names).getBytes(StandardCharsets.US_ASCII);
        byte[] file = new byte[header.length + body.position()];
        System.arraycopy(header, 0, file, 0, header.length);
        System.arraycopy(body.array(), 0, file, header.length, body.position());
        long started = System.nanoTime();
        SplatCloud cloud = MeshFiles.read(new ByteArrayInputStream(file), "big.ply", file.length, null).splats;
        long readMs = (System.nanoTime() - started) / 1_000_000;
        started = System.nanoTime();
        SplatMath.fit(cloud, SplatMath.fitRotation(new float[] {0, -1, 0}));
        long fitMs = (System.nanoTime() - started) / 1_000_000;
        expect("all 200k read", count, cloud.count);
        System.out.println("info: " + count + " splats, SH degree 3, " + (file.length >> 20) + " MB: read " + readMs + " ms, fit " + fitMs + " ms");
    }

    private static double[] apply(double[] r, double x, double y, double z) {
        return new double[] {r[0] * x + r[1] * y + r[2] * z, r[3] * x + r[4] * y + r[5] * z, r[6] * x + r[7] * y + r[8] * z};
    }

    private static double determinant(double[] m) {
        return m[0] * (m[4] * m[8] - m[5] * m[7]) - m[1] * (m[3] * m[8] - m[5] * m[6]) + m[2] * (m[3] * m[7] - m[4] * m[6]);
    }

    private static double[] round(double[] v) {
        double[] out = new double[v.length];
        for (int i = 0; i < v.length; i++) {
            out[i] = Math.round(v[i] * 1000) / 1000.0 + 0.0;
        }
        return out;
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
        }
    }

    // Within one step of a byte (colour and opacity are kept as bytes).
    private static void nearByte(String name, double wanted, double actual) {
        checks++;
        if (!(Math.abs(wanted - actual) <= 1 / 255.0)) {
            failures++;
            System.out.println("FAIL " + name + ": wanted " + wanted + ", got " + actual);
        }
    }

    private static void near(String name, double wanted, double actual) {
        checks++;
        if (!(Math.abs(wanted - actual) <= 1e-3)) {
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
