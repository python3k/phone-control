package local.pcphone;

import android.content.Context;

import java.util.List;
import java.util.Locale;

// Which FigureBuilder makes 3D figures (pcphone config figure-builder views|hull|depth|triposr, the stored default;
// the angle sheet's "Build as" row picks one for a single build): views (the default) keeps the pictures as views
// around the figure; hull carves a visual hull from their silhouettes and paints it from them (HullBuilder); depth
// refines that hull with each picture's estimated depth (DepthFusionBuilder); triposr builds a TripoSR mesh from the
// picture nearest the front. A 3D file (OBJ or PLY) is not a choice: it always goes to
// MeshFileBuilder.
final class FigureBuilders {

    static final String KEY = "figure_builder";

    enum Kind {
        VIEWS, HULL, DEPTH, TRIPOSR;

        String code() {
            return name().toLowerCase(Locale.ROOT);
        }

        // null when the text names no builder.
        static Kind of(String text) {
            if (text == null) {
                return null;
            }
            for (Kind kind : values()) {
                if (kind.code().equals(text.trim().toLowerCase(Locale.ROOT))) {
                    return kind;
                }
            }
            return null;
        }
    }

    private FigureBuilders() {
    }

    static Kind stored(Context context) {
        Kind kind = Kind.of(context.getSharedPreferences(VoiceService.SETTINGS, Context.MODE_PRIVATE).getString(KEY, Kind.VIEWS.code()));
        return kind == null ? Kind.VIEWS : kind;
    }

    static void store(Context context, Kind kind) {
        context.getSharedPreferences(VoiceService.SETTINGS, Context.MODE_PRIVATE).edit().putString(KEY, kind.code()).apply();
    }

    static FigureBuilder create(Kind kind, NpcCutout cutout, FigureInput input, MeshFit.Up up) {
        return create(kind, cutout, input, up, HullSettings.defaults(), DepthSettings.defaults(), MeshPlan.PICTURES_ONLY);
    }

    static FigureBuilder create(Kind kind, NpcCutout cutout, FigureInput input, MeshFit.Up up, HullSettings hull, DepthSettings depth) {
        return create(kind, cutout, input, up, hull, depth, MeshPlan.PICTURES_ONLY);
    }

    // A 3D file always goes to MeshFileBuilder (up: its up axis); pictures to the chosen kind. plan: what the builders
    // that make a mesh keep of it (MeshPlan); the views builder makes none.
    static FigureBuilder create(Kind kind, NpcCutout cutout, FigureInput input, MeshFit.Up up, HullSettings hull, DepthSettings depth, MeshPlan plan) {
        if (input.isFile()) {
            return new MeshFileBuilder(up, plan);
        }
        switch (kind) {
            case HULL:
                return new HullBuilder(cutout, hull, plan);
            case DEPTH:
                return new DepthFusionBuilder(cutout, hull, depth, plan);
            case TRIPOSR:
                return new TriposrBuilder(cutout, plan);
            default:
                return new ViewSetBuilder(cutout);
        }
    }

    // The index of the picture nearest the front (azimuth 0, level); -1 when there is none.
    static int frontIndex(List<AngledPicture> pictures) {
        int best = -1;
        double bestGap = Double.MAX_VALUE;
        for (int i = 0; i < pictures.size(); i++) {
            AngledPicture picture = pictures.get(i);
            double gap = ViewBlend.distanceDegrees(picture.azimuthDegrees, picture.elevationDegrees, 0, 0);
            if (gap < bestGap) {
                bestGap = gap;
                best = i;
            }
        }
        return best;
    }
}
