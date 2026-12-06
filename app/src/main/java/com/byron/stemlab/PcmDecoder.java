package com.byron.stemlab;

import android.content.Context;
import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Decodes any audio file the platform can read into a 44.1 kHz stereo 16-bit WAV.
 *
 * <p>Phone libraries mix sample rates freely (44.1 kHz MP3, 48 kHz M4A/FLAC), while the model only
 * accepts 44.1 kHz. Decoding and resampling happen block by block so a six-minute track never has to
 * be held in memory.</p>
 */
public final class PcmDecoder {
    public static final int TARGET_RATE = OnnxSeparator.SAMPLE_RATE;

    public interface Progress {
        void onProgress(float fraction);
    }

    private PcmDecoder() {
    }

    /** @return the number of frames written. */
    public static long decode(Context context, Uri uri, File outWav, Progress progress) throws IOException {
        MediaExtractor extractor = new MediaExtractor();
        MediaCodec codec = null;
        WavWriter writer = null;
        try {
            extractor.setDataSource(context, uri, null);
            int trackIndex = -1;
            MediaFormat format = null;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat f = extractor.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) {
                    trackIndex = i;
                    format = f;
                    break;
                }
            }
            if (trackIndex < 0 || format == null) throw new IOException("没有找到音频轨");
            extractor.selectTrack(trackIndex);

            String mime = format.getString(MediaFormat.KEY_MIME);
            codec = MediaCodec.createDecoderByType(mime);
            codec.configure(format, null, null, 0);
            codec.start();

            int sourceRate = format.containsKey(MediaFormat.KEY_SAMPLE_RATE)
                    ? format.getInteger(MediaFormat.KEY_SAMPLE_RATE) : TARGET_RATE;
            int sourceChannels = format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)
                    ? format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : 2;
            long durationUs = format.containsKey(MediaFormat.KEY_DURATION)
                    ? format.getLong(MediaFormat.KEY_DURATION) : 0L;

            StreamResampler resampler = sourceRate == TARGET_RATE
                    ? null : new StreamResampler(sourceRate, TARGET_RATE, 2);
            writer = new WavWriter(outWav, TARGET_RATE, 2);

            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inputDone = false;
            boolean outputDone = false;
            int pcmEncoding = AudioFormat.ENCODING_PCM_16BIT;

            while (!outputDone) {
                if (!inputDone) {
                    int inIndex = codec.dequeueInputBuffer(10000);
                    if (inIndex >= 0) {
                        ByteBuffer inBuf = codec.getInputBuffer(inIndex);
                        int size = inBuf == null ? -1 : extractor.readSampleData(inBuf, 0);
                        if (size < 0) {
                            codec.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            codec.queueInputBuffer(inIndex, 0, size, extractor.getSampleTime(), 0);
                            extractor.advance();
                        }
                    }
                }

                int outIndex = codec.dequeueOutputBuffer(info, 10000);
                if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat outFormat = codec.getOutputFormat();
                    if (outFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        int rate = outFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                        if (rate != sourceRate && writer.frames() == 0) {
                            sourceRate = rate;
                            resampler = sourceRate == TARGET_RATE
                                    ? null : new StreamResampler(sourceRate, TARGET_RATE, 2);
                        }
                    }
                    if (outFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        sourceChannels = Math.max(1, outFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT));
                    }
                    if (outFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                        pcmEncoding = outFormat.getInteger(MediaFormat.KEY_PCM_ENCODING);
                    }
                } else if (outIndex >= 0) {
                    ByteBuffer outBuf = codec.getOutputBuffer(outIndex);
                    if (outBuf != null && info.size > 0) {
                        outBuf.position(info.offset);
                        outBuf.limit(info.offset + info.size);
                        float[] block = toStereoFloat(outBuf, pcmEncoding, sourceChannels);
                        if (block.length > 0) {
                            if (resampler == null) {
                                writer.writeFloats(block, block.length);
                            } else {
                                int framesIn = block.length / 2;
                                float[] resampled = new float[StreamResampler.maxOutputFrames(
                                        framesIn, sourceRate, TARGET_RATE) * 2];
                                int written = resampler.process(block, framesIn, resampled);
                                if (written > 0) writer.writeFloats(resampled, written * 2);
                            }
                        }
                    }
                    codec.releaseOutputBuffer(outIndex, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true;
                    if (progress != null && durationUs > 0) {
                        progress.onProgress(Math.min(1f, info.presentationTimeUs / (float) durationUs));
                    }
                }
            }
            return writer.frames();
        } finally {
            if (writer != null) writer.close();
            if (codec != null) {
                try {
                    codec.stop();
                } catch (IllegalStateException ignored) {
                }
                codec.release();
            }
            extractor.release();
        }
    }

    /** 16-bit or float PCM in, interleaved stereo floats out (mono is duplicated, >2ch takes L/R). */
    private static float[] toStereoFloat(ByteBuffer buffer, int encoding, int channels) {
        buffer.order(ByteOrder.nativeOrder());
        int bytesPerSample = encoding == AudioFormat.ENCODING_PCM_FLOAT ? 4 : 2;
        int frames = buffer.remaining() / (bytesPerSample * Math.max(1, channels));
        float[] out = new float[frames * 2];
        for (int i = 0; i < frames; i++) {
            float left;
            float right;
            if (encoding == AudioFormat.ENCODING_PCM_FLOAT) {
                left = buffer.getFloat();
                right = channels >= 2 ? buffer.getFloat() : left;
                // skip any additional channels
                for (int c = 2; c < channels; c++) buffer.getFloat();
            } else {
                left = buffer.getShort() / 32768f;
                right = channels >= 2 ? buffer.getShort() / 32768f : left;
                for (int c = 2; c < channels; c++) buffer.getShort();
            }
            out[i * 2] = left;
            out[i * 2 + 1] = right;
        }
        return out;
    }
}