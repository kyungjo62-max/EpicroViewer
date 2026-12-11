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
    }

    static final String SITE = "https://epicro.kr";
    private static final String AUTOPUSH = "wss://push.services.mozilla.com/";
    private static final String PREFS = "webpush";
    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");

    private final Context ctx;
    private final SharedPreferences prefs;
    private final OkHttpClient http;
    private WebSocket ws;
    private Listener listener;
    private String vapid;

    PushClient(Context c) {
        ctx = c.getApplicationContext();
        prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        http = new OkHttpClient.Builder()
                .pingInterval(4, TimeUnit.MINUTES) // 연결 유지 (모바일 망이 끊지 않게)
                .readTimeout(0, TimeUnit.MILLISECONDS)
                .build();
    }

    // ── 사이트 API (앱의 로그인 쿠키로) ──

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

    /** 사이트 실시간 상태 스트림 (SSE). 끊으려면 돌려받은 Call 을 cancel */
    okhttp3.Call stream(String path) {
        return http.newCall(site(path).header("Accept", "text/event-stream").get().build());
    }

    String[] put(String path, JSONObject body) throws Exception {
        RequestBody rb = RequestBody.create(body.toString(), JSON);
        try (Response r = http.newCall(site(path).put(rb).build()).execute()) {
            return new String[]{String.valueOf(r.code()), r.body() != null ? r.body().string() : ""};
        }
    }

    // ── 받는 쪽 키 (한 번 만들어 저장) ──

    private KeyPair keys() throws Exception {
        String priv = prefs.getString("priv", null), pub = prefs.getString("pub", null);
        if (priv != null && pub != null) {
            KeyPair ref = WebPushCrypto.newKeys(); // 곡선 정보만 빌림
            PublicKey p = WebPushCrypto.fromRaw(WebPushCrypto.unb64u(pub), ((ECPublicKey) ref.getPublic()).getParams());
            PrivateKey k = WebPushCrypto.privateFrom(WebPushCrypto.unb64u(priv));
            return new KeyPair(p, k);
        }
        KeyPair kp = WebPushCrypto.newKeys();
        prefs.edit()
                .putString("priv", WebPushCrypto.b64u(kp.getPrivate().getEncoded()))
                .putString("pub", WebPushCrypto.b64u(WebPushCrypto.raw(kp.getPublic())))
                .putString("auth", WebPushCrypto.b64u(WebPushCrypto.newAuth()))
                .apply();
        return kp;
    }

    String p256dh() throws Exception { return WebPushCrypto.b64u(WebPushCrypto.raw(keys().getPublic())); }
    String auth() throws Exception { keys(); return prefs.getString("auth", ""); }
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
        ws = http.newWebSocket(new Request.Builder().url(AUTOPUSH).build(), new WebSocketListener() {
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

    private void fail(String e) { if (listener != null) listener.onError(e); }

    private void handle(WebSocket s, String text) {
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
                    KeyPair kp = keys();
                    plain = new String(WebPushCrypto.decrypt(WebPushCrypto.unb64u(data), kp.getPrivate(), kp.getPublic(),
                            WebPushCrypto.unb64u(prefs.getString("auth", ""))), "UTF-8");
                }
                if (listener != null) listener.onMessage(plain);
            }
        } catch (Exception e) { fail("받은 알림 처리 실패: " + e); }
    }
}
