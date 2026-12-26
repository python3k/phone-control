package local.pcphone;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public final class DepthFusionCheck {

    private static final int PPU = 128;
    private static final double MODEL_SCALE = 0.02;
    private static final double MODEL_SHIFT = 0.1;

    private static int checks;
    private static int failures;

    interface Shape {
        boolean inside(double x, double y, double z);
    }

    public static void main(String[] args) throws Exception {
        fitRecoversAnAffine();
        fitRefusesAnUpsideDownModel();
        clampKeepsDepthInsideTheHull();
        facingWeights();
        preprocessing();
        outputBackOnTheView();
        notchOnlyDepthSees();
        settingsParse();
        missingModelSaysWhere();
        builderWiring();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void fitRecoversAnAffine() {
        Random random = new Random(7);
        int n = 4000;
        float[] model = new float[n];
        float[] target = new float[n];
        boolean[] use = new boolean[n];
        for (int i = 0; i < n; i++) {
            model[i] = (float) (random.nextDouble() * 10);
            double truth = 0.37 * model[i] - 1.2;
            boolean hollow = i % 5 == 0;
            target[i] = (float) (truth + (hollow ? 0.3 + random.nextDouble() : random.nextGaussian() * 0.005));
            use[i] = i % 97 != 0;
        }
        DepthFit.Fit fit = DepthFit.fit(model, target, use, 0.001);
        expect("affine fit succeeds", true, fit.ok);
        near("scale recovered despite 20% hollows (" + fit.scale + ")", 0.37, fit.scale, 0.005);
        near("shift recovered (" + fit.shift + ")", -1.2, fit.shift, 0.02);
        expect("rms is the noise, not the hollows (" + fit.rms + ")", true, fit.rms < 0.01);
        boolean[] few = new boolean[n];
        few[1] = few[2] = few[3] = true;
        expect("too few pixels: no fit", false, DepthFit.fit(model, target, few, 0.001).ok);
    }

    private static void fitRefusesAnUpsideDownModel() {
        int n = 500;
        float[] model = new float[n];
        float[] target = new float[n];
        boolean[] use = new boolean[n];
        for (int i = 0; i < n; i++) {
            model[i] = i;
            target[i] = -0.01f * i;
            use[i] = true;
        }
        expect("a model whose depth runs the wrong way is not used", false, DepthFit.fit(model, target, use, 0.001).ok);
    }

    private static void clampKeepsDepthInsideTheHull() {
        float none = HullDepthMaps.NONE;
        float[] front = {0.5f, 0.5f, 0.5f, 0.5f, none};
        float[] back = {0.1f, 0.1f, 0.1f, 0.1f, none};
        float[] model = {30, -10, 15, 15, 15};
        boolean[] core = {true, true, true, false, true};
        DepthFit.Fit fit = new DepthFit.Fit(true, 0.02, 0.1, 0, 100);
        float[] depth = DepthFit.clamped(model, fit, front, back, core);
        near("in front of the hull: clamped to its front", 0.5, depth[0], 1e-6);
        near("behind the first solid part: clamped to its exit", 0.1, depth[1], 1e-6);
        near("inside the hull: the fitted depth", 0.4, depth[2], 1e-6);
        near("at the silhouette edge: the hull's front", 0.5, depth[3], 1e-6);
        expect("no hull: no depth", true, Float.isNaN(depth[4]));
        float[] failed = DepthFit.clamped(model, new DepthFit.Fit(false, 0, 0, 0, 0), front, back, core);
        near("a failed fit keeps the hull", 0.5, failed[2], 1e-6);
    }

    private static void facingWeights() {
        int w = 5;
        int h = 5;
        float[] flat = new float[w * h];
        float[] sloped = new float[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                sloped[y * w + x] = x / 100f;
            }
        }
        near("a surface facing the camera weighs 1", 1, DepthFit.facing(flat, w, h, 100)[12], 1e-6);
        near("one at 45 degrees weighs cos 45", Math.sqrt(0.5), DepthFit.facing(sloped, w, h, 100)[12], 1e-4);
    }

    private static void preprocessing() {
        int w = 1024;
        int h = 1536;
        int[] argb = new int[w * h];
        for (int y = 700; y < 836; y++) {
            for (int x = 450; x < 574; x++) {
                argb[y * w + x] = 0xFFFF0000;
            }
        }
        DepthInput input = DepthInput.of(argb, w, h);
        expect("height a multiple of 14", 0, input.height % 14);
        expect("width a multiple of 14", 0, input.width % 14);
        expect("the long side is 518", 518, input.height);
        expect("the short side keeps the aspect with the margin (364)", 364, input.width);
        int plane = input.width * input.height;
        int corner = 2 * input.width + 2;
        near("background red is zero after normalising", 0, input.pixels[corner], 1e-5);
        near("background blue is zero after normalising", 0, input.pixels[2 * plane + corner], 1e-5);
        int centre = (input.height / 2) * input.width + input.width / 2;
        near("red pixel: (1 - mean) / std", (1 - 0.485) / 0.229, input.pixels[centre], 1e-3);
        near("its green: (0 - mean) / std", (0 - 0.456) / 0.224, input.pixels[plane + centre], 1e-3);
        expect("planar RGB of the input size", 3 * plane, input.pixels.length);
        expect("multiples of 14 rounded", 14, DepthInput.multipleOfPatch(3));
        expect("multiples of 14 nearest", 364, DepthInput.multipleOfPatch(363.8));
    }

    private static void outputBackOnTheView() {
        int w = 200;
        int h = 300;
        DepthInput input = DepthInput.of(new int[w * h], w, h);
        float[] output = new float[input.width * input.height];
        for (int y = 0; y < input.height; y++) {
            for (int x = 0; x < input.width; x++) {
                output[y * input.width + x] = x;
            }
        }
        float[] view = input.toView(output, input.width, input.height);
        expect("back on the view's pixels", w * h, view.length);
        double framed = w + 2 * input.pad;
        double wanted = (100 + 0.5 + input.pad) * input.width / framed - 0.5;
        near("the view's middle column samples its place in the input", wanted, view[150 * w + 100], 1e-3);
        expect("left to right kept", true, view[150 * w + 10] < view[150 * w + 190]);
    }

    private static void notchOnlyDepthSees() throws Exception {
        Shape box = (x, y, z) -> y >= 0 && y <= 1 && Math.abs(x) <= 0.25 && Math.abs(z) <= 0.15;
        Shape notched = (x, y, z) -> box.inside(x, y, z) && !(Math.abs(x) <= 0.1 && y >= 0.4 && y <= 0.6 && z <= -0.04);
        List<HullView> views = new ArrayList<>();
        List<float[]> depths = new ArrayList<>();
        for (int a = 0; a < 360; a += 30) {
            float[] depth = new float[PPU * (int) (1.1 * PPU)];
            views.add(render(notched, a, depth));
            depths.add(depth);
        }
        long started = System.nanoTime();
        HullCarver.Result carved = HullCarver.carve(views, 64, 1, (done, total) -> { });
        HullGrid grid = carved.grid;
        float[] cageField = grid.smoothed(carved.tolerance);
        Mesh cage = HullSurface.extract(cageField, grid);
        DepthFusion fusion = new DepthFusion(grid, cageField);
        DepthFit.Fit frontFit = null;
        for (int i = 0; i < carved.views.size(); i++) {
            HullView view = carved.views.get(i);
            float[] truth = depths.get(views.indexOf(view));
            float[] model = new float[truth.length];
            for (int p = 0; p < model.length; p++) {
                model[p] = Float.isNaN(truth[p]) ? 0 : (float) ((truth[p] - MODEL_SHIFT) / MODEL_SCALE);
            }
            float[] front = HullDepthMaps.nearest(cage, view, HullDepthMaps.Facing.TOWARD);
            float[] back = HullDepthMaps.nearest(cage, view, HullDepthMaps.Facing.AWAY);
            DepthFit.Result result = DepthFit.apply(view, model, front, back, grid.voxel);
            if (view.azimuthDegrees == 30) {
                frontFit = result.fit;
            }
            fusion.integrate(view, result.depth, result.weight);
        }
        float[] field = fusion.field();
        long ms = (System.nanoTime() - started) / 1_000_000;
        expect("every view used", 12, carved.views.size());
        expect("the fit of the view from 30 degrees succeeds (the front alone is flat: no scale to fit)", true, frontFit != null && frontFit.ok);
        near("and recovers the model's scale (" + (frontFit == null ? 0 : frontFit.scale) + ")", MODEL_SCALE, frontFit == null ? 0 : frontFit.scale, MODEL_SCALE * 0.05);
        near("and its shift within the hull's one voxel growth (" + (frontFit == null ? 0 : frontFit.shift) + ")", MODEL_SHIFT,
            frontFit == null ? 0 : frontFit.shift, 1.5 * grid.voxel);
        expect("the hull cannot carve the notch", true, valueAt(grid, cageField, 0, 0.5, -0.1) > HullSurface.LEVEL);
        expect("the fused field carves it", true, valueAt(grid, field, 0, 0.5, -0.1) < HullSurface.LEVEL);
        expect("the notch's mouth too", true, valueAt(grid, field, 0, 0.5, -0.13) < HullSurface.LEVEL);
        expect("behind the notch stays solid", true, valueAt(grid, field, 0, 0.5, 0.0) > HullSurface.LEVEL);
        expect("the box's middle stays solid", true, valueAt(grid, field, 0, 0.2, 0) > HullSurface.LEVEL);
        expect("its front beside the notch stays solid", true, valueAt(grid, field, 0.18, 0.5, -0.12) > HullSurface.LEVEL);
        expect("above the notch stays solid", true, valueAt(grid, field, 0, 0.7, -0.12) > HullSurface.LEVEL);
        expect("nothing outside the hull", true, neverAbove(field, cageField));
        int carvedVoxels = fusion.carved(field);
        double notchVoxels = 0.2 * 0.2 * 0.11 / Math.pow(grid.voxel, 3);
        expect("carved about the notch's volume (" + carvedVoxels + " of " + Math.round(notchVoxels) + ")", true,
            carvedVoxels > 0.5 * notchVoxels && carvedVoxels < 2.0 * notchVoxels);
        Mesh mesh = HullSurface.extract(field, grid);
        HullView front = views.get(0);
        float[] hullFront = HullDepthMaps.nearest(cage, front, HullDepthMaps.Facing.ANY);
        float[] fusedFront = HullDepthMaps.nearest(mesh, front, HullDepthMaps.Facing.ANY);
        int px = (int) Math.floor(front.pixelX(front.u(0, 0)));
        int py = (int) Math.floor(front.pixelY(0.5));
        int at = py * front.width + px;
        double dent = (hullFront[at] - fusedFront[at]) / grid.voxel;
        expect("seen from the front the fused surface lies deeper at the notch (" + dent + " voxels)", true, dent > 4);
        System.out.println("notch: grid " + grid.nx + "x" + grid.ny + "x" + grid.nz + ", carved " + carvedVoxels + ", "
            + mesh.triangleCount() + " triangles, " + ms + " ms on this machine");
    }

    private static void settingsParse() throws IOException {
        expect("int8 by name", DepthSettings.Precision.INT8, DepthSettings.Precision.of(" INT8 "));
        expect("fp32 by name", DepthSettings.Precision.FP32, DepthSettings.Precision.of("fp32"));
        expect("others refused", null, DepthSettings.Precision.of("fp16"));
        expect("int8 file", "model_int8.onnx", DepthSettings.Precision.INT8.file);
        expect("fp32 file", "model.onnx", DepthSettings.Precision.FP32.file);
        expect("defaults", true, DepthSettings.defaults().precision == DepthSettings.Precision.INT8
            && DepthSettings.defaults().folder.equals("/sdcard/models/depth-anything-v2-small"));
        File folder = Files.createTempDirectory("depth-check").toFile();
        File own = Files.createTempDirectory("depth-own").toFile();
        new File(folder, "model_int8.onnx").createNewFile();
        new File(folder, "model.onnx").createNewFile();
        new File(own, "model.onnx").createNewFile();
        List<DepthSettings.Candidate> int8 = new DepthSettings(folder.getPath(), own, DepthSettings.Precision.INT8).candidates();
        expect("int8 first, then fp32 from both folders", 3, int8.size());
        expect("int8 tried first", DepthSettings.Precision.INT8, int8.get(0).precision);
        expect("fp32 next, set folder before own", new File(folder, "model.onnx"), int8.get(1).file);
        List<DepthSettings.Candidate> fp32 = new DepthSettings(folder.getPath(), own, DepthSettings.Precision.FP32).candidates();
        expect("fp32 chosen: fp32 first", DepthSettings.Precision.FP32, fp32.get(0).precision);
        expect("int8 as the fallback", DepthSettings.Precision.INT8, fp32.get(fp32.size() - 1).precision);
        String voice = read("src/local/pcphone/VoiceService.java");
        String set = body(voice, "private void setDepth(");
        expect("config line", true, voice.contains("trimmed.startsWith(\"config depth-\")")
            && set.contains("DepthSettings.store(this, DepthSettings.MODEL_KEY, value)")
            && set.contains("DepthSettings.store(this, DepthSettings.PRECISION_KEY, precision.code())")
            && set.contains("depth-precision must be int8 or fp32"));
        expect("status fields", true, voice.contains("builder.put(\"depth_model\", depth.folder)")
            && voice.contains("builder.put(\"depth_precision\", depth.precision.code())"));
        expect("figure-builder accepts depth", true, voice.contains("figure-builder must be views, hull, depth or triposr"));
        String client = read("client/pcphone.js");
        expect("client help names depth", true, client.contains("figure-builder views|hull|depth|triposr")
            && client.contains("depth-model FOLDER | depth-precision int8|fp32"));
        String readme = read("README.md");
        expect("README has the builder and the model's license", true, readme.contains("Depth fusion (`depth`")
            && readme.contains("Apache-2.0") && readme.contains("Depth-Anything-V2"));
    }

    private static void missingModelSaysWhere() throws IOException {
        File empty = Files.createTempDirectory("depth-none").toFile();
        DepthSettings settings = new DepthSettings(empty.getPath(), null, DepthSettings.Precision.INT8);
        expect("no files: nothing to try", true, settings.candidates().isEmpty());
        List<AngledPicture> pictures = new ArrayList<>();
        pictures.add(new AngledPicture(null, 0, 0));
        String message = "";
        try {
            new DepthFusionBuilder(null, HullSettings.defaults(), settings).build(1, FigureInput.pictures(pictures), new FigureBuilder.Progress() {
                @Override
                public void at(int done, int total) {
                }

                @Override
                public boolean cancelled() {
                    return false;
                }
            });
        } catch (IOException expected) {
            message = expected.getMessage();
        } catch (Exception other) {
            message = "wrong: " + other;
        }
        expect("a missing model fails naming the folder (" + message + ")", true, message.contains(empty.getPath())
            && message.contains("model_int8.onnx") && message.contains("depth model not found"));
    }

    private static void builderWiring() {
        expect("depth by name", FigureBuilders.Kind.DEPTH, FigureBuilders.Kind.of(" Depth "));
        expect("depth code, as npc_3d_builder shows it", "depth", FigureBuilders.Kind.DEPTH.code());
        List<AngledPicture> pictures = new ArrayList<>();
        pictures.add(new AngledPicture(null, 0, 0));
        FigureInput input = FigureInput.pictures(pictures);
        expect("depth makes the depth fusion builder", true, FigureBuilders.create(FigureBuilders.Kind.DEPTH, null, input, MeshFit.Up.Y,
            HullSettings.defaults(), DepthSettings.defaults()) instanceof DepthFusionBuilder);
        expect("hull still the hull", true, FigureBuilders.create(FigureBuilders.Kind.HULL, null, input, MeshFit.Up.Y,
            HullSettings.defaults(), DepthSettings.defaults()) instanceof HullBuilder);
        String sheet = read("src/local/pcphone/FigureAnglesSheet.java");
        expect("the pill is enabled and picks depth", true,
            sheet.contains("{\"Views\", \"Visual hull\", \"Depth fusion\", \"Brush splats (coming)\"}")
            && sheet.contains("{FigureBuilders.Kind.VIEWS, FigureBuilders.Kind.HULL, FigureBuilders.Kind.DEPTH, null}"));
        String stage = read("src/local/pcphone/NpcStage.java");
        expect("the stage passes the depth settings", true, body(stage, "private void build(FigureInput input, String what, FigureBuilders.Kind kind)")
            .contains("FigureBuilders.create(kind, cutout, input, MeshFit.stored(context), HullSettings.stored(context), DepthSettings.stored(context), plan)")
            && stage.contains("buildBuilderNow = input.isFile() ? FigureInput.FILE : kind.code();"));
        String builder = read("src/local/pcphone/DepthFusionBuilder.java");
        expect("cuts and carves as the hull builder", true, builder.contains("implements FigureBuilder")
            && builder.contains("HullBuilder.cutViews(cutout, pictures, progress, CUT_PERCENT, \"npc depth\")")
            && builder.contains("HullBuilder.carve(views, hull, progress, CUT_PERCENT, CARVE_PERCENT, \"npc depth hull\")"));
        expect("the model is loaded once and closed after", true, builder.contains("try (DepthModel model = new DepthModel(depth)) {")
            && builder.contains("model.run(DepthInput.of(view.argb, view.width, view.height))"));
        expect("fits to the hull's entry and exit and fuses", true, builder.contains("HullDepthMaps.Facing.TOWARD")
            && builder.contains("HullDepthMaps.Facing.AWAY") && builder.contains("DepthFit.apply(view, relative, front, back, grid.voxel)")
            && builder.contains("fusion.integrate(view, result.depth, result.weight)"));
        expect("drawn and painted as the hull", true, builder.contains("HullBuilder.drawViews(id, mesh, used, grid.voxel, plan, progress, SURFACE_PERCENT)"));
        expect("logs the depth line", true, builder.contains("\"npc depth views=%d of %d model=%s ms_per_view=%d fit_rms=%.2f fitted=%d carved_voxels=%d triangles=%d"));
        String model = read("src/local/pcphone/DepthModel.java");
        expect("the other precision is the fallback", true, model.contains("failed its first run, trying the next file"));
    }

    // Straight-on level view from the azimuth: red where the shape is, its depth (HullView.depth) per pixel, NaN
    // elsewhere; PPU pixels per unit, the feet near the bottom.
    private static HullView render(Shape shape, double azimuth, float[] depth) {
        int width = PPU;
        int height = (int) (1.1 * PPU);
        double offsetX = width / 2.0;
        double offsetY = height - 0.05 * PPU;
        HullView view = new HullView(new int[width * height], width, height, azimuth, 0);
        double turn = Math.toRadians(-azimuth);
        double c = Math.cos(turn);
        double s = Math.sin(turn);
        java.util.Arrays.fill(depth, Float.NaN);
        for (int py = 0; py < height; py++) {
            for (int px = 0; px < width; px++) {
                double u = (px + 0.5 - offsetX) / PPU;
                double y = (offsetY - (py + 0.5)) / PPU;
                for (double toward = 0.6; toward >= -0.6; toward -= 0.002) {
                    double x = -c * u + s * toward;
                    double z = -s * u - c * toward;
                    if (shape.inside(x, y, z)) {
                        view.argb[py * width + px] = 0xFFD02020;
                        depth[py * width + px] = (float) toward;
                        break;
                    }
                }
            }
        }
        return view;
    }

    private static float valueAt(HullGrid grid, float[] field, double x, double y, double z) {
        int ix = (int) Math.round(x / grid.voxel + (grid.nx - 1) / 2.0);
        int iy = (int) Math.round(y / grid.voxel + HullGrid.PAD - 0.5);
        int iz = (int) Math.round(z / grid.voxel + (grid.nz - 1) / 2.0);
        return field[grid.index(ix, iy, iz)];
    }

    private static boolean neverAbove(float[] field, float[] hull) {
        for (int i = 0; i < field.length; i++) {
            if (field[i] > hull[i] + 1e-6f) {
                return false;
            }
        }
        return true;
    }

    private static String body(String source, String signature) {
        int start = source.indexOf(signature);
        if (start < 0) {
            return "";
        }
        int depth = 0;
        for (int i = source.indexOf('{', start); i >= 0 && i < source.length(); i++) {
            char ch = source.charAt(i);
            if (ch == '{') {
                depth++;
            } else if (ch == '}' && --depth == 0) {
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

    private static void near(String name, double wanted, double actual, double within) {
        checks++;
        if (!(Math.abs(wanted - actual) <= within)) {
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
