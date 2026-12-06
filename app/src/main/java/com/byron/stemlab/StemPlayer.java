package com.byron.stemlab;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;

/**
 * Plays N stems in sync through a single {@link AudioTrack}.
 *
 * <p>Every stem is read from disk at the same frame position and summed with its own gain, so
 * enabling or muting a stem is a gain change rather than a second player. Independent players would
 * drift apart within seconds and could not share a seek position.</p>
 */
public final class StemPlayer {
    private static final int RATE = OnnxSeparator.SAMPLE_RATE;
    private static final int BLOCK = 4096;

    private final WavReader[] readers;
    private final float[] gains;
    private final boolean[] enabled;
    private final float[] effective;
    private final float[][] blocks;
    private final float[] out;
    private final long total;

    private AudioTrack track;
    private Thread thread;
    private volatile boolean running;
    private volatile boolean playing;
    private volatile long position;
    private volatile long seekRequest = -1;

    public StemPlayer(File dir, String[] stems) throws IOException {
        readers = new WavReader[stems.length];
        gains = new float[stems.length];
        enabled = new boolean[stems.length];
        effective = new float[stems.length];
        blocks = new float[stems.length][BLOCK * 2];
        out = new float[BLOCK * 2];
        long min = Long.MAX_VALUE;
        for (int i = 0; i < stems.length; i++) {
            readers[i] = new WavReader(new File(dir, stems[i] + ".wav"));
            gains[i] = 1f;
            enabled[i] = true;
            min = Math.min(min, readers[i].frames());
        }
        total = min == Long.MAX_VALUE ? 0 : min;
    }

    public long durationFrames() {
        return total;
    }

    public long positionFrames() {
        return position;
    }

    public boolean isPlaying() {
        return playing;
    }

    public void setGain(int index, float gain) {
        if (index >= 0 && index < gains.length) gains[index] = Math.max(0f, gain);
    }

    public void setEnabled(int index, boolean on) {
        if (index >= 0 && index < enabled.length) enabled[index] = on;
    }

    public synchronized void play() {
        if (track == null) initTrack();
        if (!running) {
            running = true;
            thread = new Thread(this::loop, "stem-mixer");
            thread.start();
        }
        playing = true;
        if (track.getPlayState() != AudioTrack.PLAYSTATE_PLAYING) track.play();
    }

    public void pause() {
        playing = false;
        if (track != null && track.getPlayState() == AudioTrack.PLAYSTATE_PLAYING) track.pause();
    }

    public void seekTo(long frame) {
        seekRequest = Math.max(0, Math.min(total, frame));
    }

    private void initTrack() {
        int minBytes = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT);
        int bufferBytes = Math.max(minBytes, BLOCK * 2 * 4 * 3);
        track = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                        .setSampleRate(RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .build())
                .setBufferSizeInBytes(bufferBytes)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build();
    }

    private void loop() {
        try {
            while (running) {
                if (!playing) {
                    Thread.sleep(15);
                    continue;
                }
                long seek = seekRequest;
                if (seek >= 0) {
                    seekRequest = -1;
                    position = seek;
                    track.pause();
                    track.flush();
                    track.play();
                }
                long pos = position;
                if (pos >= total) {
                    playing = false;
                    track.pause();
                    continue;
                }
                for (int i = 0; i < readers.length; i++) {
                    if (enabled[i]) {
                        int got = readers[i].readInterleaved(pos, blocks[i], BLOCK);
                        if (got < BLOCK) Arrays.fill(blocks[i], got * 2, BLOCK * 2, 0f);
                        effective[i] = gains[i];
                    } else {
                        Arrays.fill(blocks[i], 0f);
                        effective[i] = 0f;
                    }
                }
                MixMath.mix(blocks, effective, BLOCK, out, 0);
                int written = track.write(out, 0, BLOCK * 2, AudioTrack.WRITE_BLOCKING);
                if (written < 0) {
                    playing = false;
                    break;
                }
                position = pos + BLOCK;
            }
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        } catch (IOException e) {
            playing = false;
        }
    }

    public synchronized void release() {
        running = false;
        playing = false;
        if (thread != null) {
            try {
                thread.join(1000);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            thread = null;
        }
        if (track != null) {
            try {
                track.stop();
            } catch (IllegalStateException ignored) {
            }
            track.release();
            track = null;
        }
        for (WavReader r : readers) {
            try {
                r.close();
            } catch (IOException ignored) {
            }
        }
    }
}