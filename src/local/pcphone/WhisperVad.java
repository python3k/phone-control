package local.pcphone;

final class WhisperVad implements AutoCloseable {

    static {
        System.loadLibrary("pcwhisper");
    }

    private long handle;

    private WhisperVad(long handle) {
        this.handle = handle;
    }

    static WhisperVad load(String modelPath) {
        WhisperVad vad = new WhisperVad(nativeLoad(modelPath));
        // whisper.cpp leaves the detector's memory as it finds it; with NaN there it scores 0.3487365 for every frame
        vad.reset();
        return vad;
    }

    float probability(float[] frame) {
        return nativeProbability(handle, frame);
    }

    void reset() {
        nativeReset(handle);
    }

    @Override
    public void close() {
        nativeFree(handle);
        handle = 0;
    }

    private static native long nativeLoad(String modelPath);

    private static native float nativeProbability(long handle, float[] frame);

    private static native void nativeReset(long handle);

    private static native void nativeFree(long handle);
}
