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

// The animation lines of the protocol's npc family, for the NPC open in the full-screen 3D view (NpcView with its
// NpcAnimator), answered with {event: npc_anim, ok, error?, open, model, label, ...state}. Every change is also broadcast
// to all clients as npc_anim_state, so the AI sees what the user did and the other way round. Runs on the main thread;
// the animator's own commands go to the GL thread (NpcAnimator.submit) and are answered from there, or with an error
// after ANSWER_MS when the view does not draw (screen off). Also:
//   npc open [HASH|latest] [LABEL...]  opens a chat 3D file (by its SHA-256, as stored, or the newest) in the full-screen
//                                      view through the app itself (NpcViewerActivity), answered once it is loaded;
//   npc close                          closes it;
//   npc rig-data BASE64                a joint range table (rows) or corrective driver table (drivers) as JSON, kept in
//                                      the app's own files and used for every NPC opened after it, and the open one.
// undo, redo and reset reach the animator only while an NPC view is open; otherwise they are the AR figures' (NpcCommand).
final class NpcAnimCommand {

    static final long ANSWER_MS = 4000;
    static final long OPEN_MS = 30000;
    static final Set<String> VERBS = new HashSet<>(Arrays.asList("open", "close", "state", "clips", "expressions", "joints", "play", "stop",
        "pause", "resume", "blend", "expression", "look-at", "pose", "reach", "blink", "lock", "unlock", "save-pose", "rig-data"));
    static final Set<String> SHARED = new HashSet<>(Arrays.asList("undo", "redo", "reset"));
    private static final String RIG_FOLDER = "npc-rig";
    private static final String POSE_FOLDER = "npc-poses";

    static volatile Consumer<JSONObject> broadcaster;
    private static volatile NpcView view;
    private static volatile NpcAnimator animator;
    private static volatile String hash;
    private static volatile String label = "";
    private static volatile Runnable closer;
    private static final List<Runnable> waitingForOpen = new ArrayList<>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private final Context context;
    private final Consumer<JSONObject> reply;

    NpcAnimCommand(Context context, Consumer<JSONObject> reply) {
        this.context = context.getApplicationContext();
        this.reply = reply;
    }

    // The npc line is the animator's: one of its verbs, or undo, redo and reset while an NPC view is open.
    static boolean handles(String line) {
        String[] words = line.trim().split("\\s+");
        if (words.length < 2 || !words[0].equals("npc")) {
            return false;
        }
        String verb = words[1].toLowerCase(Locale.ROOT);
        return VERBS.contains(verb) || (SHARED.contains(verb) && animator != null);
    }

    static boolean open() {
        return animator != null;
    }

    // ---- from the view ----

    // On the view's worker, before the animator runs: the kept joint limits, corrective drivers and saved poses.
    static void prepare(Context context, String modelHash, NpcAnimator fresh) {
        String limits = read(new File(new File(context.getFilesDir(), RIG_FOLDER), "limits.json"));
        String drivers = read(new File(new File(context.getFilesDir(), RIG_FOLDER), "correctives.json"));
        try {
            if (limits != null) {
                fresh.limits(NpcLimits.parse(fresh.rig, limits));
            }
            if (drivers != null) {
                fresh.correctives(NpcCorrectives.parse(fresh.rig, drivers));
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
            view = opened;
            hash = modelHash;
            label = modelLabel == null ? "" : modelLabel;
            animator = ready;
            AppLog.info("npc anim open model=" + modelHash);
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
            if (view != gone) {
                return;
            }
            view = null;
            animator = null;
            closer = null;
            AppLog.info("npc anim closed");
            Consumer<JSONObject> out = broadcaster;
            if (out != null) {
                try {
                    out.accept(new JSONObject().put("event", "npc_anim_state").put("open", false));
                } catch (JSONException e) {
                    throw new IllegalStateException(e);
                }
            }
        });
    }

    // The viewer that shows the NPC view registers how to close it.
    static void closer(Runnable close) {
        closer = close;
    }

    // ---- lines ----

    void run(String line) {
        String rest = line.trim().substring(3).trim();
        String verb = rest.split("\\s+")[0].toLowerCase(Locale.ROOT);
        switch (verb) {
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
        NpcAnimator now = animator;
        NpcView shown = view;
        if (now == null || shown == null) {
            answer(false, "no NPC is open: say npc open latest, or pcphone npc load FILE.glb", "");
            return;
        }
        boolean[] answered = {false};
        now.submit(() -> {
            NpcAnimator.Result result = now.run(rest);
            String state = result.json;
            if (verb.equals("save-pose") && result.ok) {
                save(now);
            }
            MAIN.post(() -> {
                if (answered[0]) {
                    return;
                }
                answered[0] = true;
                answer(result.ok, result.error, state);
                if (result.ok && changes(verb)) {
                    broadcastFrom(state);
                }
            });
        });
        shown.wake();
        MAIN.postDelayed(() -> {
            if (!answered[0]) {
                answered[0] = true;
                answer(false, "the 3D view is not drawing (screen off or the app in the background); the command runs when it draws again", "");
            }
        }, ANSWER_MS);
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
        if (found.equals(hash) && animator != null) {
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
                stateNow();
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

    // The state of the open animator, from its thread.
    private void stateNow() {
        NpcAnimator now = animator;
        if (now == null) {
            answer(false, "the NPC view closed again", "");
            return;
        }
        now.submit(() -> {
            String state = now.stateJson();
            MAIN.post(() -> answer(true, null, state));
        });
        NpcView shown = view;
        if (shown != null) {
            shown.wake();
        }
    }

    private void rigData(String rest) {
        String[] words = rest.split("\\s+");
        if (words.length < 2) {
            answer(false, "say npc rig-data BASE64 (a joint_ranges.json or corrective_drivers.json, base64)", "");
            return;
        }
        String json;
        try {
            json = new String(java.util.Base64.getDecoder().decode(words[1]), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            answer(false, "rig-data is not base64", "");
            return;
        }
        String kind = json.contains("\"drivers\"") ? "correctives" : json.contains("\"rows\"") ? "limits" : null;
        if (kind == null) {
            answer(false, "rig-data must be a joint range table (rows) or a corrective driver table (drivers)", "");
            return;
        }
        try {
            JsonText.parse(json.trim());
        } catch (IllegalArgumentException e) {
            answer(false, "rig-data JSON does not parse: " + e.getMessage(), "");
            return;
        }
        File folder = new File(context.getFilesDir(), RIG_FOLDER);
        try {
            if (!folder.isDirectory() && !folder.mkdirs()) {
                throw new IOException("no folder");
            }
            Files.write(new File(folder, kind + ".json").toPath(), json.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            answer(false, "rig-data not kept: " + e.getMessage(), "");
            return;
        }
        AppLog.info("npc anim rig-data kept: " + kind + " (" + json.length() + " chars)");
        NpcAnimator now = animator;
        if (now == null) {
            answer(true, null, "\"kept\":" + NpcAnimator.quote(kind) + ",");
            return;
        }
        now.submit(() -> {
            String info;
            try {
                if (kind.equals("limits")) {
                    NpcLimits limits = NpcLimits.parse(now.rig, json);
                    now.limits(limits);
                    info = "\"kept\":\"limits\",\"rows_used\":" + limits.rows + ",";
                } else {
                    NpcCorrectives drivers = NpcCorrectives.parse(now.rig, json);
                    now.correctives(drivers);
                    info = "\"kept\":\"correctives\",\"drivers_used\":" + drivers.count() + ",\"drivers_skipped\":" + drivers.skipped + ",";
                }
            } catch (IllegalArgumentException e) {
                String why = e.getMessage();
                MAIN.post(() -> answer(false, why, ""));
                return;
            }
            String state = info + now.stateJson();
            MAIN.post(() -> answer(true, null, state));
        });
        NpcView shown = view;
        if (shown != null) {
            shown.wake();
        }
    }

    private void save(NpcAnimator now) {
        String json = now.savedJson();
        String model = hash;
        if (model == null) {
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
        reply.accept(message("npc_anim", ok, error, state));
    }

    private static JSONObject message(String event, boolean ok, String error, String state) {
        try {
            JSONObject json = new JSONObject("{" + state + (state.isEmpty() || state.endsWith(",") ? "" : ",") + "\"event\":" + JSONObject.quote(event) + "}");
            json.put("ok", ok).put("open", animator != null);
            if (animator != null) {
                json.put("model", hash).put("label", label);
            }
            if (error != null) {
                json.put("error", error);
            }
            return json;
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void broadcastFrom(String state) {
        Consumer<JSONObject> out = broadcaster;
        if (out != null) {
            out.accept(message("npc_anim_state", true, null, state));
        }
    }

    // From the view's own controls: one npc line (without "npc") answered to done on the main thread, broadcast and
    // kept as the protocol's lines are.
    static void local(Context context, String line, Consumer<JSONObject> done) {
        new NpcAnimCommand(context, done).run("npc " + line);
    }

    // Tells every client the state now (after a drag by the user).
    static void announce() {
        MAIN.post(NpcAnimCommand::broadcastState);
    }

    private static void broadcastState() {
        NpcAnimator now = animator;
        if (now == null) {
            return;
        }
        now.submit(() -> {
            String state = now.stateJson();
            MAIN.post(() -> broadcastFrom(state));
        });
        NpcView shown = view;
        if (shown != null) {
            shown.wake();
        }
    }
}
