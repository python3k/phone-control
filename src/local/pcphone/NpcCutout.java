package local.pcphone;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;

import android.content.Context;
import android.graphics.Bitmap;

import java.io.File;
import java.io.IOException;
import java.nio.FloatBuffer;
import java.util.Collections;

// Cuts the most salient subject out of a picture with U2-Net on ONNX Runtime, on the device and offline. The model
// is packed in the APK and copied to the app's files once. The session is made when a picture comes and released
// right after its cut-out, so the model's memory is held only while it cuts; call cut() and release() on the same
// worker thread. The runtime's environment is a process-wide singleton whose close() does nothing.
final class NpcCutout {

    static final String MODEL_ASSET = "u2net.onnx";
    private static final int THREADS = 4;
    private static final double BYTES_PER_MB = 1024.0 * 1024.0;

    private final Context context;
    private OrtSession session;
    private OrtSession.SessionOptions options;
    private String inputName;

    NpcCutout(Context context) {
        this.context = context.getApplicationContext();
    }

    // The subject on a transparent background, trimmed to its visible pixels; null when nothing stood out.
    Bitmap cut(Bitmap source) throws IOException, OrtException {
        OrtSession model = session();
        int size = NpcMath.MODEL_SIZE;
        Bitmap small = Bitmap.createScaledBitmap(source, size, size, true);
        int[] smallPixels = new int[size * size];
        small.getPixels(smallPixels, 0, size, 0, 0, size, size);
        if (small != source) {
            small.recycle();
        }
        float[] input = NpcMath.modelInput(smallPixels, size);
        float[] prediction = new float[size * size];
        OrtEnvironment environment = OrtEnvironment.getEnvironment();
        try (OnnxTensor tensor = OnnxTensor.createTensor(environment, FloatBuffer.wrap(input), new long[] {1, 3, size, size});
             OrtSession.Result result = model.run(Collections.singletonMap(inputName, tensor))) {
            FloatBuffer output = ((OnnxTensor) result.get(0)).getFloatBuffer();
            output.get(prediction, 0, prediction.length);
        }
        int width = source.getWidth();
        int height = source.getHeight();
        int[] alpha = NpcMath.alphaFor(NpcMath.normalizedMask(prediction), size, size, width, height);
        int[] bounds = NpcMath.trimBounds(alpha, width, height);
        if (bounds == null) {
            return null;
        }
        int[] pixels = new int[width * height];
        source.getPixels(pixels, 0, width, 0, 0, width, height);
        int[] cutOut = NpcMath.withAlpha(pixels, alpha);
        int trimmedWidth = bounds[2] - bounds[0];
        int trimmedHeight = bounds[3] - bounds[1];
        Bitmap figure = Bitmap.createBitmap(trimmedWidth, trimmedHeight, Bitmap.Config.ARGB_8888);
        figure.setPixels(cutOut, bounds[1] * width + bounds[0], width, 0, 0, trimmedWidth, trimmedHeight);
        return figure;
    }

    boolean loaded() {
        return session != null;
    }

    void release() {
        if (session == null) {
            return;
        }
        double nativeBefore = nativeMb();
        try {
            session.close();
        } catch (OrtException problem) {
            AppLog.info("npc model close failed: " + problem.getMessage());
        }
        options.close();
        session = null;
        options = null;
        inputName = null;
        AppLog.info(String.format(java.util.Locale.ROOT, "npc model released, heap MB native=%.1f->%.1f java=%.1f", nativeBefore, nativeMb(), javaMb()));
    }

    private OrtSession session() throws IOException, OrtException {
        if (session != null) {
            return session;
        }
        long startedAt = System.currentTimeMillis();
        File file = BundledAsset.extractOnce(context, MODEL_ASSET);
        OrtSession.SessionOptions wanted = new OrtSession.SessionOptions();
        try {
            wanted.setIntraOpNumThreads(THREADS);
            wanted.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT);
            session = OrtEnvironment.getEnvironment().createSession(file.getAbsolutePath(), wanted);
        } catch (OrtException | RuntimeException problem) {
            wanted.close();
            throw problem;
        }
        options = wanted;
        inputName = session.getInputNames().iterator().next();
        AppLog.info(String.format(java.util.Locale.ROOT, "npc model loaded ms=%d input=%s, heap MB native=%.1f java=%.1f",
            System.currentTimeMillis() - startedAt, inputName, nativeMb(), javaMb()));
        return session;
    }

    private static double nativeMb() {
        return android.os.Debug.getNativeHeapAllocatedSize() / BYTES_PER_MB;
    }

    private static double javaMb() {
        return (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / BYTES_PER_MB;
    }
}
