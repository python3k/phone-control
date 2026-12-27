package local.pcphone;

import java.io.IOException;
import java.io.InputStream;

// Reads a 3D file from a stream through one fixed buffer: lines and whitespace-separated words for text formats,
// little or big endian numbers for binary ones. Counts the bytes it took and calls back about every
// CALLBACK_BYTES, so the caller can report progress, stop when cancelled and refuse files over the size limit.
final class ByteSource {

    interface Listener {
        // May throw to stop reading (cancelled, too big).
        void read(long bytes) throws IOException;
    }

    static final int CALLBACK_BYTES = 1 << 20;
    static final int MAX_LINE = 1 << 16;
    private static final int BUFFER = 1 << 16;

    private final InputStream input;
    private final Listener listener;
    private final byte[] buffer = new byte[BUFFER];
    private int position;
    private int limit;
    private long consumed;
    private long nextCallback = CALLBACK_BYTES;
    private final StringBuilder text = new StringBuilder();

    ByteSource(InputStream input, Listener listener) {
        this.input = input;
        this.listener = listener;
    }

    long bytesRead() {
        return consumed + position;
    }

    private boolean fill() throws IOException {
        if (position < limit) {
            return true;
        }
        consumed += limit;
        position = 0;
        limit = 0;
        int got;
        do {
            got = input.read(buffer, 0, buffer.length);
        } while (got == 0);
        if (got < 0) {
            return false;
        }
        limit = got;
        if (listener != null && consumed + limit >= nextCallback) {
            nextCallback = consumed + limit + CALLBACK_BYTES;
            listener.read(consumed + limit);
        }
        return true;
    }

    // The next byte (0 to 255), or -1 at the end.
    int next() throws IOException {
        return fill() ? buffer[position++] & 0xff : -1;
    }

    // The next byte without taking it, or -1 at the end.
    int peek() throws IOException {
        return fill() ? buffer[position] & 0xff : -1;
    }

    // The next line without its end (\n or \r\n), or null at the end.
    String line() throws IOException {
        text.setLength(0);
        int c = next();
        if (c < 0) {
            return null;
        }
        while (c >= 0 && c != '\n') {
            if (c != '\r') {
                if (text.length() >= MAX_LINE) {
                    throw new MeshFileException("Broken file: a line is longer than " + MAX_LINE + " characters");
                }
                text.append((char) c);
            }
            c = next();
        }
        return text.toString();
    }

    // The next whitespace-separated word, or null at the end.
    String word() throws IOException {
        int c = next();
        while (c >= 0 && c <= ' ') {
            c = next();
        }
        if (c < 0) {
            return null;
        }
        text.setLength(0);
        while (c > ' ') {
            if (text.length() >= MAX_LINE) {
                throw new MeshFileException("Broken file: a value is too long");
            }
            text.append((char) c);
            c = next();
        }
        return text.toString();
    }

    void fully(byte[] into, int count) throws IOException {
        int done = 0;
        while (done < count) {
            if (!fill()) {
                throw new MeshFileException("Broken file: it ends too early");
            }
            int take = Math.min(count - done, limit - position);
            System.arraycopy(buffer, position, into, done, take);
            position += take;
            done += take;
        }
    }
}
