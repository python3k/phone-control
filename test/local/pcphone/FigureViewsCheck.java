package local.pcphone;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class FigureViewsCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        anglesFromFileNames();
        anglesSpreadEvenly();
        sheetStepsWrap();
        frameNormalises();
        transparencyIsDetected();
        crossFadeWeights();
        crossFadeOnTheSphere();
        cameraElevation();
        builderSelection();
        flowIsWired();
        oldControlsAreGone();
        drawPathsBlend();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void anglesFromFileNames() {
        angles("plain view", "view-090.png", 90, 0);
        angles("prefix with underscore", "x_view-090.png", 90, 0);
        angles("upper case", "VIEW-180.JPG", 180, 0);
        angles("elevation", "view-090-e30.png", 90, 30);
        angles("negative elevation", "view-000-e-15.png", 0, -15);
        angles("plus sign", "view-045-e+15.png", 45, 15);
        angles("360 wraps to 0", "view-360.png", 0, 0);
        angles("short azimuth", "a-view-5.png", 5, 0);
        expect("no view in the name", null, ViewAngles.fromName("IMG_2024.jpg"));
        expect("part of another word", null, ViewAngles.fromName("preview-090.png"));
        expect("four digits are not an angle", null, ViewAngles.fromName("view-1234.png"));
        expect("no name", null, ViewAngles.fromName(null));
        expect("elevation clamped", 90.0, ViewAngles.fromName("view-000-e99.png")[1]);
    }

    private static void anglesSpreadEvenly() {
        double[][] four = ViewAngles.assign(Arrays.asList("a.jpg", "b.jpg", "c.jpg", "d.jpg"));
        near("first is the front", 0, four[0][0]);
        near("second a quarter round", 90, four[1][0]);
        near("fourth three quarters", 270, four[3][0]);
        near("level", 0, four[2][1]);
        double[][] mixed = ViewAngles.assign(Arrays.asList("front.jpg", "x_view-200-e15.png", "c.jpg"));
        near("a named one keeps its name", 200, mixed[1][0]);
        near("its elevation too", 15, mixed[1][1]);
        near("others by pick order", 240, mixed[2][0]);
        near("one picture is the front", 0, ViewAngles.assign(Arrays.asList("only.jpg"))[0][0]);
        near("seven pictures", 360.0 / 7, ViewAngles.spread(1, 7));
    }

    private static void sheetStepsWrap() {
        near("up 15", 15, ViewAngles.stepAzimuth(0, 1));
        near("down wraps to 345", 345, ViewAngles.stepAzimuth(0, -1));
        near("345 up wraps to 0", 0, ViewAngles.stepAzimuth(345, 1));
        near("an odd angle goes to the next step up", 60, ViewAngles.stepAzimuth(51.4, 1));
        near("and the next step down", 45, ViewAngles.stepAzimuth(51.4, -1));
        near("height up", 15, ViewAngles.stepElevation(0, 1));
        near("height down", -15, ViewAngles.stepElevation(0, -1));
        near("height stays at the top", 60, ViewAngles.stepElevation(60, 1));
        near("height stays at the bottom", -30, ViewAngles.stepElevation(-30, -1));
        near("from an odd height up", 15, ViewAngles.stepElevation(10, 1));
        near("from an odd height down", 0, ViewAngles.stepElevation(10, -1));
        expect("choices -30 to +60 in 15 steps", "[-30.0, -15.0, 0.0, 15.0, 30.0, 45.0, 60.0]", Arrays.toString(ViewAngles.ELEVATIONS));
        expect("azimuth label", "090\u00b0", ViewAngles.azimuthLabel(90));
        expect("height label", "+15\u00b0", ViewAngles.elevationLabel(15));
        expect("negative height label", "-30\u00b0", ViewAngles.elevationLabel(-30));
    }

    private static int[] block(int width, int height, int left, int top, int right, int bottom) {
        int[] alpha = new int[width * height];
        for (int y = top; y < bottom; y++) {
            for (int x = left; x < right; x++) {
                alpha[y * width + x] = 255;
            }
        }
        return alpha;
    }

    private static void frameNormalises() {
        ViewFrame.Extent tall = ViewFrame.measure(block(10, 20, 2, 0, 6, 20), 10, 20);
        expect("feet on the lowest opaque row", 20, tall.bottom);
        expect("height", 20, tall.height());
        near("centre of the opaque area", 4, tall.centreX);
        int[] faint = block(10, 20, 2, 0, 6, 20);
        faint[19 * 10 + 8] = 40;
        expect("a faint shadow is not the feet", 20, ViewFrame.measure(faint, 10, 20).bottom);
        expect("nothing opaque", null, ViewFrame.measure(new int[4], 2, 2));
        ViewFrame.Extent small = ViewFrame.measure(block(8, 12, 4, 2, 8, 12), 8, 12);
        ViewFrame frame = ViewFrame.fit(new ViewFrame.Extent[] {tall, small}, 1024);
        expect("as tall as the tallest figure", 20, frame.height);
        near("the smaller figure is scaled up", 2, frame.placements[1].scale);
        near("its feet land on the bottom row", 20, 12 * frame.placements[1].scale + frame.placements[1].dy);
        near("its head on the top row", 0, 2 * frame.placements[1].scale + frame.placements[1].dy);
        near("its centre on the middle column", frame.width / 2.0, small.centreX * frame.placements[1].scale + frame.placements[1].dx);
        near("the first centre too", frame.width / 2.0, tall.centreX * frame.placements[0].scale + frame.placements[0].dx);
        expect("wide enough for the widest half", 8, frame.width);
        ViewFrame capped = ViewFrame.fit(new ViewFrame.Extent[] {ViewFrame.measure(block(4, 2000, 0, 0, 4, 2000), 4, 2000)}, 1024);
        expect("never taller than the cap", 1024, capped.height);
        ViewFrame offCentre = ViewFrame.fit(new ViewFrame.Extent[] {ViewFrame.measure(block(10, 10, 0, 0, 2, 10), 10, 10),
            ViewFrame.measure(block(10, 10, 0, 0, 10, 10), 10, 10)}, 1024);
        near("a narrow figure sits in the middle of a wide frame", 5, 1 * offCentre.placements[0].scale + offCentre.placements[0].dx);
    }

    private static void transparencyIsDetected() {
        expect("a photo has none", false, ViewFrame.hasTransparency(block(10, 10, 0, 0, 10, 10)));
        expect("a cut-out has it", true, ViewFrame.hasTransparency(block(10, 10, 2, 2, 8, 8)));
        int[] almost = block(10, 10, 0, 0, 10, 10);
        almost[0] = 0;
        expect("one clear pixel in a hundred counts", true, ViewFrame.hasTransparency(almost));
        int[] tiny = block(20, 20, 0, 0, 20, 20);
        tiny[0] = 0;
        expect("one clear pixel in four hundred does not", false, ViewFrame.hasTransparency(tiny));
    }

    private static ViewBlend around(double[] azimuths, double camera) {
        return ViewBlend.of(azimuths, new double[azimuths.length], camera, 0, 1);
    }

    private static void sharpBlend() {
        double[] ring = new double[24];
        for (int i = 0; i < 24; i++) {
            ring[i] = 15 * i;
        }
        double[] flat = new double[24];
        near("sharp: on a view, that view alone", 0, ViewBlend.of(ring, flat, 30, 0, ViewBlend.DEFAULT_FADE).secondWeight);
        near("sharp: a third of the way, still one view", 0, ViewBlend.of(ring, flat, 35, 0, ViewBlend.DEFAULT_FADE).secondWeight);
        near("sharp: at the midpoint, half of each", 0.5, ViewBlend.of(ring, flat, 37.5, 0, ViewBlend.DEFAULT_FADE).secondWeight);
        double close = ViewBlend.of(ring, flat, 37, 0, ViewBlend.DEFAULT_FADE).secondWeight;
        expect("sharp: just before the midpoint a fade", true, close > 0.05 && close < 0.5);
        near("fade 1 keeps the plain mix", 0.3, ViewBlend.sharpen(0.3, 1));
        near("fade 0 switches hard", 0, ViewBlend.sharpen(0.45, 0));
        near("sharpen: below the band nothing", 0, ViewBlend.sharpen(0.2, 0.25));
        near("sharpen: at the midpoint half", 0.5, ViewBlend.sharpen(0.5, 0.25));
        near("fade clamped high", 1, ViewBlend.clampFade(3));
        near("fade clamped low", 0, ViewBlend.clampFade(-1));
        near("fade default", 0.25, ViewBlend.DEFAULT_FADE);
    }

    private static void crossFadeWeights() {
        sharpBlend();
        double[] four = {0, 90, 180, 270};
        ViewBlend straight = around(four, 0);
        expect("straight on: the front alone", 0, straight.first);
        near("no second view", 0, straight.secondWeight);
        ViewBlend half = around(four, 45);
        near("half way: half of each", 0.5, half.secondWeight);
        expect("half way: the two around it", true, (half.first == 0 && half.second == 1) || (half.first == 1 && half.second == 0));
        ViewBlend near = around(four, 10);
        expect("near the front: front first", 0, near.first);
        expect("the side second", 1, near.second);
        expect("a little of the side", true, near.secondWeight > 0 && near.secondWeight < 0.1);
        ViewBlend wrapped = around(four, 350);
        expect("wraps past 0: front first", 0, wrapped.first);
        expect("wraps past 0: 270 second", 3, wrapped.second);
        ViewBlend negative = around(four, -10);
        expect("negative camera angle wraps too", 3, negative.second);
        ViewBlend single = around(new double[] {0}, 123);
        expect("one picture: only that one", 0, single.first);
        expect("one picture: no second", 0, single.second);
        near("one picture: weight 0", 0, single.secondWeight);
        expect("no picture", -1, around(new double[0], 0).first);
        double[] uneven = {0, 90, 100};
        double before = around(uneven, 49.99).secondWeight;
        double after = around(uneven, 50.01).secondWeight;
        expect("where the second view changes its weight is near 0 (no jump)", true, before < 0.01 && after < 0.01);
        double previous = -1;
        boolean rising = true;
        for (int camera = 0; camera <= 45; camera++) {
            double weight = around(four, camera).secondWeight;
            rising &= weight >= previous - 1e-12;
            previous = weight;
        }
        expect("the second view fades in steadily towards the half way point", true, rising);
        ViewBlend two = around(new double[] {0, 180}, 90);
        near("two pictures, camera between: half each", 0.5, two.secondWeight);
    }

    private static void crossFadeOnTheSphere() {
        near("same direction", 0, ViewBlend.distanceDegrees(30, 10, 30, 10));
        near("a quarter round", 90, ViewBlend.distanceDegrees(0, 0, 90, 0));
        near("wraps around", 20, ViewBlend.distanceDegrees(350, 0, 10, 0));
        near("straight above is 90 from any level view", 90, ViewBlend.distanceDegrees(123, 90, 0, 0));
        double[] azimuths = {0, 0, 90};
        double[] elevations = {0, 45, 0};
        ViewBlend above = ViewBlend.of(azimuths, elevations, 0, 40);
        expect("from above: the high view first", 1, above.first);
        expect("the level front second", 0, above.second);
        ViewBlend level = ViewBlend.of(azimuths, elevations, 0, 0);
        expect("level: the level view", 0, level.first);
        near("level: no blend", 0, level.secondWeight);
        ViewBlend low = ViewBlend.of(azimuths, elevations, 0, -40);
        expect("from below with no low view: the nearest, the level front", 0, low.first);
        ViewBlend nearHigh = ViewBlend.of(new double[] {0, 0}, new double[] {0, 30}, 0, 15);
        near("between two heights: half each", 0.5, nearHigh.secondWeight);
    }

    private static void cameraElevation() {
        near("level with the eye line", 0, ViewBlend.cameraElevationDegrees(new float[] {0, 0, 0}, 2, new float[] {0, (float) (2 * NpcFigure.EYE_SHARE), 3}));
        near("from above", 45, ViewBlend.cameraElevationDegrees(new float[] {0, 0, 0}, 1, new float[] {0, (float) (NpcFigure.EYE_SHARE + 2), 2}));
        expect("from below is negative", true, ViewBlend.cameraElevationDegrees(new float[] {0, 0, 0}, 1.7, new float[] {1, 0.2f, 1}) < 0);
    }

    private static void builderSelection() {
        expect("views by default", FigureBuilders.Kind.VIEWS, FigureBuilders.Kind.of("views"));
        expect("triposr", FigureBuilders.Kind.TRIPOSR, FigureBuilders.Kind.of(" TripoSR "));
        expect("anything else is refused", null, FigureBuilders.Kind.of("mesh"));
        expect("code", "triposr", FigureBuilders.Kind.TRIPOSR.code());
        String builders = read("src/local/pcphone/FigureBuilders.java");
        expect("stored default is views", true, body(builders, "static Kind stored(").contains("getString(KEY, Kind.VIEWS.code())"));
        expect("triposr makes the TripoSR builder, else the view set", true,
            body(builders, "static FigureBuilder create(Kind kind, NpcCutout cutout, FigureInput input, MeshFit.Up up, HullSettings hull, DepthSettings depth, MeshPlan plan)").contains("case TRIPOSR:\n                return new TriposrBuilder(cutout, plan);\n            default:\n                return new ViewSetBuilder(cutout);"));
        expect("both are builders", true, read("src/local/pcphone/TriposrBuilder.java").contains("implements FigureBuilder")
            && read("src/local/pcphone/ViewSetBuilder.java").contains("implements FigureBuilder"));
        expect("the interface gets every picture with its angles", true, read("src/local/pcphone/FigureBuilder.java")
            .contains("NpcFigure build(long id, FigureInput input, Progress progress)")
            && read("src/local/pcphone/FigureInput.java").contains("final List<AngledPicture> pictures;")
            && read("src/local/pcphone/AngledPicture.java").contains("final double azimuthDegrees;")
            && read("src/local/pcphone/AngledPicture.java").contains("final double elevationDegrees;"));
        List<AngledPicture> pictures = new ArrayList<>();
        pictures.add(new AngledPicture(null, 90, 0));
        pictures.add(new AngledPicture(null, 350, 15));
        pictures.add(new AngledPicture(null, 180, 0));
        expect("TripoSR reads the picture nearest the front", 1, FigureBuilders.frontIndex(pictures));
        String voice = read("src/local/pcphone/VoiceService.java");
        expect("config line", true, voice.contains("trimmed.startsWith(\"config figure-builder \")") && body(voice, "private void setFigureBuilder(").contains("FigureBuilders.store(this, kind)"));
        expect("status field", true, voice.contains("builder.put(\"figure_builder\", FigureBuilders.stored(this).code())"));
        expect("view counts in the status", true, voice.contains("builder.put(\"npc_views\", NpcStage.shared.viewCountsText())"));
        String stage = read("src/local/pcphone/NpcStage.java");
        String upload = body(stage, "void uploadViews(");
        String build = body(stage, "private void build(FigureInput input, String what, FigureBuilders.Kind kind)");
        expect("built by the chosen builder on the worker", true, upload.contains("build(FigureInput.pictures(angled)")
            && build.contains("FigureBuilders.create(kind, cutout, input, MeshFit.stored(context), HullSettings.stored(context), DepthSettings.stored(context), plan)")
            && build.contains("builder.build(id, input, progress)") && build.contains("worker.execute("));
        expect("pictures decoded no taller than the view cap", true, upload.contains("decode(resolver, picture, VIEW_MAX_WIDTH, VIEW_MAX_HEIGHT)"));
        expect("the U2-Net model is released after the build", true, build.contains("} finally {\n                cutout.release();"));
        expect("a later picture or the X cancels the build", true, build.contains("return ticket != generation;"));
        String views = read("src/local/pcphone/ViewSetBuilder.java");
        expect("sources freed once cut", true, body(views, "static Bitmap cutOut(").contains("source.recycle();"));
        expect("pictures with a cut-out skip U2-Net", true, body(views, "static Bitmap cutOut(").contains("ViewFrame.hasTransparency(alpha)"));
        expect("cut-outs freed once framed", true, views.contains("cuts.get(i).recycle();"));
        expect("views capped at 1024 px", 1024, ViewFrame.MAX_HEIGHT_PX);
        expect("up to 48 pictures", 48, NpcStage.MAX_VIEWS);
    }

    private static void flowIsWired() {
        String page = read("src/local/pcphone/ConversationActivity.java");
        String pane = body(page, "private View cameraPane()");
        expect("3D+ right under the attach button", true, pane.indexOf("buttons.addButton(npc3dButton)") > pane.indexOf("buttons.addButton(npcButton)")
            && pane.indexOf("buttons.addButton(npc3dButton)") < pane.indexOf("fullscreenIcon = new GlyphView(this)"));
        expect("3D+ icon", true, pane.contains("npc3dIcon.setGlyph(GlyphView.Glyph.ADD_3D)") && pane.contains("npc3dButton.setOnClickListener(view -> pickNpcViews())"));
        expect("the attach button stays as it was", true, pane.contains("npcIcon.setGlyph(GlyphView.Glyph.PERSON_ADD)") && pane.contains("npcButton.setOnClickListener(view -> pickNpcPicture())"));
        expect("glyph drawn", true, read("src/local/pcphone/GlyphView.java").contains("glyph == Glyph.ADD_3D) {\n            drawAdd3d("));
        String pick = body(page, "private void pickNpcViews()");
        expect("document picker with folders and several pictures", true, pick.contains("Intent.ACTION_OPEN_DOCUMENT") && pick.contains("Intent.EXTRA_ALLOW_MULTIPLE, true") && pick.contains("image/*"));
        expect("3D+ no longer uses the photo picker (no folders, no file names)", false, pick.contains("MediaStore.ACTION_PICK_IMAGES"));
        expect("older systems: several documents", true, pick.contains("Intent.ACTION_OPEN_DOCUMENT") && pick.contains("Intent.EXTRA_ALLOW_MULTIPLE"));
        expect("last resort: get content with several", true, pick.contains("Intent.ACTION_GET_CONTENT"));
        expect("only while the camera is on", true, pick.contains("CameraService.modeOn()"));
        expect("pick order kept", true, body(page, "private static List<android.net.Uri> pickedPictures(").contains("clip.getItemAt(i).getUri()"));
        String result = body(page, "protected void onActivityResult(");
        expect("the 3D pictures open the angle sheet", true, result.contains("requestCode == PICK_NPC_VIEWS") && result.contains("openAngleSheet(pictures)"));
        expect("the attach result still goes to the cut-out", true, result.contains("NpcStage.shared.upload(data.getData());"));
        String sheet = body(page, "private void openAngleSheet(");
        expect("angles from the file names", true, sheet.contains("ViewAngles.assign(names)"));
        expect("Build 3D starts the build", true, sheet.contains("NpcStage.shared.uploadViews(pictures, chosen, kind)")
            && body(page, "protected void onActivityResult(").contains("if (!pictures.isEmpty()) {\n                openAngleSheet(pictures);"));
        String angles = read("src/local/pcphone/FigureAnglesSheet.java");
        expect("hint under the rows", true, angles.contains("\"around: 0 = front, 90 = its left, 180 = back. height: + = from above, - = from below.\""));
        expect("Cancel and Build 3D", true, angles.contains("\"Cancel\"") && angles.contains("\"Build 3D\""));
        expect("the steppers use the shared steps", true, angles.contains("ViewAngles.stepAzimuth(angle[0], direction)") && angles.contains("ViewAngles.stepElevation(angle[1], direction)"));
        String thumb = body(page, "private View npcThumb(");
        expect("a 3D figure's thumbnail says 3D and its views", true, thumb.contains("picture != null && viewCount > 1") && page.contains("VIEWS_BADGE = \"3D \\u00b7 \""));
        expect("the figure being built shows its progress", true, thumb.contains("NpcStage.shared.buildPercent() >= 0") && body(page, "private void showNpcTray()").contains("showBuildProgress();"));
    }

    private static void oldControlsAreGone() {
        String page = read("src/local/pcphone/ConversationActivity.java");
        expect("no 360 circle on the thumbnails", false, page.contains("addMeshBadge") || page.contains("meshTap") || page.contains("text(\"360\""));
        expect("no 2D/3D switch in the column", false, page.contains("meshViewButton") || page.contains("toggleView"));
        expect("the column builds no 3D from one picture", false, page.contains("NpcMeshes"));
        expect("nine buttons in the column", 9, count(body(page, "private View cameraPane()"), "buttons.addButton("));
    }

    private static void drawPathsBlend() {
        String gl = read("src/local/pcphone/ArGlRenderer.java");
        expect("GPU mixes the two views", true, gl.contains("mix(softened(u_picture, u_scaleFirst), softened(u_second, u_scaleSecond), u_mix)")
            && gl.contains("vec4 color = centred(picture, scale);"));
        expect("GPU second view on its own texture unit", true, gl.contains("GLES20.GL_TEXTURE2") && gl.contains("\"u_second\"), 2)"));
        String layer = read("src/local/pcphone/DrawingLayer.java");
        expect("CPU adds the second view in a layer", true, body(layer, "private void drawBlended(").contains("canvas.saveLayer(bounds, layerPaint)")
            && layer.contains("PorterDuff.Mode.ADD"));
        expect("one view draws as before", true, body(layer, "private void drawNpc(").contains("if (sprite.secondWeight <= 0)"));
        expect("GL path takes the blend", true, read("src/local/pcphone/ArVision.java").contains("new ArGlRenderer.Figure(billboard, blend, outlined"));
    }

    private static void angles(String name, String file, double azimuth, double elevation) {
        double[] got = ViewAngles.fromName(file);
        expect(name + ": found", true, got != null);
        if (got != null) {
            near(name + ": azimuth", azimuth, got[0]);
            near(name + ": elevation", elevation, got[1]);
        }
    }

    private static String body(String source, String signature) {
        int start = source.indexOf(signature);
        if (start < 0) {
            return "";
        }
        int depth = 0;
        for (int i = source.indexOf('{', start); i >= 0 && i < source.length(); i++) {
            char c = source.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}' && --depth == 0) {
                return source.substring(start, i + 1);
            }
        }
        return source.substring(start);
    }

    private static int count(String text, String part) {
        int found = 0;
        for (int at = text.indexOf(part); at >= 0; at = text.indexOf(part, at + 1)) {
            found++;
        }
        return found;
    }

    private static String read(String path) {
        try {
            return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void near(String name, double wanted, double actual) {
        checks++;
        if (Math.abs(wanted - actual) > 1e-3) {
            failures++;
            System.out.println("FAIL " + name + ": wanted " + wanted + ", got " + actual);
        }
    }

    private static void expect(String name, Object wanted, Object actual) {
        checks++;
        if (wanted == null ? actual != null : !wanted.equals(actual)) {
            failures++;
            System.out.println("FAIL " + name + ": wanted " + wanted + ", got " + actual);
        }
    }
}
