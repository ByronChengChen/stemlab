package com.byron.stemlab;

import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;

/** Minimal 16-bit PCM WAV writer (44-byte RIFF header, sizes patched on close). */
public final class WavWriter implements Closeable {
    private final RandomAccessFile raf;
    private final int sampleRate;
    private final int channels;
    private long frames;
    private boolean closed;

    public WavWriter(File file, int sampleRate, int channels) throws IOException {
        this.raf = new RandomAccessFile(file, "rw");
        this.raf.setLength(0);
        this.sampleRate = sampleRate;
        this.channels = channels;
        writeHeader(0);
    }

    private void writeHeader(long frameCount) throws IOException {
        long dataBytes = frameCount * channels * 2L;
        raf.seek(0);
        raf.writeBytes("RIFF");
        writeIntLe((int) (36 + dataBytes));
        raf.writeBytes("WAVEfmt ");
        writeIntLe(16);                       // fmt chunk size
        writeShortLe(1);                      // PCM
        writeShortLe(channels);
        writeIntLe(sampleRate);
        writeIntLe(sampleRate * channels * 2); // byte rate
        writeShortLe(channels * 2);            // block align
        writeShortLe(16);                      // bits per sample
        raf.writeBytes("data");
        writeIntLe((int) dataBytes);
    }

    private void writeIntLe(int v) throws IOException {
        raf.write(v & 0xFF);
        raf.write((v >> 8) & 0xFF);
        raf.write((v >> 16) & 0xFF);
        raf.write((v >> 24) & 0xFF);
    }

    private void writeShortLe(int v) throws IOException {
        raf.write(v & 0xFF);
        raf.write((v >> 8) & 0xFF);
    }

    /** Writes interleaved float samples, clamping to [-1, 1]. */
    public void writeFloats(float[] interleaved, int count) throws IOException {
        byte[] buf = new byte[count * 2];
        for (int i = 0; i < count; i++) {
            float v = interleaved[i];
            if (v > 1f) v = 1f;
            else if (v < -1f) v = -1f;
            int s = Math.round(v * 32767f);
            buf[i * 2] = (byte) (s & 0xFF);
            buf[i * 2 + 1] = (byte) ((s >> 8) & 0xFF);
        }
        raf.write(buf);
        frames += count / channels;
    }

    public long frames() {
        return frames;
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        try {
            raf.seek(0);
            writeHeader(frames);
        } catch (IOException ignored) {
            // sizes are cosmetic for playback; nothing useful to do here
        }
        try {
            raf.close();
        } catch (IOException ignored) {
        }
    }
}