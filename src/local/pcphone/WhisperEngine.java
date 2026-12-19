package local.pcphone;

final class WhisperEngine implements AutoCloseable {

    static final int THREAD_COUNT = 4; // provisional: from the proof of concept, settle with S2 measurements

    static {
        System.loadLibrary("pcwhisper");
    }

    private long handle;

    private WhisperEngine(long handle) {
        this.handle = handle;
    }

    static WhisperEngine load(String modelPath) {
        long loadedHandle = nativeLoad(modelPath);
        return new WhisperEngine(loadedHandle);
    }

    Transcript transcribe(float[] pcm16kMono, String allowedLanguages) {
        String languageAndText = nativeTranscribe(handle, pcm16kMono, THREAD_COUNT, allowedLanguages);
        int tab = languageAndText.indexOf('\t');
        return new Transcript(languageAndText.substring(0, tab), languageAndText.substring(tab + 1));
    }

    static final class Transcript {

        private final String language;
        private final String text;

        Transcript(String language, String text) {
            this.language = language;
            this.text = text;
        }

        String language() {
            return language;
        }

        String text() {
            return text;
        }
    }

    @Override
    public void close() {
        nativeFree(handle);
        handle = 0;
    }

    private static native long nativeLoad(String modelPath);

    private static native String nativeTranscribe(long handle, float[] pcm, int threads, String allowedLanguages);

    private static native void nativeFree(long handle);
}
