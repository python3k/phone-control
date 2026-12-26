package local.pcphone;

import android.content.Context;

import java.util.List;
import java.util.Locale;

// Which FigureBuilder makes 3D figures (pcphone config figure-builder views|triposr): views (the default) keeps the
// pictures as views around the figure; triposr builds a TripoSR mesh from the picture nearest the front and draws its
// views all around. A 3D file (OBJ or PLY) is not a choice: it always goes to MeshFileBuilder.
final class FigureBuilders {

    static final String KEY = "figure_builder";

    enum Kind {
        VIEWS, TRIPOSR;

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

    // A 3D file always goes to MeshFileBuilder (up: its up axis); pictures to the chosen kind.
    static FigureBuilder create(Kind kind, NpcCutout cutout, FigureInput input, MeshFit.Up up) {
        if (input.isFile()) {
            return new MeshFileBuilder(up);
        }
        return kind == Kind.TRIPOSR ? new TriposrBuilder(cutout) : new ViewSetBuilder(cutout);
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
