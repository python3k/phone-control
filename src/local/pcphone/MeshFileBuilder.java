package local.pcphone;

import java.io.IOException;
import java.io.InputStream;
import java.util.function.IntUnaryOperator;

// The FigureBuilder for one 3D file (OBJ, PLY or GLB, through the 3D+ button's long press): the mesh is read (MeshFiles),
// turned upright, centred and scaled (MeshFit), then drawn on the processor (MeshRaster) all around: every
// AZIMUTH_STEP degrees at each of ELEVATIONS, the level front first. The views share one size, as tall as fits
// VIEWS_BUDGET_BYTES (at most MAX_HEIGHT_PX), so the result is a normal 3D figure that ViewBlend shows from any
// direction. The plan (MeshPlan) says whether the mesh is kept for the live drawing and whether the views wait until
// they are needed (MeshFigures); otherwise the mesh is dropped once they are drawn. A Gaussian splat PLY becomes a splat
// figure the same way (SplatMath.fit with the file's own up axis or figure-file-up, SplatFigures). A textured GLB keeps
// its pictures (FigureTextures, at the 3D texture size setting) for its views and its live drawing. A rigged GLB (a skin)
// whose mesh is kept for the live drawing is also handed over whole (rigged), so the stage can animate it (NpcActor).
final class MeshFileBuilder implements FigureBuilder {

    static final double[] ELEVATIONS = {0, -15, 30, 60};
    static final double AZIMUTH_STEP = 15;
    static final int MAX_HEIGHT_PX = 512;
    static final int MIN_HEIGHT_PX = 64;
    static final int MAX_WIDTH_PX = 1024;
    static final long VIEWS_BUDGET_BYTES = 48L << 20;
    static final int READ_PERCENT = 20;

    private final MeshFit.Up up;
    private final MeshPlan plan;
    private volatile int triangles;
    private volatile int splats;
    private volatile GlbModel rigged;
    private long readMs;

    MeshFileBuilder(MeshFit.Up up) {
        this(up, MeshPlan.PICTURES_ONLY);
    }

    MeshFileBuilder(MeshFit.Up up, MeshPlan plan) {
        this.up = up;
        this.plan = plan;
    }

    // The triangles of the mesh read, once it is read.
    int triangles() {
        return triangles;
    }

    // The rigged GLB read, once built, when its mesh is kept for the live drawing; else null.
    GlbModel rigged() {
        return rigged;
    }

    // The splats of a splat file read, once it is read; 0 for a mesh.
    int splats() {
        return splats;
    }

    @Override
    public NpcFigure build(long id, FigureInput input, Progress progress) throws Exception {
        if (!input.isFile()) {
            throw new IOException("no 3D file");
        }
        MeshFiles.Result read;
        long size = input.fileBytes;
        long started = System.nanoTime();
        try (InputStream stream = input.file.open()) {
            read = MeshFiles.read(stream, input.fileName, size, bytes -> {
                if (progress.cancelled()) {
                    throw new IOException("cancelled");
                }
                if (size > 0) {
                    progress.at((int) Math.min(READ_PERCENT, bytes * READ_PERCENT / size), 100);
                }
            });
        }
        readMs = (System.nanoTime() - started) / 1_000_000;
        if (read.splats != null) {
            return splatFigure(id, read, progress);
        }
        triangles = read.mesh.triangleCount();
        AppLog.info("npc mesh file read id=" + id + " format=" + read.format.name().toLowerCase(java.util.Locale.ROOT)
            + " vertices=" + read.mesh.vertexCount() + " triangles=" + triangles + " colours=" + (read.mesh.colours.length > 0)
            + (read.glb != null ? " materials=" + read.glb.materials.size() + " groups=" + read.mesh.groupCount() : ""));
        if (read.textureIgnored) {
            AppLog.info("npc mesh file: texture ignored (OBJ textures are not supported yet), vertex colours or grey used");
        }
        Mesh fitted = MeshFit.fit(read.mesh, up);
        if (read.glb != null) {
            return glbFigure(id, read.glb, fitted, progress);
        }
        read = null;
        MeshFigures.Made made = MeshFigures.around(id, fitted, null, plan, progress, READ_PERCENT);
        AppLog.info("npc mesh file views id=" + id + " views=" + made.viewsDrawn + " size=" + made.width + "x" + made.height
            + " mb=" + (viewBytes(made.width, made.height, made.viewsDrawn) >> 20) + " plan=" + plan.describe());
        return made.figure;
    }

    private NpcFigure glbFigure(long id, GlbModel model, Mesh fitted, Progress progress) throws IOException {
        rigged = plan.keepMesh && model.rig != null && model.rig.jointCount > 0 ? model : null;
        if (rigged != null) {
            AppLog.info("npc mesh file: rigged (joints=" + model.rig.jointCount + " clips=" + model.rig.clips.size() + " morphs=" + model.rig.morphs.size()
                + "), animated in AR");
        } else if (model.motionIgnored) {
            AppLog.info("npc mesh file: skins, animations or morph targets ignored, the static pose is shown");
        }
        if (model.primitivesSkipped > 0) {
            AppLog.info("npc mesh file: " + model.primitivesSkipped + " point or line primitives left out");
        }
        boolean lit = !model.unlit();
        FigureTextures textures = null;
        if (model.textured()) {
            long started = System.nanoTime();
            int maxPx = FigureTextureSettings.maxPx;
            textures = FigureTextures.decode(model, maxPx, plan.keepMesh);
            AppLog.info("npc mesh file textures id=" + id + " images=" + model.images.size() + " max_px=" + maxPx
                + " live=" + plan.keepMesh + " ms=" + (System.nanoTime() - started) / 1_000_000);
        }
        MeshFigures.Made made = MeshFigures.textured(id, fitted, textures, lit, plan, progress, READ_PERCENT);
        AppLog.info("npc mesh file views id=" + id + " views=" + made.viewsDrawn + " size=" + made.width + "x" + made.height
            + " mb=" + (viewBytes(made.width, made.height, made.viewsDrawn) >> 20) + " plan=" + plan.describe()
            + " textured=" + (textures != null) + " lit=" + lit);
        return made.figure;
    }

    private NpcFigure splatFigure(long id, MeshFiles.Result read, Progress progress) throws IOException {
        SplatCloud cloud = read.splats;
        splats = cloud.count;
        AppLog.info(String.format(java.util.Locale.ROOT, "npc splat file read id=%d splats=%d dropped=%d sh_bands=%d mip=%b up=%s mb=%.1f ms=%d",
            id, cloud.count, read.splatsDropped, cloud.shBands, cloud.mip, cloud.up == null ? "figure-file-up " + up.code() : java.util.Arrays.toString(cloud.up),
            cloud.bytes() / 1048576.0, readMs));
        SplatCloud fitted = SplatMath.fit(cloud, SplatMath.fitRotation(SplatMath.upOf(cloud, up)));
        MeshFigures.Made made = SplatFigures.around(id, fitted, plan, progress, READ_PERCENT);
        AppLog.info("npc splat file views id=" + id + " views=" + made.viewsDrawn + " size=" + made.width + "x" + made.height
            + " mb=" + (viewBytes(made.width, made.height, made.viewsDrawn) >> 20) + " plan=" + plan.describe());
        return made.figure;
    }

    // {azimuth, elevation} of every view: elevations in ELEVATIONS order, all around each; the first is the level front.
    static double[][] viewAngles() {
        int around = (int) Math.round(360 / AZIMUTH_STEP);
        double[][] angles = new double[ELEVATIONS.length * around][];
        int at = 0;
        for (double elevation : ELEVATIONS) {
            for (int i = 0; i < around; i++) {
                angles[at++] = new double[] {i * AZIMUTH_STEP, elevation};
            }
        }
        return angles;
    }

    // {height, width} of the views: as tall as MAX_HEIGHT_PX while count views stay within VIEWS_BUDGET_BYTES and the
    // width within MAX_WIDTH_PX, never under MIN_HEIGHT_PX.
    static int[] viewSize(IntUnaryOperator widthForHeight, int count) {
        int height = MAX_HEIGHT_PX;
        int width = widthForHeight.applyAsInt(height);
        while (height > MIN_HEIGHT_PX && (viewBytes(width, height, count) > VIEWS_BUDGET_BYTES || width > MAX_WIDTH_PX)) {
            double shrink = Math.min(Math.sqrt((double) VIEWS_BUDGET_BYTES / viewBytes(width, height, count)), (double) MAX_WIDTH_PX / width);
            height = Math.max(MIN_HEIGHT_PX, Math.min(height - 1, (int) Math.floor(height * shrink)));
            width = widthForHeight.applyAsInt(height);
        }
        return new int[] {height, Math.min(width, MAX_WIDTH_PX)};
    }

    static long viewBytes(int width, int height, int count) {
        return 4L * width * height * count;
    }
}
