package local.pcphone;

import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.function.Consumer;

final class SoundSampleCommand {

    static final String NAME = "capture";
    private static final String EVENT = "sound_sample";

    private final WhisperListening listening;
    private final Consumer<JSONObject> reply;

    SoundSampleCommand(WhisperListening listening, Consumer<JSONObject> reply) {
        this.listening = listening;
        this.reply = reply;
    }

    static boolean handles(String line) {
        return line.equals(NAME) || line.startsWith(NAME + " ");
    }

    void run(String line) {
        try {
            listening.takeSample(Integer.parseInt(line.substring(NAME.length()).trim()), this::answer);
        } catch (NumberFormatException e) {
            refuse("give the seconds as a whole number");
        } catch (IllegalArgumentException | IllegalStateException e) {
            refuse(e.getMessage());
        }
    }

    private void answer(SoundSample sample) {
        try {
            JSONArray scores = new JSONArray();
            for (float score : sample.scores()) {
                scores.put(score);
            }
            reply.accept(new JSONObject().put("event", EVENT).put("ok", true).put("first_frame", sample.firstFrame)
                .put("frames", scores.length()).put("complete", sample.isFull()).put("scores", scores)
                .put("wav", Base64.encodeToString(sample.wav(), Base64.NO_WRAP)));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    private void refuse(String message) {
        try {
            reply.accept(new JSONObject().put("event", EVENT).put("ok", false).put("error", message));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }
}
