package local.pcphone;

import android.graphics.Bitmap;
import android.os.SystemClock;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

// The visual hull FigureBuilder (pcphone config figure-builder hull, or "Visual hull" in the angle sheet): every
// picture is cut out as the views builder does and kept small (PICTURE_PX), a voxel hull is carved from the
// silhouettes (HullCarver), smoothed and turned into a mesh (HullSurface), and the mesh is drawn all around like a 3D
// file (MeshFileBuilder's angles and sizes, MeshRaster), each pixel coloured from the photos that see it best
// (HullPaint). The pictures and the mesh are dropped once the views are drawn.
final class HullBuilder implements FigureBuilder {

    static final int PICTURE_PX = 512;
    static final int CUT_PERCENT = 40;
    static final int CARVE_PERCENT = 55;
    static final int SURFACE_PERCENT = 60;

    private final NpcCutout cutout;
    private final HullSettings settings;

    HullBuilder(NpcCutout cutout, HullSettings settings) {
        this.cutout = cutout;
        this.settings = settings;
    }

    @Override
    public NpcFigure build(long id, FigureInput input, Progress progress) throws Exception {
        long started = SystemClock.elapsedRealtime();
        List<AngledPicture> pictures = input.pictures;
        List<HullView> views = cutViews(cutout, pictures, progress, CUT_PERCENT, "npc hull");
        long cutAt = SystemClock.elapsedRealtime();
        HullCarver.Result carved = carve(views, settings, progress, CUT_PERCENT, CARVE_PERCENT, "npc hull");
        HullGrid grid = carved.grid;
        int kept = grid.keptCount(carved.tolerance);
        long carvedAt = SystemClock.elapsedRealtime();
        float[] field = grid.smoothed(carved.tolerance);
        Mesh mesh = HullSurface.extract(field, grid);
        field = null;
        progress.at(SURFACE_PERCENT, 100);
        long surfaceAt = SystemClock.elapsedRealtime();
        Drawn drawn = drawViews(mesh, carved.views, grid.voxel, progress, SURFACE_PERCENT);
        long drawnAt = SystemClock.elapsedRealtime();
        AppLog.info(String.format(Locale.ROOT, "npc hull grid=%dx%dx%d voxels kept=%d triangles=%d views used=%d of %d tolerance=%d ms=%d",
            grid.nx, grid.ny, grid.nz, kept, mesh.triangleCount(), carved.views.size(), pictures.size(), carved.tolerance, drawnAt - started));
        AppLog.info(String.format(Locale.ROOT, "npc hull stages ms cut=%d carve=%d surface=%d draw=%d size=%dx%d mb=%d",
            cutAt - started, carvedAt - cutAt, surfaceAt - carvedAt, drawnAt - surfaceAt, drawn.width, drawn.height,
            MeshFileBuilder.viewBytes(drawn.width, drawn.height, drawn.views.size()) >> 20));
        return new NpcFigure(id, drawn.views);
    }

    // The 3D file's views drawn from a painted mesh, with their size.
    static final class Drawn {
        final List<NpcFigure.View> views;
        final int width;
        final int height;

        Drawn(List<NpcFigure.View> views, int width, int height) {
            this.views = views;
            this.width = width;
            this.height = height;
        }
    }

    // Every picture cut out and made small (the progress runs to toPercent); the cut-out model is released after.
    static List<HullView> cutViews(NpcCutout cutout, List<AngledPicture> pictures, Progress progress, int toPercent, String log)
        throws Exception {
        List<HullView> views = new ArrayList<>();
        for (int i = 0; i < pictures.size(); i++) {
            stopIfCancelled(progress);
            AngledPicture picture = pictures.get(i);
            Bitmap cut = ViewSetBuilder.cutOut(cutout, picture.source.open());
            if (cut == null) {
                AppLog.info(log + ": no subject in picture " + (i + 1));
            } else {
                views.add(small(cut, picture.azimuthDegrees, picture.elevationDegrees));
            }
            progress.at((i + 1) * toPercent / pictures.size(), 100);
        }
        cutout.release();
        if (views.isEmpty()) {
            throw new IOException("no subject found in the pictures");
        }
        return views;
    }

    static HullCarver.Result carve(List<HullView> views, HullSettings settings, Progress progress, int fromPercent, int toPercent, String log)
        throws IOException {
        HullCarver.Result carved = HullCarver.carve(views, settings.grid, settings.tolerance, (done, total) -> {
            stopIfCancelled(progress);
            progress.at(fromPercent + done * (toPercent - fromPercent) / total, 100);
        });
        for (String note : carved.notes) {
            AppLog.info(log + " " + note);
        }
        return carved;
    }

    // The mesh painted from the views (HullPaint) and drawn at the 3D file's angles and sizes; the progress runs from
    // fromPercent to 100.
    static Drawn drawViews(Mesh mesh, List<HullView> views, double voxel, Progress progress, int fromPercent) throws IOException {
        HullPaint paint = new HullPaint(mesh, views, voxel);
        MeshRaster raster = new MeshRaster(mesh);
        double[][] angles = MeshFileBuilder.viewAngles();
        int[] frame = MeshFileBuilder.viewSize(height -> raster.widthFor(height, MeshFileBuilder.ELEVATIONS), angles.length);
        int height = frame[0];
        int width = frame[1];
        List<NpcFigure.View> drawn = new ArrayList<>();
        boolean done = false;
        try {
            for (int i = 0; i < angles.length; i++) {
                stopIfCancelled(progress);
                MeshRaster.Picture picture = raster.draw(angles[i][0], angles[i][1], height, width, paint);
                drawn.add(new NpcFigure.View(angles[i][0], angles[i][1],
                    Bitmap.createBitmap(picture.argb, picture.width, picture.height, Bitmap.Config.ARGB_8888)));
                progress.at(fromPercent + (i + 1) * (100 - fromPercent) / angles.length, 100);
            }
            done = true;
        } finally {
            if (!done) {
                for (NpcFigure.View view : drawn) {
                    view.picture.recycle();
                }
            }
        }
        return new Drawn(drawn, width, height);
    }

    static void stopIfCancelled(Progress progress) throws IOException {
        if (progress.cancelled()) {
            throw new IOException("cancelled");
        }
    }

    // The cut-out no larger than PICTURE_PX on its long side, as a HullView; the bitmap is freed.
    private static HullView small(Bitmap cut, double azimuth, double elevation) {
        int width = cut.getWidth();
        int height = cut.getHeight();
        double shrink = Math.min(1, (double) PICTURE_PX / Math.max(width, height));
        Bitmap sized = cut;
        if (shrink < 1) {
            sized = Bitmap.createScaledBitmap(cut, Math.max(1, (int) Math.round(width * shrink)), Math.max(1, (int) Math.round(height * shrink)), true);
            cut.recycle();
        }
        int w = sized.getWidth();
        int h = sized.getHeight();
        int[] argb = new int[w * h];
        sized.getPixels(argb, 0, w, 0, 0, w, h);
        sized.recycle();
        return new HullView(argb, w, h, azimuth, elevation);
    }
}
