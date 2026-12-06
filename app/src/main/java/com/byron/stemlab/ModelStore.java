package com.byron.stemlab;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

/**
 * Downloads and verifies the HT-Demucs ONNX model once.
 *
 * <p>166 MB is too big to ship in the APK, and Hugging Face's CDN is not reachable from every
 * network, so the download walks a list of mirrors: this project's own static host first, then the
 * public mirrors. A mirror that fails or times out is skipped, and the {@code .part} file is kept so
 * a retry continues where the previous attempt stopped.</p>
 */
public final class ModelStore {
    public static final String FILE_NAME = "htdemucs_fp16weights.onnx";
    public static final long EXPECTED_SIZE = 165612636L;

    private static final String[] MIRRORS = {
            // Self-hosted copy: reachable from mainland China, supports Range, cached at the edge.
            "https://model.hanabichengchen.space/htdemucs_fp16weights.onnx",
            "https://hf-mirror.com/StemSplitio/htdemucs-onnx/resolve/main/htdemucs_fp16weights.onnx",
            "https://huggingface.co/StemSplitio/htdemucs-onnx/resolve/main/htdemucs_fp16weights.onnx",
    };

    public interface Progress {
        void onProgress(String source, long downloaded, long total);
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

        List<String> failures = new ArrayList<>();
        for (String url : MIRRORS) {
            try {
                fetch(url, part, progress);
                if (part.length() != EXPECTED_SIZE) {
                    throw new IOException("大小不符 " + part.length() + "/" + EXPECTED_SIZE);
                }
                if (!part.renameTo(target)) throw new IOException("无法保存模型");
                return;
            } catch (IOException e) {
                failures.add(hostOf(url) + " → " + e.getMessage());
            }
        }
        throw new IOException("所有下载源都失败：" + String.join("；", failures));
    }

    private static void fetch(String url, File part, Progress progress) throws IOException {
        long existing = part.isFile() ? part.length() : 0;
        if (existing > EXPECTED_SIZE) {
            //noinspection ResultOfMethodCallIgnored
            part.delete();
            existing = 0;
        }
        if (existing == EXPECTED_SIZE) return;   // bytes are complete; only the rename failed

        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", "StemLab/0.2 (Android)");
        if (existing > 0) conn.setRequestProperty("Range", "bytes=" + existing + "-");
        int code = conn.getResponseCode();
        if (code != HttpURLConnection.HTTP_OK && code != 206) {
            throw new IOException("HTTP " + code);
        }
        if (code == HttpURLConnection.HTTP_OK) existing = 0;   // Range ignored: start over

        long done = existing;
        try (InputStream in = conn.getInputStream();
             FileOutputStream out = new FileOutputStream(part, existing > 0)) {
            byte[] buf = new byte[256 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                done += n;
                if (progress != null) progress.onProgress(hostOf(url), done, EXPECTED_SIZE);
            }
        } finally {
            conn.disconnect();
        }
    }

    private static String hostOf(String url) {
        try {
            return new URL(url).getHost();
        } catch (Exception e) {
            return url;
        }
    }
}