package local.pcphone;

import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;

// The animation lines of the protocol's npc family, for the animated NPC they target (NpcTargets: the one in the
// full-screen 3D view, NpcView, or the selected animated figure in the AR camera view, ArNpcHost; each with its
// NpcAnimator), answered with {event: npc_anim, ok, error?, open, view, views, model, label, ...state}. Every change is
// also broadcast to all clients as npc_anim_state, so the AI sees what the user did and the other way round. Runs on the
// main thread; the animator's own commands go to the thread that draws it (NpcAnimator.submit) and are answered from
// there, or with an error after ANSWER_MS when the view does not draw (screen off). Also:
//   npc target ar|viewer               which NPC the lines act on from now on (the last one used wins otherwise);
//   npc open [HASH|latest] [LABEL...]  opens a chat 3D file (by its SHA-256, as stored, or the newest) in the full-screen
//                                      view through the app itself (NpcViewerActivity), answered once it is loaded;
//   npc close                          closes it;
//   npc rig-data BASE64 [MODEL]        an NPC plug-in file as JSON (joint range table: rows, corrective drivers: drivers,
//                                      role map: roles, shape names: shapes), kept per model (NpcRigData) and used when
//                                      that model opens; the joint table over the generic profile by role (NpcProfile).
// undo, redo and reset reach the animator only while its target says they belong to the pose (the viewer always, AR in
// Pose mode); otherwise they are the AR figures' placement (NpcCommand), as the AR pane's buttons are.
final class NpcAnimCommand {

    static final long ANSWER_MS = 4000;
    static final long OPEN_MS = 30000;
    static final Set<String> VERBS = new HashSet<>(Arrays.asList("open", "close", "state", "clips", "expressions", "joints", "play", "stop",
        "pause", "resume", "blend", "expression", "look-at", "pose", "reach", "blink", "lock", "unlock", "save-pose", "rig-data", "target",
        "root", "foot", "contact", "floor", "sequence", "hand"));
    static final Set<String> SHARED = new HashSet<>(Arrays.asList("undo", "redo", "reset"));
    private static final String POSE_FOLDER = "npc-poses";

    static volatile Consumer<JSONObject> broadcaster;
    private static final NpcTargets targets = NpcTargets.shared;
    private static volatile Runnable closer;
    private static final List<Runnable> waitingForOpen = new ArrayList<>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private final Context context;
    private final Consumer<JSONObject> reply;

    NpcAnimCommand(Context context, Consumer<JSONObject> reply) {
        this.context = context.getApplicationContext();
        this.reply = reply;
    }

    // The npc line is the animator's: one of its verbs, or undo, redo and reset while the target's pose owns them.
    static boolean handles(String line) {
        String[] words = line.trim().split("\\s+");
        if (words.length < 2 || !words[0].equals("npc")) {
            return false;
        }
        String verb = words[1].toLowerCase(Locale.ROOT);
        return VERBS.contains(verb) || (SHARED.contains(verb) && NpcTargets.posesOwnEdits(targets.active()));
    }

    static boolean open() {
        return targets.active() != null;
    }

    // ---- from the view ----

    // On the view's worker, before the animator is made: the model's kept role map (NpcRigData), so every part of the
    // engine finds its bones by role.
    static void mapRoles(Context context, String modelKey, GlbRig rig) {
        String roles = new NpcRigData(context.getFilesDir()).read(modelKey, NpcRigData.ROLES);
        try {
            NpcRoles.map(rig, roles == null ? null : NpcRoles.mapping(roles));
        } catch (RuntimeException wrong) {
            AppLog.info("npc anim role map not used: " + wrong.getMessage());
        }
    }

    // On the view's worker, before the animator runs: the model's kept plug-in files (its joint table over the generic
    // profile, corrective drivers, shape names) and saved poses.
    static void prepare(Context context, String modelHash, NpcAnimator fresh) {
        NpcRigData data = new NpcRigData(context.getFilesDir());
        try {
            String limits = data.read(modelHash, NpcRigData.LIMITS);
            if (limits != null) {
                fresh.limits(NpcProfile.limits(fresh.rig, limits));
            }
            String drivers = data.read(modelHash, NpcRigData.CORRECTIVES);
            if (drivers != null) {
                fresh.correctives(NpcCorrectives.parse(fresh.rig, drivers));
            }
            String shapes = data.read(modelHash, NpcRigData.SHAPES);
            if (shapes != null) {
                fresh.shapes(NpcMorphNames.parse(shapes));
            }
            String poses = read(new File(new File(context.getFilesDir(), POSE_FOLDER), modelHash + ".json"));
            if (poses != null) {
                fresh.loadSaved(poses);
            }
        } catch (RuntimeException wrong) {
            AppLog.info("npc anim rig data not used: " + wrong.getMessage());
        }
    }

    static void opened(NpcView opened, String modelHash, String modelLabel, NpcAnimator ready) {
        MAIN.post(() -> {
            // Closed while it was loading: nothing would ever let go of it again.
            if (opened.closed()) {
                return;
            }
            targets.viewerOpened(opened);
            AppLog.info("npc anim open model=" + modelHash + " label=" + modelLabel + " joints=" + ready.rig.jointCount);
            List<Runnable> waiting = new ArrayList<>(waitingForOpen);
            waitingForOpen.clear();
            for (Runnable one : waiting) {
                one.run();
            }
            broadcastState();
        });
    }

    static void closed(NpcView gone) {
        MAIN.post(() -> {
            if (!targets.viewerClosed(gone)) {
                return;
            }
            closer = null;
            AppLog.info("npc anim closed");
            targetsChanged();
        });
    }

    // The selected animated AR figure (ArNpcHost), or null when there is none any more. Main thread.
    static void arTarget(NpcTarget target) {
        if (targets.of(NpcTarget.AR) == target) {
            return;
        }
        targets.ar(target);
        AppLog.info("npc anim ar target " + (target == null ? "none" : target.model() + " " + target.label()));
        targetsChanged();
    }

    // The user steered this view's NPC (touch or prompt): the commands follow it. Main thread.
    static void used(NpcTarget target) {
        if (target != null) {
            targets.prefer(target.view());
        }
    }

    // Every client hears which NPC the commands act on now, or that none is animated.
    private static void targetsChanged() {
        if (targets.active() != null) {
            broadcastState();
            return;
        }
        Consumer<JSONObject> out = broadcaster;
        if (out != null) {
            try {
                out.accept(new JSONObject().put("event", "npc_anim_state").put("open", false).put("views", targets.available()));
            } catch (JSONException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    // The viewer that shows the NPC view registers how to close it.
    static void closer(Runnable close) {
        closer = close;
    }

    // ---- lines ----

    void run(String line) {
        run(line, null);
    }

    // target: the NPC this line is for (the user's controls), or null for the one the commands act on (NpcTargets).
    private void run(String line, NpcTarget chosen) {
        String rest = line.trim().substring(3).trim();
        String verb = rest.split("\\s+")[0].toLowerCase(Locale.ROOT);
        switch (verb) {
            case "target":
                target(rest);
                return;
            case "open":
                openModel(rest);
                return;
            case "close":
                Runnable close = closer;
                if (close == null) {
                    answer(false, "no NPC view is open", "");
                    return;
                }
                close.run();
                answer(true, null, "");
                return;
            case "rig-data":
                rigData(rest);
                return;
            default:
                break;
        }
        NpcTarget shown = chosen != null ? chosen : targets.active();
        NpcAnimator now = shown == null ? null : shown.animator();
        if (now == null) {
            answer(false, "no NPC is open: say npc open latest, or pcphone npc load FILE.glb, or place a rigged GLB in the AR camera view", "", shown);
            return;
        }
        boolean[] answered = {false};
        now.submit(() -> {
            NpcAnimator.Result result = now.run(rest);
            String state = result.json;
            if (verb.equals("save-pose") && result.ok) {
                save(now, shown.model());
            }
            MAIN.post(() -> {
                if (answered[0]) {
                    return;
                }
                answered[0] = true;
                answer(result.ok, result.error, state, shown);
                if (result.ok && changes(verb)) {
                    broadcastFrom(state, shown);
                }
            });
        });
        shown.wake();
        MAIN.postDelayed(() -> {
            if (!answered[0]) {
                answered[0] = true;
                answer(false, NpcTarget.AR.equals(shown.view())
                    ? "the AR camera view is not drawing (camera off, AR paused or the app in the background); the command runs when it draws again"
                    : "the 3D view is not drawing (screen off or the app in the background); the command runs when it draws again", "", shown);
            }
        }, ANSWER_MS);
    }

    // npc target ar|viewer: the lines act on that view's NPC from now on.
    private void target(String rest) {
        String[] words = rest.split("\\s+");
        String wanted = words.length > 1 ? words[1].toLowerCase(Locale.ROOT) : "";
        if (!targets.prefer(wanted)) {
            answer(false, "say npc target ar (the selected figure in the AR camera view) or npc target viewer (the full-screen 3D view)", "");
            return;
        }
        NpcTarget now = targets.of(wanted);
        if (now == null) {
            answer(false, NpcTarget.AR.equals(wanted) ? "no animated figure is selected in the AR camera view (place a rigged GLB with 3D+ long press, or tap its thumbnail)"
                : "no NPC view is open: say npc open latest", "", null);
            return;
        }
        AppLog.info("npc anim target " + wanted);
        stateNow(now);
    }

    private static boolean changes(String verb) {
        return !verb.equals("state") && !verb.equals("clips") && !verb.equals("expressions") && !verb.equals("joints");
    }

    private void openModel(String rest) {
        String[] words = rest.split("\\s+", 3);
        String wanted = words.length > 1 ? words[1] : "latest";
        String name = words.length > 2 ? words[2] : "";
        String found = wanted.equals("latest") ? latest(context) : wanted.toLowerCase(Locale.ROOT);
        if (found == null || !found.matches("[0-9a-f]{64}") || !ChatModelFiles.file(context, found).isFile()) {
            answer(false, wanted.equals("latest") ? "no 3D file in the chat yet; pcphone npc load FILE.glb sends one"
                : "no chat 3D file " + wanted + " (its SHA-256); pcphone npc load FILE.glb sends one", "");
            return;
        }
        if (!NpcView.rigged(context, found)) {
            answer(false, "that 3D file has no skeleton or animations, so it cannot be animated (it opens as a still in the chat)", "");
            return;
        }
        NpcTarget viewer = targets.of(NpcTarget.VIEWER);
        if (viewer != null && found.equals(viewer.model()) && viewer.animator() != null) {
            targets.prefer(NpcTarget.VIEWER);
            answer(true, null, "");
            return;
        }
        Runnable close = closer;
        if (close != null) {
            close.run();
        }
        boolean[] answered = {false};
        waitingForOpen.add(() -> {
            if (!answered[0]) {
                answered[0] = true;
                stateNow(targets.of(NpcTarget.VIEWER));
            }
        });
        MAIN.postDelayed(() -> {
            if (!answered[0]) {
                answered[0] = true;
                answer(false, "the NPC view did not open within " + OPEN_MS / 1000 + " s (the phone locked, or the app may not start screens from the background)", "");
            }
        }, OPEN_MS);
        try {
            context.startActivity(new Intent(context, NpcViewerActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(NpcViewerActivity.HASH, found).putExtra(NpcViewerActivity.LABEL, name));
            AppLog.info("npc anim opening model=" + found);
        } catch (RuntimeException e) {
            answered[0] = true;
            answer(false, "the NPC view could not be started: " + e.getMessage(), "");
        }
    }

    // The state of this target's animator, from its thread.
    private void stateNow(NpcTarget shown) {
        NpcAnimator now = shown == null ? null : shown.animator();
        if (now == null) {
            answer(false, "the NPC view closed again", "", null);
            return;
        }
        now.submit(() -> {
            String state = now.stateJson();
            MAIN.post(() -> answer(true, null, state, shown));
        });
        shown.wake();
    }

    // npc rig-data BASE64 [MODEL]: an NPC plug-in file for that model (its SHA-256; without one, the NPC the commands act
    // on now), kept per model and used from its next opening; a joint table, drivers or shape names also at once on the
    // open NPC of that model.
    private void rigData(String rest) {
        String[] words = rest.split("\\s+");
        if (words.length < 2) {
            answer(false, "say npc rig-data BASE64 [MODEL] (a joint_ranges.json, corrective_drivers.json, role map or shape names, base64)", "");
            return;
        }
        String json;
        try {
            json = new String(java.util.Base64.getDecoder().decode(words[1]), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            answer(false, "rig-data is not base64", "");
            return;
        }
        String kind = NpcRigData.kind(json);
        if (kind == null) {
            answer(false, "rig-data must be a joint range table (rows), corrective driver table (drivers), role map (roles) or shape names (shapes)", "");
            return;
        }
        try {
            JsonText.parse(json.trim());
        } catch (IllegalArgumentException e) {
            answer(false, "rig-data JSON does not parse: " + e.getMessage(), "");
            return;
        }
        NpcTarget shown = targets.active();
        String model = words.length > 2 ? words[2].toLowerCase(Locale.ROOT) : shown == null ? null : shown.model();
        if (!NpcRigData.validModel(model)) {
            answer(false, "say which model the rig data is for: npc rig-data BASE64 MODEL (its SHA-256), or open the NPC first", "");
            return;
        }
        try {
            new NpcRigData(context.getFilesDir()).keep(model, kind, json);
        } catch (IOException e) {
            answer(false, "rig-data not kept: " + e.getMessage(), "");
            return;
        }
        AppLog.info("npc anim rig-data kept: " + kind + " for " + model + " (" + json.length() + " chars)");
        NpcAnimator now = shown == null || !model.equals(shown.model()) ? null : shown.animator();
        if (now == null || kind.equals(NpcRigData.ROLES)) {
            answer(true, null, "\"kept\":" + NpcAnimator.quote(kind) + ",\"for\":" + NpcAnimator.quote(model) + ",");
            return;
        }
        now.submit(() -> {
            String info;
            try {
                if (kind.equals(NpcRigData.LIMITS)) {
                    NpcLimits limits = NpcProfile.limits(now.rig, json);
                    now.limits(limits);
                    info = "\"kept\":\"limits\",\"rows_used\":" + limits.rows + ",";
                } else if (kind.equals(NpcRigData.SHAPES)) {
                    now.shapes(NpcMorphNames.parse(json));
                    info = "\"kept\":\"shapes\",";
                } else {
                    NpcCorrectives drivers = NpcCorrectives.parse(now.rig, json);
                    now.correctives(drivers);
                    info = "\"kept\":\"correctives\",\"drivers_used\":" + drivers.count() + ",\"drivers_skipped\":" + drivers.skipped + ",";
                }
            } catch (IllegalArgumentException e) {
                String why = e.getMessage();
                MAIN.post(() -> answer(false, why, "", shown));
                return;
            }
            String state = info + now.stateJson();
            MAIN.post(() -> answer(true, null, state, shown));
        });
        shown.wake();
    }

    private void save(NpcAnimator now, String model) {
        String json = now.savedJson();
        if (model == null || !model.matches("[0-9A-Za-z_-]+")) {
            return;
        }
        File folder = new File(context.getFilesDir(), POSE_FOLDER);
        try {
            if (folder.isDirectory() || folder.mkdirs()) {
                Files.write(new File(folder, model + ".json").toPath(), json.getBytes(StandardCharsets.UTF_8));
            }
        } catch (IOException e) {
            AppLog.info("npc anim saved poses not kept: " + e.getMessage());
        }
    }

    // The newest chat 3D file (by its file's time), or null.
    static String latest(Context context) {
        File[] files = ChatImageFiles.folder(context).listFiles();
        if (files == null) {
            return null;
        }
        File best = null;
        for (File file : files) {
            if (!file.getName().matches("[0-9a-f]{64}") || (best != null && file.lastModified() <= best.lastModified())) {
                continue;
            }
            byte[] head = new byte[ChatModels.HEAD_BYTES];
            int length;
            try (InputStream in = new FileInputStream(file)) {
                length = Math.max(0, in.read(head));
            } catch (IOException e) {
                continue;
            }
            if (ChatModels.formatOf(head, length) != null) {
                best = file;
            }
        }
        return best == null ? null : best.getName();
    }

    private static String read(File file) {
        if (!file.isFile()) {
            return null;
        }
        try {
            return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }

    private void answer(boolean ok, String error, String state) {
        answer(ok, error, state, targets.active());
    }

    // about: the NPC the answer is about (its view, model and label), or null for none.
    private void answer(boolean ok, String error, String state, NpcTarget about) {
        reply.accept(message("npc_anim", ok, error, state, about));
    }

    private static JSONObject message(String event, boolean ok, String error, String state, NpcTarget about) {
        try {
            JSONObject json = new JSONObject("{" + state + (state.isEmpty() || state.endsWith(",") ? "" : ",") + "\"event\":" + JSONObject.quote(event) + "}");
            json.put("ok", ok).put("open", about != null && about.animator() != null).put("views", targets.available())
                .put("target", targets.preferred());
            if (about != null) {
                json.put("view", about.view()).put("model", about.model()).put("label", about.label())
                    .put("edits", about.posesOwnEdits() ? "pose" : "placement");
            }
            if (error != null) {
                json.put("error", error);
            }
            return json;
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void broadcastFrom(String state, NpcTarget about) {
        Consumer<JSONObject> out = broadcaster;
        if (out != null) {
            out.accept(message("npc_anim_state", true, null, state, about));
        }
    }

    // From a view's own controls: one npc line (without "npc") for that view's NPC, answered to done on the main thread,
    // broadcast and kept as the protocol's lines are; the commands follow the NPC the user steers.
    static void local(Context context, NpcTarget target, String line, Consumer<JSONObject> done) {
        targets.prefer(target.view());
        new NpcAnimCommand(context, done).run("npc " + line, target);
    }

    // Tells every client the state now (after a drag by the user).
    static void announce() {
        MAIN.post(NpcAnimCommand::broadcastState);
    }

    private static void broadcastState() {
        NpcTarget shown = targets.active();
        NpcAnimator now = shown == null ? null : shown.animator();
        if (now == null) {
            return;
        }
        now.submit(() -> {
            String state = now.stateJson();
            MAIN.post(() -> broadcastFrom(state, shown));
        });
        shown.wake();
    }
}
