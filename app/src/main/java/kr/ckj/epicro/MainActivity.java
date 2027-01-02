package kr.ckj.epicro;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Menu;
import android.view.MenuItem;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.Toast;

/**
 * epicro 상태 조회 앱.
 * - 원격 꺼짐: 백그라운드에서 멈춤 → 돌아오면 즉시 새로고침
 * - 원격 켜짐('끝내기' 버튼 보임): 백그라운드에서도 연결 유지, 30분(모바일 데이터면 10분) 지나면 원격을 끝내고 알림 (누르면 다시 원격)
 * - 원격 중에는 자동 새로고침 안 함 (원격 끊김 방지)
 */
public class MainActivity extends Activity {

    private static final String HOST = "epicro.kr";
    private static final String STATUS_URL = "https://epicro.kr/#status";
    private static final String PREFS = "epicro";
    static final String KEY_JOIN = "join_url";
    private static final long REMOTE_POLL_MS = 15_000L;       // 원격 상태 예비 확인 주기 (평소엔 cji.js 의 __ep:rs 신호로 바로 확인)
    private static final long BG_END_MS = 30 * 60_000L;       // 원격 켜진 채 백그라운드 30분 → 원격 끝냄 + 알림
    // 모바일 데이터(돈 드는 망)면 10분: 안 보는 동안에도 PC 가 저화질 영상을 계속 보냄 (사이트 기준 최대 시간당 약 0.7GB)
    private static final long BG_END_CELL_MS = 10 * 60_000L;
    private static final int ALERT_NOTI_ID = 2;

    /**
     * 원격 화면(.viewer)이 열려 있으면 원격 켜짐. 사이트는 원격을 끝낼 때 이 화면을 지움.
     * ('끝내기' 버튼은 전체 화면에서 숨겨지므로 버튼으로 판단하지 않음)
     */
    private static final String JS_REMOTE =
            "(function(){if(document.querySelector('.viewer'))return true;" +
            "var b=document.querySelectorAll('button');" +
            "for(var i=0;i<b.length;i++){var e=b[i];" +
            "if((e.textContent||'').trim()==='끝내기'&&e.getClientRects().length>0)return true;}" +
            "return false;})()";

    private static final long PAGE_ALERT_MS = 10_000L;   // 앱 스타일·자판 다시 붙이는 주기

    /** 가로 화면: 전체 자판도 게임 배치처럼 영상 위에 반투명하게 겹침 (사이트 화면에 스타일 덧씌움) */
    private static final String JS_APP_CSS = "(function(){if(window.__epicroCss)return window.__epicroCss;var css=\"@media (orientation: landscape) and (max-height: 600px) {.viewer-kbd:not(.game){position:absolute;left:0;right:0;bottom:0;z-index:2;padding-left:max(6px,env(safe-area-inset-left));padding-right:max(6px,env(safe-area-inset-right));background:none!important;pointer-events:none;}.viewer-kbd:not(.game) .kbd-row button{pointer-events:auto;background:rgba(32,33,38,.55)!important;box-shadow:inset 0 0 0 1px rgba(255,255,255,.14);}.viewer-kbd:not(.game) .kbd-row button.down{background:rgba(90,94,120,.8)!important;}.viewer-kbd:not(.game) .kbd-row button[aria-pressed=\\\"true\\\"]{background:rgba(74,79,154,.85)!important;}}\";try{var sh=new CSSStyleSheet();sh.replaceSync(css);document.adoptedStyleSheets=document.adoptedStyleSheets.concat([sh]);return window.__epicroCss='adopted';}catch(e){}try{var ss=document.styleSheets;for(var i=0;i<ss.length;i++){try{ss[i].insertRule(css,ss[i].cssRules.length);return window.__epicroCss='insert';}catch(e){}}}catch(e){}try{var st=document.createElement('style');st.textContent=css;(document.head||document.documentElement).appendChild(st);return window.__epicroCss='style';}catch(e){}return 'fail';})()";

    /** 가로 자판 배치 (0 전체 폭 · 1 영상 폭 · 2 양옆 분할): 원격 중 0.3초마다 영상 위치에 맞춰 자판 위치 조정 */
    private static final String JS_KBD_LOOP = "(function(){if(window.__epKbdLoop)return;window.__epKbdLoop=1;var mq=matchMedia('(orientation: landscape) and (max-height: 600px)');function rows(k,f){var r=k.querySelectorAll('.kbd-row');for(var i=0;i<r.length;i++){var c=r[i].children,mid=Math.ceil(c.length/2);for(var j=0;j<c.length;j++)f(c[j],j===mid);}}function clear(k){if(!k.__epSig)return;k.__epSig='';k.style.left='';k.style.right='';k.style.width='';rows(k,function(e){e.style.marginLeft='';});}function tick(){setTimeout(tick,(window.__epBg||!document.querySelector('.viewer'))?1500:300);if(window.__epBg)return;var k=document.querySelector('.viewer-kbd');if(!k)return;var m=window.__epKbdMode|0;if(m===0||k.hidden||k.classList.contains('game')||!mq.matches){clear(k);return;}var st=document.querySelector('.viewer-stage');if(!st)return;var a=st.parentElement.getBoundingClientRect(),x=a.left+st.offsetLeft,w=st.offsetWidth,n=k.querySelectorAll('.kbd-row > *').length,sig=m+'|'+x+'|'+w+'|'+n;if(k.__epSig===sig)return;k.__epSig=sig;if(m===1){k.style.left=x+'px';k.style.right='auto';k.style.width=w+'px';rows(k,function(e){e.style.marginLeft='';});}else{k.style.left='';k.style.right='';k.style.width='';rows(k,function(e,mid){e.style.marginLeft=mid?(w+'px'):'';});}}tick();})()";
    private static final String[] KBD_LAYOUTS = {"전체 폭 (영상 위에 겹침)", "영상 폭에 맞춤", "양옆 빈 공간으로 나눔"};

    private int kbdLayout() { return getSharedPreferences(PREFS, MODE_PRIVATE).getInt("kbd_layout", 0); }

    /** 천지인 자판 스크립트 (assets/cji.js) */
    private String cjiScript;
    // ---- 원격 화질 자동 조절: 모바일 데이터면 일반화질까지, 백그라운드면 저화질 (cji.js 가 사이트에 보냄) ----
    private boolean onCell = false;          // 화질에 쓰는 값 (안정된 뒤에만 바뀜)
    private Boolean netFirst = null;         // 처음 받은 망은 바로 적용
    private boolean pendingCell = false;
    private ConnectivityManager.NetworkCallback qualityNetCb;
    // 와이파이가 잠깐 끊겼다 붙는 것(몇 초)에는 화질을 안 바꿈: 모바일·와이파이 둘 다 5초 그대로일 때 적용
    private static final long CELL_STABLE_MS = 5_000L, WIFI_STABLE_MS = 5_000L;
    private final Runnable applyNet = () -> { if (onCell != pendingCell) { onCell = pendingCell; pushQualityState(); scheduleBgEnd(); } };

    private void pushQualityState() {
        if (web == null) return;
        web.evaluateJavascript("window.__epNet='" + (onCell ? "cell" : "wifi") + "';window.__epBg=" + inBackground
                + ";try{window.__epQ&&window.__epQ()}catch(e){}", null);
    }

    private void watchNetwork() {
        if (qualityNetCb != null) return; // 웹 화면을 다시 만들어도 한 번만 등록
        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        if (cm == null || Build.VERSION.SDK_INT < 24) return;
        qualityNetCb = new ConnectivityManager.NetworkCallback() {
            @Override public void onLost(android.net.Network n) { handler.post(() -> netOk = false); }

            @Override public void onCapabilitiesChanged(android.net.Network n, android.net.NetworkCapabilities c) {
                boolean ok = c.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED);
                handler.post(() -> {
                    if (ok && !netOk && offlineView != null) { handler.removeCallbacks(offlineRetry); handler.postDelayed(offlineRetry, 800); } // 인터넷이 다시 됨 → 바로 불러옴
                    netOk = ok;
                });
                // 돈 드는 망 = 휴대폰 통신망(LTE/5G) 또는 요금이 나가는 와이파이(다른 폰 핫스팟·와이파이 에그 등)
                boolean cell = c.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR)
                        || !c.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED);
                handler.post(() -> {
                    if (netFirst == null) { netFirst = cell; pendingCell = cell; onCell = cell; pushQualityState(); return; }
                    if (cell == pendingCell) return;
                    pendingCell = cell;
                    handler.removeCallbacks(applyNet);
                    if (cell != onCell) handler.postDelayed(applyNet, cell ? CELL_STABLE_MS : WIFI_STABLE_MS);
                });
            }
        };
        try { cm.registerDefaultNetworkCallback(qualityNetCb); } catch (Exception ignored) { qualityNetCb = null; }
    }

    // ---- 못 불러왔을 때 (인터넷 없음·사이트 멈춤): 웹 엔진의 오류 화면 대신 안내를 덮고, 다시 되면 저절로 불러옴 ----
    private android.view.View offlineView;
    private android.widget.TextView offlineTitle, offlineText;
    private boolean netOk = false;
    // 오류 화면도 "다 불러옴"으로 (느리면 한참 뒤에, 두 번도) 오므로 실패를 기억해 둠. 새로 부르기 시작하면 지움
    // 서버 오류(5xx)는 시작보다 먼저 올 수 있어 따로: 그 화면이 다 불러와질 때 지움
    private boolean loadFailed = false, serverFailed = false;
    private static final long OFFLINE_RETRY_MS = 20_000L;

    private final Runnable offlineRetry = new Runnable() {
        @Override public void run() {
            handler.removeCallbacks(this);
            if (offlineView == null || web == null || inBackground) return; // 안 보는 동안은 쉼 (돌아오면 바로 다시)
            tlog("다시 부름");
            offlineText.setText("다시 불러오는 중이에요…");
            web.reload();
            handler.postDelayed(this, 60_000L); // 답이 없을 때 대비 (실패하면 showOffline 이 20초 뒤로 다시 잡음)
        }
    };

    private static void tlog(String s) { if (BuildConfig.SELFTEST) android.util.Log.i("epicro", "SELFTEST LOAD " + s); }

    private void showOffline() {
        if (!alive()) return;
        tlog("실패 → 안내");
        handler.removeCallbacks(offlineRetry);
        handler.postDelayed(offlineRetry, OFFLINE_RETRY_MS);
        if (offlineView == null) {
            float dp = getResources().getDisplayMetrics().density;
            android.widget.LinearLayout box = new android.widget.LinearLayout(this);
            box.setOrientation(android.widget.LinearLayout.VERTICAL);
            box.setGravity(android.view.Gravity.CENTER);
            box.setBackgroundColor(0xFFFFFFFF);
            box.setClickable(true); // 뒤의 오류 화면이 눌리지 않게
            int pad = (int) (28 * dp);
            box.setPadding(pad, pad, pad, pad);
            offlineTitle = new android.widget.TextView(this);
            offlineTitle.setTextSize(19);
            offlineTitle.setTextColor(0xFF222222);
            offlineTitle.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            offlineTitle.setGravity(android.view.Gravity.CENTER);
            offlineText = new android.widget.TextView(this);
            offlineText.setTextSize(15);
            offlineText.setTextColor(0xFF666666);
            offlineText.setGravity(android.view.Gravity.CENTER);
            offlineText.setPadding(0, (int) (10 * dp), 0, (int) (20 * dp));
            android.widget.Button again = new android.widget.Button(this);
            again.setText("다시 시도");
            again.setOnClickListener(v -> offlineRetry.run());
            box.addView(offlineTitle);
            box.addView(offlineText);
            box.addView(again, new android.widget.LinearLayout.LayoutParams(-2, -2));
            addContentView(box, new android.view.ViewGroup.LayoutParams(-1, -1));
            offlineView = box;
        }
        if (hasInternet()) {
            offlineTitle.setText("epicro 사이트에 연결할 수 없어요");
            offlineText.setText("사이트가 잠시 멈췄거나 연결이 불안정해요.\n20초마다 저절로 다시 불러와요.");
        } else {
            offlineTitle.setText("인터넷에 연결되어 있지 않아요");
            offlineText.setText("와이파이나 모바일 데이터를 확인해 주세요.\n연결되면 저절로 다시 불러와요.");
        }
    }

    private void hideOffline() {
        if (offlineView == null) return;
        tlog("안내 치움");
        handler.removeCallbacks(offlineRetry);
        if (offlineView.getParent() instanceof android.view.ViewGroup) ((android.view.ViewGroup) offlineView.getParent()).removeView(offlineView);
        offlineView = null;
    }

    private boolean hasInternet() {
        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        android.net.NetworkCapabilities c = cm == null ? null : cm.getNetworkCapabilities(cm.getActiveNetwork());
        return c != null && c.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED);
    }

    private void applyCji() {
        if (web == null) return;
        if (cjiScript == null) {
            try (java.io.InputStream in = getAssets().open("cji.js")) {
                java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[8192]; int n;
                while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
                cjiScript = b.toString("UTF-8");
            } catch (Exception e) { cjiScript = ""; }
        }
        if (!cjiScript.isEmpty()) web.evaluateJavascript(cjiScript, null);
        pushQualityState();
    }

    private void applyKbdLayout() {
        if (web == null) return;
        web.evaluateJavascript("window.__epKbdMode=" + kbdLayout() + ";" + JS_KBD_LOOP, null);
    }

    private static final String JS_RESUME_VIDEO =
            "document.querySelectorAll('video').forEach(function(v){if(v.paused&&v.srcObject){v.play().catch(function(){});}})";

    private WebView web;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean remoteOn = false;
    private boolean inBackground = false;
    /** 화면에 떠 있는지 (이때 온 푸시 알림은 '본 것'으로) */
    static volatile boolean visible = false;
    private long lastKick; // epicro 밖 주소를 브라우저로 넘긴 때 (반복 막기)
    /** 이 앱이 만든 intent 표시 (위젯 원격 시작 등). 다른 앱이 흉내 내지 못하게 */
    static final String EXTRA_TOKEN = "ep_token";

    static String token(Context c) {
        SharedPreferences p = c.getSharedPreferences(PREFS, MODE_PRIVATE);
        String t = p.getString("intent_token", null);
        if (t == null) { t = java.util.UUID.randomUUID().toString(); p.edit().putString("intent_token", t).apply(); }
        return t;
    }

    private boolean fromUs(Intent i) { return token(this).equals(i.getStringExtra(EXTRA_TOKEN)); }
    /** 알림 버튼(원격 매크로)이 지금 화면에 명령을 보낼 수 있게 */
    private static java.lang.ref.WeakReference<MainActivity> current = new java.lang.ref.WeakReference<>(null);
    private String lastMacroState = null;

    /** 원격 매크로 상태 읽기: {"k":"기기:창"(지금 보는 창),"b":보스,"l":벨트,"w":War3,"x":보스·벨트가 없는 창(창 3)} */
    private static final String JS_MACRO = "(function(){var v=typeof remoteViewer!=='undefined'?remoteViewer:null;"
            + "if(!v||!v.control)return null;var m=v.macro||{};"
            + "return JSON.stringify({k:v.__epKey||v.key||'',b:!!m.boss,l:!!m.belt,w:m.war3!==false,x:m.lite===true});})()";

    /** 원격 화면(웹)이 살아 있는지 (서비스가 원격 끝내기를 받았을 때 확인) */
    static boolean hasScreen() { MainActivity a = current.get(); return a != null && a.web != null; }

    /**
     * 사이트 원격 화면이 바뀌어 앱이 빌려 쓰는 기능이 없음 (cji.js 가 원격을 켤 때 확인).
     * 빠진 것이 바뀌었을 때만 한 번 알림 (매번 띄우지 않음). 다 있으면 기억을 지움 (나중에 또 바뀌면 다시 알림)
     */
    private void siteChanged(String miss) {
        SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        if (miss == null || miss.isEmpty()) { sp.edit().remove("site_miss").apply(); return; }
        if (miss.equals(sp.getString("site_miss", null))) return;
        sp.edit().putString("site_miss", miss).apply();
        Toast.makeText(this, "사이트가 바뀌어 일부 기능이 안 될 수 있어요: " + miss.replace(",", ", "), Toast.LENGTH_LONG).show(); // 토스트는 두 줄까지만 보임
    }

    /** 알림 버튼 → 원격 화면에 명령 (보스·벨트 시작/중지, 원격 끝내기) */
    static void remoteCommand(String cmd) {
        MainActivity a = current.get();
        if (a == null || a.web == null) return;
        a.handler.post(() -> {
            if (a.web == null) return;
            if ("end".equals(cmd)) { // 키를 먼저 떼고 0.3초 뒤 닫음 (화면의 [끝내기] 단추와 같은 viewerClose)
                final WebView w = a.web;
                w.evaluateJavascript(JS_RELEASE_KEYS, null);
                a.handler.postDelayed(() -> { if (a.web == w) w.evaluateJavascript(JS_CLOSE_REMOTE, null); }, RELEASE_GAP_MS);
                a.handler.postDelayed(() -> a.checkRemote(null), RELEASE_GAP_MS + 1500);
                return;
            }
            a.web.evaluateJavascript("(function(){var v=typeof remoteViewer!=='undefined'?remoteViewer:null;if(!v||!v.control)return;"
                    + "var m=v.macro||{};if(m.lite===true)return;viewerSend(v,{t:'epicro',cmd:'" + cmd + "',on:!m." + cmd + "});})()", null);
            a.handler.postDelayed(() -> a.checkRemote(null), 1500); // 바뀐 상태를 알림에 빨리 반영
        });
    }
    private boolean webPaused = false;
    private long bgSince = 0L;
    private static final long STALE_MS = 60_000L; // 이 이상 백그라운드였으면 복귀 시 새로고침 (짧으면 이어서 씀)
    private Updater updater;

    private final Runnable remotePoll = new Runnable() {
        @Override public void run() {
            checkRemote(null);
            handler.postDelayed(this, REMOTE_POLL_MS);
        }
    };

    /** cji.js 가 원격·매크로 상태가 바뀌었다고 알려 옴 → 바로 확인 (몰려 와도 한 번만) */
    private final Runnable remoteSignal = () -> checkRemote(null);

    /** 켜둔 채 쓰는 동안: 1시간마다 보고, 마지막 확인 뒤 6시간 지났으면 업데이트 확인 (원격 조작 중엔 창이 가리니 미룸) */
    private final Runnable updTick = new Runnable() {
        @Override public void run() {
            if (!remoteOn) updater.autoCheck(false);
            handler.postDelayed(this, 3600_000L);
        }
    };

    private final Runnable pageAlertTask = new Runnable() {
        @Override public void run() {
            reapplyPageScripts();
            handler.postDelayed(this, PAGE_ALERT_MS);
        }
    };

    private final Runnable bgAlert = () -> {
        if (inBackground && remoteOn) { endedOnCell = onCell; endRemoteIdle(); }
    };
    private boolean endedOnCell = false; // 끝낸 까닭 (알림 문구): 모바일 데이터 10분 / 30분

    /** 백그라운드 원격 자동 종료 시각을 지금 망에 맞춰 다시 잡음 (와이파이 30분, 모바일 데이터 10분. 나간 때부터 셈) */
    private void scheduleBgEnd() {
        handler.removeCallbacks(bgAlert);
        if (ending || !inBackground || !remoteOn || bgSince == 0) return;
        long left = bgSince + (onCell ? BG_END_CELL_MS : BG_END_MS) - SystemClock.elapsedRealtime();
        handler.postDelayed(bgAlert, Math.max(0, left));
    }

    private boolean ending = false; // 백그라운드 자동 종료가 진행 중 (그사이 또 시작하지 않게)

    /**
     * 원격 켠 채 백그라운드 30분(모바일 데이터 10분): 키를 모두 풀고 원격을 정상 종료 → 웹 화면 멈춤 → [다시 원격] 알림.
     * '꺼짐' 표시와 알림은 원격을 닫은 답이 온 뒤에 함 — 먼저 하면 닫히기 전 틈(0.3초)에 겹친 원격 확인이
     * "다시 켜짐"으로 보고 한 번 더 끝내 알림이 두 번 울림
     */
    private void endRemoteIdle() {
        if (web == null || ending) return;
        ending = true;
        final boolean[] done = {false};
        handler.postDelayed(() -> { // 웹 화면이 멈춰 답이 안 오면: 그래도 연결 유지(깨우기 잠금)는 끝냄
            if (done[0] || !alive()) return;
            done[0] = true;
            ending = false;
            if (!inBackground) return; // 그사이 앱으로 돌아옴
            setRemote(false);
            showRemoteEnded(null);
            enterBackgroundIdle();
        }, 5000);
        web.evaluateJavascript("(function(){var k='';try{if(typeof remoteViewer!=='undefined'&&remoteViewer)k=remoteViewer.__epKey||remoteViewer.key||'';}catch(e){}"
                + "try{window.__epReleaseKeys&&window.__epReleaseKeys();}catch(e){}return k;})()", v -> {
            final WebView w = web;
            String k = null;
            try { Object o = new org.json.JSONTokener(v).nextValue(); if (o instanceof String && ((String) o).contains(":")) k = (String) o; } catch (Exception ignored) { }
            final String key = k;
            if (w == null || done[0]) return;
            handler.postDelayed(() -> {
                if (web != w || done[0]) return;
                if (!inBackground) { done[0] = true; ending = false; return; } // 그 틈에 앱으로 돌아옴: 원격을 그대로 둠
                w.evaluateJavascript(JS_CLOSE_REMOTE, r -> { // 앞서 보낸 원격 확인의 답은 모두 이 답보다 먼저 옴
                    if (!alive() || done[0]) return;
                    done[0] = true;
                    ending = false;
                    setRemote(false);
                    if (inBackground) showRemoteEnded(key);
                    // 사이트가 끝냄을 마저 보낼 틈(1초)을 두고 웹 화면 멈춤 + 연결 유지 서비스 끔 (배터리)
                    handler.postDelayed(() -> { if (alive() && inBackground && !remoteOn) enterBackgroundIdle(); }, 1000);
                });
            }, RELEASE_GAP_MS);
        });
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setTitle("epicro 상태");
        updater = new Updater(this);
        Updater.cleanupInstalled(this); // 업데이트로 깔렸으면 받아 둔 APK 지움 (업데이트 신호를 놓쳤을 때를 대비해 켤 때도)
        current = new java.lang.ref.WeakReference<>(this);
        new Thread(() -> SecureStore.get(getSharedPreferences(PREFS, MODE_PRIVATE), KEY_JOIN)).start(); // 예전 평문 키 링크를 암호화로 옮김
        KeepAliveService.createChannels(this);
        AlertChecker.createChannel(this);
        new Thread(() -> deleteSharedPreferences("svclog")).start(); // 없앤 서비스 기록(v2 까지)이 남긴 파일 정리
        // 알림 받기는 화면이 다 뜬 뒤에 시작 (앱 켜질 때 느려지지 않게)
        handler.postDelayed(() -> { if (AlertChecker.enabled(this)) PushService.verify(this); }, 4000);
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }

        setupWebView();
        // 웹 타이머 정지는 앱 전체에 걸림: 알림 받기 서비스로 앱이 살아 있는 채 화면만 새로 열리면
        // 예전 화면이 멈춰 둔 상태가 남아 사이트가 '불러오는 중'에서 멈춤 → 새 화면은 항상 풀고 시작
        web.resumeTimers();

        if (savedInstanceState != null) {
            web.restoreState(savedInstanceState);
        } else if (hasJoinUrl()) {
            web.loadUrl(STATUS_URL);
        }
        // 화면이 다시 만들어져도(설정 바뀜 등) 안내·키 링크 창이 사라지지 않게 매번 확인
        if (!introSeen()) showIntro(true); // 처음이면 앱 안내를 읽은 뒤에 배터리·키 링크
        else if (!hasJoinUrl()) askJoinUrl();

        handler.postDelayed(remotePoll, REMOTE_POLL_MS);
        handler.postDelayed(pageAlertTask, PAGE_ALERT_MS);
        if (savedInstanceState == null) {
            updater.autoCheck(true); // 새로 켬: 업데이트 바로 확인
            if (introSeen()) askBatteryExemption(false);
            OldApp.sync(this); // 예전 앱이 남아 있으면 알림 (옮기자마자 바로), 지웠으면 알림 지움
            // 새 앱 설정(키 링크)을 마친 뒤에는 창으로도 한 번 더 안내
            if (introSeen() && hasJoinUrl()) handler.postDelayed(() -> { if (alive() && !showRegNotice(false)) offerRemoveOld(false); }, 2500);
        }
        // 폰이 메모리를 비우려고 앱을 껐다가 다시 열거나 최근 앱에서 열면, 처음 켤 때의 명령(위젯 [원격 시작] 등)이 그대로 다시 옴 → 버림
        // (새로 누른 명령은 onNewIntent 로 따로 옴)
        Intent first = getIntent();
        if (first != null && (savedInstanceState != null || (first.getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0)) {
            for (String k : new String[]{WidgetProvider.EXTRA_REMOTE, AlertChecker.EXTRA_URL, Updater.EXTRA_ASK, Updater.EXTRA_INSTALL}) first.removeExtra(k);
        }
        handleIntent(first);
    }

    private void setupWebView() {
        web = new WebView(this);
        setContentView(web);
        offlineView = null; // 화면을 새로 만들면 같이 사라짐
        watchNetwork();
        // 화면이 안 보여도 웹 엔진 우선순위를 낮추지 않음 (백그라운드에서 얼려지거나 종료되어 원격 끊김 방지)
        if (Build.VERSION.SDK_INT >= 26) web.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false); // 원격 영상
        s.setAllowFileAccess(false);      // 폰 내부 파일 접근 차단
        s.setAllowContentAccess(false);
        s.setGeolocationEnabled(false);   // 위치 정보 안 씀
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW); // https 화면에 http 내용 섞지 않음
        if (Build.VERSION.SDK_INT >= 26) s.setSafeBrowsingEnabled(true); // 구글 위험 사이트 차단

        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(web, false);

        // 사이트의 '전체 화면' 버튼 지원 (원격 영상)
        web.setWebChromeClient(new android.webkit.WebChromeClient() {
            /** 원격 화면의 [방향] 버튼 (cji.js 가 "__ep:orient:모드" 를 기록함) */
            @Override
            public boolean onConsoleMessage(android.webkit.ConsoleMessage cm) {
                String msg = cm != null ? cm.message() : null;
                if ("__ep:crd".equals(msg)) { openBackupRemote(); return true; } // 상태 화면 [백업 원격 열기]
                if (msg != null && msg.startsWith("__ep:site:")) { siteChanged(msg.substring(10)); return true; } // 사이트 원격 화면이 바뀜
                if ("__ep:rs".equals(msg)) { handler.removeCallbacks(remoteSignal); handler.post(remoteSignal); return true; } // 원격·매크로 상태 바뀜
                if (msg != null && msg.startsWith("__ep:orient:")) {
                    String m = msg.substring(12);
                    if ("auto".equals(m) || "port".equals(m) || "land".equals(m)) {
                        orientMode = m;
                        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString("orient", m).apply();
                        if (remoteOn) applyOrientation(true);
                    }
                    return true;
                }
                return super.onConsoleMessage(cm);
            }

            @Override
            public void onShowCustomView(android.view.View view, CustomViewCallback callback) {
                if (fullView != null) { callback.onCustomViewHidden(); return; }
                fullView = view;
                fullCallback = callback;
                ((android.widget.FrameLayout) getWindow().getDecorView()).addView(view,
                        new android.widget.FrameLayout.LayoutParams(-1, -1));
                updateRemoteLayout();
            }

            @Override
            public void onHideCustomView() { exitFullView(); }
        });

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                Uri u = req.getUrl();
                String h = u.getHost();
                if (h != null && (h.equals(HOST) || h.endsWith("." + HOST))) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception ignored) {}
                return true;
            }

            @Override
            public boolean onRenderProcessGone(WebView view, android.webkit.RenderProcessGoneDetail detail) {
                // 백그라운드에서 웹 엔진이 종료됨 → 새로 만들어 다시 불러옴 (앱 강제종료 방지)
                if (view != web) return true;
                WebView old = web;
                webPaused = false;
                exitFullView(); // 전체 화면 영상이 새 화면을 가린 채 남지 않게
                setRemote(false);
                setupWebView();
                web.resumeTimers(); // 정지 상태였을 수 있음 (전역 설정)
                old.destroy();
                if (hasJoinUrl()) web.loadUrl(STATUS_URL);
                if (inBackground) handler.post(() -> { if (inBackground && !remoteOn) enterBackgroundIdle(); }); // 안 보는 동안은 멈춤
                return true;
            }

            /** 화면 자체를 못 불러옴 (인터넷 없음·사이트에 안 닿음) */
            @Override
            public void onReceivedError(WebView view, android.webkit.WebResourceRequest req, android.webkit.WebResourceError err) {
                if (view == web && req.isForMainFrame() && HOST.equals(req.getUrl().getHost())) { loadFailed = true; showOffline(); }
            }

            /** 로그인 정보가 없으면 사이트가 "운영 종료" 화면(410)을 줌 → 저장된 키 링크가 있어도 키 링크 창을 띄움 */
            @Override
            public void onReceivedHttpError(WebView view, android.webkit.WebResourceRequest req, android.webkit.WebResourceResponse res) {
                if (view != web || !req.isForMainFrame() || res == null) return;
                tlog("서버 응답 " + res.getStatusCode());
                if (res.getStatusCode() >= 500 && HOST.equals(req.getUrl().getHost())) { serverFailed = true; showOffline(); return; } // 사이트 서버가 멈춤
                if (res.getStatusCode() != 410 && res.getStatusCode() != 401) return;
                if (!HOST.equals(req.getUrl().getHost())) return;
                if (BuildConfig.SELFTEST && getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("test_loggedin", false)) return;
                String path = req.getUrl().getPath();
                boolean badLink = path != null && path.startsWith("/join/"); // 방금 넣은 키 링크가 안 됨
                handler.post(() -> {
                    if (!alive()) return;
                    if (badLink) Toast.makeText(MainActivity.this, "이 키 링크로는 들어갈 수 없어요. 새 링크인지 확인해 주세요", Toast.LENGTH_LONG).show();
                    askJoinUrl();
                });
            }

            /** 어떤 경로로든(리다이렉트 등) epicro 밖 주소가 앱 안에서 열리면 멈추고 브라우저로 넘김 */
            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                tlog("시작 " + url);
                if (view == web) loadFailed = false;
                Uri u = url != null ? Uri.parse(url) : null;
                String h = u != null ? u.getHost() : null;
                boolean ours = "about:blank".equals(url) || (h != null && "https".equals(u.getScheme()) && (h.equals(HOST) || h.endsWith("." + HOST)));
                if (ours) return;
                view.stopLoading();
                long now = SystemClock.elapsedRealtime();
                boolean looping = now - lastKick < 10_000; // 상태 화면이 다시 밖으로 넘어감 (로그인 만료 등) → 반복하지 않음
                lastKick = now;
                if (looping) {
                    view.loadUrl("about:blank");
                    Toast.makeText(MainActivity.this, "사이트가 다른 주소로 넘어가 멈췄습니다. 메뉴의 [다시 로그인]을 눌러 주세요", Toast.LENGTH_LONG).show();
                    return;
                }
                if (u != null && ("https".equals(u.getScheme()) || "http".equals(u.getScheme())))
                    try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception ignored) { }
                if (hasJoinUrl()) view.loadUrl(STATUS_URL);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                tlog("끝 " + url + " 진행 " + view.getProgress());
                CookieManager.getInstance().flush();
                if (view == web) {
                    if (!loadFailed && !serverFailed) hideOffline(); // 제대로 불러옴
                    serverFailed = false;
                }
                view.evaluateJavascript(JS_APP_CSS, null);
                applyKbdLayout();
                applyCji();
                if (url != null && (url.equals("https://epicro.kr/") || url.equals("https://epicro.kr/#home"))
                        && hasJoinUrl()) {
                    view.loadUrl(STATUS_URL);
                    // 키 링크로 로그인한 직후일 수 있음: 알림 등록 확인 (로그아웃 뒤 다시 로그인했으면 바로 등록)
                    if (AlertChecker.enabled(MainActivity.this)) PushService.verify(MainActivity.this);
                }
            }
        });
    }

    private boolean alertDialogShown = false;

    // ---- 원격 중 최적화 ----
    private android.view.View fullView;
    private android.webkit.WebChromeClient.CustomViewCallback fullCallback;
    private android.net.wifi.WifiManager.WifiLock lowLatencyLock;
    private boolean tuned = false;

    private void setRemote(boolean on) {
        remoteOn = on;
        applyRemoteTuning(on);
    }

    /** 원격 중에만: 와이파이 저지연 · 화면 꺼짐 방지 · 최고 주사율 */
    /** 원격 화면 방향: 자동(기울기 따라) / 세로 고정 / 가로 고정. 원격이 아니면 폰 설정대로 */
    private String orientMode = null;

    private void applyOrientation(boolean remote) {
        if (orientMode == null) orientMode = getSharedPreferences(PREFS, MODE_PRIVATE).getString("orient", "auto");
        int o = !remote ? android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                : "port".equals(orientMode) ? android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                : "land".equals(orientMode) ? android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE // 가로 두 방향만
                : android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR;
        if (getRequestedOrientation() != o) setRequestedOrientation(o);
    }

    private void applyRemoteTuning(boolean on) {
        if (on == tuned) return;
        tuned = on;
        android.view.Window w = getWindow();
        // 2. 화면 꺼짐 방지
        if (on) w.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else w.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        // 1. 와이파이 저지연 (폰 와이파이 절전에 의한 지연·손실 감소, 앱을 보고 있을 때 적용)
        try {
            if (on) {
                if (lowLatencyLock == null) {
                    android.net.wifi.WifiManager wm = (android.net.wifi.WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
                    int mode = Build.VERSION.SDK_INT >= 29
                            ? android.net.wifi.WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                            : android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF;
                    lowLatencyLock = wm.createWifiLock(mode, "epicro:remote");
                    lowLatencyLock.setReferenceCounted(false);
                }
                lowLatencyLock.acquire();
            } else if (lowLatencyLock != null && lowLatencyLock.isHeld()) {
                lowLatencyLock.release();
            }
        } catch (Exception ignored) { }
        // 4. 최고 주사율 요청 (삼성 가변 주사율이 낮추지 않게)
        try {
            android.view.WindowManager.LayoutParams lp = w.getAttributes();
            if (on && Build.VERSION.SDK_INT >= 23) {
                android.view.Display d = getWindowManager().getDefaultDisplay();
                android.view.Display.Mode cur = d.getMode(), best = cur;
                for (android.view.Display.Mode m : d.getSupportedModes()) {
                    if (m.getPhysicalWidth() == cur.getPhysicalWidth() && m.getPhysicalHeight() == cur.getPhysicalHeight()
                            && m.getRefreshRate() > best.getRefreshRate()) best = m;
                }
                lp.preferredDisplayModeId = best.getModeId();
            } else if (Build.VERSION.SDK_INT >= 23) {
                lp.preferredDisplayModeId = 0;
            }
            w.setAttributes(lp);
        } catch (Exception ignored) { }
        // 5. 원격 중: 폰을 돌리는 대로 가로·세로 (자동 회전이 꺼져 있어도), 끝나면 원래대로
        applyOrientation(on);
        // 흰 띠 방지: 원격 중 내비게이션 바를 검은색으로
        if (Build.VERSION.SDK_INT >= 21) {
            if (on) { origNavColor = w.getNavigationBarColor(); w.setNavigationBarColor(android.graphics.Color.BLACK); }
            else if (origNavColor != null) w.setNavigationBarColor(origNavColor);
        }
        if (!on && fullView != null) exitFullView();
        updateRemoteLayout();
    }

    private Integer origNavColor;

    /** 전체 화면이거나, 원격 중 가로이면 상단 바·시스템 바 숨김 (세로로 돌리면 다시 보임) */
    private void updateRemoteLayout() {
        boolean land = getResources().getConfiguration().orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        setFullScreenBars(fullView != null || (remoteOn && land));
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        updateRemoteLayout();
    }

    private void exitFullView() {
        if (fullView == null) return;
        ((android.widget.FrameLayout) getWindow().getDecorView()).removeView(fullView);
        fullView = null;
        updateRemoteLayout();
        if (fullCallback != null) { try { fullCallback.onCustomViewHidden(); } catch (Exception ignored) { } }
        fullCallback = null;
    }

    /** 상태 표시줄·내비게이션 바·상단 바 숨김 (아래에서 쓸어올리면 잠깐 보임) */
    private void setFullScreenBars(boolean on) {
        android.view.View d = getWindow().getDecorView();
        if (Build.VERSION.SDK_INT >= 30) {
            android.view.WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) {
                if (on) {
                    c.hide(android.view.WindowInsets.Type.systemBars());
                    c.setSystemBarsBehavior(android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                } else c.show(android.view.WindowInsets.Type.systemBars());
            }
        } else {
            d.setSystemUiVisibility(on
                    ? android.view.View.SYSTEM_UI_FLAG_FULLSCREEN | android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                      | android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    : 0);
        }
        if (getActionBar() != null) { if (on) getActionBar().hide(); else getActionBar().show(); }
    }

    /** 사이트가 화면을 다시 그려도 앱 스타일·자판이 붙어 있게 (10초마다) */
    private void reapplyPageScripts() {
        if (web == null || webPaused) return;
        // 셋 다 붙어 있는지만 물어보고, 빠졌을 때만 다시 보냄 (천지인 스크립트는 그것이 빠졌을 때만)
        web.evaluateJavascript("window.__epKbdMode=" + kbdLayout() + ";!!(window.__epicroCss&&window.__epKbdLoop&&window.__epCji)", ok -> {
            if ("true".equals(ok) || web == null || webPaused) return;
            if (BuildConfig.SELFTEST) android.util.Log.i("epicro", "SELFTEST REAPPLY");
            web.evaluateJavascript(JS_APP_CSS + ";" + JS_KBD_LOOP + ";!!window.__epCji", v -> { if (!"true".equals(v)) applyCji(); });
        });
    }

    /** 앱을 열 때: 안 보는 동안 온(못 본) 알림 띄우기 */
    private void checkAlertsOnResume() {
        if (!AlertChecker.enabled(this)) return;
        final AlertChecker ac = new AlertChecker(this);
        handler.post(() -> {
                if (isFinishing() || inBackground || alertDialogShown) return;
                java.util.List<String> lines = ac.logLines(true, true);
                if (lines.isEmpty()) return;
                alertDialogShown = true;
                new AlertDialog.Builder(this)
                        .setTitle("못 본 알림 " + lines.size() + "개")
                        .setMessage(android.text.TextUtils.join("\n\n", lines))
                        .setPositiveButton("확인", null)
                        .setNeutralButton("전체 기록", (d, w) -> showAlertLog())
                        .setOnDismissListener(d -> alertDialogShown = false)
                        .show();
        });
    }

    private void showAlertLog() {
        AlertChecker ac = new AlertChecker(this);
        java.util.List<String> lines = ac.logLines(false, true);
        new AlertDialog.Builder(this)
                .setTitle("알림 기록")
                .setMessage((lines.isEmpty() ? "아직 알림이 없습니다." : android.text.TextUtils.join("\n\n", lines)))
                .setPositiveButton("닫기", null)
                .setNegativeButton("기록 지우기", (d, w) -> ac.clearLog())
                .show();
    }

    /** 백업 원격: epicro 원격이 안 될 때 크롬 원격 데스크톱으로 PC 화면 전체를 봄 (없으면 Play 스토어 설치 화면) */
    private static final String CRD_PKG = "com.google.chromeremotedesktop";

    private void openBackupRemote() {
        Intent i = getPackageManager().getLaunchIntentForPackage(CRD_PKG);
        if (i != null) {
            try { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return; } catch (Exception ignored) { }
        }
        Toast.makeText(this, "크롬 원격 데스크톱을 설치해 주세요 (PC 에도 설치·PIN 설정 필요)", Toast.LENGTH_LONG).show();
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + CRD_PKG)));
        } catch (Exception e) {
            try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=" + CRD_PKG))); } catch (Exception ignored) { }
        }
    }

    private boolean batteryUnrestricted() {
        if (Build.VERSION.SDK_INT < 23) return true;
        android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
        return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
    }

    /** 배터리 최적화 제외 요청 (원격 중 백그라운드 통신·알림이 끊기지 않게). 처음 한 번만 자동으로 물음, 메뉴에서는 언제든 */
    private void askBatteryExemption(boolean fromMenu) {
        if (batteryUnrestricted()) {
            if (fromMenu) Toast.makeText(this, "이미 배터리 최적화에서 제외되어 있습니다", Toast.LENGTH_SHORT).show();
            return;
        }
        SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
        if (!fromMenu && p.getBoolean("battery_asked", false)) return;
        p.edit().putBoolean("battery_asked", true).apply();
        try {
            startActivity(new Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception e) { openBatterySettings(); }
    }

    private void openBatterySettings() {
        try {
            startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception e) {
            try { startActivity(new Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)); } catch (Exception ignored) { }
        }
    }

    /** 원격 상태 확인. 바뀌면 백그라운드 처리도 맞춰 바꿈 */
    private void checkRemote(Runnable after) {
        if (web == null || webPaused) { if (after != null) after.run(); return; }
        web.evaluateJavascript(JS_REMOTE, v -> {
            boolean on = "true".equals(v);
            boolean changed = on != remoteOn;
            setRemote(on);
            if (changed && inBackground) {
                if (on) enterBackgroundRemote(); else enterBackgroundIdle();
            }
            if (on && inBackground) updateMacroNotification();
            if (after != null) after.run();
        });
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleIntent(intent);
    }

    private void handleIntent(Intent i) {
        if (i == null) return;
        if (BuildConfig.SELFTEST) android.util.Log.i("epicro", "SELFTEST INTENT remote=" + i.getStringExtra(WidgetProvider.EXTRA_REMOTE) + " history=" + ((i.getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0));
        // 알림을 눌러 들어옴 → 그 알림의 사이트 화면으로 (원격 중이면 원격은 그대로 둠)
        String url = i.getStringExtra(AlertChecker.EXTRA_URL);
        if (url != null && web != null && !remoteOn && hasJoinUrl() && safePath(url) && fromUs(i)) web.loadUrl("https://epicro.kr" + url);
        i.removeExtra(AlertChecker.EXTRA_URL);
        // 시험용: 위젯 모양 미리보기 (시험 빌드에만 있음, 배포 앱에는 이 코드가 없음)
        if (BuildConfig.SELFTEST && i.getBooleanExtra("widget_preview", false)) {
            i.removeExtra("widget_preview");
            showWidgetPreview();
            PushClient.selfTest(this); // 시험: 줄인 빌드에서 OkHttp(HTTP·WebSocket) 동작 확인
            android.util.Log.i("epicro", "SELFTEST LABEL " + PushClient.label(this)); // 시험: 알림 등록 이름 (이 폰 표시 4글자)
            handler.postDelayed(() -> showRemoteEnded("dev1:0"), 1500); // 시험: 원격 끝냄 알림 (다시 원격). 화면이 뜰 때 지우는 것 뒤에
            // 시험: 보안 저장소 암호화·풀기·평문 옮기기 확인 (로그로)
            try {
                SharedPreferences t = getSharedPreferences("selftest", MODE_PRIVATE);
                t.edit().putString("plain", "https://epicro.kr/join/test").apply();
                String a1 = SecureStore.get(t, "plain");
                boolean moved = t.getString("plain", "").startsWith("enc1:");
                String a2 = SecureStore.get(t, "plain");
                android.util.Log.i("epicro", "SECURESTORE " + ("https://epicro.kr/join/test".equals(a1) && moved && a1.equals(a2) ? "OK" : "FAIL " + a1 + " " + moved + " " + a2));
                t.edit().clear().apply();
            } catch (Exception e) { android.util.Log.i("epicro", "SECURESTORE FAIL " + e); }
        }
        if (BuildConfig.SELFTEST && i.getBooleanExtra("update_preview", false)) { i.removeExtra("update_preview"); updater.previewForTest(); }
        if (BuildConfig.SELFTEST && i.hasExtra("site_preview")) { String m = i.getStringExtra("site_preview"); i.removeExtra("site_preview"); siteChanged(m); }
        if (BuildConfig.SELFTEST && i.hasExtra("upddl_url")) { String u = i.getStringExtra("upddl_url"); int c = i.getIntExtra("upddl_code", 0); i.removeExtra("upddl_url"); updater.downloadForTest(u, c); }
        if (BuildConfig.SELFTEST && i.getBooleanExtra("old_preview", false)) { i.removeExtra("old_preview"); offerRemoveOld(true); }
        if (BuildConfig.SELFTEST && i.getBooleanExtra("obtrm_preview", false)) { i.removeExtra("obtrm_preview"); updater.askRemoveObtainium(true); }
        if (BuildConfig.SELFTEST && i.hasExtra("endremote_preview")) { int k = i.getIntExtra("endremote_preview", 0); i.removeExtra("endremote_preview"); showEndRemoteDialog(k, () -> { }); }
        if (BuildConfig.SELFTEST && i.hasExtra("waiting_preview")) { boolean old = i.getBooleanExtra("waiting_preview", false); i.removeExtra("waiting_preview"); updater.waitingForTest(old); }
        if (BuildConfig.SELFTEST && i.getBooleanExtra("verify_preview", false)) { // 시험: 로그인 전 확인이 실패한 뒤, 곧 다시 확인하면 실제로 다시 확인하는지
            i.removeExtra("verify_preview");
            for (int t = 7000; t <= 11000; t += 4000) handler.postDelayed(() -> { android.util.Log.i("epicro", "SELFTEST VERIFY ask"); PushService.verify(this); }, t);
        }
        if (BuildConfig.SELFTEST && i.getBooleanExtra("setup_preview", false)) { // 시험: 이미 쓰던 사람처럼 (안내 읽음 + 키 링크 있음)
            i.removeExtra("setup_preview");
            SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
            sp.edit().putInt("intro_ver", INTRO_VER).putBoolean("battery_asked", true).putLong("old_asked", System.currentTimeMillis()).remove("reg_notice").putBoolean("test_loggedin", !i.getBooleanExtra("test_out", false)).commit();
            SecureStore.put(sp, KEY_JOIN, "https://epicro.kr/join/test");
            android.util.Log.i("epicro", "SELFTEST SETUP token=" + token(this));
        }
        if (BuildConfig.SELFTEST && i.hasExtra("toggle_preview")) { // 시험: 알림을 껐다가 바로 다시 켬
            PushService.testOldStop = i.getBooleanExtra("toggle_preview", false); i.removeExtra("toggle_preview");
            SharedPreferences ap = getSharedPreferences(AlertChecker.PREFS, MODE_PRIVATE);
            ap.edit().putBoolean("enabled", false).apply(); PushService.disable(this);
            ap.edit().putBoolean("enabled", true).apply(); PushService.verify(this);
        }
        if (BuildConfig.SELFTEST && i.getBooleanExtra("logout_remote", false)) { // 시험: 원격 중에 로그아웃을 누름
            i.removeExtra("logout_remote");
            handler.postDelayed(() -> { remoteOn = true; askLogout(); }, 2000); // 화면이 다시 뜨며 원격 상태를 확인한 뒤에
            handler.postDelayed(() -> android.util.Log.i("epicro", "SELFTEST LOGOUT REMOTE remoteOn=" + remoteOn), 7000);
        }
        if (BuildConfig.SELFTEST && i.getBooleanExtra("intro_preview", false)) { i.removeExtra("intro_preview"); showIntro(false); }
        if (BuildConfig.SELFTEST && i.getBooleanExtra("logout_preview", false)) { i.removeExtra("logout_preview"); 
            PushClient.testOld410 = i.getBooleanExtra("logout_old", false);
            try { // 시험: 진짜 푸시 서버에서 주소를 받아 사이트 등록까지 가게
                getSharedPreferences("webpush", MODE_PRIVATE).edit().putString("vapid", WebPushCrypto.b64u(WebPushCrypto.raw(WebPushCrypto.newKeys().getPublic()))).apply();
            } catch (Exception e) { android.util.Log.i("epicro", "SELFTEST vapid " + e); }
            new Thread(() -> { try { String c = new PushClient(this).get("/api/devices")[0]; android.util.Log.i("epicro", "SELFTEST WIDGET code=" + c + " loggedOut=" + PushClient.loggedOut(c)); } catch (Exception e) { android.util.Log.i("epicro", "SELFTEST WIDGET " + e); } }).start();
            web.evaluateJavascript("window.__mark=1", null); // 시험: 로그아웃 뒤 화면을 새로 불러왔으면 이 표시가 사라짐
            logout(false);
            handler.postDelayed(() -> web.evaluateJavascript("''+window.__mark+' '+location.href", r -> android.util.Log.i("epicro", "SELFTEST LOGOUT mark=" + r)), 9000); }
        if (BuildConfig.SELFTEST && i.getBooleanExtra("pane_preview", false)) { i.removeExtra("pane_preview"); paneTest(); }
        if (BuildConfig.SELFTEST && i.getBooleanExtra("bgend_preview", false)) { i.removeExtra("bgend_preview"); bgEndTest(); }
        if (BuildConfig.SELFTEST && i.getBooleanExtra("updnoti_preview", false)) {
            i.removeExtra("updnoti_preview");
            java.util.TreeMap<Integer, String> m = new java.util.TreeMap<>(java.util.Collections.reverseOrder());
            m.put(BuildConfig.VERSION_CODE + 1, "## 시험\n- 새 버전 알림 모양 확인용\n- 두 번째 항목");
            Updater.notice(this, BuildConfig.VERSION_CODE + 1, "https://github.com/" + Updater.REPO, Updater.changes(m));
            android.content.Context app = getApplicationContext();
            new Thread(() -> { try { Updater.fetch(app); Updater.fetch(app); } catch (Exception e) { android.util.Log.i("epicro", "SELFTEST releases fail " + e); } }).start();
        }
        // "새 버전" 알림 → 업데이트 창 (확인 중이면 그 확인이 창을 띄움)
        if (i.getBooleanExtra(Updater.EXTRA_ASK, false) && updater != null) { i.removeExtra(Updater.EXTRA_ASK); updater.check(true); }
        // 업데이트 "받기 완료 · 눌러서 설치" 알림 → 다운로드 목록 (실패면 크롬)
        if (i.hasExtra(Updater.EXTRA_INSTALL) && updater != null) {
            String name = i.getStringExtra(Updater.EXTRA_INSTALL), u = i.getStringExtra(Updater.EXTRA_URL);
            i.removeExtra(Updater.EXTRA_INSTALL);
            Updater.cancelNotice(this);
            updater.openDownloaded(name, u);
        }
        // 위젯 [원격 시작]
        String key = i.getStringExtra(WidgetProvider.EXTRA_REMOTE);
        if (key != null && web != null && hasJoinUrl() && fromUs(i)) startRemoteFromWidget(key);
        i.removeExtra(WidgetProvider.EXTRA_REMOTE);
    }

    /** 알림이 준 이동 주소가 epicro.kr 안의 경로인지 ("/#status" 등). 다른 사이트로 새지 않게 */
    private static boolean safePath(String path) {
        if (!path.startsWith("/") || path.startsWith("//") || path.contains("\\") || path.contains("@")) return false;
        Uri u = Uri.parse("https://epicro.kr" + path);
        return "epicro.kr".equals(u.getHost());
    }

    /** 화면이 아직 살아 있는지 (작업 스레드·웹 답이 늦게 돌아왔을 때 확인) */
    private boolean alive() { return web != null && !isFinishing() && !isDestroyed(); }

    // ---- 예전 앱 (v56 까지 kr.ckj.epicro): 이름이 바뀌어 새 앱으로 깔림 → 둘 다 있으면 알림이 두 번 옴 (OldApp) ----
    /** 예전 앱이 남아 있으면 지우러 가기 (하루에 한 번까지, 지우면 안 뜸) */
    private void offerRemoveOld(boolean force) {
        if (!OldApp.installed(this)) return;
        SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
        long now = System.currentTimeMillis();
        if (!force && now - p.getLong("old_asked", 0) < 24 * 3600_000L) return;
        p.edit().putLong("old_asked", now).apply();
        new AlertDialog.Builder(this)
                .setTitle("예전 epicro 상태 앱이 남아 있어요")
                .setMessage("앱 이름(패키지)이 바뀌어 새 앱으로 깔렸어요. 예전 앱이 같이 있으면 알림이 두 번 오고 배터리도 더 써요.\n\n"
                        + "다음 화면에서 [삭제]를 눌러 주세요. 예전 앱은 안드로이드 기본 아이콘인 쪽이에요.")
                .setPositiveButton("예전 앱 지우러 가기", (d, w) -> {
                    try { startActivity(OldApp.uninstallScreen()); }
                    catch (Exception e) { Toast.makeText(this, "설정 > 애플리케이션에서 예전 epicro 상태를 지워 주세요", Toast.LENGTH_LONG).show(); }
                })
                .setNegativeButton("나중에", null)
                .show();
    }

    /** 로그아웃: 키 링크를 남길지 물음 (남기면 다음에 [열기]만 누르면 되고, 지우면 링크를 새로 붙여 넣어야 함) */
    private void askLogout() {
        new AlertDialog.Builder(this)
                .setTitle("로그아웃할까요?")
                .setMessage("로그인 정보와 알림 등록을 지워요. 키 링크는 남아 있어서 다음에 [열기]만 누르면 돼요.\n\n"
                        + "키 링크도 지우면 다시 들어올 때 링크를 새로 붙여 넣어야 해요. 링크를 따로 적어 뒀을 때만 지우세요."
                        + (remoteOn ? "\n\n지금 켜져 있는 원격은 꺼져요." : ""))
                .setPositiveButton("로그아웃만", (d, w) -> endRemoteAndLogout(false))
                .setNegativeButton("취소", null)
                .setNeutralButton("키 링크도 지우기", (d, w) -> endRemoteAndLogout(true))
                .show();
    }

    /** 원격 중이면 눌린 키를 떼고 원격을 끝낸 뒤 로그아웃 ([취소]하면 원격은 그대로) */
    private void endRemoteAndLogout(boolean wipeLink) {
        if (remoteOn) endRemoteThen(() -> logout(wipeLink)); else logout(wipeLink);
    }

    private void logout(boolean wipeLink) {
        if (wipeLink) getSharedPreferences(PREFS, MODE_PRIVATE).edit().remove(KEY_JOIN).apply();
        Toast.makeText(this, "로그아웃 중…", Toast.LENGTH_SHORT).show();
        final Context app = getApplicationContext();
        new Thread(() -> {
            unsubscribeSiteNow(); // 예전 계정 알림이 계속 오지 않게 (로그인 정보가 있을 때 해야 함)
            handler.post(() -> {
                // 그사이 앱을 닫았어도 로그아웃은 끝냄 (쿠키·알림 등록), 화면 일은 화면이 살아 있을 때만
                CookieManager.getInstance().removeAllCookies(v -> {
                    CookieManager.getInstance().flush();
                    // 쿠키가 지워진 뒤에 다시 불러옴: 키 링크 창을 [닫기]로 닫아도 로그인했던 화면이 남지 않게
                    if (alive()) { web.clearCache(true); web.clearHistory(); web.reload(); } // 지나온 주소(키 링크 포함)도 비움
                });
                if (AlertChecker.enabled(app)) PushService.rotate(app); // 다시 로그인하면 새 계정으로 등록
                if (!alive()) return;
                askJoinUrl();
            });
        }).start();
    }

    // ---- 폰 등록 안내 (한 번만): 구글이 스토어 밖 앱은 등록된 폰에만 설치되게 바꿈 (Android 개발자 인증, 2027년부터) ----
    private static final String REG_CHAT = "https://open.kakao.com/o/sQeQl7Dg";

    /** 아직 안 읽었으면 띄움 (단추를 눌러야 읽은 것). 원격을 켜는 중·보는 중이면 다음에 앱을 켤 때. force = 메뉴 [폰 등록 신청] */
    private boolean showRegNotice(boolean force) {
        SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
        if (!force && (p.getBoolean("reg_notice", false) || remoteOn || pendingRemote != null
                || (joinDialog != null && joinDialog.isShowing()))) return false;
        new AlertDialog.Builder(this)
                .setTitle("폰 등록이 필요해져요")
                .setMessage("구글이 2027년부터 스토어 밖에서 받는 앱은 등록된 폰에만 설치되게 바꿔요. 한국 날짜는 아직 안 나왔어요.\n\n"
                        + "시작되면 등록 안 한 폰은 이 앱을 새로 깔거나 업데이트할 수 없게 돼요.\n\n"
                        + "아래 오픈채팅에 들어와서 사용할 닉네임으로 말 걸어 주세요. 등록 방법을 알려 드려요. 폰마다 한 번만 하면 돼요.")
                .setCancelable(force)
                .setPositiveButton("오픈채팅 열기", (d, w) -> {
                    p.edit().putBoolean("reg_notice", true).apply();
                    try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(REG_CHAT))); }
                    catch (Exception e) { Toast.makeText(this, "열 수 있는 앱이 없어요. 브라우저에서 " + REG_CHAT, Toast.LENGTH_LONG).show(); }
                })
                .setNegativeButton(force ? "닫기" : "확인했어요", (d, w) -> p.edit().putBoolean("reg_notice", true).apply())
                .show();
        return true;
    }

    private boolean hasJoinUrl() {
        return getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_JOIN, null) != null; // 있는지만 (풀 필요 없음)
    }

    private AlertDialog joinDialog;

    private void askJoinUrl() {
        if (joinDialog != null && joinDialog.isShowing()) return; // 이미 떠 있음 (로그아웃 → 화면 새로 불러옴 → 또 부름)
        final EditText input = new EditText(this);
        input.setHint("https://epicro.kr/join/...");
        input.setSingleLine(true);
        SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
        String saved = SecureStore.get(p, KEY_JOIN); // 키 링크는 암호화해 저장
        if (saved != null) input.setText(saved);

        joinDialog = new AlertDialog.Builder(this)
                .setTitle("키 링크 입력")
                .setMessage("epicro 초대 키 링크를 붙여 넣으세요. 로그인 화면이 열립니다.")
                .setView(input)
                .setCancelable(false)
                .setPositiveButton("열기", (d, w) -> {
                    joinDialog = null; // 잘못 넣었으면 다시 띄울 수 있게
                    String url = input.getText().toString().trim();
                    if (!url.startsWith("https://epicro.kr/join/")) {
                        Toast.makeText(this, "https://epicro.kr/join/ 으로 시작하는 링크가 아닙니다", Toast.LENGTH_LONG).show();
                        askJoinUrl();
                        return;
                    }
                    SecureStore.put(p, KEY_JOIN, url);
                    web.loadUrl(url);
                })
                .setNegativeButton("닫기", (d, w) -> { if (!hasJoinUrl()) finish(); })
                .show();
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        menu.add(0, 1, 0, "새로고침").setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        // 묶음별로 (사이에 구분선): 폰 등록 · 알림 · 원격 · 앱 · 계정
        menu.add(5, 17, 5, "폰 등록 신청");
        menu.add(1, 8, 10, "알림 기록");
        menu.add(1, 13, 11, "받을 알림 종류");
        menu.add(1, 9, 12, "백그라운드 알림 끄기");
        menu.add(1, 12, 13, "고정 알림 숨기기");
        menu.add(2, 10, 20, "가로 자판 배치");
        menu.add(2, 14, 21, "백업 원격 (크롬 원격 데스크톱)");
        menu.add(3, 7, 30, "배터리 최적화 제외 설정");
        menu.add(3, 6, 31, "업데이트 확인 (" + Updater.shown(BuildConfig.VERSION_CODE) + ")");
        menu.add(3, 16, 33, "앱 안내 · 약관");
        menu.add(4, 4, 40, "다시 로그인 (키 링크)");
        menu.add(4, 5, 41, "로그아웃 (쿠키 삭제)");
        if (Build.VERSION.SDK_INT >= 28) menu.setGroupDividerEnabled(true);
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        menu.findItem(9).setTitle(AlertChecker.enabled(this) ? "백그라운드 알림 끄기" : "백그라운드 알림 켜기 (즉시)");
        menu.findItem(7).setTitle(batteryUnrestricted() ? "배터리 최적화 제외 (설정됨 ✓)" : "배터리 최적화 제외 설정");
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        switch (item.getItemId()) {
            case 1: if (!confirmEndRemote(END_REFRESH, () -> web.reload())) web.reload(); return true;
            case 4: if (!confirmEndRemote(END_RELOGIN, this::askJoinUrl)) askJoinUrl(); return true;
            case 5:
                askLogout();
                return true;
            case 6: updater.check(true); return true;
            case 8: showAlertLog(); return true;
            case 12: openWaitChannelSettings(); return true;
            case 13: chooseAlertKinds(); return true;
            case 14: openBackupRemote(); return true;
            case 16: showIntro(false); return true;
            case 17: showRegNotice(true); return true;
            case 10:
                new AlertDialog.Builder(this)
                        .setTitle("가로 자판 배치 (원격 · 전체 자판)")
                        .setSingleChoiceItems(KBD_LAYOUTS, kbdLayout(), (d, w) -> {
                            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putInt("kbd_layout", w).apply();
                            applyKbdLayout();
                            d.dismiss();
                        })
                        .setNegativeButton("닫기", null)
                        .show();
                return true;
            case 9: {
                boolean on = !AlertChecker.enabled(this);
                getSharedPreferences(AlertChecker.PREFS, MODE_PRIVATE).edit().putBoolean("enabled", on).apply();
                if (on) PushService.verify(this);
                else PushService.disable(this); // 사이트 등록 해제 + 받는 주소 버림 + 종료
                Toast.makeText(this, on ? "사이트 알림을 바로 받습니다" : "백그라운드 알림을 껐습니다", Toast.LENGTH_SHORT).show();
                invalidateOptionsMenu();
                return true;
            }
            case 7:
                askBatteryExemption(true);
                return true;
        }
        return super.onOptionsItemSelected(item);
    }

    // ---- 앱 안내 (처음 한 번 + 메뉴 [앱 안내 · 약관]): 앱이 하는 일·보내는 정보·업데이트·지우기 ----
    // 안내 내용이 크게 바뀌면 번호를 올려 한 번 더 보여 줌 (2: 개인 제작 비공식 앱 표시·앱 개인정보 안내)
    private static final int INTRO_VER = 2;
    private boolean introSeen() { return getSharedPreferences(PREFS, MODE_PRIVATE).getInt("intro_ver", 0) >= INTRO_VER; }

    private static final String[][] INTRO = {
            {"\uD83D\uDC64", "개인이 만든 비공식 앱", "이에요. epicro 사이트·제작자와는 관계없어요"},
            {"\uD83D\uDCF1", "epicro.kr 화면", "을 앱으로 보여 줘요 (원격·매크로·위젯)"},
            {"\uD83D\uDD14", "알림 바로 받기", " — 백그라운드에서 연결을 유지해요. 알림창의 \"epicro 알림 받는 중\"이 그 표시 (Mozilla 공개 푸시 서버 경유). 메뉴에서 끌 수 있어요"},
            {"\uD83D\uDD12", "개인정보", "는 따로 모으지 않아요. 앱 서버가 없고, 키 링크는 폰에 암호화해 저장"},
            {"\u2B06\uFE0F", "업데이트", "는 GitHub 에서 확인 → 바뀐 점을 보고 [업데이트] → 다 받으면 열리는 다운로드 목록에서 직접 설치"},
            {"\uD83D\uDD0B", "배터리 최적화 제외", "는 원격·알림이 끊기지 않게 부탁하는 것. 폰 설정에서 언제든 되돌리기"},
            {"\uD83D\uDDD1\uFE0F", "지우기", "는 보통 앱처럼. 받아만 두고 설치 안 한 업데이트 파일은 다운로드 폴더에 남아요"},
    };

    /** first = 처음 실행 (읽으면 다시 안 뜸, 다음에 키 링크·배터리 순서로) */
    private void showIntro(boolean first) {
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder();
        for (String[] r : INTRO) {
            if (sb.length() > 0) sb.append("\n\n");
            sb.append(r[0]).append("  ");
            int st = sb.length();
            sb.append(r[1]);
            sb.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), st, sb.length(), 0);
            sb.append(r[2]);
        }
        // 폰 등록: 안내 창(한 번)을 닫은 뒤에도 신청할 곳을 찾을 수 있게
        sb.append("\n\n\uD83D\uDCDD  ");
        int rs = sb.length();
        sb.append("폰 등록");
        sb.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), rs, sb.length(), 0);
        sb.append("이 곧 필요해져요. 시작되면 등록 안 한 폰은 새로 깔거나 업데이트할 수 없어요 (한국 날짜 미정) → ");
        link(sb, "오픈채팅에서 신청", REG_CHAT);
        // 문서는 글자를 누르면 브라우저로 (앱 화면은 그대로). 이 앱 것과 사이트 것을 나눠 표시
        sb.append("\n\n\uD83D\uDCC4  ");
        link(sb, "이 앱 개인정보 안내", "https://github.com/" + Updater.REPO + "/blob/main/PRIVACY.md");
        sb.append("\n\uD83C\uDF10  사이트 "); // 한 줄에 들어가게 (위 줄에 epicro 사이트라고 씀)
        link(sb, "이용약관", "https://epicro.kr/terms.html");
        sb.append(" · ");
        link(sb, "개인정보처리방침", "https://epicro.kr/privacy.html");
        AlertDialog d = new AlertDialog.Builder(this)
                .setTitle(first ? "epicro 상태 앱은 이렇게 동작해요" : "앱 안내")
                .setMessage(sb)
                .setCancelable(!first)
                .setPositiveButton(first ? "확인했어요" : "닫기", (dd, w) -> {
                    if (!first) return;
                    // 읽었으면 다시 안 뜸 (메뉴 [앱 안내 · 약관]에서 다시 볼 수 있음) → 이어서 배터리·키 링크
                    boolean firstEver = getSharedPreferences(PREFS, MODE_PRIVATE).getInt("intro_ver", 0) == 0 && !getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("intro_seen", false);
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit().putInt("intro_ver", INTRO_VER).remove("intro_seen").apply();
                    if (firstEver) askBatteryExemption(false); // 안내를 처음 읽을 때만 (내용이 바뀌어 다시 본 거면 안 물음)
                    if (!hasJoinUrl()) askJoinUrl();
                })
                .show();
        android.widget.TextView tv = d.findViewById(android.R.id.message);
        if (tv != null) tv.setMovementMethod(android.text.method.LinkMovementMethod.getInstance());
    }

    private static void link(android.text.SpannableStringBuilder sb, String text, String url) {
        int st = sb.length();
        sb.append(text);
        sb.setSpan(new android.text.style.URLSpan(url), st, sb.length(), 0);
    }

    private void openWaitChannelSettings() {
        try {
            startActivity(new Intent(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, getPackageName())
                    .putExtra(android.provider.Settings.EXTRA_CHANNEL_ID, PushService.CH_WAIT));
        } catch (Exception e) {
            Toast.makeText(this, "설정을 열지 못했습니다. 알림을 길게 눌러 꺼 주세요", Toast.LENGTH_LONG).show();
        }
    }

    /** 받을 알림 종류 (사이트 [내 정보 > 웹 알림] 과 같은 설정, 텔레그램에도 같이 적용) */
    private void chooseAlertKinds() {
        Toast.makeText(this, "불러오는 중…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                PushClient pc = new PushClient(this);
                String[] r = pc.get("/api/push");
                if (!"200".equals(r[0])) throw new Exception("로그인을 확인해 주세요 (" + r[0] + ")");
                org.json.JSONObject j = new org.json.JSONObject(r[1]);
                org.json.JSONArray kinds = j.getJSONArray("kinds");
                java.util.Set<String> on = new java.util.HashSet<>();
                org.json.JSONArray al = j.getJSONArray("alerts");
                for (int i = 0; i < al.length(); i++) on.add(al.getString(i));
                String[] keys = new String[kinds.length()], labels = new String[kinds.length()];
                boolean[] checked = new boolean[kinds.length()];
                for (int i = 0; i < kinds.length(); i++) {
                    keys[i] = kinds.getJSONObject(i).getString("key");
                    labels[i] = kinds.getJSONObject(i).getString("label");
                    checked[i] = on.contains(keys[i]);
                }
                handler.post(() -> { if (alive()) new AlertDialog.Builder(this)
                        .setTitle("받을 알림 종류")
                        .setMultiChoiceItems(labels, checked, (d, w, c) -> checked[w] = c)
                        .setPositiveButton("저장", (d, w) -> new Thread(() -> {
                            try {
                                org.json.JSONArray pick = new org.json.JSONArray();
                                for (int i = 0; i < keys.length; i++) if (checked[i]) pick.put(keys[i]);
                                String[] s2 = pc.put("/api/push/alerts", new org.json.JSONObject().put("alerts", pick));
                                handler.post(() -> Toast.makeText(getApplicationContext(), s2[0].startsWith("2") ? "저장했습니다" : "저장 실패 (" + s2[0] + ")", Toast.LENGTH_SHORT).show());
                            } catch (Exception e) {
                                handler.post(() -> Toast.makeText(getApplicationContext(), "저장 실패: " + e.getMessage(), Toast.LENGTH_SHORT).show());
                            }
                        }).start())
                        .setNegativeButton("닫기", null)
                        .show(); });
            } catch (Exception e) {
                handler.post(() -> Toast.makeText(getApplicationContext(), "불러오지 못했습니다: " + e.getMessage(), Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    /** 시험용 위젯 미리보기: 예시 데이터로 실제 위젯 화면을 그려 보여 줌 + 원격 알림 버튼 모양 확인 */
    private void showWidgetPreview() {
        try {
            String at = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US) {{
                setTimeZone(java.util.TimeZone.getTimeZone("UTC")); }}.format(new java.util.Date());
            // 창 3·4 를 쓰는 경우. 창 3: 보스 소환 중(벨트 꺼짐), 창 4: 사냥 중(벨트 켜짐, 경험치 오르는 중)
            String json = "[{\"id\":\"dev1\",\"live\":{\"receivedAt\":\"" + at + "\",\"status\":{\"panes\":["
                    + "{\"index\":2,\"connected\":true,\"playerName\":\"[칭호]ckj00\",\"bossRunning\":true,\"beltRunning\":false,\"woodPerHour\":7170755,\"blessSeconds\":null,"
                    + "\"levelUp\":{\"paused\":true},"
                    + "\"dungeonTimers\":[{\"name\":\"목둔 던전\",\"state\":\"open\"},{\"name\":\"용의 성지\",\"state\":\"cooldown\",\"remainingSeconds\":1112}]},"
                    + "{\"index\":3,\"connected\":true,\"playerName\":\"ckj01\",\"bossRunning\":false,\"beltRunning\":true,\"woodPerHour\":0,\"blessSeconds\":3942,"
                    + "\"levelUp\":{\"paused\":false,\"seconds10m\":8130,\"seconds1h\":9000},"
                    + "\"dungeonTimers\":[{\"name\":\"목둔 던전\",\"state\":\"cooldown\",\"remainingSeconds\":2525},{\"name\":\"용의 성지\",\"state\":\"open\"}]}"
                    + "]}}}]";
            org.json.JSONArray arr = new org.json.JSONArray(json);
            float dp = getResources().getDisplayMetrics().density;
            android.widget.LinearLayout box = new android.widget.LinearLayout(this);
            box.setOrientation(android.widget.LinearLayout.VERTICAL);
            box.setBackgroundColor(0xFF2B3A55);
            int pad = (int) (10 * dp);
            box.setPadding(pad, pad, pad, pad);
            WidgetProvider.Kind[] kinds = {WidgetProvider.Kind.W4x2, WidgetProvider.Kind.W2x2, WidgetProvider.Kind.W2x1, WidgetProvider.Kind.W4x1};
            int[][] size = {{-1, 190}, {180, 190}, {180, 60}, {-1, 70}}; // 실제 폰 칸보다 조금 작게 잡아 잘림 확인
            for (int i = 0; i < kinds.length; i++) {
                getSharedPreferences("widget", MODE_PRIVATE).edit().putInt("slot_0", kinds[i] == WidgetProvider.Kind.W2x1 ? 1 : 0).apply(); // 2×2 는 위 창, 2×1 은 아래 창
                android.widget.RemoteViews rv = WidgetProvider.render(this, kinds[i], arr);
                android.view.View w = rv.apply(this, box);
                android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(
                        size[i][0] < 0 ? -1 : (int) (size[i][0] * dp), (int) (size[i][1] * dp));
                lp.bottomMargin = (int) (8 * dp);
                box.addView(w, lp);
            }
            getSharedPreferences("widget", MODE_PRIVATE).edit().remove("slot_0").apply();
            android.widget.ScrollView sv = new android.widget.ScrollView(this);
            sv.addView(box);
            new AlertDialog.Builder(this).setTitle("위젯 미리보기").setView(sv).setPositiveButton("닫기", null).show();
        } catch (Exception e) {
            Toast.makeText(this, "미리보기 실패: " + e, Toast.LENGTH_LONG).show();
            android.util.Log.e("epicro", "widget preview", e);
        }
    }

    /** 위젯 [원격 시작]으로 들어와 아직 누르지 못한 창 ("기기:창") */
    private String pendingRemote = null;

    /**
     * 위젯 [원격 시작]: 사이트가 준비되는 즉시(0.25초마다 확인) 사이트의 원격 요청 함수를 바로 부름.
     * 이미 떠 있던 화면이면 새로고침 없이 바로. 20초가 지나도 안 뜨면 한 번 새로고침, 최대 45초
     */
    private void startRemoteFromWidget(String key) {
        if (remoteOn) { Toast.makeText(this, "이미 원격 중입니다", Toast.LENGTH_SHORT).show(); return; }
        pendingRemote = key;
        String js = "(function(k){try{if(typeof remoteClick!=='function'||typeof devices==='undefined'||typeof loggedIn==='undefined'||!loggedIn||!devices.size)return'loading';}catch(e){return'loading';}"
                + "var e=devices.get(k.slice(0,k.lastIndexOf(':')));if(!e)return'none';if(e.remoteOnline!==true)return'hidden';"
                + "if(location.hash!=='#status')location.hash='status';remoteClick(k);return'ok';})("
                + org.json.JSONObject.quote(key) + ")";
        final long start = SystemClock.elapsedRealtime();
        final boolean[] reloaded = {false};
        Runnable attempt = new Runnable() {
            @Override public void run() {
                if (web == null || isFinishing() || remoteOn || !key.equals(pendingRemote)) return;
                web.evaluateJavascript(js, v -> {
                    if (!alive()) return; // 답이 오기 전에 화면이 닫힘
                    long waited = SystemClock.elapsedRealtime() - start;
                    if ("\"ok\"".equals(v)) { pendingRemote = null; return; }
                    if ("\"loading\"".equals(v) && waited > 20_000 && !reloaded[0]) { reloaded[0] = true; web.reload(); }
                    if (waited < 45_000) { handler.postDelayed(this, 250); return; }
                    pendingRemote = null;
                    Toast.makeText(MainActivity.this, "\"hidden\"".equals(v)
                            ? "지금은 원격을 열 수 없습니다 (PC epicro 의 [서버 연결] 창에서 화면 보기 허용 확인)"
                            : "\"loading\"".equals(v) ? "사이트가 뜨지 않아 원격을 열지 못했습니다 (새로고침 후 다시)"
                            : "그 PC 를 찾지 못했습니다", Toast.LENGTH_LONG).show();
                });
            }
        };
        handler.post(attempt);
    }

    /** 사이트 알림 등록 해제 (작업 스레드에서). 성공해야 표시를 지움 */
    private void unsubscribeSiteNow() {
        try {
            SharedPreferences sp = getSharedPreferences("webpush", MODE_PRIVATE);
            String ep = sp.getString("subscribed", null);
            if (ep == null) return;
            String[] r = new PushClient(this).post("/api/push/unsubscribe", new org.json.JSONObject().put("endpoint", ep));
            if (r[0].startsWith("2")) sp.edit().remove("subscribed").apply();
        } catch (Exception ignored) { }
    }

    @Override
    public void onBackPressed() {
        if (fullView != null) { exitFullView(); return; } // 전체 화면이면 먼저 전체 화면만 닫음
        if (web.canGoBack()) { if (!confirmEndRemote(END_BACK, () -> { })) web.goBack(); } // 원격 중: [원격 끄기]면 원격만 끔 (페이지는 그대로)
        else super.onBackPressed(); // 앱을 나감 (원격 중이면 백그라운드에서 이어짐)
    }

    // ── 원격 중에 원격을 끊는 동작(새로고침·뒤로 가기·다시 로그인. 로그아웃은 askLogout 이 한 번에 물음): 먼저 묻고, 키를 모두 뗀 뒤 정상 종료하고 진행 ──
    private static final int END_REFRESH = 0, END_BACK = 1, END_RELOGIN = 2;
    private static final String[] END_WHAT = {"새로고침하면", "", "다시 로그인하면"};

    /** 원격 중이면 묻는 창을 띄우고 true (then 은 원격을 끝낸 뒤 실행). 원격이 아니면 false → 부른 쪽이 바로 진행 */
    private boolean confirmEndRemote(int kind, Runnable then) {
        if (!remoteOn || !alive()) return false;
        showEndRemoteDialog(kind, then);
        return true;
    }

    private void showEndRemoteDialog(int kind, Runnable then) {
        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle("원격 중입니다")
                .setMessage((kind == END_BACK ? "원격을 끌까요?" : END_WHAT[kind] + " 원격이 꺼져요.") + "\n눌려 있는 키를 모두 뗀 뒤 끕니다.")
                .setPositiveButton("원격 끄기", (d, w) -> endRemoteThen(then))
                .setNegativeButton("취소", null);
        b.show();
    }

    /** 키를 모두 떼고(0.3초 틈) 원격을 정상 종료한 뒤(0.5초) 다음 동작 */
    private void endRemoteThen(Runnable then) {
        if (BuildConfig.SELFTEST) android.util.Log.i("epicro", "SELFTEST END REMOTE");
        if (web == null) return;
        web.evaluateJavascript(JS_RELEASE_KEYS, null);
        final WebView w = web;
        handler.postDelayed(() -> { if (web == w) w.evaluateJavascript(JS_CLOSE_REMOTE, null); }, RELEASE_GAP_MS);
        handler.postDelayed(() -> { if (!alive()) return; setRemote(false); then.run(); }, RELEASE_GAP_MS + 500);
    }

    // 원격 끄기: 눌린 키를 먼저 떼고, 뗌 신호가 PC 로 나갈 틈(0.3초)을 둔 뒤 닫음 (바로 닫으면 연결이 먼저 닫혀 뗌이 안 갈 수 있음)
    private static final String JS_RELEASE_KEYS = "(function(){try{window.__epReleaseKeys&&window.__epReleaseKeys();}catch(e){}})()";
    private static final String JS_CLOSE_REMOTE = "(function(){try{if(typeof remoteViewer!=='undefined'&&remoteViewer)viewerClose(true);}catch(e){}})()";
    private static final long RELEASE_GAP_MS = 300;

    // ---- 포그라운드 / 백그라운드 ----

    @Override protected void onResume() {
        super.onResume();
        boolean wasPaused = webPaused;
        long away = bgSince == 0 ? 0 : SystemClock.elapsedRealtime() - bgSince;
        bgSince = 0;
        inBackground = false; visible = true;
        if (wasPaused) handler.postDelayed(() -> { if (AlertChecker.enabled(this) && !inBackground) PushService.verify(this); }, 3000); // 꺼져 있었으면 다시 + 등록 확인
        handler.removeCallbacks(bgAlert);
        cancelRemoteAlert();
        KeepAliveService.stop(this);
        wakeWeb();
        handler.removeCallbacks(remotePoll);
        handler.postDelayed(remotePoll, REMOTE_POLL_MS);
        if (!remoteOn) updater.autoCheck(false); // 돌아옴: 마지막 확인 뒤 6시간 지났으면 업데이트 확인
        handler.removeCallbacks(updTick);
        handler.postDelayed(updTick, 3600_000L);
        checkAlertsOnResume();
        // 원격 꺼진 상태로 일정 시간 이상 쉬다 돌아오면 무조건 새로고침
        if (offlineView != null) handler.post(offlineRetry); // 못 불러온 채 나갔다 옴 → 바로 다시
        else if (!remoteOn && away > STALE_MS && hasJoinUrl() && pendingRemote == null) web.reload();
        else if (wasPaused && !remoteOn) // 잠깐 나갔다 옴: 화면은 그대로, 상태만 바로 다시 받음 (사이트 함수)
            web.evaluateJavascript("try{typeof loadDevices==='function'&&loggedIn&&loadDevices().catch(function(){})}catch(e){}", null);
        pushQualityState(); // 돌아오면 원래 화질
        // 원격 중 복귀: 백그라운드에서 멈춘 원격 영상 다시 재생 (연결은 그대로)
        if (remoteOn) {
            handler.postDelayed(() -> { if (web != null) web.evaluateJavascript(JS_RESUME_VIDEO, null); }, 300);
        }
    }

    @Override protected void onPause() {
        inBackground = true; visible = false;
        handler.removeCallbacks(updTick);
        getSharedPreferences("widget", MODE_PRIVATE).edit().remove("need_login").apply(); // 앱을 열었으니 위젯 다시 시도
        WidgetProvider.refresh(this); // 앱에서 나갈 때 위젯도 최신으로 (최근 2분 안에 받았으면 건너뜀)
        bgSince = SystemClock.elapsedRealtime();
        CookieManager.getInstance().flush();
        if (remoteOn || webPaused) {
            if (remoteOn) enterBackgroundRemote(); else enterBackgroundIdle();
        } else {
            // 방금 원격을 열었을 수도 있으니 확인 후 결정
            web.evaluateJavascript(JS_REMOTE, v -> {
                // 답이 오기 전에 화면이 닫혔으면(뒤로 가기로 종료 등) 아무것도 안 함 — 웹 화면이 이미 정리됨
                if (web == null || isDestroyed()) return;
                setRemote("true".equals(v));
                if (!inBackground) return;
                if (remoteOn) enterBackgroundRemote(); else enterBackgroundIdle();
            });
        }
        super.onPause();
    }

    /** 원격 중 백그라운드: 매크로 상태가 바뀌면 알림 버튼·글자를 맞춤 */
    private void updateMacroNotification() {
        if (web == null) return;
        web.evaluateJavascript(JS_MACRO, v -> {
            if (v == null || "null".equals(v) || v.equals(lastMacroState)) return;
            lastMacroState = v;
            try {
                org.json.JSONObject j = new org.json.JSONObject((String) new org.json.JSONTokener(v).nextValue());
                String k = j.optString("k");
                int pane = -1;
                try { pane = Integer.parseInt(k.substring(k.lastIndexOf(':') + 1)); } catch (Exception ignored) { }
                KeepAliveService.updateState(this, pane, j.optBoolean("b"), j.optBoolean("l"), j.optBoolean("w", true), j.optBoolean("x"));
            } catch (Exception ignored) { }
        });
    }

    /** 원격 켜짐: 연결 유지 서비스 + 5분 뒤 알림 */
    private void enterBackgroundRemote() {
        if (web == null) return;
        wakeWeb();
        pushQualityState(); // 안 보는 동안 저화질
        if (Build.VERSION.SDK_INT >= 26) web.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false);
        KeepAliveService.start(this);
        lastMacroState = null;
        handler.postDelayed(this::updateMacroNotification, 500);
        scheduleBgEnd();
    }

    /** 원격 꺼짐: 웹 화면 멈춤 (배터리 절약) */
    private void enterBackgroundIdle() {
        if (web == null) return;
        handler.removeCallbacks(bgAlert);
        KeepAliveService.stop(this);
        handler.removeCallbacks(remotePoll);
        if (!webPaused) {
            web.onPause();
            web.pauseTimers();   // 사이트 스크립트(1초 갱신 등)까지 정지
            webPaused = true;
        }
        // 안 보이는 동안 웹 엔진 우선순위 양보 → 폰이 자유롭게 재워 배터리 절약
        if (Build.VERSION.SDK_INT >= 26) web.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true);
    }

    private void wakeWeb() {
        if (web == null) return;
        web.resumeTimers(); // 앱 전체 설정이라 이 화면이 멈춘 게 아니어도 풀어 둠
        if (webPaused) {
            web.onResume();
            webPaused = false;
        }
    }

    /**
     * 시험: 가짜 원격 화면으로 백그라운드 자동 종료를 돌려 봄. 종료 직후 틈에 원격 확인이 겹쳐도 알림이 한 번만 떠야 함.
     * (부른 뒤 8초 안에 홈으로 나가 있어야 함)
     */
    private void bgEndTest() {
        web.loadDataWithBaseURL("https://epicro.kr/", "<html><body><div class='viewer'><button class='viewer-close'>끝내기</button></div><script>"
                + "var remoteViewer={key:'dev1:2',control:true,channel:{readyState:'open'}};"
                + "function viewerClose(){remoteViewer=null;var e=document.querySelector('.viewer');if(e)e.remove();}</script></body></html>", "text/html", "UTF-8", null);
        handler.postDelayed(() -> checkRemote(() -> android.util.Log.i("epicro", "SELFTEST BGEND start remote=" + remoteOn)), 3000);
        handler.postDelayed(() -> {
            android.util.Log.i("epicro", "SELFTEST BGEND run bg=" + inBackground + " remote=" + remoteOn);
            bgSince = SystemClock.elapsedRealtime() - BG_END_MS - 1000;
            bgAlert.run();
            for (int t = 20; t <= 400; t += 40) handler.postDelayed(() -> checkRemote(null), t);
        }, 9000);
        handler.postDelayed(() -> android.util.Log.i("epicro", "SELFTEST BGEND end remote=" + remoteOn + " paused=" + webPaused), 17000);
    }

    /**
     * 시험: 홈에 나가 있는 동안 원격 창을 1 → 3(보스·벨트 없음) → 모니터 → 2 로 바꾸며 알림을 봄. 끝으로 자동 종료 → 창 2 로 알림.
     * 못 본 알림은 한 번만 나오는지, 빠진 스크립트가 다시 붙는지도 같이 봄 (부른 뒤 8초 안에 홈으로 나가 있어야 함)
     */
    private void paneTest() {
        AlertChecker ac = new AlertChecker(this);
        ac.clearLog();
        ac.deliverPush("epicro · 시험", "못 본 알림", null, false);
        ac.deliverPush("epicro · 시험", "본 알림", null, true);
        android.util.Log.i("epicro", "SELFTEST LOG unseen=" + ac.logLines(true, true).size() + " again=" + ac.logLines(true, true).size() + " all=" + ac.logLines(false, false).size());
        web.loadDataWithBaseURL("https://epicro.kr/", "<html><body><div class='viewer'><button class='viewer-close'>끝내기</button><div class='viewer-screens'></div></div><script>"
                + "var S=['창 1','창 2','창 3','C32JG5x'];function pick(i,m){if(m)remoteViewer.macro=m;document.querySelector('.viewer-screens').innerHTML=S.map(function(n,j){return '<button aria-pressed='+(i===j)+'>'+n+'</button>'}).join('');}"
                + "var remoteViewer={key:'dev1:0',el:document.querySelector('.viewer'),control:true,channel:{readyState:'open'}};pick(0,{boss:false,belt:true});"
                + "function viewerClose(){remoteViewer=null;var e=document.querySelector('.viewer');if(e)e.remove();}</script></body></html>", "text/html", "UTF-8", null);
        handler.postDelayed(() -> checkRemote(null), 3000);
        String[] steps = {"pick(2,{boss:false,belt:false,lite:true})", "pick(3)", "pick(1,{boss:true,belt:false})", "delete window.__epicroCss"};
        for (int n = 0; n < steps.length; n++) {
            String js = steps[n];
            handler.postDelayed(() -> { android.util.Log.i("epicro", "SELFTEST PANE " + js); web.evaluateJavascript(js, null); }, 10000 + n * 3000L);
        }
        handler.postDelayed(() -> { reapplyPageScripts(); handler.postDelayed(this::reapplyPageScripts, 1000); }, 20000);
        handler.postDelayed(() -> { bgSince = SystemClock.elapsedRealtime() - BG_END_MS - 1000; bgAlert.run(); }, 23000);
    }

    /** 원격을 끝냈다는 알림. 누르면 그 창으로 다시 원격 (위젯 [원격 시작]과 같은 길) */
    private void showRemoteEnded(String key) {
        if (BuildConfig.SELFTEST) android.util.Log.i("epicro", "SELFTEST REMOTE ENDED " + key);
        KeepAliveService.createChannels(this);
        android.app.PendingIntent pi = KeepAliveService.openApp(this);
        if (key != null) {
            Intent again = new Intent(this, MainActivity.class)
                    .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                    .setData(Uri.parse("epicro-remote://again/" + Uri.encode(key)))
                    .putExtra(WidgetProvider.EXTRA_REMOTE, key).putExtra(EXTRA_TOKEN, token(this));
            pi = android.app.PendingIntent.getActivity(this, 20, again,
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT | android.app.PendingIntent.FLAG_IMMUTABLE);
        }
        String pane = "";
        if (key != null) try { pane = "창 " + (Integer.parseInt(key.substring(key.lastIndexOf(':') + 1)) + 1) + " "; } catch (Exception ignored) { }
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, KeepAliveService.CH_ALERT) : new Notification.Builder(this);
        Notification n = b.setSmallIcon(android.R.drawable.stat_sys_warning)
                .setContentTitle(pane + "원격을 끝냈습니다")
                .setContentText((endedOnCell ? "모바일 데이터에서 백그라운드 10분이 지나 끝냈습니다." : "백그라운드 30분이 지나 끝냈습니다.")
                        + (key != null ? " 누르면 다시 원격합니다." : ""))
                .setContentIntent(pi)
                .setAutoCancel(true)
                .setVisibility(Notification.VISIBILITY_SECRET)
                .setPriority(Notification.PRIORITY_HIGH)
                .setDefaults(Notification.DEFAULT_ALL)
                .build();
        getSystemService(NotificationManager.class).notify(ALERT_NOTI_ID, n);
    }

    private void cancelRemoteAlert() {
        getSystemService(NotificationManager.class).cancel(ALERT_NOTI_ID);
    }

    @Override protected void onDestroy() {
        if (qualityNetCb != null) { // 망 감시를 먼저 끊고 남은 작업을 지움 (닫힌 웹 화면에 화질 명령이 가지 않게)
            try { getSystemService(ConnectivityManager.class).unregisterNetworkCallback(qualityNetCb); } catch (Exception ignored) { }
            qualityNetCb = null;
        }
        handler.removeCallbacksAndMessages(null);
        applyRemoteTuning(false);
        KeepAliveService.stop(this);
        if (current.get() == this) current = new java.lang.ref.WeakReference<>(null);
        // 알림 받기 서비스 때문에 앱이 살아 있어도, 닫은 화면의 원격 영상·연결이 뒤에서 계속 돌지 않게 웹 화면을 없앰.
        // 원격 중이었으면 먼저 눌려 있던 키를 모두 풀고 원격을 정상 종료한 뒤(0.5초) 없앰
        if (web != null && remoteOn) { // 키를 먼저 떼고 0.3초 뒤 닫고, 0.5초 더 뒤 없앰
            final WebView w = web;
            web = null;
            Handler h = new Handler(Looper.getMainLooper());
            w.evaluateJavascript(JS_RELEASE_KEYS, null);
            h.postDelayed(() -> w.evaluateJavascript(JS_CLOSE_REMOTE, null), RELEASE_GAP_MS);
            h.postDelayed(() -> {
                try { ((android.view.ViewGroup) w.getParent()).removeView(w); } catch (Exception ignored) { }
                w.destroy();
            }, RELEASE_GAP_MS + 500);
        } else if (web != null) { // 원격 여부 확인이 늦을 수 있어 키 풀기는 항상 (원격이 없으면 아무 일도 안 함)
            web.evaluateJavascript(JS_RELEASE_KEYS, null);
            web.evaluateJavascript(JS_CLOSE_REMOTE, null);
        }
        if (web != null) {
            try {
                web.loadUrl("about:blank");
                web.stopLoading();
                ((android.view.ViewGroup) web.getParent()).removeView(web);
            } catch (Exception ignored) { }
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }
}
