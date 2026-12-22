package local.pcphone;

// Sorts a screen command by what it does on the screen: looking (eyes light up) or acting (fists light up).
// The app decides this from the command name alone, never from what the AI reports.
enum ScreenActionKind {
    LOOKING, ACTING, NEITHER;

    static ScreenActionKind of(String line) {
        String name = line.trim().split("\\s+", 2)[0];
        switch (name) {
            case "read":
            case "shot":
            case "current":
                return LOOKING;
            case "apps":
            case "":
                return NEITHER;
            default:
                return ACTING;
        }
    }
}
