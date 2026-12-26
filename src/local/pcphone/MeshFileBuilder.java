package local.pcphone;

import android.graphics.Bitmap;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntUnaryOperator;

// The FigureBuilder for one 3D file (OBJ or PLY, through the 3D+ button's long press): the mesh is read (MeshFiles),
// turned upright, centred and scaled (MeshFit), then drawn on the processor (MeshRaster) all around: every
// AZIMUTH_STEP degrees at each of ELEVATIONS, the level front first. The views share one size, as tall as fits
// VIEWS_BUDGET_BYTES (at most MAX_HEIGHT_PX), and the mesh is dropped once they are drawn, so the result is a normal
// 3D figure that ViewBlend shows from any direction.
final class MeshFileBuilder implements FigureBuilder {

    static final double[] ELEVATIONS = {0, -15, 30, 60};
    static final double AZIMUTH_STEP = 15;
    static final int MAX_HEIGHT_PX = 512;
    static final int MIN_HEIGHT_PX = 64;
    static final int MAX_WIDTH_PX = 1024;
    static final long VIEWS_BUDGET_BYTES = 48L << 20;
    static final int READ_PERCENT = 20;

    private final MeshFit.Up up;
    private volatile int triangles;

    MeshFileBuilder(MeshFit.Up up) {
        this.up = up;
    }

    // The triangles of the mesh read, once it is read.
    int triangles() {
        return triangles;
    }

    @Override
    public NpcFigure build(long id, FigureInput input, Progress progress) throws Exception {
        if (!input.isFile()) {
            throw new IOException("no 3D file");
        }
        MeshFiles.Result read;
        long size = input.fileBytes;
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
        triangles = read.mesh.triangleCount();
        AppLog.info("npc mesh file read id=" + id + " format=" + read.format.name().toLowerCase(java.util.Locale.ROOT)
            + " vertices=" + read.mesh.vertexCount() + " triangles=" + triangles + " colours=" + (read.mesh.colours.length > 0));
        if (read.textureIgnored) {
            AppLog.info("npc mesh file: texture ignored (OBJ textures are not supported yet), vertex colours or grey used");
        }
        MeshRaster raster = new MeshRaster(MeshFit.fit(read.mesh, up));
        read = null;
        double[][] angles = viewAngles();
        int[] frame = viewSize(height -> raster.widthFor(height, ELEVATIONS), angles.length);
        int height = frame[0];
        int width = frame[1];
        List<NpcFigure.View> views = new ArrayList<>();
        boolean done = false;
        try {
            for (int i = 0; i < angles.length; i++) {
                if (progress.cancelled()) {
                    throw new IOException("cancelled");
                }
                MeshRaster.Picture picture = raster.draw(angles[i][0], angles[i][1], height, width);
                views.add(new NpcFigure.View(angles[i][0], angles[i][1],
                    Bitmap.createBitmap(picture.argb, picture.width, picture.height, Bitmap.Config.ARGB_8888)));
                progress.at(READ_PERCENT + (i + 1) * (100 - READ_PERCENT) / angles.length, 100);
            }
            done = true;
        } finally {
            if (!done) {
                for (NpcFigure.View view : views) {
                    view.picture.recycle();
                }
            }
        }
        AppLog.info("npc mesh file views id=" + id + " views=" + views.size() + " size=" + width + "x" + height
            + " mb=" + (viewBytes(width, height, views.size()) >> 20));
        return new NpcFigure(id, views);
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
