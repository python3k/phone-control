package local.pcphone;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.function.Consumer;

final class AppLogCommand {

    static final String EVENT = "app_log";
    private static final String SAVED = "log";
    private static final String LIVE_PREFIX = "log after ";

    private final Consumer<JSONObject> reply;

    AppLogCommand(Consumer<JSONObject> reply) {
        this.reply = reply;
    }

    static boolean handles(String line) {
        return line.equals(SAVED) || line.startsWith(LIVE_PREFIX);
    }

    void run(String line) {
        if (line.equals(SAVED)) {
            AppLog.readSaved((text, error) -> answer("text", text, "error", error));
            return;
        }
        try {
            AppLogLines.Batch batch = AppLog.liveAfter(Long.parseLong(line.substring(LIVE_PREFIX.length()).trim()));
            answer("newest", batch.newest, "lines", new JSONArray(batch.lines));
        } catch (NumberFormatException e) {
            answer("text", null, "error", "give a whole number after 'log after'");
        }
    }

    private void answer(String firstKey, Object first, String secondKey, Object second) {
        try {
            reply.accept(new JSONObject().put("event", EVENT).put(firstKey, first).put(secondKey, second));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }
}
