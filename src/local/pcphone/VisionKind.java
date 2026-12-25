package local.pcphone;

// What a queue item is: an interval picture (continuous mode), a snapshot (the camera button, one-shot), or a request to
// translate text objects already known (no picture), queued when translation is switched on.
enum VisionKind {
    INTERVAL("interval", true),
    SNAPSHOT("snapshot", false),
    TRANSLATE("translate", false);

    final String code;
    final boolean droppable;

    VisionKind(String code, boolean droppable) {
        this.code = code;
        this.droppable = droppable;
    }

    static VisionKind forFrame(String frameKind) {
        return "snapshot".equals(frameKind) ? SNAPSHOT : INTERVAL;
    }
}
