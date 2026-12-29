package local.pcphone;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;

// The 3D files a client sends ahead of its next say-rich or edit line, on the same connection: each file as lines
// "model-chunk BASE64" (each line decodes on its own, at most ImageUpload.MAX_LINE characters) closed by "model-end".
// Unlike images, each file goes straight to a temporary file in folder while it arrives (up to ChatModels.MAX_BYTES,
// too much to hold in memory), hashed on the way. The next message takes them all; past the limits, with a broken
// chunk, a file that is no OBJ, PLY or GLB, or in a message without a ```views block, that message is refused with
// the reason and the files are deleted.
final class ModelUpload {

    static final String CHUNK = "model-chunk ";
    static final String END = "model-end";

    static final class Model {
        final String hash;
        final File file;
        final MeshFiles.Format format;

        Model(String hash, File file, MeshFiles.Format format) {
            this.hash = hash;
            this.file = file;
            this.format = format;
        }
    }

    static final class Taken {
        final List<Model> models;
        final String problem;

        Taken(List<Model> models, String problem) {
            this.models = models;
            this.problem = problem;
        }

        List<String> hashes() {
            List<String> hashes = new ArrayList<>();
            for (Model model : models) {
                hashes.add(model.hash);
            }
            return hashes;
        }

        // Deletes the temporary files: the message was refused after all.
        void discard() {
            for (Model model : models) {
                model.file.delete();
            }
        }
    }

    private final File folder;
    private final List<Model> models = new ArrayList<>();
    private File current;
    private FileOutputStream stream;
    private MessageDigest digest;
    private final byte[] head = new byte[ChatModels.HEAD_BYTES];
    private int headLength;
    private long bytes;
    private String problem;
    private int files;

    ModelUpload(File folder) {
        this.folder = folder;
    }

    static boolean handles(String line) {
        return line.startsWith(CHUNK) || line.trim().equals(END);
    }

    void accept(String line) {
        if (problem != null) {
            return;
        }
        if (line.trim().equals(END)) {
            finishModel();
            return;
        }
        String encoded = line.substring(CHUNK.length()).trim();
        if (encoded.length() > ImageUpload.MAX_LINE) {
            fail("a 3D file chunk is longer than " + ImageUpload.MAX_LINE + " characters");
            return;
        }
        byte[] part;
        try {
            part = Base64.getDecoder().decode(encoded);
        } catch (IllegalArgumentException e) {
            fail("a 3D file chunk is not valid base64");
            return;
        }
        if (models.size() >= ChatModels.MAX_MODELS) {
            fail(tooMany());
            return;
        }
        if (bytes + part.length > ChatModels.MAX_BYTES) {
            fail("the 3D file is larger than " + (ChatModels.MAX_BYTES >> 20) + " MB");
            return;
        }
        try {
            if (stream == null) {
                open();
            }
            stream.write(part);
        } catch (IOException e) {
            fail("the 3D file could not be stored: " + e.getMessage());
            return;
        }
        digest.update(part);
        int copied = Math.min(part.length, head.length - headLength);
        System.arraycopy(part, 0, head, headLength, copied);
        headLength += copied;
        bytes += part.length;
    }

    // The 3D files sent since the last message, or why they cannot be shown; either way the upload starts afresh.
    Taken take(boolean views) {
        if (problem == null && stream != null) {
            fail("a 3D file was not closed with model-end");
        }
        if (problem == null && !models.isEmpty() && !views) {
            fail("a 3D file is shown only inside a ```views block");
        }
        Taken taken = problem != null ? new Taken(Collections.emptyList(), problem) : new Taken(new ArrayList<>(models), null);
        if (problem != null) {
            discard();
        }
        models.clear();
        problem = null;
        return taken;
    }

    // Deletes everything received and not yet taken: the connection ended.
    void discard() {
        closeCurrent(true);
        new Taken(models, null).discard();
        models.clear();
    }

    private void open() throws IOException {
        if (!folder.isDirectory() && !folder.mkdirs()) {
            throw new IOException("no folder");
        }
        current = new File(folder, "upload-" + System.nanoTime() + "-" + files++ + ".tmp");
        stream = new FileOutputStream(current);
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private void finishModel() {
        if (stream == null) {
            fail("the 3D file " + (models.size() + 1) + " is empty");
            return;
        }
        MeshFiles.Format format = ChatModels.formatOf(head, headLength);
        File file = current;
        String hash = ChatImages.hex(digest.digest());
        if (!closeCurrent(false)) {
            fail("the 3D file could not be stored");
            return;
        }
        if (format == null) {
            file.delete();
            fail("the 3D file is not an OBJ, PLY or GLB file");
            return;
        }
        models.add(new Model(hash, file, format));
    }

    private void fail(String reason) {
        problem = reason;
        discard();
    }

    // True when the file was closed cleanly; delete removes it either way.
    private boolean closeCurrent(boolean delete) {
        boolean closed = true;
        if (stream != null) {
            try {
                stream.close();
            } catch (IOException e) {
                closed = false;
            }
        }
        if (current != null && (delete || !closed)) {
            current.delete();
        }
        stream = null;
        current = null;
        digest = null;
        headLength = 0;
        bytes = 0;
        return closed;
    }

    private static String tooMany() {
        return "more than " + ChatModels.MAX_MODELS + " 3D file in one message";
    }
}
