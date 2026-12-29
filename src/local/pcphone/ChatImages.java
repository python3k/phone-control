package local.pcphone;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;

// Images in chat messages. The client sends each image's bytes ahead of the message, which names them as
// ![alt](attachment:N), N counting from 0 in the order sent. The app stores each image once under the SHA-256 of its
// bytes and rewrites the name to chat-image:HASH, so the stored text says which files a message uses. A file no
// message or earlier version names any more is deleted at the next save.
final class ChatImages {

    static final String STORED = "chat-image:";
    static final String ATTACHMENT = "attachment:";
    static final int MAX_IMAGES = 4;
    static final int MAX_BYTES = 8 * 1024 * 1024;
    static final int MAX_WIDTH = 1080;
    static final long MAX_PIXELS = 1080L * 4096L;
    private static final int HASH_LENGTH = 64;

    private ChatImages() {
    }

    static String hash(byte[] bytes) {
        try {
            return hex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static String hex(byte[] digest) {
        StringBuilder hex = new StringBuilder();
        for (byte b : digest) {
            hex.append(String.format("%02x", b & 0xff));
        }
        return hex.toString();
    }

    static boolean knownFormat(byte[] bytes) {
        boolean png = bytes.length >= 8 && (bytes[0] & 0xff) == 0x89 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G';
        boolean jpeg = bytes.length >= 3 && (bytes[0] & 0xff) == 0xff && (bytes[1] & 0xff) == 0xd8 && (bytes[2] & 0xff) == 0xff;
        boolean webp = bytes.length >= 12 && new String(bytes, 0, 4, StandardCharsets.US_ASCII).equals("RIFF")
            && new String(bytes, 8, 4, StandardCharsets.US_ASCII).equals("WEBP");
        return png || jpeg || webp;
    }

    // Each ![alt](attachment:N) with a stored image N becomes ![alt](chat-image:HASH); other names stay as they are.
    static String withStoredNames(String text, List<String> hashes) {
        Matcher image = Markdown.IMAGE.matcher(text);
        StringBuilder out = new StringBuilder();
        int from = 0;
        while (image.find()) {
            int attachment = attachmentIndex(image.group(2));
            if (attachment < 0 || attachment >= hashes.size()) {
                continue;
            }
            out.append(text, from, image.start(2)).append(STORED).append(hashes.get(attachment));
            from = image.end(2);
        }
        return out.append(text.substring(from)).toString();
    }

    static boolean hasViews(String text) {
        for (Markdown.Block block : Markdown.blocks(text)) {
            if (block.kind == Markdown.Kind.VIEWS) {
                return true;
            }
        }
        return false;
    }

    // The stored image an image source names, or null when it names none.
    static String storedHash(String source) {
        if (!source.startsWith(STORED)) {
            return null;
        }
        String hash = source.substring(STORED.length());
        return hash.length() == HASH_LENGTH && hash.matches("[0-9a-f]+") ? hash : null;
    }

    // The stored files a text names: its images and its 3D files (ChatModels), which share the folder.
    static Set<String> storedHashes(String text) {
        Set<String> hashes = new HashSet<>();
        Matcher image = Markdown.IMAGE.matcher(text);
        while (image.find()) {
            String hash = storedHash(image.group(2));
            String model = ChatModels.storedHash(image.group(2));
            if (hash != null || model != null) {
                hashes.add(hash != null ? hash : model);
            }
        }
        return hashes;
    }

    // The files in the image folder that no message names: unreferenced images and leftovers of interrupted writes.
    static List<String> unused(String[] fileNames, Set<String> named) {
        List<String> unused = new ArrayList<>();
        for (String name : fileNames) {
            if (!named.contains(name)) {
                unused.add(name);
            }
        }
        return unused;
    }

    // The power of two BitmapFactory divides each side by, so the chat bitmap is at most MAX_WIDTH wide (and at most
    // MAX_PIXELS for a very tall image). A viewer passes its own limits.
    static int sampleSize(int width, int height, int maxWidth, long maxPixels) {
        int sample = 1;
        if (width <= 0 || height <= 0) {
            return sample;
        }
        while (width / sample > maxWidth || (long) (width / sample) * (height / sample) > maxPixels) {
            sample *= 2;
        }
        return sample;
    }

    private static int attachmentIndex(String source) {
        if (!source.startsWith(ATTACHMENT)) {
            return -1;
        }
        String number = source.substring(ATTACHMENT.length());
        return number.matches("\\d{1,2}") ? Integer.parseInt(number) : -1;
    }
}
