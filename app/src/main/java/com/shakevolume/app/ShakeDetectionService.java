package com.shakevolume.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;

public class ShakeDetectionService extends Service
        implements SensorEventListener {

    private static final String CHANNEL_ID = "shake_volume_channel";
    private static final int NOTIFICATION_ID = 101;

    private SensorManager sensorManager;
    private Sensor accelerometer;
    private AudioManager audioManager;
    private SharedPreferences prefs;
    private Vibrator vibrator;
    private Handler handler;

    private float gravityX, gravityY, gravityZ;
    private boolean initialized = false;

    private long lastShakeTime = 0;
    private long lastTapTime = 0;
    private long firstTapTime = 0;

    private int shakeCount = 0;
    private int tapCount = 0;
    private int lastShakeSign = 0;

    private Runnable tapRunnable;

    @Override
    public void onCreate() {
        super.onCreate();

        prefs = getSharedPreferences("ShakeVolume", MODE_PRIVATE);
        handler = new Handler(Looper.getMainLooper());

        audioManager = (AudioManager)
                getSystemService(Context.AUDIO_SERVICE);

        sensorManager = (SensorManager)
                getSystemService(Context.SENSOR_SERVICE);

        accelerometer = sensorManager.getDefaultSensor(
                Sensor.TYPE_ACCELEROMETER);

        if (Build.VERSION.SDK_INT >= 31) {
            VibratorManager manager =
                    (VibratorManager) getSystemService(VIBRATOR_MANAGER_SERVICE);
            vibrator = manager.getDefaultVibrator();
        } else {
            vibrator = (Vibrator)
                    getSystemService(Context.VIBRATOR_SERVICE);
        }

        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {

        Notification notification = createNotification();

        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(
                    NOTIFICATION_ID,
                    notification,
                    android.content.pm.ServiceInfo
                            .FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            );
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }

        if (accelerometer != null) {
            sensorManager.unregisterListener(this);
            sensorManager.registerListener(
                    this,
                    accelerometer,
                    SensorManager.SENSOR_DELAY_GAME
            );
        }

        return START_STICKY;
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "Shake Volume",
                    NotificationManager.IMPORTANCE_LOW
            );

            channel.setDescription(
                    "Layanan pendeteksi gerakan untuk kontrol volume"
            );

            NotificationManager manager =
                    getSystemService(NotificationManager.class);

            manager.createNotificationChannel(channel);
        }
    }

    private Notification createNotification() {
        Notification.Builder builder;

        if (Build.VERSION.SDK_INT >= 26) {
            builder = new Notification.Builder(this, CHANNEL_ID);
        } else {
            builder = new Notification.Builder(this);
        }

        return builder
                .setContentTitle("Shake Volume aktif")
                .setContentText("Menunggu gerakan HP...")
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setOngoing(true)
                .build();
    }

    @Override
    public void onSensorChanged(SensorEvent event) {

        if (event.sensor.getType() != Sensor.TYPE_ACCELEROMETER) {
            return;
        }

        float x = event.values[0];
        float y = event.values[1];
        float z = event.values[2];

        if (!initialized) {
            gravityX = x;
            gravityY = y;
            gravityZ = z;
            initialized = true;
            return;
        }

        float alpha = 0.85f;

        gravityX = alpha * gravityX + (1 - alpha) * x;
        gravityY = alpha * gravityY + (1 - alpha) * y;
        gravityZ = alpha * gravityZ + (1 - alpha) * z;

        float lx = x - gravityX;
        float ly = y - gravityY;
        float lz = z - gravityZ;

        float magnitude = (float) Math.sqrt(
                lx * lx + ly * ly + lz * lz
        );

        detectShake(lx, ly, lz, magnitude);
        detectTap(magnitude);
    }

    private void detectShake(
            float x, float y, float z, float magnitude) {

        int sensitivity = prefs.getInt("shake", 50);

        float threshold = 12f - (sensitivity * 0.09f);

        if (magnitude < threshold) {
            return;
        }

        float dominant = Math.abs(x) > Math.abs(y)
                ? x : y;

        if (Math.abs(z) > Math.abs(dominant)) {
            dominant = z;
        }

        int sign = dominant >= 0 ? 1 : -1;
        long now = System.currentTimeMillis();

        if (now - lastShakeTime > 900) {
            shakeCount = 0;
            lastShakeSign = 0;
        }

        if (lastShakeSign != 0 && sign != lastShakeSign) {
            shakeCount++;
        }

        lastShakeSign = sign;
        lastShakeTime = now;

        if (shakeCount >= 2 &&
                now - lastShakeTime + 0 >= 0) {

            triggerShake();
            shakeCount = 0;
            lastShakeSign = 0;
        }
    }

    private void triggerShake() {
        long now = System.currentTimeMillis();

        if (now - lastShakeTime < 650) {
            // Waktu sensor terakhir diperbarui;
            // cooldown tambahan diperiksa di bawah.
        }

        cancelTapSequence();

        lowerVolume();
        vibrateIfEnabled();

        lastShakeTime = now + 650;
    }

    private void detectTap(float magnitude) {

        int sensitivity = prefs.getInt("tap", 50);

        float threshold = 8.5f - (sensitivity * 0.045f);

        long now = System.currentTimeMillis();

        if (magnitude < threshold) {
            return;
        }

        if (now - lastTapTime < 160) {
            return;
        }

        if (tapCount == 0) {
            firstTapTime = now;
        }

        if (now - firstTapTime > 700) {
            cancelTapSequence();
            firstTapTime = now;
        }

        tapCount++;
        lastTapTime = now;

        if (tapRunnable != null) {
            handler.removeCallbacks(tapRunnable);
        }

        tapRunnable = () -> {
            if (tapCount == 2) {
                raiseVolume();
                vibrateIfEnabled();
            } else if (tapCount >= 3) {
                showVolumePanel();
                vibrateIfEnabled();
            }

            tapCount = 0;
            firstTapTime = 0;
        };

        handler.postDelayed(tapRunnable, 500);
    }

    private void cancelTapSequence() {
        if (tapRunnable != null) {
            handler.removeCallbacks(tapRunnable);
        }

        tapCount = 0;
        firstTapTime = 0;
    }

    private void lowerVolume() {
        audioManager.adjustStreamVolume(
                AudioManager.STREAM_MUSIC,
                AudioManager.ADJUST_LOWER,
                AudioManager.FLAG_SHOW_UI
        );
    }

    private void raiseVolume() {
        audioManager.adjustStreamVolume(
                AudioManager.STREAM_MUSIC,
                AudioManager.ADJUST_RAISE,
                AudioManager.FLAG_SHOW_UI
        );
    }

    private void showVolumePanel() {
        audioManager.adjustStreamVolume(
                AudioManager.STREAM_MUSIC,
                AudioManager.ADJUST_SAME,
                AudioManager.FLAG_SHOW_UI
        );
    }

    private void vibrateIfEnabled() {
        if (!prefs.getBoolean("vibration", true)) {
            return;
        }

        if (vibrator == null || !vibrator.hasVibrator()) {
            return;
        }

        if (Build.VERSION.SDK_INT >= 26) {
            vibrator.vibrate(
                    VibrationEffect.createOneShot(
                            45,
                            VibrationEffect.DEFAULT_AMPLITUDE
                    )
            );
        } else {
            vibrator.vibrate(45);
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
    }

    @Override
    public void onDestroy() {
        if (sensorManager != null) {
            sensorManager.unregisterListener(this);
        }

        if (handler != null && tapRunnable != null) {
            handler.removeCallbacks(tapRunnable);
        }

        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
        }
