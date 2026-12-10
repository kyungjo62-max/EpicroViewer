package kr.ckj.epicro;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

/**
 * 원격이 켜져 있을 때만: 백그라운드에서도 연결 유지 (상단 알림 표시).
 * CPU/와이파이 잠금으로 절전 모드에 의한 끊김 방지.
 */
public class KeepAliveService extends Service {

    // v7: 채널 설정(잠금화면 숨김)은 생성 후 못 바꿔서 새 ID 사용
    static final String CH_KEEP = "keepalive_v2";
    static final String CH_ALERT = "remote_alert_v2";
    private static final int NOTI_ID = 1;

    private PowerManager.WakeLock wake;
    private WifiManager.WifiLock wifi;

    static void start(Context c) {
        Intent i = new Intent(c, KeepAliveService.class);
        try {
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
        } catch (Exception ignored) { }
    }

    static void stop(Context c) {
        c.stopService(new Intent(c, KeepAliveService.class));
    }

    static void createChannels(Context c) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        NotificationChannel keep = new NotificationChannel(CH_KEEP, "백그라운드 연결 유지", NotificationManager.IMPORTANCE_LOW);
        NotificationChannel alert = new NotificationChannel(CH_ALERT, "원격 켜짐 알림", NotificationManager.IMPORTANCE_HIGH);
        // 잠금화면에는 표시 안 함 (상단 팝업/알림창에만)
        keep.setLockscreenVisibility(Notification.VISIBILITY_SECRET);
        alert.setLockscreenVisibility(Notification.VISIBILITY_SECRET);
        nm.createNotificationChannel(keep);
        nm.createNotificationChannel(alert);
        nm.deleteNotificationChannel("keepalive");
        nm.deleteNotificationChannel("remote_alert");
    }

    static PendingIntent openApp(Context c) {
        Intent i = new Intent(c, MainActivity.class)
                .setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        return PendingIntent.getActivity(c, 1, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        createChannels(this);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CH_KEEP) : new Notification.Builder(this);
        // Android 12+: 기본은 알림을 최대 10초 늦게 띄움 → 즉시 표시
        if (Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        Notification n = b.setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentTitle("epicro 원격 켜짐")
                .setContentText("백그라운드에서 연결 유지 중")
                .setContentIntent(openApp(this))
                .setOngoing(true)
                .setVisibility(Notification.VISIBILITY_SECRET)
                .build();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTI_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTI_ID, n);
        }

        if (wake == null) {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "epicro:keepalive");
            wake.setReferenceCounted(false);
            wake.acquire(12 * 60 * 60 * 1000L); // 최대 12시간
        }
        if (wifi == null) {
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
            if (wm != null) {
                wifi = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "epicro:wifi");
                wifi.setReferenceCounted(false);
                wifi.acquire();
            }
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        if (wake != null && wake.isHeld()) wake.release();
        if (wifi != null && wifi.isHeld()) wifi.release();
        wake = null;
        wifi = null;
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
