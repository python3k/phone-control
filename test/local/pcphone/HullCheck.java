package local.pcphone;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class HullCheck {

    private static final int RED = 0xFFD02020;
    private static final int BLUE = 0xFF2040D0;
    private static final int PPU = 160;

    private static int checks;
    private static int failures;

    interface Shape {
        boolean inside(double x, double y, double z);
    }

    public static void main(String[] args) throws Exception {
        projectionMatchesTheDrawing();
        cylinderGivesARoundHull();
        boxGivesItsExtents();
        toleranceKeepsWhatOneViewCuts();
        slideFindsTheAxis();
        steepViewFindsItsTurn();
        surfaceIsClosed();
        paintPicksTheFacingView();
        paintSkipsHiddenViews();
        wholeBuild();
        anglesFromNames();
        settingsParse();
        builderRegistry();
        sheetChoiceRow();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void projectionMatchesTheDrawing() {
        HullView front = new HullView(new int[1], 1, 1, 0, 0);
        near("front: +x shows on the left", -1, front.u(1, 0));
        near("front: the camera is on the -z side", 1, front.toward(0, -1));
        HullView left = new HullView(new int[1], 1, 1, 90, 0);
        near("azimuth 90 sees the figure's left (-x)", 1, left.toward(-1, 0));
        double[] camera = new HullView(new int[1], 1, 1, 0, 90).towardCamera();
        near("from above the camera is up", 1, camera[1]);
        HullView above = new HullView(new int[1], 1, 1, 0, 90);
        near("from above the back is at the top of the picture", 1, above.v(0, above.toward(0, 1)));
        MeshRaster raster = new MeshRaster(new Mesh(new float[] {0.4f, 0, 0, -0.4f, 0, 0, 0, 1, 0, 0.4f, 1, 0.1f}, new float[0], new int[] {0, 1, 2, 0, 2, 3}));
        MeshRaster.Picture picture = raster.draw(0, 0, 40, raster.widthFor(40), (x, y, z, nx, ny, nz) -> x > 0.2f ? 0xFF0000 : 0x0000FF);
        int row = 30;
        int leftmost = -1;
        for (int x = 0; x < picture.width; x++) {
            if ((picture.argb[row * picture.width + x] >>> 24) > 200) {
                leftmost = x;
                break;
            }
        }
        expect("the surface draw shows +x on the left, as the carving assumes", true,
            leftmost >= 0 && ((picture.argb[row * picture.width + leftmost] >> 16) & 0xFF) == 0xFF);
        expect("surface pixels are opaque where covered", true, (picture.argb[row * picture.width + picture.width / 2] >>> 24) == 255);
    }

    private static void cylinderGivesARoundHull() throws IOException {
        Shape cylinder = (x, y, z) -> y >= 0 && y <= 1 && x * x + z * z <= 0.3 * 0.3;
        List<HullView> views = new ArrayList<>();
        for (int a = 0; a < 360; a += 45) {
            views.add(render(cylinder, a, 0));
        }
        HullCarver.Result result = HullCarver.carve(views, 64, 1, (done, total) -> { });
        HullGrid grid = result.grid;
        double alongX = reach(grid, result.tolerance, 1, 0);
        double alongDiagonal = reach(grid, result.tolerance, Math.sqrt(0.5), Math.sqrt(0.5));
        expect("cylinder: radius across x near 0.3 (" + alongX + ")", true, Math.abs(alongX - 0.3) < 2.5 * grid.voxel);
        expect("cylinder: round, the diagonal as wide (" + alongDiagonal + ")", true, Math.abs(alongDiagonal - alongX) < 2.5 * grid.voxel);
        expect("cylinder: the axis is kept", true, keptAt(grid, result.tolerance, 0, 0.5, 0));
        expect("cylinder: nothing above the top", false, keptAt(grid, result.tolerance, 0, 1.06, 0));
        expect("cylinder: the middle of a gap between views is carved", false, keptAt(grid, result.tolerance, 0.3, 0.5, 0.3));
    }

    private static void boxGivesItsExtents() throws IOException {
        Shape box = (x, y, z) -> y >= 0 && y <= 1 && Math.abs(x) <= 0.2 && Math.abs(z) <= 0.1;
        List<HullView> views = new ArrayList<>();
        for (int a = 0; a < 360; a += 90) {
            views.add(render(box, a, 0));
        }
        HullCarver.Result result = HullCarver.carve(views, 64, 2, (done, total) -> { });
        expect("box: four views keep tolerance 2", 2, result.tolerance);
        HullGrid grid = result.grid;
        near2("box: half width across x", 0.2, reach(grid, result.tolerance, 1, 0), 2 * grid.voxel);
        near2("box: half depth along z", 0.1, reach(grid, result.tolerance, 0, 1), 2 * grid.voxel);
        expect("box: a corner is kept", true, keptAt(grid, result.tolerance, 0.18, 0.5, 0.08));
    }

    private static void toleranceKeepsWhatOneViewCuts() throws IOException {
        Shape cylinder = (x, y, z) -> y >= 0 && y <= 1 && x * x + z * z <= 0.3 * 0.3;
        Shape headless = (x, y, z) -> y >= 0 && y <= 1 && x * x + z * z <= 0.3 * 0.3 && (y < 0.75 || Math.abs(x) < 0.05);
        for (int tolerance = 1; tolerance <= 2; tolerance++) {
            List<HullView> views = new ArrayList<>();
            for (int a = 0; a < 360; a += 45) {
                views.add(render(a == 0 ? headless : cylinder, a, 0));
            }
            HullCarver.Result result = HullCarver.carve(views, 64, tolerance, (done, total) -> { });
            boolean kept = keptAt(result.grid, result.tolerance, 0.2, 0.85, 0);
            expect("a part only one view leaves out is " + (tolerance == 1 ? "cut with tolerance 1" : "kept with tolerance 2"),
                tolerance != 1, kept);
        }
        HullGrid grid = new HullGrid(16, 0.5);
        HullView everything = new HullView(full(40, 40), 40, 40, 0, 0);
        everything.scale = 20;
        everything.offsetX = 20;
        everything.offsetY = 30;
        everything.grow(0);
        HullView nothing = new HullView(new int[40 * 40], 40, 40, 90, 0);
        nothing.scale = 20;
        nothing.offsetX = 20;
        nothing.offsetY = 30;
        nothing.grow(0);
        int all = grid.keptCount(2);
        grid.carve(everything, 2);
        grid.carve(nothing, 2);
        expect("outside in one view only: kept with tolerance 2", all, grid.keptCount(2));
        expect("but not with tolerance 1", 0, grid.keptCount(1));
    }

    private static void slideFindsTheAxis() throws IOException {
        Shape body = (x, y, z) -> y >= 0 && y <= 1 && x * x + z * z <= 0.2 * 0.2;
        Shape bagged = (x, y, z) -> body.inside(x, y, z) || (y > 0.1 && y < 0.6 && z > 0.2 && z < 0.42 && Math.abs(x) < 0.1);
        List<HullView> views = new ArrayList<>();
        for (int a = 0; a < 360; a += 30) {
            views.add(render(a == 90 ? bagged : body, a, 0));
        }
        HullView side = views.get(3);
        HullView clean = render(body, 90, 0);
        clean.placeByFrame();
        HullView probe = new HullView(side.argb, side.width, side.height, 90, 0);
        probe.placeByFrame();
        double before = Math.abs(probe.offsetX - clean.offsetX);
        HullCarver.carve(views, 64, 2, (done, total) -> { });
        double after = Math.abs(side.offsetX - clean.offsetX);
        expect("a bag only one view shows pulls its centre off the axis (" + before + " px)", true, before > 4);
        expect("the slide brings it back near the axis (" + after + " px)", true, after < before / 2 && after <= 3);
    }

    private static void steepViewFindsItsTurn() throws IOException {
        Shape nosed = (x, y, z) -> y >= 0 && y <= 1 && ((Math.abs(x) <= 0.25 && Math.abs(z) <= 0.1)
            || (y > 0.35 && y < 0.65 && Math.abs(x) < 0.08 && z > -0.4 && z < -0.1));
        List<HullView> views = new ArrayList<>();
        for (int a = 0; a < 360; a += 30) {
            views.add(render(nosed, a, 0));
        }
        views.add(render(nosed, 0, 90).turned(1));
        HullCarver.Result result = HullCarver.carve(views, 64, 2, (done, total) -> { });
        String notes = String.join("; ", result.notes);
        expect("a top view handed in a quarter turned is turned back (" + notes + ")", true, notes.contains("elevation 90 turn 270"));
        expect("and used", 13, result.views.size());
        List<HullView> wrong = new ArrayList<>();
        for (int a = 0; a < 360; a += 30) {
            wrong.add(render(nosed, a, 0));
        }
        Shape other = (x, y, z) -> y >= 0 && y <= 1 && x * x + (z - 0.3) * (z - 0.3) < 0.01;
        wrong.add(render(other, 0, 30));
        HullCarver.Result left = HullCarver.carve(wrong, 64, 2, (done, total) -> { });
        expect("a view that does not fit is left out (" + String.join("; ", left.notes) + ")", 12, left.views.size());
    }

    private static void surfaceIsClosed() throws Exception {
        HullGrid grid = new HullGrid(64, 0.5);
        float[] field = new float[grid.nx * grid.ny * grid.nz];
        double r = 0.3;
        for (int iy = 0; iy < grid.ny; iy++) {
            for (int iz = 0; iz < grid.nz; iz++) {
                for (int ix = 0; ix < grid.nx; ix++) {
                    double dy = grid.y(iy) - 0.5;
                    field[grid.index(ix, iy, iz)] = grid.x(ix) * grid.x(ix) + dy * dy + grid.z(iz) * grid.z(iz) <= r * r ? 1 : 0;
                }
            }
        }
        HullMath.blur(field, grid.nx, grid.ny, grid.nz);
        Mesh mesh = HullSurface.extract(field, grid);
        expect("sphere: has triangles", true, mesh.triangleCount() > 1000);
        expect("sphere: closed, every edge shared by two triangles facing the same way", true, closed(mesh));
        double area = 0;
        double volume = 0;
        float[] p = mesh.positions;
        int[] t = mesh.triangles;
        for (int i = 0; i < t.length; i += 3) {
            double[] a = {p[t[i] * 3], p[t[i] * 3 + 1] - 0.5, p[t[i] * 3 + 2]};
            double[] b = {p[t[i + 1] * 3], p[t[i + 1] * 3 + 1] - 0.5, p[t[i + 1] * 3 + 2]};
            double[] c = {p[t[i + 2] * 3], p[t[i + 2] * 3 + 1] - 0.5, p[t[i + 2] * 3 + 2]};
            double[] u = {b[0] - a[0], b[1] - a[1], b[2] - a[2]};
            double[] v = {c[0] - a[0], c[1] - a[1], c[2] - a[2]};
            double[] n = {u[1] * v[2] - u[2] * v[1], u[2] * v[0] - u[0] * v[2], u[0] * v[1] - u[1] * v[0]};
            area += Math.sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2]) / 2;
            volume += (a[0] * n[0] + a[1] * n[1] + a[2] * n[2]) / 6;
        }
        double wantedArea = 4 * Math.PI * r * r;
        double wantedVolume = 4 * Math.PI * r * r * r / 3;
        expect("sphere: area near 4 pi r^2 (" + area + " vs " + wantedArea + ")", true, Math.abs(area - wantedArea) / wantedArea < 0.08);
        expect("sphere: volume positive (faces outward) and near 4/3 pi r^3 (" + volume + " vs " + wantedVolume + ")", true,
            Math.abs(volume - wantedVolume) / wantedVolume < 0.08);
    }

    private static void paintPicksTheFacingView() throws Exception {
        Mesh sphere = sphereMesh(0, 0.5, 0, 0.3);
        HullView front = flat(RED, 0);
        HullView back = flat(BLUE, 180);
        List<HullView> views = new ArrayList<>();
        views.add(front);
        views.add(back);
        HullPaint paint = new HullPaint(sphere, views, 1 / 64.0);
        expect("the front takes the front picture", RED & 0xFFFFFF, paint.rgb(0, 0.5f, -0.3f, 0, 0, -1));
        expect("the back takes the back picture", BLUE & 0xFFFFFF, paint.rgb(0, 0.5f, 0.3f, 0, 0, 1));
        int side = paint.rgb(0.3f, 0.5f, -0.05f, 0.95f, 0, -0.3f);
        expect("a side leaning to the front is mostly red", true, ((side >> 16) & 0xFF) > (side & 0xFF));
    }

    private static void paintSkipsHiddenViews() throws Exception {
        Mesh near = sphereMesh(0, 0.5, -0.3, 0.15);
        Mesh far = sphereMesh(0, 0.5, 0.3, 0.15);
        float[] positions = new float[near.positions.length + far.positions.length];
        System.arraycopy(near.positions, 0, positions, 0, near.positions.length);
        System.arraycopy(far.positions, 0, positions, near.positions.length, far.positions.length);
        int[] triangles = new int[near.triangles.length + far.triangles.length];
        System.arraycopy(near.triangles, 0, triangles, 0, near.triangles.length);
        for (int i = 0; i < far.triangles.length; i++) {
            triangles[near.triangles.length + i] = far.triangles[i] + near.vertexCount();
        }
        Mesh both = new Mesh(positions, new float[0], triangles);
        List<HullView> views = new ArrayList<>();
        views.add(flat(RED, 0));
        views.add(flat(BLUE, 30));
        HullPaint paint = new HullPaint(both, views, 1 / 64.0);
        expect("the far ball's front is hidden from the front picture", false, paint.sees(0, 0, 0.5, 0.15));
        expect("the near ball's front is seen", true, paint.sees(0, 0, 0.5, -0.45));
        expect("so it takes the next picture that sees it", BLUE & 0xFFFFFF, paint.rgb(0, 0.5f, 0.15f, 0, 0, -1));
    }

    private static void wholeBuild() throws Exception {
        Shape figure = (x, y, z) -> (y >= 0 && y <= 0.7 && x * x + z * z <= 0.18 * 0.18)
            || (x * x + (y - 0.82) * (y - 0.82) + z * z <= 0.16 * 0.16);
        List<HullView> views = new ArrayList<>();
        for (int a = 0; a < 360; a += 15) {
            views.add(render(figure, a, 0));
        }
        views.add(render(figure, 0, 90));
        views.add(render(figure, 0, -90));
        long started = System.nanoTime();
        HullCarver.Result result = HullCarver.carve(views, 96, 2, (done, total) -> { });
        Mesh mesh = HullSurface.extract(result.grid.smoothed(result.tolerance), result.grid);
        HullPaint paint = new HullPaint(mesh, result.views, result.grid.voxel);
        MeshRaster raster = new MeshRaster(mesh);
        MeshRaster.Picture front = raster.draw(0, 0, 200, raster.widthFor(200, MeshFileBuilder.ELEVATIONS), paint);
        MeshRaster.Picture back = raster.draw(180, 0, 200, raster.widthFor(200, MeshFileBuilder.ELEVATIONS), paint);
        long ms = (System.nanoTime() - started) / 1_000_000;
        expect("26 views all used (" + String.join("; ", result.notes) + ")", 26, result.views.size());
        expect("closed mesh", true, closed(mesh));
        int[] frontMiddle = channels(front.argb[100 * front.width + front.width / 2]);
        int[] backMiddle = channels(back.argb[100 * back.width + back.width / 2]);
        expect("drawn from the front it shows the front's colour " + java.util.Arrays.toString(frontMiddle), true, frontMiddle[0] == 255 && frontMiddle[1] > 150 && frontMiddle[1] > frontMiddle[3]);
        expect("from the back the back's colour " + java.util.Arrays.toString(backMiddle), true, backMiddle[0] == 255 && backMiddle[3] > 150 && backMiddle[3] > backMiddle[1]);
        double fit = silhouetteFit(front, figure);
        expect("the drawn front matches the shape's own silhouette (IoU " + fit + ")", true, fit > 0.93);
        expect("feet on the bottom row", true, (front.argb[199 * front.width + front.width / 2] >>> 24) > 0);
        System.out.println("whole build: grid " + result.grid.nx + "x" + result.grid.ny + "x" + result.grid.nz + ", triangles "
            + mesh.triangleCount() + ", " + ms + " ms on this machine");
    }

    private static void anglesFromNames() {
        double[] above = ViewAngles.fromName("seat_view-000-e90.png");
        expect("e90 is from straight above", true, above != null && above[0] == 0 && above[1] == 90);
        double[] below = ViewAngles.fromName("seat_view-180-e-90.png");
        expect("e-90 from straight below", true, below != null && below[0] == 180 && below[1] == -90);
        expect("a level view is level", true, new HullView(new int[1], 1, 1, 45, 0).level());
        expect("e90 is not", false, new HullView(new int[1], 1, 1, 0, 90).level());
    }

    private static void settingsParse() {
        expect("grid 128", 128, HullSettings.parseGrid("128"));
        expect("grid lowest", 64, HullSettings.parseGrid(" 64 "));
        expect("grid highest", 192, HullSettings.parseGrid("192"));
        expect("grid too small", -1, HullSettings.parseGrid("63"));
        expect("grid too large", -1, HullSettings.parseGrid("193"));
        expect("grid not a number", -1, HullSettings.parseGrid("auto"));
        expect("tolerance 2", 2, HullSettings.parseTolerance("2"));
        expect("tolerance 0 refused", -1, HullSettings.parseTolerance("0"));
        expect("tolerance 5 refused", -1, HullSettings.parseTolerance("5"));
        expect("defaults", true, HullSettings.defaults().grid == 128 && HullSettings.defaults().tolerance == 2);
        String voice = read("src/local/pcphone/VoiceService.java");
        expect("config line", true, voice.contains("trimmed.startsWith(\"config hull-\")")
            && body(voice, "private void setHull(").contains("HullSettings.store(this, HullSettings.GRID_KEY, grid)")
            && body(voice, "private void setHull(").contains("HullSettings.store(this, HullSettings.TOLERANCE_KEY, tolerance)"));
        expect("status fields", true, voice.contains("builder.put(\"hull_grid\", hull.grid)") && voice.contains("builder.put(\"hull_tolerance\", hull.tolerance)")
            && voice.contains("builder.put(\"npc_3d_builder\", NpcStage.shared.buildBuilder())"));
        expect("figure-builder accepts hull", true, voice.contains("figure-builder must be views, hull, depth or triposr"));
        String client = read("client/pcphone.js");
        expect("client help names the hull", true, client.contains("figure-builder views|hull|depth|triposr") && client.contains("hull-grid 64..192")
            && client.contains("hull-tolerance 1..4"));
    }

    private static void builderRegistry() {
        expect("hull by name", FigureBuilders.Kind.HULL, FigureBuilders.Kind.of(" Hull "));
        expect("hull code", "hull", FigureBuilders.Kind.HULL.code());
        List<AngledPicture> pictures = new ArrayList<>();
        pictures.add(new AngledPicture(null, 0, 0));
        FigureInput input = FigureInput.pictures(pictures);
        expect("hull makes the hull builder", true, FigureBuilders.create(FigureBuilders.Kind.HULL, null, input, MeshFit.Up.Y, HullSettings.defaults(), DepthSettings.defaults()) instanceof HullBuilder);
        expect("views still the view set", true, FigureBuilders.create(FigureBuilders.Kind.VIEWS, null, input, MeshFit.Up.Y, HullSettings.defaults(), DepthSettings.defaults()) instanceof ViewSetBuilder);
        expect("triposr still reachable", true, FigureBuilders.create(FigureBuilders.Kind.TRIPOSR, null, input, MeshFit.Up.Y, HullSettings.defaults(), DepthSettings.defaults()) instanceof TriposrBuilder);
        expect("a file still goes to the mesh file builder", true, FigureBuilders.create(FigureBuilders.Kind.HULL, null,
            FigureInput.file("a.obj", 1, () -> null), MeshFit.Up.Y, HullSettings.defaults(), DepthSettings.defaults()) instanceof MeshFileBuilder);
        String hull = read("src/local/pcphone/HullBuilder.java");
        expect("the hull builder is a builder that cuts out as the views builder", true, hull.contains("implements FigureBuilder")
            && hull.contains("ViewSetBuilder.cutOut(cutout, picture.source.open())") && hull.contains("cutout.release();"));
        String figures = read("src/local/pcphone/MeshFigures.java");
        expect("drawn at the 3D file's angles and sizes", true, hull.contains("MeshFigures.around(id, mesh, new HullPaint(mesh, views, voxel), plan, progress, fromPercent)")
            && figures.contains("MeshFileBuilder.viewAngles()") && figures.contains("MeshFileBuilder.viewSize(")
            && figures.contains("raster.draw(angles[i][0], angles[i][1], height, width, paint)"));
        expect("logs the hull line", true, hull.contains("\"npc hull grid=%dx%dx%d voxels kept=%d triangles=%d"));
        String stage = read("src/local/pcphone/NpcStage.java");
        expect("the stage builds with the chosen kind and the hull settings", true,
            body(stage, "private void build(FigureInput input, String what, FigureBuilders.Kind kind)")
                .contains("FigureBuilders.create(kind, cutout, input, MeshFit.stored(context), HullSettings.stored(context), DepthSettings.stored(context), plan)")
            && body(stage, "void uploadViews(").contains("kind == null ? FigureBuilders.stored(context) : kind"));
    }

    private static void sheetChoiceRow() {
        String sheet = read("src/local/pcphone/FigureAnglesSheet.java");
        expect("the row and its choices", true, sheet.contains("static final String BUILD_AS = \"Build as\";")
            && sheet.contains("{\"Views\", \"Visual hull\", \"Depth fusion\", \"Brush splats (coming)\"}")
            && sheet.contains("{FigureBuilders.Kind.VIEWS, FigureBuilders.Kind.HULL, FigureBuilders.Kind.DEPTH, null}"));
        String choices = body(sheet, "private static HorizontalScrollView choices(");
        expect("coming choices cannot be picked", true, choices.contains("pill.setEnabled(false);"));
        expect("Build 3D hands on the chosen builder", true, sheet.contains("build.accept(angles, chosen[0]);")
            && sheet.contains("FigureBuilders.Kind[] chosen = {stored};"));
        expect("the row sits in the sheet", true, body(sheet, "static void show(").contains("column.addView(choices(activity, chosen));"));
        String activity = read("src/local/pcphone/ConversationActivity.java");
        expect("the sheet starts at the stored builder and passes the choice on", true,
            activity.contains("FigureAnglesSheet.show(this, thumbs, angles, FigureBuilders.stored(this),")
            && activity.contains("(chosen, kind) -> NpcStage.shared.uploadViews(pictures, chosen, kind)"));
    }

    // Draws the shape straight on from (azimuth, elevation): red where the nearest point is on the front half (z < 0),
    // blue on the back, transparent elsewhere; PPU pixels per unit, the feet near the bottom for level views.
    static HullView render(Shape shape, double azimuth, double elevation) {
        boolean level = Math.abs(elevation) < 0.5;
        int width = PPU;
        int height = level ? (int) (1.1 * PPU) : PPU;
        double offsetX = width / 2.0;
        double offsetY = level ? height - 0.05 * PPU : height / 2.0;
        HullView view = new HullView(new int[width * height], width, height, azimuth, elevation);
        double turn = Math.toRadians(-azimuth);
        double c = Math.cos(turn);
        double s = Math.sin(turn);
        double tilt = Math.toRadians(elevation);
        double cosE = Math.cos(tilt);
        double sinE = Math.sin(tilt);
        for (int py = 0; py < height; py++) {
            for (int px = 0; px < width; px++) {
                double u = (px + 0.5 - offsetX) / PPU;
                double v = (offsetY - (py + 0.5)) / PPU + (level ? 0 : 0.5 * cosE);
                for (double depth = 0.8; depth >= -0.8; depth -= 0.005) {
                    double toward = depth * cosE - v * sinE;
                    double y = v * cosE + depth * sinE;
                    double x = -c * u + s * toward;
                    double z = -s * u - c * toward;
                    if (shape.inside(x, y, z)) {
                        view.argb[py * width + px] = z < 0 ? RED : BLUE;
                        break;
                    }
                }
            }
        }
        return view;
    }

    private static HullView flat(int colour, double azimuth) {
        int size = 200;
        int[] argb = new int[size * size];
        java.util.Arrays.fill(argb, colour);
        HullView view = new HullView(argb, size, size, azimuth, 0);
        view.scale = 200;
        view.offsetX = 100;
        view.offsetY = 200;
        return view;
    }

    private static int[] full(int width, int height) {
        int[] argb = new int[width * height];
        java.util.Arrays.fill(argb, 0xFFFFFFFF);
        return argb;
    }

    private static Mesh sphereMesh(double cx, double cy, double cz, double r) throws Exception {
        HullGrid grid = new HullGrid(64, 0.6);
        float[] field = new float[grid.nx * grid.ny * grid.nz];
        for (int iy = 0; iy < grid.ny; iy++) {
            for (int iz = 0; iz < grid.nz; iz++) {
                for (int ix = 0; ix < grid.nx; ix++) {
                    double dx = grid.x(ix) - cx;
                    double dy = grid.y(iy) - cy;
                    double dz = grid.z(iz) - cz;
                    field[grid.index(ix, iy, iz)] = dx * dx + dy * dy + dz * dz <= r * r ? 1 : 0;
                }
            }
        }
        HullMath.blur(field, grid.nx, grid.ny, grid.nz);
        return HullSurface.extract(field, grid);
    }

    private static double reach(HullGrid grid, int tolerance, double dx, double dz) {
        double far = 0;
        for (double d = 0; d < 0.7; d += grid.voxel / 4) {
            if (keptAt(grid, tolerance, dx * d, 0.5, dz * d)) {
                far = d;
            }
        }
        return far;
    }

    private static boolean keptAt(HullGrid grid, int tolerance, double x, double y, double z) {
        int ix = (int) Math.round(x / grid.voxel + (grid.nx - 1) / 2.0);
        int iy = (int) Math.round(y / grid.voxel + HullGrid.PAD - 0.5);
        int iz = (int) Math.round(z / grid.voxel + (grid.nz - 1) / 2.0);
        if (ix < 0 || iy < 0 || iz < 0 || ix >= grid.nx || iy >= grid.ny || iz >= grid.nz) {
            return false;
        }
        return grid.kept(grid.index(ix, iy, iz), tolerance);
    }

    private static boolean closed(Mesh mesh) {
        Map<Long, Integer> directed = new HashMap<>();
        int[] t = mesh.triangles;
        for (int i = 0; i < t.length; i += 3) {
            for (int k = 0; k < 3; k++) {
                long key = (long) t[i + k] << 32 | t[i + (k + 1) % 3];
                directed.merge(key, 1, Integer::sum);
            }
        }
        for (Map.Entry<Long, Integer> edge : directed.entrySet()) {
            long key = edge.getKey();
            long reverse = (key & 0xFFFFFFFFL) << 32 | key >>> 32;
            if (edge.getValue() != 1 || directed.getOrDefault(reverse, 0) != 1) {
                return false;
            }
        }
        return !directed.isEmpty();
    }

    // IoU of the drawn picture's opaque pixels with the shape's own front silhouette scaled into the same frame.
    private static double silhouetteFit(MeshRaster.Picture picture, Shape shape) {
        HullView truth = render(shape, 0, 0);
        truth.placeByFrame();
        HullView drawn = new HullView(picture.argb, picture.width, picture.height, 0, 0);
        drawn.placeByFrame();
        long both = 0;
        long either = 0;
        for (int py = 0; py < picture.height; py++) {
            for (int px = 0; px < picture.width; px++) {
                double u = (px + 0.5 - drawn.offsetX) / drawn.scale;
                double v = (drawn.offsetY - (py + 0.5)) / drawn.scale;
                int tx = (int) Math.floor(truth.pixelX(u));
                int ty = (int) Math.floor(truth.pixelY(v));
                boolean a = drawn.solidAt(px, py);
                boolean b = truth.solidAt(tx, ty);
                if (a && b) {
                    both++;
                }
                if (a || b) {
                    either++;
                }
            }
        }
        return either == 0 ? 0 : (double) both / either;
    }

    private static int[] channels(int argb) {
        return new int[] {argb >>> 24, (argb >> 16) & 0xFF, (argb >> 8) & 0xFF, argb & 0xFF};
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

    private static void near(String name, double wanted, double actual) {
        near2(name, wanted, actual, 1e-6);
    }

    private static void near2(String name, double wanted, double actual, double within) {
        checks++;
        if (Math.abs(wanted - actual) > within) {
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
