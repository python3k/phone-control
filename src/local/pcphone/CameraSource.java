package local.pcphone;

enum CameraSource {
    PREVIEW("preview"),
    PHOTO("photo");

    static final CameraSource INTERVAL_DEFAULT = PREVIEW;

    private final String code;

    CameraSource(String code) {
        this.code = code;
    }

    String code() {
        return code;
    }

    static CameraSource fromCode(String code) {
        for (CameraSource source : values()) {
            if (source.code.equals(code)) {
                return source;
            }
        }
        return null;
    }

    static CameraSource forInterval(String savedCode) {
        CameraSource saved = fromCode(savedCode);
        return saved == null ? INTERVAL_DEFAULT : saved;
    }
}
