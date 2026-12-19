package local.pcphone;

final class SampleRing {

    private final float[] samples;
    private int writeIndex;
    private int stored;

    SampleRing(int capacity) {
        this.samples = new float[capacity];
    }

    void write(float[] source, int count) {
        for (int index = 0; index < count; index++) {
            samples[writeIndex] = source[index];
            writeIndex = (writeIndex + 1) % samples.length;
        }
        stored = Math.min(samples.length, stored + count);
    }

    int size() {
        return stored;
    }

    float[] snapshot() {
        float[] oldestFirst = new float[stored];
        int start = (writeIndex - stored + samples.length) % samples.length;
        for (int index = 0; index < stored; index++) {
            oldestFirst[index] = samples[(start + index) % samples.length];
        }
        return oldestFirst;
    }

    void keepNewest(int count) {
        stored = Math.min(stored, count);
    }

    void clear() {
        writeIndex = 0;
        stored = 0;
    }
}
