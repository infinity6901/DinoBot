package com.dinobot;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {
    private static final int REQ_CAPTURE = 1;
    private TextView status, leadText;
    private SharedPreferences prefs;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("dino", MODE_PRIVATE);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);

        TextView title = text("Dino Bot", 22, true);
        TextView help = text("Plays Chrome's dino game for you by watching the screen and tapping.\n\n"
                + "1. Enable the tap service (find 'Dino Bot tap service' and turn it on).\n"
                + "2. Press Start bot and allow screen capture.\n"
                + "3. Open Chrome's dino game (offline, or chrome://dino) and tap once to start. "
                + "The bot takes over, and restarts after each crash.", 14, false);
        status = text("", 14, true);

        Button enable = button("1. Enable tap service");
        enable.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        Button start = button("2. Start bot");
        start.setOnClickListener(v -> startBot());
        Button stop = button("Stop bot");
        stop.setOnClickListener(v -> {
            stopService(new Intent(this, BotService.class));
            refresh();
        });

        leadText = text("", 14, false);
        SeekBar seek = new SeekBar(this);
        seek.setMax(350); // 150..500 ms
        seek.setProgress(prefs.getInt("lead", 300) - 150);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int p, boolean user) {
                prefs.edit().putInt("lead", p + 150).apply();
                updateLead();
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar s) {
            }
        });
        TextView tuneHelp = text("Jump timing. If the dino jumps too late and hits cacti, raise it. "
                + "If it jumps too early and lands on them, lower it.", 12, false);

        for (View v : new View[]{title, help, status, enable, start, stop, leadText, seek, tuneHelp}) root.addView(v);
        setContentView(root);
        updateLead();
    }

    private TextView text(String s, int sp, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setPadding(0, 12, 0, 12);
        if (bold) t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
        return t;
    }

    private Button button(String s) {
        Button b = new Button(this);
        b.setText(s);
        return b;
    }

    private void updateLead() {
        leadText.setText("Jump lead: " + prefs.getInt("lead", 300) + " ms");
    }

    private void startBot() {
        if (TapService.instance == null) {
            Toast.makeText(this, "Enable the tap service first (step 1)", Toast.LENGTH_LONG).show();
            return;
        }
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 0);
        MediaProjectionManager m = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        startActivityForResult(m.createScreenCaptureIntent(), REQ_CAPTURE);
    }

    @Override
    @SuppressWarnings("deprecation")
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_CAPTURE && res == RESULT_OK && data != null) {
            Intent s = new Intent(this, BotService.class).putExtra("code", res).putExtra("data", data);
            startForegroundService(s);
            Toast.makeText(this, "Bot started. Open Chrome's dino game.", Toast.LENGTH_LONG).show();
        }
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        status.setText("Tap service: " + (TapService.instance != null ? "ON" : "OFF")
                + "   Bot: " + (BotService.running ? "RUNNING" : "stopped"));
    }
}
