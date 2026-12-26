package local.pcphone;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;

public final class MeshCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        progressFollowsTheMeasuredRun();
        queueBuildsOneAtATimeInTapOrder();
        memoryGateDecides();
        viewsArePickedByTheCameraAngle();
        oneSwitchForEveryFigure();
        gridIsQueriedInSlices();
        surfaceNetsMakeASphere();
        largestPartDropsSpecks();
        uprightTurnsTheTriposrFrame();
        rasterDrawsEveryViewAtOneSize();
        inputIsPreparedAsUpstream();
        meshTravelsInOneMessageEachWay();
        settingsParse();
        buildRunsInItsOwnProcess();
        paneHasTheViewSwitchAndCircles();
        nineButtonsFitThePane();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void progressFollowsTheMeasuredRun() {
        expect("weights add to 100", 100, MeshProgress.Stage.LOAD.weight + MeshProgress.Stage.ENCODE.weight
            + MeshProgress.Stage.GRID.weight + MeshProgress.Stage.SURFACE.weight + MeshProgress.Stage.VIEWS.weight);
        expect("loading 10%", 10, MeshProgress.Stage.LOAD.weight);
        expect("encoder 60%", 60, MeshProgress.Stage.ENCODE.weight);
        expect("grid 25%", 25, MeshProgress.Stage.GRID.weight);
        expect("surface and colours 3%", 3, MeshProgress.Stage.SURFACE.weight);
        expect("views 2%", 2, MeshProgress.Stage.VIEWS.weight);
        expect("start", 0, MeshProgress.percent(MeshProgress.Stage.LOAD, 0));
        expect("encoder starts after loading", 10, MeshProgress.percent(MeshProgress.Stage.ENCODE, 0));
        expect("half the encoder", 40, MeshProgress.percent(MeshProgress.Stage.ENCODE, 0.5));
        expect("grid starts at 70", 70, MeshProgress.percent(MeshProgress.Stage.GRID, 0));
        expect("half the grid", 82, MeshProgress.percent(MeshProgress.Stage.GRID, 0.5));
        expect("surface at 95", 95, MeshProgress.percent(MeshProgress.Stage.SURFACE, 0));
        expect("views at 98", 98, MeshProgress.percent(MeshProgress.Stage.VIEWS, 0));
        expect("all done", 100, MeshProgress.percent(MeshProgress.Stage.VIEWS, 1));
        expect("never past the stage", 70, MeshProgress.percent(MeshProgress.Stage.ENCODE, 3));
        expect("timed: halfway", 0.5, MeshProgress.timed(10000, 20000));
        expect("timed: holds at 95% of the stage", 0.95, MeshProgress.timed(30000, 20000));
        expect("timed: held encoder", 67, MeshProgress.percent(MeshProgress.Stage.ENCODE, MeshProgress.timed(99000, 20000)));
        expect("timed: no estimate, no move", 0.0, MeshProgress.timed(5000, 0));
        expect("labels", "loading", MeshProgress.Stage.LOAD.label);
        expect("labels", "reading photo", MeshProgress.Stage.ENCODE.label);
        expect("labels", "shape", MeshProgress.Stage.GRID.label);
        expect("labels", "finishing", MeshProgress.Stage.SURFACE.label);
        expect("labels", "finishing", MeshProgress.Stage.VIEWS.label);
        expect("thumbnail line", "42% shape", MeshProgress.label(42, MeshProgress.Stage.GRID));
        expect("stage by name", MeshProgress.Stage.GRID, MeshProgress.Stage.named("GRID"));
    }

    private static void queueBuildsOneAtATimeInTapOrder() {
        MeshQueue queue = new MeshQueue();
        expect("first tap queues", true, queue.request(3));
        expect("second tap queues", true, queue.request(1));
        expect("a tap on a queued one does nothing", false, queue.request(3));
        expect("first tapped goes first", 3L, queue.next().id);
        queue.start(3);
        expect("one build at a time", null, queue.next());
        expect("the other waits", 1, queue.waitingCount());
        expect("a tap on the building one does nothing", false, queue.request(3));
        expect("progress logs a new stage", true, queue.progress(3, 12, MeshProgress.Stage.ENCODE));
        expect("same stage is not new", false, queue.progress(3, 20, MeshProgress.Stage.ENCODE));
        expect("progress never goes back", 20, queue.get(3).percent);
        queue.progress(3, 5, MeshProgress.Stage.ENCODE);
        expect("progress never goes back (late tick)", 20, queue.get(3).percent);
        queue.ready(3);
        expect("ready is counted", 1, queue.readyCount());
        expect("a tap on a ready one does nothing (no toggle)", false, queue.request(3));
        expect("ready stays ready", MeshQueue.State.READY, queue.stateOf(3));
        expect("next after ready", 1L, queue.next().id);
        queue.waitForMemory(1);
        expect("waiting for memory stays next", 1L, queue.next().id);
        queue.start(1);
        queue.failed(1, "memory low");
        expect("failed", MeshQueue.State.FAILED, queue.stateOf(1));
        expect("failed is not retried by itself", null, queue.next());
        expect("a tap on a failed one retries", true, queue.request(1));
        expect("retry goes to the end of the queue", MeshQueue.State.QUEUED, queue.stateOf(1));
        queue.request(7);
        queue.start(1);
        expect("removing the building one stops its build", true, queue.remove(1));
        expect("removing a queued one stops nothing", false, queue.remove(7));
        queue.request(8);
        queue.request(9);
        queue.start(8);
        expect("keepOnly stops the running build of a figure that went", Long.valueOf(8), queue.keepOnly(Arrays.asList(3L, 9L)));
        expect("keepOnly keeps the others", Arrays.asList(3L, 9L), queue.ids());
        expect("eraser: nothing left", null, queue.keepOnly(Collections.<Long>emptyList()));
        expect("eraser: queue empty", 0, queue.ids().size());
        expect("eraser: nothing ready", 0, queue.readyCount());
    }

    private static void memoryGateDecides() {
        expect("start minimum about 2.2 GB", 2200L, MeshMemoryGate.DEFAULT_START_MB);
        expect("starts with enough", true, MeshMemoryGate.mayStart(2300, 2200));
        expect("starts exactly at the minimum", true, MeshMemoryGate.mayStart(2200, 2200));
        expect("waits below the minimum", false, MeshMemoryGate.mayStart(1950, 2200));
        expect("aborts under 600 MB", true, MeshMemoryGate.mustAbort(599));
        expect("keeps going at 600 MB", false, MeshMemoryGate.mustAbort(600));
        expect("a critical trim warning does not stop a build", false, MeshMemoryGate.mustAbortOnTrim(15));
        expect("no trim level stops a build", false, MeshMemoryGate.mustAbortOnTrim(80));
        expect("keeps going on a moderate trim", false, MeshMemoryGate.mustAbortOnTrim(5));
        expect("keeps going on a low trim", false, MeshMemoryGate.mustAbortOnTrim(10));
    }

    private static void viewsArePickedByTheCameraAngle() {
        expect("24 views", 24, MeshViews.COUNT);
        expect("15 degrees apart", 15.0, MeshViews.STEP_DEGREES);
        expect("front keeps the photo", true, MeshViews.showsPhoto(0));
        expect("15 degrees keeps the photo", true, MeshViews.showsPhoto(15));
        expect("345 degrees keeps the photo", true, MeshViews.showsPhoto(345));
        expect("30 degrees is drawn", false, MeshViews.showsPhoto(30));
        expect("the back is drawn", false, MeshViews.showsPhoto(180));
        expect("21 drawn views", 21, MeshViews.drawnCount());
        java.util.List<NpcFigure.View> views = new java.util.ArrayList<>();
        for (int i = 0; i < MeshViews.COUNT; i++) {
            views.add(new NpcFigure.View(MeshViews.angle(i), null));
        }
        NpcFigure figure = new NpcFigure(1, views);
        expect("straight on: front", 0.0, figure.facing(0).angleDegrees);
        expect("7 degrees: front", 0.0, figure.facing(7).angleDegrees);
        expect("8 degrees: next view", 15.0, figure.facing(8).angleDegrees);
        expect("behind", 180.0, figure.facing(181).angleDegrees);
        expect("just left of front wraps", 345.0, figure.facing(-14).angleDegrees);
        expect("past a full turn", 90.0, figure.facing(450).angleDegrees);
        expect("358 is the front", 0.0, figure.facing(358).angleDegrees);
        String stage = read("src/local/pcphone/NpcStage.java");
        expect("GL path picks through the switch", true, stage.contains("NpcMeshes.shared.shown(id, one.figure).facing(NpcMath.azimuthDegrees(feet, camera) - one.frontAzimuth)"));
        expect("CPU path picks through the switch", true, stage.contains("NpcMeshes.shared.shown(id, one.figure).facing(angle)"));
        expect("GL path asks the stage", true, read("src/local/pcphone/ArVision.java").contains("NpcStage.shared.pictureFor(id, feet, cameraAt)"));
    }

    private static void oneSwitchForEveryFigure() {
        NpcFigure flatA = new NpcFigure(1, Collections.singletonList(new NpcFigure.View(0, null)));
        NpcFigure turnedA = new NpcFigure(1, Arrays.asList(new NpcFigure.View(0, null), new NpcFigure.View(180, null)));
        NpcFigure flatB = new NpcFigure(2, Collections.singletonList(new NpcFigure.View(0, null)));
        expect("3D view: a figure with 3D shows its views", turnedA, MeshViews.shown(true, turnedA, flatA));
        expect("3D view: a figure without 3D stays flat", flatB, MeshViews.shown(true, null, flatB));
        expect("2D view: a figure with 3D shows its cut-out", flatA, MeshViews.shown(false, turnedA, flatA));
        expect("2D view: a figure without 3D stays flat", flatB, MeshViews.shown(false, null, flatB));
        String meshes = read("src/local/pcphone/NpcMeshes.java");
        expect("one switch for all figures", true, body(meshes, "boolean toggleView()").contains("view3d = !view3d;"));
        expect("switch only while a figure has 3D", true, body(meshes, "boolean toggleView()").contains("if (turned.isEmpty())"));
        expect("switch logged", true, body(meshes, "boolean toggleView()").contains("AppLog.info(\"mesh view \" + viewCode())"));
        expect("3D view by default", true, meshes.contains("private volatile boolean view3d = true;"));
        expect("switching frees nothing", false, body(meshes, "boolean toggleView()").contains("turned.remove") || body(meshes, "boolean toggleView()").contains("clear()"));
        expect("the mesh is dropped once its views are drawn", false, meshes.contains("Map<Long, Mesh>"));
        expect("figures that went take their views", true, body(meshes, "void keepOnly(").contains("turned.keySet().retainAll(ids)"));
        expect("stage passes its figures on every change", true, body(read("src/local/pcphone/NpcStage.java"), "private void changed()").contains("NpcMeshes.shared.keepOnly(figureIds())"));
        expect("log lines", true, meshes.contains("\"mesh queued id=\"") && meshes.contains("\"mesh start id=\"") && meshes.contains("\"mesh stage id=\"")
            && meshes.contains("mesh done id=%d s=%.1f verts=%d peak_mb=%d") && meshes.contains("\"mesh failed id=\"") && meshes.contains("\"mesh 360 id=\""));
        String voice = read("src/local/pcphone/VoiceService.java");
        expect("status fields", true, voice.contains("\"npc_360\"") && voice.contains("\"npc_view\"") && voice.contains("\"mesh_queue\"") && voice.contains("\"mesh_building\""));
    }

    private static void gridIsQueriedInSlices() {
        expect("grid 128: four planes a slice", 4, MeshGrid.planesPerSlice(128));
        expect("grid 128: 32 slices", 32, MeshGrid.slices(128));
        expect("grid 192: one plane a slice", 1, MeshGrid.planesPerSlice(192));
        expect("grid 192: 192 slices", 192, MeshGrid.slices(192));
        expect("grid 256: one plane a slice", 1, MeshGrid.planesPerSlice(256));
        expect("a slice stays within the limit", true, MeshGrid.slicePoints(128, 0, 4).length / 3 <= MeshGrid.MAX_POINTS);
        expect("ends at -R", -MeshGrid.RADIUS, MeshGrid.coordinate(0, 128));
        expect("ends at +R", MeshGrid.RADIUS, MeshGrid.coordinate(127, 128));
        int n = 6;
        float[] all = MeshGrid.slicePoints(n, 0, n);
        float[] later = MeshGrid.slicePoints(n, 2, 3);
        expect("slices follow the grid order", true, Arrays.equals(Arrays.copyOfRange(all, 2 * n * n * 3, 5 * n * n * 3), later));
        float[] last = MeshGrid.slicePoints(n, 4, 3);
        expect("the last slice is clipped to the grid", 2 * n * n * 3, last.length);
        int at = SurfaceNets.index(n, 1, 2, 3) * 3;
        expect("x is the plane", MeshGrid.coordinate(1, n), all[at]);
        expect("y the row", MeshGrid.coordinate(2, n), all[at + 1]);
        expect("z the column", MeshGrid.coordinate(3, n), all[at + 2]);
    }

    private static float[] sphere(int n, float radius) {
        float[] density = new float[n * n * n];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                for (int k = 0; k < n; k++) {
                    float x = MeshGrid.coordinate(i, n);
                    float y = MeshGrid.coordinate(j, n);
                    float z = MeshGrid.coordinate(k, n);
                    density[SurfaceNets.index(n, i, j, k)] = 50 * (radius - (float) Math.sqrt(x * x + y * y + z * z)) + SurfaceNets.TRIPOSR_LEVEL;
                }
            }
        }
        return density;
    }

    private static void surfaceNetsMakeASphere() {
        int n = 32;
        float radius = 0.5f;
        Mesh mesh = SurfaceNets.extract(sphere(n, radius), n, SurfaceNets.TRIPOSR_LEVEL, MeshGrid.RADIUS);
        expect("a surface came out", true, mesh.vertexCount() > 500 && mesh.triangleCount() > 1000);
        double worst = 0;
        for (int i = 0; i < mesh.positions.length; i += 3) {
            double r = Math.sqrt(mesh.positions[i] * mesh.positions[i] + mesh.positions[i + 1] * mesh.positions[i + 1] + mesh.positions[i + 2] * mesh.positions[i + 2]);
            worst = Math.max(worst, Math.abs(r - radius));
        }
        expect("every vertex on the sphere (within a cell)", true, worst < 2 * MeshGrid.RADIUS / (n - 1));
        double volume = 0;
        int outward = 0;
        float[] p = mesh.positions;
        for (int t = 0; t < mesh.triangles.length; t += 3) {
            int a = mesh.triangles[t] * 3;
            int b = mesh.triangles[t + 1] * 3;
            int c = mesh.triangles[t + 2] * 3;
            double cx = p[b + 1] * p[c + 2] - p[b + 2] * p[c + 1];
            double cy = p[b + 2] * p[c] - p[b] * p[c + 2];
            double cz = p[b] * p[c + 1] - p[b + 1] * p[c];
            volume += (p[a] * cx + p[a + 1] * cy + p[a + 2] * cz) / 6;
            double ux = p[b] - p[a];
            double uy = p[b + 1] - p[a + 1];
            double uz = p[b + 2] - p[a + 2];
            double vx = p[c] - p[a];
            double vy = p[c + 1] - p[a + 1];
            double vz = p[c + 2] - p[a + 2];
            double nx = uy * vz - uz * vy;
            double ny = uz * vx - ux * vz;
            double nz = ux * vy - uy * vx;
            if (nx * (p[a] + p[b] + p[c]) + ny * (p[a + 1] + p[b + 1] + p[c + 1]) + nz * (p[a + 2] + p[b + 2] + p[c + 2]) > 0) {
                outward++;
            }
        }
        double expected = 4.0 / 3 * Math.PI * radius * radius * radius;
        expect("encloses the sphere's volume (within 5%)", true, Math.abs(Math.abs(volume) - expected) / expected < 0.05);
        int triangles = mesh.triangleCount();
        expect("every triangle wound the same way", true, outward == triangles || outward == 0);
        expect("closed: every edge shared by two triangles", true, closed(mesh));
        float[] empty = new float[n * n * n];
        expect("nothing inside: no surface", 0, SurfaceNets.extract(empty, n, SurfaceNets.TRIPOSR_LEVEL, MeshGrid.RADIUS).vertexCount());
    }

    private static boolean closed(Mesh mesh) {
        java.util.Map<Long, Integer> edges = new java.util.HashMap<>();
        for (int t = 0; t < mesh.triangles.length; t += 3) {
            for (int e = 0; e < 3; e++) {
                long a = mesh.triangles[t + e];
                long b = mesh.triangles[t + (e + 1) % 3];
                long key = Math.min(a, b) * 1_000_000L + Math.max(a, b);
                edges.merge(key, 1, Integer::sum);
            }
        }
        for (int count : edges.values()) {
            if (count != 2) {
                return false;
            }
        }
        return true;
    }

    private static void largestPartDropsSpecks() {
        int n = 32;
        float[] density = sphere(n, 0.5f);
        density[SurfaceNets.index(n, 2, 2, 2)] = 100;
        Mesh both = SurfaceNets.extract(density, n, SurfaceNets.TRIPOSR_LEVEL, MeshGrid.RADIUS);
        Mesh kept = both.largestPart();
        expect("the speck made its own vertices", true, both.vertexCount() > kept.vertexCount());
        expect("the sphere stays whole", SurfaceNets.extract(sphere(n, 0.5f), n, SurfaceNets.TRIPOSR_LEVEL, MeshGrid.RADIUS).vertexCount(), kept.vertexCount());
        int highest = 0;
        for (int index : kept.triangles) {
            highest = Math.max(highest, index);
        }
        expect("renumbered within range", true, highest < kept.vertexCount());
        Mesh coloured = new Mesh(new float[] {0, 0, 0, 1, 0, 0, 0, 1, 0, 5, 5, 5}, new float[] {1, 0, 0, 0, 1, 0, 0, 0, 1, 1, 1, 1}, new int[] {0, 1, 2});
        Mesh alone = coloured.largestPart();
        expect("colours follow their vertices", true, Arrays.equals(new float[] {1, 0, 0, 0, 1, 0, 0, 0, 1}, alone.colours));
    }

    private static void uprightTurnsTheTriposrFrame() {
        Mesh raw = new Mesh(new float[] {1, 2, 3}, new float[0], new int[0]);
        expect("x' = -y, y' = z, z' = -x", true, Arrays.equals(new float[] {-2, 3, -1}, raw.upright().positions));
        Mesh facing = new Mesh(new float[] {1, 0, 0}, new float[0], new int[0]);
        expect("TripoSR's front (+x) faces -z", -1f, facing.upright().positions[2]);
        Mesh up = new Mesh(new float[] {0, 0, 1}, new float[0], new int[0]);
        expect("TripoSR's up (+z) is +y", 1f, up.upright().positions[1]);
    }

    // A tall box, red at its front (-z, where an upright figure faces) and blue at its back.
    private static Mesh box() {
        float[] p = {
            -0.2f, 0, -0.1f, 0.2f, 0, -0.1f, 0.2f, 1, -0.1f, -0.2f, 1, -0.1f,
            -0.2f, 0, 0.1f, 0.2f, 0, 0.1f, 0.2f, 1, 0.1f, -0.2f, 1, 0.1f
        };
        float[] c = {1, 0, 0, 1, 0, 0, 1, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 1, 0, 0, 1, 0, 0, 1};
        int[] t = {0, 1, 2, 0, 2, 3, 4, 6, 5, 4, 7, 6, 0, 4, 5, 0, 5, 1, 3, 2, 6, 3, 6, 7, 0, 3, 7, 0, 7, 4, 1, 5, 6, 1, 6, 2};
        return new Mesh(p, c, t);
    }

    private static void rasterDrawsEveryViewAtOneSize() {
        MeshRaster raster = new MeshRaster(box());
        MeshRaster.Picture front = raster.draw(0, 100);
        MeshRaster.Picture back = raster.draw(180, 100);
        MeshRaster.Picture side = raster.draw(90, 100);
        expect("height as asked", 100, front.height);
        expect("one width for every angle", true, front.width == back.width && back.width == side.width);
        expect("width spans the widest turn", raster.widthFor(100), front.width);
        int centre = 50 * front.width + front.width / 2;
        expect("front view shows the front (red)", true, red(front.argb[centre]) > 128 && blue(front.argb[centre]) < 30);
        expect("back view shows the back (blue)", true, blue(back.argb[centre]) > 128 && red(back.argb[centre]) < 30);
        expect("opaque where the figure is", 255, front.argb[centre] >>> 24);
        expect("transparent around it", 0, front.argb[50 * front.width] >>> 24);
        expect("the box is narrower seen from the side", true, opaqueInRow(side, 50) < opaqueInRow(front, 50));
        expect("feet at the bottom row", true, opaqueInRow(front, 99) > 0);
        expect("head at the top row", true, opaqueInRow(front, 0) > 0);
        Mesh asymmetric = new Mesh(new float[] {
            0.1f, 0, -0.1f, 0.3f, 0, -0.1f, 0.3f, 1, -0.1f, 0.1f, 1, -0.1f,
            -0.3f, 0, -0.1f, -0.1f, 0, -0.1f, -0.1f, 1, -0.1f, -0.3f, 1, -0.1f
        }, new float[] {0, 1, 0, 0, 1, 0, 0, 1, 0, 0, 1, 0, 1, 0, 0, 1, 0, 0, 1, 0, 0, 1, 0, 0}, new int[] {0, 1, 2, 0, 2, 3, 4, 5, 6, 4, 6, 7});
        MeshRaster.Picture seen = new MeshRaster(asymmetric).draw(0, 100);
        int row = 50 * seen.width;
        expect("seen from the front, +x (the right hand of a figure facing -z) shows at the picture's left, as in a photo", true,
            green(seen.argb[row + 2]) > 100 && red(seen.argb[row + seen.width - 3]) > 100);
    }

    private static int opaqueInRow(MeshRaster.Picture picture, int row) {
        int found = 0;
        for (int x = 0; x < picture.width; x++) {
            if ((picture.argb[row * picture.width + x] >>> 24) > 128) {
                found++;
            }
        }
        return found;
    }

    private static int red(int argb) {
        return (argb >> 16) & 0xFF;
    }

    private static int green(int argb) {
        return (argb >> 8) & 0xFF;
    }

    private static int blue(int argb) {
        return argb & 0xFF;
    }

    private static void inputIsPreparedAsUpstream() {
        int width = 40;
        int height = 100;
        int[] argb = new int[width * height];
        for (int y = 10; y < 90; y++) {
            for (int x = 10; x < 30; x++) {
                argb[y * width + x] = 0xFFFF0000;
            }
        }
        byte[] rgb = TriposrInput.fromCutout(argb, width, height);
        int size = TriposrInput.SIZE;
        expect("512 x 512 x 3", size * size * 3, rgb.length);
        int corner = 0;
        expect("background is mid grey", 128, rgb[corner] & 0xFF);
        int centre = (size / 2 * size + size / 2) * 3;
        expect("the figure keeps its colour (red)", 255, rgb[centre] & 0xFF);
        expect("the figure keeps its colour (no green)", 0, rgb[centre + 1] & 0xFF);
        int top = -1;
        for (int y = 0; y < size && top < 0; y++) {
            if ((rgb[(y * size + size / 2) * 3 + 1] & 0xFF) < 64) {
                top = y;
            }
        }
        expect("the figure fills 85% of the side (top margin 7.5%)", true, Math.abs(top - size * 0.075) <= 2);
        expect("nothing visible: no input", null, TriposrInput.fromCutout(new int[16], 4, 4));
        float[] chw = TriposrInput.floats(rgb);
        expect("channels first, red plane", 1f, chw[size * size / 2 + size / 2]);
        expect("channels first, green plane", 0f, chw[size * size + size * size / 2 + size / 2]);
        expect("from 0 to 1", 128 / 255f, chw[0]);
    }

    private static void meshTravelsInOneMessageEachWay() {
        byte[] input = new byte[TriposrInput.SIZE * TriposrInput.SIZE * 3];
        for (int i = 0; i < input.length; i++) {
            input[i] = (byte) (i * 31 + 7);
        }
        ByteBuffer picture = ByteBuffer.allocateDirect(input.length);
        MeshWire.putInput(picture, input);
        picture.flip();
        expect("picture back byte for byte", true, Arrays.equals(input, MeshWire.takeInput(picture, input.length)));
        expect("a picture longer than its region is refused", true, refused(() -> MeshWire.takeInput(ByteBuffer.allocate(4), 5)));

        int vertices = 70001;
        float[] positions = new float[vertices * 3];
        float[] colours = new float[vertices * 3];
        int[] triangles = new int[vertices * 6];
        for (int i = 0; i < positions.length; i++) {
            positions[i] = i * 0.001f - 50f;
            colours[i] = (i % 256) / 255f;
        }
        for (int i = 0; i < triangles.length; i++) {
            triangles[i] = (i * 7919) % vertices;
        }
        positions[1] = Float.NaN;
        positions[2] = -0f;
        Mesh mesh = new Mesh(positions, colours, triangles);
        int size = MeshWire.meshBytes(mesh);
        expect("mesh size", 12 + 4 * (positions.length + colours.length + triangles.length), size);
        ByteBuffer region = ByteBuffer.allocateDirect(size);
        MeshWire.putMesh(region, mesh);
        expect("mesh fills its region exactly", size, region.position());
        region.flip();
        Mesh back = MeshWire.takeMesh(region);
        expect("positions back bit for bit", true, Arrays.equals(positions, back.positions));
        expect("colours back bit for bit", true, Arrays.equals(colours, back.colours));
        expect("triangles back", true, Arrays.equals(triangles, back.triangles));
        Mesh plain = new Mesh(new float[] {1, 2, 3}, new float[0], new int[] {0, 0, 0});
        ByteBuffer small = ByteBuffer.allocate(MeshWire.meshBytes(plain));
        MeshWire.putMesh(small, plain);
        small.flip();
        expect("a mesh without colours", 0, MeshWire.takeMesh(small).colours.length);
        ByteBuffer cut = ByteBuffer.allocate(size - 4);
        region.rewind();
        region.limit(size - 4);
        cut.put(region);
        cut.flip();
        expect("a cut mesh is refused", true, refused(() -> MeshWire.takeMesh(cut)));

        String wire = read("src/local/pcphone/MeshWire.java");
        String meshes = read("src/local/pcphone/NpcMeshes.java");
        String service = read("src/local/pcphone/MeshService.java");
        String memory = read("src/local/pcphone/MeshMemory.java");
        expect("no burst of picture parts", false, wire.contains("IMAGE_PART") || meshes.contains("IMAGE_PART") || service.contains("IMAGE_PART"));
        expect("no burst of mesh parts", false, wire.contains("MESH_PART") || meshes.contains("MESH_PART") || service.contains("MESH_PART"));
        String connected = body(meshes, "public void onServiceConnected");
        expect("one BUILD message with the picture region", true, connected.contains("order.putParcelable(MeshWire.MEMORY, picture)")
            && connected.contains("sendTo(service, MeshWire.BUILD, order)") && !connected.contains("for ("));
        expect("picture region closed on every path", true, connected.contains("} finally {\n                MeshMemory.close(picture);"));
        expect("send failures by class", true, body(meshes, "static String sendFailure").contains("problem instanceof DeadObjectException ? \"build process gone\"")
            && body(meshes, "static String sendFailure").contains("\"mesh send failed: \" + problem.getClass().getSimpleName()"));
        expect("build process gone only when dead", 1, count(meshes, "? \"build process gone\""));
        expect("no other build process gone", 2, count(meshes, "build process gone"));
        expect("android older than 8.1 told plainly", true, body(meshes, "private void connect").contains("if (!MeshMemory.supported())"));
        String received = body(meshes, "private boolean receive(Message message)");
        expect("app closes the mesh region on every path", true, received.contains("} finally {\n            MeshMemory.close(memory);"));
        String sent = body(service, "private void sendMesh");
        expect("one DONE message with the mesh region", true, sent.contains("done.putParcelable(MeshWire.MEMORY, memory)") && !sent.contains("for ("));
        expect("service closes the mesh region on every path", true, sent.contains("} finally {\n            MeshMemory.close(memory);"));
        String got = body(service, "private boolean receive(Message message)");
        expect("service closes the picture region on every path", true, got.contains("} finally {\n                MeshMemory.close(memory);"));
        expect("service logs send failures by class", true, body(service, "private void send(int what").contains("\"mesh send failed: \" + notSent.getClass().getSimpleName()"));
        expect("writer closes its region when filling fails", true, body(memory, "static SharedMemory write").contains("memory.close();\n            throw problem;"));
        expect("writer unmaps", true, body(memory, "static SharedMemory write").contains("SharedMemory.unmap(mapped)"));
        String reading = body(memory, "static <T> T read");
        expect("reader unmaps and always closes", true, reading.contains("SharedMemory.unmap(mapped)") && reading.contains("} finally {\n            memory.close();"));
        expect("nothing to disk", false, memory.contains("java.io.File") || memory.contains("FileOutputStream"));
    }

    private static boolean refused(Runnable action) {
        try {
            action.run();
            return false;
        } catch (IllegalArgumentException expected) {
            return true;
        }
    }

    private static int count(String text, String part) {
        int found = 0;
        for (int at = text.indexOf(part); at >= 0; at = text.indexOf(part, at + 1)) {
            found++;
        }
        return found;
    }

    private static void settingsParse() {
        expect("grid auto", MeshSettings.GRID_AUTO, MeshSettings.parseGrid("auto"));
        expect("grid 192", 192, MeshSettings.parseGrid("192"));
        expect("grid too small", -1, MeshSettings.parseGrid("16"));
        expect("grid too big", -1, MeshSettings.parseGrid("512"));
        expect("grid nonsense", -1, MeshSettings.parseGrid("big"));
        expect("auto with AR: 128", 128, MeshSettings.gridFor(MeshSettings.GRID_AUTO, true));
        expect("auto without AR: 192", 192, MeshSettings.gridFor(MeshSettings.GRID_AUTO, false));
        expect("a set grid wins", 96, MeshSettings.gridFor(96, true));
        expect("threads default 2", 2, MeshSettings.THREADS_DEFAULT);
        expect("threads 3", 3, MeshSettings.parseThreads("3"));
        expect("threads 0 refused", -1, MeshSettings.parseThreads("0"));
        expect("threads 8 refused", -1, MeshSettings.parseThreads("8"));
        expect("min MB 1800", 1800L, MeshSettings.parseMinMb("1800"));
        expect("min MB too low", -1L, MeshSettings.parseMinMb("100"));
        expect("default model folder", "/sdcard/models/triposr/onnx-fernandotonon", MeshSettings.DEFAULT_MODEL_FOLDER);
        expect("no folder readable: none", null, MeshSettings.firstReadable(new java.io.File("/nonexistent/a"), null));
        String voice = read("src/local/pcphone/VoiceService.java");
        expect("config keys", true, voice.contains("case \"grid\":") && voice.contains("case \"threads\":") && voice.contains("case \"min-mb\":") && voice.contains("case \"model\":")
            && voice.contains("trimmed.startsWith(\"config mesh-\")"));
    }

    private static void buildRunsInItsOwnProcess() {
        String manifest = read("AndroidManifest.xml");
        expect("service in its own process", true, manifest.contains("android:name=\".MeshService\"") && manifest.contains("android:process=\":mesh\""));
        expect("short foreground service", true, manifest.contains("android:foregroundServiceType=\"shortService\""));
        expect("still no storage permission", false, manifest.contains("READ_EXTERNAL_STORAGE") || manifest.contains("MANAGE_EXTERNAL_STORAGE"));
        String mesh = read("src/local/pcphone/MeshService.java");
        expect("aborts on low memory", true, mesh.contains("MeshMemoryGate.mustAbort(available)"));
        expect("trim warnings are only logged", true, mesh.contains("mesh trim \" + level + \" ignored"));
        expect("ends its process after each build", true, body(mesh, "private void end()").contains("Process.killProcess(Process.myPid())"));
        expect("lower thread priority", true, mesh.contains("Process.THREAD_PRIORITY_BACKGROUND"));
        expect("time limit handled", true, mesh.contains("public void onTimeout(int startId)"));
        String model = read("src/local/pcphone/TriposrModel.java");
        int encoderClosed = model.indexOf("progress.stage(MeshProgress.Stage.GRID, 0);");
        expect("encoder session closed before the grid (try-with-resources ends first)", true, encoderClosed > model.indexOf("OrtSession encoder =") && model.indexOf("OrtSession decoder =") > encoderClosed);
        expect("grid in slices", true, model.contains("MeshGrid.slicePoints(grid, first, planes)"));
        String app = read("src/local/pcphone/PcPhoneApplication.java");
        expect("build process skips the app's start-up", true, app.indexOf("MeshService.inBuildProcess(this)") < app.indexOf("AppLog.open(this)"));
        String build = read("build-phone.sh") + read("build.sh");
        expect("the model is never bundled", false, build.contains("triposr"));
        String licenses = read("src/local/pcphone/Licenses.java");
        expect("TripoSR license listed", true, licenses.contains("\"triposr.txt\""));
        expect("TripoSR license text", true, read("licenses/triposr.txt").contains("MIT License"));
    }

    private static void paneHasTheViewSwitchAndCircles() {
        String page = read("src/local/pcphone/ConversationActivity.java");
        String pane = body(page, "private View cameraPane()");
        expect("360 view button after the figure button", true, pane.indexOf("buttons.addButton(meshViewButton())") > pane.indexOf("buttons.addButton(npcButton)"));
        expect("360 view button before full screen", true, pane.indexOf("buttons.addButton(meshViewButton())") < pane.indexOf("buttons.addButton(fullscreenButton)"));
        String look = body(page, "private void showMeshViewButton()");
        expect("greyed out and not tappable until a figure has 3D", true, look.contains("boolean usable = meshes.readyCount() > 0;")
            && look.contains("setEnabled(usable)") && look.contains("DISABLED_ALPHA"));
        expect("never hidden", false, look.contains("setVisibility"));
        expect("yellow while 3D shows", true, look.contains("paneButtonLook(on)"));
        expect("the button turns with the phone like the others (every child of the column turns)", true,
            page.contains("paneButtons.getChildAt(i).animate().rotation(iconsTurned)"));
        expect("refreshed with the tray", true, body(page, "private void showNpcTray()").contains("showMeshViewButton();")
            && body(page, "private void showNpcTray()").contains("showMeshBadges();"));
        String thumb = body(page, "private void addMeshBadge(");
        expect("360 circle at the top left", true, thumb.contains("Gravity.TOP | Gravity.START"));
        expect("same size as the X", true, thumb.contains("dp(22), dp(22)") && body(page, "private View npcThumb(").contains("dp(22), dp(22), Gravity.TOP | Gravity.END"));
        String tap = body(page, "private void meshTap(");
        expect("a finished figure's circle builds nothing again", true, tap.indexOf("MeshQueue.State.READY") < tap.indexOf("meshes.request("));
        expect("no model: a short note instead", true, tap.contains("meshes.missingText()"));
        String badges = body(page, "private void showMeshBadges()");
        expect("waiting and memory lines", true, badges.contains("MESH_WAITING_TEXT") && badges.contains("MESH_MEMORY_TEXT") && badges.contains("MESH_FAILED_TEXT"));
        expect("stage line under the bar", true, badges.contains("MeshProgress.label(entry.percent, entry.stage)"));
        expect("listens to the builds", true, body(page, "protected void onResume()").contains("NpcMeshes.shared.listen(npcChanged)")
            && body(page, "protected void onPause()").contains("NpcMeshes.shared.unlisten(npcChanged)"));
    }

    private static void nineButtonsFitThePane() {
        expect("half-page pane (370 dp): nine buttons shrink to 36 dp", 36, PaneFoldRule.buttonSize(370, 9, 44, 36, 4));
        expect("half-page pane: one column", 1, PaneFoldRule.columns(9, PaneFoldRule.rows(370, 9, PaneFoldRule.buttonSize(370, 9, 44, 36, 4), 4)));
        expect("full screen: full size", 44, PaneFoldRule.buttonSize(850, 9, 44, 36, 4));
        expect("full screen: one column", 1, PaneFoldRule.columns(9, PaneFoldRule.rows(850, 9, 44, 4)));
        expect("no figure yet (eraser hidden): eight fit at 41 dp", 41, PaneFoldRule.buttonSize(370, 8, 44, 36, 4));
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

    private static void expect(String what, Object wanted, Object got) {
        checks++;
        boolean same = wanted == null ? got == null : wanted.equals(got);
        if (!same) {
            failures++;
            System.out.println("FAILED " + what + ": wanted " + wanted + ", got " + got);
        }
    }
}
