package local.pcphone;

import java.util.Arrays;

public final class AppLogCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        checkSilence();
        checkSpeech();
        checkLiveLines();
        checkStateChanges();
        checkCommands();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void checkSilence() {
        SoundSecond second = new SoundSecond();
        float[] silence = new float[SpeechSegmenter.FRAME_SAMPLES];
        for (int frame = 0; frame < SoundSecond.FRAMES - 1; frame++) {
            second.add(silence, 0.01f);
        }
        expect("not full before a second", false, second.isFull());
        second.add(silence, 0.01f);
        expect("full after a second", true, second.isFull());
        expect("pure silence", "level=-180.0dB peak=-180.0dB zeros=100% speech_max=0.010 speech_frames=0/32 skipped_while_speaking=0", second.takeLine());
        expect("starts again", false, second.isFull());
    }

    private static void checkSpeech() {
        SoundSecond second = new SoundSecond();
        float[] loud = new float[SpeechSegmenter.FRAME_SAMPLES];
        Arrays.fill(loud, 0.1f);
        second.add(loud, 0.9f);
        second.addSkipped(loud);
        expect("sound with speech", "level=-20.0dB peak=-20.0dB zeros=0% speech_max=0.900 speech_frames=1/2 skipped_while_speaking=1", second.takeLine());
        expect("empty second", "level=-180.0dB peak=-180.0dB zeros=0% speech_max=0.000 speech_frames=0/0 skipped_while_speaking=0", second.takeLine());
    }

    private static void checkLiveLines() {
        AppLogLines lines = new AppLogLines(3);
        expect("nothing yet", "[]", lines.after(0).lines.toString());
        for (String line : new String[] {"a", "b", "c", "d"}) {
            lines.add(line);
        }
        expect("newest number", 4L, lines.after(0).newest);
        expect("keeps the newest", "[b, c, d]", lines.after(0).lines.toString());
        expect("only new lines", "[d]", lines.after(3).lines.toString());
        expect("up to date", "[]", lines.after(4).lines.toString());
        expect("number from before a restart", "[b, c, d]", lines.after(99).lines.toString());
    }

    private static void checkStateChanges() {
        StateChanges states = new StateChanges();
        expect("first value", "state paused: unset -> false", states.change("paused", false));
        expect("same value", "null", String.valueOf(states.change("paused", false)));
        expect("new value", "state paused: false -> true", states.change("paused", true));
    }

    private static void checkCommands() {
        expect("spoken text stays out", "say (12 chars)", LoggableCommand.describe("say hello secret"));
        expect("typed text stays out", "type (6 chars)", LoggableCommand.describe("type secret"));
        expect("an edited text stays out", "edit (11 chars)", LoggableCommand.describe("edit 12 c2VjcmV0"));
        expect("a thread turn stays out", "chat-thread (8 chars)", LoggableCommand.describe("chat-thread 4 secret"));
        expect("setting", "config audio auto", LoggableCommand.describe(" config audio auto "));
        expect("single word", "pause", LoggableCommand.describe("pause"));
        expect("unknown text stays out", "unknown command (12 chars)", LoggableCommand.describe("secret words"));
    }

    private static void expect(String what, Object wanted, Object got) {
        checks++;
        if (!wanted.equals(got)) {
            failures++;
            System.out.println("FAILED " + what + ": wanted " + wanted + ", got " + got);
        }
    }
}
