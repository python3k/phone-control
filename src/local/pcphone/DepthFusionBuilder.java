package local.pcphone;

import android.os.SystemClock;

import java.io.IOException;
import java.util.List;
import java.util.Locale;

// The depth fusion FigureBuilder (pcphone config figure-builder depth, or "Depth fusion" in the angle sheet): the
// pictures are cut out and a visual hull carved as the hull builder does (HullBuilder, HullCarver); that hull is the
// cage. Depth Anything V2 Small (DepthModel) gives each view a relative depth, which is fitted to the hull's own depth
// from that view and kept inside the hull (DepthFit), then all views are fused into a truncated signed distance field
// on the hull's grid (DepthFusion), so hollows no silhouette shows are carved too. The surface, the paint and the 96
// drawn views (or the live mesh, MeshPlan) are the hull builder's, so drawing, grounding and AR work unchanged.
final class DepthFusionBuilder implements FigureBuilder {

    static final int CUT_PERCENT = 30;
    static final int CARVE_PERCENT = 38;
    static final int CAGE_PERCENT = 40;
    static final int DEPTH_PERCENT = 80;
    static final int SURFACE_PERCENT = 85;

    private final NpcCutout cutout;
    private final HullSettings hull;
    private final DepthSettings depth;
    private final MeshPlan plan;

    DepthFusionBuilder(NpcCutout cutout, HullSettings hull, DepthSettings depth) {
        this(cutout, hull, depth, MeshPlan.PICTURES_ONLY);
    }

    DepthFusionBuilder(NpcCutout cutout, HullSettings hull, DepthSettings depth, MeshPlan plan) {
        this.cutout = cutout;
        this.hull = hull;
        this.depth = depth;
        this.plan = plan;
    }

    @Override
    public NpcFigure build(long id, FigureInput input, Progress progress) throws Exception {
        if (depth.candidates().isEmpty()) {
            throw new IOException(depth.missingText());
        }
        long started = SystemClock.elapsedRealtime();
        List<AngledPicture> pictures = input.pictures;
        List<HullView> views = HullBuilder.cutViews(cutout, pictures, progress, CUT_PERCENT, "npc depth");
        long cutAt = SystemClock.elapsedRealtime();
        HullCarver.Result carved = HullBuilder.carve(views, hull, progress, CUT_PERCENT, CARVE_PERCENT, "npc depth hull");
        HullGrid grid = carved.grid;
        float[] cageField = grid.smoothed(carved.tolerance);
        Mesh cage = HullSurface.extract(cageField, grid);
        progress.at(CAGE_PERCENT, 100);
        long carvedAt = SystemClock.elapsedRealtime();
        DepthFusion fusion = new DepthFusion(grid, cageField);
        List<HullView> used = carved.views;
        long modelMs = 0;
        double rmsSum = 0;
        int fitted = 0;
        String precision;
        double nativeBefore = DepthModel.nativeMb();
        double nativePeak = nativeBefore;
        try (DepthModel model = new DepthModel(depth)) {
            for (int i = 0; i < used.size(); i++) {
                HullBuilder.stopIfCancelled(progress);
                HullView view = used.get(i);
                long viewStarted = SystemClock.elapsedRealtime();
                float[] relative = model.run(DepthInput.of(view.argb, view.width, view.height));
                long ran = SystemClock.elapsedRealtime() - viewStarted;
                modelMs += ran;
                double nativeNow = DepthModel.nativeMb();
                nativePeak = Math.max(nativePeak, nativeNow);
                float[] front = HullDepthMaps.nearest(cage, view, HullDepthMaps.Facing.TOWARD);
                float[] back = HullDepthMaps.nearest(cage, view, HullDepthMaps.Facing.AWAY);
                DepthFit.Result result = DepthFit.apply(view, relative, front, back, grid.voxel);
                fusion.integrate(view, result.depth, result.weight);
                if (result.fit.ok) {
                    rmsSum += result.fit.rms / grid.voxel;
                    fitted++;
                }
                AppLog.info(String.format(Locale.ROOT, "npc depth view azimuth=%d elevation=%d ms=%d fit=%s scale=%.4g rms_voxels=%.2f deeper_px=%d native_mb=%.1f java_mb=%.1f",
                    Math.round(view.azimuthDegrees), Math.round(view.elevationDegrees), ran, result.fit.ok ? "ok" : "failed",
                    result.fit.scale, result.fit.rms / grid.voxel, result.deeper, nativeNow, DepthModel.javaMb()));
                progress.at(CAGE_PERCENT + (i + 1) * (DEPTH_PERCENT - CAGE_PERCENT) / used.size(), 100);
            }
            precision = model.precision() == null ? "none" : model.precision().code();
        }
        long depthAt = SystemClock.elapsedRealtime();
        cage = null;
        float[] field = fusion.field();
        int carvedVoxels = fusion.carved(field);
        fusion = null;
        cageField = null;
        Mesh mesh = HullSurface.extract(field, grid);
        field = null;
        progress.at(SURFACE_PERCENT, 100);
        long surfaceAt = SystemClock.elapsedRealtime();
        MeshFigures.Made drawn = HullBuilder.drawViews(id, mesh, used, grid.voxel, plan, progress, SURFACE_PERCENT);
        long drawnAt = SystemClock.elapsedRealtime();
        AppLog.info(String.format(Locale.ROOT, "npc depth views=%d of %d model=%s ms_per_view=%d fit_rms=%.2f fitted=%d carved_voxels=%d triangles=%d grid=%dx%dx%d ms=%d",
            used.size(), pictures.size(), precision, used.isEmpty() ? 0 : modelMs / used.size(), fitted == 0 ? 0 : rmsSum / fitted, fitted,
            carvedVoxels, mesh.triangleCount(), grid.nx, grid.ny, grid.nz, drawnAt - started));
        AppLog.info(String.format(Locale.ROOT, "npc depth stages ms cut=%d carve=%d depth=%d surface=%d draw=%d size=%dx%d mb=%d native_mb=%.1f->%.1f",
            cutAt - started, carvedAt - cutAt, depthAt - carvedAt, surfaceAt - depthAt, drawnAt - surfaceAt, drawn.width, drawn.height,
            MeshFileBuilder.viewBytes(drawn.width, drawn.height, drawn.viewsDrawn) >> 20, nativeBefore, nativePeak));
        return drawn.figure;
    }
}
