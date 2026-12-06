package com.byron.stemlab;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;

import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.Collections;

/**
 * htdemucs (4-stem) inference for one track, chunked exactly like the reference
 * implementation: fixed 7.8 s segments, 25 % overlap, triangular cross-fade.
 *
 * <p>Runs on ONNX Runtime with graph optimisations disabled on purpose: enabling them
 * inflates the resident set of this graph from ~300 MB to ~5 GB (measured), which no
 * phone can afford. Per-chunk latency is unaffected in practice on CPU.</p>
 */
public final class OnnxSeparator implements Closeable {
    public static final int SAMPLE_RATE = 44100;
    public static final int SEGMENT = 343980;              // 7.8 s @ 44.1 kHz
    public static final int OVERLAP = SEGMENT / 4;
    public static final int STRIDE = SEGMENT - OVERLAP;
    public static final String[] STEMS = {"vocals", "drums", "bass", "other"};
    // Model row order is (drums, bass, other, vocals); keep both mappings explicit.
    private static final String[] MODEL_ORDER = {"drums", "bass", "other", "vocals"};

    public interface Listener {
        void onChunk(int index, int total, long elapsedMs);

        boolean isCancelled();
    }

    private final OrtEnvironment env;
    private final OrtSession session;
    private final ByteBuffer inputBytes;
    private final FloatBuffer inputBuffer;

    public OnnxSeparator(File model, int threads) throws OrtException {
        this.env = OrtEnvironment.getEnvironment();
        OrtSession.SessionOptions opts = new OrtSession.SessionOptions();
        opts.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.NO_OPT);
        opts.setCPUArenaAllocator(false);
        opts.setIntraOpNumThreads(Math.max(1, threads));
        opts.setInterOpNumThreads(1);
        this.session = env.createSession(model.getAbsolutePath(), opts);
        this.inputBytes = ByteBuffer.allocateDirect(2 * SEGMENT * 4).order(ByteOrder.nativeOrder());
        this.inputBuffer = inputBytes.asFloatBuffer();
    }

    public void separate(File mixWav, File outDir, Listener listener) throws IOException, OrtException {
        if (!outDir.isDirectory() && !outDir.mkdirs()) throw new IOException("cannot create " + outDir);
        try (WavReader in = new WavReader(mixWav)) {
            if (in.sampleRate() != SAMPLE_RATE) {
                throw new IOException("input must be " + SAMPLE_RATE + " Hz, got " + in.sampleRate());
            }
            long total = in.frames();
            int chunks = (int) Math.max(1, (total + STRIDE - 1) / STRIDE);
            float[] planar = new float[2 * SEGMENT];
            long t0 = System.currentTimeMillis();
            try (OverlapAddSink sink = new OverlapAddSink(outDir, STEMS, SEGMENT, total)) {
                for (int i = 0; i < chunks; i++) {
                    if (listener != null && listener.isCancelled()) throw new IOException("cancelled");
                    long start = (long) i * STRIDE;
                    int len = (int) Math.min(SEGMENT, Math.max(0, total - start));
                    in.readPlanar(start, len, planar);
                    float[][] chunk = runSegment(planar, len);
                    sink.push(chunk, len);
                    if (listener != null) {
                        listener.onChunk(i + 1, chunks, System.currentTimeMillis() - t0);
                    }
                }
                sink.finish();
            }
        }
    }

    /** Runs one segment; returns [stem][2 * len] following {@link #STEMS} order. */
    private float[][] runSegment(float[] planar, int len) throws OrtException {
        inputBuffer.clear();
        inputBuffer.put(planar, 0, 2 * SEGMENT);
        inputBuffer.position(0);
        long[] shape = {1, 2, SEGMENT};
        try (OnnxTensor tensor = OnnxTensor.createTensor(env, inputBuffer, shape);
             OrtSession.Result result = session.run(Collections.singletonMap("mix", tensor))) {
            FloatBuffer out = ((OnnxTensor) result.get(0)).getFloatBuffer();
            float[][] chunk = new float[STEMS.length][2 * len];
            for (int s = 0; s < STEMS.length; s++) {
                int row = modelRow(STEMS[s]);
                for (int c = 0; c < 2; c++) {
                    int src = (row * 2 + c) * SEGMENT;
                    for (int j = 0; j < len; j++) {
                        chunk[s][c * len + j] = out.get(src + j);
                    }
                }
            }
            return chunk;
        }
    }

    private static int modelRow(String stem) {
        for (int i = 0; i < MODEL_ORDER.length; i++) {
            if (MODEL_ORDER[i].equals(stem)) return i;
        }
        throw new IllegalArgumentException(stem);
    }

    @Override
    public void close() {
        try {
            session.close();
        } catch (OrtException ignored) {
        }
    }
}