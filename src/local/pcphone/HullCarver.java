package local.pcphone;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

// Carves a visual hull from cut-out views (HullView): the level views are placed by their frame (height, feet,
// centre), each silhouette grown by MARGIN_VOXELS, and carved; then each level view is slid sideways to where the hull
// the other views carve fits its silhouette best (an arm or bag that only some AI views show pulls their centre off
// the turning axis), twice, and the level views carve again. Views from above or below are fitted onto that hull by their box (near-vertical ones in the best of four
// turns, since their up direction is a guess) and carve too; one that fits badly is left out.
final class HullCarver {

    static final double MARGIN_VOXELS = 1;
    static final double SLIDE_VOXELS = 6;
    static final int SLIDE_ROUNDS = 2;
    static final double STEEP_DEGREES = 60;
    static final double MIN_FIT = 0.55;

    static final class Result {
        final HullGrid grid;
        final int tolerance;
        final List<HullView> views;
        final List<String> notes;

        Result(HullGrid grid, int tolerance, List<HullView> views, List<String> notes) {
            this.grid = grid;
            this.tolerance = tolerance;
            this.views = views;
            this.notes = notes;
        }
    }

    interface Step {
        void at(int done, int total) throws IOException;
    }

    private HullCarver() {
    }

    static Result carve(List<HullView> all, int cellsHigh, int tolerance, Step step) throws IOException {
        List<HullView> level = new ArrayList<>();
        List<HullView> other = new ArrayList<>();
        for (HullView view : all) {
            if (view.level()) {
                if (view.placeByFrame()) {
                    level.add(view);
                }
            } else {
                other.add(view);
            }
        }
        if (level.isEmpty()) {
            throw new IOException("the visual hull needs at least one level picture (height 0)");
        }
        int kept = all.size() < 4 ? 1 : Math.max(1, tolerance);
        HullGrid grid = new HullGrid(cellsHigh, halfWidth(level) + MARGIN_VOXELS / cellsHigh);
        for (HullView view : level) {
            view.grow(marginPx(grid, view));
        }
        int total = level.size() * (SLIDE_ROUNDS + 1) + other.size() + 1;
        int done = 0;
        for (int round = 0; round < SLIDE_ROUNDS; round++) {
            grid.reset();
            for (HullView view : level) {
                grid.carve(view, HullGrid.FULL_COUNT);
                step.at(++done, total);
            }
            for (HullView view : level) {
                slide(grid, view, kept);
            }
        }
        grid.reset();
        for (HullView view : level) {
            grid.carve(view, kept);
            step.at(++done, total);
        }
        List<HullView> used = new ArrayList<>(level);
        List<String> notes = new ArrayList<>();
        for (HullView view : other) {
            HullView placed = fit(grid, view, kept, notes);
            if (placed != null) {
                grid.carve(placed, kept);
                used.add(placed);
            }
            step.at(++done, total);
        }
        if (grid.keptCount(kept) == 0) {
            throw new IOException("the pictures do not agree on any shape (nothing is left of the hull)");
        }
        return new Result(grid, kept, used, notes);
    }

    // The half width across the axis that holds the figure from every side: the widest level view, widened for the
    // largest gap between level azimuths (a figure seen from few sides may reach further between them).
    static double halfWidth(List<HullView> level) {
        double reach = 0;
        double[] azimuths = new double[level.size()];
        for (int i = 0; i < level.size(); i++) {
            reach = Math.max(reach, level.get(i).reach);
            azimuths[i] = ViewAngles.wrap(level.get(i).azimuthDegrees);
        }
        Arrays.sort(azimuths);
        double gap = 360 - azimuths[azimuths.length - 1] + azimuths[0];
        for (int i = 1; i < azimuths.length; i++) {
            gap = Math.max(gap, azimuths[i] - azimuths[i - 1]);
        }
        return reach / Math.cos(Math.toRadians(Math.min(90, gap) / 2));
    }

    static int marginPx(HullGrid grid, HullView view) {
        return (int) Math.round(MARGIN_VOXELS * grid.voxel * view.scale);
    }

    // Moves the view sideways (up to SLIDE_VOXELS) to where the footprint of the hull the other views carve overlaps
    // its silhouette best. That hull is carved one view stricter than the build (opposite views see the same outline,
    // so without this view its opposite alone would otherwise not count). The grid's misses must be counted in full;
    // they are recounted for the view's new place, so the next view slides against it.
    static int slide(HullGrid grid, HullView view, int tolerance) {
        boolean[] print = grid.footprint(view, grid.occupancyWithout(view, Math.max(1, tolerance - 1)));
        boolean[] solid = solid(view);
        double voxelPx = grid.voxel * view.scale;
        int range = (int) Math.round(SLIDE_VOXELS * voxelPx);
        int stride = Math.max(1, (int) Math.floor(voxelPx / 2));
        int best = 0;
        double bestFit = overlap(print, solid, view.width, view.height, 0);
        for (int shift = -range; shift <= range; shift += stride) {
            double fit = overlap(print, solid, view.width, view.height, shift);
            if (fit > bestFit + 1e-9 || (Math.abs(fit - bestFit) <= 1e-9 && Math.abs(shift) < Math.abs(best))) {
                bestFit = fit;
                best = shift;
            }
        }
        if (best != 0) {
            grid.uncarve(view);
            view.offsetX += best;
            grid.carve(view, HullGrid.FULL_COUNT);
        }
        return best;
    }

    // The view placed onto the hull, or null when it fits worse than MIN_FIT in every turn tried.
    static HullView fit(HullGrid grid, HullView view, int tolerance, List<String> notes) {
        boolean steep = Math.abs(view.elevationDegrees) >= STEEP_DEGREES;
        HullView best = null;
        double bestFit = -1;
        int bestTurn = 0;
        boolean[] occupied = grid.occupancy(tolerance);
        for (int turn = 0; turn < (steep ? 4 : 1); turn++) {
            HullView candidate = turn == 0 ? view : view.turned(turn);
            if (!candidate.placeByBox(grid.box(candidate, occupied))) {
                continue;
            }
            double fit = overlap(grid.footprint(candidate, occupied), solid(candidate), candidate.width, candidate.height, 0);
            if (fit > bestFit) {
                bestFit = fit;
                best = candidate;
                bestTurn = turn;
            }
        }
        String where = "azimuth " + Math.round(view.azimuthDegrees) + " elevation " + Math.round(view.elevationDegrees);
        if (best == null || bestFit < MIN_FIT) {
            notes.add("left out " + where + " fit " + String.format(java.util.Locale.ROOT, "%.2f", Math.max(0, bestFit)));
            return null;
        }
        notes.add("fitted " + where + " turn " + bestTurn * 90 + " fit " + String.format(java.util.Locale.ROOT, "%.2f", bestFit));
        best.grow(marginPx(grid, best));
        return best;
    }

    private static boolean[] solid(HullView view) {
        boolean[] solid = new boolean[view.width * view.height];
        for (int i = 0; i < solid.length; i++) {
            solid[i] = view.argb[i] >>> 24 >= HullView.SOLID_ALPHA;
        }
        return solid;
    }

    // Intersection over union of the print moved right by shift and the solid mask.
    static double overlap(boolean[] print, boolean[] solid, int width, int height, int shift) {
        long both = 0;
        long printed = 0;
        long solids = 0;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int from = x - shift;
                boolean p = from >= 0 && from < width && print[y * width + from];
                boolean s = solid[y * width + x];
                if (p) {
                    printed++;
                }
                if (s) {
                    solids++;
                }
                if (p && s) {
                    both++;
                }
            }
        }
        long union = printed + solids - both;
        return union == 0 ? 0 : (double) both / union;
    }
}
