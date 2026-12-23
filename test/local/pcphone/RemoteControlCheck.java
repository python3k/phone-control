package local.pcphone;

public final class RemoteControlCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] arguments) {
        micModes();
        talkWindow();
        visionCycle();
        voiceChoice();
        status();
        System.out.println("checks " + checks + ", failures " + failures);
        if (failures > 0) {
            System.exit(1);
        }
    }

    private static void micModes() {
        expect("muted is off, whatever the remembered mode", MicMode.OFF, MicMode.of(true, true));
        expect("unmuted in talk mode is talk", MicMode.TALK, MicMode.of(false, true));
        expect("unmuted otherwise is open, as before", MicMode.OPEN, MicMode.of(false, false));
        expect("off steps to talk", MicMode.TALK, MicMode.OFF.next());
        expect("talk steps to open", MicMode.OPEN, MicMode.TALK.next());
        expect("open steps back to off", MicMode.OFF, MicMode.OPEN.next());
        expect("named talk", MicMode.TALK, MicMode.named("talk"));
        expect("unknown name", null, MicMode.named("loud"));
    }

    private static void talkWindow() {
        TalkWindow window = new TalkWindow();
        expect("open mode always listens", true, window.mayListen(MicMode.OPEN));
        expect("off never listens", false, window.mayListen(MicMode.OFF));
        expect("talk mode with a closed window does not listen", false, window.mayListen(MicMode.TALK));
        window.open(1000);
        expect("talk mode with an open window listens", true, window.mayListen(MicMode.TALK));
        expect("an open window is not idle at once", false, window.idleTooLong(1000 + TalkWindow.NO_SPEECH_CLOSE_MS - 1, false));
        expect("an open window without speech closes after the wait", true, window.idleTooLong(1000 + TalkWindow.NO_SPEECH_CLOSE_MS, false));
        window.speechStarted();
        expect("speaking keeps the window open", false, window.idleTooLong(1000 + 60_000, false));
        window.speechEnded(20_000);
        expect("a phrase on its way keeps the window open", false, window.idleTooLong(20_000 + TalkWindow.NO_SPEECH_CLOSE_MS, true));
        expect("the wait restarts when speech ends", false, window.idleTooLong(20_000 + TalkWindow.NO_SPEECH_CLOSE_MS - 1, false));
        expect("the close check is due one wait after speech ended", 20_000 + TalkWindow.NO_SPEECH_CLOSE_MS, window.closeCheckAtMs());
        window.close();
        expect("a closed window does not listen", false, window.mayListen(MicMode.TALK));
        expect("a closed window is never idle", false, window.idleTooLong(1_000_000, false));
    }

    private static void visionCycle() {
        expect("off steps to 5 s", 5, VisionCycle.next(false, 30));
        expect("5 s steps to 10 s", 10, VisionCycle.next(true, 5));
        expect("10 s steps to 30 s", 30, VisionCycle.next(true, 10));
        expect("30 s steps to off", VisionCycle.OFF, VisionCycle.next(true, 30));
        expect("an interval set by command steps to the next larger one", 10, VisionCycle.next(true, 7));
        expect("an interval above the steps goes off", VisionCycle.OFF, VisionCycle.next(true, 45));
        expect("label off", "Off", VisionCycle.label(false, 10));
        expect("label on", "Every 10 s", VisionCycle.label(true, 10));
    }

    private static void voiceChoice() {
        expect("sound on with the auto route is car", VoiceChoice.CAR, VoiceChoice.of(true, true));
        expect("sound on with the phone route is phone", VoiceChoice.PHONE, VoiceChoice.of(false, true));
        expect("sound off is text only, whatever the route", VoiceChoice.TEXT, VoiceChoice.of(true, false));
        expect("car steps to phone", VoiceChoice.PHONE, VoiceChoice.CAR.next());
        expect("text steps back to car", VoiceChoice.CAR, VoiceChoice.TEXT.next());
        expect("named text", VoiceChoice.TEXT, VoiceChoice.named("text"));
    }

    private static void status() {
        expect("paused wins", RemoteStatus.PAUSED, RemoteStatus.of(true, MicMode.OPEN, true, true, true, true, true));
        expect("mic off", RemoteStatus.MIC_OFF, RemoteStatus.of(false, MicMode.OFF, true, true, false, false, false));
        expect("no session", RemoteStatus.NO_SESSION, RemoteStatus.of(false, MicMode.OPEN, false, false, false, false, false));
        expect("speaking", RemoteStatus.SPEAKING, RemoteStatus.of(false, MicMode.OPEN, true, true, false, true, true));
        expect("the user speaking is listening, also while waiting", RemoteStatus.LISTENING, RemoteStatus.of(false, MicMode.OPEN, true, false, true, true, true));
        expect("a sent phrase is thinking", RemoteStatus.THINKING, RemoteStatus.of(false, MicMode.OPEN, true, false, false, true, true));
        expect("open mic idle is listening", RemoteStatus.LISTENING, RemoteStatus.of(false, MicMode.OPEN, true, false, false, false, true));
        expect("talk mode with a closed window asks for a tap", RemoteStatus.READY, RemoteStatus.of(false, MicMode.TALK, true, false, false, false, false));
        expect("talk mode with an open window is listening", RemoteStatus.LISTENING, RemoteStatus.of(false, MicMode.TALK, true, false, false, false, true));
    }

    private static void expect(String name, Object expected, Object actual) {
        checks++;
        boolean same = expected == null ? actual == null : expected.equals(actual);
        if (!same) {
            failures++;
            System.out.println("FAIL " + name + ": expected " + expected + " but was " + actual);
        }
    }
}
