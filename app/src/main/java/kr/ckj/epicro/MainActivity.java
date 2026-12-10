package kr.ckj.epicro;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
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
 * epicro 상태 조회 전용 앱.
 * - 앱 안 WebView에서 로그인 → 쿠키 유지 → 상태 화면(#status) 표시
 * - 조회만: epicro.kr 밖 링크는 외부 브라우저로 넘김
 */
public class MainActivity extends Activity {

    private static final String HOST = "epicro.kr";
    private static final String STATUS_URL = "https://epicro.kr/#status";
    private static final String PREFS = "epicro";
    private static final String KEY_JOIN = "join_url";
    private static final long AUTO_REFRESH_MS = 60_000L; // 자동 새로고침 주기 (1분)

    private WebView web;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean autoRefresh = true;
    private Updater updater;

    private final Runnable refreshTask = new Runnable() {
        @Override public void run() {
            if (autoRefresh && web != null) web.reload();
            handler.postDelayed(this, AUTO_REFRESH_MS);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setTitle("epicro 상태");
        updater = new Updater(this);

        web = new WebView(this);
        setContentView(web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);

        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(web, false);

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                Uri u = req.getUrl();
                String h = u.getHost();
                if (h != null && (h.equals(HOST) || h.endsWith("." + HOST))) return false;
                // epicro 밖 링크(코드 검색 등)는 외부 브라우저로
                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception ignored) {}
                return true;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                CookieManager.getInstance().flush();
                // 로그인 직후 홈으로 가면 상태 화면으로 이동
                if (url != null && (url.equals("https://epicro.kr/") || url.equals("https://epicro.kr/#home"))
                        && hasJoinUrl()) {
                    view.loadUrl(STATUS_URL);
                }
            }
        });

        if (savedInstanceState != null) {
            web.restoreState(savedInstanceState);
        } else if (hasJoinUrl()) {
            web.loadUrl(STATUS_URL);
        } else {
            askJoinUrl();
        }

        if (savedInstanceState == null) updater.check(false);
        handleIntent(getIntent());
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

    /** 키 링크(https://epicro.kr/join/...) 입력 → 저장 후 로그인 화면 열기 */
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
        menu.add(0, 3, 2, "자동 새로고침 끄기");
        menu.add(0, 4, 3, "다시 로그인 (키 링크)");
        menu.add(0, 5, 4, "로그아웃 (쿠키 삭제)");
        menu.add(0, 6, 5, "업데이트 확인 (v" + BuildConfig.VERSION_CODE + ")");
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        menu.findItem(3).setTitle(autoRefresh ? "자동 새로고침 끄기" : "자동 새로고침 켜기 (1분)");
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        switch (item.getItemId()) {
            case 1: web.reload(); return true;
            case 2: web.loadUrl(STATUS_URL); return true;
            case 3: autoRefresh = !autoRefresh; invalidateOptionsMenu(); return true;
            case 4: askJoinUrl(); return true;
            case 5:
                CookieManager.getInstance().removeAllCookies(v -> CookieManager.getInstance().flush());
                web.clearCache(true);
                askJoinUrl();
                return true;
            case 6: updater.check(true); return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    public void onBackPressed() {
        if (web.canGoBack()) web.goBack(); else super.onBackPressed();
    }

    @Override protected void onResume() {
        super.onResume();
        web.onResume();
        handler.removeCallbacks(refreshTask);
        handler.postDelayed(refreshTask, AUTO_REFRESH_MS);
    }

    @Override protected void onPause() {
        handler.removeCallbacks(refreshTask);
        web.onPause();
        CookieManager.getInstance().flush();
        super.onPause();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }
}
