package local.pcphone;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;

public final class DrawSceneCheck {

    private static int checks;
    private static int failures;

    public static void main(String[] arguments) throws Exception {
        parsing();
        refusals();
        clearing();
        expiry();
        replaceAndAdd();
        pointerTiming();
        handStroke();
        fitMapping();
        placement();
        routing();
        System.out.println("checks " + checks + ", failures " + failures);
        if (failures > 0) {
            System.exit(1);
        }
    }

    private static void parsing() throws DrawRequest.Invalid {
        DrawRequest request = DrawRequest.fromLine("draw {\"shapes\":[{\"type\":\"rect\",\"x\":0.1,\"y\":0.2,\"w\":0.3,\"h\":0.4,\"label\":\"cup\"}]}");
        expect("no target means the screen", DrawTarget.SCREEN, request.target);
        expect("replace is the default mode", false, request.add);
        DrawShape rect = request.shapes.get(0);
        expect("rect kind", DrawShape.Kind.RECT, rect.kind);
        expect("rect numbers", "[0.1, 0.2, 0.3, 0.4]", Arrays.toString(rect.numbers));
        expect("default colour is yellow", DrawShape.DEFAULT_COLOR, rect.color);
        expect("label kept", "cup", rect.label);
        expect("default ttl is 10 s", DrawRequest.DEFAULT_TTL_MS, request.ttlOf(rect));
        expect("a plain shape does not fade", 0L, request.fadeOf(rect));
        expect("a plain shape is not traced on", 1f, rect.progressAt(0));

        DrawRequest all = DrawRequest.fromLine("draw {\"target\":\"camera-chat\",\"mode\":\"add\",\"ttl_ms\":0,\"shapes\":["
            + "{\"type\":\"circle\",\"cx\":0.5,\"cy\":0.5,\"r\":0.1,\"color\":\"#FF0000\",\"width_dp\":5,\"anchor\":{\"text\":\"OK\"}},"
            + "{\"type\":\"line\",\"x1\":0,\"y1\":0,\"x2\":1,\"y2\":1,\"color\":\"#80112233\"},"
            + "{\"type\":\"text\",\"x\":0.05,\"y\":0.05,\"text\":\"two\\nlines\",\"size_sp\":20},"
            + "{\"type\":\"oval\",\"x\":0.2,\"y\":0.2,\"w\":0.1,\"h\":0.1,\"id\":\"o\"}]}");
        expect("camera-chat target", DrawTarget.CAMERA_CHAT, all.target);
        expect("add mode", true, all.add);
        expect("ttl 0 is kept: until cleared", 0L, all.ttlOf(all.shapes.get(0)));
        expect("#RRGGBB is opaque", 0xFFFF0000, all.shapes.get(0).color);
        expect("#AARRGGBB keeps its alpha", 0x80112233, all.shapes.get(1).color);
        expect("width_dp read", 5f, all.shapes.get(0).widthDp);
        expect("anchor is reserved and accepted", DrawShape.Kind.CIRCLE, all.shapes.get(0).kind);
        expect("text loses its line breaks", "two lines", all.shapes.get(2).text);
        expect("text size read", 20f, all.shapes.get(2).sizeSp);
        expect("oval is an ellipse", DrawShape.Kind.ELLIPSE, all.shapes.get(3).kind);
        expect("colour names", 0xFFF44336, DrawShape.colorNamed("Red"));

        DrawRequest pixels = DrawRequest.fromLine("draw {\"units\":\"px\",\"shapes\":[{\"type\":\"rect\",\"x\":100,\"y\":200,\"w\":300,\"h\":80}]}");
        expect("screen pixels accepted", true, pixels.shapes.get(0).pixels);
    }

    private static void refusals() {
        refused("unknown target", "draw {\"target\":\"moon\",\"shapes\":[]}", "unknown target moon");
        refused("unknown shape type", "draw {\"shapes\":[{\"type\":\"star\"}]}", "type must be");
        refused("coordinate above 1", "draw {\"shapes\":[{\"type\":\"rect\",\"x\":1.2,\"y\":0,\"w\":0.1,\"h\":0.1}]}", "between 0 and 1");
        refused("zero size", "draw {\"shapes\":[{\"type\":\"rect\",\"x\":0.2,\"y\":0,\"w\":0,\"h\":0.1}]}", "more than 0");
        refused("missing number", "draw {\"shapes\":[{\"type\":\"circle\",\"cx\":0.2,\"cy\":0.3}]}", "r must be a number");
        refused("number as text", "draw {\"shapes\":[{\"type\":\"line\",\"x1\":\"0\",\"y1\":0,\"x2\":1,\"y2\":1}]}", "x1 must be a number");
        refused("unknown shape field", "draw {\"shapes\":[{\"type\":\"rect\",\"x\":0,\"y\":0,\"w\":1,\"h\":1,\"colour\":\"red\"}]}", "unknown field colour");
        refused("unknown scene field", "draw {\"shape\":[]}", "unknown field shape");
        refused("text without text", "draw {\"shapes\":[{\"type\":\"text\",\"x\":0,\"y\":0}]}", "text is missing");
        refused("bad colour", "draw {\"shapes\":[{\"type\":\"rect\",\"x\":0,\"y\":0,\"w\":1,\"h\":1,\"color\":\"#12\"}]}", "color must be");
        refused("bad mode", "draw {\"mode\":\"merge\",\"shapes\":[]}", "mode must be");
        refused("negative ttl", "draw {\"ttl_ms\":-1,\"shapes\":[]}", "ttl_ms must be");
        refused("broken JSON", "draw {\"shapes\":[", "bad JSON");
        refused("not JSON at all", "draw rect 1 2", "draw {json}");
        refused("pixels only on the screen", "draw {\"target\":\"camera-chat\",\"units\":\"px\",\"shapes\":[]}", "only for the screen");
        refused("hand style is not for lines", "draw {\"shapes\":[{\"type\":\"line\",\"x1\":0,\"y1\":0,\"x2\":1,\"y2\":1,\"style\":\"hand\"}]}", "style hand is for");
        StringBuilder many = new StringBuilder("draw {\"shapes\":[");
        for (int i = 0; i <= DrawRequest.MAX_SHAPES; i++) {
            many.append(i == 0 ? "" : ",").append("{\"type\":\"text\",\"x\":0,\"y\":0,\"text\":\"t\"}");
        }
        refused("too many shapes", many.append("]}").toString(), "too many shapes");
    }

    private static void clearing() throws DrawRequest.Invalid {
        DrawRequest all = DrawRequest.fromLine("draw clear");
        expect("clear without a target clears all", true, all.clear && all.target == null);
        expect("clear all", null, DrawRequest.fromLine("draw clear all").target);
        expect("clear one target", DrawTarget.CAMERA_CHAT, DrawRequest.fromLine("draw clear camera-chat").target);
        refused("clear an unknown target", "draw clear moon", "unknown target");
        expect("draw lines are recognised", true, DrawRequest.handles("draw clear") && DrawRequest.handles("draw {}"));
        expect("a longer word is not draw", false, DrawRequest.handles("drawing"));
    }

    private static void expiry() throws DrawRequest.Invalid {
        DrawScene scene = new DrawScene();
        scene.apply(DrawRequest.fromLine(scene("\"ttl_ms\":500", rect(null))), 1000);
        expect("next expiry is start plus ttl", 1500L, scene.nextExpiryMs());
        expect("shown before its time", 1, scene.live(1499).size());
        expect("gone at its time", 0, scene.live(1500).size());
        DrawScene forever = new DrawScene();
        forever.apply(DrawRequest.fromLine(scene("\"ttl_ms\":0", rect(null))), 1000);
        expect("ttl 0 never expires", 1, forever.live(Long.MAX_VALUE - 1).size());
        expect("ttl 0 schedules nothing", Long.MAX_VALUE, forever.nextExpiryMs());
        forever.clear();
        expect("clear empties the scene", true, forever.isEmpty());
        DrawScene own = new DrawScene();
        own.apply(DrawRequest.fromLine("draw {\"ttl_ms\":5000,\"shapes\":[{\"type\":\"text\",\"x\":0,\"y\":0,\"text\":\"a\",\"ttl_ms\":100}," + rect(null) + "]}"), 0);
        expect("a shape's own ttl wins over the request's", 1, own.live(200).size());
    }

    private static void replaceAndAdd() throws DrawRequest.Invalid {
        DrawScene scene = new DrawScene();
        scene.apply(DrawRequest.fromLine(scene("", rect("a") + "," + rect("b"))), 0);
        expect("two shapes", 2, scene.size());
        scene.apply(DrawRequest.fromLine(scene("", rect("c"))), 10);
        expect("replace swaps the whole scene", 1, scene.size());
        scene.apply(DrawRequest.fromLine(scene("\"mode\":\"add\"", rect("d") + "," + rect(null))), 20);
        expect("add keeps what is there", 3, scene.size());
        scene.apply(DrawRequest.fromLine(scene("\"mode\":\"add\"", rect("d"))), 30);
        expect("add with the same id replaces that shape", 3, scene.size());
        scene.apply(DrawRequest.fromLine(scene("\"mode\":\"add\",\"ttl_ms\":100", rect("e"))), 40);
        scene.live(200);
        expect("each shape keeps its own end time", 3, scene.size());
        DrawScene full = new DrawScene();
        StringBuilder forty = new StringBuilder();
        for (int i = 0; i < 40; i++) {
            forty.append(i == 0 ? "" : ",").append(rect(null));
        }
        full.apply(DrawRequest.fromLine(scene("", forty.toString())), 0);
        try {
            full.apply(DrawRequest.fromLine(scene("\"mode\":\"add\"", forty.toString())), 1);
            expect("adding past the limit is refused", "refused", "accepted");
        } catch (DrawRequest.Invalid invalid) {
            expect("adding past the limit is refused and leaves the scene", 40, full.size());
        }
    }

    private static void pointerTiming() throws DrawRequest.Invalid {
        DrawRequest request = DrawRequest.fromLine("draw {\"shapes\":[{\"type\":\"ellipse\",\"x\":0.2,\"y\":0.2,\"w\":0.3,\"h\":0.1,\"style\":\"hand\"}]}");
        DrawShape raw = request.shapes.get(0);
        expect("a hand stroke lives 4 s by default", DrawRequest.HAND_TTL_MS, request.ttlOf(raw));
        expect("a hand stroke fades 600 ms by default", DrawShape.HAND_FADE_MS, request.fadeOf(raw));
        expect("a hand stroke is traced on in 500 ms by default", DrawShape.HAND_DRAW_MS, raw.drawMs);
        DrawScene scene = new DrawScene();
        scene.apply(request, 1000);
        DrawShape shape = scene.live(1000).get(0);
        expect("nothing traced at the start", 0f, shape.progressAt(1000));
        expect("half traced halfway", 0.5f, shape.progressAt(1250));
        expect("fully traced after draw_ms", 1f, shape.progressAt(1500));
        expect("fully traced later on", 1f, shape.progressAt(3000));
        expect("full strength before the fade", 1f, shape.alphaAt(4400));
        expect("half strength halfway through the fade", 0.5f, shape.alphaAt(4700));
        expect("invisible at the end", 0f, shape.alphaAt(5000));
        expect("animating while traced on", true, shape.animatingAt(1200));
        expect("still while it just stays", false, shape.animatingAt(3000));
        expect("animating while fading", true, shape.animatingAt(4500));
        expect("no animation once gone", false, shape.animatingAt(5000));
        DrawScene fadeOnRequest = new DrawScene();
        fadeOnRequest.apply(DrawRequest.fromLine(scene("\"ttl_ms\":1000,\"fade_ms\":200", rect(null))), 0);
        DrawShape plain = fadeOnRequest.live(0).get(0);
        expect("a plain shape fades when the request asks", 0.5f, plain.alphaAt(900));
        expect("a plain shape is still while it stays", false, plain.animatingAt(500));
    }

    private static void handStroke() {
        float[] first = HandStroke.around(DrawShape.Kind.ELLIPSE, 100, 100, 300, 200, 42);
        float[] again = HandStroke.around(DrawShape.Kind.ELLIPSE, 100, 100, 300, 200, 42);
        float[] other = HandStroke.around(DrawShape.Kind.ELLIPSE, 100, 100, 300, 200, 43);
        expect("the same seed gives the same stroke", true, Arrays.equals(first, again));
        expect("another seed gives another stroke", false, Arrays.equals(first, other));
        expect("the stroke has its points", HandStroke.POINTS * 2, first.length);
        expect("the oval stays close to its box", true, within(first, 100, 100, 300, 200, 0.15f));
        expect("the oval is not a perfect ellipse", true, wobbles(first, 200, 150, 100, 50));
        expect("the oval's end runs on past its start", true, distance(first, 0, HandStroke.POINTS - 1) > 5);
        float[] rect = HandStroke.around(DrawShape.Kind.RECT, 100, 100, 300, 200, 7);
        expect("the same rect stroke twice", true, Arrays.equals(rect, HandStroke.around(DrawShape.Kind.RECT, 100, 100, 300, 200, 7)));
        expect("the rect stroke stays close to its box", true, within(rect, 100, 100, 300, 200, 0.1f));
        expect("the rect stroke's end runs on past its start", true, distance(rect, 0, HandStroke.POINTS - 1) > 5);
        DrawShape a = shapeOf("{\"type\":\"ellipse\",\"x\":0.1,\"y\":0.1,\"w\":0.2,\"h\":0.2,\"style\":\"hand\"}");
        DrawShape b = shapeOf("{\"type\":\"ellipse\",\"x\":0.1,\"y\":0.1,\"w\":0.2,\"h\":0.2,\"style\":\"hand\"}");
        expect("the same shape has the same seed", a.seed(), b.seed());

        expect("nothing traced: only the first point", 2, HandStroke.tracedPart(first, 0).length);
        expect("all traced: every point", first.length, HandStroke.tracedPart(first, 1).length);
        float[] half = HandStroke.tracedPart(new float[] {0, 0, 10, 0, 20, 0}, 0.25f);
        expect("a quarter of three points ends halfway along the first segment", "[0.0, 0.0, 5.0, 0.0]", Arrays.toString(half));
        expect("progress beyond 1 is all", 6, HandStroke.tracedPart(new float[] {0, 0, 10, 0, 20, 0}, 3f).length);
    }

    private static void fitMapping() {
        int[][] cases = {
            {1080, 1170, 480, 640},
            {1080, 1170, 640, 480},
            {1080, 1000, 480, 640},
            {240, 320, 640, 480},
            {500, 500, 500, 500},
            {1920, 1080, 480, 640},
        };
        for (int[] c : cases) {
            String name = c[0] + "x" + c[1] + " view, " + c[2] + "x" + c[3] + " picture";
            PictureFit fit = PictureFit.inside(c[0], c[1], 0, c[2], c[3]);
            expect(name + ": keeps the picture's shape", true, Math.abs(fit.width / fit.height - c[2] / (float) c[3]) < 0.001f);
            expect(name + ": fills one side fully", true, Math.abs(fit.width - c[0]) < 0.01f || Math.abs(fit.height - c[1]) < 0.01f);
            expect(name + ": bars are equal on both sides", true,
                Math.abs(fit.left - (c[0] - fit.left - fit.width)) < 0.01f && Math.abs(fit.top - (c[1] - fit.top - fit.height)) < 0.01f);
            expect(name + ": 0,0 is the picture's top left", true, fit.x(0) == fit.left && fit.y(0) == fit.top);
            expect(name + ": 1,1 is the picture's bottom right", true,
                Math.abs(fit.x(1) - (fit.left + fit.width)) < 0.01f && Math.abs(fit.y(1) - (fit.top + fit.height)) < 0.01f);
            expect(name + ": back and forth", true, Math.abs(fit.across(fit.x(0.37f)) - 0.37f) < 0.0001f && Math.abs(fit.down(fit.y(0.81f)) - 0.81f) < 0.0001f);
        }
        PictureFit chatPane = PictureFit.inside(1080, 1170, 0, 480, 640);
        expect("chat pane: a portrait picture leaves thin bars at the sides", true, Math.abs(chatPane.left - (1080 - 877.5f) / 2) < 0.01f && chatPane.top == 0);
        PictureFit bordered = PictureFit.inside(244, 324, 2, 480, 640);
        expect("a border is kept clear", true, bordered.left == 2 && bordered.top == 2 && Math.abs(bordered.width - 240) < 0.01f);
        expect("no room gives nothing", null, PictureFit.inside(4, 4, 2, 480, 640));
        expect("no picture gives nothing", null, PictureFit.inside(100, 100, 0, 0, 640));
        PictureFit screen = PictureFit.whole(1080, 2400);
        expect("the screen is its whole size", true, screen.x(1) == 1080 && screen.y(0.5f) == 1200);
    }

    private static void placement() {
        PictureFit fit = PictureFit.inside(1080, 1000, 0, 480, 640);
        float[] box = ShapePlacement.on(shapeOf("{\"type\":\"rect\",\"x\":0,\"y\":0,\"w\":1,\"h\":1}"), fit);
        expect("a full rect covers the picture, not the bars", "[165.0, 0.0, 915.0, 1000.0]", Arrays.toString(box));
        float[] circle = ShapePlacement.on(shapeOf("{\"type\":\"circle\",\"cx\":0.5,\"cy\":0.5,\"r\":0.1}"), fit);
        expect("a circle's radius is a share of the shorter side", true, Math.abs((circle[2] - circle[0]) - 150f) < 0.01f && Math.abs((circle[3] - circle[1]) - 150f) < 0.01f);
        float[] line = ShapePlacement.on(shapeOf("{\"type\":\"line\",\"x1\":0,\"y1\":1,\"x2\":1,\"y2\":0}"), fit);
        expect("a line runs between its mapped ends", "[165.0, 1000.0, 915.0, 0.0]", Arrays.toString(line));
        try {
            DrawShape pixels = DrawRequest.fromLine("draw {\"units\":\"px\",\"shapes\":[{\"type\":\"rect\",\"x\":100,\"y\":200,\"w\":300,\"h\":80}]}").shapes.get(0);
            expect("pixel shapes keep their numbers", "[100.0, 200.0, 400.0, 280.0]", Arrays.toString(ShapePlacement.on(pixels, PictureFit.whole(1080, 2400))));
        } catch (DrawRequest.Invalid invalid) {
            expect("pixel shapes parse", "ok", invalid.getMessage());
        }
    }

    private static void routing() throws IOException {
        String voice = read("src/local/pcphone/VoiceService.java");
        expect("the socket routes draw lines to DrawCommand", true, voice.contains("DrawCommand.handles(command.trim())") && voice.contains("new DrawCommand(json -> sendTo(out, json))"));
        expect("status carries draw_shapes", true, voice.contains("\"draw_shapes\""));
        expect("cleared drawings are announced", true, voice.contains("\"draw_cleared\""));
        String client = read("client/pcphone.js");
        expect("the client sends draw lines over the socket", true, client.contains("sendDraw('draw ' + JSON.stringify(scene))") && client.contains("'draw clear '"));
        expect("the command log never shows the drawing's text", true, read("src/local/pcphone/LoggableCommand.java").contains("\"draw\""));
        String chat = read("src/local/pcphone/ConversationActivity.java");
        expect("the chat camera pane shows the whole picture", true, chat.contains("ScaleType.FIT_CENTER") && !chat.contains("CENTER_CROP"));
        expect("the chat camera pane draws on camera-chat", true, chat.contains("DrawTarget.CAMERA_CHAT"));
        String layer = read("src/local/pcphone/DrawingLayer.java");
        expect("the drawing layer never takes a touch", true, layer.contains("setClickable(false)") && !layer.contains("onTouchEvent") && !layer.contains("setOnTouchListener"));
        expect("the screen drawing lets every touch through", true, read("src/local/pcphone/ScreenDrawing.java").contains("FLAG_NOT_TOUCHABLE"));
        expect("a lens switch clears camera drawings", true, read("src/local/pcphone/CameraService.java").contains("cameraChanged(\"lens\")"));
    }

    private static String scene(String fields, String shapes) {
        return "draw {" + fields + (fields.isEmpty() ? "" : ",") + "\"shapes\":[" + shapes + "]}";
    }

    private static String rect(String id) {
        return "{\"type\":\"rect\",\"x\":0.1,\"y\":0.1,\"w\":0.2,\"h\":0.2" + (id == null ? "" : ",\"id\":\"" + id + "\"") + "}";
    }

    private static DrawShape shapeOf(String json) {
        try {
            List<DrawShape> shapes = DrawRequest.fromLine("draw {\"shapes\":[" + json + "]}").shapes;
            return shapes.get(0);
        } catch (DrawRequest.Invalid invalid) {
            throw new IllegalStateException(invalid.getMessage());
        }
    }

    private static boolean within(float[] points, float left, float top, float right, float bottom, float share) {
        float marginX = (right - left) * share;
        float marginY = (bottom - top) * share;
        for (int i = 0; i < points.length; i += 2) {
            if (points[i] < left - marginX || points[i] > right + marginX || points[i + 1] < top - marginY || points[i + 1] > bottom + marginY) {
                return false;
            }
        }
        return true;
    }

    private static boolean wobbles(float[] points, float centreX, float centreY, float radiusX, float radiusY) {
        double least = Double.MAX_VALUE;
        double most = 0;
        for (int i = 0; i < points.length; i += 2) {
            double dx = (points[i] - centreX) / radiusX;
            double dy = (points[i + 1] - centreY) / radiusY;
            double reach = Math.sqrt(dx * dx + dy * dy);
            least = Math.min(least, reach);
            most = Math.max(most, reach);
        }
        return most - least > 0.02;
    }

    private static double distance(float[] points, int a, int b) {
        return Math.hypot(points[2 * a] - points[2 * b], points[2 * a + 1] - points[2 * b + 1]);
    }

    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }

    private static void refused(String name, String line, String part) {
        checks++;
        try {
            DrawRequest.fromLine(line);
            failures++;
            System.out.println("FAIL " + name + ": accepted");
        } catch (DrawRequest.Invalid invalid) {
            if (!invalid.getMessage().contains(part)) {
                failures++;
                System.out.println("FAIL " + name + ": message \"" + invalid.getMessage() + "\" lacks \"" + part + "\"");
            }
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
