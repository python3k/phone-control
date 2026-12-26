package local.pcphone;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.function.Consumer;

// The npc lines of the protocol. Runs on the main thread.
//   npc status|clear|height M
final class NpcCommand {

    static final String USAGE = "say npc status, clear or height M";

    private final Consumer<JSONObject> reply;

    NpcCommand(Consumer<JSONObject> reply) {
        this.reply = reply;
    }

    static boolean handles(String line) {
        return line.equals("npc") || line.startsWith("npc ");
    }

    void run(String line) {
        String[] words = line.trim().split("\\s+");
        String choice = words.length > 1 ? words[1] : "status";
        NpcStage stage = NpcStage.shared;
        switch (choice) {
            case "status":
                answer(null);
                return;
            case "clear":
                stage.discardPending();
                stage.clearPlaced("npc clear command");
                answer(null);
                return;
            case "height":
                answer(words.length > 2 ? stage.setHeight(metres(words[2])) : "say npc height M (metres)");
                return;
            default:
                answer(USAGE);
        }
    }

    private static double metres(String text) {
        try {
            return Double.parseDouble(text);
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    private void answer(String error) {
        NpcStage stage = NpcStage.shared;
        try {
            JSONObject status = new JSONObject().put("event", "npc").put("ok", error == null)
                .put("npc_pending", stage.pendingNow()).put("npc_placed", stage.placedCount())
                .put("npc_cutout_ms", stage.cutoutMs()).put("npc_height_m", stage.heightM())
                .put("npc_state", stage.state().name().toLowerCase(java.util.Locale.ROOT)).put("npc_message", stage.message())
                .put("npc_movable", stage.movableNow()).put("npc_locked", stage.lockedNow()).put("camera_zoom", CameraService.pinchZoom)
                .put("pane_fullscreen", PaneFullscreen.shown);
            if (error != null) {
                status.put("error", error);
            }
            reply.accept(status);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }
}
