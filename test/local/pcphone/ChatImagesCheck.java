package local.pcphone;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

public final class ChatImagesCheck {

    private static final long LEASE = 60000;
    private static final String H1 = repeat('a');
    private static final String H2 = repeat('b');
    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        markdownOrder();
        names();
        sampleSizes();
        formats();
        upload();
        storeAndDelete();
        wiring();
        System.out.println("checks " + checks + ", failures " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void markdownOrder() {
        List<Markdown.Block> blocks = Markdown.blocks("Intro line\n![First chart](chat-image:" + H1 + ")\nBefore ![](x.png) after\n"
            + "```\n![not an image](code.png)\n```\n![a](one) ![b](two)");
        expect("block count", 8, blocks.size());
        expect("text before the image", "Intro line", blocks.get(0).text);
        expect("image block", Markdown.Kind.IMAGE, blocks.get(1).kind);
        expect("image source", "chat-image:" + H1, blocks.get(1).text);
        expect("image caption", "First chart", blocks.get(1).alt);
        expect("text before an image in a line", "Before", blocks.get(2).text);
        expect("image in a line", Markdown.Kind.IMAGE, blocks.get(3).kind);
        expect("no caption", "", blocks.get(3).alt);
        expect("text after an image in a line", "after", blocks.get(4).text);
        expect("an image in code stays code", Markdown.Kind.CODE, blocks.get(5).kind);
        expect("two images on one line, first", "one", blocks.get(6).text);
        expect("two images on one line, second", "two", blocks.get(7).text);
        expect("plain text keeps the caption, not the source", "Intro line\nFirst chart\nBefore\nafter\n![not an image](code.png)\na\nb",
            Markdown.plainText("Intro line\n![First chart](chat-image:" + H1 + ")\nBefore ![](x.png) after\n```\n![not an image](code.png)\n```\n![a](one) ![b](two)"));
        List<Markdown.Block> example = Markdown.blocks("Write `![caption](file)` to send one. Here: ![real](chat-image:" + H1 + ")");
        expect("inline code example: blocks", 2, example.size());
        expect("inline code example stays text", "Write `![caption](file)` to send one. Here:", example.get(0).text);
        expect("the real image after it", Markdown.Kind.IMAGE, example.get(1).kind);
        expect("inside inline code", true, Markdown.insideInlineCode("a `![x](y)` b", 3));
        expect("after inline code", false, Markdown.insideInlineCode("a `c` ![x](y)", 6));
        expect("a lone backtick opens nothing", false, Markdown.insideInlineCode("a ` ![x](y)", 4));
        expect("an image in a heading shows its caption", "Look: a chart", Markdown.plain("Look: ![a chart](chat-image:" + H1 + ")"));
        expect("spoken never reads a source", "Here. Details are in the chat.", SpokenText.of("Here\n\n![chart](chat-image:" + H1 + ")"));
        expect("a link is still a link", "https://x.org", Markdown.runs("[x](https://x.org)").get(0).link);
    }

    private static void names() {
        String text = "![a](attachment:0) and ![b](attachment:1)\n![c](attachment:5) [link](attachment:0) ![d](photo.png)";
        expect("attachments become stored names", "![a](chat-image:" + H1 + ") and ![b](chat-image:" + H2 + ")\n![c](attachment:5) [link](attachment:0) ![d](photo.png)",
            ChatImages.withStoredNames(text, Arrays.asList(H1, H2)));
        expect("no images leaves the text", "plain", ChatImages.withStoredNames("plain", Collections.emptyList()));
        expect("a stored name", H1, ChatImages.storedHash("chat-image:" + H1));
        expect("no path in a stored name", null, ChatImages.storedHash("chat-image:../../conversations.txt"));
        expect("a short name is refused", null, ChatImages.storedHash("chat-image:abc"));
        expect("an upper-case name is refused", null, ChatImages.storedHash("chat-image:" + repeat('A')));
        expect("a file path is not stored", null, ChatImages.storedHash("/tmp/x.png"));
        expect("stored names in a text", new HashSet<>(Arrays.asList(H1, H2)),
            ChatImages.storedHashes("![x](chat-image:" + H1 + ")\n![y](chat-image:" + H2 + ") ![z](chat-image:" + H1 + ") ![w](other)"));
        expect("sha-256", "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", ChatImages.hash("abc".getBytes(StandardCharsets.US_ASCII)));
        expect("unused files", Arrays.asList(H2, H1 + ".tmp"), ChatImages.unused(new String[] {H1, H2, H1 + ".tmp"}, Collections.singleton(H1)));
    }

    private static void sampleSizes() {
        long pixels = ChatImages.MAX_PIXELS;
        expect("a phone photo is quartered", 4, ChatImages.sampleSize(4000, 3000, 1080, pixels));
        expect("a 1080 wide screenshot stays whole", 1, ChatImages.sampleSize(1080, 2400, 1080, pixels));
        expect("one pixel too wide halves", 2, ChatImages.sampleSize(1081, 100, 1080, pixels));
        expect("a small image stays whole", 1, ChatImages.sampleSize(300, 200, 1080, pixels));
        expect("a very tall image is limited by pixels", 4, ChatImages.sampleSize(2160, 20000, 1080, pixels));
        expect("no size, no sampling", 1, ChatImages.sampleSize(0, 0, 1080, pixels));
        expect("the viewer allows more", 2, ChatImages.sampleSize(8000, 6000, 4800, 16_000_000L));
    }

    private static void formats() {
        expect("png", true, ChatImages.knownFormat(png(20)));
        expect("jpeg", true, ChatImages.knownFormat(new byte[] {(byte) 0xff, (byte) 0xd8, (byte) 0xff, 0}));
        expect("webp", true, ChatImages.knownFormat("RIFF\0\0\0\0WEBPVP8 ".getBytes(StandardCharsets.ISO_8859_1)));
        expect("gif is refused", false, ChatImages.knownFormat("GIF89a......".getBytes(StandardCharsets.ISO_8859_1)));
        expect("empty is refused", false, ChatImages.knownFormat(new byte[0]));
    }

    private static void upload() {
        byte[] image = png(100_000);
        ImageUpload upload = new ImageUpload();
        send(upload, image);
        send(upload, png(10));
        ImageUpload.Taken taken = upload.take(false);
        expect("no problem", null, taken.problem);
        expect("two images", 2, taken.images.size());
        expect("the bytes arrive whole", true, Arrays.equals(image, taken.images.get(0)));
        expect("taking empties the upload", 0, upload.take(false).images.size());
        for (int i = 0; i <= ChatImages.MAX_IMAGES; i++) {
            send(upload, png(10));
        }
        expect("too many images", "more than 4 images in one message", upload.take(false).problem);
        expect("the next message starts afresh", null, upload.take(false).problem);
        send(upload, png(ChatImages.MAX_BYTES + 1));
        expect("too many bytes", "the images are larger than 8 MB together", upload.take(false).problem);
        upload.accept("image-chunk @@@@");
        upload.accept("image-end");
        expect("broken base64", "an image chunk is not valid base64", upload.take(false).problem);
        send(upload, "GIF89a".getBytes(StandardCharsets.ISO_8859_1));
        expect("not an image", "image 1 is not a PNG, JPEG or WebP file", upload.take(false).problem);
        upload.accept("image-chunk " + Base64.getEncoder().encodeToString(png(10)));
        expect("an unclosed image", "an image was not closed with image-end", upload.take(false).problem);
        upload.accept("image-chunk " + repeat('A', ImageUpload.MAX_LINE + 4));
        expect("an over-long line", "an image chunk is longer than 65536 characters", upload.take(false).problem);
        expect("upload lines are recognised", true, ImageUpload.handles("image-chunk AAAA") && ImageUpload.handles("image-end"));
        expect("other lines are not", false, ImageUpload.handles("say-rich x") || ImageUpload.handles("image-endless"));
    }

    private static void storeAndDelete() {
        SessionDirectory directory = new SessionDirectory(LEASE);
        directory.connectionOpened("a", "first", true, 0);
        directory.connectionOpened("b", "second", true, 0);
        long first = directory.addMessage("a", SessionDirectory.FROM_CLAUDE, "![one](chat-image:" + H1 + ")", false, -1, false, true, 1000);
        expect("a sent image is named", Collections.singleton(H1), directory.storedImages());
        directory.edit("a", first, "![two](chat-image:" + H2 + ")", true, 2000);
        expect("an earlier version keeps its image", new HashSet<>(Arrays.asList(H1, H2)), directory.storedImages());
        SessionDirectory reloaded = SessionDirectory.decode(directory.encode(), LEASE);
        expect("images survive a restart", new HashSet<>(Arrays.asList(H1, H2)), reloaded.storedImages());
        directory.deleteByUser("a", first, 3000);
        expect("deleting the message frees its images", Collections.emptySet(), directory.storedImages());
        directory.addMessage("b", SessionDirectory.FROM_CLAUDE, "![x](chat-image:" + H1 + ")", false, -1, false, true, 4000);
        directory.connectionClosed("b", 5000);
        directory.deleteConversationByUser("b", 5000 + LEASE);
        expect("deleting the conversation frees its images", Collections.emptySet(), directory.storedImages());
        directory.addMessage("a", SessionDirectory.FROM_CLAUDE, "![x](chat-image:" + H2 + ")", false, -1, false, true, 6000);
        directory.connectionClosed("a", 7000);
        directory.clearHistory(7000 + LEASE);
        expect("clearing the history frees all images", Collections.emptySet(), directory.storedImages());
    }

    private static void wiring() {
        String service = source("src/local/pcphone/VoiceService.java");
        String rich = source("src/local/pcphone/RichMessage.java");
        String client = source("client/pcphone.js");
        int upload = service.indexOf("if (ImageUpload.handles(command)) {");
        expect("image lines are taken before logging", true, upload > 0 && upload < service.indexOf("AppLog.info(\"received command: \""));
        int say = service.indexOf("private void sayFrom(");
        expect("images are stored before the message is added", true,
            service.indexOf("storeImages(images);", say) < service.indexOf("sessions.addMessage(", say));
        int edit = service.indexOf("private void editFrom(");
        expect("images are stored before the edit", true,
            service.indexOf("storeImages(images);", edit) < service.indexOf("sessions.edit(", edit));
        int save = service.indexOf("private void saveSessions() {");
        expect("each save sweeps unnamed images after writing", true,
            service.indexOf("ChatImageFiles.sweep(imageFolder, images);", save) > service.indexOf("temporary.renameTo(target)", save));
        expect("images and conversations share one store thread", true,
            service.contains("sessionStore.execute(() -> ChatImageFiles.write(folder, images));"));
        expect("a tap opens the viewer", true, rich.contains("view.setOnClickListener(tapped -> ImageViewer.show(context, hash, block.alt));"));
        String viewer = source("src/local/pcphone/ImageViewer.java");
        int scroll = viewer.indexOf("public boolean onScroll(");
        expect("one finger pans a single picture", true, scroll > 0 && viewer.indexOf("matrix.postTranslate(-dx, -dy);", scroll) > scroll);
        expect("a set keeps one finger for turning", true, viewer.indexOf("walk != null", scroll) > scroll
            && viewer.indexOf("walk != null", scroll) < viewer.indexOf("matrix.postTranslate(-dx, -dy);", scroll));
        expect("the pan is kept in view", true, viewer.indexOf("keepInView();", scroll) > scroll);
        expect("a single picture has no walk", true, viewer.contains("ZoomView view = new ZoomView(context, null);"));
        expect("the chat bubble's picture leaves scrolling to the chat", false, source("src/local/pcphone/ChatImageView.java").contains("onTouchEvent"));
        expect("a missing image says so", true, rich.contains("caption(\"image could not be shown\")"));
        expect("the client chunk fits the app's line", true,
            client.contains("const IMAGE_CHUNK_BYTES = 48 * 1024;") && 48 * 1024 / 3 * 4 <= ImageUpload.MAX_LINE);
        expect("client and app limits agree", true, client.contains("const IMAGE_LIMIT = " + ChatImages.MAX_IMAGES + ";")
            && client.contains("const IMAGE_BYTES_LIMIT = " + ChatImages.MAX_BYTES / (1024 * 1024) + " * 1024 * 1024;"));
    }

    private static void send(ImageUpload upload, byte[] image) {
        int chunk = 48 * 1024;
        for (int offset = 0; offset < image.length; offset += chunk) {
            byte[] part = Arrays.copyOfRange(image, offset, Math.min(image.length, offset + chunk));
            upload.accept(ImageUpload.CHUNK + Base64.getEncoder().encodeToString(part));
        }
        upload.accept(ImageUpload.END);
    }

    private static byte[] png(int size) {
        byte[] bytes = new byte[Math.max(8, size)];
        byte[] head = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10};
        System.arraycopy(head, 0, bytes, 0, head.length);
        for (int i = head.length; i < bytes.length; i++) {
            bytes[i] = (byte) (i * 31);
        }
        return bytes;
    }

    private static String repeat(char c) {
        return repeat(c, 64);
    }

    private static String repeat(char c, int count) {
        char[] chars = new char[count];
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

    private static void expect(String what, Object wanted, Object got) {
        checks++;
        boolean same = wanted == null ? got == null : wanted.equals(got);
        if (!same) {
            failures++;
            System.out.println("FAILED " + what + ": wanted " + wanted + ", got " + got);
        }
    }
}
