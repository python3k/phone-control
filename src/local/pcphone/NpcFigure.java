package local.pcphone;

import android.graphics.Bitmap;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

// One cut-out figure, ready before it is placed: its views around it, each kept for the direction it was seen from
// (azimuth 0: the side seen when it was placed; elevation 0: level with its eye line). A 2D figure has one view; a 3D
// figure one per picture it was built from (ViewAngles for the angles).
final class NpcFigure {

    // The share of a figure's height its eye line stands at; the elevation of the camera is measured from there.
    static final double EYE_SHARE = 0.9;

    static final class View {
        final double angleDegrees;
        final double elevationDegrees;
        final Bitmap picture;

        View(double angleDegrees, Bitmap picture) {
            this(angleDegrees, 0, picture);
        }

        View(double angleDegrees, double elevationDegrees, Bitmap picture) {
            this.angleDegrees = angleDegrees;
            this.elevationDegrees = elevationDegrees;
            this.picture = picture;
        }
    }

    // The two views shown from one direction, the second cross-faded over the first by secondWeight (0 to 0.5).
    static final class Blend {
        final View first;
        final View second;
        final double secondWeight;

        Blend(View first, View second, double secondWeight) {
            this.first = first;
            this.second = second;
            this.secondWeight = secondWeight;
        }

        boolean blended() {
            return second != first && secondWeight > 0;
        }
    }

    final long id;
    private final List<View> views;

    NpcFigure(long id, List<View> views) {
        this.id = id;
        this.views = Collections.unmodifiableList(new ArrayList<>(views));
    }

    static NpcFigure single(long id, Bitmap front) {
        return new NpcFigure(id, Collections.singletonList(new View(0, front)));
    }

    List<View> views() {
        return views;
    }

    View front() {
        return views.get(0);
    }

    View facing(double cameraAngleDegrees) {
        double[] angles = new double[views.size()];
        for (int i = 0; i < angles.length; i++) {
            angles[i] = views.get(i).angleDegrees;
        }
        return views.get(Math.max(0, NpcMath.nearestView(angles, cameraAngleDegrees)));
    }

    Blend blend(double cameraAngleDegrees, double cameraElevationDegrees) {
        double[] angles = new double[views.size()];
        double[] elevations = new double[views.size()];
        for (int i = 0; i < angles.length; i++) {
            angles[i] = views.get(i).angleDegrees;
            elevations[i] = views.get(i).elevationDegrees;
        }
        ViewBlend pick = ViewBlend.of(angles, elevations, cameraAngleDegrees, cameraElevationDegrees);
        return new Blend(views.get(pick.first), views.get(pick.second), pick.secondWeight);
    }
}
