package local.pcphone;

// The angles a 3D figure is pre-drawn at, all around it, and which of them keep the real photo: near the front the
// photo is sharper than the mesh's colours (the face), so the views within PHOTO_SPAN_DEGREES of it show the photo.
final class MeshViews {

    static final int COUNT = 24;
    static final double STEP_DEGREES = 360.0 / COUNT;
    static final double PHOTO_SPAN_DEGREES = 15;
    static final int HEIGHT_PX = 384;

    private MeshViews() {
    }

    static double angle(int index) {
        return index * STEP_DEGREES;
    }

    static boolean showsPhoto(double angleDegrees) {
        double gap = Math.abs(((angleDegrees % 360) + 540) % 360 - 180);
        return gap <= PHOTO_SPAN_DEGREES + 1e-9;
    }

    static int drawnCount() {
        int drawn = 0;
        for (int i = 0; i < COUNT; i++) {
            if (!showsPhoto(angle(i))) {
                drawn++;
            }
        }
        return drawn;
    }
}
