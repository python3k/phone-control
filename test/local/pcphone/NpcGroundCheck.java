package local.pcphone;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

public final class NpcGroundCheck {

    private static final ArCameraModel MODEL = new ArCameraModel(0.8, 1.07, 0.5, 0.5, 640, 480);
    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        contactFound();
        anchorAtTheFigureCentre();
        shadowLiesOnTheFloor();
        maskFollowsTheContact();
        switchesParse();
        allSwitchGoesAndComesBack();
        debugSwitch();
        shadowWired();
        feetStandOnTheDot();
        feetTrimWired();
        lightClamped();
        lightWired();
        chipsFollowTheSettings();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void contactFound() {
        int[][] standing = blank(200, 200);
        fill(standing, 80, 20, 120, 150);
        fill(standing, 70, 150, 90, 180);
        fill(standing, 110, 150, 130, 180);
        NpcGround.Contact feet = NpcGround.contactOf(rows(standing));
        expect("standing: found", true, feet.found);
        expect("standing: 20 transparent rows under the feet", 20, feet.marginPx);
        expect("standing: figure 160 rows tall", 160, feet.figureHeightPx);
        expect("standing: band 6 percent of the figure", 10, feet.bandPx);
        near("standing: band from the left foot", 0.35, feet.leftShare);
        near("standing: band to the right foot", 0.65, feet.rightShare);
        near("standing: band centred", 0.5, feet.bandCentreShare);
        near("standing: on the floor under a foot", 1, feet.profile[80]);
        near("standing: nothing between the feet", 0, feet.profile[100]);

        int[][] seated = blank(200, 200);
        fill(seated, 80, 20, 120, 140);
        fill(seated, 20, 140, 180, 170);
        NpcGround.Contact dress = NpcGround.contactOf(rows(seated));
        expect("seated: the dress touches the floor", 30, dress.marginPx);
        near("seated: long horizontal contact", 0.8, dress.extentShare());
        expect("seated: wider than standing", true, dress.extentShare() > 2 * feet.extentShare());

        int[][] specks = blank(200, 200);
        fill(specks, 80, 20, 120, 150);
        fill(specks, 70, 150, 90, 180);
        fill(specks, 110, 150, 130, 180);
        fill(specks, 10, 190, 12, 192);
        fill(specks, 180, 185, 181, 186);
        fill(specks, 40, 188, 160, 189);
        fill(specks, 5, 2, 7, 4);
        NpcGround.Contact clean = NpcGround.contactOf(rows(specks));
        expect("specks and a one-pixel line are ignored (bottom)", 20, clean.marginPx);
        expect("specks are ignored (top)", 160, clean.figureHeightPx);
        near("the line does not widen the band", 0.35, clean.leftShare);

        int[][] haze = blank(200, 200);
        fill(haze, 80, 20, 120, 150);
        fill(haze, 70, 150, 90, 180);
        fill(haze, 110, 150, 130, 180);
        for (int y = 180; y < 196; y++) {
            for (int x = 30; x < 170; x++) {
                haze[y][x] = 60;
            }
        }
        NpcGround.Contact hazy = NpcGround.contactOf(rows(haze));
        expect("a faint haze under the feet (alpha under half) is not the contact", 20, hazy.marginPx);
        near("nor does it widen the band", 0.3, hazy.extentShare());

        NpcGround.Contact empty = NpcGround.contactOf(rows(blank(50, 80)));
        expect("all transparent: nothing found", false, empty.found);
        near("all transparent: no move down", 0, empty.downShare(true));
        near("all transparent: no move across", 0, empty.acrossShare(true));

        int[][] high = blank(100, 200);
        fill(high, 30, 10, 70, 60);
        expect("a margin over 40 percent of the height is not trusted", 0.0, NpcGround.contactOf(rows(high)).downShare(true));

        int[][] thin = blank(1000, 300);
        fill(thin, 400, 20, 405, 250);
        expect("a run under 1 percent of a wide picture is a speck", false, NpcGround.contactOf(rows(thin)).found);

        expect("contact log line", "npc ground contact=10 px band, width=0.30, anchor=0.50 across 22 px up (id=3)", NpcGround.contactText(3, feet));
    }

    private static void anchorAtTheFigureCentre() {
        int[][] leftFeet = blank(200, 200);
        fill(leftFeet, 40, 20, 160, 150);
        fill(leftFeet, 40, 150, 80, 180);
        NpcGround.Contact contact = NpcGround.contactOf(rows(leftFeet));
        near("band at the left", 0.3, contact.bandCentreShare);
        near("anchor across: the figure's whole width centre, not the feet", 0.5, contact.figureCentreShare);
        near("no move across for a centred figure with feet at the left", 0, contact.acrossShare(true));
        expect("lift 1.5 percent of the figure's height", 2, contact.liftPx());
        near("moved down by the margin plus the lift (sinks a touch)", (20 + 2) / 200.0, contact.downShare(true));
        near("nothing moves when the trim is off", 0, contact.downShare(false));

        int[][] offCentre = blank(200, 200);
        fill(offCentre, 100, 20, 180, 200);
        NpcGround.Contact right = NpcGround.contactOf(rows(offCentre));
        near("figure at the right: anchored at its middle", 0.7, right.figureCentreShare);
        near("across offset when trimmed", 0.2, right.acrossShare(true));
        near("no across offset when not trimmed", 0, right.acrossShare(false));
        near("anchor column when not trimmed", 0.5, right.anchorShare(false));
        expect("lift independent of where the feet are", (int) Math.round(180 * NpcGround.ANCHOR_LIFT_SHARE), right.liftPx());
    }

    private static void shadowLiesOnTheFloor() {
        int[][] standing = blank(200, 200);
        fill(standing, 80, 20, 120, 150);
        fill(standing, 70, 150, 90, 180);
        fill(standing, 110, 150, 130, 180);
        NpcGround.Contact contact = NpcGround.contactOf(rows(standing));
        float[] feet = {0f, 0f, -2.5f};
        float[] pose = pose(0, 1.4f, 0, 0, -30, 0);
        NpcGround.ShadowMask mask = NpcGround.shadowMask(contact, NpcGround.SHADOW_SOFT, false);
        NpcGround.Shadow shadow = NpcGround.shadowOnGround(feet, ArMath.translation(pose), 1.7, 1.7, contact, true, mask);
        near("shadow on the floor plane through the anchor", 0, shadow.at(0.7, -0.4)[1]);
        float[] line = shadow.at(0, NpcGround.MASK_CONTACT_V);
        near("contact line through the anchor (x)", 0, line[0]);
        near("contact line through the anchor (z)", -2.5, line[2]);
        double width = 2 * Math.hypot(shadow.halfRight[0], shadow.halfRight[2]);
        double depth = 2 * Math.hypot(shadow.halfForward[0], shadow.halfForward[2]);
        near("width: the band plus its margins", (contact.footprintRight() - contact.footprintLeft()) * 1.7, width);
        near("depth about a third of the width", NpcGround.SHADOW_DEPTH_PER_WIDTH * width, depth);
        near("depth along the view (z)", depth / 2, Math.abs(shadow.halfForward[2]));
        expect("the mask rides along", mask, shadow.mask);

        int[][] leftFeet = blank(200, 200);
        fill(leftFeet, 40, 20, 160, 150);
        fill(leftFeet, 40, 150, 80, 180);
        NpcGround.Contact left = NpcGround.contactOf(rows(leftFeet));
        NpcGround.Shadow underLeft = NpcGround.shadowOnGround(feet, ArMath.translation(pose), 1.7, 1.7, left, true, null);
        double footprintMiddle = (left.footprintLeft() + left.footprintRight()) / 2;
        near("shadow under the feet at the left, not under the anchor", (footprintMiddle - 0.5) * 1.7, underLeft.centre[0]);
        expect("so it lies left of the anchor", true, underLeft.centre[0] < -0.1);

        NpcGround.ProjectedShadow seen = NpcGround.project(shadow, pose, MODEL, 0, NpcGround.SHADOW_CELLS);
        expect("projected", true, seen != null);
        expect("projected with its mask", mask, seen.mask);
        double[] spread = spread(seen);
        expect("on screen wider than deep", true, spread[0] > spread[1] * 2);
        float[] corners = seen.corners();
        expect("near edge lower on screen than the far edge", true, corners[5] > corners[1]);
        expect("near edge wider than the far edge (perspective)", true, corners[6] - corners[4] > corners[2] - corners[0]);
        double flat = ratio(NpcGround.project(shadow, aimedAtFeet(0.5f), MODEL, 0, 8));
        double steep = ratio(NpcGround.project(shadow, aimedAtFeet(2.5f), MODEL, 0, 8));
        expect("foreshortened more when the camera looks along the floor", true, flat < steep);
        expect("the depth grid has one depth per point", seen.side() * seen.side(), seen.depthM.length);
        expect("nothing when part of it is behind the camera", null,
            NpcGround.project(NpcGround.shadowOnGround(new float[] {0f, 0f, 0.5f}, new float[] {0f, 1.4f, 0f}, 1.7, 1.7, contact, true, null), pose(0, 1.4f, 0, 0, 0, 0), MODEL, 0, 8));
    }

    private static void maskFollowsTheContact() {
        int[][] standing = blank(200, 200);
        fill(standing, 80, 20, 120, 150);
        fill(standing, 70, 150, 90, 180);
        fill(standing, 110, 150, 130, 180);
        int[][] seated = blank(200, 200);
        fill(seated, 80, 20, 120, 140);
        fill(seated, 20, 140, 180, 170);
        NpcGround.Contact feet = NpcGround.contactOf(rows(standing));
        NpcGround.Contact dress = NpcGround.contactOf(rows(seated));
        expect("seated footprint wider", true, dress.footprintRight() - dress.footprintLeft() > 1.5 * (feet.footprintRight() - feet.footprintLeft()));
        NpcGround.ShadowMask soft = NpcGround.shadowMask(dress, NpcGround.SHADOW_SOFT, false);
        NpcGround.ShadowMask core = NpcGround.shadowMask(dress, NpcGround.SHADOW_CORE, false);
        expect("mask size", NpcGround.MASK_WIDTH * NpcGround.MASK_HEIGHT, soft.alpha.length);
        int line = (int) Math.floor((NpcGround.MASK_CONTACT_V + 1) / 2 * NpcGround.MASK_HEIGHT);
        int middle = NpcGround.MASK_WIDTH / 2;
        expect("soft: about 0.55 on the contact line", true, Math.abs(NpcGround.SOFT_DARK - soft.at(middle, line)) < 0.02);
        expect("core: about 0.75 on the contact line", true, Math.abs(NpcGround.CORE_DARK - core.at(middle, line)) < 0.02);
        expect("core darker than soft", true, core.at(middle, line) > soft.at(middle, line) + 0.1);
        near("centred: left and right halves mirror", soft.at(20, line), soft.at(NpcGround.MASK_WIDTH - 1 - 20, line));
        near("nothing at the left edge", 0, soft.at(0, line));
        near("nothing at the near edge", 0, soft.at(middle, 0));
        near("nothing at the far edge", 0, soft.at(middle, NpcGround.MASK_HEIGHT - 1));
        expect("core darker than the edge", true, core.at(middle, line) > 3 * core.at(4, line));
        boolean outward = true;
        for (int x = middle; x < NpcGround.MASK_WIDTH - 1; x++) {
            outward &= soft.at(x + 1, line) <= soft.at(x, line) + 1e-9;
        }
        expect("soft falloff sideways", true, outward);
        boolean forward = true;
        for (int y = line; y > 0; y--) {
            forward &= soft.at(middle, y - 1) <= soft.at(middle, y) + 1e-9;
        }
        boolean back = true;
        for (int y = line + 1; y < NpcGround.MASK_HEIGHT - 1; y++) {
            back &= soft.at(middle, y + 1) <= soft.at(middle, y) + 1e-9;
        }
        expect("soft falloff towards the near edge", true, forward);
        expect("soft falloff towards the far edge", true, back);
        expect("spreads further behind than in front", true, soft.at(middle, line + 6) > soft.at(middle, line - 6));
        expect("seated: dark along most of the footprint", true, soft.at(NpcGround.MASK_WIDTH / 4, line) > 0.4);
        NpcGround.ShadowMask standingMask = NpcGround.shadowMask(feet, NpcGround.SHADOW_SOFT, false);
        int underFoot = (int) ((0.4 - feet.footprintLeft()) / (feet.footprintRight() - feet.footprintLeft()) * NpcGround.MASK_WIDTH);
        expect("standing: dark under a foot", true, standingMask.at(underFoot, line) > 0.45);
        expect("standing: lighter beside the feet", true, standingMask.at(4, line) < 0.5 * standingMask.at(underFoot, line));
        int[][] leftFeet = blank(200, 200);
        fill(leftFeet, 40, 20, 160, 150);
        fill(leftFeet, 40, 150, 80, 180);
        NpcGround.ShadowMask oneSide = NpcGround.shadowMask(NpcGround.contactOf(rows(leftFeet)), NpcGround.SHADOW_SOFT, false);
        near("the footprint is centred on the band, so the mask is too", oneSide.at(middle - 10, line), oneSide.at(middle + 9, line));
        NpcGround.ShadowMask debug = NpcGround.shadowMask(dress, NpcGround.SHADOW_SOFT, true);
        near("debug: fully black on the contact line", 1, debug.at(middle, line));
        near("debug: still nothing at the edge", 0, debug.at(0, 0));
        expect("debug mask kept apart", true, debug.debug && !soft.debug);
        expect("style kept", NpcGround.SHADOW_CORE, core.style);

        String renderer = read("src/local/pcphone/ArGlRenderer.java");
        expect("GL shader samples the mask", true, renderer.contains("float shade = texture2D(u_mask, v_uv * 0.5 + 0.5).a;"));
        expect("GL: mask uploaded as an alpha texture", true, body(renderer, "private int maskTexture(").contains("GLES20.GL_ALPHA, mask.width, mask.height, 0, GLES20.GL_ALPHA"));
        expect("GL: mask bound per figure", true, body(renderer, "private void drawShadows(").contains("maskTexture(figure.shadow.mask)"));
        expect("GL: unused mask textures freed", true, body(renderer, "private void forgetUnusedTextures()").contains("usedMasks.containsKey"));
        String layer = read("src/local/pcphone/DrawingLayer.java");
        expect("CPU: mask picture mapped onto the footprint", true, body(layer, "private void drawShadows(").contains("maskPicture(sprite.shadow.mask)"));
        expect("CPU: mask picture from the mask's alpha", true, body(layer, "private android.graphics.Bitmap maskPicture(").contains("(mask.alpha[at] & 0xFF) << 24"));
        String helper = read("src/local/pcphone/NpcShadow.java");
        expect("mask made per picture and style", true, body(helper, "private static NpcGround.ShadowMask maskFor(").contains("mask.style.equals(style) && mask.debug == debug"));
        expect("shadow from the contact and the trim", true, helper.contains("NpcGround.shadowOnGround(anchor, ArMath.translation(pose), heightM, widthM, contact, NpcGroundSettings.feetTrim, mask)"));
    }

    private static void debugSwitch() {
        expect("debug off by default", false, NpcGround.DEBUG_DEFAULT);
        String settings = read("src/local/pcphone/NpcGroundSettings.java");
        expect("debug command", true, settings.contains("DEBUG_COMMAND = \"npc-ground-debug\""));
        String set = body(settings, "static String set(");
        expect("debug through the shared on/off parsing", true, set.contains("} else if (DEBUG_COMMAND.equals(command)) {") && set.indexOf("NpcGround.onOff(word)") < set.indexOf("DEBUG_COMMAND"));
        expect("debug logged", true, set.contains("\"npc ground debug=\" + NpcGround.onOff(on)"));
        expect("debug not stored", false, body(settings, "static void load(Context context)").contains("debug"));
        String renderer = read("src/local/pcphone/ArGlRenderer.java");
        expect("GL: band outline while debugging", true, body(renderer, "private void drawFigures(").contains("showBand(showBand ? NpcFeet.known(figure.picture) : null, widthPerHeight / NpcStage.Sprite.aspect(figure.picture));"));
        expect("CPU: band outline while debugging", true, body(read("src/local/pcphone/DrawingLayer.java"), "private void drawNpc(").contains("drawBand(canvas, NpcFeet.known(sprite.picture), sprite.picture.getWidth(), sprite.picture.getHeight());"));
        int[][] standing = blank(200, 200);
        fill(standing, 70, 20, 130, 180);
        float[] band = ArGlRenderer.bandRect(NpcGround.contactOf(rows(standing)));
        near("band outline left", 0.35, band[0]);
        near("band outline right", 0.65, band[2]);
        near("band outline bottom at the lowest opaque row", 0.9, band[3]);
        near("band outline top 6 percent of the figure higher", 0.9 - 10 / 200.0, band[1]);
        float[] inQuad = ArGlRenderer.bandInQuad(band, 2);
        near("band in a quad twice as wide: left moves to the middle", 0.425, inQuad[0]);
        near("band in a quad twice as wide: right moves to the middle", 0.575, inQuad[2]);
        near("band in a quad: rows stay", band[3], inQuad[3]);
        double[] wider = NpcFeet.inWidth(new double[] {0.05, 0.1}, 0.4, 0.8);
        near("feet trim in a wider rectangle: down stays", 0.05, wider[0]);
        near("feet trim in a wider rectangle: across moves the same distance", 0.05, wider[1]);
        expect("views: shadow and feet trim from the view shown most", true,
            body(read("src/local/pcphone/NpcStage.java"), "List<Sprite> sprites(ArView view)").contains("Bitmap picture = blend.first.picture;")
            && read("src/local/pcphone/ArVision.java").contains("NpcShadow.under(id, picture, feet, heightM, pose, model, shownTurn), NpcFeet.shift(id, picture)"));
        expect("contact logged once per picture", true, read("src/local/pcphone/NpcFeet.java").contains("AppLog.info(NpcGround.contactText(id, found));"));
        expect("npc status debug field", true, read("src/local/pcphone/NpcCommand.java").contains(".put(\"npc_ground_debug\", NpcGroundSettings.debug)"));
        expect("client help: debug", true, read("client/pcphone.js").contains("npc-ground-debug on|off"));
        expect("README: debug switch", true, read("README.md").contains("`pcphone config npc-ground-debug on|off`"));
    }

    private static void switchesParse() {
        expect("shadow soft", "soft", NpcGround.shadowStyle("soft"));
        expect("shadow any case and spaces", "core", NpcGround.shadowStyle(" CORE "));
        expect("shadow off", "off", NpcGround.shadowStyle("off"));
        expect("shadow other words refused", null, NpcGround.shadowStyle("hard"));
        expect("on", Boolean.TRUE, NpcGround.onOff("on"));
        expect("off", Boolean.FALSE, NpcGround.onOff("Off"));
        expect("other words refused", null, NpcGround.onOff("yes"));
        expect("cycle off to soft", "soft", NpcGround.nextShadow("off"));
        expect("cycle soft to core", "core", NpcGround.nextShadow("soft"));
        expect("cycle core to off", "off", NpcGround.nextShadow("core"));
        expect("defaults: soft shadow", "soft", NpcGround.SHADOW_DEFAULT);
        expect("defaults: feet trim on", true, NpcGround.FEET_TRIM_DEFAULT);
        expect("defaults: light on", true, NpcGround.LIGHT_DEFAULT);
        expect("choice round trip", "core,off,on", NpcGround.Choice.decode("core,off,on").encode());
        expect("broken choice refused", null, NpcGround.Choice.decode("core,maybe,on"));
        expect("missing choice refused", null, NpcGround.Choice.decode(null));
        String settings = read("src/local/pcphone/NpcGroundSettings.java");
        expect("stored keys", true, settings.contains("SHADOW_KEY = \"npc_shadow\"") && settings.contains("FEET_TRIM_KEY = \"npc_feet_trim\"")
            && settings.contains("LIGHT_KEY = \"npc_light\"") && settings.contains("CHIPS_KEY = \"npc_ground_chips\""));
        expect("shadow refused with the choices", true, settings.contains("npc-shadow must be off, soft or core"));
        expect("shadow logged", true, settings.contains("\"npc ground shadow=\" + wanted.shadow"));
        String voice = read("src/local/pcphone/VoiceService.java");
        expect("config command", true, voice.contains("} else if (trimmed.startsWith(\"config npc-\")) {"));
        expect("config goes through the shared setter", true, body(voice, "private void setNpcGround(").contains("NpcGroundSettings.set(this, command, value)"));
        expect("status fields", true, voice.contains("builder.put(\"npc_shadow\", NpcGroundSettings.shadow);")
            && voice.contains("builder.put(\"npc_feet_trim\", NpcGroundSettings.feetTrim);") && voice.contains("builder.put(\"npc_light\", NpcGroundSettings.light);"));
        String npc = read("src/local/pcphone/NpcCommand.java");
        expect("npc status fields", true, npc.contains(".put(\"npc_shadow\", NpcGroundSettings.shadow)") && npc.contains(".put(\"npc_light\", NpcGroundSettings.light)"));
        expect("loaded with the stage", true, body(read("src/local/pcphone/NpcStage.java"), "void start(Context appContext)").contains("NpcGroundSettings.load(context);"));
        String page = read("src/local/pcphone/SettingsActivity.java");
        expect("Settings shadow row", true, page.contains("choiceRow(NPC_SHADOW_TITLE, stored.getString(NpcGroundSettings.SHADOW_KEY, NpcGround.SHADOW_DEFAULT), NPC_SHADOW_CHOICES, \"config npc-shadow \")"));
        String client = read("client/pcphone.js");
        expect("client help: shadow", true, client.contains("npc-shadow off|soft|core"));
        String readme = read("README.md");
        expect("README: shadow switch", true, readme.contains("`pcphone config npc-shadow off|soft|core`"));
        expect("README: status field", true, readme.contains("`npc_shadow`"));
    }

    private static void allSwitchGoesAndComesBack() {
        NpcGround.Choice mine = new NpcGround.Choice("core", true, true);
        NpcGround.Choice[] off = NpcGround.allToggled(mine, null);
        expect("all off", NpcGround.Choice.ALL_OFF, off[0]);
        expect("the choice is kept", mine, off[1]);
        NpcGround.Choice[] back = NpcGround.allToggled(off[0], off[1]);
        expect("back to the kept choice", mine, back[0]);
        expect("with nothing kept, back to the defaults", NpcGround.Choice.DEFAULTS, NpcGround.allToggled(NpcGround.Choice.ALL_OFF, null)[0]);
        expect("a kept all-off choice gives the defaults", NpcGround.Choice.DEFAULTS, NpcGround.allToggled(NpcGround.Choice.ALL_OFF, NpcGround.Choice.ALL_OFF)[0]);
        NpcGround.Choice onlyLight = new NpcGround.Choice("off", false, true);
        expect("one effect on counts as on", NpcGround.Choice.ALL_OFF, NpcGround.allToggled(onlyLight, mine)[0]);
        expect("and replaces the kept choice", onlyLight, NpcGround.allToggled(onlyLight, mine)[1]);
    }

    private static void shadowWired() {
        String renderer = read("src/local/pcphone/ArGlRenderer.java");
        String figures = body(renderer, "private void drawFigures(");
        int shadows = figures.indexOf("drawShadows(fit, width, height, figures, tracking, turn);");
        int sprites = figures.indexOf("GLES20.glUseProgram(figureProgram);");
        expect("GL: shadows before the figures", true, shadows >= 0 && sprites > shadows);
        String draw = body(renderer, "private void drawShadows(");
        expect("GL: nothing when off", true, draw.contains("if (NpcGround.SHADOW_OFF.equals(style)) {"));
        expect("GL: occluded like the figure", true, draw.contains("useDepth(shadowProgram);"));
        expect("GL: shadow faded while tracking is lost", true, draw.contains("tracking ? 1f : LOST_ALPHA"));
        expect("GL: shadow program has the occlusion lines", true, renderer.contains("+ \"  vec4 color = vec4(0.0, 0.0, 0.0, shade * u_alpha);\\n\"\n        + ArOcclusion.shaderLines()"));
        expect("GL: shadow from the figure's own picture", true,
            body(read("src/local/pcphone/ArVision.java"), "private List<ArGlRenderer.Figure> figures(").contains("NpcShadow.under(id, picture, feet, heightM, pose, model, shownTurn)"));
        String layer = read("src/local/pcphone/DrawingLayer.java");
        String content = body(layer, "private void drawContent(");
        int cpuShadows = content.indexOf("drawShadows(canvas, sprites, fit);");
        int cpuFigures = content.indexOf("drawNpc(canvas, sprite, fit);");
        expect("CPU: shadows before the figures", true, cpuShadows >= 0 && cpuFigures > cpuShadows);
        expect("CPU: perspective mapping onto the floor corners", true, body(layer, "private void drawShadows(").contains("shadowMatrix.setPolyToPoly(from, 0, corners, 0, 4)"));
        expect("CPU: shadow with the sprite", true,
            body(read("src/local/pcphone/NpcStage.java"), "List<Sprite> sprites(ArView view)").contains("NpcShadow.under(id, picture, feet, one.heightM, view.pose, view.model, view.turn)"));
    }

    private static void feetStandOnTheDot() {
        double feetX = 200;
        double feetY = 400;
        for (double lean : new double[] {0, 30, -45}) {
            float[] c = NpcMath.spriteCorners(feetX, feetY, feetX, feetY - 300, 0, -1, 0.5, lean, 0.225, 0.1);
            double bottomX = (c[0] + c[2]) / 2;
            double bottomY = (c[1] + c[3]) / 2;
            double upX = (c[4] - c[0]) / 300;
            double upY = (c[5] - c[1]) / 300;
            double rightX = (c[2] - c[0]) / 150;
            double rightY = (c[3] - c[1]) / 150;
            String name = "lean " + lean;
            near("the real feet (22.5% up, 10% right of the bottom centre) on the dot (x), " + name, feetX, bottomX + upX * 300 * 0.225 + rightX * 150 * 0.1);
            near("the real feet on the dot (y), " + name, feetY, bottomY + upY * 300 * 0.225 + rightY * 150 * 0.1);
            near("still as tall, " + name, 300, Math.hypot(c[4] - c[0], c[5] - c[1]));
            near("still as wide (nothing cropped), " + name, 150, Math.hypot(c[2] - c[0], c[3] - c[1]));
        }
        float[] plain = NpcMath.spriteCorners(feetX, feetY, feetX, feetY - 300, 0, -1, 0.5, 0);
        float[] none = NpcMath.spriteCorners(feetX, feetY, feetX, feetY - 300, 0, -1, 0.5, 0, 0, 0);
        boolean same = true;
        for (int i = 0; i < 8; i++) {
            same &= plain[i] == none[i];
        }
        expect("no shift draws as before", true, same);
        float[] moved = NpcMath.spriteCorners(feetX, feetY, feetX, feetY - 300, 0, -1, 0.5, 0, 45 / 200.0, 0);
        near("a 45 px margin of 200 moves the picture down by 22.5% of its height", feetY + 300 * 45 / 200.0, moved[1]);
    }

    private static void feetTrimWired() {
        String feet = read("src/local/pcphone/NpcFeet.java");
        String shift = body(feet, "static double[] shift(");
        expect("measured even while the trim is off", true, shift.indexOf("of(id, picture)") >= 0 && shift.indexOf("of(id, picture)") < shift.indexOf("if (!NpcGroundSettings.feetTrim) {\n            return NO_SHIFT;"));
        int[][] figure = blank(100, 200);
        fill(figure, 30, 20, 70, 155);
        expect("log format: margin plus lift", "offset 47 px for id=3", NpcFeet.offsetText(3, NpcGround.contactOf(rows(figure))));
        String renderer = read("src/local/pcphone/ArGlRenderer.java");
        expect("GL: figure drawn with its feet shift", true, body(renderer, "private void drawFigures(").contains("figure.leanDegrees, figure.footShift, fit);"));
        expect("GL: shift from the figure's picture", true,
            body(read("src/local/pcphone/ArVision.java"), "private List<ArGlRenderer.Figure> figures(").contains("NpcFeet.shift(id, picture)"));
        expect("CPU: figure drawn with its feet shift", true,
            body(read("src/local/pcphone/DrawingLayer.java"), "private void drawNpc(").contains("sprite.leanDegrees, sprite.footShift, fit)"));
        expect("CPU: shift with the sprite", true, body(read("src/local/pcphone/NpcStage.java"), "List<Sprite> sprites(ArView view)").contains("NpcFeet.shift(id, picture)"));
        expect("the placing dot stays on the anchor", true,
            body(read("src/local/pcphone/DrawingLayer.java"), "private void drawContent(").contains("placingDot.draw(canvas, fit.x((float) movable.billboard.feetX), fit.y((float) movable.billboard.feetY), movable.guessed);"));
        expect("the shadow follows where the picture stands", true, body(read("src/local/pcphone/NpcGround.java"), "static Shadow shadowOnGround(").contains("- contact.anchorShare(trim)) * pictureWidthM"));
        String settings = read("src/local/pcphone/NpcGroundSettings.java");
        expect("switch logs each placed figure's offset", true, body(settings, "private static void logFeetTrim()").contains("NpcStage.shared.footOffsets()"));
        String page = read("src/local/pcphone/SettingsActivity.java");
        expect("Settings feet row", true, page.contains("noteSwitchRow(NPC_FEET_TRIM_TITLE, stored.getBoolean(NpcGroundSettings.FEET_TRIM_KEY, NpcGround.FEET_TRIM_DEFAULT), \"config npc-feet-trim \", NPC_FEET_TRIM_NOTE)"));
        expect("client help: feet trim", true, read("client/pcphone.js").contains("npc-feet-trim on|off"));
        String readme = read("README.md");
        expect("README: feet trim switch", true, readme.contains("`pcphone config npc-feet-trim on|off`") && readme.contains("`npc_feet_trim`"));
    }

    private static void lightClamped() {
        float[] grey = NpcGround.lightFactors(0.466, new float[] {1, 1, 1, 0.466f});
        near("middle grey, neutral: unchanged (red)", 1, grey[0]);
        near("middle grey, neutral: unchanged (blue)", 1, grey[2]);
        float[] dark = NpcGround.lightFactors(0.02, new float[] {1, 1, 1, 0.02f});
        near("a dark room never makes the figure very dark", NpcGround.MIN_FACTOR, dark[1]);
        float[] bright = NpcGround.lightFactors(3, new float[] {1, 1, 1, 3});
        near("a bright room never glares", NpcGround.MAX_BRIGHTNESS, bright[1]);
        float[] warm = NpcGround.lightFactors(0.466, new float[] {1.4f, 1, 0.6f, 0.466f});
        near("warm light: red up at full strength, within the limit", NpcGround.MAX_FACTOR, warm[0]);
        near("warm light: blue down at full strength", 0.6, warm[2]);
        float[] mild = NpcGround.lightFactors(0.466, new float[] {1.1f, 1, 0.9f, 0.466f});
        near("mild warm light: red at full strength", 1.1, mild[0]);
        near("mild warm light: blue at full strength", 0.9, mild[2]);
        float[] dim = NpcGround.lightFactors(0.2, new float[] {1, 1, 1, 0.2f});
        near("brightness down to 0.5 before the factor limit", Math.max(NpcGround.MIN_FACTOR, Math.max(0.5, 0.2 / 0.466)), dim[0]);
        expect("limits as chosen", true, NpcGround.MIN_BRIGHTNESS == 0.5 && NpcGround.MAX_BRIGHTNESS == 1.2
            && NpcGround.MIN_FACTOR == 0.6 && NpcGround.MAX_FACTOR == 1.25 && NpcGround.TINT_STRENGTH == 1.0);
        near("warm light: green as it is", 1, warm[1]);
        float[] extreme = NpcGround.lightFactors(1.0, new float[] {3, 1, 0.01f, 1});
        expect("every factor within the limits", true, extreme[0] <= NpcGround.MAX_FACTOR + 1e-6 && extreme[2] >= NpcGround.MIN_FACTOR - 1e-6);
        float[] none = NpcGround.lightFactors(Double.NaN, new float[] {2, 1, 2, 0});
        expect("no estimate: unchanged", true, none[0] == 1 && none[1] == 1 && none[2] == 1);
        float[] zero = NpcGround.lightFactors(0, null);
        expect("no correction: unchanged", true, zero[0] == 1 && zero[2] == 1);
    }

    private static void lightWired() {
        String vision = read("src/local/pcphone/ArVision.java");
        expect("ambient estimate configured", true, vision.contains("config.setLightEstimationMode(Config.LightEstimationMode.AMBIENT_INTENSITY);"));
        String light = body(vision, "private void readLight(Frame frame)");
        expect("read only while the switch is on", true, light.contains("if (!NpcGroundSettings.light) {"));
        expect("only valid estimates", true, light.contains("estimate.getState() != LightEstimate.State.VALID"));
        expect("factors through the clamps", true, light.contains("NpcGround.lightFactors(intensity, correction)"));
        expect("read every fresh frame", true, body(vision, "private void loop(Session session)").contains("readLight(frame);"));
        String renderer = read("src/local/pcphone/ArGlRenderer.java");
        expect("GL: colours scaled, never past the alpha", true, renderer.contains("picture.rgb = min(picture.rgb * u_light, vec3(picture.a));"));
        String figures = body(renderer, "private void drawFigures(");
        expect("GL: no change while off", true, figures.contains("float[] light = matchLight ? NpcGroundSettings.lightFactors : NO_LIGHT_CHANGE;"));
        expect("GL: softened only while on", true, figures.contains("\"u_soften\"), matchLight ? 1f : 0f)"));
        expect("GL: softening in screen pixels", true, figures.contains("NpcGround.SOFTEN_PX / Math.max(1f, across)"));
        String layer = read("src/local/pcphone/DrawingLayer.java");
        expect("CPU: colour filter on the figure", true, body(layer, "private void drawNpc(").contains("npcPaint.setColorFilter(lightFilter());"));
        expect("CPU: none while off", true, body(layer, "private android.graphics.ColorFilter lightFilter()").contains("if (!NpcGroundSettings.light) {\n            return null;"));
        String settings = read("src/local/pcphone/NpcGroundSettings.java");
        expect("switch logged with the intensity", true, settings.contains("\"npc ground light=\" + NpcGround.onOff(wanted.light) + \" intensity=\""));
        expect("factors reset when off", true, body(settings, "private static void apply(").contains("lightFactors = new float[] {1, 1, 1};"));
        expect("npc status intensity", true, read("src/local/pcphone/NpcCommand.java").contains(".put(\"npc_light_intensity\""));
        String page = read("src/local/pcphone/SettingsActivity.java");
        expect("Settings light row", true, page.contains("noteSwitchRow(NPC_LIGHT_TITLE, stored.getBoolean(NpcGroundSettings.LIGHT_KEY, NpcGround.LIGHT_DEFAULT), \"config npc-light \", NPC_LIGHT_NOTE)"));
        expect("client help: light", true, read("client/pcphone.js").contains("npc-light on|off"));
        String readme = read("README.md");
        expect("README: light switch", true, readme.contains("`pcphone config npc-light on|off`") && readme.contains("`npc_light`"));
        expect("README: carpet occlusion not built", true, readme.contains("Feet hidden by the carpet"));
    }

    private static void chipsFollowTheSettings() {
        expect("hidden with no figure placed", false, NpcGround.chipsShown(true, 0));
        expect("shown with a figure placed", true, NpcGround.chipsShown(true, 1));
        expect("hidden by their switch", false, NpcGround.chipsShown(false, 3));
        expect("chips switch on by default on this branch", true, NpcGround.CHIPS_DEFAULT);
        NpcGround.Choice defaults = NpcGround.Choice.DEFAULTS;
        String[] labels = NpcGround.chipLabels(defaults);
        expect("four chips", NpcGround.CHIP_COUNT, labels.length);
        expect("shadow chip names its style", "Shadow soft", labels[NpcGround.CHIP_SHADOW]);
        expect("feet chip", "Feet", labels[NpcGround.CHIP_FEET]);
        expect("light chip", "Light", labels[NpcGround.CHIP_LIGHT]);
        expect("before/after chip", "All", labels[NpcGround.CHIP_ALL]);
        boolean[] on = NpcGround.chipsOn(defaults);
        expect("defaults: shadow on", true, on[NpcGround.CHIP_SHADOW]);
        expect("defaults: feet on", true, on[NpcGround.CHIP_FEET]);
        expect("defaults: light on", true, on[NpcGround.CHIP_LIGHT]);
        expect("defaults: All on", true, on[NpcGround.CHIP_ALL]);
        boolean[] off = NpcGround.chipsOn(NpcGround.Choice.ALL_OFF);
        expect("all off: every chip grey", true, !off[0] && !off[1] && !off[2] && !off[3]);
        expect("shadow off chip says so", "Shadow off", NpcGround.chipLabels(NpcGround.Choice.ALL_OFF)[0]);
        String chips = read("src/local/pcphone/NpcGroundChips.java");
        String tapped = body(chips, "private void tapped(int which)");
        expect("shadow chip cycles through the shared setter", true, tapped.contains("NpcGroundSettings.set(context, NpcGroundSettings.SHADOW_COMMAND, NpcGround.nextShadow(NpcGroundSettings.shadow));"));
        expect("feet chip through the shared setter", true, tapped.contains("NpcGroundSettings.set(context, NpcGroundSettings.FEET_TRIM_COMMAND, NpcGround.onOff(!NpcGroundSettings.feetTrim));"));
        expect("light chip through the shared setter", true, tapped.contains("NpcGroundSettings.set(context, NpcGroundSettings.LIGHT_COMMAND, NpcGround.onOff(!NpcGroundSettings.light));"));
        expect("All chip through the shared before/after", true, tapped.contains("NpcGroundSettings.toggleAll(context);"));
        expect("chips shown by the pure rule", true, body(chips, "void refresh()").contains("NpcGround.chipsShown(NpcGroundSettings.chips, NpcStage.shared.placedCount())"));
        String settings = read("src/local/pcphone/NpcGroundSettings.java");
        String apply = body(settings, "private static void apply(");
        expect("one setter writes the stored keys Settings reads", true, apply.contains(".putString(SHADOW_KEY, wanted.shadow)")
            && apply.contains(".putBoolean(FEET_TRIM_KEY, wanted.feetTrim)") && apply.contains(".putBoolean(LIGHT_KEY, wanted.light)"));
        expect("listeners told after every change", true, apply.contains("changed();"));
        expect("before/after keeps its choice in the settings", true, body(settings, "static void toggleAll(Context context)").contains("putString(KEPT_KEY, next[1].encode())"));
        String page = read("src/local/pcphone/ConversationActivity.java");
        expect("chips in the camera pane", true, body(page, "private View cameraPane()").contains("cameraPane.addView(groundChips, groundChipsPlace());"));
        String place = body(page, "private FrameLayout.LayoutParams groundChipsPlace()");
        expect("never over the figure list", true, place.contains("place.setMarginStart(npcListRight() + dp(6));"));
        expect("never over the button column", true, place.contains("place.setMarginEnd(dp(12 + PANE_BUTTON_DP + 12));"));
        expect("top centre", true, place.contains("Gravity.CENTER_HORIZONTAL | Gravity.TOP"));
        expect("refreshed with the figures", true, body(page, "private void showNpcTray()").contains("groundChips.refresh();"));
        expect("refreshed when a setting changes", true, page.contains("NpcGroundSettings.listen(npcChanged);") && page.contains("NpcGroundSettings.unlisten(npcChanged);"));
        String settingsPage = read("src/local/pcphone/SettingsActivity.java");
        expect("Settings chips row", true, settingsPage.contains("noteSwitchRow(NPC_CHIPS_TITLE, stored.getBoolean(NpcGroundSettings.CHIPS_KEY, NpcGround.CHIPS_DEFAULT), \"config npc-ground-chips \", NPC_CHIPS_NOTE)"));
        int camera = settingsPage.indexOf("rows.addView(text(\"Camera\", 19, TEXT));");
        int diagnostics = settingsPage.indexOf("rows.addView(text(\"Diagnostics\", 19, TEXT));");
        int shadowRow = settingsPage.indexOf("rows.addView(choiceRow(NPC_SHADOW_TITLE");
        int chipsRow = settingsPage.indexOf("rows.addView(noteSwitchRow(NPC_CHIPS_TITLE");
        expect("ground rows in the Camera section", true, camera >= 0 && shadowRow > camera && chipsRow > shadowRow && diagnostics > chipsRow);
        expect("client help: chips", true, read("client/pcphone.js").contains("npc-ground-chips on|off"));
        String readme = read("README.md");
        expect("README: chips switch", true, readme.contains("`pcphone config npc-ground-chips on|off`") && readme.contains("`npc_ground_chips`"));
    }

    private static double[] spread(NpcGround.ProjectedShadow shadow) {
        double left = Double.MAX_VALUE;
        double right = -Double.MAX_VALUE;
        double top = Double.MAX_VALUE;
        double bottom = -Double.MAX_VALUE;
        for (int at = 0; at < shadow.shares.length; at += 2) {
            double x = shadow.shares[at] * MODEL.width;
            double y = shadow.shares[at + 1] * MODEL.height;
            left = Math.min(left, x);
            right = Math.max(right, x);
            top = Math.min(top, y);
            bottom = Math.max(bottom, y);
        }
        return new double[] {right - left, bottom - top};
    }

    // A camera heightM above the floor looking straight at feet 2.5 m ahead.
    private static float[] aimedAtFeet(float heightM) {
        return pose(0, heightM, 0, 0, -Math.toDegrees(Math.atan2(heightM, 2.5)), 0);
    }

    private static double ratio(NpcGround.ProjectedShadow shadow) {
        double[] spread = spread(shadow);
        return spread[1] / spread[0];
    }

    private static int[][] blank(int width, int height) {
        return new int[height][width];
    }

    // Opaque from (left, top) to (right, bottom), exclusive.
    private static void fill(int[][] alpha, int left, int top, int right, int bottom) {
        for (int y = top; y < bottom; y++) {
            for (int x = left; x < right; x++) {
                alpha[y][x] = 255;
            }
        }
    }

    private static NpcGround.AlphaRows rows(int[][] alpha) {
        return new NpcGround.AlphaRows() {
            @Override
            public int width() {
                return alpha[0].length;
            }

            @Override
            public int height() {
                return alpha.length;
            }

            @Override
            public void row(int y, int[] into) {
                System.arraycopy(alpha[y], 0, into, 0, alpha[y].length);
            }
        };
    }

    private static float[] pose(float x, float y, float z, double yawDegrees, double pitchDegrees, double rollDegrees) {
        double[][] r = times(times(rotation(1, yawDegrees), rotation(0, pitchDegrees)), rotation(2, rollDegrees));
        return new float[] {
            (float) r[0][0], (float) r[1][0], (float) r[2][0], 0,
            (float) r[0][1], (float) r[1][1], (float) r[2][1], 0,
            (float) r[0][2], (float) r[1][2], (float) r[2][2], 0,
            x, y, z, 1
        };
    }

    private static double[][] rotation(int axis, double degrees) {
        double c = Math.cos(Math.toRadians(degrees));
        double s = Math.sin(Math.toRadians(degrees));
        switch (axis) {
            case 0:
                return new double[][] {{1, 0, 0}, {0, c, -s}, {0, s, c}};
            case 1:
                return new double[][] {{c, 0, s}, {0, 1, 0}, {-s, 0, c}};
            default:
                return new double[][] {{c, -s, 0}, {s, c, 0}, {0, 0, 1}};
        }
    }

    private static double[][] times(double[][] a, double[][] b) {
        double[][] out = new double[3][3];
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                for (int k = 0; k < 3; k++) {
                    out[i][j] += a[i][k] * b[k][j];
                }
            }
        }
        return out;
    }

    private static String body(String source, String signature) {
        int start = source.indexOf(signature);
        if (start < 0) {
            return "";
        }
        int open = source.indexOf('{', start);
        int depth = 0;
        for (int at = open; at < source.length(); at++) {
            char c = source.charAt(at);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return source.substring(open, at + 1);
                }
            }
        }
        return "";
    }

    private static String read(String path) {
        try {
            return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void near(String name, double wanted, double got) {
        checks++;
        if (Math.abs(wanted - got) > 1e-3) {
            failures++;
            System.out.println("FAIL " + name + ": wanted " + wanted + ", got " + got);
        }
    }

    private static void expect(String name, Object wanted, Object got) {
        checks++;
        boolean same = wanted == null ? got == null : wanted.equals(got);
        if (!same) {
            failures++;
            System.out.println("FAIL " + name + ": wanted " + wanted + ", got " + got);
        }
    }
}
