package local.pcphone;

public final class BargeInRuleCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        int settleFrames = SpeechSegmenter.framesFor(BargeInRule.SETTLE_MS);

        BargeInRule quietRoom = new BargeInRule();
        expect("floor in a silent room", BargeInRule.MIN_PEAK, quietRoom.threshold());

        BargeInRule room = roomAt(500);
        expect("four times the background", 2000, room.threshold());
        room.answerStarted();
        expect("loud speech during the settle time is ignored", -1, firstStop(room, 3000, 0.9f, settleFrames));
        expect("then stops after five counted frames", 5, firstStop(room, 3000, 0.9f, 20));

        BargeInRule noise = roomAt(500);
        noise.answerStarted();
        firstStop(noise, 0, 0f, settleFrames);
        expect("loud sound that is not speech never stops", -1, firstStop(noise, 3000, 0.2f, 50));
        expect("speech below the bar never stops", -1, firstStop(noise, 1500, 0.9f, 50));

        BargeInRule quiet = roomAt(40);
        quiet.answerStarted();
        firstStop(quiet, 0, 0f, settleFrames);
        expect("quiet speech in a quiet room stops", 5, firstStop(quiet, 200, 0.8f, 20));

        BargeInRule broken = roomAt(500);
        broken.answerStarted();
        firstStop(broken, 0, 0f, settleFrames);
        int stopsAt = -1;
        for (int frame = 1; frame <= 40 && stopsAt < 0; frame++) {
            boolean speech = frame % 3 != 0;
            if (broken.speakingFrame(speech ? 3000 : 100, speech ? 0.9f : 0.1f)) {
                stopsAt = frame;
            }
        }
        expect("speech with short gaps still stops", 7, stopsAt);

        BargeInRule again = roomAt(500);
        again.answerStarted();
        firstStop(again, 0, 0f, settleFrames);
        firstStop(again, 3000, 0.9f, 4);
        again.answerStarted();
        expect("a new answer starts counting again", -1, firstStop(again, 3000, 0.9f, settleFrames));

        short[] frame = {3, -2500, 400};
        expect("peak of a frame", 2500, BargeInRule.peakOf(frame));
        short[] lowest = {Short.MIN_VALUE};
        expect("peak of the lowest sample", 32768, BargeInRule.peakOf(lowest));
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static BargeInRule roomAt(int peak) {
        BargeInRule rule = new BargeInRule();
        for (int frame = 0; frame < 2000; frame++) {
            rule.quietFrame(peak);
        }
        return rule;
    }

    private static int firstStop(BargeInRule rule, int peak, float score, int frames) {
        for (int frame = 1; frame <= frames; frame++) {
            if (rule.speakingFrame(peak, score)) {
                return frame;
            }
        }
        return -1;
    }

    private static void expect(String what, Object wanted, Object got) {
        checks++;
        if (!wanted.equals(got)) {
            failures++;
            System.out.println("FAILED " + what + ": wanted " + wanted + ", got " + got);
        }
    }
}
