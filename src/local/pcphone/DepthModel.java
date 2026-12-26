package local.pcphone;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;

import java.io.IOException;
import java.nio.FloatBuffer;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

// Depth Anything V2 Small on ONNX Runtime, read from the depth model folder (DepthSettings): loaded once for a build,
// run once per view, closed right after. The preferred precision is tried first; when its file does not load or its
// first run fails, the other one is used. Runs on NpcStage's worker thread.
final class DepthModel implements AutoCloseable {

    static final int THREADS = 4;
    private static final double BYTES_PER_MB = 1024.0 * 1024.0;

    private final List<DepthSettings.Candidate> candidates;
    private int next;
    private OrtSession session;
    private OrtSession.SessionOptions options;
    private String inputName;
    private DepthSettings.Precision loaded;
    private boolean ranOnce;

    DepthModel(DepthSettings settings) throws IOException {
        candidates = settings.candidates();
        if (candidates.isEmpty()) {
            throw new IOException(settings.missingText());
        }
    }

    DepthSettings.Precision precision() {
        return loaded;
    }

    // Relative inverse depth on the input's own pixels (larger is nearer).
    float[] run(DepthInput input) throws IOException {
        while (true) {
            open();
            try {
                float[] depth = runOnce(input);
                ranOnce = true;
                return depth;
            } catch (OrtException | RuntimeException problem) {
                if (ranOnce || next >= candidates.size()) {
                    throw new IOException("depth model failed: " + problem.getMessage(), problem);
                }
                AppLog.info("npc depth model " + loaded.code() + " failed its first run, trying the next file: " + problem.getMessage());
                closeSession();
            }
        }
    }

    private float[] runOnce(DepthInput input) throws OrtException {
        OrtEnvironment environment = OrtEnvironment.getEnvironment();
        try (OnnxTensor tensor = OnnxTensor.createTensor(environment, FloatBuffer.wrap(input.pixels), new long[] {1, 3, input.height, input.width});
             OrtSession.Result result = session.run(Collections.singletonMap(inputName, tensor))) {
            OnnxTensor output = (OnnxTensor) result.get(0);
            long[] shape = output.getInfo().getShape();
            int outHeight = (int) shape[shape.length - 2];
            int outWidth = (int) shape[shape.length - 1];
            FloatBuffer buffer = output.getFloatBuffer();
            float[] raw = new float[outWidth * outHeight];
            buffer.get(raw);
            return input.toView(raw, outWidth, outHeight);
        }
    }

    // Opens the next file that loads; throws when none is left.
    private void open() throws IOException {
        if (session != null) {
            return;
        }
        IOException last = null;
        while (next < candidates.size()) {
            DepthSettings.Candidate candidate = candidates.get(next++);
            long started = System.currentTimeMillis();
            OrtSession.SessionOptions wanted = new OrtSession.SessionOptions();
            try {
                wanted.setIntraOpNumThreads(THREADS);
                wanted.setInterOpNumThreads(1);
                wanted.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT);
                session = OrtEnvironment.getEnvironment().createSession(candidate.file.getAbsolutePath(), wanted);
                options = wanted;
                inputName = session.getInputNames().iterator().next();
                loaded = candidate.precision;
                AppLog.info(String.format(Locale.ROOT, "npc depth model loaded %s %s ms=%d input=%s, heap MB native=%.1f java=%.1f",
                    loaded.code(), candidate.file.getPath(), System.currentTimeMillis() - started, inputName, nativeMb(), javaMb()));
                return;
            } catch (OrtException | RuntimeException problem) {
                wanted.close();
                session = null;
                AppLog.info("npc depth model " + candidate.file.getPath() + " did not load: " + problem.getMessage());
                last = new IOException("depth model did not load: " + problem.getMessage(), problem);
            }
        }
        throw last == null ? new IOException("depth model did not load") : last;
    }

    private void closeSession() {
        if (session == null) {
            return;
        }
        try {
            session.close();
        } catch (OrtException problem) {
            AppLog.info("npc depth model close failed: " + problem.getMessage());
        }
        options.close();
        session = null;
        options = null;
    }

    @Override
    public void close() {
        if (session == null) {
            return;
        }
        double before = nativeMb();
        closeSession();
        AppLog.info(String.format(Locale.ROOT, "npc depth model released, heap MB native=%.1f->%.1f java=%.1f", before, nativeMb(), javaMb()));
    }

    static double nativeMb() {
        return android.os.Debug.getNativeHeapAllocatedSize() / BYTES_PER_MB;
    }

    static double javaMb() {
        return (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / BYTES_PER_MB;
    }
}
