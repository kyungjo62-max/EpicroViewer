package kr.ckj.epicro;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.net.ConnectivityManager;
import android.net.Network;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 백그라운드 알림 (즉시): 사이트 웹 푸시를 앱이 직접 받음.
 * 푸시 서버 연결을 계속 붙잡고 있다가 사이트가 보낸 알림이 오면 바로 띄움.
 * 받는 주소를 사이트에 한 번 등록해 두면 그 뒤로는 로그인 없이도 옴
 */
public class PushService extends Service {
    /** 고정 알림 채널. 안드로이드가 앱이 직접 숨기는 걸 막아서(숨김으로 만들어도 '낮음'으로 올림) 가장 낮은 단계로 두고,
     *  사용자가 이 항목을 끄게 안내함 (꺼도 연결은 유지) */
    static final String CH_WAIT = "push_wait_v1";
    private static final int NID_PROBLEM = 8;
    private static final int NID = 7;
    private static final long[] BACKOFF = {3_000, 10_000, 30_000, 60_000, 180_000, 300_000};

    private final Handler main = new Handler(Looper.getMainLooper());
    private PushClient pc;
    private boolean connected, stopping;
    private int fails;
    private ConnectivityManager.NetworkCallback netCb;

    // ── 위젯 실시간: 화면이 켜져 있는 동안 사이트 실시간 상태(SSE)를 받아 바로 그림. 화면 꺼지면 끊음 ──
    private final android.content.BroadcastReceiver screenRx = new android.content.BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (Intent.ACTION_SCREEN_OFF.equals(i.getAction())) stopLive(); else startLive();
        }
    };
    private volatile okhttp3.Call liveCall;
    private final java.util.Map<String, JSONObject> live = new java.util.LinkedHashMap<>();
    private long lastDraw;
    private final Runnable liveRetry = this::startLive;

    private boolean screenOn() {
        android.os.PowerManager pm = getSystemService(android.os.PowerManager.class);
        return pm == null || pm.isInteractive();
    }

    private synchronized void startLive() {
        if (stopping || liveCall != null || !screenOn() || !WidgetProvider.hasWidgets(this)) return;
        if (pc == null) pc = new PushClient(this);
        okhttp3.Call call = pc.stream("/api/live");
        liveCall = call;
        new Thread(() -> runLive(call)).start();
    }

    private synchronized void stopLive() {
        main.removeCallbacks(liveRetry);
        okhttp3.Call c = liveCall;
        liveCall = null;
        if (c != null) c.cancel();
    }

    private void runLive(okhttp3.Call call) {
        try {
            // 처음 한 번 전체 상태
            String[] r = pc.get("/api/devices");
            if ("200".equals(r[0])) {
                JSONArray arr = new JSONArray(r[1]);
                synchronized (live) {
                    live.clear();
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject d = arr.getJSONObject(i);
                        if (d.optJSONObject("live") != null) live.put(d.optString("id"), d.getJSONObject("live"));
                    }
                }
                drawLive(true);
            } else { WidgetProvider.refresh(this); }
            try (okhttp3.Response resp = call.execute()) {
                if (!resp.isSuccessful() || resp.body() == null) throw new Exception("live " + resp.code());
                okio.BufferedSource src = resp.body().source();
                String event = null;
                StringBuilder data = new StringBuilder();
                String line;
                while (call == liveCall && (line = src.readUtf8Line()) != null) {
                    if (line.isEmpty()) {
                        if ("status".equals(event) && data.length() > 0) {
                            JSONObject st = new JSONObject(data.toString());
                            // 받은 순간이 최신 (남은 시간은 이 시각 기준)
                            st.put("receivedAt", isoNow());
                            synchronized (live) { live.put(st.optString("deviceId"), st); }
                            drawLive(false);
                        } else if ("removed".equals(event)) {
                            WidgetProvider.refresh(this);
                        }
                        event = null;
                        data.setLength(0);
                    } else if (line.startsWith("event:")) event = line.substring(6).trim();
                    else if (line.startsWith("data:")) data.append(line.substring(5).trim());
                }
            }
        } catch (Exception ignored) { }
        synchronized (this) { if (liveCall == call) liveCall = null; }
        if (!stopping && screenOn()) main.postDelayed(liveRetry, 10_000); // 끊기면 10초 뒤 다시
    }

    /** 너무 자주 그리지 않게 (최소 3초 간격) */
    private void drawLive(boolean force) {
        long now = SystemClock.elapsedRealtime();
        if (!force && now - lastDraw < 3000) return;
        lastDraw = now;
        JSONArray arr = new JSONArray();
        synchronized (live) {
            for (java.util.Map.Entry<String, JSONObject> e : live.entrySet()) {
                try { arr.put(new JSONObject().put("id", e.getKey()).put("live", e.getValue())); } catch (Exception ignored) { }
            }
        }
        WidgetProvider.draw(this, arr);
    }

    private static String isoNow() {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US);
        f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        return f.format(new java.util.Date());
    }

    static void start(Context c) {
        Intent i = new Intent(c, PushService.class);
        try {
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
        } catch (Exception ignored) { } // 백그라운드에서 시작이 막히면 다음에 앱을 켤 때
    }

    static void stop(Context c) { c.stopService(new Intent(c, PushService.class)); }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override
    public void onCreate() {
        super.onCreate();
        startFg(buildWait(CH_WAIT));
        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        if (cm != null && Build.VERSION.SDK_INT >= 24) {
            netCb = new ConnectivityManager.NetworkCallback() {
                @Override public void onAvailable(Network network) {
                    main.post(() -> { if (!connected && !stopping) { fails = 0; reconnect(500); } });
                }
            };
            try { cm.registerDefaultNetworkCallback(netCb); } catch (Exception ignored) { }
        }
        reconnect(0);
        android.content.IntentFilter f = new android.content.IntentFilter();
        f.addAction(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_USER_PRESENT);
        f.addAction(Intent.ACTION_SCREEN_OFF);
        try { registerReceiver(screenRx, f); } catch (Exception ignored) { }
        startLive();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startLive(); // 위젯을 막 놓았거나 화면이 켜진 뒤면 실시간 시작
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        stopping = true;
        main.removeCallbacksAndMessages(null);
        try { unregisterReceiver(screenRx); } catch (Exception ignored) { }
        stopLive();
        PushClient p = pc;
        if (p != null) new Thread(p::close).start();
        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        if (cm != null && netCb != null) try { cm.unregisterNetworkCallback(netCb); } catch (Exception ignored) { }
        super.onDestroy();
    }

    private final Runnable doConnect = () -> new Thread(this::connect).start();

    private void reconnect(long delay) {
        main.removeCallbacks(doConnect);
        main.postDelayed(doConnect, delay);
    }

    private void retryLater() {
        connected = false;
        if (stopping) return;
        long d = BACKOFF[Math.min(fails++, BACKOFF.length - 1)];
        reconnect(d);
    }

    /** 푸시 서버에 붙고, 받는 주소가 바뀌었으면 사이트에 다시 등록 */
    private synchronized void connect() {
        if (stopping) return;
        if (pc == null) pc = new PushClient(this); // 무거운 준비(OkHttp)는 화면 스레드 밖에서
        pc.close();
        try {
            String vapid = pc.vapid();
            if (vapid == null) { // 처음 한 번: 사이트에서 서버 키 받기 (로그인 필요)
                String[] info = pc.get("/api/push");
                if (!"200".equals(info[0])) { setWait("로그인이 필요합니다 (앱을 열어 주세요)"); retryLater(); return; }
                vapid = new JSONObject(info[1]).getString("publicKey");
            }
            pc.connect(vapid, new PushClient.Listener() {
                @Override public void onEndpoint(String ep) {
                    connected = true;
                    fails = 0;
                    new Thread(() -> ensureSubscribed(ep)).start();
                }
                @Override public void onMessage(String text) { show(text); }
                @Override public void onError(String error) { main.post(PushService.this::retryLater); }
            });
        } catch (Exception e) {
            main.post(this::retryLater);
        }
    }

    private void ensureSubscribed(String ep) {
        SharedPreferences sp = getSharedPreferences("webpush", MODE_PRIVATE);
        if (ep.equals(sp.getString("subscribed", null))) { setWait(null); return; }
        try {
            JSONObject sub = new JSONObject().put("endpoint", ep).put("p256dh", pc.p256dh()).put("auth", pc.auth())
                    .put("label", "epicro 앱 (안드로이드)").put("agree", true);
            String[] r = pc.post("/api/push/subscribe", sub);
            if (r[0].startsWith("2")) { sp.edit().putString("subscribed", ep).apply(); setWait(null); }
            else setWait("사이트 등록 실패 (" + r[0] + ") — 앱을 열어 로그인을 확인해 주세요");
        } catch (Exception e) {
            setWait("사이트 등록 실패 — 다시 시도합니다");
        }
    }

    /** 받은 알림 {"title","body","url"} 띄우기 + 알림 기록 */
    private void show(String text) {
        String title = "epicro", body = text, url = null;
        try {
            JSONObject j = new JSONObject(text);
            title = j.optString("title", title);
            body = j.optString("body", text);
            url = j.optString("url", null);
        } catch (Exception ignored) { }
        new AlertChecker(this).deliverPush(title, body, url, MainActivity.visible);
        WidgetProvider.refresh(this); // 상태가 바뀌었을 테니 위젯도 새로
    }

    // ── 고정 알림 ("알림 대기 중") ──

    private void startFg(Notification n) {
        if (Build.VERSION.SDK_INT >= 34) startForeground(NID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING);
        else startForeground(NID, n);
    }

    /** 확인이 필요한 일(로그인·등록 실패)은 고정 알림 대신 보이는 알림으로. null = 해결됨 → 지움 */
    private void setWait(String problem) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm == null) return;
        if (problem == null) { nm.cancel(NID_PROBLEM); return; }
        AlertChecker.createChannel(this);
        Intent open = new Intent(this, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        PendingIntent pi = PendingIntent.getActivity(this, 4, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, AlertChecker.CH_ALERTS) : new Notification.Builder(this);
        b.setSmallIcon(android.R.drawable.stat_sys_warning)
                .setContentTitle("epicro 알림: 확인 필요")
                .setContentText(problem)
                .setContentIntent(pi).setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setVisibility(Notification.VISIBILITY_SECRET);
        nm.notify(NID_PROBLEM, b.build());
    }

    /** 알림 받기용 고정 알림. 기본은 숨김 채널이라 알림창에도 안 보임 */
    private Notification buildWait(String channel) {
        String problem = null;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = getSystemService(NotificationManager.class);
            NotificationChannel ch = new NotificationChannel(channel, "알림 대기 (고정)", NotificationManager.IMPORTANCE_MIN);
            ch.setShowBadge(false);
            ch.setLockscreenVisibility(Notification.VISIBILITY_SECRET);
            nm.createNotificationChannel(ch);
        }
        Intent open = new Intent(this, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        PendingIntent pi = PendingIntent.getActivity(this, 3, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, channel) : new Notification.Builder(this);
        b.setSmallIcon(android.R.drawable.stat_notify_sync_noanim)
                .setContentTitle(problem == null ? "epicro 알림 받는 중" : "epicro 알림: 확인 필요")
                .setContentText(problem == null ? "사이트 알림을 바로 받습니다" : problem)
                .setContentIntent(pi)
                .setOngoing(true)
                .setVisibility(Notification.VISIBILITY_SECRET)
                .setPriority(Notification.PRIORITY_MIN);
        if (Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        return b.build();
    }
}
