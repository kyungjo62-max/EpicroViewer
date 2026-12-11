package kr.ckj.epicro;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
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
 * - 원격 켜짐('끝내기' 버튼 보임): 백그라운드에서도 연결 유지, 5분 지나면 알림
 * - 원격 중에는 자동 새로고침 안 함 (원격 끊김 방지)
 */
public class MainActivity extends Activity {

    private static final String HOST = "epicro.kr";
    private static final String STATUS_URL = "https://epicro.kr/#status";
    private static final String PREFS = "epicro";
    private static final String KEY_JOIN = "join_url";
    private static final long REMOTE_POLL_MS = 3_000L;        // 원격 상태 확인 주기
    private static final long BG_ALERT_MS = 5 * 60_000L;      // 원격 켜진 채 백그라운드 5분 → 알림
    private static final int ALERT_NOTI_ID = 2;

    /** 원격 화면이 열려 있으면 '끝내기' 버튼이 보임 */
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

    private static final long PAGE_ALERT_MS = 10_000L;   // 앱 켜짐: 화면 데이터로 실시간 확인 주기
    /** 사이트가 실시간(SSE)으로 받아 둔 상태를 읽음. 받은 시각은 폰 시계 기준(liveAt)으로 바꿔 넘김 */
    private static final String JS_DEVICES =
            "(function(){try{if(typeof devices==='undefined'||!devices.size)return null;" +
            "return JSON.stringify(Array.from(devices.values()).map(function(e){return {" +
            "id:e.device&&e.device.id,name:e.device&&e.device.name," +
            "live:e.live&&e.liveAt?Object.assign({},e.live,{receivedAt:new Date(e.liveAt).toISOString()}):null};}));" +
            "}catch(x){return null;}})()";

    /** 가로 화면: 전체 자판도 게임 배치처럼 영상 위에 반투명하게 겹침 (사이트 화면에 스타일 덧씌움) */
    private static final String JS_APP_CSS = "(function(){if(window.__epicroCss)return window.__epicroCss;var css=\"@media (orientation: landscape) and (max-height: 600px) {.viewer-kbd:not(.game){position:absolute;left:0;right:0;bottom:0;z-index:2;padding-left:max(6px,env(safe-area-inset-left));padding-right:max(6px,env(safe-area-inset-right));background:none!important;pointer-events:none;}.viewer-kbd:not(.game) .kbd-row button{pointer-events:auto;background:rgba(32,33,38,.55)!important;box-shadow:inset 0 0 0 1px rgba(255,255,255,.14);}.viewer-kbd:not(.game) .kbd-row button.down{background:rgba(90,94,120,.8)!important;}.viewer-kbd:not(.game) .kbd-row button[aria-pressed=\\\"true\\\"]{background:rgba(74,79,154,.85)!important;}}\";try{var sh=new CSSStyleSheet();sh.replaceSync(css);document.adoptedStyleSheets=document.adoptedStyleSheets.concat([sh]);return window.__epicroCss='adopted';}catch(e){}try{var ss=document.styleSheets;for(var i=0;i<ss.length;i++){try{ss[i].insertRule(css,ss[i].cssRules.length);return window.__epicroCss='insert';}catch(e){}}}catch(e){}try{var st=document.createElement('style');st.textContent=css;(document.head||document.documentElement).appendChild(st);return window.__epicroCss='style';}catch(e){}return 'fail';})()";

    /** 가로 자판 배치 (0 전체 폭 · 1 영상 폭 · 2 양옆 분할): 원격 중 0.3초마다 영상 위치에 맞춰 자판 위치 조정 */
    private static final String JS_KBD_LOOP = "(function(){if(window.__epKbdLoop)return;window.__epKbdLoop=1;var mq=matchMedia('(orientation: landscape) and (max-height: 600px)');function rows(k,f){var r=k.querySelectorAll('.kbd-row');for(var i=0;i<r.length;i++){var c=r[i].children,mid=Math.ceil(c.length/2);for(var j=0;j<c.length;j++)f(c[j],j===mid);}}function clear(k){k.style.left='';k.style.right='';k.style.width='';rows(k,function(e){e.style.marginLeft='';});}setInterval(function(){var k=document.querySelector('.viewer-kbd');if(!k)return;var m=window.__epKbdMode|0;if(m===0||k.hidden||k.classList.contains('game')||!mq.matches){clear(k);return;}var st=document.querySelector('.viewer-stage');if(!st)return;var a=st.parentElement.getBoundingClientRect(),x=a.left+st.offsetLeft,w=st.offsetWidth;if(m===1){k.style.left=x+'px';k.style.right='auto';k.style.width=w+'px';rows(k,function(e){e.style.marginLeft='';});}else{k.style.left='';k.style.right='';k.style.width='';rows(k,function(e,mid){e.style.marginLeft=mid?(w+'px'):'';});}},300);})()";
    private static final String[] KBD_LAYOUTS = {"전체 폭 (영상 위에 겹침)", "영상 폭에 맞춤", "양옆 빈 공간으로 나눔"};

    private int kbdLayout() { return getSharedPreferences(PREFS, MODE_PRIVATE).getInt("kbd_layout", 0); }

    /** 천지인 자판 스크립트 (assets/cji.js) */
    private String cjiScript;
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
    private boolean webPaused = false;
    private long bgSince = 0L;
    private static final long STALE_MS = 10_000L; // 이 이상 백그라운드였으면 복귀 시 새로고침
    private Updater updater;

    private final Runnable remotePoll = new Runnable() {
        @Override public void run() {
            checkRemote(null);
            handler.postDelayed(this, REMOTE_POLL_MS);
        }
    };

    private final Runnable pageAlertTask = new Runnable() {
        @Override public void run() {
            checkAlertsFromPage();
            handler.postDelayed(this, PAGE_ALERT_MS);
        }
    };

    private final Runnable bgAlert = () -> {
        if (inBackground && remoteOn) showRemoteAlert();
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setTitle("epicro 상태");
        updater = new Updater(this);
        KeepAliveService.createChannels(this);
        AlertChecker.createChannel(this);
        AlertJobService.schedule(this);
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }

        setupWebView();

        if (savedInstanceState != null) {
            web.restoreState(savedInstanceState);
        } else if (hasJoinUrl()) {
            web.loadUrl(STATUS_URL);
        } else {
            askJoinUrl();
        }

        handler.postDelayed(remotePoll, REMOTE_POLL_MS);
        handler.postDelayed(pageAlertTask, PAGE_ALERT_MS);
        if (savedInstanceState == null) { updater.check(false); askBatteryExemption(); }
        handleIntent(getIntent());
    }

    private void setupWebView() {
        web = new WebView(this);
        setContentView(web);
        // 화면이 안 보여도 웹 엔진 우선순위를 낮추지 않음 (백그라운드에서 얼려지거나 종료되어 원격 끊김 방지)
        if (Build.VERSION.SDK_INT >= 26) web.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false); // 원격 영상
        s.setAllowFileAccess(false);      // 폰 내부 파일 접근 차단
        s.setAllowContentAccess(false);

        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(web, false);

        // 사이트의 '전체 화면' 버튼 지원 (원격 영상)
        web.setWebChromeClient(new android.webkit.WebChromeClient() {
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
                setRemote(false);
                setupWebView();
                web.resumeTimers(); // 정지 상태였을 수 있음 (전역 설정)
                old.destroy();
                if (hasJoinUrl()) web.loadUrl(STATUS_URL);
                return true;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                CookieManager.getInstance().flush();
                view.evaluateJavascript(JS_APP_CSS, null);
                applyKbdLayout();
                applyCji();
                // 백그라운드 알림 확인용 로그인 정보 (이 폰 앱 내부에만 저장)
                String ck = CookieManager.getInstance().getCookie("https://epicro.kr");
                if (ck != null) getSharedPreferences(AlertChecker.PREFS, MODE_PRIVATE).edit().putString("cookie", ck).apply();
                if (url != null && (url.equals("https://epicro.kr/") || url.equals("https://epicro.kr/#home"))
                        && hasJoinUrl()) {
                    view.loadUrl(STATUS_URL);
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
        setRequestedOrientation(on ? android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
                : android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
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

    /** 앱 켜짐·원격 중: 화면에 떠 있는 실시간 데이터로 비교 (통신 없음) */
    private void checkAlertsFromPage() {
        if (web != null && !webPaused) { web.evaluateJavascript(JS_APP_CSS, null); applyKbdLayout(); applyCji(); }
        if (web == null || webPaused || !AlertChecker.enabled(this)) return;
        final boolean seen = !inBackground; // 앱을 보고 있을 때 온 알림은 '본 것'으로
        web.evaluateJavascript(JS_DEVICES, v -> {
            if (v == null || "null".equals(v)) return;
            String json;
            try { json = (String) new org.json.JSONTokener(v).nextValue(); } catch (Exception e) { return; }
            new Thread(() -> new AlertChecker(this).runWithPage(json, seen)).start();
        });
    }

    /** 앱을 켤 때: 5분 넘게 확인 안 했으면 바로 확인 → 그동안 온(못 본) 알림 띄우기 */
    private void checkAlertsOnResume() {
        if (!AlertChecker.enabled(this)) return;
        final AlertChecker ac = new AlertChecker(this);
        long last = getSharedPreferences(AlertChecker.PREFS, MODE_PRIVATE).getLong("last_check", 0);
        new Thread(() -> {
            if (System.currentTimeMillis() - last > 5 * 60_000L) ac.run();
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
        }).start();
    }

    private void showAlertLog() {
        AlertChecker ac = new AlertChecker(this);
        java.util.List<String> lines = ac.logLines(false, true);
        long last = getSharedPreferences(AlertChecker.PREFS, MODE_PRIVATE).getLong("last_check", 0);
        String head = last > 0 ? "마지막 확인: " + new java.text.SimpleDateFormat("M/d HH:mm", java.util.Locale.KOREA).format(new java.util.Date(last)) + "\n\n" : "";
        new AlertDialog.Builder(this)
                .setTitle("알림 기록")
                .setMessage(head + (lines.isEmpty() ? "아직 알림이 없습니다." : android.text.TextUtils.join("\n\n", lines)))
                .setPositiveButton("닫기", null)
                .setNeutralButton("지금 확인", (d, w) -> new Thread(() -> {
                    int n = ac.run();
                    handler.post(() -> {
                        Toast.makeText(this, n < 0 ? "확인 실패 (로그인·네트워크 확인)" : n == 0 ? "새 알림 없음" : "새 알림 " + n + "개", Toast.LENGTH_SHORT).show();
                        if (n > 0) showAlertLog();
                    });
                }).start())
                .setNegativeButton("기록 지우기", (d, w) -> ac.clearLog())
                .show();
    }

    /** 배터리 최적화 제외 요청 (원격 중 백그라운드 통신이 제한되지 않게). 한 번 거절하면 다시 묻지 않음 */
    private void askBatteryExemption() {
        if (Build.VERSION.SDK_INT < 23) return;
        android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
        if (pm == null || pm.isIgnoringBatteryOptimizations(getPackageName())) return;
        SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
        if (p.getBoolean("battery_asked", false)) return;
        p.edit().putBoolean("battery_asked", true).apply();
        try {
            startActivity(new Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception ignored) { }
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
            if (after != null) after.run();
        });
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleIntent(intent);
    }

    private void handleIntent(Intent i) {
        if (i != null && Updater.ACTION_INSTALL_STATUS.equals(i.getAction())) updater.onInstallStatus(i);
    }

    private boolean hasJoinUrl() {
        return getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_JOIN, null) != null;
    }

    private void askJoinUrl() {
        final EditText input = new EditText(this);
        input.setHint("https://epicro.kr/join/...");
        input.setSingleLine(true);
        SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
        String saved = p.getString(KEY_JOIN, null);
        if (saved != null) input.setText(saved);

        new AlertDialog.Builder(this)
                .setTitle("키 링크 입력")
                .setMessage("epicro 초대 키 링크를 붙여 넣으세요. 로그인 화면이 열립니다.")
                .setView(input)
                .setCancelable(false)
                .setPositiveButton("열기", (d, w) -> {
                    String url = input.getText().toString().trim();
                    if (!url.startsWith("https://epicro.kr/join/")) {
                        Toast.makeText(this, "https://epicro.kr/join/ 으로 시작하는 링크가 아닙니다", Toast.LENGTH_LONG).show();
                        askJoinUrl();
                        return;
                    }
                    p.edit().putString(KEY_JOIN, url).apply();
                    web.loadUrl(url);
                })
                .setNegativeButton("닫기", (d, w) -> { if (!hasJoinUrl()) finish(); })
                .show();
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        menu.add(0, 1, 0, "새로고침").setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        menu.add(0, 2, 1, "상태 화면");
        menu.add(0, 4, 3, "다시 로그인 (키 링크)");
        menu.add(0, 5, 4, "로그아웃 (쿠키 삭제)");
        menu.add(0, 6, 5, "업데이트 확인 (v" + BuildConfig.VERSION_CODE + ")");
        menu.add(0, 7, 6, "배터리 최적화 제외 설정");
        menu.add(0, 8, 2, "알림 기록");
        menu.add(0, 10, 3, "가로 자판 배치");
        menu.add(0, 9, 7, "백그라운드 알림 끄기");
        menu.add(0, 11, 8, "웹 푸시 받기 시험 (실험)");
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        menu.findItem(9).setTitle(AlertChecker.enabled(this) ? "백그라운드 알림 끄기" : "백그라운드 알림 켜기 (15분)");
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        switch (item.getItemId()) {
            case 1: web.reload(); return true;
            case 2: web.loadUrl(STATUS_URL); return true;
            case 4: askJoinUrl(); return true;
            case 5:
                CookieManager.getInstance().removeAllCookies(v -> CookieManager.getInstance().flush());
                web.clearCache(true);
                askJoinUrl();
                return true;
            case 6: updater.check(true); return true;
            case 8: showAlertLog(); return true;
            case 11: runPushTest(); return true;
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
                if (on) AlertJobService.schedule(this); else AlertJobService.cancel(this);
                Toast.makeText(this, on ? "앱 켜짐: 실시간 / 백그라운드: 15분마다 알려드립니다" : "백그라운드 알림을 껐습니다", Toast.LENGTH_SHORT).show();
                invalidateOptionsMenu();
                return true;
            }
            case 7:
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean("battery_asked", false).apply();
                askBatteryExemption();
                if (Build.VERSION.SDK_INT >= 23 && ((android.os.PowerManager) getSystemService(POWER_SERVICE))
                        .isIgnoringBatteryOptimizations(getPackageName()))
                    Toast.makeText(this, "이미 배터리 최적화에서 제외되어 있습니다", Toast.LENGTH_SHORT).show();
                return true;
        }
        return super.onOptionsItemSelected(item);
    }

    /**
     * 실험: 사이트 웹 푸시를 앱이 직접 받는지 확인.
     * 푸시 서버 주소 받기 → 사이트에 "이 기기 알림 켜기"로 등록 → 사이트 [시험 알림] → 앱에 도착하는지
     */
    private void runPushTest() {
        android.widget.TextView log = new android.widget.TextView(this);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        log.setPadding(pad, pad, pad, pad);
        log.setTextIsSelectable(true);
        AlertDialog dlg = new AlertDialog.Builder(this).setTitle("웹 푸시 받기 시험").setView(log)
                .setPositiveButton("닫기", null).show();
        StringBuilder sb = new StringBuilder();
        java.util.function.Consumer<String> say = line -> runOnUiThread(() -> { sb.append(line).append('\n'); log.setText(sb); });
        new Thread(() -> {
            PushClient pc = new PushClient(this);
            try {
                say.accept("1) 사이트 알림 정보 받는 중…");
                String[] info = pc.get("/api/push");
                if (!"200".equals(info[0])) { say.accept("   실패 (" + info[0] + "): 로그인 상태를 확인해 주세요"); return; }
                org.json.JSONObject j = new org.json.JSONObject(info[1]);
                if (!j.optBoolean("enabled")) { say.accept("   사이트 웹 알림이 꺼져 있습니다"); return; }
                say.accept("   OK");

                say.accept("2) 푸시 서버에서 받을 주소 받는 중…");
                java.util.concurrent.CountDownLatch gotEp = new java.util.concurrent.CountDownLatch(1);
                java.util.concurrent.CountDownLatch gotMsg = new java.util.concurrent.CountDownLatch(1);
                String[] ep = {null}, msg = {null};
                pc.connect(j.getString("publicKey"), new PushClient.Listener() {
                    @Override public void onEndpoint(String e) { ep[0] = e; gotEp.countDown(); }
                    @Override public void onMessage(String t) { msg[0] = t; gotMsg.countDown(); }
                    @Override public void onError(String e) { say.accept("   오류: " + e); }
                });
                if (!gotEp.await(20, java.util.concurrent.TimeUnit.SECONDS)) { say.accept("   20초 안에 주소를 못 받았습니다"); return; }
                say.accept("   OK: " + ep[0].replaceAll("^(https://[^/]+/).*", "$1…"));

                say.accept("3) 사이트에 이 앱 알림 등록 중…");
                org.json.JSONObject sub = new org.json.JSONObject()
                        .put("endpoint", ep[0]).put("p256dh", pc.p256dh()).put("auth", pc.auth())
                        .put("label", "epicro 앱 (안드로이드)").put("agree", true);
                String[] r = pc.post("/api/push/subscribe", sub);
                if (!r[0].startsWith("2")) { say.accept("   거절됨 (" + r[0] + "): " + r[1]); return; }
                say.accept("   OK");

                say.accept("4) 사이트 [시험 알림] 보내는 중…");
                r = pc.post("/api/push/test", null);
                if (!r[0].startsWith("2")) { say.accept("   실패 (" + r[0] + "): " + r[1]); return; }
                say.accept("   보냄. 도착 기다리는 중 (최대 30초)…");
                if (!gotMsg.await(30, java.util.concurrent.TimeUnit.SECONDS)) { say.accept("   30초 안에 도착하지 않았습니다"); return; }
                say.accept("   ✔ 도착: " + msg[0]);
                say.accept("\n성공: 앱만으로 사이트 알림을 받을 수 있습니다.");
            } catch (Exception e) {
                say.accept("오류: " + e);
            } finally {
                pc.close();
            }
        }).start();
    }

    @Override
    public void onBackPressed() {
        if (fullView != null) { exitFullView(); return; } // 전체 화면이면 먼저 전체 화면만 닫음
        if (web.canGoBack()) web.goBack(); else super.onBackPressed();
    }

    // ---- 포그라운드 / 백그라운드 ----

    @Override protected void onResume() {
        super.onResume();
        boolean wasPaused = webPaused;
        long away = bgSince == 0 ? 0 : SystemClock.elapsedRealtime() - bgSince;
        bgSince = 0;
        inBackground = false;
        handler.removeCallbacks(bgAlert);
        cancelRemoteAlert();
        KeepAliveService.stop(this);
        wakeWeb();
        handler.removeCallbacks(remotePoll);
        handler.postDelayed(remotePoll, REMOTE_POLL_MS);
        checkAlertsOnResume();
        // 원격 꺼진 상태로 일정 시간 이상 쉬다 돌아오면 무조건 새로고침
        if ((wasPaused || (!remoteOn && away > STALE_MS)) && hasJoinUrl()) web.reload();
        // 원격 중 복귀: 백그라운드에서 멈춘 원격 영상 다시 재생 (연결은 그대로)
        if (remoteOn) {
            handler.postDelayed(() -> { if (web != null) web.evaluateJavascript(JS_RESUME_VIDEO, null); }, 300);
        }
    }

    @Override protected void onPause() {
        inBackground = true;
        bgSince = SystemClock.elapsedRealtime();
        CookieManager.getInstance().flush();
        if (remoteOn || webPaused) {
            if (remoteOn) enterBackgroundRemote(); else enterBackgroundIdle();
        } else {
            // 방금 원격을 열었을 수도 있으니 확인 후 결정
            web.evaluateJavascript(JS_REMOTE, v -> {
                setRemote("true".equals(v));
                if (!inBackground) return;
                if (remoteOn) enterBackgroundRemote(); else enterBackgroundIdle();
            });
        }
        super.onPause();
    }

    /** 원격 켜짐: 연결 유지 서비스 + 5분 뒤 알림 */
    private void enterBackgroundRemote() {
        wakeWeb();
        if (Build.VERSION.SDK_INT >= 26) web.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false);
        KeepAliveService.start(this);
        handler.removeCallbacks(bgAlert);
        handler.postDelayed(bgAlert, BG_ALERT_MS);
    }

    /** 원격 꺼짐: 웹 화면 멈춤 (배터리 절약) */
    private void enterBackgroundIdle() {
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
        if (webPaused) {
            web.resumeTimers();
            web.onResume();
            webPaused = false;
        }
    }

    private void showRemoteAlert() {
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, KeepAliveService.CH_ALERT) : new Notification.Builder(this);
        Notification n = b.setSmallIcon(android.R.drawable.stat_sys_warning)
                .setContentTitle("원격이 켜져 있습니다")
                .setContentText("백그라운드에서 5분 넘게 원격 연결 중입니다. 눌러서 확인하세요.")
                .setContentIntent(KeepAliveService.openApp(this))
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
        handler.removeCallbacksAndMessages(null);
        applyRemoteTuning(false);
        KeepAliveService.stop(this);
        super.onDestroy();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }
}
