package local.pcphone;

import android.graphics.Bitmap;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

// A mesh made into a figure, as the 3D file, the visual hull and the depth fusion builders share it: the views all
// around (MeshFileBuilder's angles and size, MeshRaster), and the mesh kept for the live drawing when the plan says so
// (FigureMesh). With the views later, only the front view is drawn now and the others wait until the figure needs them
// (NpcFigure.needViews); they are then drawn from the kept mesh with its vertex colours (a painted mesh: the photos'
// colour at each vertex, so a little softer than painting every pixel).
final class MeshFigures {

    static final class Made {
        final NpcFigure figure;
        final int width;
        final int height;
        final int viewsDrawn;

        Made(NpcFigure figure, int width, int height, int viewsDrawn) {
            this.figure = figure;
            this.width = width;
            this.height = height;
            this.viewsDrawn = viewsDrawn;
        }
    }

    private MeshFigures() {
    }

    // paint: colours every pixel from the photos (HullPaint), or null for the mesh's own vertex colours with soft light.
    // The progress runs from fromPercent to 100.
    static Made around(long id, Mesh mesh, MeshRaster.Surface paint, MeshPlan plan, FigureBuilder.Progress progress, int fromPercent)
        throws IOException {
        return around(id, mesh, paint, null, true, plan, progress, fromPercent);
    }

    // A textured mesh (a GLB): its pictures (textures) give the colour, with soft light when lit (false for unlit
    // materials, whose pictures carry their light).
    static Made textured(long id, Mesh mesh, FigureTextures textures, boolean lit, MeshPlan plan, FigureBuilder.Progress progress,
                         int fromPercent) throws IOException {
        return around(id, mesh, null, textures, lit, plan, progress, fromPercent);
    }

    private static Made around(long id, Mesh mesh, MeshRaster.Surface paint, FigureTextures textures, boolean lit, MeshPlan plan,
                               FigureBuilder.Progress progress, int fromPercent) throws IOException {
        MeshRaster raster = new MeshRaster(mesh, lit, textures == null ? null : textures.texels);
        double[][] angles = MeshFileBuilder.viewAngles();
        int[] frame = MeshFileBuilder.viewSize(height -> raster.widthFor(height, MeshFileBuilder.ELEVATIONS), angles.length);
        int height = frame[0];
        int width = frame[1];
        if (!plan.viewsLater) {
            List<NpcFigure.View> views = draw(raster, paint, angles, 0, height, width, progress, fromPercent);
            FigureMesh live = plan.keepMesh ? keep(mesh, paint, textures, lit, views.get(0).picture) : null;
            return new Made(new NpcFigure(id, views, live), width, height, views.size());
        }
        long started = System.nanoTime();
        NpcFigure.View front = draw(raster, paint, new double[][] {angles[0]}, 0, height, width, progress, -1).get(0);
        long frontMs = (System.nanoTime() - started) / 1_000_000;
        FigureMesh live = keep(mesh, paint, textures, lit, front.picture);
        if (live == null) {
            front.picture.recycle();
            List<NpcFigure.View> views = draw(raster, paint, angles, 0, height, width, progress, fromPercent);
            return new Made(new NpcFigure(id, views), width, height, views.size());
        }
        progress.at(100, 100);
        AppLog.info(String.format(Locale.ROOT, "npc mesh views skipped id=%d views=%d front_ms=%d saved_ms_est=%d triangles=%d",
            id, angles.length - 1, frontMs, frontMs * (angles.length - 1), live.triangleCount()));
        NpcFigure.ViewsLater rest = () -> {
            MeshRaster later = new MeshRaster(live.mesh, live.lit, live.textures == null ? null : live.textures.texels);
            List<NpcFigure.View> views = new ArrayList<>();
            views.add(front);
            views.addAll(draw(later, null, angles, 1, height, width, null, -1));
            return views;
        };
        return new Made(new NpcFigure(id, java.util.Collections.singletonList(front), live, rest, angles.length), width, height, 1);
    }

    // The views from angles[from] on; the progress (when given and fromPercent >= 0) runs from fromPercent to 100.
    static List<NpcFigure.View> draw(MeshRaster raster, MeshRaster.Surface paint, double[][] angles, int from, int height, int width,
                                     FigureBuilder.Progress progress, int fromPercent) throws IOException {
        List<NpcFigure.View> drawn = new ArrayList<>();
        boolean done = false;
        try {
            for (int i = from; i < angles.length; i++) {
                if (progress != null) {
                    HullBuilder.stopIfCancelled(progress);
                }
                MeshRaster.Picture picture = paint == null
                    ? raster.draw(angles[i][0], angles[i][1], height, width)
                    : raster.draw(angles[i][0], angles[i][1], height, width, paint);
                drawn.add(new NpcFigure.View(angles[i][0], angles[i][1],
                    Bitmap.createBitmap(picture.argb, picture.width, picture.height, Bitmap.Config.ARGB_8888)));
                if (progress != null && fromPercent >= 0) {
                    progress.at(fromPercent + (i + 1 - from) * (100 - fromPercent) / (angles.length - from), 100);
                }
            }
            done = true;
        } finally {
            if (!done) {
                for (NpcFigure.View view : drawn) {
                    view.picture.recycle();
                }
            }
        }
        return drawn;
    }

    // The mesh kept for the live drawing, its parts packed here (the builder's worker) so the GL thread only uploads;
    // null when it has no height.
    static FigureMesh keep(Mesh mesh, MeshRaster.Surface paint, Bitmap ground) {
        return keep(mesh, paint, null, true, ground);
    }

    private static FigureMesh keep(Mesh mesh, MeshRaster.Surface paint, FigureTextures textures, boolean lit, Bitmap ground) {
        Mesh coloured = paint == null ? mesh : mesh.withColours(FigureMesh.painted(mesh, paint));
        FigureMesh live = FigureMesh.of(coloured, paint == null && lit, ground, textures);
        if (live != null) {
            live.prepare();
        }
        return live;
    }
}
