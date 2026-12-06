package com.byron.stemlab;

/** Pure mixing maths, kept free of Android types so it can be unit-tested on a JVM. */
public final class MixMath {
    private MixMath() {
    }

    /**
     * Sums the enabled stems into {@code out} (interleaved stereo).
     *
     * @param blocks per-stem interleaved blocks, each {@code 2 * frames} long; a null
     *               entry is treated as silence (used for stems that are still loading)
     * @param gains  per-stem linear gain (0 = muted, 1 = unity)
     */
    public static void mix(float[][] blocks, float[] gains, int frames, float[] out, int outOffset) {
        int n = frames * 2;
        for (int i = 0; i < n; i++) out[outOffset + i] = 0f;
        for (int s = 0; s < blocks.length; s++) {
            float g = s < gains.length ? gains[s] : 0f;
            float[] b = blocks[s];
            if (b == null || g == 0f) continue;
            for (int i = 0; i < n; i++) out[outOffset + i] += b[i] * g;
        }
        for (int i = 0; i < n; i++) out[outOffset + i] = softClip(out[outOffset + i]);
    }

    /** Soft knee above 0.9 FS so a loud 4-stem sum distorts instead of clipping hard. */
    public static float softClip(float x) {
        final float knee = 0.9f;
        float a = Math.abs(x);
        if (a <= knee) return x;
        float over = a - knee;
        float limited = knee + (1f - knee) * (float) Math.tanh(over / (1f - knee));
        return x < 0 ? -limited : limited;
    }

    /** Converts interleaved floats to 16-bit PCM (used for offline exports/tests). */
    public static void toShort(float[] in, short[] out, int count) {
        for (int i = 0; i < count; i++) {
            float v = in[i];
            if (v > 1f) v = 1f;
            else if (v < -1f) v = -1f;
            out[i] = (short) Math.round(v * 32767f);
        }
    }
}