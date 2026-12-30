package kr.ckj.epicro;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * GitHub Releases 최신 버전 확인 → 새 버전이면 바뀐 점을 보여 주고, [업데이트]는 브라우저로 APK 받기 (설치는 사용자가 직접).
 * 릴리스 태그 형식: v{versionCode}  (예: v12)
 */
public class Updater {

    static final String REPO = "kyungjo62-max/EpicroViewer";
    // 최근 릴리스 목록 (새 버전 찾기 + 건너뛴 버전들의 바뀐 점까지 한 번에)
    private static final String API = "https://api.github.com/repos/" + REPO + "/releases?per_page=15";

    private final Activity act;
    private final Handler main = new Handler(Looper.getMainLooper());

    Updater(Activity act) { this.act = act; }

    private static final long AUTO_EVERY = 6 * 3600_000L; // 켜둔 채·돌아올 때 저절로 확인은 마지막 확인 뒤 6시간마다
    private boolean running;          // 확인 중 (켤 때·돌아올 때가 겹쳐도 한 번만)
    private AlertDialog dialog;       // 떠 있는 업데이트 창 (두 번 뜨지 않게)

    /**
     * 저절로 확인.
     * @param launch true = 앱을 새로 켬 → 항상 바로 확인. false = 돌아옴·켜둔 채 → 마지막으로 확인된 뒤 6시간 지났을 때만
     */
    void autoCheck(boolean launch) {
        long last = act.getSharedPreferences("epicro", android.content.Context.MODE_PRIVATE).getLong("upd_checked", 0);
        if (!launch && System.currentTimeMillis() - last < AUTO_EVERY) return;
        check(false);
    }

    /** GitHub 에서 받은 새 버전 정보. code 0 = 새 버전 없음 */
    static final class Latest {
        int code; String url;
        final java.util.TreeMap<Integer, String> notes = new java.util.TreeMap<>(java.util.Collections.reverseOrder()); // 새 버전부터
    }

    /** 릴리스 목록을 받아 지금보다 새 버전 정리 (네트워크: 따로 스레드에서) */
    static Latest fetch(android.content.Context c) throws Exception {
        JSONArray list = new JSONArray(releases(c));
        prefs(c).edit().putLong("upd_checked", System.currentTimeMillis()).apply(); // 받아 왔을 때만 기록 (망이 없어 실패하면 다음에 다시)
        int current = BuildConfig.VERSION_CODE;
        Latest l = new Latest();
        for (int r = 0; r < list.length(); r++) {
            JSONObject rel = list.getJSONObject(r);
            if (rel.optBoolean("draft") || rel.optBoolean("prerelease")) continue;
            int v;
            try { v = Integer.parseInt(rel.optString("tag_name", "").replaceAll("[^0-9]", "")); } catch (Exception e) { continue; }
            if (v <= current) continue;
            l.notes.put(v, rel.optString("body", ""));
            if (v > l.code) {
                String apk = null;
                JSONArray assets = rel.optJSONArray("assets");
                if (assets != null) for (int i = 0; i < assets.length(); i++) {
                    JSONObject a = assets.getJSONObject(i);
                    if (a.optString("name").endsWith(".apk")) { apk = a.optString("browser_download_url"); break; }
                }
                if (apk != null) { l.code = v; l.url = apk; }
            }
        }
        return l;
    }

    private static final Object RELEASES_LOCK = new Object(); // 앱 화면·알림 서비스가 동시에 확인해도 파일이 엉키지 않게

    /**
     * 릴리스 목록 (JSON). 지난번 응답 표시(ETag)를 보내 "바뀌었나?"만 물음 →
     * 안 바뀌었으면(304) 저장해 둔 목록을 씀: GitHub 의 시간당 확인 한도에 세지 않고 데이터도 거의 안 씀
     */
    static String releases(android.content.Context c) throws Exception {
        synchronized (RELEASES_LOCK) {
            java.io.File f = new java.io.File(c.getFilesDir(), "releases.json");
            String etag = f.exists() ? prefs(c).getString("upd_etag", null) : null;
            HttpURLConnection h = connect(API, etag);
            try {
                int code = h.getResponseCode();
                if (BuildConfig.SELFTEST) android.util.Log.i("epicro", "SELFTEST releases HTTP " + code + (etag != null ? " (etag)" : ""));
                if (code == 304 && f.exists()) return new String(readAll(new java.io.FileInputStream(f)), "UTF-8");
                if (code / 100 != 2) throw new Exception("HTTP " + code);
                byte[] body = readAll(h.getInputStream());
                java.io.File tmp = new java.io.File(c.getFilesDir(), "releases.json.tmp");
                try (java.io.FileOutputStream o = new java.io.FileOutputStream(tmp)) { o.write(body); }
                if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f); }
                String tag = h.getHeaderField("ETag");
                prefs(c).edit().putString("upd_etag", tag).apply();
                return new String(body, "UTF-8");
            } finally { h.disconnect(); }
        }
    }

    static android.content.SharedPreferences prefs(android.content.Context c) {
        return c.getSharedPreferences("epicro", android.content.Context.MODE_PRIVATE);
    }

    /** @param manual true면 "최신 버전입니다"/오류도 알려줌 (메뉴 [업데이트 확인]: 언제든) */
    void check(boolean manual) {
        if (running) { if (manual) toast("업데이트 확인 중…"); return; }
        running = true;
        new Thread(() -> {
            try {
                Latest l = fetch(act);
                int current = BuildConfig.VERSION_CODE;
                if (l.code > current && l.url != null) {
                    final CharSequence what = changes(l.notes);
                    main.post(() -> askUpdate(l.code, current, l.url, what));
                } else {
                    cancelNotice(act);
                    if (manual) toast("최신 버전입니다 (" + shown(current) + ")");
                    main.post(() -> askRemoveObtainium(false));
                }
            } catch (Exception e) {
                if (manual) toast("업데이트 확인 실패: " + e.getMessage());
            } finally {
                main.post(() -> running = false);
            }
        }).start();
    }

    // ── 새 버전 알림 (앱을 안 열어도: 알림 서비스가 6시간마다) ──
    static final String CH_UPDATE = "update_v1";
    static final int NID_UPDATE = 10;

    /** 알림 서비스에서 (네트워크: 따로 스레드에서) */
    static void backgroundCheck(android.content.Context ctx) {
        android.content.Context c = ctx.getApplicationContext();
        try {
            Latest l = fetch(c);
            if (l.code <= BuildConfig.VERSION_CODE || l.url == null) { cancelNotice(c); return; }
            if (prefs(c).getInt("upd_noti_code", 0) == l.code) return; // 이 버전은 이미 알림(또는 업데이트 창)으로 알렸음
            notice(c, l.code, l.url, changes(l.notes));
        } catch (Exception ignored) { }
    }

    /** "새 버전 vN" 알림 → 누르면 앱의 업데이트 창 (바뀐 점 보고 [업데이트] → 앱이 받음. 업데이트 창과 같은 길) */
    static void notice(android.content.Context c, int code, String url, CharSequence what) {
        android.app.NotificationManager nm = c.getSystemService(android.app.NotificationManager.class);
        if (nm == null) return;
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CH_UPDATE) == null) {
            nm.createNotificationChannel(new android.app.NotificationChannel(CH_UPDATE, "앱 업데이트", android.app.NotificationManager.IMPORTANCE_DEFAULT));
        }
        Intent ask = new Intent(c, MainActivity.class)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                .setData(Uri.parse("epicro-update://ask/" + code))
                .putExtra(EXTRA_ASK, true);
        android.app.PendingIntent pi = android.app.PendingIntent.getActivity(c, NID_UPDATE, ask,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT | android.app.PendingIntent.FLAG_IMMUTABLE);
        String body = what.toString().trim();
        android.app.Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new android.app.Notification.Builder(c, CH_UPDATE) : new android.app.Notification.Builder(c);
        b.setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle("새 버전 " + shown(code) + " · 눌러서 업데이트")
                .setContentText("바뀐 점을 보고 [업데이트]를 누르세요")
                .setStyle(new android.app.Notification.BigTextStyle().bigText(body + "\n\n눌러서 바뀐 점을 보고 [업데이트]를 누르세요"))
                .setContentIntent(pi)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true);
        try { nm.notify(NID_UPDATE, b.build()); prefs(c).edit().putInt("upd_noti_code", code).apply(); } catch (SecurityException ignored) { }
    }

    static void cancelNotice(android.content.Context c) {
        android.app.NotificationManager nm = c.getSystemService(android.app.NotificationManager.class);
        if (nm != null) nm.cancel(NID_UPDATE);
    }

    // ── Obtainium: 이 앱에서는 더 쓰지 않음 (조용한 설치가 Play 프로텍트 확인에 막혀 업데이트가 안 깔림) ──
    static final String[] OBT_PKGS = {"dev.imranr.obtainium", "dev.imranr.obtainium.fdroid"};

    /** 깔려 있는 Obtainium 패키지 이름 (없으면 null) */
    static String obtainiumPkg(android.content.Context c) {
        for (String p : OBT_PKGS) {
            try { c.getPackageManager().getPackageInfo(p, 0); return p; } catch (Exception ignored) { }
        }
        return null;
    }

    /** 업데이트를 확인할 때 Obtainium 이 깔려 있으면 지우라는 창을 한 번만 → 앱 정보 화면([제거]) */
    void askRemoveObtainium(boolean force) {
        if (act.isFinishing() || act.isDestroyed()) return;
        android.content.SharedPreferences p = prefs(act);
        if (!force && p.getBoolean("obt_rm_asked", false)) return;
        String pkg = obtainiumPkg(act);
        if (pkg == null && !force) return;
        if (dialog != null && dialog.isShowing()) return; // 업데이트 창이 떠 있으면 다음에
        p.edit().putBoolean("obt_rm_asked", true).remove("upd_obt").remove("upd_inapp").apply();
        final String target = pkg != null ? pkg : OBT_PKGS[0];
        dialog = new AlertDialog.Builder(act)
                .setTitle("Obtainium을 지워 주세요")
                .setMessage("이 앱의 업데이트는 이제 앱 안에서만 해요.\n\n"
                        + "Obtainium은 Play 프로텍트 확인에 막혀 업데이트를 설치하지 못해서 이 앱에서 더 쓰지 않아요. "
                        + "그대로 두면 Obtainium이 설치를 계속 시도해요.\n\n"
                        + "[지우러 가기] → [제거]를 누르면 돼요.")
                .setPositiveButton("지우러 가기", (d, w) -> {
                    try {
                        act.startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:" + target)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    } catch (Exception e) { toast("설정 → 애플리케이션 → Obtainium 에서 지워 주세요"); }
                })
                .setNegativeButton("나중에", null)
                .show();
    }

    /** 보이는 버전 (빌드 57 = 정식 v1). 속 비교는 빌드 번호로 */
    static String shown(int code) { return "v" + Math.max(1, code - BuildConfig.VERSION_BASE); }

    /** 바뀐 점 (릴리스 노트 = CHANGELOG 그 버전 칸): 버전마다 굵은 머리 + 항목. 길면 앞의 몇 개만 */
    static CharSequence changes(java.util.Map<Integer, String> notes) {
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder();
        int shown = 0;
        for (java.util.Map.Entry<Integer, String> e : notes.entrySet()) {
            if (shown == 4) { sb.append("\n\n… 그 전 버전 ").append(String.valueOf(notes.size() - 4)).append("개"); break; }
            if (sb.length() > 0) sb.append("\n\n");
            int st = sb.length();
            sb.append(shown(e.getKey()));
            sb.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), st, sb.length(), 0);
            for (String line : e.getValue().split("\n")) {
                String t = line.trim();
                if (t.isEmpty() || t.startsWith("#")) continue; // "## v54" 같은 머리줄은 위에서 씀
                if (t.startsWith("- ") || t.startsWith("* ")) t = t.substring(2);
                sb.append("\n• ").append(gist(t));
            }
            shown++;
        }
        return sb;
    }

    /** 시험 빌드에서만: 업데이트 창 모양 확인 (실제 CHANGELOG 두 칸으로) */
    void previewForTest() {
        java.util.TreeMap<Integer, String> m = new java.util.TreeMap<>(java.util.Collections.reverseOrder());
        m.put(BuildConfig.VERSION_CODE + 2, "## v55\n- 처음 실행할 때 앱 안내 한 장 (앱이 하는 일·보내는 정보·업데이트·배터리·지우기, 이용약관·개인정보처리방침 링크). [확인했어요]를 누르면 다시 안 뜨고, ⋮ 메뉴 [앱 안내 · 약관]에서 다시 볼 수 있음\n- 업데이트 창에 바뀐 점 표시 (건너뛴 버전까지 새 버전부터)\n- 시험용 기능은 시험 빌드에만 넣음 — 배포 앱은 어디서 실행하든 똑같이 동작 (에뮬레이터 검사 코드 없앰)\n- \"고정 알림 숨기기\" 안내 창이 저절로 뜨지 않게 (⋮ 메뉴에는 그대로)\n\n");
        m.put(BuildConfig.VERSION_CODE + 1, "## v54\n- 오토 마우스 줄이 깨져 화면을 많이 가리던 것 고침 (사이트가 선택 칸을 폭 100% 로 그려 이름·글자가 세로로 쪼개짐) → 다른 매크로 줄과 같은 한 줄 높이\n- 오토 마우스 자리 고정: [시작]을 누를 때 마우스 자리를 기억해 매번 그 자리로 옮긴 뒤 누름 (중간에 커서가 움직여도 같은 자리)\n- 오토 마우스 일시정지: 앱을 나가거나·화면이 꺼지거나·원격이 끊기거나·보는 화면(창/모니터)이 바뀌면 멈추고, 게임 화면 위 [▶ 계속]을 눌러야 이어서 누름 (시작한 창·화면에서만). [끝내기]·30분 자동 종료면 완전히 끝\n\n");
        askUpdate(BuildConfig.VERSION_CODE + 2, BuildConfig.VERSION_CODE, "https://github.com/" + REPO, changes(m));
    }

    /** 한 줄 요약: 괄호·줄표 뒤 자세한 설명은 빼고, 그래도 길면 줄임 (읽기 편하게) */
    static String gist(String t) {
        for (String cut : new String[]{" (", " — ", " → ", ": "}) { int i = t.indexOf(cut); if (i > 8) t = t.substring(0, i); }
        return t.length() > 60 ? t.substring(0, 58) + "…" : t;
    }

    private void askUpdate(int latest, int current, String url, CharSequence what) {
        if (act.isFinishing() || act.isDestroyed() || (dialog != null && dialog.isShowing())) return;
        cancelNotice(act);
        prefs(act).edit().putInt("upd_noti_code", latest).apply(); // 창으로 알렸으니 같은 버전 알림은 안 띄움
        android.text.SpannableStringBuilder msg = new android.text.SpannableStringBuilder(shown(current) + " → " + shown(latest));
        if (what.length() > 0) msg.append("\n\n").append(what);
        dialog = new AlertDialog.Builder(act)
                .setTitle("새 버전 · 바뀐 점")
                .setMessage(msg)
                .setPositiveButton("업데이트", (d, w) -> startDownload(url, latest))
                .setNegativeButton("나중에", null)
                .show();
    }

    /**
     * [업데이트]: 안드로이드 다운로드로 받음 (크롬으로 넘어가지 않고, 크롬의 "위험할 수 있는 파일" 확인도 없음).
     * 다 받으면 이 앱이 "받기 완료 · 눌러서 설치" 알림을 띄움 → 누르면 다운로드 목록(내 파일) → 파일을 눌러 설치.
     * 이 앱은 설치 권한이 없어 설치 화면을 직접 열면 안드로이드가 말없이 닫음 → 설치 화면은 내 파일(설치 권한 있음)이 열게 함.
     * 다운로드를 못 쓰면(안드로이드 9 이하·꺼져 있음) 크롬으로
     */
    private void startDownload(String url, int code) {
        try {
            if (!trusted(new URL(url))) throw new Exception("허용되지 않은 주소");
        } catch (Exception e) { toast("업데이트를 열 수 없습니다: " + e.getMessage()); return; }
        if (Build.VERSION.SDK_INT >= 29 && url.endsWith(".apk") && downloadInApp(url, code)) return;
        try {
            act.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE));
            toast("받기가 끝나면 알림(또는 다운로드)에서 파일을 눌러 설치하세요");
        } catch (Exception e) {
            toast("업데이트를 열 수 없습니다: " + e.getMessage());
        }
    }

    /** 시험 빌드에서만: 다운로드 관리자로 받기 → 알림 누르기 확인 */
    void downloadForTest(String url, int code) { if (BuildConfig.SELFTEST) startDownload(url, code); }

    /** 시험 빌드에서만: 1.5초 만에 다 받은 상황. old = 고치기 전처럼 "받는 중" 문구를 안 지움 */
    void waitingForTest(boolean old) {
        if (!BuildConfig.SELFTEST) return;
        showWaiting("받는 중이에요…");
        main.postDelayed(() -> { if (!old) hideWaiting(); openDownloaded("epicro-v15.apk", null); }, 1500);
    }

    /** 다운로드 관리자로 받기 시작. 같은 버전을 받는 중이면 그대로 두고, 예전에 받은 파일은 지우고 새로 받음 (227KB 라 금방) */
    private boolean downloadInApp(String url, int code) {
        try {
            android.app.DownloadManager dm = act.getSystemService(android.app.DownloadManager.class);
            if (dm == null) return false;
            android.content.SharedPreferences p = prefs(act);
            long prev = p.getLong("upd_dl_id", -1);
            if (prev >= 0) {
                int st = -1;
                try (android.database.Cursor cu = dm.query(new android.app.DownloadManager.Query().setFilterById(prev))) {
                    if (cu != null && cu.moveToFirst()) st = cu.getInt(cu.getColumnIndexOrThrow(android.app.DownloadManager.COLUMN_STATUS));
                }
                boolean running = st == android.app.DownloadManager.STATUS_PENDING || st == android.app.DownloadManager.STATUS_RUNNING
                        || st == android.app.DownloadManager.STATUS_PAUSED;
                if (running && p.getInt("upd_dl_code", 0) == code) { showWaiting("이미 받는 중이에요"); return true; }
                // 같은 버전을 이미 다 받아 둠 (받기 완료 알림을 안 누르고 앱을 다시 켠 경우 등): 다시 받지 않고 바로 다운로드 목록
                if (st == android.app.DownloadManager.STATUS_SUCCESSFUL && p.getInt("upd_dl_code", 0) == code && fileThere(dm, prev)) {
                    openDownloaded("epicro-" + shown(code) + ".apk", url);
                    return true;
                }
                dm.remove(prev); // 지난번에 받은 파일·기록 지움 (다운로드 폴더에 쌓이지 않게)
            }
            android.app.DownloadManager.Request r = new android.app.DownloadManager.Request(Uri.parse(url))
                    .setTitle("epicro-" + shown(code) + ".apk") // 다운로드 목록에 이 이름으로 보임 (알림 안내와 같게)
                    .setDescription("epicro 상태 업데이트 받는 중")
                    .setMimeType("application/vnd.android.package-archive")
                    // 받는 동안만 보임. 다 받으면 이 앱 알림으로 (안드로이드 완료 알림은 폰에 따라 눌러도 설치가 안 열림)
                    .setNotificationVisibility(android.app.DownloadManager.Request.VISIBILITY_VISIBLE)
                    .setDestinationInExternalPublicDir(android.os.Environment.DIRECTORY_DOWNLOADS, "epicro-" + shown(code) + ".apk");
            long id = dm.enqueue(r);
            p.edit().putLong("upd_dl_id", id).putInt("upd_dl_code", code).putString("upd_dl_url", url).apply();
            showWaiting("받는 중이에요…");
            watchDownload(id, code, url);
            return true;
        } catch (Exception e) { return false; } // 다운로드 관리자가 꺼져 있는 등 → 크롬으로
    }

    /**
     * 업데이트 설치가 끝났으면(지금 버전 ≥ 받은 버전) 받아 둔 APK 를 지움 (다운로드 폴더에 남지 않게).
     * 앱이 업데이트되면(BootReceiver) + 앱을 켤 때. 아직 설치 안 했으면(받은 버전이 더 새것) 그대로 둠
     */
    static void cleanupInstalled(android.content.Context c) {
        android.content.SharedPreferences p = prefs(c);
        long id = p.getLong("upd_dl_id", -1);
        if (id < 0 || BuildConfig.VERSION_CODE < p.getInt("upd_dl_code", Integer.MAX_VALUE)) return;
        try {
            android.app.DownloadManager dm = c.getSystemService(android.app.DownloadManager.class);
            if (dm != null) dm.remove(id); // 파일과 다운로드 기록 모두 지움
        } catch (Exception ignored) { }
        p.edit().remove("upd_dl_id").remove("upd_dl_code").remove("upd_dl_url").remove("upd_dl_handled").apply();
        cancelNotice(c); // "받기 완료" 알림이 남아 있으면
    }

    /** 지금 앱이 지켜보는 다운로드 (받기 완료 알림은 이 앱이 안 보일 때만) */
    static volatile long pollingId = -1;

    private static int status(android.app.DownloadManager dm, long id) {
        try (android.database.Cursor cu = dm.query(new android.app.DownloadManager.Query().setFilterById(id))) {
            if (cu != null && cu.moveToFirst()) return cu.getInt(cu.getColumnIndexOrThrow(android.app.DownloadManager.COLUMN_STATUS));
        } catch (Exception ignored) { }
        return -1;
    }

    /**
     * 받는 동안 1초마다 확인 (다 받았다는 신호를 기다리지 않음). 다 받았을 때 앱을 보고 있으면 바로 다운로드 목록(내 파일),
     * 나가 있으면 "받기 완료" 알림. 2분 넘게 걸리면 알림(받는 쪽)에 맡김
     */
    private void watchDownload(long id, int code, String url) {
        android.app.DownloadManager dm = act.getSystemService(android.app.DownloadManager.class);
        if (dm == null) return;
        pollingId = id;
        final long until = android.os.SystemClock.elapsedRealtime() + 120_000L;
        main.postDelayed(new Runnable() {
            @Override public void run() {
                if (pollingId != id) return; // 새로 받기 시작함
                int st = status(dm, id);
                boolean ok = st == android.app.DownloadManager.STATUS_SUCCESSFUL;
                if (ok || st == android.app.DownloadManager.STATUS_FAILED) {
                    boolean here = MainActivity.visible && !act.isFinishing() && !act.isDestroyed();
                    if (here) prefs(act).edit().putLong("upd_dl_handled", id).apply(); // 지켜보기를 끝내기 전에 표시 (그 틈에 온 신호가 알림을 띄우지 않게)
                    pollingId = -1;
                    hideWaiting(); // 다 받았는데 "받는 중이에요…"가 내 파일 위에 남아 있지 않게
                    if (here) {
                        cancelNotice(act); // 신호가 먼저 와서 알림이 떴으면 지움
                        openDownloaded(ok ? "epicro-" + shown(code) + ".apk" : "", url);
                    } else {
                        android.content.Context app = act.getApplicationContext();
                        new Thread(() -> downloadFinished(app, id)).start();
                    }
                    return;
                }
                if (st < 0 || android.os.SystemClock.elapsedRealtime() > until) { pollingId = -1; return; }
                main.postDelayed(this, 1000);
            }
        }, 800);
    }

    /** 받아 둔 파일이 아직 있는지 (사용자가 지웠을 수 있음) */
    private boolean fileThere(android.app.DownloadManager dm, long id) {
        try {
            Uri u = dm.getUriForDownloadedFile(id);
            if (u == null) return false;
            try (android.os.ParcelFileDescriptor fd = act.getContentResolver().openFileDescriptor(u, "r")) {
                return fd != null && fd.getStatSize() > 0;
            }
        } catch (Exception e) { return false; }
    }

    /** 다 받음 (UpdateDownloadReceiver, 작업 스레드): 이 앱이 시작한 다운로드면 알림. 실패면 크롬으로 받기 알림 */
    static synchronized void downloadFinished(android.content.Context c, long id) {
        android.content.SharedPreferences p = prefs(c);
        if (id != p.getLong("upd_dl_id", -1)) return; // 다른 다운로드
        if (MainActivity.visible && pollingId == id) return; // 앱을 보는 중: 지켜보던 쪽이 바로 다운로드 목록을 엶
        if (id == p.getLong("upd_dl_handled", -1)) return; // 이미 다운로드 목록을 열었거나 알림을 띄움 (위 확인 뒤에 봐야 함: 지켜보던 쪽은 표시한 뒤 끝냄)
        int code = p.getInt("upd_dl_code", 0);
        String url = p.getString("upd_dl_url", null);
        android.app.DownloadManager dm = c.getSystemService(android.app.DownloadManager.class);
        int st = -1;
        if (dm != null) try (android.database.Cursor cu = dm.query(new android.app.DownloadManager.Query().setFilterById(id))) {
            if (cu != null && cu.moveToFirst()) st = cu.getInt(cu.getColumnIndexOrThrow(android.app.DownloadManager.COLUMN_STATUS));
        }
        boolean ok = st == android.app.DownloadManager.STATUS_SUCCESSFUL;
        if (!ok && st != android.app.DownloadManager.STATUS_FAILED) return; // 아직 받는 중 등
        android.app.NotificationManager nm = c.getSystemService(android.app.NotificationManager.class);
        if (nm == null) return;
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CH_UPDATE) == null)
            nm.createNotificationChannel(new android.app.NotificationChannel(CH_UPDATE, "앱 업데이트", android.app.NotificationManager.IMPORTANCE_DEFAULT));
        String name = "epicro-" + shown(code) + ".apk";
        Intent open = new Intent(c, MainActivity.class)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                .setData(Uri.parse("epicro-update://" + id))
                .putExtra(EXTRA_INSTALL, ok ? name : "").putExtra(EXTRA_URL, url);
        android.app.PendingIntent pi = android.app.PendingIntent.getActivity(c, NID_UPDATE, open,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT | android.app.PendingIntent.FLAG_IMMUTABLE);
        android.app.Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new android.app.Notification.Builder(c, CH_UPDATE) : new android.app.Notification.Builder(c);
        b.setSmallIcon(ok ? android.R.drawable.stat_sys_download_done : android.R.drawable.stat_sys_warning)
                .setContentTitle(ok ? "epicro 상태 " + shown(code) + " 받기 완료 · 눌러서 설치" : "업데이트 받기 실패 · 눌러서 크롬으로 받기")
                .setContentText(ok ? "다운로드 목록에서 " + name + " 를 누르면 설치돼요" : "크롬으로 다시 받아요")
                .setContentIntent(pi)
                .setAutoCancel(true);
        try { nm.notify(NID_UPDATE, b.build()); p.edit().putLong("upd_dl_handled", id).apply(); } catch (SecurityException ignored) { }
    }

    static final String EXTRA_INSTALL = "upd_install", EXTRA_URL = "upd_url", EXTRA_ASK = "upd_ask";

    /**
     * "받기 완료" 알림을 누름 (MainActivity): 다운로드 목록(내 파일)을 열어 파일을 누르게 함.
     * 목록을 못 열거나 받기가 실패했으면 크롬으로 받기
     */
    void openDownloaded(String name, String url) {
        if (name != null && !name.isEmpty()) {
            try {
                act.startActivity(new Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                android.content.SharedPreferences p = prefs(act);
                toast(name + " 를 누르면 설치돼요" + (p.getBoolean("upd_files_used", false) ? "" : "\n(처음 한 번은 [설정] → '이 출처 허용'을 켜 주세요)"));
                p.edit().putBoolean("upd_files_used", true).apply();
                return;
            } catch (Exception ignored) { } // 다운로드 목록 화면이 없는 폰 → 크롬으로
        }
        if (url == null) { toast("업데이트 창에서 [업데이트]를 다시 눌러 주세요"); return; }
        try {
            if (!trusted(new URL(url))) throw new Exception("허용되지 않은 주소");
            act.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE));
            toast("받기가 끝나면 알림(또는 다운로드)에서 파일을 눌러 설치하세요");
        } catch (Exception e) { toast("업데이트를 열 수 없습니다: " + e.getMessage()); }
    }

    /** 업데이트는 GitHub 에서만 받음 (https, github.com / *.githubusercontent.com). 넘겨주기(리다이렉트) 뒤 주소도 확인 */
    static boolean trusted(URL u) {
        if (u == null || !"https".equals(u.getProtocol())) return false;
        String h = u.getHost() == null ? "" : u.getHost().toLowerCase(java.util.Locale.ROOT);
        return h.equals("github.com") || h.equals("api.github.com") || h.endsWith(".githubusercontent.com");
    }

    /** GitHub 에만 연결 (넘겨주기 뒤 주소도 확인). 응답 코드 확인은 부르는 쪽에서 */
    private static HttpURLConnection connect(String url, String etag) throws Exception {
        URL u = new URL(url);
        if (!trusted(u)) throw new Exception("허용되지 않은 주소");
        HttpURLConnection c = (HttpURLConnection) u.openConnection();
        c.setInstanceFollowRedirects(true);
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setRequestProperty("Accept", "application/vnd.github+json, application/octet-stream");
        c.setRequestProperty("User-Agent", "EpicroViewer");
        if (etag != null) c.setRequestProperty("If-None-Match", etag);
        try {
            c.getResponseCode();
            if (!trusted(c.getURL())) throw new Exception("허용되지 않은 주소");
        } catch (Exception e) { c.disconnect(); throw e; }
        return c;
    }

    private static byte[] get(String url) throws Exception {
        HttpURLConnection c = connect(url, null);
        try {
            int code = c.getResponseCode();
            if (code / 100 != 2) throw new Exception("HTTP " + code); // 실패 응답이어도 아래 finally 에서 연결을 닫음
            return readAll(c.getInputStream());
        } finally { c.disconnect(); }
    }

    private static byte[] readAll(InputStream in) throws Exception {
        try (InputStream i = in) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = i.read(buf)) > 0) b.write(buf, 0, n);
            return b.toByteArray();
        }
    }

    private Toast waiting; // 떠 있는 "받는 중" 문구 (다 받으면 바로 지움)

    private void showWaiting(String m) {
        main.post(() -> { hideWaiting(); waiting = Toast.makeText(act, m, Toast.LENGTH_LONG); waiting.show(); });
    }

    private void hideWaiting() { if (waiting != null) { waiting.cancel(); waiting = null; } }

    private void toast(String m) {
        main.post(() -> Toast.makeText(act, m, Toast.LENGTH_LONG).show());
    }
}
