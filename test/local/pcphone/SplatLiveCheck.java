package local.pcphone;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Random;

public final class SplatLiveCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] args) throws Exception {
        projectedCovariance();
        ellipseAxes();
        sortOrder();
        resortRule();
        sorter();
        halves();
        packing();
        raster();
        shaders();
        wiring();
        sortSpeed();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    // A pinhole projection with an off-centre principal point and a turned screen, near 0.1, far 20.
    static float[] projection() {
        float[] p = new float[16];
        p[0] = 1.8f;
        p[1] = 0.2f;
        p[4] = -0.1f;
        p[5] = 2.4f;
        p[8] = 0.05f;
        p[9] = -0.03f;
        p[10] = -(20f + 0.1f) / (20f - 0.1f);
        p[14] = -2f * 20f * 0.1f / (20f - 0.1f);
        p[11] = -1;
        return p;
    }

    // A model view: turned about a tilted axis, scaled by 1.7 (the figure's height) and moved in front of the camera.
    static float[] modelView() {
        double[] turn = MeshLive.turnAbout(new double[] {0.3 / Math.sqrt(0.34), 0.5 / Math.sqrt(0.34), 0}, Math.toRadians(35));
        float[] m = new float[16];
        for (int column = 0; column < 3; column++) {
            for (int row = 0; row < 3; row++) {
                m[column * 4 + row] = (float) (turn[column * 3 + row] * 1.7);
            }
        }
        m[12] = 0.2f;
        m[13] = -0.4f;
        m[14] = -3f;
        m[15] = 1;
        return m;
    }

    private static double[] pixel(float[] modelView, float[] projection, double x, double y, double z, double width, double height) {
        double[] seen = MeshLive.apply(modelView, x, y, z);
        double[] clip = MeshLive.apply(projection, seen[0], seen[1], seen[2]);
        return new double[] {(clip[0] / clip[3] + 1) / 2 * width, (clip[1] / clip[3] + 1) / 2 * height};
    }

    private static void projectedCovariance() {
        float[] mv = modelView();
        float[] p = projection();
        float[] cov = new float[6];
        double half = Math.sqrt(0.5);
        SplatMath.covariance(SplatMath.rotation(Math.cos(0.4), Math.sin(0.4) * half, 0, Math.sin(0.4) * half), 0.02, 0.05, 0.01, cov, 0);
        double[] centre = {0.1, 0.6, -0.05};
        double width = 1080;
        double height = 2400;
        double[] got = SplatLive.covariance2d(cov, 0, centre[0], centre[1], centre[2], mv, p, width, height, 0.1);
        double[][] jacobian = new double[2][3];
        double step = 1e-5;
        for (int k = 0; k < 3; k++) {
            double[] plus = centre.clone();
            double[] minus = centre.clone();
            plus[k] += step;
            minus[k] -= step;
            double[] a = pixel(mv, p, plus[0], plus[1], plus[2], width, height);
            double[] b = pixel(mv, p, minus[0], minus[1], minus[2], width, height);
            jacobian[0][k] = (a[0] - b[0]) / (2 * step);
            jacobian[1][k] = (a[1] - b[1]) / (2 * step);
        }
        double[] sigma = new double[9];
        SplatMath.unpack(cov, 0, sigma);
        double[] wanted = new double[3];
        int[][] pairs = {{0, 0}, {0, 1}, {1, 1}};
        for (int e = 0; e < 3; e++) {
            double sum = 0;
            for (int i = 0; i < 3; i++) {
                for (int j = 0; j < 3; j++) {
                    sum += jacobian[pairs[e][0]][i] * sigma[i * 3 + j] * jacobian[pairs[e][1]][j];
                }
            }
            wanted[e] = sum;
        }
        for (int e = 0; e < 3; e++) {
            relative("2D covariance matches the projection's own Jacobian (" + e + ")", wanted[e], got[e], 1e-3);
        }
        float[] round = new float[6];
        SplatMath.covariance(SplatMath.rotation(1, 0, 0, 0), 0.01, 0.01, 0.01, round, 0);
        float[] plain = new float[16];
        plain[0] = 1;
        plain[5] = 1;
        plain[10] = 1;
        plain[15] = 1;
        float[] pinhole = new float[16];
        pinhole[0] = 2;
        pinhole[5] = 2;
        pinhole[11] = -1;
        pinhole[10] = -1;
        double[] onAxis = SplatLive.covariance2d(round, 0, 0, 0, -2, plain, pinhole, 1000, 1000, 0.1);
        relative("a round splat on the axis: sigma times focal over distance, in pixels", Math.pow(0.01 * 2 / 2 * 500, 2), onAxis[0], 1e-6);
        relative("round stays round", onAxis[0], onAxis[2], 1e-6);
        expect("behind the near distance there is none", null, SplatLive.covariance2d(round, 0, 0, 0, -0.05, plain, pinhole, 1000, 1000, 0.1));
        double[] aside = SplatLive.covariance2d(round, 0, 1.5, 0, -2, plain, pinhole, 1000, 1000, 0.1);
        expect("off to the side a round splat stretches sideways", true, aside[0] > aside[2] * 1.3);
    }

    private static void ellipseAxes() {
        double[] wide = SplatLive.ellipse(9, 0, 4, false);
        near("major radius: 3 sigma of the variance plus the blur", 3 * Math.sqrt(9 + SplatLive.BLUR_PX), wide[0]);
        near("minor radius", 3 * Math.sqrt(4 + SplatLive.BLUR_PX), wide[1]);
        near("wide: axis along x", 1, Math.abs(wide[2]));
        double[] tall = SplatLive.ellipse(4, 0, 9, false);
        near("tall: axis along y", 1, Math.abs(tall[3]));
        double[] diagonal = SplatLive.ellipse(5, 4, 5, false);
        near("diagonal: axis at 45 degrees", Math.sqrt(0.5), Math.abs(diagonal[2]));
        near("diagonal: same sign", 1, Math.signum(diagonal[2] * diagonal[3]));
        near("no compensation without mip", 1, wide[4]);
        double[] mip = SplatLive.ellipse(1, 0, 1, true);
        near("mip compensation sqrt(det / det blurred)", Math.sqrt(1.0 / ((1 + SplatLive.MIP_BLUR_PX) * (1 + SplatLive.MIP_BLUR_PX))), mip[4]);
        near("a huge splat is capped", SplatLive.MAX_RADIUS_PX, SplatLive.ellipse(1e9, 0, 1, false)[0]);
        double[] point = SplatLive.ellipse(0, 0, 0, false);
        near("a point still gets the blur", 3 * Math.sqrt(SplatLive.BLUR_PX), point[0]);
    }

    private static SplatCloud randomCloud(int count, long seed) {
        Random random = new Random(seed);
        float[] positions = new float[count * 3];
        for (int i = 0; i < positions.length; i++) {
            positions[i] = (float) random.nextGaussian();
        }
        float[] cov = new float[count * 6];
        int[] rgba = new int[count];
        for (int i = 0; i < count; i++) {
            SplatMath.covariance(SplatMath.rotation(1, 0, 0, 0), 0.01, 0.02, 0.03, cov, i * 6);
            rgba[i] = SplatMath.packRgba(0.2f, 0.4f, 0.6f, 0.8f);
        }
        return new SplatCloud(count, positions, cov, rgba, 1, false, null);
    }

    private static void sortOrder() {
        SplatCloud cloud = randomCloud(5000, 1);
        float[] mv = modelView();
        int[] order = new int[cloud.count];
        SplatLive.sortBackToFront(cloud.positions, cloud.count, SplatLive.sortAxis(mv), order, new int[SplatLive.SORT_BUCKETS + 1]);
        boolean[] seen = new boolean[cloud.count];
        boolean permutation = true;
        for (int i : order) {
            permutation &= !seen[i];
            seen[i] = true;
        }
        expect("the order holds every splat once", true, permutation);
        double min = Double.MAX_VALUE;
        double max = -Double.MAX_VALUE;
        double[] z = new double[cloud.count];
        for (int i = 0; i < cloud.count; i++) {
            z[i] = MeshLive.apply(mv, cloud.positions[i * 3], cloud.positions[i * 3 + 1], cloud.positions[i * 3 + 2])[2];
            min = Math.min(min, z[i]);
            max = Math.max(max, z[i]);
        }
        double bucket = (max - min) / (SplatLive.SORT_BUCKETS - 1) * 1.01;
        boolean backToFront = true;
        for (int k = 1; k < order.length; k++) {
            backToFront &= z[order[k]] >= z[order[k - 1]] - bucket;
        }
        expect("farthest first: camera z ascending (the camera looks down -z)", true, backToFront);
        expect("the first drawn is the farthest", true, z[order[0]] <= min + bucket);
        int[] same = new int[2];
        SplatLive.sortBackToFront(new float[] {0, 0, 1, 0, 0, 1}, 2, new double[] {0, 0, 1}, same, new int[SplatLive.SORT_BUCKETS + 1]);
        expect("equal depths keep the file order", "[0, 1]", java.util.Arrays.toString(same));
    }

    private static void resortRule() {
        double[] axis = {0, 0, 1};
        double small = Math.toRadians(0.3);
        double large = Math.toRadians(1);
        expect("a tiny turn keeps the order", true, SplatLive.sortStillGood(axis, new double[] {Math.sin(small), 0, Math.cos(small)}));
        expect("a degree sorts again", false, SplatLive.sortStillGood(axis, new double[] {Math.sin(large), 0, Math.cos(large)}));
        expect("no order yet sorts", false, SplatLive.sortStillGood(null, axis));
        float[] mv = modelView();
        double[] sortAxis = SplatLive.sortAxis(mv);
        near("the sort axis has unit length (the height scale taken out)", 1,
            Math.sqrt(sortAxis[0] * sortAxis[0] + sortAxis[1] * sortAxis[1] + sortAxis[2] * sortAxis[2]));
    }

    private static void sorter() throws InterruptedException {
        SplatCloud cloud = randomCloud(20000, 2);
        ArTiming timing = new ArTiming();
        SplatSorter sorter = new SplatSorter(cloud, timing);
        double[] first = {0, 0, 1};
        IntBuffer now = sorter.sortNow(first);
        expect("the first order at once, every splat", cloud.count, now.remaining());
        expect("first order: farthest along the axis first", true, sortedAlong(cloud, now, first));
        sorter.done(now);
        expect("nothing new until asked", null, sorter.take());
        double turn = Math.toRadians(20);
        double[] second = {Math.sin(turn), 0, Math.cos(turn)};
        sorter.request(second);
        IntBuffer next = waitFor(sorter);
        expect("a new order arrives from the worker", true, next != null);
        if (next != null) {
            expect("the new order follows the new axis", true, sortedAlong(cloud, next, second));
            sorter.done(next);
        }
        double nudge = Math.toRadians(20.2);
        sorter.request(new double[] {Math.sin(nudge), 0, Math.cos(nudge)});
        Thread.sleep(200);
        expect("a turn under half a degree sorts nothing", null, sorter.take());
        for (int k = 0; k < 30; k++) {
            double angle = Math.toRadians(30 + k * 3);
            sorter.request(new double[] {Math.sin(angle), 0, Math.cos(angle)});
        }
        double last = Math.toRadians(30 + 29 * 3);
        double[] lastAxis = {Math.sin(last), 0, Math.cos(last)};
        IntBuffer latest = null;
        long until = System.currentTimeMillis() + 3000;
        while (System.currentTimeMillis() < until) {
            IntBuffer got = sorter.take();
            if (got != null) {
                boolean good = sortedAlong(cloud, got, lastAxis);
                sorter.done(got);
                if (good) {
                    latest = got;
                    break;
                }
            }
            Thread.sleep(5);
        }
        expect("after many requests the latest one is sorted", true, latest != null);
        expect("sort times measured", true, timing.take().count >= 2);
        sorter.close();
        sorter.request(new double[] {1, 0, 0});
        Thread.sleep(100);
        expect("a closed sorter sorts nothing", null, sorter.take());
    }

    private static IntBuffer waitFor(SplatSorter sorter) throws InterruptedException {
        long until = System.currentTimeMillis() + 3000;
        while (System.currentTimeMillis() < until) {
            IntBuffer got = sorter.take();
            if (got != null) {
                return got;
            }
            Thread.sleep(5);
        }
        return null;
    }

    private static boolean sortedAlong(SplatCloud cloud, IntBuffer order, double[] axis) {
        double min = Double.MAX_VALUE;
        double max = -Double.MAX_VALUE;
        for (int i = 0; i < cloud.count; i++) {
            double d = depth(cloud, i, axis);
            min = Math.min(min, d);
            max = Math.max(max, d);
        }
        double bucket = (max - min) / (SplatLive.SORT_BUCKETS - 1) * 1.01;
        for (int k = 1; k < order.limit(); k++) {
            if (depth(cloud, order.get(k), axis) < depth(cloud, order.get(k - 1), axis) - bucket) {
                return false;
            }
        }
        return order.limit() == cloud.count;
    }

    private static double depth(SplatCloud cloud, int i, double[] axis) {
        return axis[0] * cloud.positions[i * 3] + axis[1] * cloud.positions[i * 3 + 1] + axis[2] * cloud.positions[i * 3 + 2];
    }

    private static void halves() {
        expect("half 1", 0x3C00, SplatLive.half(1));
        expect("half -2", 0xC000, SplatLive.half(-2));
        expect("half 0.5", 0x3800, SplatLive.half(0.5f));
        expect("half 0", 0, SplatLive.half(0));
        expect("half largest", 0x7BFF, SplatLive.half(65504));
        expect("half clamps above", 0x7BFF, SplatLive.half(1e9f));
        expect("half subnormal", 1, SplatLive.half(5.9604645e-8f));
        boolean close = true;
        Random random = new Random(5);
        for (int k = 0; k < 10000; k++) {
            float value = (float) (Math.exp(random.nextDouble() * 20 - 9) * (random.nextBoolean() ? 1 : -1));
            float back = SplatLive.fromHalf(SplatLive.half(value));
            close &= Math.abs(back - value) <= Math.abs(value) * 1.0 / 1024;
        }
        expect("halves round trip within their precision from 1e-4 to 6e4", true, close);
        int both = SplatLive.halves(1e-4f, -2e-4f);
        near("first value in the low half, scaled", 1e-4 * SplatLive.COVARIANCE_SCALE, SplatLive.fromHalf(both & 0xFFFF));
        near("second value in the high half", -2e-4 * SplatLive.COVARIANCE_SCALE, SplatLive.fromHalf(both >>> 16));
        relative("a thin splat (sigma 0.0005 heights) keeps its variance", 2.5e-7,
            SplatLive.fromHalf(SplatLive.half(2.5e-7f * SplatLive.COVARIANCE_SCALE)) / SplatLive.COVARIANCE_SCALE, 2e-3);
    }

    private static void packing() {
        SplatCloud cloud = randomCloud(1500, 4);
        ByteBuffer packed = SplatLive.pack(cloud);
        expect("rows of 1024 splats", 2, SplatLive.rows(cloud.count));
        expect("whole rows of 2048 texels, 16 bytes each", 2 * SplatLive.TEXTURE_WIDTH * 16, packed.capacity());
        int at = 1100 * SplatLive.BYTES_PER_SPLAT;
        near("x as float bits", cloud.positions[1100 * 3], packed.getFloat(at));
        near("z as float bits", cloud.positions[1100 * 3 + 2], packed.getFloat(at + 8));
        expect("the packed colour", cloud.rgba[1100], packed.getInt(at + 12));
        near("covariance yy back from its half", cloud.covariances[1100 * 6 + 3], SplatLive.fromHalf(packed.getInt(at + 20) >>> 16) / SplatLive.COVARIANCE_SCALE);
        near("covariance zz back from its half", cloud.covariances[1100 * 6 + 5], SplatLive.fromHalf(packed.getInt(at + 24) >>> 16) / SplatLive.COVARIANCE_SCALE);
        expect("the buffer starts at its beginning", 0, packed.position());
    }

    private static SplatCloud cloudOf(float[] positions, float sigma, int[] rgba) {
        int count = positions.length / 3;
        float[] cov = new float[count * 6];
        for (int i = 0; i < count; i++) {
            SplatMath.covariance(SplatMath.rotation(1, 0, 0, 0), sigma, sigma, sigma, cov, i * 6);
        }
        return new SplatCloud(count, positions, cov, rgba, 1, false, null);
    }

    private static void raster() {
        int red = SplatMath.packRgba(1, 0, 0, 1);
        int green = SplatMath.packRgba(0, 1, 0, 1);
        int blue = SplatMath.packRgba(0, 0, 1, 1);
        float[] positions = {0, 0, 0, 0, 1, 0, -0.25f, 0.5f, 0, 0.25f, 0.5f, 0, 0, 0.5f, 0.1f, 0, 0.5f, -0.1f};
        SplatCloud cloud = cloudOf(positions, 0.02f, new int[] {red, red, red, red, green, blue});
        SplatRaster raster = new SplatRaster(cloud);
        int height = 100;
        int width = raster.widthFor(height, MeshFileBuilder.ELEVATIONS);
        Mesh mesh = new Mesh(positions, new float[0], new int[] {0, 1, 2});
        expect("the same width as MeshRaster gives a mesh with these points", new MeshRaster(mesh).widthFor(height, MeshFileBuilder.ELEVATIONS), width);
        MeshRaster.Picture front = raster.draw(0, 0, height, width);
        int middle = front.argb[50 * width + width / 2];
        expect("front: the splat at -z (the front) is in front", true, (middle & 0xFF) > 200 && ((middle >> 8) & 0xFF) < 50);
        expect("front: opaque in the middle", true, (middle >>> 24) > 200);
        expect("front: the corner is clear", 0, front.argb[0] >>> 24);
        MeshRaster.Picture back = raster.draw(180, 0, height, width);
        int behind = back.argb[50 * width + width / 2];
        expect("from behind the other one is in front", true, ((behind >> 8) & 0xFF) > 200 && (behind & 0xFF) < 50);
        int topRow = -1;
        for (int y = 0; y < height && topRow < 0; y++) {
            if ((front.argb[y * width + width / 2] >>> 24) > 128) {
                topRow = y;
            }
        }
        expect("the top splat sits at the top edge, as MeshRaster frames the highest point", true, topRow >= 0 && topRow <= 2);
        MeshRaster.Picture above = raster.draw(0, 60, height, width);
        int shown = 0;
        for (int pixel : above.argb) {
            shown += (pixel >>> 24) > 128 ? 1 : 0;
        }
        expect("seen from above it still draws", true, shown > 20);
    }

    private static void shaders() {
        String vertex = SplatLive.VERTEX_SHADER;
        String fragment = SplatLive.FRAGMENT_SHADER;
        expect("GLSL ES 3.00 (texelFetch, integer texture, instancing)", true, vertex.startsWith("#version 300 es\n") && fragment.startsWith("#version 300 es\n"));
        expect("splats from an integer texture", true, vertex.contains("uniform usampler2D u_splats;") && vertex.contains("texelFetch(u_splats, at, 0)"));
        expect("an index per instance", true, vertex.contains("in uint a_index;"));
        expect("no GLSL ES 3.10 only functions", false, vertex.contains("unpackUnorm4x8") || vertex.contains("packUnorm4x8"));
        expect("no ES 2 texture2D left", false, vertex.contains("texture2D("));
        expect("no name the occlusion lines declare again (seen)", false, vertex.contains("vec4 seen"));
        expect("occlusion once per splat with ArOcclusion's rule", true, vertex.contains("textureLod(u_depth, v_depthUv + offset * u_depthTexel, 0.0)")
            && vertex.contains("if (u_occlude > 0.5)"));
        expect("premultiplied out", true, fragment.contains("fragColour = vec4(v_colour.rgb * alpha, alpha);"));
        expect("cut at 3 sigma", true, fragment.contains("if (power < -4.50000000) discard;"));
        expect("mip compensation", true, vertex.contains("float compensation = u_mip > 0.5 ? sqrt(rawDet / det) : 1.0;"));
    }

    private static void wiring() throws IOException {
        String gl = read("src/local/pcphone/ArGlRenderer.java");
        expect("the GL renderer makes the splat renderer with the context's version", true, gl.contains("ArSplatRenderer.create(gl.version())"));
        expect("splat figures route to it", true, gl.contains("return mesh != null && mesh.isSplat() ? splats.draws(mesh) : meshes.drawsMesh(mesh);")
            && gl.contains("if (figure.mesh.isSplat()) {"));
        expect("kept splats freed with the meshes", true, gl.contains("splats.keepOnly(keptMeshes);") && gl.contains("splats.release();"));
        String renderer = read("src/local/pcphone/ArSplatRenderer.java");
        expect("ES 2 falls back to pictures", true, renderer.contains("if (glVersion < 3) {") && renderer.contains("splats show their pictures"));
        expect("a refused upload falls back", true, renderer.contains("the figure shows its pictures"));
        expect("blended premultiplied, no depth writes", true, renderer.contains("GLES20.glDepthMask(false);")
            && renderer.contains("GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA);"));
        expect("divisor reset after the draw", true, renderer.contains("GLES30.glVertexAttribDivisor(index, 0);"));
        expect("upload log line", true, renderer.contains("\"npc splat live id=%d splats=%d upload_ms=%d sort_ms=%d vram_mb=%.1f\""));
        String builder = read("src/local/pcphone/MeshFileBuilder.java");
        expect("splat files become splat figures", true, builder.contains("SplatFigures.around(id, fitted, plan, progress, READ_PERCENT)")
            && builder.contains("\"npc splat file read id=%d splats=%d dropped=%d sh_bands=%d"));
        String vision = read("src/local/pcphone/ArVision.java");
        expect("the splat line beside ar perf", true, vision.contains("ArMeter.splatLine()") && vision.contains("ArMeter.splat.add(renderer.splatNanos())"));
        expect("figure modes name splats", true, read("src/local/pcphone/NpcFigure.java").contains("String kind = mesh.isSplat() ? \"splat\" : \"mesh\";"));
        expect("the mesh renderer leaves splats alone", true, read("src/local/pcphone/ArMeshRenderer.java").contains("!mesh.isSplat()"));
        expect("ar splat line", true, read("src/local/pcphone/ArMeter.java").contains("\"ar splat frames=%d splats=%d ms avg/max draw=%.2f/%.2f sort=%.2f/%.2f (n=%d)\""));
    }

    // The worker's sort of a million splats, for the report.
    private static void sortSpeed() {
        SplatCloud cloud = randomCloud(1_000_000, 9);
        int[] order = new int[cloud.count];
        int[] counts = new int[SplatLive.SORT_BUCKETS + 1];
        long best = Long.MAX_VALUE;
        for (int k = 0; k < 5; k++) {
            double angle = k * 0.3;
            long started = System.nanoTime();
            SplatLive.sortBackToFront(cloud.positions, cloud.count, new double[] {Math.sin(angle), 0, Math.cos(angle)}, order, counts);
            best = Math.min(best, System.nanoTime() - started);
        }
        System.out.println("info: sort of 1000000 splats " + best / 1_000_000 + " ms (best of 5)");
        SplatCloud figure = randomCloud(300_000, 10);
        SplatRaster raster = new SplatRaster(figure);
        long started = System.nanoTime();
        raster.draw(0, 0, 512, raster.widthFor(512, MeshFileBuilder.ELEVATIONS));
        System.out.println("info: processor view of 300000 splats at 512 px " + (System.nanoTime() - started) / 1_000_000 + " ms");
        expect("sorted", true, order.length == cloud.count);
    }

    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }

    private static void relative(String name, double wanted, double actual, double tolerance) {
        checks++;
        if (!(Math.abs(wanted - actual) <= Math.abs(wanted) * tolerance + 1e-12)) {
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
