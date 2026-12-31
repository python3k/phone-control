package local.pcphone;

// The maths of the animated GPU view (NpcView), without Android types: one matrix that takes a vertex in the GLB's frame
// to clip space so the figure lands exactly where the processor's viewer (ModelViewer, ChatModel, MeshRaster) puts it:
// stood up and framed as MeshFit does (height 1, feet at 0, centred, front towards azimuth 0), seen straight on
// (orthographic) from ModelTurn's azimuth and elevation, its bounding cylinder at that elevation fitted in the view, then
// zoomed, banked about the view's centre and panned as ModelViewer.onDraw moves its frame. The framing is fixed from the
// rest pose, so the figure does not jump in size while it moves. Depth: nearer is smaller, DEPTH_RANGE fitted heights
// either side of the axis. Matrices are 4x4, column-major.
final class NpcFrame {

    static final double DEPTH_RANGE = 4;

    // MeshFit's turn, centring and scale as a matrix, from the rest positions; {matrix, reach} where reach is the widest
    // distance from the vertical axis after fitting (MeshRaster's reach).
    static final class Fit {
        final float[] matrix;
        final float reach;

        Fit(float[] matrix, float reach) {
            this.matrix = matrix;
            this.reach = reach;
        }
    }

    private NpcFrame() {
    }

    static Fit fit(float[] positions, MeshFit.Up up) throws MeshFileException {
        float minX = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE;
        float minY = Float.MAX_VALUE;
        float maxY = -Float.MAX_VALUE;
        float minZ = Float.MAX_VALUE;
        float maxZ = -Float.MAX_VALUE;
        boolean z = up == MeshFit.Up.Z;
        for (int i = 0; i < positions.length; i += 3) {
            float x = -positions[i];
            float y = z ? positions[i + 2] : positions[i + 1];
            float d = z ? positions[i + 1] : -positions[i + 2];
            minX = Math.min(minX, x);
            maxX = Math.max(maxX, x);
            minY = Math.min(minY, y);
            maxY = Math.max(maxY, y);
            minZ = Math.min(minZ, d);
            maxZ = Math.max(maxZ, d);
        }
        float tall = maxY - minY;
        if (!(tall > 0)) {
            throw new MeshFileException("The model has no height along " + up.code());
        }
        float scale = 1 / tall;
        float cx = (minX + maxX) / 2;
        float cz = (minZ + maxZ) / 2;
        // Rows of the turn: x' = -x; y' = y or z; z' = -z or y.
        float[] m = new float[16];
        m[0] = -scale;
        if (z) {
            m[9] = scale;
            m[6] = scale;
        } else {
            m[5] = scale;
            m[10] = -scale;
        }
        m[12] = -cx * scale;
        m[13] = -minY * scale;
        m[14] = -cz * scale;
        m[15] = 1;
        float widest = 0;
        for (int i = 0; i < positions.length; i += 3) {
            float fx = m[0] * positions[i] + m[12];
            float fz = m[2] * positions[i] + m[6] * positions[i + 1] + m[10] * positions[i + 2] + m[14];
            widest = Math.max(widest, fx * fx + fz * fz);
        }
        return new Fit(m, (float) Math.sqrt(widest));
    }

    // The fitted figure's picture height at this elevation (MeshRaster.spanAt, top 1 and bottom 0).
    static double span(double reach, double elevationDegrees) {
        double e = Math.toRadians(elevationDegrees);
        return Math.abs(Math.cos(e)) + 2 * reach * Math.abs(Math.sin(e));
    }

    static double top(double reach, double elevationDegrees) {
        double e = Math.toRadians(elevationDegrees);
        // Past the top (|elevation| > 90) the figure is seen upside down: its feet are then the picture's top.
        return Math.max(0, Math.cos(e)) + reach * Math.abs(Math.sin(e));
    }

    // Screen pixels per fitted unit: the bounding cylinder's picture fitted in the view, times the zoom.
    static double pixelsPerUnit(double reach, double elevationDegrees, int width, int height, double zoom) {
        double across = Math.max(1e-6, 2 * reach);
        double tall = Math.max(1e-6, span(reach, elevationDegrees));
        return Math.min(width / across, height / tall) * zoom;
    }

    // The picture's size on screen {width, height} in pixels, for ModelTurn.keepInView.
    static float[] shownSize(double reach, double elevationDegrees, int width, int height, double zoom) {
        double k = pixelsPerUnit(reach, elevationDegrees, width, height, zoom);
        return new float[] {(float) (k * 2 * reach), (float) (k * span(reach, elevationDegrees))};
    }

    // A fitted point (x, y, z) to {screen x, screen y (pixels, y down), depth (larger nearer)}.
    static double[] screen(double x, double y, double z, double reach, ModelTurnState view, int width, int height) {
        double turn = Math.toRadians(-view.azimuth);
        double cos = Math.cos(turn);
        double sin = Math.sin(turn);
        double tilt = Math.toRadians(view.elevation);
        double fx = -x;
        double fz = -z;
        double across = fx * cos + fz * sin;
        double toward = -fx * sin + fz * cos;
        double up = y * Math.cos(tilt) - toward * Math.sin(tilt);
        double depth = toward * Math.cos(tilt) + y * Math.sin(tilt);
        double k = pixelsPerUnit(reach, view.elevation, width, height, view.zoom);
        double x0 = k * across;
        double y0 = k * (top(reach, view.elevation) - span(reach, view.elevation) / 2 - up);
        double roll = Math.toRadians(view.roll);
        double x1 = x0 * Math.cos(roll) - y0 * Math.sin(roll) + view.panX;
        double y1 = x0 * Math.sin(roll) + y0 * Math.cos(roll) + view.panY;
        return new double[] {width / 2.0 + x1, height / 2.0 + y1, depth};
    }

    // The fitted point to clip space, as a matrix (the mapping is affine, so its columns are the images of the axes).
    static float[] view(double reach, ModelTurnState view, int width, int height) {
        double[] o = ndc(0, 0, 0, reach, view, width, height);
        float[] m = new float[16];
        double[][] axes = {{1, 0, 0}, {0, 1, 0}, {0, 0, 1}};
        for (int column = 0; column < 3; column++) {
            double[] p = ndc(axes[column][0], axes[column][1], axes[column][2], reach, view, width, height);
            for (int row = 0; row < 3; row++) {
                m[column * 4 + row] = (float) (p[row] - o[row]);
            }
        }
        for (int row = 0; row < 3; row++) {
            m[12 + row] = (float) o[row];
        }
        m[15] = 1;
        return m;
    }

    static double[] ndc(double x, double y, double z, double reach, ModelTurnState view, int width, int height) {
        double[] s = screen(x, y, z, reach, view, width, height);
        return new double[] {2 * s[0] / width - 1, 1 - 2 * s[1] / height, -s[2] / DEPTH_RANGE};
    }

    // The turn of the normals for the light: fitted frame to the view's (x right, y up, z towards the viewer), without
    // the bank, as MeshRaster lights the frame before ModelViewer banks it. Column-major 3x3.
    static float[] lightTurn(ModelTurnState view) {
        double turn = Math.toRadians(-view.azimuth);
        double cos = Math.cos(turn);
        double sin = Math.sin(turn);
        double tilt = Math.toRadians(view.elevation);
        double tc = Math.cos(tilt);
        double ts = Math.sin(tilt);
        float[] m = new float[9];
        double[][] axes = {{1, 0, 0}, {0, 1, 0}, {0, 0, 1}};
        for (int column = 0; column < 3; column++) {
            double fx = -axes[column][0];
            double fz = -axes[column][2];
            double y = axes[column][1];
            double across = fx * cos + fz * sin;
            double toward = -fx * sin + fz * cos;
            m[column * 3] = (float) across;
            m[column * 3 + 1] = (float) (y * tc - toward * ts);
            m[column * 3 + 2] = (float) (toward * tc + y * ts);
        }
        return m;
    }

    // The view's settings at one moment, copied from ModelTurn on the main thread for the GL thread.
    static final class ModelTurnState {
        final double azimuth;
        final double elevation;
        final double zoom;
        final double roll;
        final double panX;
        final double panY;

        ModelTurnState(double azimuth, double elevation, double zoom, double roll, double panX, double panY) {
            this.azimuth = azimuth;
            this.elevation = elevation;
            this.zoom = zoom;
            this.roll = roll;
            this.panX = panX;
            this.panY = panY;
        }

        static ModelTurnState of(ModelTurn turn) {
            return new ModelTurnState(turn.azimuth, turn.elevation, turn.zoom, turn.roll, turn.panX, turn.panY);
        }
    }
}
