package com.byron.stemlab;

import android.content.Context;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Downloads and verifies the HT-Demucs ONNX model once.
 *
 * <p>The file is 166 MB; it is deliberately not bundled in the APK. Downloads resume from a
 * {@code .part} file so a dropped connection does not restart from zero, and the finished file is
 * only published after its size matches exactly what Hugging Face serves.</p>
 */
public final class ModelStore {
    public static final String FILE_NAME = "htdemucs_fp16weights.onnx";
    public static final long EXPECTED_SIZE = 165612636L;
    private static final String URL =
            "https://huggingface.co/StemSplitio/htdemucs-onnx/resolve/main/htdemucs_fp16weights.onnx";

    public interface Progress {
        void onProgress(long downloaded, long total);
    }

    private ModelStore() {
    }

    public static File modelFile(Context context) {
        return new File(context.getFilesDir(), FILE_NAME);
    }

    public static boolean isReady(Context context) {
        File f = modelFile(context);
        return f.isFile() && f.length() == EXPECTED_SIZE;
    }

    public static void download(Context context, Progress progress) throws IOException {
        File target = modelFile(context);
        if (isReady(context)) return;
        File part = new File(target.getPath() + ".part");

        long existing = part.isFile() ? part.length() : 0;
        if (existing > EXPECTED_SIZE) {
            //noinspection ResultOfMethodCallIgnored
            part.delete();
            existing = 0;
        }

        HttpURLConnection conn = (HttpURLConnection) new URL(URL).openConnection();
        conn.setConnectTimeout(20000);
        conn.setReadTimeout(30000);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", "StemLab/0.1 (Android)");
        if (existing > 0) conn.setRequestProperty("Range", "bytes=" + existing + "-");
        int code = conn.getResponseCode();
        if (code != HttpURLConnection.HTTP_OK && code != 206) {
            throw new IOException("HTTP " + code + " while fetching the model");
        }
        if (code == HttpURLConnection.HTTP_OK) existing = 0;   // server ignored the Range header

        long total = EXPECTED_SIZE;
        long done = existing;
        try (InputStream in = conn.getInputStream();
             FileOutputStream out = new FileOutputStream(part, existing > 0)) {
            byte[] buf = new byte[256 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                done += n;
                if (progress != null) progress.onProgress(done, total);
            }
        } finally {
            conn.disconnect();
        }

        if (part.length() != EXPECTED_SIZE) {
            throw new IOException("model size mismatch: got " + part.length() + ", expected " + EXPECTED_SIZE);
        }
        if (!part.renameTo(target)) {
            throw new IOException("could not move the downloaded model into place");
        }
    }

    /** Cheap sanity check for a file the caller found on disk. */
    static long lengthOrZero(File f) {
        if (!f.isFile()) return 0;
        try (FileInputStream ignored = new FileInputStream(f)) {
            return f.length();
        } catch (IOException e) {
            return 0;
        }
    }
}