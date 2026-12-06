package com.byron.stemlab;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import java.io.File;
import java.util.Locale;

/** Mixer: every stem is a switch plus a fader, all summed into one player. */
public class MixerActivity extends AppCompatActivity {
    public static final String EXTRA_DIR = "dir";
    public static final String EXTRA_TITLE = "title";

    private static final String[] LABELS = {"人声", "鼓", "贝斯", "其他"};

    private StemPlayer player;
    private SeekBar seek;
    private TextView timeLabel;
    private Button btnPlay;
    private boolean dragging;

    private final Handler ui = new Handler(Looper.getMainLooper());

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (player == null) return;
            long total = Math.max(1, player.durationFrames());
            if (!dragging) {
                seek.setProgress((int) (1000 * player.positionFrames() / total));
                timeLabel.setText(String.format(Locale.US, "%s / %s",
                        format(player.positionFrames()), format(player.durationFrames())));
            }
            btnPlay.setText(player.isPlaying() ? R.string.pause : R.string.play);
            ui.postDelayed(this, 200);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_mixer);

        String dir = getIntent().getStringExtra(EXTRA_DIR);
        String title = getIntent().getStringExtra(EXTRA_TITLE);
        TextView titleView = findViewById(R.id.trackTitle);
        titleView.setText(title == null ? "分轨结果" : title);

        seek = findViewById(R.id.seek);
        timeLabel = findViewById(R.id.timeLabel);
        btnPlay = findViewById(R.id.btnPlay);
        LinearLayout container = findViewById(R.id.stemContainer);

        if (dir == null || !new File(dir).isDirectory()) {
            Toast.makeText(this, "找不到分轨结果", Toast.LENGTH_LONG).show();
            finish();
            return;
        }

        try {
            player = new StemPlayer(new File(dir), OnnxSeparator.STEMS);
        } catch (Exception e) {
            Toast.makeText(this, "无法打开分轨文件：" + e.getMessage(), Toast.LENGTH_LONG).show();
            finish();
            return;
        }

        LayoutInflater inflater = LayoutInflater.from(this);
        for (int i = 0; i < OnnxSeparator.STEMS.length; i++) {
            View row = inflater.inflate(R.layout.item_stem, container, false);
            final int index = i;
            ((TextView) row.findViewById(R.id.stemName)).setText(LABELS[i]);

            Switch toggle = row.findViewById(R.id.stemSwitch);
            SeekBar gain = row.findViewById(R.id.stemGain);
            TextView pct = row.findViewById(R.id.stemPct);
            toggle.setChecked(true);
            toggle.setOnCheckedChangeListener((v, checked) -> {
                player.setEnabled(index, checked);
                gain.setEnabled(checked);
                row.setAlpha(checked ? 1f : 0.45f);
            });
            gain.setOnSeekBarChangeListener(new SimpleSeekListener() {
                @Override
                public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                    player.setGain(index, progress / 100f);
                    pct.setText(String.format(Locale.US, "%d%%", progress));
                }
            });
            container.addView(row);
        }

        seek.setOnSeekBarChangeListener(new SimpleSeekListener() {
            @Override
            public void onStartTrackingTouch(SeekBar bar) {
                dragging = true;
            }

            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (fromUser && player != null) {
                    player.seekTo((long) (player.durationFrames() * progress / 1000.0));
                }
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
                dragging = false;
            }
        });

        btnPlay.setOnClickListener(v -> {
            if (player.isPlaying()) {
                player.pause();
            } else {
                player.play();
            }
            btnPlay.setText(player.isPlaying() ? R.string.pause : R.string.play);
        });

        timeLabel.setText("00:00 / " + format(player.durationFrames()));
        ui.post(tick);
    }

    private static String format(long frames) {
        long seconds = frames / OnnxSeparator.SAMPLE_RATE;
        return String.format(Locale.US, "%02d:%02d", seconds / 60, seconds % 60);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        ui.removeCallbacks(tick);
        if (player != null) player.release();
    }

    /** Convenience adapter so each call site only overrides what it needs. */
    private abstract static class SimpleSeekListener implements SeekBar.OnSeekBarChangeListener {
        @Override
        public void onStartTrackingTouch(SeekBar seekBar) {
        }

        @Override
        public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
        }

        @Override
        public void onStopTrackingTouch(SeekBar seekBar) {
        }
    }
}