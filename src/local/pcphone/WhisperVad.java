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
        long loadedHandle = nativeLoad(modelPath);
        return new WhisperVad(loadedHandle);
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
