package local.pcphone;

import android.content.Context;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.function.Consumer;

// The npc lines of the protocol. Runs on the main thread.
//   npc status|clear|height M|hide N|show N|undo|redo|reset
final class NpcCommand {

    static final String USAGE = "say npc status, clear, height M, hide N, show N, undo, redo or reset";

    private final Context context;
    private final Consumer<JSONObject> reply;

    NpcCommand(Context context, Consumer<JSONObject> reply) {
        this.context = context;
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
                stage.discardCurrent();
                stage.clearPlaced("npc clear command");
                answer(null);
                return;
            case "height":
                answer(words.length > 2 ? stage.setHeight(metres(words[2])) : "say npc height M (metres)");
                return;
            case "hide":
            case "show":
                answer(words.length > 2 ? visibility(stage, choice.equals("hide"), words[2]) : "say npc " + choice + " N (a figure id from npc_ids)");
                return;
            case "undo":
                answer(stage.undo() ? null : "nothing to undo for the figure being adjusted");
                return;
            case "redo":
                answer(stage.redo() ? null : "nothing to redo for the figure being adjusted");
                return;
            case "reset":
                answer(stage.reset() ? null : "no figure being adjusted, or it stands as it was placed");
                return;
            default:
                answer(USAGE);
        }
    }

    // null when done, else why not.
    private static String visibility(NpcStage stage, boolean hide, String text) {
        long id;
        try {
            id = Long.parseLong(text);
        } catch (NumberFormatException e) {
            return "say npc " + (hide ? "hide" : "show") + " N (a figure id from npc_ids)";
        }
        return stage.setHidden(id, hide) ? null : "no placed figure with id " + id;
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
                .put("npc_figures", stage.figureCount())
                .put("npc_ids", stage.figureIdsText()).put("npc_hidden", stage.hiddenIdsText())
                .put("npc_mirrored", stage.mirroredIdsText())
                .put("npc_views", stage.viewCountsText()).put("npc_build_pct", stage.buildPercent())
                .put("npc_3d_source", stage.buildSource()).put("npc_3d_builder", stage.buildBuilder()).put("npc_3d_triangles", stage.buildTriangles())
                .put("npc_3d_views", stage.buildViews())
                .put("npc_mesh_live", NpcMeshSettings.live).put("npc_mesh_shade", NpcMeshSettings.shade)
                .put("npc_figure_modes", stage.figureModesText())
                .put("mesh_queue", NpcMeshes.shared.waitingCount()).put("mesh_building", NpcMeshes.shared.buildingText())
                .put("npc_cutout_ms", stage.cutoutMs()).put("npc_height_m", stage.currentHeightNow()).put("npc_lean_deg", Math.round(stage.currentLeanNow())).put("npc_default_height_m", stage.heightM())
                .put("npc_state", stage.state().name().toLowerCase(java.util.Locale.ROOT)).put("npc_message", stage.message())
                .put("npc_movable", stage.movableNow()).put("camera_zoom", CameraService.pinchZoom)
                .put("npc_selected", stage.selectedNow()).put("npc_can_undo", stage.canUndoNow()).put("npc_can_redo", stage.canRedoNow())
                .put("npc_can_reset", stage.canResetNow())
                .put("pane_fullscreen", PaneFullscreen.shown)
                .put("ar_fps", ArMeter.rounded(ArMeter.shownFps)).put("ar_update_fps", ArMeter.rounded(ArMeter.updateFps))
                .put("ar_frame_fps", ArMeter.rounded(ArMeter.frameFps))
                .put("ar_cpu_pct", ArMeter.rounded(ArMeter.cpuPercent)).put("ar_ms_update", ArMeter.rounded(ArMeter.updateMs))
                .put("ar_ms_picture", ArMeter.rounded(ArMeter.pictureMs)).put("ar_ms_draw", ArMeter.rounded(ArMeter.drawMs))
                .put("ar_ms_gl", ArMeter.rounded(ArMeter.glMs)).put("ar_preview", CameraService.arPreviewPath())
                .put("ar_draw", ArDrawSettings.drawCode(context != null && ArDrawSettings.gpuOn(context)))
                .put("ar_occlusion", context != null && ArDrawSettings.occlusionOn(context))
                .put("ar_occluding", CameraService.arOccluding()).put("ar_ms_occl", ArMeter.rounded(ArMeter.occlMs))
                .put("npc_animated", stage.animatedNow()).put("ar_ms_npc_step", ArMeter.rounded(ArMeter.npcStepMs))
                .put("ar_ms_npc_draw", ArMeter.rounded(ArMeter.npcDrawMs))
                .put("ar_steady", context != null && ArDrawSettings.steadyOn(context)).put("ar_steadying", CameraService.arSteadying())
                .put("ar_shake_raw_px", ArMeter.rounded(ArMeter.shakeRawPx)).put("ar_shake_steady_px", ArMeter.rounded(ArMeter.shakeSteadyPx))
                .put("npc_shadow", NpcGroundSettings.shadow).put("npc_feet_trim", NpcGroundSettings.feetTrim)
                .put("npc_light", NpcGroundSettings.light)
                .put("npc_ground_debug", NpcGroundSettings.debug)
                .put("npc_light_intensity", Float.isNaN(NpcGroundSettings.lightIntensity) ? JSONObject.NULL : (Object) (double) NpcGroundSettings.lightIntensity);
            if (error != null) {
                status.put("error", error);
            }
            reply.accept(status);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }
}
