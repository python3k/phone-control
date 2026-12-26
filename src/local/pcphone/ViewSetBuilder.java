package local.pcphone;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

// The default FigureBuilder: no 3D model, the pictures themselves are the views. Each picture is cut out (unless it
// already has a cut-out), then all share one frame (ViewFrame: same figure height, feet on the bottom row, centred),
// and the figure keeps one view per picture at its angle. The sources are freed as soon as they are cut out.
final class ViewSetBuilder implements FigureBuilder {

    private final NpcCutout cutout;

    ViewSetBuilder(NpcCutout cutout) {
        this.cutout = cutout;
    }

    @Override
    public NpcFigure build(long id, FigureInput input, Progress progress) throws Exception {
        List<AngledPicture> pictures = input.pictures;
        int total = pictures.size() + 1;
        List<Bitmap> cuts = new ArrayList<>();
        List<ViewFrame.Extent> extents = new ArrayList<>();
        List<AngledPicture> kept = new ArrayList<>();
        try {
            for (int i = 0; i < pictures.size(); i++) {
                if (progress.cancelled()) {
                    throw new IOException("cancelled");
                }
                AngledPicture picture = pictures.get(i);
                Bitmap cut = cutOut(cutout, picture.source.open());
                ViewFrame.Extent extent = cut == null ? null : ViewFrame.measure(alphaOf(cut), cut.getWidth(), cut.getHeight());
                if (extent == null) {
                    AppLog.info("npc views: no subject in picture " + (i + 1));
                    if (cut != null) {
                        cut.recycle();
                    }
                } else {
                    cuts.add(cut);
                    extents.add(extent);
                    kept.add(picture);
                }
                progress.at(i + 1, total);
            }
            if (cuts.isEmpty()) {
                throw new IOException("no subject found in the pictures");
            }
            ViewFrame frame = ViewFrame.fit(extents.toArray(new ViewFrame.Extent[0]), ViewFrame.MAX_HEIGHT_PX);
            List<NpcFigure.View> views = new ArrayList<>();
            Paint smooth = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
            for (int i = 0; i < cuts.size(); i++) {
                ViewFrame.Placement place = frame.placements[i];
                Bitmap view = Bitmap.createBitmap(frame.width, frame.height, Bitmap.Config.ARGB_8888);
                Matrix matrix = new Matrix();
                matrix.setScale((float) place.scale, (float) place.scale);
                matrix.postTranslate((float) place.dx, (float) place.dy);
                new Canvas(view).drawBitmap(cuts.get(i), matrix, smooth);
                cuts.get(i).recycle();
                cuts.set(i, null);
                views.add(new NpcFigure.View(kept.get(i).azimuthDegrees, kept.get(i).elevationDegrees, view));
            }
            progress.at(total, total);
            AppLog.info("npc views built id=" + id + " views=" + views.size() + " size=" + frame.width + "x" + frame.height);
            return new NpcFigure(id, views);
        } finally {
            for (Bitmap cut : cuts) {
                if (cut != null) {
                    cut.recycle();
                }
            }
        }
    }

    // The subject alone, trimmed: a picture with real transparency keeps its own cut-out, others go through U2-Net.
    // The source is freed. Null when nothing stood out.
    static Bitmap cutOut(NpcCutout cutout, Bitmap source) throws Exception {
        try {
            int width = source.getWidth();
            int height = source.getHeight();
            int[] alpha = source.hasAlpha() ? alphaOf(source) : null;
            if (alpha == null || !ViewFrame.hasTransparency(alpha)) {
                return cutout.cut(source);
            }
            int[] bounds = NpcMath.trimBounds(alpha, width, height);
            if (bounds == null) {
                return null;
            }
            Bitmap trimmed = Bitmap.createBitmap(source, bounds[0], bounds[1], bounds[2] - bounds[0], bounds[3] - bounds[1]);
            return trimmed == source ? source.copy(Bitmap.Config.ARGB_8888, false) : trimmed;
        } finally {
            source.recycle();
        }
    }

    private static int[] alphaOf(Bitmap picture) {
        int width = picture.getWidth();
        int height = picture.getHeight();
        int[] pixels = new int[width * height];
        picture.getPixels(pixels, 0, width, 0, 0, width, height);
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = pixels[i] >>> 24;
        }
        return pixels;
    }
}
