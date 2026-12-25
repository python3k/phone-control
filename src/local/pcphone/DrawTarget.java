package local.pcphone;

// Where a drawing goes. Each target has its own scene; coordinates 0..1 are relative to the target's surface: the whole
// screen, or the visible camera picture (not the bars beside it).
enum DrawTarget {
    SCREEN("screen", false, "screen drawing needs the PC Phone accessibility service"),
    CAMERA_CHAT("camera-chat", true, "camera-chat is not visible: the chat camera pane is off or the conversation page is not in front"),
    CAMERA_PANE("camera-pane", true, "camera-pane is not visible: the floating camera pane is off");

    final String code;
    final boolean camera;
    final String notVisible;

    DrawTarget(String code, boolean camera, String notVisible) {
        this.code = code;
        this.camera = camera;
        this.notVisible = notVisible;
    }

    static DrawTarget named(String code) {
        for (DrawTarget target : values()) {
            if (target.code.equals(code)) {
                return target;
            }
        }
        return null;
    }

    static String names() {
        StringBuilder names = new StringBuilder();
        for (DrawTarget target : values()) {
            names.append(names.length() == 0 ? "" : ", ").append(target.code);
        }
        return names.toString();
    }
}
