package local.pcphone;

public final class RemoteControlCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] arguments) {
        micModes();
        talkWindow();
        visionCycle();
        voiceChoice();
        activity();
        layouts();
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

    private static void activity() {
        expect("nothing going on with the mic open and idle", RemoteActivity.IDLE, RemoteActivity.of(facts(MicMode.TALK)));
        RemoteActivity.Facts listening = facts(MicMode.OPEN);
        listening.listening = true;
        expect("an open mic is listening", RemoteActivity.LISTENING, RemoteActivity.of(listening));
        expect("mic off when nothing else happens", RemoteActivity.MIC_OFF, RemoteActivity.of(facts(MicMode.OFF)));
        RemoteActivity.Facts paused = facts(MicMode.OPEN);
        paused.paused = true;
        expect("paused shows as mic off", RemoteActivity.MIC_OFF, RemoteActivity.of(paused));
        RemoteActivity.Facts thinking = facts(MicMode.OFF);
        thinking.waitingForAnswer = true;
        expect("thinking shows also with the mic off", RemoteActivity.THINKING, RemoteActivity.of(thinking));
        thinking.diagnosing = true;
        expect("a wrench request is diagnosing, not thinking", RemoteActivity.DIAGNOSING, RemoteActivity.of(thinking));
        thinking.userSpeaking = true;
        expect("the user speaking wins over diagnosing", RemoteActivity.LISTENING, RemoteActivity.of(thinking));
        thinking.transcribing = true;
        expect("transcribing wins over listening", RemoteActivity.TRANSCRIBING, RemoteActivity.of(thinking));
        thinking.takingPicture = true;
        expect("a picture being taken is seeing", RemoteActivity.SEEING, RemoteActivity.of(thinking));
        thinking.acting = true;
        expect("acting on the phone wins over seeing", RemoteActivity.ACTING, RemoteActivity.of(thinking));
        thinking.speaking = true;
        expect("speaking wins over everything", RemoteActivity.SPEAKING, RemoteActivity.of(thinking));
    }

    private static RemoteActivity.Facts facts(MicMode mode) {
        RemoteActivity.Facts facts = new RemoteActivity.Facts();
        facts.micMode = mode;
        return facts;
    }

    private static void layouts() {
        expect("unfolded shows the settings", true, RemoteLayout.UNFOLDED.showsSettings());
        expect("folded shows only the three buttons", false, RemoteLayout.FOLDED.showsSettings());
        expect("enlarged folds the side panel", false, RemoteLayout.ENLARGED.showsSettings());
        expect("folded buttons are icons only", false, RemoteLayout.FOLDED.labelsButtons());
        expect("unfolded can fold", true, RemoteLayout.UNFOLDED.canFold());
        expect("folded can unfold", true, RemoteLayout.FOLDED.canUnfold());
        expect("enlarged has no fold toggle", false, RemoteLayout.ENLARGED.canFold() || RemoteLayout.ENLARGED.canUnfold());
        expect("folded can enlarge", true, RemoteLayout.FOLDED.canEnlarge());
        expect("enlarged can only shrink", false, RemoteLayout.ENLARGED.canEnlarge());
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
