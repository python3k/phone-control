package local.pcphone;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.function.Consumer;

// The vision lines of the protocol, from any AI host. Runs on the main thread.
//   vision on|off|status|clear        translation on|off
//   vision-watch                      the app pushes one vision_item at a time to this connection
//   vision-next                       one item now (or empty / busy), without watching
//   vision-result ID {"objects":[...]}   vision-skip ID
final class VisionCommand {

    private final Object connection;
    private final Consumer<JSONObject> reply;

    VisionCommand(Object connection, Consumer<JSONObject> reply) {
        this.connection = connection;
        this.reply = reply;
    }

    static boolean handles(String line) {
        return line.equals("vision") || line.startsWith("vision ") || line.startsWith("vision-") || line.startsWith("translation ");
    }

    void run(String line) {
        VisionMode vision = VisionMode.shared;
        String[] words = line.split(" ", 3);
        String name = words[0];
        String argument = words.length > 1 ? words[1] : "";
        switch (name) {
            case "vision":
                switch (argument) {
                    case "on":
                    case "off":
                        answer(vision.setOn(argument.equals("on"), "vision command"));
                        return;
                    case "clear":
                        vision.clear("vision clear command");
                        answer(null);
                        return;
                    case "status":
                    case "":
                        answer(null);
                        return;
                    default:
                        answer("say vision on, off, status or clear");
                        return;
                }
            case "translation":
                answer(argument.equals("on") || argument.equals("off") ? vision.setTranslation(argument.equals("on"), "translation command")
                    : "say translation on or off");
                return;
            case "vision-watch":
                vision.watch(connection, reply);
                return;
            case "vision-next":
                vision.next(reply);
                return;
            case "vision-result":
                Long id = id(argument);
                if (id == null) {
                    reply.accept(failure("vision_result", "say vision-result ID {json}"));
                } else {
                    vision.result(id, words.length > 2 ? words[2] : "", reply);
                }
                return;
            case "vision-skip":
                Long skipped = id(argument);
                if (skipped == null) {
                    reply.accept(failure("vision_skip", "say vision-skip ID"));
                } else {
                    vision.skip(skipped, reply);
                }
                return;
            default:
                reply.accept(failure("vision", "unknown vision command " + name));
        }
    }

    private void answer(String error) {
        JSONObject status = VisionMode.shared.status("vision");
        try {
            status.put("ok", error == null);
            if (error != null) {
                status.put("error", error);
            }
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        reply.accept(status);
    }

    private static Long id(String text) {
        try {
            long value = Long.parseLong(text.trim());
            return value > 0 ? value : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static JSONObject failure(String event, String message) {
        try {
            return new JSONObject().put("event", event).put("ok", false).put("error", message);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }
}
