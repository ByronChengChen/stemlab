package com.byron.stemlab;

import java.util.Arrays;

/**
 * Streaming sample-rate converter (Catmull-Rom cubic) for stereo/mono PCM.
 *
 * <p>Phone files are often 48 kHz while the model wants 44.1 kHz. Processing block by
 * block keeps memory flat: the decoder never has to hold the whole track.</p>
 */
public final class StreamResampler {
    private final int channels;
    private final double ratio;
    private float[] carry = new float[0];
    private long inputPos;
    private long outIndex;

    public StreamResampler(int inRate, int outRate, int channels) {
        if (inRate <= 0 || outRate <= 0) throw new IllegalArgumentException("bad rates");
        this.channels = channels;
        this.ratio = (double) inRate / (double) outRate;
    }

    public boolean isIdentity() {
        return Math.abs(ratio - 1.0) < 1e-9;
    }

    /** Upper bound of frames this call can emit, for buffer sizing. */
    public static int maxOutputFrames(int inFrames, int inRate, int outRate) {
        return (int) Math.ceil(inFrames * (double) outRate / inRate) + 8;
    }

    /** Converts one block; returns the number of output frames written to {@code out}. */
    public int process(float[] in, int inFrames, float[] out) {
        int ch = channels;
        int carryFrames = carry.length / ch;
        float[] buf = new float[(carryFrames + inFrames) * ch];
        System.arraycopy(carry, 0, buf, 0, carry.length);
        System.arraycopy(in, 0, buf, carry.length, inFrames * ch);
        int bufFrames = carryFrames + inFrames;
        long base = inputPos - carryFrames;

        int outN = 0;
        int cap = out.length / ch;
        while (outN < cap) {
            double t = outIndex * ratio;
            long i = (long) Math.floor(t);
            float frac = (float) (t - i);
            long local = i - base;
            if (local < 0) break;
            if (local + 2 >= bufFrames) break;
            for (int c = 0; c < ch; c++) {
                out[outN * ch + c] = cubic(buf, bufFrames, (int) local, c, frac);
            }
            outN++;
            outIndex++;
        }

        int keep = Math.min(3, bufFrames);
        carry = Arrays.copyOfRange(buf, (bufFrames - keep) * ch, bufFrames * ch);
        inputPos += inFrames;
        return outN;
    }

    private float cubic(float[] buf, int bufFrames, int i, int c, float f) {
        float p0 = sample(buf, bufFrames, i - 1, c);
        float p1 = sample(buf, bufFrames, i, c);
        float p2 = sample(buf, bufFrames, i + 1, c);
        float p3 = sample(buf, bufFrames, i + 2, c);
        float a = -0.5f * p0 + 1.5f * p1 - 1.5f * p2 + 0.5f * p3;
        float b = p0 - 2.5f * p1 + 2f * p2 - 0.5f * p3;
        float d = -0.5f * p0 + 0.5f * p2;
        return ((a * f + b) * f + d) * f + p1;
    }

    private float sample(float[] buf, int bufFrames, int idx, int c) {
        if (idx < 0) idx = 0;
        if (idx >= bufFrames) idx = bufFrames - 1;
        return buf[idx * channels + c];
    }
}