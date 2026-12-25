package local.pcphone;

// How wide a lens sees: the tangent of half the view angle across the picture's long side. From the camera's own
// focal length and sensor size (CameraCharacteristics) when it reports them, else an assumed value per lens.
final class CameraFov {

    static final String FROM_CAMERA = "camera";
    static final String ASSUMED = "assumed";
    // Assumed 35 mm equivalents of the main and ultra-wide lenses (a 4:3 picture on a 36 x 24 mm frame's diagonal).
    private static final double MAIN_EQUIVALENT_MM = 24;
    private static final double ULTRA_WIDE_EQUIVALENT_MM = 13;
    private static final double FULL_FRAME_DIAGONAL_MM = 43.27;
    private static final double LONG_SIDE_OF_DIAGONAL = 0.8;

    final double tanHalfLong;
    final String source;

    private CameraFov(double tanHalfLong, String source) {
        this.tanHalfLong = tanHalfLong;
        this.source = source;
    }

    static CameraFov fromCamera(double focalMm, double sensorWidthMm, double sensorHeightMm, double zoom, CameraLens lens) {
        double longSide = Math.max(sensorWidthMm, sensorHeightMm);
        if (!(focalMm > 0) || !(longSide > 0) || !(zoom > 0)) {
            return assumed(lens);
        }
        return new CameraFov(longSide / (2 * focalMm) / zoom, FROM_CAMERA);
    }

    static CameraFov assumed(CameraLens lens) {
        double equivalent = lens == CameraLens.ULTRA_WIDE ? ULTRA_WIDE_EQUIVALENT_MM : MAIN_EQUIVALENT_MM;
        double tanHalfDiagonal = FULL_FRAME_DIAGONAL_MM / (2 * equivalent);
        return new CameraFov(tanHalfDiagonal * LONG_SIDE_OF_DIAGONAL / (lens == null ? 1 : lens.zoom()), ASSUMED);
    }

    double tanHalfWidth(int width, int height) {
        return width >= height ? tanHalfLong : tanHalfLong * width / height;
    }

    double tanHalfHeight(int width, int height) {
        return height > width ? tanHalfLong : tanHalfLong * height / width;
    }

    double longSideDegrees() {
        return Math.toDegrees(2 * Math.atan(tanHalfLong));
    }
}
