package com.shakevolume.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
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

    private long lastShakeAction = 0;
    private long lastTap = 0;
    private long firstTap = 0;

    private int shakeDirection = 0;
    private int shakeTransitions = 0;
    private int tapCount = 0;

    private boolean tapArmed = true;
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
                    (VibratorManager) getSystemService(
                            Context.VIBRATOR_MANAGER_SERVICE);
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
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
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
                    "Layanan kontrol volume menggunakan sensor gerak"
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
                .setContentText("Pendeteksi gerakan sedang berjalan")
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

        detectTap(magnitude);

        if (magnitude < 2.5f) {
            tapArmed = true;
        }

        detectShake(lx, ly, lz, magnitude);
    }

    private void detectShake(
            float x, float y, float z, float magnitude) {

        int sensitivity = prefs.getInt("shake", 50);

        float threshold = 13f - (sensitivity * 0.07f);

        if (magnitude < threshold) {
            return;
        }

        float dominant = x;
        if (Math.abs(y) > Math.abs(dominant)) dominant = y;
        if (Math.abs(z) > Math.abs(dominant)) dominant = z;

        int direction = dominant >= 0 ? 1 : -1;
        long now = System.currentTimeMillis();

        if (shakeDirection == 0) {
            shakeDirection = direction;
            shakeTransitions = 0;
            return;
        }

        if (direction != shakeDirection) {
            shakeTransitions++;
            shakeDirection = direction;
        }

        if (shakeTransitions >= 2 && now - lastShakeAction > 800) {
            lastShakeAction = now;
            shakeTransitions = 0;
            cancelTapSequence();
            lowerVolume();
            vibrateIfEnabled();
        }
    }

    private void detectTap(float magnitude) {

        int sensitivity = prefs.getInt("tap", 50);

        float threshold = 18f - (sensitivity * 0.08f);

        if (magnitude < threshold || !tapArmed) {
            return;
        }

        tapArmed = false;

        long now = System.currentTimeMillis();

        if (now - lastTap < 130) {
            return;
        }

        if (tapCount == 0 || now - firstTap > 700) {
            cancelTapSequence();
            firstTap = now;
            tapCount = 0;
        }

        tapCount++;
        lastTap = now;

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
            firstTap = 0;
        };

        handler.postDelayed(tapRunnable, 650);
    }

    private void cancelTapSequence() {
        if (tapRunnable != null) {
            handler.removeCallbacks(tapRunnable);
        }

        tapCount = 0;
        firstTap = 0;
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
        if (!prefs.getBoolean("vibration", true)) return;

        if (vibrator == null || !vibrator.hasVibrator()) return;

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

        cancelTapSequence();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
        }
