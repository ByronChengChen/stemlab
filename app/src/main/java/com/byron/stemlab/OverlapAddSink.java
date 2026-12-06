package com.byron.stemlab;

import java.io.Closeable;
import java.io.File;
import java.io.IOException;

/**
 * Overlap-add accumulator for chunked separation.
 *
 * <p>Memory stays flat regardless of track length: only the overlap tail is kept in
 * RAM, everything already finalised is streamed to the per-stem WAV files. This is
 * what makes a 6-minute song fit in a phone's memory.</p>
 *
 * <p>Windowing and normalisation mirror the reference implementation: a triangular
 * window that fades over the first and last quarter of a segment, and division by
 * the accumulated weight.</p>
 */
public final class OverlapAddSink implements Closeable {
    private final int segment;
    private final int overlap;
    private final int stems;
    private final float[] window;
    private final WavWriter[] writers;
    private final float[][] tail;        // [stem][ch * overlap]
    private final float[] tailWeight;    // [overlap]
    private long writtenFrames;
    private final long totalFrames;

    public OverlapAddSink(File outDir, String[] names, int segmentSamples, long totalFrames) throws IOException {
        this.segment = segmentSamples;
        this.overlap = segmentSamples / 4;
        this.stems = names.length;
        this.totalFrames = totalFrames;
        this.window = makeWindow(segmentSamples, overlap);
        this.writers = new WavWriter[stems];
        for (int s = 0; s < stems; s++) {
            writers[s] = new WavWriter(new File(outDir, names[s] + ".wav"), OnnxSeparator.SAMPLE_RATE, 2);
        }
        this.tail = new float[stems][2 * overlap];
        this.tailWeight = new float[overlap];
    }

    public static float[] makeWindow(int segment, int overlap) {
        float[] w = new float[segment];
        java.util.Arrays.fill(w, 1f);
        for (int i = 0; i < overlap; i++) {
            float v = i / (float) (overlap - 1);
            w[i] = v;                     // fade in
            w[segment - 1 - i] = v;       // fade out
        }
        return w;
    }

    /** Adds one chunk result: {@code chunk[stem][ch * len + frame]}. */
    public void push(float[][] chunk, int len) throws IOException {
        int n = Math.min(len, segment);
        int first = Math.min(n, overlap);

        // 1) finish the region shared with the previous chunk (previous tail)
        for (int s = 0; s < stems; s++) {
            for (int c = 0; c < 2; c++) {
                for (int j = 0; j < first; j++) {
                    tail[s][c * overlap + j] += chunk[s][c * n + j] * window[j];
                }
            }
        }
        for (int j = 0; j < first; j++) {
            tailWeight[j] += window[j];
        }
        if (first == overlap) {
            flushTail(overlap);
        }

        // 2) middle: fully covered by this chunk alone (window == 1)
        if (n > overlap) {
            int midStart = overlap;
            int midEnd = Math.max(midStart, n - overlap);
            int midLen = midEnd - midStart;
            if (midLen > 0) {
                float[] tmp = new float[2 * midLen];
                for (int s = 0; s < stems; s++) {
                    for (int c = 0; c < 2; c++) {
                        int src = c * n + midStart;
                        int dst = c * midLen;
                        for (int j = 0; j < midLen; j++) {
                            tmp[dst + j] = chunk[s][src + j];
                        }
                    }
                    writers[s].writeFloats(tmp, 2 * midLen);
                }
                writtenFrames += midLen;
            }

            // 3) start a new tail from the end of this chunk
            int tStart = Math.max(overlap, n - overlap);
            int tLen = n - tStart;
            for (int s = 0; s < stems; s++) {
                for (int c = 0; c < 2; c++) {
                    for (int j = 0; j < tLen; j++) {
                        tail[s][c * overlap + j] = chunk[s][c * n + tStart + j] * window[tStart + j];
                    }
                }
            }
            for (int j = 0; j < tLen; j++) {
                tailWeight[j] = window[tStart + j];
            }
            for (int j = tLen; j < overlap; j++) {
                tailWeight[j] = 0f;
                for (int s = 0; s < stems; s++) {
                    tail[s][j] = 0f;
                    tail[s][overlap + j] = 0f;
                }
            }
        }
    }

    private void flushTail(int frames) throws IOException {
        long limit = totalFrames - writtenFrames;
        int n = (int) Math.max(0, Math.min(frames, limit));
        if (n == 0) return;
        float[] tmp = new float[2 * n];
        for (int s = 0; s < stems; s++) {
            for (int c = 0; c < 2; c++) {
                for (int j = 0; j < n; j++) {
                    float w = Math.max(tailWeight[j], 1e-8f);
                    tmp[c * n + j] = tail[s][c * overlap + j] / w;
                }
            }
            writers[s].writeFloats(tmp, 2 * n);
        }
        writtenFrames += n;
        java.util.Arrays.fill(tailWeight, 0f);
        for (float[] t : tail) java.util.Arrays.fill(t, 0f);
    }

    /** Writes whatever is still pending at the end of the track. */
    public void finish() throws IOException {
        flushTail(overlap);
    }

    @Override
    public void close() {
        for (WavWriter w : writers) w.close();
    }
}