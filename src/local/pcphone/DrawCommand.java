package local.pcphone;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.function.Consumer;

// "draw {json}" and "draw clear [target]" from any AI host: answers the sender with one {"event":"draw"} line.
// Runs on the main thread, where the drawing views live.
final class DrawCommand {

    private final Consumer<JSONObject> reply;

    DrawCommand(Consumer<JSONObject> reply) {
        this.reply = reply;
    }

    static boolean handles(String line) {
        return DrawRequest.handles(line);
    }

    void run(String line) {
        try {
            DrawRequest request = DrawRequest.fromLine(line);
            DrawingBoard board = DrawingBoard.shared;
            if (request.clear) {
                JSONArray cleared = new JSONArray();
                for (DrawTarget target : DrawTarget.values()) {
                    if ((request.target == null || request.target == target) && board.size(target) > 0) {
                        cleared.put(target.code);
                    }
                }
                board.clear(request.target, "cleared");
                reply.accept(new JSONObject().put("event", "draw").put("ok", true).put("cleared", cleared));
                return;
            }
            board.apply(request);
            reply.accept(new JSONObject().put("event", "draw").put("ok", true)
                .put("target", request.target.code)
                .put("mode", request.add ? "add" : "replace")
                .put("shapes", board.size(request.target)));
        } catch (DrawRequest.Invalid invalid) {
            reply.accept(failure(invalid.getMessage()));
        } catch (JSONException | RuntimeException e) {
            reply.accept(failure(String.valueOf(e.getMessage())));
        }
    }

    private static JSONObject failure(String message) {
        try {
            return new JSONObject().put("event", "draw").put("ok", false).put("error", message);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }
}
