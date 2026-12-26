package local.pcphone;

// What the chat pane's small "AR" badge says: "AR" alone while AR is off or starting, "AR · GPU" while the graphics
// chip draws the picture, "AR · CPU" once AR pictures from the processor path are on screen.
enum ArBadge {
    OFF("", "AR off"),
    STARTING("", "AR on"),
    GPU(" \u00b7 GPU", "AR on, drawn by the graphics chip"),
    CPU(" \u00b7 CPU", "AR on, drawn by the processor");

    static final String LABEL = "AR";

    final String suffix;
    final String description;

    ArBadge(String suffix, String description) {
        this.suffix = suffix;
        this.description = description;
    }

    // preview is CameraService.arPreviewPath(): "gl" only once the session draws with GL. Its "cpu" also covers the
    // moment before the session is set up, so CPU waits until an AR picture from the processor is shown.
    static ArBadge of(boolean arRunning, String preview, boolean arPictureShown) {
        if (!arRunning) {
            return OFF;
        }
        if ("gl".equals(preview)) {
            return GPU;
        }
        if ("cpu".equals(preview) && arPictureShown) {
            return CPU;
        }
        return STARTING;
    }

    String text() {
        return LABEL + suffix;
    }
}
