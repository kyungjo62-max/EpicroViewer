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
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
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

    static final String ACT_BOSS = "kr.ckj.epicro.BOSS", ACT_BELT = "kr.ckj.epicro.BELT",
            ACT_END = "kr.ckj.epicro.END", ACT_STATE = "kr.ckj.epicro.STATE";
    /** 원격 매크로 상태 (바뀔 때 MainActivity 가 알려 줌): 지금 보는 창 번호, 보스·벨트 동작 중, War3 있음, lite = 보스·벨트가 없는 창(창 3) */
    private int pane = -1;
    private boolean boss, belt, war3 = true, lite, known;

    /** 실행 중인지 (꺼진 뒤 늦게 온 상태 알림으로 다시 살아나지 않게) */
    private static volatile boolean running;

    private PowerManager.WakeLock wake;
    private WifiManager.WifiLock wifi;
    // 깨워 두기는 12시간 제한을 걸고, 원격이 계속되면 6시간마다 다시 연장 (12시간 넘게 원격해도 풀리지 않게)
    private static final long WAKE_MS = 12 * 60 * 60 * 1000L, RENEW_MS = 6 * 60 * 60 * 1000L;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable renewWake = new Runnable() {
        @Override public void run() {
            if (wake != null) wake.acquire(WAKE_MS);
            main.postDelayed(this, RENEW_MS);
        }
    };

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
        NotificationChannel alert = new NotificationChannel(CH_ALERT, "원격 종료 알림", NotificationManager.IMPORTANCE_HIGH);
        // 잠금화면에는 표시 안 함 (상단 팝업/알림창에만)
        keep.setLockscreenVisibility(Notification.VISIBILITY_SECRET);
        alert.setLockscreenVisibility(Notification.VISIBILITY_SECRET);
        nm.createNotificationChannel(keep);
        nm.createNotificationChannel(alert);
    }

    static PendingIntent openApp(Context c) {
        Intent i = new Intent(c, MainActivity.class)
                .setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        return PendingIntent.getActivity(c, 1, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** MainActivity 가 원격 매크로 상태를 알려 줌 (바뀐 경우만 부름) */
    static void updateState(Context c, int pane, boolean boss, boolean belt, boolean war3, boolean lite) {
        if (!running) return;
        Intent i = new Intent(c, KeepAliveService.class).setAction(ACT_STATE)
                .putExtra("pane", pane).putExtra("boss", boss).putExtra("belt", belt).putExtra("war3", war3).putExtra("lite", lite);
        try { c.startService(i); } catch (Exception ignored) { }
    }

    private PendingIntent action(String act, int req) {
        return PendingIntent.getService(this, req, new Intent(this, KeepAliveService.class).setAction(act),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** 알림: 원격 켜짐 + [보스 시작/중지] [벨트 시작/중지] [원격 끝내기] */
    private Notification build() {
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CH_KEEP) : new Notification.Builder(this);
        // Android 12+: 기본은 알림을 최대 10초 늦게 띄움 → 즉시 표시
        if (Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        String text = !known ? "백그라운드에서 연결 유지 중"
                : (pane >= 0 ? "창 " + (pane + 1) + " · " : "") + (!war3 ? "War3 없음" : lite ? "백그라운드에서 연결 유지 중" : boss ? "보스 소환 중" : belt ? "사냥 중 · 벨트 사용" : "매크로 꺼짐"); // 보스 땐 벨트 표시 안 함
        b.setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentTitle("원격 조작 중")
                .setContentText(text)
                .setContentIntent(openApp(this))
                .setOngoing(true)
                .setDeleteIntent(action(ACT_END, 14)) // 안드로이드 14+ 는 이 알림도 밀어서 지울 수 있음 → 지우면 [원격 끝내기]와 같음 (키를 모두 뗀 뒤 끔)
                .setOnlyAlertOnce(true)
                .setVisibility(Notification.VISIBILITY_SECRET);
        if (known && war3 && !lite) {
            b.addAction(new Notification.Action.Builder(null, boss ? "보스 중지" : "보스 시작", action(ACT_BOSS, 11)).build());
            b.addAction(new Notification.Action.Builder(null, belt ? "벨트 중지" : "벨트 시작", action(ACT_BELT, 12)).build());
        }
        b.addAction(new Notification.Action.Builder(null, "원격 끝내기", action(ACT_END, 13)).build());
        return b.build();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        createChannels(this);
        String act = intent != null ? intent.getAction() : null;
        if (ACT_STATE.equals(act)) {
            pane = intent.getIntExtra("pane", -1);
            boss = intent.getBooleanExtra("boss", false);
            belt = intent.getBooleanExtra("belt", false);
            war3 = intent.getBooleanExtra("war3", true);
            lite = intent.getBooleanExtra("lite", false);
            known = true;
        } else if (ACT_BOSS.equals(act) || ACT_BELT.equals(act) || ACT_END.equals(act)) {
            MainActivity.remoteCommand(ACT_BOSS.equals(act) ? "boss" : ACT_BELT.equals(act) ? "belt" : "end");
        }
        if (ACT_STATE.equals(act) && !running) { stopSelf(); return START_NOT_STICKY; } // 이미 끝난 원격
        // 원격 끝내기·알림 지움: 알림을 다시 띄우지 않음 (원격이 꺼지면 앱이 이 서비스를 끔).
        // 앱 화면이 이미 없으면 원격도 없으니 바로 끝냄
        if (ACT_END.equals(act)) { if (!running || !MainActivity.hasScreen()) stopSelf(); return START_NOT_STICKY; }
        Notification n = build();
        if (BuildConfig.SELFTEST) android.util.Log.i("epicro", "SELFTEST NOTI " + n.extras.getCharSequence(Notification.EXTRA_TEXT) + " buttons=" + n.actions.length);
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTI_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTI_ID, n);
            }
        } catch (Exception e) { // 안드로이드가 백그라운드 시작을 막음 → 튕기지 않고 끝냄
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!ACT_STATE.equals(act)) running = true;

        if (wake == null) {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "epicro:keepalive");
            wake.setReferenceCounted(false);
            main.removeCallbacks(renewWake);
            renewWake.run(); // 지금 잡고, 6시간마다 연장
        }
        // 와이파이 절전 막기: 안드로이드 14+ 에서는 이 잠금이 아무 효과가 없어서 13 이하에서만
        if (wifi == null && Build.VERSION.SDK_INT < 34) {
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
        running = false;
        main.removeCallbacks(renewWake);
        if (wake != null && wake.isHeld()) wake.release();
        if (wifi != null && wifi.isHeld()) wifi.release();
        wake = null;
        wifi = null;
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
