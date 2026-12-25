package local.pcphone;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;

public final class VisionStoreCheck {

    private static int checks;
    private static int failures;
    private static final StationaryPlacement PLACEMENT = new StationaryPlacement();

    public static void main(String[] arguments) throws Exception {
        parsing();
        refusals();
        mergeRules();
        translateItem();
        overlay();
        chip();
        source();
        System.out.println("checks " + checks + ", failures " + failures);
        if (failures > 0) {
            System.exit(1);
        }
    }

    private static CapturePose north(double yawDegrees) {
        double a = Math.toRadians(yawDegrees);
        double[] rotation = {Math.cos(a), 0, -Math.sin(a), -Math.sin(a), 0, -Math.cos(a), 0, 1, 0};
        return new CapturePose(rotation, 0, CameraFov.fromCamera(1, 1.2, 0.9, 1, CameraLens.WIDE), 960, 1280, 0, null, 0);
    }

    private static void parsing() throws VisionResult.Invalid {
        List<VisionResult.Found> found = VisionResult.parse("{\"objects\":["
            + "{\"label\":\"menu\",\"kind\":\"text\",\"text\":\"CARTE DU JOUR\",\"translation\":\"MENU OF THE DAY\",\"box\":{\"x\":0.1,\"y\":0.05,\"w\":0.8,\"h\":0.1}},"
            + "{\"label\":\"coffee cup\",\"detail\":\"white\",\"box\":{\"x\":0.6,\"y\":0.7,\"w\":0.2,\"h\":0.2}},"
            + "{\"same_as\":3,\"detail\":\"brand: Illy\"}]}");
        expect("three objects", 3, found.size());
        expect("text kind", true, found.get(0).text);
        expect("original kept", "CARTE DU JOUR", found.get(0).original);
        expect("translation kept", "MENU OF THE DAY", found.get(0).translation);
        expect("object is the default kind", false, found.get(1).text);
        expect("box read", "[0.600 0.700 0.200 0.200]", found.get(1).box.toString());
        expect("same_as without a box", 3L, found.get(2).sameAs);
        expect("an empty list is fine", 0, VisionResult.parse("{\"objects\":[]}").size());
        VisionBox edge = VisionResult.parse("{\"objects\":[{\"label\":\"a\",\"box\":{\"x\":0.5,\"y\":0,\"w\":0.505,\"h\":1}}]}").get(0).box;
        expect("a box just past the edge is trimmed to it", 1.0, round(edge.x + edge.w));
    }

    private static void refusals() {
        refused("not JSON", "{objects");
        refused("not an object", "[1]");
        refused("objects missing", "{}");
        refused("unknown top field", "{\"objects\":[],\"x\":1}");
        refused("label missing", "{\"objects\":[{\"box\":{\"x\":0,\"y\":0,\"w\":0.1,\"h\":0.1}}]}");
        refused("box missing without same_as", "{\"objects\":[{\"label\":\"a\"}]}");
        refused("box outside the picture", "{\"objects\":[{\"label\":\"a\",\"box\":{\"x\":0.9,\"y\":0,\"w\":0.5,\"h\":0.1}}]}");
        refused("negative size", "{\"objects\":[{\"label\":\"a\",\"box\":{\"x\":0.1,\"y\":0,\"w\":-0.1,\"h\":0.1}}]}");
        refused("bad kind", "{\"objects\":[{\"label\":\"a\",\"kind\":\"face\",\"box\":{\"x\":0,\"y\":0,\"w\":0.1,\"h\":0.1}}]}");
        refused("unknown object field", "{\"objects\":[{\"label\":\"a\",\"name\":\"Bob\",\"box\":{\"x\":0,\"y\":0,\"w\":0.1,\"h\":0.1}}]}");
        refused("same_as not a whole id", "{\"objects\":[{\"same_as\":1.5}]}");
        StringBuilder many = new StringBuilder("{\"objects\":[");
        for (int i = 0; i <= VisionResult.MAX_OBJECTS; i++) {
            many.append(i == 0 ? "" : ",").append("{\"label\":\"a\",\"box\":{\"x\":0,\"y\":0,\"w\":0.1,\"h\":0.1}}");
        }
        refused("too many objects", many.append("]}").toString());
    }

    private static void mergeRules() throws VisionResult.Invalid {
        VisionStore store = new VisionStore();
        VisionStore.Merge first = store.merge(VisionResult.parse("{\"objects\":["
            + "{\"label\":\"coffee cup\",\"box\":{\"x\":0.45,\"y\":0.45,\"w\":0.1,\"h\":0.1}},"
            + "{\"label\":\"sign\",\"kind\":\"text\",\"text\":\"SORTIE\",\"box\":{\"x\":0.1,\"y\":0.1,\"w\":0.2,\"h\":0.05}}]}"), north(0), PLACEMENT, 1);
        expect("two new objects", 2, first.added);
        long cup = store.all().get(0).id;
        VisionStore.Merge again = store.merge(VisionResult.parse("{\"objects\":["
            + "{\"label\":\"Coffee cup\",\"detail\":\"white, half full\",\"box\":{\"x\":0.47,\"y\":0.45,\"w\":0.1,\"h\":0.1}}]}"), north(0), PLACEMENT, 2);
        expect("same label nearby: the same object", 1, again.updated);
        expect("still two known", 2, store.size());
        expect("the detail is added", "white, half full", store.get(cup).detail);
        expect("two sightings", 2, store.get(cup).sightings);
        Sighting latest = PLACEMENT.sight(VisionResult.parse("{\"objects\":[{\"label\":\"c\",\"box\":{\"x\":0.47,\"y\":0.45,\"w\":0.1,\"h\":0.1}}]}").get(0).box, north(0));
        expect("the latest sighting replaces the direction, no average", true, Vectors.angleDegrees(store.get(cup).sighting.centre, latest.centre) < 1e-9);
        expect("and the box: it lands where it was seen last", 0.47, round(PLACEMENT.place(store.get(cup).sighting, north(0)).x));
        VisionStore.Merge elsewhere = store.merge(VisionResult.parse("{\"objects\":["
            + "{\"label\":\"coffee cup\",\"box\":{\"x\":0.45,\"y\":0.45,\"w\":0.1,\"h\":0.1}}]}"), north(40), PLACEMENT, 3);
        expect("same label far away: a second cup", 1, elsewhere.added);
        VisionStore.Merge otherKind = store.merge(VisionResult.parse("{\"objects\":["
            + "{\"label\":\"coffee cup\",\"kind\":\"text\",\"text\":\"coffee cup\",\"box\":{\"x\":0.45,\"y\":0.45,\"w\":0.1,\"h\":0.1}}]}"), north(0), PLACEMENT, 4);
        expect("same label but text instead of object: new", 1, otherKind.added);
        VisionStore.Merge named = store.merge(VisionResult.parse("{\"objects\":["
            + "{\"same_as\":" + cup + ",\"label\":\"espresso cup\",\"detail\":\"short\"}]}"), north(0), PLACEMENT, 5);
        expect("same_as refines by id", 1, named.updated);
        expect("same_as may rename", "espresso cup", store.get(cup).label);
        expect("the richer detail stays", "white, half full", store.get(cup).detail);
        VisionStore.Merge unknown = store.merge(VisionResult.parse("{\"objects\":[{\"same_as\":999,\"detail\":\"x\"}]}"), north(0), PLACEMENT, 6);
        expect("same_as of an unknown id without a box is ignored", 1, unknown.ignored);
        VisionStore.Merge noPose = store.merge(VisionResult.parse("{\"objects\":[{\"label\":\"lamp\",\"box\":{\"x\":0.1,\"y\":0.1,\"w\":0.1,\"h\":0.1}}]}"), null, PLACEMENT, 7);
        expect("no orientation at capture: cannot be placed, ignored", 1, noPose.ignored);
        expect("P1 keeps no position (no location yet)", null, store.get(cup).seenFrom);
        expect("nor a distance", null, store.get(cup).distanceM);
        expect("needing translation: the sign and the text cup", 2, store.needingTranslation().size());
        store.clear();
        expect("clear forgets everything", 0, store.size());
    }

    private static void translateItem() throws VisionResult.Invalid {
        VisionStore store = new VisionStore();
        store.merge(VisionResult.parse("{\"objects\":[{\"label\":\"sign\",\"kind\":\"text\",\"text\":\"SORTIE\",\"box\":{\"x\":0.1,\"y\":0.1,\"w\":0.2,\"h\":0.05}}]}"), north(0), PLACEMENT, 1);
        long sign = store.all().get(0).id;
        VisionStore.Merge merge = store.merge(VisionResult.parse("{\"objects\":[{\"same_as\":" + sign + ",\"translation\":\"EXIT\"}]}"), null, PLACEMENT, 2);
        expect("a translate answer (no picture) refines by id", 1, merge.updated);
        expect("translation stored", "EXIT", store.get(sign).translation);
        expect("nothing left to translate", 0, store.needingTranslation().size());
    }

    private static void overlay() throws VisionResult.Invalid {
        VisionStore store = new VisionStore();
        store.merge(VisionResult.parse("{\"objects\":["
            + "{\"label\":\"menu\",\"kind\":\"text\",\"text\":\"CARTE\",\"translation\":\"MENU\",\"box\":{\"x\":0.1,\"y\":0.1,\"w\":0.8,\"h\":0.1}},"
            + "{\"label\":\"cup\",\"box\":{\"x\":0.6,\"y\":0.7,\"w\":0.2,\"h\":0.2}}]}"), north(0), PLACEMENT, 1);
        List<VisionMark> off = VisionOverlay.marks(store.placedIn(north(0), PLACEMENT), false, "chip");
        expect("translation off: two outlines and the chip", 3, off.size());
        expect("text outlined with its original words", "CARTE", off.get(0).text);
        expect("outline", VisionMark.Kind.OUTLINE, off.get(0).kind);
        expect("chip last", VisionMark.Kind.CHIP, off.get(2).kind);
        List<VisionMark> on = VisionOverlay.marks(store.placedIn(north(0), PLACEMENT), true, null);
        expect("translation on: the text is covered (T1)", VisionMark.Kind.COVER, on.get(0).kind);
        expect("covered by the English translation", "MENU", on.get(0).text);
        expect("objects keep an outline with their label", "cup", on.get(1).text);
        expect("turned away: nothing drawn", 0, VisionOverlay.marks(store.placedIn(north(150), PLACEMENT), true, null).size());
    }

    private static void chip() {
        expect("working continuously", "\ud83d\udd0d transcribing \u00b7 3 waiting \u00b7 5 known", VisionOverlay.chip(true, 3, 0, 5, true, true));
        expect("a photo waiting", "\ud83d\udd0d transcribing \u00b7 4 waiting (1 photo) \u00b7 5 known", VisionOverlay.chip(true, 4, 1, 5, true, true));
        expect("continuous off, draining", "\ud83d\udd0d finishing queue \u00b7 1 waiting \u00b7 6 known", VisionOverlay.chip(true, 1, 0, 6, false, true));
        expect("up to date", "\u2713 up to date \u00b7 6 known", VisionOverlay.chip(false, 0, 0, 6, false, true));
        expect("nobody watching", "\u23f8 no AI watching \u00b7 2 waiting \u00b7 6 known", VisionOverlay.chip(false, 2, 0, 6, true, false));
    }

    private static void source() throws IOException {
        String voice = read("src/local/pcphone/VoiceService.java");
        expect("the socket routes vision lines to VisionCommand", true, voice.contains("VisionCommand.handles(command.trim())") && voice.contains("new VisionCommand(json -> sendTo(out, json))"));
        expect("the listen connection asks for vision items", true, voice.contains("command.trim().equals(\"vision-listen\")")
            && voice.contains("VisionMode.shared.listenerOpened(out, sid, json -> sendTo(out, json), sessions.selected())"));
        expect("a closed listen connection gives its item back", true, voice.contains("VisionMode.shared.listenerClosed(listener, sessions.selected())"));
        expect("a selection change moves the receiver", true, voice.contains("VisionMode.shared.selectionChanged(sessions.selected())"));
        expect("status says whether a listener takes the items", true, voice.contains("\"vision_listener\""));
        String mode = read("src/local/pcphone/VisionMode.java");
        expect("a new receiver gives the held item back", true, mode.contains("afterExpiry(held, queue.giveBack())"));
        expect("items go only to the receiver", true, mode.contains("handOver(item, listeners.send())") && mode.contains("!listeners.present()"));
        expect("the chip follows the receiver", true, mode.contains("frames.intervalOn(), listeners.present())"));
        expect("no separate watch command", false, read("src/local/pcphone/VisionCommand.java").contains("vision-watch")
            || mode.contains("vision-next") || voice.contains("vision-watch"));
        for (String field : new String[] {"\"vision_on\"", "\"translation_on\"", "\"vision_queue\"", "\"vision_known\"", "\"vision_busy\""}) {
            expect("status carries " + field, true, voice.contains(field));
        }
        expect("a conversation switch ends the vision session", true, voice.contains("VisionMode.shared.clear(\"the conversation changed\")"));
        expect("quitting clears it", true, voice.contains("VisionMode.shared.clear(\"the app quits\")"));
        expect("the app no longer reports message deletion", false, voice.contains("message_deleted"));
        String client = read("client/pcphone.js");
        expect("the client no longer prints deletions", false, client.contains("message_deleted"));
        for (String line : new String[] {"'take\\nvision-listen\\n'", "'vision-result '", "'vision-skip '"}) {
            expect("the client sends " + line + " over the socket", true, client.contains(line));
        }
        expect("camera-watch asks for the newest frame, not the held still", true, client.contains("'photo newest '"));
        for (String name : new String[] {"VisionMode", "VisionStore", "VisionQueue", "VisionObject", "VisionCommand"}) {
            String text = read("src/local/pcphone/" + name + ".java");
            boolean persists = text.contains("FileOutputStream") || text.contains("SharedPreferences") || text.contains("SQLite")
                || text.contains("openFileOutput") || text.contains("getFilesDir") || text.contains("Files.write");
            expect(name + " never writes to disk", false, persists);
        }
        expect("sightings are no longer averaged", false, read("src/local/pcphone/VisionStore.java").contains("blend(")
            || read("src/local/pcphone/Sighting.java").contains("blend("));
        String layer = read("src/local/pcphone/DrawingLayer.java");
        int cover = layer.indexOf("if (mark.kind == VisionMark.Kind.COVER) {");
        String coverBranch = cover < 0 ? "" : layer.substring(cover, layer.indexOf("return;", cover));
        expect("the translation has no filled panel behind it", true, cover >= 0 && !coverBranch.contains("drawRoundRect") && !coverBranch.contains("visionFill"));
        expect("the yellow translation keeps a dark outline", true, coverBranch.contains("drawTranslation(canvas, text"));
        expect("the outline is a dark stroke under the yellow fill", true, layer.contains("visionOutline.setStyle(Paint.Style.STROKE)")
            && layer.contains("visionOutline.setColor(VISION_OUTLINE)"));
        expect("object labels keep their dark backing", true, layer.contains("canvas.drawRoundRect(backing, 4 * density, 4 * density, visionFill)"));
        String panel = read("src/local/pcphone/ControlPanel.java");
        expect("the panel has the vision button with the scan glyph", true, panel.contains("GlyphView.Glyph.SCAN") && panel.contains("place(vision,"));
        expect("the panel has the translation button", true, panel.contains("GlyphView.Glyph.TRANSLATE_OFF") && panel.contains("place(translation,"));
        expect("both are greyed and inactive while the camera is off", true, panel.contains("vision.setAlpha(cameraOn ? 1f : DISABLED_ALPHA)")
            && panel.contains("onTapTouch(view, motion, cameraOn, onVision)") && panel.contains("onTapTouch(view, motion, cameraOn, onTranslation)"));
        expect("yellow ring while vision is on", true, panel.contains("shape.setStroke(dp(VISION_RING_DP), VISION_RING)"));
        String glyphs = read("src/local/pcphone/GlyphView.java");
        expect("the glyphs are drawn", true, glyphs.contains("drawScan(canvas)") && glyphs.contains("drawTranslate(canvas, true)"));
        String frames = read("src/local/pcphone/CameraFrames.java");
        expect("interval pictures join the queue", true, frames.contains("VisionMode.shared.pictureTaken(photo, VisionKind.INTERVAL)"));
        expect("snapshots join the queue", true, frames.contains("VisionMode.shared.pictureTaken(photo, VisionKind.SNAPSHOT)"));
        expect("the held photo follows the still-keeping rule", true, read("src/local/pcphone/HeldPhoto.java").contains("HeldPhotoRule.replaces("));
        String logged = read("src/local/pcphone/LoggableCommand.java");
        expect("the log never shows a result's text", true, logged.contains("\"vision-result\"));"));
        expect("people are labelled only person (protocol)", true, read("src/local/pcphone/VisionMode.java").contains("\\\"person\\\""));
    }

    private static void refused(String name, String json) {
        checks++;
        try {
            VisionResult.parse(json);
            failures++;
            System.out.println("FAIL " + name + ": accepted");
        } catch (VisionResult.Invalid expected) {
            return;
        }
    }

    private static double round(double value) {
        return Math.round(value * 1000) / 1000.0;
    }

    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }

    private static void expect(String name, Object wanted, Object actual) {
        checks++;
        if (wanted == null ? actual != null : !wanted.equals(actual)) {
            failures++;
            System.out.println("FAIL " + name + ": wanted " + wanted + ", got " + actual);
        }
    }
}
