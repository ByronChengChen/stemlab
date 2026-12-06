package com.byron.stemlab;

import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.view.View;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;

import java.io.File;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Pick a track, make sure the model is here, separate, then hand the stems to the mixer. */
public class MainActivity extends AppCompatActivity {
    private TextView modelStatus;
    private TextView fileInfo;
    private TextView sepStatus;
    private ProgressBar modelProgress;
    private ProgressBar sepProgress;
    private Button btnModel;
    private Button btnStart;

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());

    private Uri pickedUri;
    private String pickedName;
    private boolean busy;

    private final ActivityResultLauncher<String[]> picker =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri != null) onPicked(uri);
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        modelStatus = findViewById(R.id.modelStatus);
        fileInfo = findViewById(R.id.fileInfo);
        sepStatus = findViewById(R.id.sepStatus);
        modelProgress = findViewById(R.id.modelProgress);
        sepProgress = findViewById(R.id.sepProgress);
        btnModel = findViewById(R.id.btnModel);
        btnStart = findViewById(R.id.btnStart);
        Button btnPick = findViewById(R.id.btnPick);

        btnModel.setOnClickListener(v -> downloadModel());
        btnPick.setOnClickListener(v -> picker.launch(new String[]{"audio/*"}));
        btnStart.setOnClickListener(v -> startSeparation());

        refreshUi();
    }

    private void onPicked(Uri uri) {
        try {
            getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException ignored) {
            // Some providers do not grant persistable access; we only need it for this run.
        }
        pickedUri = uri;
        pickedName = displayName(uri);
        fileInfo.setText(pickedName);
        refreshUi();
    }

    private String displayName(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) return c.getString(idx);
            }
        } catch (RuntimeException ignored) {
        }
        String last = uri.getLastPathSegment();
        return last == null ? "audio" : last;
    }

    private void refreshUi() {
        boolean modelReady = ModelStore.isReady(this);
        modelStatus.setText(modelReady ? getString(R.string.model_ready) : getString(R.string.model_missing));
        btnModel.setVisibility(modelReady ? View.GONE : View.VISIBLE);
        btnModel.setEnabled(!busy);
        btnStart.setEnabled(!busy && modelReady && pickedUri != null);
        if (pickedUri == null) fileInfo.setText(R.string.no_file);
    }

    private void downloadModel() {
        if (busy) return;
        busy = true;
        btnModel.setEnabled(false);
        modelProgress.setVisibility(View.VISIBLE);
        modelProgress.setProgress(0);
        modelStatus.setText("正在下载模型…");
        io.execute(() -> {
            try {
                ModelStore.download(this, (source, done, total) -> ui.post(() -> {
                    int pct = (int) Math.min(100, done * 100 / Math.max(1, total));
                    modelProgress.setProgress(pct);
                    modelStatus.setText(String.format(Locale.US, "正在下载模型… %d%%（%d / %d MB · %s）",
                            pct, done / (1024 * 1024), total / (1024 * 1024), source));
                }));
                ui.post(() -> {
                    busy = false;
                    modelProgress.setVisibility(View.GONE);
                    refreshUi();
                    Toast.makeText(this, "模型已就绪", Toast.LENGTH_SHORT).show();
                });
            } catch (Exception e) {
                ui.post(() -> {
                    busy = false;
                    modelProgress.setVisibility(View.GONE);
                    modelStatus.setText("模型下载失败：" + e.getMessage());
                    refreshUi();
                });
            }
        });
    }

    private void startSeparation() {
        if (busy || pickedUri == null) return;
        busy = true;
        refreshUi();
        sepProgress.setVisibility(View.VISIBLE);
        sepProgress.setProgress(0);
        sepStatus.setText("正在解码音频…");

        final Uri uri = pickedUri;
        final String name = pickedName;
        final File mix = new File(getCacheDir(), "mix.wav");
        final File stemDir = new File(getFilesDir(), "stems");

        io.execute(() -> {
            try {
                long frames = PcmDecoder.decode(this, uri, mix, fraction -> ui.post(() ->
                        sepStatus.setText(String.format(Locale.US, "解码中… %d%%", (int) (fraction * 100)))));
                sepStatus.post(() -> sepStatus.setText(String.format(Locale.US,
                        "解码完成：%.1f 秒，正在加载模型…", frames / (float) OnnxSeparator.SAMPLE_RATE)));

                deleteRecursive(stemDir);
                if (!stemDir.isDirectory() && !stemDir.mkdirs()) throw new java.io.IOException("无法创建输出目录");

                int threads = Math.max(2, Math.min(6, Runtime.getRuntime().availableProcessors() - 1));
                try (OnnxSeparator separator = new OnnxSeparator(ModelStore.modelFile(this), threads)) {
                    separator.separate(mix, stemDir, new OnnxSeparator.Listener() {
                        @Override
                        public void onChunk(int index, int total, long elapsedMs) {
                            ui.post(() -> {
                                sepProgress.setProgress(1000 * index / Math.max(1, total));
                                sepStatus.setText(String.format(Locale.US,
                                        "分离中 %d/%d · 已用 %d:%02d · 共 7.8 秒一段",
                                        index, total, elapsedMs / 60000, (elapsedMs / 1000) % 60));
                            });
                        }

                        @Override
                        public boolean isCancelled() {
                            return isFinishing();
                        }
                    });
                }

                //noinspection ResultOfMethodCallIgnored
                mix.delete();
                ui.post(() -> {
                    busy = false;
                    sepProgress.setVisibility(View.GONE);
                    sepStatus.setText("完成");
                    refreshUi();
                    Intent intent = new Intent(this, MixerActivity.class);
                    intent.putExtra(MixerActivity.EXTRA_DIR, stemDir.getAbsolutePath());
                    intent.putExtra(MixerActivity.EXTRA_TITLE, name);
                    startActivity(intent);
                });
            } catch (Throwable t) {
                ui.post(() -> {
                    busy = false;
                    sepProgress.setVisibility(View.GONE);
                    sepStatus.setText("分轨失败：" + t);
                    refreshUi();
                });
            }
        });
    }

    private static void deleteRecursive(File f) {
        File[] children = f.listFiles();
        if (children != null) for (File c : children) deleteRecursive(c);
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        io.shutdown();
    }
}