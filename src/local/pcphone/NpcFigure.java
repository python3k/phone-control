package local.pcphone;

import android.graphics.Bitmap;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

// One cut-out figure, ready before it is placed: its views around it, each kept for the camera angle it was made for
// (0 degrees: the side seen when it was placed). One view for now; more angles can be added ahead of time.
final class NpcFigure {

    static final class View {
        final double angleDegrees;
        final Bitmap picture;

        View(double angleDegrees, Bitmap picture) {
            this.angleDegrees = angleDegrees;
            this.picture = picture;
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
}
