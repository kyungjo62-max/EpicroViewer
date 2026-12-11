package kr.ckj.epicro;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * GitHub Releases 최신 버전 확인 → 새 버전이면 APK 받아서 설치.
 * 릴리스 태그 형식: v{versionCode}  (예: v12)
 */
public class Updater {

    static final String REPO = "kyungjo62-max/EpicroViewer";
    static final String ACTION_INSTALL_STATUS = "kr.ckj.epicro.INSTALL_STATUS";
    private static final String API = "https://api.github.com/repos/" + REPO + "/releases/latest";

    private final Activity act;
    private final Handler main = new Handler(Looper.getMainLooper());

    Updater(Activity act) { this.act = act; }

    /** @param manual true면 "최신 버전입니다"/오류도 알려줌 */
    void check(boolean manual) {
        new Thread(() -> {
            try {
                JSONObject rel = new JSONObject(new String(get(API), "UTF-8"));
                String tag = rel.optString("tag_name", "");
                int latest = Integer.parseInt(tag.replaceAll("[^0-9]", ""));
                int current = BuildConfig.VERSION_CODE;
                String apkUrl = null;
                JSONArray assets = rel.optJSONArray("assets");
                if (assets != null) for (int i = 0; i < assets.length(); i++) {
                    JSONObject a = assets.getJSONObject(i);
                    if (a.optString("name").endsWith(".apk")) { apkUrl = a.optString("browser_download_url"); break; }
                }
                final String url = apkUrl;
                if (latest > current && url != null) {
                    main.post(() -> askUpdate(latest, current, url));
                } else if (manual) {
                    toast("최신 버전입니다 (v" + current + ")");
                }
            } catch (Exception e) {
                if (manual) toast("업데이트 확인 실패: " + e.getMessage());
            }
        }).start();
    }

    private void askUpdate(int latest, int current, String url) {
        if (act.isFinishing()) return;
        new AlertDialog.Builder(act)
                .setTitle("새 버전이 있습니다")
                .setMessage("현재 v" + current + " → 최신 v" + latest + "\n지금 업데이트할까요?")
                .setPositiveButton("업데이트", (d, w) -> startDownload(url))
                .setNegativeButton("나중에", null)
                .show();
    }

    private void startDownload(String url) {
        if (Build.VERSION.SDK_INT >= 26 && !act.getPackageManager().canRequestPackageInstalls()) {
            Toast.makeText(act, "이 앱의 '출처를 알 수 없는 앱 설치'를 허용한 뒤 다시 시도하세요", Toast.LENGTH_LONG).show();
            act.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + act.getPackageName())));
            return;
        }
        toast("다운로드 중…");
        new Thread(() -> {
            try {
                PackageInstaller pi = act.getPackageManager().getPackageInstaller();
                PackageInstaller.SessionParams params =
                        new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                int id = pi.createSession(params);
                boolean committed = false;
                try (PackageInstaller.Session s = pi.openSession(id)) {
                    HttpURLConnection c = open(url);
                    try (InputStream in = c.getInputStream();
                         OutputStream out = s.openWrite("epicro.apk", 0, -1)) {
                        byte[] buf = new byte[64 * 1024];
                        int n;
                        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                        s.fsync(out);
                    } finally { c.disconnect(); }

                    Intent cb = new Intent(act, MainActivity.class).setAction(ACTION_INSTALL_STATUS)
                            .putExtra(MainActivity.EXTRA_TOKEN, MainActivity.token(act));
                    int flags = PendingIntent.FLAG_UPDATE_CURRENT;
                    if (Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_MUTABLE;
                    PendingIntent p = PendingIntent.getActivity(act, 0, cb, flags);
                    s.commit(p.getIntentSender());
                    committed = true;
                } finally {
                    if (!committed) try { pi.abandonSession(id); } catch (Exception ignored) { } // 받다 실패한 임시 파일 정리
                }
            } catch (Exception e) {
                toast("업데이트 실패: " + e.getMessage());
            }
        }).start();
    }

    /** MainActivity.onNewIntent 에서 호출 */
    void onInstallStatus(Intent i) {
        int status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = i.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) act.startActivity(confirm);
        } else if (status != PackageInstaller.STATUS_SUCCESS) {
            String msg = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
            String hint = status == PackageInstaller.STATUS_FAILURE_CONFLICT
                    || status == PackageInstaller.STATUS_FAILURE_INCOMPATIBLE
                    ? "\n(서명 불일치: 기존 앱을 지우고 새로 설치해야 합니다)" : "";
            new AlertDialog.Builder(act).setTitle("설치 실패")
                    .setMessage((msg == null ? "" : msg) + hint)
                    .setPositiveButton("확인", null).show();
        }
    }

    /** 업데이트는 GitHub 에서만 받음 (https, github.com / *.githubusercontent.com). 넘겨주기(리다이렉트) 뒤 주소도 확인 */
    static boolean trusted(URL u) {
        if (u == null || !"https".equals(u.getProtocol())) return false;
        String h = u.getHost() == null ? "" : u.getHost().toLowerCase(java.util.Locale.ROOT);
        return h.equals("github.com") || h.equals("api.github.com") || h.endsWith(".githubusercontent.com");
    }

    private HttpURLConnection open(String url) throws Exception {
        URL u = new URL(url);
        if (!trusted(u)) throw new Exception("허용되지 않은 주소");
        HttpURLConnection c = (HttpURLConnection) u.openConnection();
        c.setInstanceFollowRedirects(true);
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setRequestProperty("Accept", "application/vnd.github+json, application/octet-stream");
        c.setRequestProperty("User-Agent", "EpicroViewer");
        int code = c.getResponseCode();
        if (!trusted(c.getURL())) { c.disconnect(); throw new Exception("허용되지 않은 주소"); }
        if (code / 100 != 2) throw new Exception("HTTP " + code);
        return c;
    }

    private byte[] get(String url) throws Exception {
        HttpURLConnection c = open(url);
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
            return b.toByteArray();
        } finally { c.disconnect(); }
    }

    private void toast(String m) {
        main.post(() -> Toast.makeText(act, m, Toast.LENGTH_LONG).show());
    }
}
