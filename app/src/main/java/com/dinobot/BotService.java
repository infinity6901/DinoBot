package com.dinobot;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.view.Display;

/** Captures the screen (half resolution), runs DinoVision on every frame, and asks TapService to tap. */
public class BotService extends Service {
    static volatile boolean running;
    private static final int SCALE = 2;

    private MediaProjection proj;
    private VirtualDisplay vd;
    private ImageReader reader;
    private HandlerThread ht;
    private Handler hh;
    private final DinoVision vision = new DinoVision();
    private int realW, realH, capW, capH, dpi;
    private SharedPreferences prefs;

    @Override
    public IBinder onBind(Intent i) {
        return null;
    }

    @Override
    @SuppressWarnings("deprecation")
    public int onStartCommand(Intent i, int flags, int startId) {
        if (i == null || running) return START_NOT_STICKY;
        NotificationChannel ch = new NotificationChannel("bot", "Dino bot", NotificationManager.IMPORTANCE_LOW);
        getSystemService(NotificationManager.class).createNotificationChannel(ch);
        Notification n = new Notification.Builder(this, "bot")
                .setContentTitle("Dino bot is running")
                .setContentText("Open Chrome's dino game. Stop it from the Dino Bot app.")
                .setSmallIcon(android.R.drawable.ic_media_play)
                .build();
        startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);

        int code = i.getIntExtra("code", 0);
        Intent data = i.getParcelableExtra("data");
        prefs = getSharedPreferences("dino", MODE_PRIVATE);
        ht = new HandlerThread("dinobot");
        ht.start();
        hh = new Handler(ht.getLooper());
        MediaProjectionManager m = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        proj = m.getMediaProjection(code, data);
        proj.registerCallback(new MediaProjection.Callback() {
            @Override
            public void onStop() {
                stopSelf();
            }
        }, hh);
        dpi = getResources().getDisplayMetrics().densityDpi;
        hh.post(() -> {
            setupCapture();
            hh.post(tick);
        });
        running = true;
        return START_NOT_STICKY;
    }

    @SuppressWarnings("deprecation")
    private boolean sizeChanged() {
        Point p = new Point();
        getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY).getRealSize(p);
        return p.x != realW || p.y != realH;
    }

    @SuppressWarnings("deprecation")
    private void setupCapture() {
        Point p = new Point();
        getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY).getRealSize(p);
        realW = p.x;
        realH = p.y;
        capW = realW / SCALE;
        capH = realH / SCALE;
        ImageReader old = reader;
        reader = ImageReader.newInstance(capW, capH, PixelFormat.RGBA_8888, 2);
        reader.setOnImageAvailableListener(this::onImage, hh);
        if (vd == null) {
            vd = proj.createVirtualDisplay("dinobot", capW, capH, dpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, hh);
        } else {
            vd.resize(capW, capH, dpi);
            vd.setSurface(reader.getSurface());
        }
        if (old != null) old.close();
        vision.reset();
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            if (sizeChanged()) setupCapture(); // phone was rotated
            vision.leadSec = prefs.getInt("lead", 300) / 1000.0;
            act(vision.tick(System.nanoTime()));
            hh.postDelayed(this, 100);
        }
    };

    private void onImage(ImageReader r) {
        Image img = null;
        try {
            img = r.acquireLatestImage();
            if (img == null) return;
            Image.Plane pl = img.getPlanes()[0];
            act(vision.process(pl.getBuffer(), img.getWidth(), img.getHeight(),
                    pl.getRowStride(), pl.getPixelStride(), System.nanoTime()));
        } catch (Exception ignored) {
        } finally {
            if (img != null) img.close();
        }
    }

    private void act(int a) {
        if (a == DinoVision.NONE) return;
        TapService s = TapService.instance;
        if (s != null) s.tap(vision.tapX * SCALE, vision.tapY * SCALE);
    }

    @Override
    public void onDestroy() {
        running = false;
        if (vd != null) vd.release();
        if (reader != null) reader.close();
        if (proj != null) proj.stop();
        if (ht != null) ht.quitSafely();
        super.onDestroy();
    }
}
