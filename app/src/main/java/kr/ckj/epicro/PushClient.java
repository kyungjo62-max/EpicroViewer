package kr.ckj.epicro;

import android.content.Context;
import android.content.SharedPreferences;
import android.webkit.CookieManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.security.KeyPair;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.interfaces.ECPublicKey;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;

/**
 * 사이트 웹 푸시를 앱이 직접 받기 (크롬 없이).
 * 공개 푸시 서버(파이어폭스가 쓰는 모질라 autopush)에 WebSocket 으로 붙어 받는 주소를 얻고,
 * 그 주소를 사이트에 "이 기기 알림 켜기"처럼 등록하면 사이트 서버가 보낸 알림이 이 연결로 옴
 */
final class PushClient {
    interface Listener {
        void onEndpoint(String endpoint);
        void onMessage(String text);
        void onError(String error);
        /** 받는 키를 새로 만들었음 → 사이트에 다시 등록해야 함 */
        default void onKeysChanged() { }
    }

    static final String SITE = "https://epicro.kr";
    private static final String AUTOPUSH = "wss://push.services.mozilla.com/";
    private static final String PREFS = "webpush";
    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");

    private final Context ctx;
    private final SharedPreferences prefs;
    private final OkHttpClient http, wsHttp;
    private static OkHttpClient sharedHttp, sharedWs; // 앱 전체에서 하나 (연결·TLS 재사용, 위젯 갱신마다 새로 만들지 않게)
    // 연결 스레드·푸시 서버 응답 스레드가 같이 봄
    private volatile WebSocket ws;
    private volatile Listener listener;
    private String vapid;

    PushClient(Context c) {
        ctx = c.getApplicationContext();
        prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        synchronized (PushClient.class) {
            if (sharedHttp == null) {
                // 사이트 요청: 망이 끊겨도 무한정 기다리지 않게 시간 제한
                sharedHttp = new OkHttpClient.Builder()
                        .connectTimeout(15, TimeUnit.SECONDS)
                        .readTimeout(30, TimeUnit.SECONDS)
                        .writeTimeout(30, TimeUnit.SECONDS)
                        .build();
                // 푸시 서버 연결: 계속 붙어 있어야 하니 읽기 제한 없음, 4분마다 살아 있는지 확인
                sharedWs = sharedHttp.newBuilder()
                        .readTimeout(0, TimeUnit.MILLISECONDS)
                        .pingInterval(4, TimeUnit.MINUTES)
                        .build();
            }
            http = sharedHttp;
            wsHttp = sharedWs;
        }
    }

    /** 시험용 (에뮬레이터에서만 부름): 줄인 빌드에서도 HTTP·푸시 서버 WebSocket 이 되는지 로그로 확인 */
    static void selfTest(Context c) {
        new Thread(() -> {
            PushClient pc = new PushClient(c);
            try (Response r = pc.http.newCall(new Request.Builder().url("https://epicro.kr/api/push").build()).execute()) {
                android.util.Log.i("epicro", "SELFTEST HTTP " + r.code());
            } catch (Exception e) { android.util.Log.i("epicro", "SELFTEST HTTP FAIL " + e); }
            pc.wsHttp.newWebSocket(new Request.Builder().url("wss://push.services.mozilla.com/").build(), new WebSocketListener() {
                @Override public void onOpen(WebSocket ws, Response r) { ws.send("{\"messageType\":\"hello\",\"use_webpush\":true}"); }
                @Override public void onMessage(WebSocket ws, String text) {
                    android.util.Log.i("epicro", "SELFTEST WS " + (text.contains("\"hello\"") ? "OK" : "ODD " + text));
                    ws.close(1000, null);
                }
                @Override public void onFailure(WebSocket ws, Throwable t, Response r) { android.util.Log.i("epicro", "SELFTEST WS FAIL " + t); }
            });
        }).start();
    }

    // ── 사이트 API (앱의 로그인 쿠키로) ──

    static boolean testOld410; // 시험 빌드에서만: 고치기 전처럼 (비교용)

    /** 로그인이 풀렸다는 응답인지. 사이트는 로그인 정보가 아예 없으면 401 이 아니라 "운영을 종료했습니다"(410)로 답함 */
    static boolean loggedOut(String code) {
        return "401".equals(code) || "403".equals(code) || ("410".equals(code) && !(BuildConfig.SELFTEST && testOld410));
    }

    private Request.Builder site(String path) {
        Request.Builder b = new Request.Builder().url(SITE + path).header("X-Epicro", "1").header("Origin", SITE);
        String cookie = CookieManager.getInstance().getCookie(SITE);
        if (cookie != null) b.header("Cookie", cookie);
        return b;
    }

    /** [응답 코드, 본문] */
    String[] get(String path) throws Exception {
        try (Response r = http.newCall(site(path).get().build()).execute()) {
            return new String[]{String.valueOf(r.code()), r.body() != null ? r.body().string() : ""};
        }
    }

    String[] post(String path, JSONObject body) throws Exception {
        RequestBody rb = RequestBody.create(body == null ? "" : body.toString(), JSON);
        try (Response r = http.newCall(site(path).post(rb).build()).execute()) {
            return new String[]{String.valueOf(r.code()), r.body() != null ? r.body().string() : ""};
        }
    }

    String[] delete(String path) throws Exception {
        try (Response r = http.newCall(site(path).delete().build()).execute()) {
            return new String[]{String.valueOf(r.code()), r.body() != null ? r.body().string() : ""};
        }
    }

    /** 예전(v14 까지) 등록 이름 */
    static final String LEGACY_LABEL = "epicro 앱 (안드로이드)";

    /**
     * 사이트 알림 목록에 보일 이름: "epicro 앱 (안드로이드 a1f3)". 끝 4글자는 이 폰 표시
     * (안드로이드 기기 ID 를 줄인 것: 같은 폰에서 앱을 지웠다 다시 깔아도 같음, 다른 폰과는 다름).
     * 같은 폰의 예전 설치가 남긴 등록을 골라 지우는 데 씀. 못 읽으면 예전 이름
     */
    static String label(Context c) {
        try {
            String id = android.provider.Settings.Secure.getString(c.getContentResolver(), android.provider.Settings.Secure.ANDROID_ID);
            if (id == null || id.isEmpty()) return LEGACY_LABEL;
            byte[] h = java.security.MessageDigest.getInstance("SHA-256").digest(("epicro:" + id).getBytes("UTF-8"));
            return "epicro 앱 (안드로이드 " + String.format("%02x%02x", h[0] & 0xff, h[1] & 0xff) + ")";
        } catch (Exception e) { return LEGACY_LABEL; }
    }

    String[] put(String path, JSONObject body) throws Exception {
        RequestBody rb = RequestBody.create(body.toString(), JSON);
        try (Response r = http.newCall(site(path).put(rb).build()).execute()) {
            return new String[]{String.valueOf(r.code()), r.body() != null ? r.body().string() : ""};
        }
    }

    // ── 받는 쪽 키 (한 번 만들어 저장) ──

    // 앱 전체에서 한 벌 (알림 받을 때마다 보안 저장소를 다시 열지 않게). 동시에 새로 만드는 일이 없게 클래스 단위로 잠금
    private static KeyPair cachedKeys;
    private static byte[] cachedAuth;

    /**
     * 받는 키. 없거나 확실히 잃었을 때만 새로 만듦 (보안 저장소 일시 오류면 예외 → 이번만 실패, 멀쩡한 키를 덮어쓰지 않음).
     * 새로 만들면 사이트 등록이 무효가 되니 리스너에 알림
     */
    private KeyPair keys() throws Exception {
        synchronized (PushClient.class) {
            if (cachedKeys != null && cachedAuth != null) return cachedKeys;
            String priv = null, auth = null;
            boolean lost = false;
            try { priv = SecureStore.getStrict(prefs, "priv"); auth = SecureStore.getStrict(prefs, "auth"); }
            catch (SecureStore.Lost e) { lost = true; }
            String pub = prefs.getString("pub", null);
            if (!lost && priv != null && auth != null && pub != null) {
                PublicKey p = WebPushCrypto.fromRaw(WebPushCrypto.unb64u(pub), WebPushCrypto.curve());
                PrivateKey k = WebPushCrypto.privateFrom(WebPushCrypto.unb64u(priv));
                cachedKeys = new KeyPair(p, k);
                cachedAuth = WebPushCrypto.unb64u(auth);
                return cachedKeys;
            }
            // 새 키 (처음이거나 예전 키를 확실히 잃음) → 사이트에 새 키로 다시 등록해야 함
            KeyPair kp = WebPushCrypto.newKeys();
            byte[] a = WebPushCrypto.newAuth();
            SecureStore.put(prefs, "priv", WebPushCrypto.b64u(kp.getPrivate().getEncoded()));
            SecureStore.put(prefs, "auth", WebPushCrypto.b64u(a));
            prefs.edit().putString("pub", WebPushCrypto.b64u(WebPushCrypto.raw(kp.getPublic()))).remove("subscribed").apply();
            cachedKeys = kp;
            cachedAuth = a;
        }
        Listener l = listener;
        if (l != null) l.onKeysChanged();
        return cachedKeys;
    }

    String p256dh() throws Exception { return WebPushCrypto.b64u(WebPushCrypto.raw(keys().getPublic())); }
    String auth() throws Exception { keys(); return WebPushCrypto.b64u(cachedAuth); }
    String endpoint() { return prefs.getString("endpoint", null); }
    /** 저장된 사이트 서버 키 (없으면 null) */
    String vapid() { return prefs.getString("vapid", null); }

    // ── 푸시 서버 연결 ──

    /** vapidKey = 사이트 /api/push 의 publicKey. 주소가 생기면 onEndpoint */
    void connect(String vapidKey, Listener l) {
        listener = l;
        if (!vapidKey.equals(prefs.getString("vapid", ""))) // 사이트 키가 바뀌면 새 주소
            prefs.edit().remove("chid").remove("endpoint").putString("vapid", vapidKey).apply();
        vapid = vapidKey;
        ws = wsHttp.newWebSocket(new Request.Builder().url(AUTOPUSH).build(), new WebSocketListener() {
            @Override public void onOpen(WebSocket s, Response r) {
                try {
                    JSONObject hello = new JSONObject().put("messageType", "hello").put("use_webpush", true);
                    hello.put("uaid", prefs.getString("uaid", ""));
                    JSONArray ch = new JSONArray();
                    String chid = prefs.getString("chid", null);
                    if (chid != null) ch.put(chid);
                    hello.put("channelIDs", ch);
                    s.send(hello.toString());
                } catch (Exception e) { fail("hello: " + e); }
            }

            @Override public void onMessage(WebSocket s, String text) { handle(s, text); }

            /** 서버가 닫겠다고 함: 여기서 같이 닫지 않으면 연결 확인(4분 간격)이 두 번 돌 때까지 끊긴 줄 모름 */
            @Override public void onClosing(WebSocket s, int code, String reason) {
                boolean mine = s == ws;
                if (mine) ws = null; // 뒤이어 오는 onClosed·onFailure 로 두 번 처리하지 않게
                s.close(1000, null);
                if (mine) fail("푸시 서버가 연결을 닫음 (" + code + ")");
            }

            @Override public void onClosed(WebSocket s, int code, String reason) {
                if (s == ws) fail("푸시 서버가 연결을 닫음 (" + code + ")");
            }

            @Override public void onFailure(WebSocket s, Throwable t, Response r) {
                if (s != ws) return; // 일부러 닫은 연결
                fail("푸시 서버 연결 실패: " + t.getMessage() + (r != null ? " (" + r.code() + ")" : ""));
            }
        });
    }

    void close() { WebSocket w = ws; ws = null; if (w != null) w.close(1000, null); }

    /**
     * 받는 주소 버리기: 푸시 서버에 이 주소를 지우라고 알리고(연결돼 있으면) 저장된 주소도 지움.
     * 버린 주소로 사이트가 보내면 푸시 서버가 거절 → 사이트도 그 등록을 지움 (계정 바뀜·알림 끔)
     */
    void forgetEndpoint() {
        String chid = prefs.getString("chid", null);
        WebSocket w = ws;
        if (w != null && chid != null) {
            try { w.send(new JSONObject().put("messageType", "unregister").put("channelID", chid).toString()); } catch (Exception ignored) { }
        }
        prefs.edit().remove("chid").remove("endpoint").apply();
    }

    /** 사이트 /api/push 의 구독 목록 key (주소 SHA-256 앞 16글자) */
    static String subKey(String endpoint) throws Exception {
        byte[] h = java.security.MessageDigest.getInstance("SHA-256").digest(endpoint.getBytes("UTF-8"));
        StringBuilder sb = new StringBuilder();
        for (byte b : h) sb.append(String.format("%02x", b & 0xff));
        return sb.substring(0, 16);
    }

    private void fail(String e) { if (listener != null) listener.onError(e); }

    private void handle(WebSocket s, String text) {
        if (s != ws) return; // 이미 버린 연결에서 온 것
        try {
            JSONObject m = new JSONObject(text);
            String type = m.optString("messageType");
            if ("hello".equals(type)) {
                String uaid = m.optString("uaid");
                if (!uaid.equals(prefs.getString("uaid", ""))) // 새 기기 번호면 예전 주소는 못 씀
                    prefs.edit().putString("uaid", uaid).remove("chid").remove("endpoint").apply();
                String ep = endpoint();
                if (ep != null) { if (listener != null) listener.onEndpoint(ep); return; }
                String chid = UUID.randomUUID().toString();
                prefs.edit().putString("chid", chid).apply();
                s.send(new JSONObject().put("messageType", "register").put("channelID", chid).put("key", vapid).toString());
            } else if ("register".equals(type)) {
                if (m.optInt("status") != 200) { fail("주소 받기 실패: " + text); return; }
                String ep = m.optString("pushEndpoint");
                prefs.edit().putString("endpoint", ep).apply();
                if (listener != null) listener.onEndpoint(ep);
            } else if ("notification".equals(type)) {
                // 받았다고 알려야 서버가 다시 보내지 않음
                JSONObject up = new JSONObject().put("channelID", m.optString("channelID")).put("version", m.optString("version"));
                s.send(new JSONObject().put("messageType", "ack").put("updates", new JSONArray().put(up)).toString());
                String data = m.optString("data", "");
                String plain = "";
                if (!data.isEmpty()) {
                    try {
                        KeyPair kp = keys();
                        plain = new String(WebPushCrypto.decrypt(WebPushCrypto.unb64u(data), kp.getPrivate(), kp.getPublic(),
                                cachedAuth), "UTF-8");
                    } catch (Exception e) { return; } // 알림 하나를 못 풀었다고 연결까지 다시 맺지 않음
                }
                if (listener != null) listener.onMessage(plain);
            }
        } catch (Exception ignored) { } // 이상한 메시지 하나는 무시
    }
}
