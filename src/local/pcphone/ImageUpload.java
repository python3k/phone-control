package local.pcphone;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;

// The images a client sends ahead of its next say-rich or edit line, on the same connection: each image as lines
// "image-chunk BASE64" (each line decodes on its own, at most MAX_LINE characters) closed by "image-end". The next
// message takes them all; past the limits, or with a broken chunk, that message is refused with the reason. While
// receiving, only the larger limits of a message with a set of views apply: which message comes is known only at take.
final class ImageUpload {

    static final String CHUNK = "image-chunk ";
    static final String END = "image-end";
    static final int MAX_LINE = 64 * 1024;

    static final class Taken {
        final List<byte[]> images;
        final String problem;

        Taken(List<byte[]> images, String problem) {
            this.images = images;
            this.problem = problem;
        }
    }

    private final List<byte[]> images = new ArrayList<>();
    private ByteArrayOutputStream current = new ByteArrayOutputStream();
    private long total;
    private String problem;

    static boolean handles(String line) {
        return line.startsWith(CHUNK) || line.trim().equals(END);
    }

    void accept(String line) {
        if (problem != null) {
            return;
        }
        if (line.trim().equals(END)) {
            finishImage();
            return;
        }
        String encoded = line.substring(CHUNK.length()).trim();
        if (encoded.length() > MAX_LINE) {
            problem = "an image chunk is longer than " + MAX_LINE + " characters";
            return;
        }
        try {
            byte[] bytes = Base64.getDecoder().decode(encoded);
            total += bytes.length;
            if (total > ViewSet.MAX_BYTES) {
                problem = tooLarge(ViewSet.MAX_BYTES);
                return;
            }
            current.write(bytes, 0, bytes.length);
        } catch (IllegalArgumentException e) {
            problem = "an image chunk is not valid base64";
        }
    }

    // The images sent since the last message, or why they cannot be shown; either way the upload starts afresh. A
    // message with a set of views may carry up to ViewSet's limits, any other up to ChatImages'.
    Taken take(boolean views) {
        if (problem == null && current.size() > 0) {
            problem = "an image was not closed with image-end";
        }
        int maxImages = views ? ViewSet.MAX_IMAGES : ChatImages.MAX_IMAGES;
        int maxBytes = views ? ViewSet.MAX_BYTES : ChatImages.MAX_BYTES;
        if (problem == null && images.size() > maxImages) {
            problem = tooMany(maxImages);
        } else if (problem == null && total > maxBytes) {
            problem = tooLarge(maxBytes);
        }
        Taken taken = problem != null ? new Taken(Collections.emptyList(), problem) : new Taken(new ArrayList<>(images), null);
        images.clear();
        current = new ByteArrayOutputStream();
        total = 0;
        problem = null;
        return taken;
    }

    private void finishImage() {
        byte[] image = current.toByteArray();
        current = new ByteArrayOutputStream();
        if (images.size() >= ViewSet.MAX_IMAGES) {
            problem = tooMany(ViewSet.MAX_IMAGES);
        } else if (!ChatImages.knownFormat(image)) {
            problem = "image " + (images.size() + 1) + " is not a PNG, JPEG or WebP file";
        } else {
            images.add(image);
        }
    }

    private static String tooMany(int limit) {
        return "more than " + limit + " images in one message";
    }

    private static String tooLarge(int limit) {
        return "the images are larger than " + limit / (1024 * 1024) + " MB together";
    }
}
