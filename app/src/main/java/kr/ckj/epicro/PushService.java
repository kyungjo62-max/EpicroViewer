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
 * 받는 주소를 사이트에 한 번 등록해 두면 그 뒤로는 로그인 없이도 옴.
 * 위젯 갱신(화면 켜져 있는 동안 2분마다)도 여기서 맡음.
 *
 * 스레드: 네트워크는 모두 작업 스레드. 화면(메인) 스레드는 예약·수신기만 다루고 락을 잡지 않음
 */
public class PushService extends Service {
    /** 고정 알림 채널. 안드로이드가 앱이 직접 숨기는 걸 막아서(숨김으로 만들어도 '낮음'으로 올림) 가장 낮은 단계로 두고,
     *  사용자가 이 항목을 끄게 안내함 (꺼도 연결은 유지) */
    static final String CH_WAIT = "push_wait_v1";
    private static final int NID = 7, NID_PROBLEM = 8;
    private static final String ACT_VERIFY = "kr.ckj.epicro.PUSH_VERIFY";   // 앱을 열 때: 사이트 등록·계정 확인
    private static final String ACT_DISABLE = "kr.ckj.epicro.PUSH_DISABLE"; // 알림 끔: 사이트 해제 + 주소 버림 + 종료
    private static final String ACT_ROTATE = "kr.ckj.epicro.PUSH_ROTATE";   // 로그아웃 뒤: 주소 버리고 새로
    private static final long[] BACKOFF = {3_000, 10_000, 30_000, 60_000, 180_000, 300_000};
    private static final long[] SUB_BACKOFF = {30_000, 120_000, 600_000, 1_800_000};
    private static final long VERIFY_EVERY = 10 * 60_000L;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Object lock = new Object(); // 작업 스레드끼리만 (연결·등록이 겹치지 않게)
    private volatile PushClient pc;
    private volatile boolean connected, stopping;
    static boolean testOldStop;       // 시험 빌드에서만: 고치기 전처럼 (비교용)
    private int fails, subFails;      // 메인 스레드에서만
    private long lastVerify;          // 메인 스레드에서만
    private Network lastNet;          // 메인 스레드에서만
    private ConnectivityManager.NetworkCallback netCb;

    // ── 위젯 갱신: 화면이 켜져 있는 동안 2분마다 (시계 분 신호 두 번에 한 번) + 화면을 켜거나 잠금을 풀 때 ──
    private final android.content.BroadcastReceiver screenRx = new android.content.BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            android.os.PowerManager pm = getSystemService(android.os.PowerManager.class);
            if (pm != null && !pm.isInteractive()) return; // 화면 꺼짐 (원격 중엔 CPU 가 깨어 있어 분 신호가 옴)
            WidgetProvider.refresh(c);
        }
    };

    static void start(Context c) { send(c, null); }
    /** 앱을 열 때: 연결이 없으면 시작하고, 사이트 등록·알림 키·계정이 맞는지 확인 */
    static void verify(Context c) { send(c, ACT_VERIFY); }
    /** 알림 끄기: 사이트 등록 해제, 받는 주소 버림, 서비스 종료 */
    static void disable(Context c) { send(c, ACT_DISABLE); }
    /** 로그아웃 뒤: 받는 주소를 버리고 새로 받음 (다시 로그인하면 새 계정으로 등록) */
    static void rotate(Context c) { send(c, ACT_ROTATE); }

    private static void send(Context c, String action) {
        Intent i = new Intent(c, PushService.class).setAction(action);
        try {
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
        } catch (Exception ignored) { } // 백그라운드에서 시작이 막히면 다음에 앱을 켤 때
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override
    public void onCreate() {
        super.onCreate();
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(NID, buildWait(), ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING);
            else startForeground(NID, buildWait());
        } catch (Exception e) {
            // 시스템이 백그라운드에서 다시 살릴 때 안드로이드가 막는 경우 → 튕기지 않고 조용히 끝냄 (앱을 열면 다시 시작)
            stopping = true;
            stopSelf();
            return;
        }
        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        if (cm != null) {
            netCb = new ConnectivityManager.NetworkCallback() {
                @Override public void onAvailable(Network network) {
                    main.post(() -> {
                        if (stopping) return;
                        boolean changed = lastNet != null && !lastNet.equals(network);
                        lastNet = network;
                        // 끊겨 있었거나 와이파이↔LTE 처럼 망이 바뀌면 바로 다시 연결 (예전 연결은 죽었을 수 있음)
                        if (!connected || changed) { fails = 0; reconnect(1000); }
                    });
                }
            };
            try { cm.registerDefaultNetworkCallback(netCb); } catch (Exception ignored) { }
        }
        reconnect(0);
        android.content.IntentFilter f = new android.content.IntentFilter();
        f.addAction(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_USER_PRESENT);
        f.addAction(Intent.ACTION_TIME_TICK); // 1분마다 (화면 켜져 있을 때만 옴)
        try { registerReceiver(screenRx, f); } catch (Exception ignored) { }
        WidgetProvider.refresh(this);
        OldApp.sync(this); // 폰을 켰을 때 등: 예전 앱이 남아 있으면 알림
        main.postDelayed(updTask, 5 * 60_000L); // 새 버전 확인은 서비스가 뜬 뒤 5분부터
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (BuildConfig.SELFTEST) android.util.Log.i("epicro", "SELFTEST PUSH start " + (intent != null ? intent.getAction() : null) + " stopping=" + stopping);
        if (stopping) return START_NOT_STICKY;
        String act = intent != null ? intent.getAction() : null;
        if (ACT_DISABLE.equals(act)) {
            stopping = true;
            main.removeCallbacksAndMessages(null);
            new Thread(() -> {
                synchronized (lock) {
                    unsubscribeSite();
                    PushClient p = client();
                    p.forgetEndpoint();
                    p.close();
                }
                main.post(() -> {
                    if (!AlertChecker.enabled(this) || (BuildConfig.SELFTEST && testOldStop)) { stopSelf(); return; }
                    // 끄는 사이에 다시 켰음 → 멈추지 않고 새 주소로 이어서 받음
                    stopping = false;
                    fails = subFails = 0;
                    lastVerify = 0;
                    main.postDelayed(updTask, 5 * 60_000L);
                    reconnect(0);
                });
            }).start();
            return START_NOT_STICKY;
        }
        if (ACT_ROTATE.equals(act)) {
            lastVerify = 0; // 다시 로그인하면 바로 확인·등록 (10분 기다리지 않게)
            new Thread(() -> {
                synchronized (lock) {
                    PushClient p = client();
                    p.forgetEndpoint();
                    // await_login: 로그아웃 뒤 다시 로그인할 때까지는 등록 실패(401)를 "확인 필요" 알림으로 띄우지 않음
                    getSharedPreferences("webpush", MODE_PRIVATE).edit().remove("subscribed").remove("account").putBoolean("await_login", true).apply();
                }
                main.post(() -> { fails = 0; reconnect(500); });
            }).start();
        } else if (ACT_VERIFY.equals(act)) {
            long now = SystemClock.elapsedRealtime();
            if (lastVerify == 0 || now - lastVerify > VERIFY_EVERY) {
                lastVerify = now;
                new Thread(this::verifySite).start();
            }
        }
        return START_STICKY;
    }

    /** 새 버전 알림: 1시간마다 보고, 마지막 확인 뒤 6시간 지났으면 GitHub 확인 (앱을 안 열어도 새 버전을 알게) */
    private final Runnable updTask = new Runnable() {
        @Override public void run() {
            if (stopping) return;
            long last = Updater.prefs(PushService.this).getLong("upd_checked", 0);
            if (System.currentTimeMillis() - last >= 6 * 3600_000L) {
                new Thread(() -> Updater.backgroundCheck(PushService.this)).start();
            }
            main.postDelayed(this, 3600_000L);
        }
    };

    @Override
    public void onDestroy() {
        if (BuildConfig.SELFTEST) android.util.Log.i("epicro", "SELFTEST PUSH destroy");
        stopping = true;
        main.removeCallbacksAndMessages(null);
        try { unregisterReceiver(screenRx); } catch (Exception ignored) { }
        PushClient p = pc;
        if (p != null) new Thread(p::close).start();
        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        if (cm != null && netCb != null) try { cm.unregisterNetworkCallback(netCb); } catch (Exception ignored) { }
        super.onDestroy();
    }

    /** OkHttp 준비가 무거워서 처음 쓸 때 작업 스레드에서 만듦 */
    private PushClient client() {
        PushClient p = pc;
        if (p == null) { p = new PushClient(this); pc = p; }
        return p;
    }

    // ── 푸시 서버 연결 ──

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
    private void connect() {
        synchronized (lock) {
            if (stopping) return;
            PushClient p = client();
            p.close();
            connected = false;
            try {
                String vapid = p.vapid();
                if (vapid == null) { // 처음 한 번: 사이트에서 서버 키 받기 (로그인 필요)
                    String[] info = p.get("/api/push");
                    if (!"200".equals(info[0])) {
                        // 처음 설치해 키 링크를 넣기 전이거나 지금 앱에서 로그인하는 중이면 경고하지 않음
                        boolean linked = Updater.prefs(this).contains(MainActivity.KEY_JOIN);
                        setProblem(linked && !MainActivity.visible ? "로그인이 필요합니다 (앱을 열어 주세요)" : null);
                        main.post(this::retryLater);
                        return;
                    }
                    vapid = new JSONObject(info[1]).getString("publicKey");
                }
                p.connect(vapid, new PushClient.Listener() {
                    @Override public void onEndpoint(String ep) {
                        if (BuildConfig.SELFTEST) android.util.Log.i("epicro", "SELFTEST PUSH endpoint");
                        connected = true;
                        main.post(() -> fails = 0);
                        new Thread(() -> ensureSubscribed(ep)).start();
                    }
                    @Override public void onMessage(String text) { show(text); }
                    @Override public void onError(String error) { main.post(PushService.this::retryLater); }
                    @Override public void onKeysChanged() { main.post(() -> { main.removeCallbacks(subRetry); main.postDelayed(subRetry, 1000); }); }
                });
                if (stopping) p.close(); // 그사이 종료됐으면 남기지 않음
            } catch (Exception e) {
                main.post(this::retryLater);
            }
        }
    }

    // ── 사이트 등록 ──

    private final Runnable subRetry = () -> {
        PushClient p = pc;
        String ep = p != null ? p.endpoint() : null;
        if (ep != null && !stopping) new Thread(() -> ensureSubscribed(ep)).start();
    };

    /** 이 주소가 사이트에 등록돼 있게. 실패하면 30초·2분·10분·30분 뒤 다시 */
    private void ensureSubscribed(String ep) {
        synchronized (lock) {
            if (stopping) return;
            SharedPreferences sp = getSharedPreferences("webpush", MODE_PRIVATE);
            if (ep.equals(sp.getString("subscribed", null))) { setProblem(null); return; }
            boolean ok = false;
            try {
                PushClient p = client();
                JSONObject sub = new JSONObject().put("endpoint", ep).put("p256dh", p.p256dh()).put("auth", p.auth())
                        .put("label", PushClient.label(this)).put("agree", true);
                String[] r = p.post("/api/push/subscribe", sub);
                if (r[0].startsWith("4") && !PushClient.loggedOut(r[0]) && !r[0].equals("429")) // 이름 때문에 거절됐을 때를 대비해 예전 이름으로 한 번 더
                    r = p.post("/api/push/subscribe", sub.put("label", PushClient.LEGACY_LABEL));
                if (r[0].startsWith("2")) {
                    ok = true;
                    sp.edit().putString("subscribed", ep).remove("await_login").apply();
                    rememberAccount(p, sp);
                    setProblem(null);
                    removeOldInstalls(p, ep);
                } else if (PushClient.loggedOut(r[0]) && sp.getBoolean("await_login", false)) {
                    setProblem(null); // 로그아웃한 상태: 다시 로그인하면 등록됨 (경고 알림 안 띄움)
                } else setProblem("사이트 등록 실패 (" + r[0] + ") — 앱을 열어 로그인을 확인해 주세요");
            } catch (Exception e) {
                setProblem("사이트 등록 실패 — 잠시 뒤 다시 시도합니다");
            }
            final boolean done = ok;
            main.post(() -> {
                main.removeCallbacks(subRetry);
                if (done) { subFails = 0; return; }
                if (!stopping) main.postDelayed(subRetry, SUB_BACKOFF[Math.min(subFails++, SUB_BACKOFF.length - 1)]);
            });
        }
    }

    /** 앱을 열 때 확인: 알림 키가 바뀌었는지, 사이트에서 이 기기 등록이 지워졌는지, 다른 계정으로 로그인했는지 */
    private void verifySite() {
        boolean reconnectNeeded = false;
        synchronized (lock) {
            if (stopping) return;
            try {
                PushClient p = client();
                SharedPreferences sp = getSharedPreferences("webpush", MODE_PRIVATE);
                String[] info = p.get("/api/push");
                if (BuildConfig.SELFTEST) android.util.Log.i("epicro", "SELFTEST VERIFY " + info[0]);
                if (!"200".equals(info[0])) { // 로그인 전이면 확인할 수 없음 (알림은 그대로 옴)
                    main.post(() -> lastVerify = 0); // 확인한 걸로 치지 않음: 로그인하면 10분 기다리지 않고 바로 확인·등록
                    return;
                }
                JSONObject j = new JSONObject(info[1]);
                if (!j.optBoolean("enabled", true)) return;

                // 다른 계정으로 로그인함 → 예전 계정 알림이 오지 않게 주소를 버리고 새로 등록
                String acc = account(p);
                String saved = sp.getString("account", null);
                if (acc != null && saved != null && !acc.equals(saved)) {
                    p.forgetEndpoint();
                    sp.edit().remove("subscribed").remove("account").apply();
                    reconnectNeeded = true;
                }
                // 사이트 알림 키가 바뀜 → 예전 주소로는 안 옴: 새 키로 새 주소
                String key = j.optString("publicKey", null);
                if (!reconnectNeeded && key != null && !key.isEmpty() && !key.equals(p.vapid())) {
                    p.forgetEndpoint();
                    sp.edit().putString("vapid", key).remove("subscribed").apply();
                    reconnectNeeded = true;
                }
                // 사이트에서 이 기기 등록이 지워짐 → 다시 등록
                String ep = p.endpoint();
                if (!reconnectNeeded && ep != null && ep.equals(sp.getString("subscribed", null))) {
                    String mine = PushClient.subKey(ep);
                    JSONArray subs = j.optJSONArray("subscriptions");
                    String label = null; // 사이트에 적힌 이 앱 등록의 이름 (null = 등록이 없음)
                    if (subs != null) for (int i = 0; i < subs.length(); i++)
                        if (mine.equals(subs.getJSONObject(i).optString("key"))) { label = subs.getJSONObject(i).optString("label"); break; }
                    if (label == null) sp.edit().remove("subscribed").apply();
                    else {
                        renameLegacy(p, sp, ep, label);
                        removeOldInstalls(subs, mine, p);
                    }
                }
            } catch (Exception e) { main.post(() -> lastVerify = 0); return; } // 망 오류 등: 다음에 앱을 열 때 다시
        }
        if (reconnectNeeded) main.post(() -> { fails = 0; reconnect(0); });
        else { PushClient p = pc; String ep = p != null ? p.endpoint() : null; if (ep != null) ensureSubscribed(ep); }
    }

    /**
     * 이 앱 등록이 폰 표시 없는 예전 이름으로 남아 있으면 같은 주소로 다시 등록해 새 이름으로 바꿈.
     * (v22 까지의 앱을 다른 기기에 깔면 예전 이름인 등록을 지워 버리므로). 사이트가 이름을 안 바꿔 줘도 주소마다 한 번만
     */
    private void renameLegacy(PushClient p, SharedPreferences sp, String ep, String label) {
        String me = PushClient.label(this);
        if (!PushClient.LEGACY_LABEL.equals(label) || me.equals(label) || ep.equals(sp.getString("renamed", null))) return;
        try {
            p.post("/api/push/subscribe", new JSONObject().put("endpoint", ep).put("p256dh", p.p256dh()).put("auth", p.auth())
                    .put("label", me).put("agree", true));
            sp.edit().putString("renamed", ep).apply();
        } catch (Exception ignored) { } // 망 오류면 다음에 다시. 등록은 그대로라 알림은 계속 옴
    }

    /**
     * 같은 폰의 예전 설치(앱을 지웠다 다시 깐 것)가 사이트에 남긴 알림 등록을 지움.
     * 지우는 것: 이 폰 표시가 같은 이름인 등록 중 지금 이 앱 것이 아닌 것.
     * 폰 표시가 없는 예전 이름("epicro 앱 (안드로이드)")은 어느 기기 것인지 알 수 없어 건드리지 않음.
     * 지금 이 앱 등록이 목록에 있을 때만 (내 것을 확실히 알 때만) 지움
     */
    private void removeOldInstalls(PushClient p, String ep) {
        try {
            String[] info = p.get("/api/push");
            if (!"200".equals(info[0])) return;
            removeOldInstalls(new JSONObject(info[1]).optJSONArray("subscriptions"), PushClient.subKey(ep), p);
        } catch (Exception ignored) { }
    }

    private void removeOldInstalls(JSONArray subs, String mine, PushClient p) {
        if (subs == null || mine == null) return;
        try {
            boolean found = false;
            for (int i = 0; i < subs.length(); i++) if (mine.equals(subs.getJSONObject(i).optString("key"))) { found = true; break; }
            if (!found) return;
            String me = PushClient.label(this);
            if (me.equals(PushClient.LEGACY_LABEL)) return; // 폰 표시를 못 읽음: 다른 기기 것과 구별할 수 없음
            for (int i = 0; i < subs.length(); i++) {
                JSONObject s = subs.getJSONObject(i);
                if (mine.equals(s.optString("key")) || !me.equals(s.optString("label"))) continue;
                long id = s.optLong("id", -1);
                if (id > 0) try { p.delete("/api/push/" + id); } catch (Exception ignored) { }
            }
        } catch (Exception ignored) { }
    }

    /** 지금 로그인된 계정 ("provider:아이디"), 모르면 null */
    private static String account(PushClient p) {
        try {
            String[] me = p.get("/api/me");
            if (!"200".equals(me[0])) return null;
            JSONObject j = new JSONObject(me[1]);
            String id = j.optString("login", "");
            if (id.isEmpty() || "null".equals(id)) id = j.optString("name", "");
            return j.optString("provider", "") + ":" + id;
        } catch (Exception e) { return null; }
    }

    private static void rememberAccount(PushClient p, SharedPreferences sp) {
        String acc = account(p);
        if (acc != null) sp.edit().putString("account", acc).apply();
    }

    /** 사이트 등록 해제 (알림 끔). 실패해도 주소를 버리므로(forgetEndpoint) 사이트가 보내면 거절되고 사이트가 등록을 지움 */
    private void unsubscribeSite() {
        SharedPreferences sp = getSharedPreferences("webpush", MODE_PRIVATE);
        String ep = sp.getString("subscribed", null);
        if (ep == null) return;
        try { client().post("/api/push/unsubscribe", new JSONObject().put("endpoint", ep)); } catch (Exception ignored) { }
        sp.edit().remove("subscribed").apply();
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
        WidgetProvider.refresh(this, true); // 상태가 바뀌었을 테니 위젯도 바로
    }

    // ── 알림창 ──

    /** 확인이 필요한 일(로그인·등록 실패)은 고정 알림 대신 보이는 알림으로. null = 해결됨 → 지움 */
    private void setProblem(String problem) {
        if (BuildConfig.SELFTEST) android.util.Log.i("epicro", "SELFTEST PROBLEM " + problem);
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

    /** 알림 받기용 고정 알림 (가장 낮은 단계, 사용자가 항목을 끄면 안 보임) */
    private Notification buildWait() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CH_WAIT, "알림 대기 (고정)", NotificationManager.IMPORTANCE_MIN);
            ch.setShowBadge(false);
            ch.setLockscreenVisibility(Notification.VISIBILITY_SECRET);
            getSystemService(NotificationManager.class).createNotificationChannel(ch);
        }
        Intent open = new Intent(this, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        PendingIntent pi = PendingIntent.getActivity(this, 3, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CH_WAIT) : new Notification.Builder(this);
        b.setSmallIcon(android.R.drawable.stat_notify_sync_noanim)
                .setContentTitle("epicro 알림 받는 중")
                .setContentText("사이트 알림을 바로 받습니다")
                .setContentIntent(pi)
                .setOngoing(true)
                .setVisibility(Notification.VISIBILITY_SECRET)
                .setPriority(Notification.PRIORITY_MIN);
        if (Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        return b.build();
    }
}
