package local.pcphone;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

public final class ChatModelCheck {

    private static final long LEASE = 60000;
    private static int checks;
    private static int failures;

    public static void main(String[] args) throws IOException {
        names();
        formats();
        viewSet();
        upload();
        turning();
        wiring();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void names() {
        String text = "```views\ntitle: Figurine\n![front](model:0)\n```";
        String stored = ChatModels.withStoredNames(text, Collections.singletonList(hash('a')));
        expect("a sent 3D file gets its stored name", "```views\ntitle: Figurine\n![front](chat-model:" + hash('a') + ")\n```", stored);
        expect("images keep their own numbering", "![x](attachment:0)", ChatModels.withStoredNames("![x](attachment:0)", Collections.singletonList(hash('a'))));
        expect("an unknown number stays", "![x](model:3)", ChatModels.withStoredNames("![x](model:3)", Collections.singletonList(hash('a'))));
        expect("images and 3D files side by side", "![p](chat-image:" + hash('b') + ") ![m](chat-model:" + hash('a') + ")",
            ChatModels.withStoredNames(ChatImages.withStoredNames("![p](attachment:0) ![m](model:0)", Collections.singletonList(hash('b'))),
                Collections.singletonList(hash('a'))));
        expect("stored hash", hash('a'), ChatModels.storedHash("chat-model:" + hash('a')));
        expect("an image is no 3D file", null, ChatModels.storedHash("chat-image:" + hash('a')));
        expect("a short hash is none", null, ChatModels.storedHash("chat-model:abc"));
        expect("the sweep keeps 3D files", new HashSet<>(Arrays.asList(hash('a'), hash('b'))),
            ChatImages.storedHashes("![p](chat-image:" + hash('b') + ")\n" + stored));
        SessionDirectory directory = new SessionDirectory(LEASE);
        directory.connectionOpened("s", "first", true, 0);
        long id = directory.addMessage("s", SessionDirectory.FROM_CLAUDE, stored, false, -1, false, true, 1000);
        expect("a message names its 3D file", Collections.singleton(hash('a')), directory.storedImages());
        directory.deleteByUser("s", id, 2000);
        expect("deleting the message frees its 3D file", Collections.emptySet(), directory.storedImages());
    }

    private static void formats() {
        expect("ply", MeshFiles.Format.PLY, format("ply\nformat binary_little_endian 1.0\n"));
        expect("glb", MeshFiles.Format.GLB, format("glTF\u0002\u0000\u0000\u0000"));
        expect("obj", MeshFiles.Format.OBJ, format("# made by hand\nmtllib a.mtl\no cube\nv 0 0 0\nv 1 0 0\n"));
        expect("text without vertices is no obj", null, format("hello\nworld\n"));
        expect("binary junk is no obj", null, format("v 0 0 0\u0000\u0001"));
        expect("a png is no 3D file", null, format("\u0089PNG\r\n"));
        expect("empty", null, ChatModels.formatOf(new byte[0], 0));
        expect("names MeshFiles reads", "chat.obj chat.ply chat.glb", ChatModels.nameFor(MeshFiles.Format.OBJ) + " "
            + ChatModels.nameFor(MeshFiles.Format.PLY) + " " + ChatModels.nameFor(MeshFiles.Format.GLB));
        expect("each name reads back as its format", true, MeshFiles.formatOf(ChatModels.nameFor(MeshFiles.Format.OBJ)) == MeshFiles.Format.OBJ
            && MeshFiles.formatOf(ChatModels.nameFor(MeshFiles.Format.GLB)) == MeshFiles.Format.GLB);
        expect("the limit is the mesh file limit", MeshFiles.MAX_BYTES, ChatModels.MAX_BYTES);
    }

    private static void viewSet() {
        String text = "Here:\n```views\ntitle: Figurine\n![front](chat-model:" + hash('a') + ")\n```";
        List<Markdown.Block> blocks = Markdown.blocks(text);
        expect("a 3D file makes a views block", Markdown.Kind.VIEWS, blocks.get(1).kind);
        ViewSet set = ViewSet.parse(blocks.get(1).text);
        expect("the set knows its 3D file", "chat-model:" + hash('a'), set.model().source);
        expect("pictures only have none", null, ViewSet.parse("![0°](chat-image:" + hash('b') + ")").model());
        expect("plain text says 3D view", "Here:\nFigurine\n3D view: front", Markdown.plainText(text));
        expect("plain text without label", "3D view", Markdown.plainText("```views\n![](chat-model:" + hash('a') + ")\n```"));
        expect("a message with a 3D file has views", true, ChatImages.hasViews(text));
        expect("the voice never reads it", "Here: Details are in the chat.", SpokenText.of(text));
    }

    private static void upload() throws IOException {
        File folder = Files.createTempDirectory("chat-model-check").toFile();
        byte[] glb = glb(200_000);
        ModelUpload upload = new ModelUpload(folder);
        send(upload, glb);
        ModelUpload.Taken taken = upload.take(true);
        expect("no problem", null, taken.problem);
        expect("one 3D file", 1, taken.models.size());
        ModelUpload.Model model = taken.models.get(0);
        expect("its format", MeshFiles.Format.GLB, model.format);
        expect("its hash is the bytes' SHA-256", ChatImages.hash(glb), model.hash);
        expect("the bytes arrive whole on disk", true, Arrays.equals(glb, Files.readAllBytes(model.file.toPath())));
        expect("the hashes for the stored names", Collections.singletonList(ChatImages.hash(glb)), taken.hashes());
        taken.discard();
        expect("discard deletes the file", false, model.file.exists());
        expect("taking empties the upload", 0, upload.take(true).models.size());

        send(upload, glb);
        expect("only inside a views block", "a 3D file is shown only inside a ```views block", upload.take(false).problem);
        expect("a refused file is deleted", 0, leftovers(folder));
        send(upload, glb);
        send(upload, glb(10));
        expect("one 3D file per message", "more than 1 3D file in one message", upload.take(true).problem);
        expect("both are deleted", 0, leftovers(folder));
        send(upload, "not a model at all".getBytes(StandardCharsets.UTF_8));
        expect("not a 3D file", "the 3D file is not an OBJ, PLY or GLB file", upload.take(true).problem);
        upload.accept("model-chunk @@@@");
        upload.accept("model-end");
        expect("broken base64", "a 3D file chunk is not valid base64", upload.take(true).problem);
        upload.accept(ModelUpload.CHUNK + Base64.getEncoder().encodeToString(glb(10)));
        expect("an unclosed file", "a 3D file was not closed with model-end", upload.take(true).problem);
        expect("the unclosed file is deleted", 0, leftovers(folder));
        upload.accept(ModelUpload.END);
        expect("an empty file", "the 3D file 1 is empty", upload.take(true).problem);
        upload.accept(ModelUpload.CHUNK + Base64.getEncoder().encodeToString(glb(10)));
        upload.discard();
        expect("a dropped connection leaves nothing", 0, leftovers(folder));
        expect("upload lines are recognised", true, ModelUpload.handles("model-chunk AAAA") && ModelUpload.handles("model-end"));
        expect("image lines are not", false, ModelUpload.handles("image-chunk AAAA") || ModelUpload.handles("image-end") || ModelUpload.handles("model-endless"));
        expect("model lines are not image lines", false, ImageUpload.handles("model-chunk AAAA") || ImageUpload.handles("model-end"));
        tooLarge(folder);
        folder.delete();
    }

    private static void tooLarge(File folder) {
        ModelUpload upload = new ModelUpload(folder);
        byte[] chunk = new byte[48 * 1024];
        chunk[0] = 'g';
        chunk[1] = 'l';
        chunk[2] = 'T';
        chunk[3] = 'F';
        String line = ModelUpload.CHUNK + Base64.getEncoder().encodeToString(chunk);
        long sent = 0;
        while (sent <= ChatModels.MAX_BYTES) {
            upload.accept(line);
            sent += chunk.length;
        }
        upload.accept(ModelUpload.END);
        expect("over the limit", "the 3D file is larger than 64 MB", upload.take(true).problem);
        expect("the partial file is deleted", 0, leftovers(folder));
    }

    private static void turning() {
        ModelTurn turn = new ModelTurn();
        turn.drag(-500, 0, 1000, 2000);
        expect("half a sweep to the left is half a turn forward", 180.0, turn.azimuth);
        turn.drag(750, 0, 1000, 2000);
        expect("turning back wraps below 0", 270.0, turn.azimuth);
        turn.drag(0, 500, 1000, 2000);
        expect("dragging down shows it from above", 45.0, turn.elevation);
        turn.drag(0, 1000, 1000, 2000);
        expect("the vertical turn goes on past straight above", 135.0, turn.elevation);
        turn.drag(0, 1000, 1000, 2000);
        expect("and round under (kept between -180 and 180)", -135.0, turn.elevation);
        turn.drag(0, -2000, 1000, 2000);
        expect("back up the other way, no stop", -315.0 + 360, turn.elevation + 0.0);
        turn.drag(0, 3000, 1000, 2000);
        expect("a full turn and more comes round to the same view", 45.0 + 270 - 360, turn.elevation);
        double before = turn.elevation;
        turn.drag(10, 10, 0, 0);
        expect("no size, no turn", before, turn.elevation);
        expect("wrap", 10.0, ModelTurn.wrap(370));
        expect("wrap negative", 350.0, ModelTurn.wrap(-10));
        overThePoles();
        ModelTurn back = new ModelTurn();
        back.drag(300, 700, 1000, 2000);
        back.zoomAt(2f, 100, 100, 500, 1000);
        back.twistFrom(0);
        back.twistTo(20);
        back.twistTo(60);
        back.reset();
        expect("reset view: front, level, upright, fitted, centred", true, back.azimuth == 0 && back.elevation == 0 && back.roll == 0 && back.zoom == 1f
            && back.panX == 0 && back.panY == 0);
        turn.pinch(10f);
        expect("zoom at most the cap", ModelTurn.MOST_ZOOM, turn.zoom);
        turn.pinch(0.01f);
        expect("zoom never below the fitted size", 1f, turn.zoom);
        expect("moving frames are small", ModelTurn.MOVING_PX, ModelTurn.frameHeight(2200, 1f, true));
        expect("a still frame is as large as shown, within the cap", ModelTurn.FULL_MAX_PX, ModelTurn.frameHeight(2200, 1f, false));
        expect("a small view draws its own size", 500, ModelTurn.frameHeight(500, 1f, false));
        expect("zoom asks for more pixels", 800, ModelTurn.frameHeight(400, 2f, false));
        expect("never zero", 1, ModelTurn.frameHeight(0, 1f, true));
        twisting();
        zoomingAtFocus();
    }

    // Where a point q of the frame (fitted pixels from its centre) is shown on a view centred at (cx, cy), the way
    // ModelViewer.onDraw places the frame: zoomed, banked about the centre, then panned.
    private static double[] shown(ModelTurn turn, double qx, double qy, float cx, float cy) {
        double radians = Math.toRadians(turn.roll);
        double x = qx * turn.zoom;
        double y = qy * turn.zoom;
        return new double[] {cx + turn.panX + x * Math.cos(radians) - y * Math.sin(radians),
            cy + turn.panY + x * Math.sin(radians) + y * Math.cos(radians)};
    }

    // The frame point shown at screen point (sx, sy).
    private static double[] under(ModelTurn turn, float sx, float sy, float cx, float cy) {
        double radians = Math.toRadians(-turn.roll);
        double x = sx - cx - turn.panX;
        double y = sy - cy - turn.panY;
        return new double[] {(x * Math.cos(radians) - y * Math.sin(radians)) / turn.zoom,
            (x * Math.sin(radians) + y * Math.cos(radians)) / turn.zoom};
    }

    private static void zoomingAtFocus() {
        float cx = 500;
        float cy = 1000;
        ModelTurn turn = new ModelTurn();
        double[] nose = under(turn, 520, 400, cx, cy);
        turn.zoomAt(2f, 520, 400, cx, cy);
        double[] at = shown(turn, nose[0], nose[1], cx, cy);
        expect("the point under the pinch stays put (x)", 520.0, at[0], 1e-3);
        expect("the point under the pinch stays put (y)", 400.0, at[1], 1e-3);
        expect("zooming in on a point above the centre pans down", true, turn.panY > 0);
        turn.zoomAt(1.5f, 300, 1500, cx, cy);
        double[] point = under(turn, 300, 1500, cx, cy);
        turn.zoomAt(1.2f, 300, 1500, cx, cy);
        at = shown(turn, point[0], point[1], cx, cy);
        expect("a second pinch elsewhere keeps its own point (x)", 300.0, at[0], 1e-3);
        expect("a second pinch elsewhere keeps its own point (y)", 1500.0, at[1], 1e-3);
        float panX = turn.panX;
        float panY = turn.panY;
        turn.zoomAt(1f, 100, 100, cx, cy);
        expect("no drift at scale 1 (x)", (double) panX, turn.panX, 1e-6);
        expect("no drift at scale 1 (y)", (double) panY, turn.panY, 1e-6);
        turn.zoomAt(100f, 100, 100, cx, cy);
        expect("zoom stays at the cap", ModelTurn.MOST_ZOOM, turn.zoom);
        double[] capped = under(turn, 100, 100, cx, cy);
        float cappedX = turn.panX;
        turn.zoomAt(100f, 100, 100, cx, cy);
        expect("past the cap nothing moves", (double) cappedX, turn.panX, 1e-6);
        double[] still = under(turn, 100, 100, cx, cy);
        expect("past the cap the point stays", capped[0], still[0], 1e-3);

        ModelTurn banked = new ModelTurn();
        banked.roll = 30;
        banked.pan(40, -20);
        banked.zoom = 1.5f;
        double[] chin = under(banked, 700, 1300, cx, cy);
        banked.zoomAt(1.8f, 700, 1300, cx, cy);
        at = shown(banked, chin[0], chin[1], cx, cy);
        expect("a banked figure zooms about the pinch too (x)", 700.0, at[0], 1e-3);
        expect("a banked figure zooms about the pinch too (y)", 1300.0, at[1], 1e-3);
        double[] spot = under(banked, 650, 900, cx, cy);
        banked.bankAbout(25, 650, 900, cx, cy);
        banked.roll += 25;
        at = shown(banked, spot[0], spot[1], cx, cy);
        expect("a twist banks about the point between the fingers (x)", 650.0, at[0], 1e-3);
        expect("a twist banks about the point between the fingers (y)", 900.0, at[1], 1e-3);

        ModelTurn twisted = new ModelTurn();
        twisted.zoom = 2f;
        twisted.twistFrom(0);
        twisted.twistTo(5, 600, 800, cx, cy);
        double[] twistSpot = under(twisted, 600, 800, cx, cy);
        twisted.twistTo(25, 600, 800, cx, cy);
        at = shown(twisted, twistSpot[0], twistSpot[1], cx, cy);
        expect("twistTo with a focus rolls", 20.0, twisted.roll, 1e-9);
        expect("twistTo with a focus keeps that point (x)", 600.0, at[0], 1e-3);
        expect("twistTo with a focus keeps that point (y)", 800.0, at[1], 1e-3);

        ModelTurn kept = new ModelTurn();
        kept.zoomAt(2f, 0, 0, cx, cy);
        kept.pan(-5000, 5000);
        kept.keepInView(800, 2000, 1000, 2000);
        expect("a side not wider than the view: the centre stops at the left edge", -500.0, kept.panX, 1e-6);
        expect("at the fitted height the centre stops at the bottom edge", 1000.0, kept.panY, 1e-6);
        kept.pan(5000, -5000);
        kept.keepInView(3000, 6000, 1000, 2000);
        expect("the pan of a larger frame stops where it leaves no gap (right)", 1000.0, kept.panX, 1e-3);
        expect("the pan of a larger frame stops where it leaves no gap (top)", -2000.0, kept.panY, 1e-3);
        kept.pan(-100, 100);
        kept.keepInView(3000, 6000, 1000, 2000);
        expect("inside the edges the pan is left alone", 900.0, kept.panX, 1e-3);
        kept.roll = 90;
        kept.pan(5000, 5000);
        kept.keepInView(2000, 4000, 1000, 2000);
        expect("a banked frame is kept along its own sides (x)", 1000.0, kept.panX, 1e-3);
        expect("a banked frame is kept along its own sides (y)", 500.0, kept.panY, 1e-3);
        kept.resetZoom();
        expect("double tap back: fitted size", 1f, kept.zoom);
        expect("double tap back: centred", true, kept.panX == 0 && kept.panY == 0);
        expect("double tap back keeps the bank", 90.0, kept.roll);
        ModelTurn fitted = new ModelTurn();
        fitted.panFrom(400, 1000);
        fitted.panTo(430, 1040);
        fitted.panTo(460, 1080);
        fitted.keepInView(900, 2000, 1000, 2000);
        expect("a parallel two-finger slide pans a fitted figure", "60.0 80.0", fitted.panX + " " + fitted.panY);
        fitted.panTo(5000, -5000);
        fitted.keepInView(900, 2000, 1000, 2000);
        expect("the figure's centre stays on the screen", "500.0 -1000.0", fitted.panX + " " + fitted.panY);
        ModelTurn both = new ModelTurn();
        both.twistFrom(0);
        both.panFrom(500, 1000);
        both.zoomAt(1.5f, 500, 1000, cx, cy);
        both.twistTo(5, 500, 1000, cx, cy);
        both.twistTo(25, 500, 1000, cx, cy);
        both.panTo(520, 1000);
        expect("pinch, twist and pan together: zoomed", 1.5f, both.zoom);
        expect("pinch, twist and pan together: banked", 20.0, both.roll, 1e-9);
    }

    // Turning over the top is smooth: the picture of a point moves a little for a little turn at the pole, the figure
    // fits the view at every elevation, and seen from past the top it stands upside down.
    private static void overThePoles() {
        double reach = 0.2;
        double worst = 0;
        boolean fits = true;
        for (double e = -180; e < 180; e += 0.5) {
            double[] a = NpcFrame.screen(0.1, 1, 0.1, reach, state(e), 1000, 2000);
            double[] b = NpcFrame.screen(0.1, 1, 0.1, reach, state(e + 0.5), 1000, 2000);
            worst = Math.max(worst, Math.hypot(a[0] - b[0], a[1] - b[1]));
            for (double[] p : new double[][] {{reach, 0, 0}, {-reach, 1, 0}, {0, 1, reach}, {0, 0, -reach}}) {
                double[] q = NpcFrame.screen(p[0], p[1], p[2], reach, state(e), 1000, 2000);
                fits &= q[1] >= -1 && q[1] <= 2001 && q[0] >= -1 && q[0] <= 1001;
            }
        }
        expect("over the poles a half-degree step moves a point only a little (px)", true, worst < 40);
        expect("the figure stays in the view at every elevation", true, fits);
        double[] head = NpcFrame.screen(0, 1, 0, reach, state(180), 1000, 2000);
        double[] feet = NpcFrame.screen(0, 0, 0, reach, state(180), 1000, 2000);
        expect("from past the top the head is below the feet", true, head[1] > feet[1]);
        expect("level from the far side spans the same height as from the front", NpcFrame.span(reach, 0), NpcFrame.span(reach, 180), 1e-9);
    }

    private static NpcFrame.ModelTurnState state(double elevation) {
        return new NpcFrame.ModelTurnState(0, elevation, 1, 0, 0, 0);
    }

    private static void twisting() {
        ModelTurn turn = new ModelTurn();
        expect("no roll at first", 0.0, turn.roll);
        expect("pointer angle of a line to the right", 0.0, ModelTurn.pointerAngle(0, 0, 10, 0));
        expect("pointer angle of a line downward on the screen", 90.0, ModelTurn.pointerAngle(0, 0, 0, 10));
        turn.twistFrom(0);
        expect("a wobble inside the dead zone does not roll", false, turn.twistTo(2));
        expect("back the other way, still inside", false, turn.twistTo(-1));
        expect("no roll from a wobble", 0.0, turn.roll);
        expect("crossing the dead zone starts the twist", false, turn.twistTo(3));
        expect("crossing does not jump", 0.0, turn.roll);
        expect("a twist past it rolls", true, turn.twistTo(13));
        expect("roll follows the fingers", 10.0, turn.roll);
        turn.twistTo(-7);
        expect("rolling back wraps below 0", 350.0, turn.roll, 1e-9);
        expect("signed roll", -10.0, turn.signedRoll(), 1e-9);
        turn.twistFrom(170);
        turn.twistTo(175);
        turn.twistTo(-175);
        turn.twistTo(-165);
        expect("the line crossing 180 is a small step", 10.0, turn.roll, 1e-9);
        turn.twistFrom(0);
        turn.twistTo(1);
        expect("a new two-finger touch has its own dead zone", 10.0, turn.roll, 1e-9);
        turn.twistTo(-400);
        expect("roll stays within a turn", true, turn.roll >= 0 && turn.roll < 360);
        double azimuth = turn.azimuth;
        float zoom = turn.zoom;
        expect("a twist leaves the turn and zoom", true, azimuth == 0 && zoom == 1f);
        expect("signed 190 is -170", -170.0, ModelTurn.signed(190));
    }

    private static void wiring() {
        String rich = source("src/local/pcphone/RichMessage.java");
        String service = source("src/local/pcphone/VoiceService.java");
        String bubble = source("src/local/pcphone/ModelView.java");
        String viewer = source("src/local/pcphone/ModelViewer.java");
        String client = source("client/pcphone.js");
        expect("a set with a 3D file becomes a 3D bubble", true, rich.contains("new ModelView(context, set.title, model, dp(8))"));
        expect("model lines are taken before logging", true,
            service.indexOf("if (ModelUpload.handles(command)) {") > 0 && service.indexOf("if (ModelUpload.handles(command)) {") < service.indexOf("AppLog.info(\"received command: \""));
        int say = service.indexOf("private void sayFrom(");
        expect("3D files are placed before the message is added", true,
            service.indexOf("storeModels(models);", say) > 0 && service.indexOf("storeModels(models);", say) < service.indexOf("sessions.addMessage(", say));
        int edit = service.indexOf("private void editFrom(");
        expect("3D files are placed before the edit", true,
            service.indexOf("storeModels(models);", edit) > 0 && service.indexOf("storeModels(models);", edit) < service.indexOf("sessions.edit(", edit));
        expect("placed on the store thread", true, service.contains("sessionStore.execute(() -> ChatModelFiles.place(folder, models));"));
        expect("a dropped connection deletes a half upload", true, service.contains("models.discard();"));
        expect("a tap on the 3D picture opens the viewer", true, bubble.contains("pane.setOnClickListener(tapped -> ModelViewer.show(context, hash, model.label));"));
        expect("the 3D bubble shows the expand mark", true, bubble.contains("mark.draw(canvas, shown);"));
        expect("the 3D bubble has no drag", false, bubble.contains("onTouchEvent"));
        expect("the viewer draws off the main thread", true, viewer.contains("worker.execute(") && viewer.contains("model.draw("));
        expect("the viewer banks the frame by the roll", true, viewer.contains("matrix.postRotate((float) turn.roll, getWidth() / 2f, getHeight() / 2f);"));
        expect("the viewer pans after the bank", true, viewer.indexOf("matrix.postTranslate(turn.panX, turn.panY);") > viewer.indexOf("matrix.postRotate((float) turn.roll"));
        expect("the pinch zooms about its focus", true, viewer.contains("turn.zoomAt(detector.getScaleFactor(), x, y, getWidth() / 2f, getHeight() / 2f);"));
        expect("two moving fingers pan, pinching or not", true, viewer.contains("turn.panTo(x, y);") && !viewer.contains("turn.pan(x - focusX"));
        expect("the live 3D view pans the same way", true, source("src/local/pcphone/NpcView.java").contains("turn.panTo(x, y);"));
        expect("Pose mode takes the fingers itself (no pan there)", true,
            source("src/local/pcphone/NpcControls.java").contains("if (!posing) {\n            return false;\n        }"));
        expect("the pan is kept on screen when drawn", true, viewer.contains("turn.keepInView(frame.getWidth() * scale, frame.getHeight() * scale, getWidth(), getHeight());"));
        expect("the twist banks about the fingers", true, viewer.contains("turn.twistTo(angle, x, y, getWidth() / 2f, getHeight() / 2f)"));
        expect("a double tap zooms in or back", true, viewer.contains("onDoubleTap(") && viewer.contains("turn.resetZoom();"));
        String pictures = source("src/local/pcphone/ImageViewer.java");
        expect("the picture viewer zooms about the focus too", true, pictures.contains("zoomBy(detector.getScaleFactor(), x, y);")
            && pictures.contains("matrix.postTranslate(x - focusX, y - focusY);"));
        expect("two fingers twist while they pinch", true, viewer.contains("pinch.onTouchEvent(event);") && viewer.contains("twist(event);"));
        expect("the viewer draws small frames while moving", true, viewer.contains("request(true);") && viewer.contains("request(false);"));
        expect("client and app 3D limits agree", true, client.contains("const MODEL_BYTES_LIMIT = " + (ChatModels.MAX_BYTES >> 20) + " * 1024 * 1024;")
            && client.contains("const MODEL_LIMIT = " + ChatModels.MAX_MODELS + ";"));
        expect("the client sends 3D files with model lines", true, client.contains("'model-chunk '") && client.contains("'model-end\\n'"));
    }

    private static MeshFiles.Format format(String head) {
        byte[] bytes = head.getBytes(StandardCharsets.ISO_8859_1);
        return ChatModels.formatOf(bytes, bytes.length);
    }

    private static int leftovers(File folder) {
        String[] names = folder.list();
        return names == null ? 0 : names.length;
    }

    private static void send(ModelUpload upload, byte[] file) {
        int chunk = 48 * 1024;
        for (int offset = 0; offset < file.length; offset += chunk) {
            byte[] part = Arrays.copyOfRange(file, offset, Math.min(file.length, offset + chunk));
            upload.accept(ModelUpload.CHUNK + Base64.getEncoder().encodeToString(part));
        }
        upload.accept(ModelUpload.END);
    }

    private static byte[] glb(int size) {
        byte[] bytes = new byte[Math.max(8, size)];
        bytes[0] = 'g';
        bytes[1] = 'l';
        bytes[2] = 'T';
        bytes[3] = 'F';
        for (int i = 4; i < bytes.length; i++) {
            bytes[i] = (byte) (i * 31 + size);
        }
        return bytes;
    }

    private static String hash(char c) {
        char[] chars = new char[64];
        Arrays.fill(chars, c);
        return new String(chars);
    }

    private static String source(String path) {
        try {
            return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
        } catch (IOException e) {
            failures++;
            System.out.println("FAILED cannot read " + path + " (run from the repository root): " + e.getMessage());
            return "";
        }
    }

    private static void expect(String what, double wanted, double got, double within) {
        expect(what, true, Math.abs(wanted - got) <= within);
        if (Math.abs(wanted - got) > within) {
            System.out.println("  wanted " + wanted + ", got " + got);
        }
    }

    private static void expect(String what, Object wanted, Object got) {
        checks++;
        boolean same = wanted == null ? got == null : wanted.equals(got);
        if (!same) {
            failures++;
            System.out.println("FAILED " + what + ": wanted " + wanted + ", got " + got);
        }
    }
}
