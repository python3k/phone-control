package local.pcphone;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;

import java.io.File;
import java.nio.FloatBuffer;
import java.util.HashMap;
import java.util.Map;

// TripoSR on ONNX Runtime (the int8 encoder and the decoder from the vetted QtMeshEditor export, read from the model
// folder): one 512 px picture in, a coloured mesh out, as the phone trial did (docs/npc-360.md). The encoder session
// is closed right after its one run, which frees most of its memory before the grid is queried slice by slice. Runs
// in the build process only (MeshService), on one worker thread.
final class TriposrModel {

    interface Progress {
        void stage(MeshProgress.Stage stage, double fraction);
    }

    private static final String IMAGE_INPUT = "image";
    private static final String CODES_INPUT = "scene_codes";
    private static final String POINTS_INPUT = "points";

    private final File folder;
    private final int threads;

    TriposrModel(File folder, int threads) {
        this.folder = folder;
        this.threads = threads;
    }

    // Upright mesh (+y up, facing -z), largest part only, with vertex colours.
    Mesh build(byte[] rgb, int grid, Progress progress) throws OrtException {
        OrtEnvironment environment = OrtEnvironment.getEnvironment();
        progress.stage(MeshProgress.Stage.LOAD, 0);
        float[] codes;
        long[] codesShape;
        try (OrtSession.SessionOptions options = options();
             OrtSession encoder = environment.createSession(new File(folder, MeshSettings.ENCODER_FILE).getAbsolutePath(), options)) {
            progress.stage(MeshProgress.Stage.ENCODE, 0);
            try (OnnxTensor image = OnnxTensor.createTensor(environment, FloatBuffer.wrap(TriposrInput.floats(rgb)),
                     new long[] {1, 3, TriposrInput.SIZE, TriposrInput.SIZE});
                 OrtSession.Result result = encoder.run(single(IMAGE_INPUT, image))) {
                OnnxTensor output = (OnnxTensor) result.get(0);
                codesShape = output.getInfo().getShape();
                FloatBuffer buffer = output.getFloatBuffer();
                codes = new float[buffer.remaining()];
                buffer.get(codes);
            }
        }
        progress.stage(MeshProgress.Stage.GRID, 0);
        try (OrtSession.SessionOptions options = options();
             OrtSession decoder = environment.createSession(new File(folder, MeshSettings.DECODER_FILE).getAbsolutePath(), options);
             OnnxTensor scene = OnnxTensor.createTensor(environment, FloatBuffer.wrap(codes), codesShape)) {
            float[] density = new float[grid * grid * grid];
            int planes = MeshGrid.planesPerSlice(grid);
            int slices = MeshGrid.slices(grid);
            for (int slice = 0; slice < slices; slice++) {
                int first = slice * planes;
                float[] points = MeshGrid.slicePoints(grid, first, planes);
                query(environment, decoder, scene, points, density, first * grid * grid, null);
                progress.stage(MeshProgress.Stage.GRID, (slice + 1.0) / slices);
            }
            progress.stage(MeshProgress.Stage.SURFACE, 0);
            Mesh surface = SurfaceNets.extract(density, grid, SurfaceNets.TRIPOSR_LEVEL, MeshGrid.RADIUS).largestPart();
            density = null;
            if (surface.vertexCount() == 0) {
                throw new IllegalStateException("no shape found in the photo");
            }
            float[] colours = new float[surface.positions.length];
            int perQuery = MeshGrid.MAX_POINTS * 3;
            for (int start = 0; start < surface.positions.length; start += perQuery) {
                int end = Math.min(surface.positions.length, start + perQuery);
                float[] points = java.util.Arrays.copyOfRange(surface.positions, start, end);
                float[] some = new float[end - start];
                query(environment, decoder, scene, points, null, 0, some);
                System.arraycopy(some, 0, colours, start, some.length);
            }
            progress.stage(MeshProgress.Stage.SURFACE, 1);
            return surface.withColours(colours).upright();
        }
    }

    // One decoder call for these points: densities into density at offset, or colours into the start of colours.
    private static void query(OrtEnvironment environment, OrtSession decoder, OnnxTensor scene, float[] points,
                              float[] density, int offset, float[] colours) throws OrtException {
        int count = points.length / 3;
        try (OnnxTensor where = OnnxTensor.createTensor(environment, FloatBuffer.wrap(points), new long[] {1, count, 3})) {
            Map<String, OnnxTensor> inputs = new HashMap<>();
            inputs.put(CODES_INPUT, scene);
            inputs.put(POINTS_INPUT, where);
            try (OrtSession.Result result = decoder.run(inputs)) {
                if (density != null) {
                    ((OnnxTensor) result.get(0)).getFloatBuffer().get(density, offset, count);
                } else {
                    ((OnnxTensor) result.get(1)).getFloatBuffer().get(colours, 0, count * 3);
                }
            }
        }
    }

    private OrtSession.SessionOptions options() throws OrtException {
        OrtSession.SessionOptions options = new OrtSession.SessionOptions();
        try {
            options.setIntraOpNumThreads(threads);
            options.setInterOpNumThreads(1);
            options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT);
        } catch (OrtException problem) {
            options.close();
            throw problem;
        }
        return options;
    }

    private static Map<String, OnnxTensor> single(String name, OnnxTensor tensor) {
        Map<String, OnnxTensor> inputs = new HashMap<>();
        inputs.put(name, tensor);
        return inputs;
    }
}
