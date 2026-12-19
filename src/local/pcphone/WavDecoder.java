package local.pcphone;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

final class WavDecoder {

    static final int SAMPLE_RATE = 16000;

    private static final int CHUNK_HEADER_BYTES = 8;
    private static final int RIFF_HEADER_BYTES = 12;
    private static final short FORMAT_PCM = 1;
    private static final short BITS_PER_SAMPLE = 16;
    private static final float SAMPLE_SCALE = 32768f;

    private WavDecoder() {
    }

    static float[] decode(InputStream input) throws IOException {
        byte[] bytes = readAll(input);
        ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        boolean isWave = bytes.length >= RIFF_HEADER_BYTES && tag(bytes, 0).equals("RIFF") && tag(bytes, 8).equals("WAVE");
        if (!isWave) {
            throw new IllegalArgumentException("not a RIFF WAVE file");
        }
        boolean formatSeen = false;
        int position = RIFF_HEADER_BYTES;
        while (position + CHUNK_HEADER_BYTES <= bytes.length) {
            String chunkTag = tag(bytes, position);
            int chunkSize = buffer.getInt(position + 4);
            int body = position + CHUNK_HEADER_BYTES;
            if (chunkTag.equals("fmt ")) {
                requireSupportedFormat(buffer, body);
                formatSeen = true;
            } else if (chunkTag.equals("data")) {
                if (!formatSeen) {
                    throw new IllegalArgumentException("data chunk before fmt chunk");
                }
                int available = Math.min(chunkSize, bytes.length - body);
                return samples(buffer, body, available / 2);
            }
            position = body + chunkSize + (chunkSize & 1);
        }
        throw new IllegalArgumentException("no data chunk");
    }

    private static void requireSupportedFormat(ByteBuffer buffer, int body) {
        short format = buffer.getShort(body);
        short channels = buffer.getShort(body + 2);
        int rate = buffer.getInt(body + 4);
        short bits = buffer.getShort(body + 14);
        boolean supported = format == FORMAT_PCM && channels == 1 && rate == SAMPLE_RATE && bits == BITS_PER_SAMPLE;
        if (!supported) {
            throw new IllegalArgumentException("wav must be 16-bit PCM, 16 kHz, mono");
        }
    }

    private static float[] samples(ByteBuffer buffer, int start, int count) {
        float[] pcm = new float[count];
        for (int index = 0; index < count; index++) {
            pcm[index] = buffer.getShort(start + index * 2) / SAMPLE_SCALE;
        }
        return pcm;
    }

    private static String tag(byte[] bytes, int offset) {
        return new String(bytes, offset, 4, StandardCharsets.US_ASCII);
    }

    private static byte[] readAll(InputStream input) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] chunk = new byte[64 * 1024];
        int read = input.read(chunk);
        while (read != -1) {
            output.write(chunk, 0, read);
            read = input.read(chunk);
        }
        return output.toByteArray();
    }
}
