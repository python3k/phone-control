package local.pcphone;

final class TranscriptionLight {

    private int dispatched;

    void dispatched() {
        dispatched++;
    }

    void finished() {
        if (dispatched > 0) {
            dispatched--;
        }
    }

    void reset() {
        dispatched = 0;
    }

    boolean busy() {
        return dispatched > 0;
    }

    int inFlight() {
        return dispatched;
    }
}
