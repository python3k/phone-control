package local.pcphone;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;

public final class ViewSetCheck {

    private static final long LEASE = 60000;
    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        parsing();
        ordering();
        markdown();
        limits();
        editing();
        window();
        wiring();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void parsing() {
        ViewSet set = ViewSet.parse("title: The robot, all round\n![0°](chat-image:" + hash('a') + ")\n\n![90°](b.png)\nnot an image\n");
        expect("title", "The robot, all round", set.title);
        expect("two views", 2, set.views.size());
        expect("first label", "0°", set.views.get(0).label);
        expect("second source", "b.png", set.views.get(1).source);
        expect("no title", "", ViewSet.parse("![a](x)").title);
        expect("title only on the first line", "", ViewSet.parse("![a](x)\ntitle: late").title);
        expect("no images, no set", null, ViewSet.parse("title: empty\njust words"));
        expect("opens with views", true, ViewSet.opens("```views") && ViewSet.opens("  ``` Views "));
        expect("other fences do not", false, ViewSet.opens("```chart") || ViewSet.opens("```") || ViewSet.opens("```viewsx"));
    }

    private static void ordering() {
        ViewSet set = ViewSet.parse("![180°](c)\n![0° from above](e)\n![45 deg](b)\n![0°](a)\n![90° from below](g)\n![-90°](d)\n"
            + "![30 degrees from above](f)\n![front](x)\n![back](y)");
        expect("ring by angle, then from above, then from below, then the rest as listed",
            Arrays.asList("a", "b", "c", "d", "e", "f", "g", "x", "y"), sources(set));
        expect("unparseable captions keep their order", Arrays.asList("z", "y", "x"), sources(ViewSet.parse("![side](z)\n![front](y)\n![](x)")));
        expect("top alone is the view from above, before the rest", Arrays.asList("y", "z", "x"), sources(ViewSet.parse("![side](z)\n![top](y)\n![](x)")));
        expect("a full turn wraps", Arrays.asList("a", "b"), sources(ViewSet.parse("![370°](b)\n![0°](a)")));
        expect("ties keep their order", Arrays.asList("p", "q"), sources(ViewSet.parse("![10°](p)\n![10 deg](q)")));
        expect("decimals sort", Arrays.asList("a", "b"), sources(ViewSet.parse("![22.5°](b)\n![7.5°](a)")));
        expect("an angle with more words still counts", Arrays.asList("j", "k", "m"), sources(ViewSet.parse("![about 90°](k)\n![side](m)\n![45°](j)")));
        forgivingCaptions();
    }

    private static void markdown() {
        String text = "Here it is:\n```views\ntitle: Robot\n![0°](chat-image:" + hash('a') + ")\n![90°](chat-image:" + hash('b') + ")\n```\nMore soon.";
        List<Markdown.Block> blocks = Markdown.blocks(text);
        expect("text, views, text", Arrays.asList(Markdown.Kind.PARAGRAPH, Markdown.Kind.VIEWS, Markdown.Kind.PARAGRAPH), kinds(blocks));
        expect("the views block keeps its body", true, blocks.get(1).text.startsWith("title: Robot\n"));
        expect("a views block without images stays code", Markdown.Kind.CODE, Markdown.blocks("```views\nnothing\n```").get(0).kind);
        expect("plain text lists the labels", "Here it is:\nRobot\nViews: 0°, 90°\nMore soon.", Markdown.plainText(text));
        expect("plain text counts views without labels", "3 views", Markdown.plainText("```views\n![](a)\n![b](b)\n![](c)\n```"));
        expect("one view", "1 view", Markdown.plainText("```views\n![](a)\n```"));
        expect("the voice never reads the set", "Here it is: Details are in the chat. More soon.", SpokenText.of(text));
        expect("a message with a set has views", true, ChatImages.hasViews(text));
        expect("a message with images only has none", false, ChatImages.hasViews("![a](chat-image:" + hash('a') + ")\n```\n![x](y)\n```"));
        expect("the sweep keeps the set's images", new HashSet<>(Arrays.asList(hash('a'), hash('b'))), ChatImages.storedHashes(text));
        expect("attachments in the set get stored names", "```views\n![0°](chat-image:" + hash('a') + ")\n![90°](chat-image:" + hash('b') + ")\n```",
            ChatImages.withStoredNames("```views\n![0°](attachment:0)\n![90°](attachment:1)\n```", Arrays.asList(hash('a'), hash('b'))));
        expect("attachment numbers up to the views limit", true,
            ChatImages.withStoredNames("![x](attachment:47)", hashes(48)).equals("![x](chat-image:" + hashes(48).get(47) + ")"));
    }

    private static void limits() {
        ImageUpload upload = new ImageUpload();
        for (int i = 0; i < ViewSet.MAX_IMAGES; i++) {
            send(upload, png(10, i));
        }
        ImageUpload.Taken taken = upload.take(true);
        expect("a set takes 48 images", null, taken.problem);
        expect("all 48 arrive", 48, taken.images.size());
        for (int i = 0; i < 5; i++) {
            send(upload, png(10, i));
        }
        expect("a normal message still takes 4", "more than 4 images in one message", upload.take(false).problem);
        for (int i = 0; i <= ViewSet.MAX_IMAGES; i++) {
            send(upload, png(10, i));
        }
        expect("49 images are refused even for a set", "more than 48 images in one message", upload.take(true).problem);
        send(upload, png(9 * 1024 * 1024, 1));
        expect("9 MB fits a set", null, upload.take(true).problem);
        send(upload, png(9 * 1024 * 1024, 1));
        expect("9 MB is too much for a normal message", "the images are larger than 8 MB together", upload.take(false).problem);
        send(upload, png(ViewSet.MAX_BYTES + 1, 1));
        expect("more than 24 MB is refused", "the images are larger than 24 MB together", upload.take(true).problem);
        expect("the next message starts afresh", null, upload.take(false).problem);
    }

    private static void editing() {
        SessionDirectory directory = new SessionDirectory(LEASE);
        directory.connectionOpened("a", "first", true, 0);
        String two = "```views\n![0°](chat-image:" + hash('a') + ")\n![90°](chat-image:" + hash('b') + ")\n```";
        String three = "```views\n![0°](chat-image:" + hash('a') + ")\n![45°](chat-image:" + hash('c') + ")\n![90°](chat-image:" + hash('b') + ")\n```";
        long id = directory.addMessage("a", SessionDirectory.FROM_CLAUDE, two, false, -1, false, true, 1000);
        expect("the edit replaces the set", SessionDirectory.EditResult.EDITED, directory.edit("a", id, three, true, 2000));
        String shown = directory.newestFirst(0).get(0).messages.get(0).text;
        ViewSet set = ViewSet.parse(Markdown.blocks(shown).get(0).text);
        expect("the grown set, in order", Arrays.asList("0°", "45°", "90°"), labels(set));
        expect("all images stay named", new HashSet<>(Arrays.asList(hash('a'), hash('b'), hash('c'))), directory.storedImages());
        ViewSet before = ViewSet.parse(Markdown.blocks(two).get(0).text);
        expect("the bubble keeps the view it showed", 2, set.indexOfSource(before.views.get(1).source));
        expect("an unknown view starts at the first", 0, set.indexOfSource("chat-image:" + hash('f')));
        expect("nothing remembered starts at the first", 0, set.indexOfSource(null));
    }

    private static void window() {
        expect("the shown view and both neighbours", Arrays.asList(4, 5, 6), ViewSet.window(5, 12));
        expect("wraps at the start", Arrays.asList(0, 1, 11), ViewSet.window(0, 12));
        expect("wraps at the end", Arrays.asList(0, 10, 11), ViewSet.window(11, 12));
        expect("two views", Arrays.asList(0, 1), ViewSet.window(0, 2));
        expect("one view", Arrays.asList(0), ViewSet.window(0, 1));
        expect("no views", new ArrayList<Integer>(), ViewSet.window(0, 0));
        int most = 0;
        for (int i = 0; i < ViewSet.MAX_IMAGES; i++) {
            most = Math.max(most, ViewSet.window(i, ViewSet.MAX_IMAGES).size());
        }
        expect("a 48-view set never holds more than 3", 3, most);
        expect("position", "5 / 12", ViewSet.position(4, 12));
        expect("scrub: dragging left turns forward while moving", 3, ViewSet.scrubSteps(-95, 30));
        expect("scrub: dragging right turns back", -2, ViewSet.scrubSteps(70, 30));
        expect("scrub: less than one step turns nothing", 0, ViewSet.scrubSteps(-20, 30));
        expect("scrub: no step width turns nothing", 0, ViewSet.scrubSteps(-200, 0));
        expect("step width: one sweep is one turn", 50f, ViewSet.stepWidth(1200, 24, 36));
        expect("step width: never below the minimum", 36f, ViewSet.stepWidth(480, 48, 36));
        expect("step width: empty set", 0f, ViewSet.stepWidth(480, 0, 36));
        tiltAndZoom();
        String bubble = source("src/local/pcphone/ViewSetView.java");
        expect("the bubble no longer turns on a drag", false, bubble.contains("ViewSet.scrubSteps(") || bubble.contains("sideways("));
        expect("the bubble shows the expand mark", true, bubble.contains("mark.draw(canvas, shown);"));
        expect("the full-screen viewer turns while the finger moves", true, source("src/local/pcphone/ImageViewer.java").contains("ViewSet.scrubSteps("));
        expect("level: dragging down goes up a level", 1, ViewSet.levelSteps(130, 100));
        expect("level: dragging up goes down", -2, ViewSet.levelSteps(-210, 100));
        expect("level: a small drag stays", 0, ViewSet.levelSteps(60, 100));
        expect("level: no step height stays", 0, ViewSet.levelSteps(500, 0));
    }

    private static void wiring() {
        String rich = source("src/local/pcphone/RichMessage.java");
        String view = source("src/local/pcphone/ViewSetView.java");
        String viewer = source("src/local/pcphone/ImageViewer.java");
        String service = source("src/local/pcphone/VoiceService.java");
        String activity = source("src/local/pcphone/ConversationActivity.java");
        String client = source("client/pcphone.js");
        expect("a views block becomes a view set", true, rich.contains("return views(ViewSet.parse(block.text));") && rich.contains("new ViewSetView(context, set,"));
        expect("chat bubbles are keyed by message", true, activity.contains("new RichMessage(this, (shownSession == null ? \"\" : shownSession.id) + \":\" + message.id)"));
        expect("a tap opens the viewer on the set", true, view.contains("ImageViewer.showSet(getContext(), set, hashes, current, this::show);"));
        expect("the bubble drops views outside the window", true, view.contains("held.keySet().retainAll(window);"));
        expect("neighbours decode off the main thread", true, view.contains("ViewSetBitmaps.prefetch("));
        expect("nothing in the bubble keeps the chat from scrolling", false, view.contains("requestDisallowInterceptTouchEvent") || view.contains("ACTION_MOVE"));
        expect("the viewer turns at any zoom", true, viewer.contains("walking = walk != null;") && !viewer.contains("zoom() <= 1.01f"));
        int scroll = viewer.indexOf("public boolean onScroll(");
        expect("one finger does not pan a set", true, scroll > 0
            && viewer.indexOf("walk != null", scroll) > scroll && viewer.indexOf("walk != null", scroll) < viewer.indexOf("postTranslate(-dx, -dy)", scroll));
        expect("the pinch pans by the focus shift", true, viewer.contains("matrix.postTranslate(x - focusX, y - focusY);")
            && viewer.contains("public boolean onScaleBegin("));
        expect("a turn to a view of the same size keeps the zoom", true,
            viewer.contains("previous.getWidth() == next.getWidth()") && viewer.contains("previous.getHeight() == next.getHeight()"));
        expect("the viewer goes up and down through the levels", true, viewer.contains("index[0] = set.vertical(index[0], by);"));
        expect("the viewer shows label and place", true, viewer.contains("ViewSet.position(index[0], hashes.size())"));
        expect("the app picks the limits by message", true, service.contains("boolean views = ChatImages.hasViews(rich.text);") && service.contains("upload.take(views)"));
        expect("client and app views limits agree", true, client.contains("const VIEWS_IMAGE_LIMIT = " + ViewSet.MAX_IMAGES + ";")
            && client.contains("const VIEWS_BYTES_LIMIT = " + ViewSet.MAX_BYTES / (1024 * 1024) + " * 1024 * 1024;"));
    }

    private static List<String> sources(ViewSet set) {
        List<String> out = new ArrayList<>();
        for (ViewSet.Entry entry : set.views) {
            out.add(entry.source);
        }
        return out;
    }

    private static List<String> labels(ViewSet set) {
        List<String> out = new ArrayList<>();
        for (ViewSet.Entry entry : set.views) {
            out.add(entry.label);
        }
        return out;
    }

    private static List<Markdown.Kind> kinds(List<Markdown.Block> blocks) {
        List<Markdown.Kind> out = new ArrayList<>();
        for (Markdown.Block block : blocks) {
            out.add(block.kind);
        }
        return out;
    }

    private static List<String> hashes(int count) {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            out.add(String.format("%064x", i));
        }
        return out;
    }

    private static void send(ImageUpload upload, byte[] image) {
        int chunk = 48 * 1024;
        for (int offset = 0; offset < image.length; offset += chunk) {
            byte[] part = Arrays.copyOfRange(image, offset, Math.min(image.length, offset + chunk));
            upload.accept(ImageUpload.CHUNK + Base64.getEncoder().encodeToString(part));
        }
        upload.accept(ImageUpload.END);
    }

    private static byte[] png(int size, int seed) {
        byte[] bytes = new byte[Math.max(9, size)];
        byte[] head = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10};
        System.arraycopy(head, 0, bytes, 0, head.length);
        bytes[8] = (byte) seed;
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

    // Captions without an angle, or with the angle among other words or a look-alike degree sign, still find their row.
    private static void forgivingCaptions() {
        ViewSet set = ViewSet.parse("![0°](a)\n![90°](b)\n![from below](lo)\n![top](hi)\n![0\u02da from above](hi2)\n"
            + "![bottom](lo2)\n![0° top](hi3)\n![side view, 180\u02da](c)\n![front](x)");
        expect("captions: from below without an angle is the row below", -1, ViewSet.level(set.views.get(set.indexOfSource("lo"))));
        expect("captions: top is the row above", 1, ViewSet.level(set.views.get(set.indexOfSource("hi"))));
        expect("captions: 0˚ from above is the row above", 1, ViewSet.level(set.views.get(set.indexOfSource("hi2"))));
        expect("captions: bottom is the row below", -1, ViewSet.level(set.views.get(set.indexOfSource("lo2"))));
        expect("captions: 0° top is the row above", 1, ViewSet.level(set.views.get(set.indexOfSource("hi3"))));
        expect("captions: an angle among words stays in the ring", 0, ViewSet.level(set.views.get(set.indexOfSource("c"))));
        expect("captions: ring by angle, above, below, rest", Arrays.asList("a", "b", "c", "hi", "hi2", "hi3", "lo", "lo2", "x"), sources(set));
        expect("captions: a word without an angle is 0°", 0.0, set.views.get(set.indexOfSource("lo")).angle);
        expect("captions: the ring can tilt down to from below", set.indexOfSource("lo"), set.vertical(set.indexOfSource("a"), -1));
        expect("captions: plain words stay other", 0, ViewSet.level(set.views.get(set.indexOfSource("x"))));
        expect("captions: a word inside another word does not count", 0, ViewSet.level(ViewSet.parse("![stopwatch](s)").views.get(0)));
    }

    private static void tiltAndZoom() {
        String body = "title: t\n![0\u00b0](a.png)\n![90\u00b0](b.png)\n![180\u00b0](c.png)\n![270\u00b0](d.png)\n"
            + "![0\u00b0 from above](up.png)\n![0\u00b0 from below](down.png)";
        ViewSet set = ViewSet.parse(body);
        expect("tilt: ring row has the four angles", 4, set.row(0).size());
        expect("tilt: one view from above", 1, set.row(1).size());
        expect("sideways: stays around the ring, never the top", 0, set.sideways(3, 1));
        expect("sideways: previous wraps", 3, set.sideways(0, -1));
        int above = set.row(1).get(0);
        expect("sideways: a lone top view stays", above, set.sideways(above, 1));
        expect("vertical: up from the ring to the view from above", above, set.vertical(2, 1));
        int below = set.row(-1).get(0);
        expect("vertical: down from the ring to the view from below", below, set.vertical(1, -1));
        expect("vertical: from above back to the ring, nearest angle", 0, set.vertical(above, -1));
        expect("vertical: from below past the ring is clamped to above", above, set.vertical(below, 5));
        expect("vertical: above the top row stays", above, set.vertical(above, 1));
        ViewSet ring = ViewSet.parse("![0\u00b0](a)\n![90\u00b0](b)\n![180\u00b0](c)");
        expect("vertical: a ring without levels stays", 1, ring.vertical(1, 1));
        ViewSet tops = ViewSet.parse("![0\u00b0](a)\n![90\u00b0](b)\n![180\u00b0](c)\n![270\u00b0](d)\n![0\u00b0 from above](t0)\n![180\u00b0 from above](t180)");
        expect("vertical: the nearest angle above", tops.indexOfSource("t180"), tops.vertical(tops.indexOfSource("c"), 1));
        expect("vertical: nearest across 360", tops.indexOfSource("t0"), tops.vertical(tops.indexOfSource("d"), 1));
        expect("vertical: back down to the nearest angle", tops.indexOfSource("c"), tops.vertical(tops.indexOfSource("t180"), -1));
        expect("vertical: from below with no below row skips to the ring", tops.indexOfSource("a"), tops.vertical(tops.indexOfSource("t0"), -2));
        expect("zoom: never below the default size", 1f, ViewSet.clampZoom(0.5f, 4f));
        expect("zoom: at most the cap", 4f, ViewSet.clampZoom(9f, 4f));
        expect("zoom: in between kept", 2f, ViewSet.clampZoom(2f, 4f));
        String view = source("src/local/pcphone/ViewSetView.java");
        expect("the bubble no longer tilts up or down", false, view.contains("tiltSteps") || view.contains("tilt("));
        expect("the bubble does not zoom", false, view.contains("ScaleGestureDetector") || view.contains("clampZoom("));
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
