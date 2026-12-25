package local.pcphone;

// Which picture "pcphone photo more|small|..." works on. Every new picture used to replace the held one, so 1 s
// interval frames overwrote a full still before the AI could ask for it heavier. A preview frame no longer replaces
// a full still younger than a minute; a still always replaces, and so does anything once the still is a minute old.
final class HeldPhotoRule {

    static final long STILL_KEPT_MS = 60_000;

    private HeldPhotoRule() {
    }

    static boolean replaces(CameraSource held, long heldAgeMs, CameraSource incoming) {
        if (held == null || incoming == CameraSource.PHOTO) {
            return true;
        }
        return !(held == CameraSource.PHOTO && heldAgeMs < STILL_KEPT_MS);
    }
}
