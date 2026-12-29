package local.pcphone;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Matcher;

// 3D files in chat messages: a ```views block whose one entry is an OBJ, PLY (mesh or Gaussian splat) or GLB file shows
// that figure. The client sends the file ahead of the message (ModelUpload) and names it ![label](model:N), N counting
// from 0 in the order sent; the app stores it in the chat image folder under the SHA-256 of its bytes and rewrites the
// name to chat-model:HASH, so the sweep keeps it while a message names it. At most MAX_MODELS per message, each at most
// MAX_BYTES (MeshFiles.MAX_BYTES: the mesh limit also holds for a splat file here).
final class ChatModels {

    static final String STORED = "chat-model:";
    static final String ATTACHMENT = "model:";
    static final int MAX_MODELS = 1;
    static final long MAX_BYTES = MeshFiles.MAX_BYTES;
    static final int HEAD_BYTES = 4096;

    private ChatModels() {
    }

    // The stored 3D file a source names, or null when it names none.
    static String storedHash(String source) {
        if (source == null || !source.startsWith(STORED)) {
            return null;
        }
        return ChatImages.storedHash(ChatImages.STORED + source.substring(STORED.length()));
    }

    // Each ![alt](model:N) with a stored 3D file N becomes ![alt](chat-model:HASH); other names stay as they are.
    static String withStoredNames(String text, List<String> hashes) {
        Matcher image = Markdown.IMAGE.matcher(text);
        StringBuilder out = new StringBuilder();
        int from = 0;
        while (image.find()) {
            int index = attachmentIndex(image.group(2));
            if (index < 0 || index >= hashes.size()) {
                continue;
            }
            out.append(text, from, image.start(2)).append(STORED).append(hashes.get(index));
            from = image.end(2);
        }
        return out.append(text.substring(from)).toString();
    }

    // What the first bytes of a file say it is: PLY ("ply"), GLB ("glTF"), OBJ (text without zero bytes that has a
    // vertex line), else null.
    static MeshFiles.Format formatOf(byte[] head, int length) {
        int count = Math.min(length, head.length);
        String start = new String(head, 0, Math.min(count, 4), StandardCharsets.ISO_8859_1);
        if (start.startsWith("ply")) {
            return MeshFiles.Format.PLY;
        }
        if (start.equals("glTF")) {
            return MeshFiles.Format.GLB;
        }
        for (int i = 0; i < count; i++) {
            if (head[i] == 0) {
                return null;
            }
        }
        for (String line : new String(head, 0, count, StandardCharsets.ISO_8859_1).split("\n")) {
            if (line.trim().startsWith("v ")) {
                return MeshFiles.Format.OBJ;
            }
        }
        return null;
    }

    // A file name MeshFiles reads as this format.
    static String nameFor(MeshFiles.Format format) {
        return format == MeshFiles.Format.OBJ ? "chat.obj" : format == MeshFiles.Format.GLB ? "chat.glb" : "chat.ply";
    }

    private static int attachmentIndex(String source) {
        if (!source.startsWith(ATTACHMENT)) {
            return -1;
        }
        String number = source.substring(ATTACHMENT.length());
        return number.matches("\\d{1,2}") ? Integer.parseInt(number) : -1;
    }
}
