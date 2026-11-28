package com.shakevolume.app;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.graphics.Typeface;

public class MainActivity extends Activity {

    private SharedPreferences prefs;
    private LinearLayout root;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        prefs = getSharedPreferences("ShakeVolume", MODE_PRIVATE);

        ScrollView scroll = new ScrollView(this);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(36, 36, 36, 36);
        scroll.addView(root);

        TextView title = new TextView(this);
        title.setText("Shake Volume");
        title.setTextSize(28);
        title.setTypeface(null, Typeface.BOLD);
        root.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("Kontrol volume dengan gerakan HP");
        subtitle.setTextSize(14);
        root.addView(subtitle);

        addSpace();

        addSetting("Sensitivitas Goyangan", "shake", 50);
        addSetting("Sensitivitas Ketukan", "tap", 50);

        Switch vibration = new Switch(this);
        vibration.setText("Getaran saat gerakan terdeteksi");
        vibration.setTextSize(16);
        vibration.setChecked(prefs.getBoolean("vibration", true));
        vibration.setOnCheckedChangeListener((button, checked) ->
                prefs.edit().putBoolean("vibration", checked).apply());
        root.addView(vibration);

        addSpace();

        Button start = new Button(this);
        start.setText("AKTIFKAN SHAKE VOLUME");
        start.setOnClickListener(v -> startServiceNow());
        root.addView(start);

        Button stop = new Button(this);
        stop.setText("MATIKAN SHAKE VOLUME");
        stop.setOnClickListener(v -> {
            stopService(new Intent(this, ShakeDetectionService.class));
        });
        root.addView(stop);

        TextView info = new TextView(this);
        info.setText(
                "\nCara penggunaan:\n" +
                "• Goyangkan HP untuk menurunkan volume.\n" +
                "• Ketuk belakang 2 kali untuk menaikkan volume.\n" +
                "• Ketuk belakang 3 kali untuk menampilkan panel volume.\n\n" +
                "Layanan akan berjalan melalui notifikasi permanen."
        );
        info.setTextSize(14);
        root.addView(info);

        setContentView(scroll);
    }

    private void addSetting(String label, String key, int defaultValue) {
        TextView heading = new TextView(this);
        heading.setText(label);
        heading.setTextSize(17);
        heading.setTypeface(null, Typeface.BOLD);
        root.addView(heading);

        TextView value = new TextView(this);
        value.setText(prefs.getInt(key, defaultValue) + "%");
        value.setTextSize(14);
        root.addView(value);

        SeekBar seek = new SeekBar(this);
        seek.setMax(100);
        seek.setProgress(prefs.getInt(key, defaultValue));

        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean user) {
                int actual = Math.max(1, progress);
                value.setText(actual + "%");
                prefs.edit().putInt(key, actual).apply();
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {}

            @Override
            public void onStopTrackingTouch(SeekBar bar) {}
        });

        root.addView(seek);
        addSpace();
    }

    private void addSpace() {
        TextView space = new TextView(this);
        space.setHeight(28);
        root.addView(space);
    }

    private void startServiceNow() {
        if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(
                    new String[]{Manifest.permission.POST_NOTIFICATIONS}, 100);
            return;
        }

        startShakeService();
    }

    private void startShakeService() {
        Intent intent = new Intent(this, ShakeDetectionService.class);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent);
        } else {
            startService(intent);
        }
    }

    @Override
    public void onRequestPermissionsResult(
            int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);

        if (requestCode == 100 && grantResults.length > 0 &&
                grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            startShakeService();
        }
    }
}
