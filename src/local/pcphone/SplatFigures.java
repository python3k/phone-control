package local.pcphone;

import android.graphics.Bitmap;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

// A framed splat cloud made into a figure, as MeshFigures does for a mesh: the views all around (MeshFileBuilder's
// angles and size rules, drawn by SplatRaster), and the splats kept for the live drawing when the plan says so. With
// the views later (the live drawing expected), only the front view is drawn now and the rest wait until the figure
// needs them (the processor drawing, or the graphics chip without the live splats), so a splat figure is a full 3D
// figure on every drawing path.
final class SplatFigures {

    private SplatFigures() {
    }

    static MeshFigures.Made around(long id, SplatCloud cloud, MeshPlan plan, FigureBuilder.Progress progress, int fromPercent) throws IOException {
        SplatRaster raster = new SplatRaster(cloud);
        double[][] angles = MeshFileBuilder.viewAngles();
        int[] frame = MeshFileBuilder.viewSize(height -> raster.widthFor(height, MeshFileBuilder.ELEVATIONS), angles.length);
        int height = frame[0];
        int width = frame[1];
        if (!plan.viewsLater) {
            List<NpcFigure.View> views = draw(raster, angles, 0, height, width, progress, fromPercent);
            FigureMesh live = plan.keepMesh ? keep(cloud, views.get(0).picture) : null;
            return new MeshFigures.Made(new NpcFigure(id, views, live), width, height, views.size());
        }
        long started = System.nanoTime();
        NpcFigure.View front = draw(raster, new double[][] {angles[0]}, 0, height, width, progress, -1).get(0);
        long frontMs = (System.nanoTime() - started) / 1_000_000;
        FigureMesh live = keep(cloud, front.picture);
        progress.at(100, 100);
        AppLog.info(String.format(Locale.ROOT, "npc splat views skipped id=%d views=%d front_ms=%d saved_ms_est=%d splats=%d",
            id, angles.length - 1, frontMs, frontMs * (angles.length - 1), cloud.count));
        NpcFigure.ViewsLater rest = () -> {
            List<NpcFigure.View> views = new ArrayList<>();
            views.add(front);
            views.addAll(draw(raster, angles, 1, height, width, null, -1));
            return views;
        };
        return new MeshFigures.Made(new NpcFigure(id, java.util.Collections.singletonList(front), live, rest, angles.length), width, height, 1);
    }

    static List<NpcFigure.View> draw(SplatRaster raster, double[][] angles, int from, int height, int width,
                                     FigureBuilder.Progress progress, int fromPercent) throws IOException {
        List<NpcFigure.View> drawn = new ArrayList<>();
        boolean done = false;
        try {
            for (int i = from; i < angles.length; i++) {
                if (progress != null) {
                    HullBuilder.stopIfCancelled(progress);
                }
                MeshRaster.Picture picture = raster.draw(angles[i][0], angles[i][1], height, width);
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

    // The splats kept for the live drawing, packed here (the builder's worker) so the GL thread only uploads.
    static FigureMesh keep(SplatCloud cloud, Bitmap ground) {
        FigureMesh live = FigureMesh.ofSplats(cloud, ground);
        live.prepareSplats();
        return live;
    }
}
