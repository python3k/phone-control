package local.pcphone;

import java.util.List;

enum CameraLens {
    WIDE("Wide"),
    ULTRA_WIDE("Ultra-wide"),
    TELE("Tele");

    static final float TELE_ZOOM = 3.0f;

    final String label;

    CameraLens(String label) {
        this.label = label;
    }

    static final class BackCamera {
        final String id;
        final float focalMm;

        BackCamera(String id, float focalMm) {
            this.id = id;
            this.focalMm = focalMm;
        }
    }

    // The next lens the phone can offer, wrapping around: ultra-wide needs a second back camera with a shorter focal
    // length, tele needs the main camera to zoom to TELE_ZOOM.
    CameraLens next(List<BackCamera> backCameras, float mainMaxZoom) {
        CameraLens candidate = this;
        for (int i = 0; i < values().length; i++) {
            candidate = values()[(candidate.ordinal() + 1) % values().length];
            if (candidate.available(backCameras, mainMaxZoom)) {
                return candidate;
            }
        }
        return WIDE;
    }

    boolean available(List<BackCamera> backCameras, float mainMaxZoom) {
        switch (this) {
            case ULTRA_WIDE:
                return cameraId(backCameras) != null && !cameraId(backCameras).equals(WIDE.cameraId(backCameras));
            case TELE:
                return !backCameras.isEmpty() && mainMaxZoom >= TELE_ZOOM;
            default:
                return !backCameras.isEmpty();
        }
    }

    // The main camera is the first back camera, as the app always opened; ultra-wide is the back camera with the
    // shortest focal length; tele is the main camera zoomed in.
    String cameraId(List<BackCamera> backCameras) {
        if (backCameras.isEmpty()) {
            return null;
        }
        if (this != ULTRA_WIDE) {
            return backCameras.get(0).id;
        }
        BackCamera widest = backCameras.get(0);
        for (BackCamera camera : backCameras) {
            if (camera.focalMm < widest.focalMm) {
                widest = camera;
            }
        }
        return widest.id;
    }

    float zoom() {
        return this == TELE ? TELE_ZOOM : 1.0f;
    }
}
