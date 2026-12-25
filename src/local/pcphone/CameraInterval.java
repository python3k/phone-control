package local.pcphone;

final class CameraInterval {

    static final int OFF = 0;
    static final int MIN_S = 1;
    static final int MAX_S = 60;
    // provisional: the default interval is a guess until the user settles it
    static final int DEFAULT_S = 5;

    private CameraInterval() {
    }

    static boolean allowed(int seconds) {
        return seconds == OFF || (seconds >= MIN_S && seconds <= MAX_S);
    }
}
