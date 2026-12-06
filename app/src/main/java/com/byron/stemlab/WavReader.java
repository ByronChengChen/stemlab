package com.byron.stemlab;

import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;

/** Random-access reader for 16-bit PCM WAV files produced by this app. */
public final class WavReader implements Closeable {
    private final RandomAccessFile raf;
    private final int channels;
    private final int sampleRate;
    private final long frames;
    private final long dataOffset;

    public WavReader(File file) throws IOException {
        raf = new RandomAccessFile(file, "r");
        byte[] riff = new byte[12];
        raf.readFully(riff);
        if (!new String(riff, 0, 4, "US-ASCII").equals("RIFF")
                || !new String(riff, 8, 4, "US-ASCII").equals("WAVE")) {
            throw new IOException("not a RIFF/WAVE file: " + file);
        }
        int ch = 2;
        int sr = 44100;
        long dataOff = -1;
        long dataLen = 0;
        long pos = 12;
        long fileLen = raf.length();
        byte[] head = new byte[8];
        while (pos + 8 <= fileLen) {
            raf.seek(pos);
            raf.readFully(head);
            String id = new String(head, 0, 4, "US-ASCII");
            int size = leInt(head, 4);
            if (id.equals("fmt ")) {
                byte[] fmt = new byte[Math.min(size, 16)];
                raf.readFully(fmt);
                ch = leShort(fmt, 2);
                sr = leInt(fmt, 4);
            } else if (id.equals("data")) {
                dataOff = pos + 8;
                dataLen = size;
                break;
            }
            pos += 8 + size + (size & 1);
        }
        if (dataOff < 0) throw new IOException("no data chunk: " + file);
        this.channels = ch;
        this.sampleRate = sr;
        this.dataOffset = dataOff;
        this.frames = dataLen / (ch * 2L);
    }

    private static int leInt(byte[] b, int off) {
        return (b[off] & 0xFF) | ((b[off + 1] & 0xFF) << 8) | ((b[off + 2] & 0xFF) << 16) | ((b[off + 3] & 0xFF) << 24);
    }

    private static int leShort(byte[] b, int off) {
        return (b[off] & 0xFF) | ((b[off + 1] & 0xFF) << 8);
    }

    public int channels() {
        return channels;
    }

    public int sampleRate() {
        return sampleRate;
    }

    public long frames() {
        return frames;
    }

    /**
     * Reads {@code count} stereo frames starting at {@code startFrame} into {@code dst}
     * (planar, 2 * count floats). Frames past EOF are zero-filled.
     */
    public void readPlanar(long startFrame, int count, float[] dst) throws IOException {
        java.util.Arrays.fill(dst, 0f);
        if (startFrame >= frames) return;
        int available = (int) Math.min(count, frames - startFrame);
        byte[] buf = new byte[available * channels * 2];
        raf.seek(dataOffset + startFrame * channels * 2L);
        raf.readFully(buf);
        if (channels == 1) {
            for (int i = 0; i < available; i++) {
                float v = leShort(buf, i * 2) / 32768f;
                dst[i] = v;
                dst[count + i] = v;
            }
        } else {
            for (int i = 0; i < available; i++) {
                int o = i * channels * 2;
                dst[i] = leShort(buf, o) / 32768f;
                dst[count + i] = leShort(buf, o + 2) / 32768f;
            }
        }
    }

    /** Reads interleaved stereo frames (used by the player). */
    public int readInterleaved(long startFrame, float[] dst, int maxFrames) throws IOException {
        if (startFrame >= frames || maxFrames <= 0) return 0;
        int available = (int) Math.min(maxFrames, frames - startFrame);
        byte[] buf = new byte[available * channels * 2];
        raf.seek(dataOffset + startFrame * channels * 2L);
        raf.readFully(buf);
        for (int i = 0; i < available; i++) {
            if (channels == 1) {
                float v = leShort(buf, i * 2) / 32768f;
                dst[i * 2] = v;
                dst[i * 2 + 1] = v;
            } else {
                int o = i * channels * 2;
                dst[i * 2] = leShort(buf, o) / 32768f;
                dst[i * 2 + 1] = leShort(buf, o + 2) / 32768f;
            }
        }
        return available;
    }

    @Override
    public void close() throws IOException {
        raf.close();
    }
}