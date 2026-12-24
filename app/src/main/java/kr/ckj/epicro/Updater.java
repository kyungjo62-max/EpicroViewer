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
                    if (!manual && holdForObtainium(act, l.code)) return; // Obtainium 이 설치할 차례 (6시간까지)
                    final CharSequence what = changes(l.notes);
                    main.post(() -> askUpdate(l.code, current, l.url, what));
                } else {
                    cancelNotice(act);
                    if (manual) toast("최신 버전입니다 (" + shown(current) + ")");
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

    /** 알림 서비스에서 (네트워크: 따로 스레드에서). Obtainium 이 맡고 있으면 안 함 */
    static void backgroundCheck(android.content.Context ctx) {
        android.content.Context c = ctx.getApplicationContext();
        try {
            Latest l = fetch(c);
            if (l.code <= BuildConfig.VERSION_CODE || l.url == null) { cancelNotice(c); return; }
            if (holdForObtainium(c, l.code)) return; // Obtainium 이 설치할 차례 (6시간까지)
            if (prefs(c).getInt("upd_noti_code", 0) == l.code) return; // 이 버전은 이미 알림(또는 업데이트 창)으로 알렸음
            notice(c, l.code, l.url, changes(l.notes));
        } catch (Exception ignored) { }
    }

    /** "새 버전 vN" 알림 → 누르면 브라우저로 APK 받기 */
    static void notice(android.content.Context c, int code, String url, CharSequence what) {
        android.app.NotificationManager nm = c.getSystemService(android.app.NotificationManager.class);
        if (nm == null) return;
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CH_UPDATE) == null) {
            nm.createNotificationChannel(new android.app.NotificationChannel(CH_UPDATE, "앱 업데이트", android.app.NotificationManager.IMPORTANCE_DEFAULT));
        }
        String obt = obtainiumRoute(c);
        Intent open = obt != null ? obtainiumOpen(c, obt) : null;
        if (open == null) open = new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        android.app.PendingIntent pi = android.app.PendingIntent.getActivity(c, NID_UPDATE, open,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT | android.app.PendingIntent.FLAG_IMMUTABLE);
        boolean viaObt = obt != null && open.getData() == null;
        String body = what.toString().trim();
        android.app.Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new android.app.Notification.Builder(c, CH_UPDATE) : new android.app.Notification.Builder(c);
        b.setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle("새 버전 " + shown(code) + (viaObt ? " · Obtainium으로 업데이트" : " · 눌러서 받기"))
                .setContentText(viaObt ? "눌러서 Obtainium에서 [업데이트] (한 번 하면 다음부터 저절로)" : "받기가 끝나면 파일을 눌러 설치하세요")
                .setStyle(new android.app.Notification.BigTextStyle().bigText(body + (viaObt
                        ? "\n\n눌러서 Obtainium에서 [업데이트]를 누르세요. 한 번 하면 다음부터는 저절로 설치돼요"
                        : "\n\n눌러서 받고, 받기가 끝나면 파일을 눌러 설치하세요")))
                .setContentIntent(pi)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true);
        try { nm.notify(NID_UPDATE, b.build()); prefs(c).edit().putInt("upd_noti_code", code).apply(); } catch (SecurityException ignored) { }
    }

    static void cancelNotice(android.content.Context c) {
        android.app.NotificationManager nm = c.getSystemService(android.app.NotificationManager.class);
        if (nm != null) nm.cancel(NID_UPDATE);
    }

    // ── Obtainium (원하는 사람만): GitHub 릴리스를 지켜보다 알려 주고 설치까지 해 주는 무료 공개 앱 ──
    static final String OBT_RELEASES = "https://api.github.com/repos/ImranR98/Obtainium/releases/latest";
    static final String OBT_PAGE = "https://github.com/ImranR98/Obtainium/releases/latest";

    static final String[] OBT_PKGS = {"dev.imranr.obtainium", "dev.imranr.obtainium.fdroid"}; // 공식 Obtainium (GitHub 판 · F-Droid 판)

    static boolean isObtainium(String pkg) {
        if (pkg == null) return false;
        for (String p : OBT_PKGS) if (p.equals(pkg)) return true;
        return false;
    }

    /** 깔려 있는 공식 Obtainium 의 패키지 이름 (없으면 null). obtainium:// 링크를 받는 다른 앱은 무시 */
    static String obtainiumPkg(android.content.Context c) {
        try {
            for (android.content.pm.ResolveInfo r : c.getPackageManager().queryIntentActivities(
                    new Intent(Intent.ACTION_VIEW, Uri.parse("obtainium://add/x")), 0)) {
                if (r.activityInfo != null && isObtainium(r.activityInfo.packageName)) return r.activityInfo.packageName;
            }
        } catch (Exception ignored) { }
        return null;
    }

    static boolean obtainiumInstalled(android.content.Context c) { return obtainiumPkg(c) != null; }

    /**
     * 업데이트를 Obtainium 으로 받을지: 공식 Obtainium 이 깔려 있고 [이 앱 추가]를 누른 적이 있으면 그 패키지 이름.
     * (크롬으로 받으면 기록상 설치한 앱이 크롬이 되어 Obtainium 이 저절로 설치하지 못함 → Obtainium 에서 한 번 설치하게)
     */
    static String obtainiumRoute(android.content.Context c) {
        return prefs(c).getBoolean("upd_obt", false) || isObtainium(installer(c)) ? obtainiumPkg(c) : null;
    }

    static final long OBT_GRACE = 6 * 3600_000L;
    /**
     * Obtainium 이 맡고 있으면 새 버전은 Obtainium 이 설치하게 기다림. 그런데 새 버전을 처음 본 지 6시간이 지나도록
     * 설치가 안 됐으면(조용한 설치가 Play 프로텍트 확인 등에 막힘) 앱도 알림 → [Obtainium으로 업데이트]
     */
    static boolean holdForObtainium(android.content.Context c, int latest) {
        if (!viaObtainium(c)) return false;
        android.content.SharedPreferences p = prefs(c);
        long now = System.currentTimeMillis();
        if (p.getInt("upd_first_code", 0) != latest) { p.edit().putInt("upd_first_code", latest).putLong("upd_first_at", now).apply(); return true; }
        return now - p.getLong("upd_first_at", now) < OBT_GRACE;
    }

    /** Obtainium 을 열어 줌 (이 앱 줄에서 [업데이트]) */
    static Intent obtainiumOpen(android.content.Context c, String pkg) {
        Intent i = c.getPackageManager().getLaunchIntentForPackage(pkg);
        return i == null ? null : i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    /** 이 앱을 마지막으로 설치(업데이트)한 앱 */
    static String installer(android.content.Context c) {
        try {
            android.content.pm.PackageManager pm = c.getPackageManager();
            if (Build.VERSION.SDK_INT >= 30) return pm.getInstallSourceInfo(c.getPackageName()).getInstallingPackageName();
            return pm.getInstallerPackageName(c.getPackageName());
        } catch (Exception e) { return null; }
    }

    /**
     * Obtainium 이 업데이트를 맡고 있나 = 이 앱을 마지막으로 설치한 게 Obtainium.
     * 그러면 앱 안의 업데이트 창·알림은 쉼 (Obtainium 에서 취소했거나 크롬으로 다시 깔면 저절로 다시 켜짐).
     * [앱 안 알림도 받기]를 골랐으면 같이 받음
     */
    static boolean viaObtainium(android.content.Context c) {
        return isObtainium(installer(c)) && !prefs(c).getBoolean("upd_inapp", false);
    }

    /** Obtainium 에 이 앱 등록 링크: 버전은 빌드 번호(= 릴리스 태그 숫자)로 맞춤 */
    static Uri obtainiumLink() {
        try {
            JSONObject settings = new JSONObject()
                    .put("installedVersionMatch", "code")      // Obtainium 최신판
                    .put("useVersionCodeAsOSVersion", true);   // 예전 판
            JSONObject app = new JSONObject()
                    .put("id", BuildConfig.APPLICATION_ID)
                    .put("url", "https://github.com/" + REPO)
                    .put("author", REPO.substring(0, REPO.indexOf('/')))
                    .put("name", "epicro 상태")
                    .put("additionalSettings", settings.toString());
            return Uri.parse("obtainium://app/" + java.net.URLEncoder.encode(app.toString(), "UTF-8").replace("+", "%20"));
        } catch (Exception e) {
            return Uri.parse("obtainium://add/https://github.com/" + REPO);
        }
    }

    /** ⋮ 메뉴 [자동 업데이트 (Obtainium)] */
    void showObtainium() {
        if (act.isFinishing() || act.isDestroyed()) return;
        String pkg = obtainiumPkg(act);
        boolean managed = isObtainium(installer(act)), both = prefs(act).getBoolean("upd_inapp", false);
        AlertDialog.Builder b = new AlertDialog.Builder(act).setTitle("자동 업데이트 (Obtainium)");
        if (pkg == null) {
            b.setMessage("Obtainium(무료 공개 앱)을 깔면 새 버전이 나올 때 알려 주고, 눌러서 바로 설치할 수 있어요. 안드로이드 12 이상은 저절로 설치도 돼요.\n\n"
                    + "원하는 사람만 쓰면 돼요. 안 깔아도 지금처럼 업데이트돼요.\n\n"
                    + "① [Obtainium 받기] → 받은 파일을 눌러 설치\n② 이 메뉴를 다시 열고 [이 앱 추가]")
                    .setPositiveButton("Obtainium 받기", (d, w) -> downloadObtainium())
                    .setNegativeButton("닫기", null);
        } else {
            String state = !managed ? "켜짐 (Obtainium으로 한 번 업데이트되면 저절로 꺼짐)"
                    : both ? "켜짐 (Obtainium과 같이 받음)" : "쉼 (Obtainium이 설치, 6시간 넘게 안 되면 앱도 알림)";
            b.setMessage("Obtainium이 깔려 있어요.\n[이 앱 추가] → Obtainium의 '앱 가져오기' 창에서 [계속]을 누르면 끝이에요.\n\n"
                    + "앱 안의 업데이트 창·알림: " + state)
                    .setPositiveButton("이 앱 추가", (d, w) -> {
                        try {
                            act.startActivity(new Intent(Intent.ACTION_VIEW, obtainiumLink()).setPackage(pkg)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); // 공식 Obtainium 으로만, 따로 열림 (돌아오면 이 앱 그대로)
                            prefs(act).edit().putBoolean("upd_obt", true).apply(); // 다음 업데이트부터 [업데이트]가 Obtainium 을 엶
                        } catch (Exception e) { toast("Obtainium을 열 수 없습니다"); }
                    })
                    .setNegativeButton("닫기", null);
            if (managed) b.setNeutralButton(both ? "앱 안 알림 끄기" : "앱 안 알림도 받기", (d, w) -> {
                prefs(act).edit().putBoolean("upd_inapp", !both).apply();
                toast(both ? "앱 안의 업데이트 창·알림을 껐어요 (Obtainium이 알려 줌)" : "앱 안의 업데이트 창·알림도 받아요");
            });
        }
        b.show();
    }

    /** Obtainium 받기: 이 폰에 맞는 APK 를 찾아 브라우저로 (못 찾으면 릴리스 페이지). 설치는 사용자가 */
    private void downloadObtainium() {
        toast("Obtainium 찾는 중…");
        new Thread(() -> {
            String url = OBT_PAGE;
            try {
                JSONArray assets = new JSONObject(new String(get(OBT_RELEASES), "UTF-8")).optJSONArray("assets");
                java.util.Map<String, String> byName = new java.util.HashMap<>();
                if (assets != null) for (int i = 0; i < assets.length(); i++) {
                    JSONObject a = assets.getJSONObject(i);
                    byName.put(a.optString("name"), a.optString("browser_download_url"));
                }
                String pick = null;
                for (String abi : Build.SUPPORTED_ABIS) { pick = byName.get("app-" + abi + "-release.apk"); if (pick != null) break; }
                if (pick == null) pick = byName.get("app-release.apk");
                if (pick != null && trusted(new URL(pick))) url = pick;
            } catch (Exception ignored) { }
            final String u = url;
            main.post(() -> {
                try {
                    act.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(u)).addCategory(Intent.CATEGORY_BROWSABLE));
                    toast(u.endsWith(".apk") ? "받기가 끝나면 파일을 눌러 설치하고, 이 메뉴에서 [이 앱 추가]를 누르세요"
                            : "맞는 파일을 못 찾았어요. 페이지에서 app-arm64-v8a-release.apk 를 받으세요");
                } catch (Exception e) { toast("브라우저를 열 수 없습니다"); }
            });
        }).start();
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
        String obt = obtainiumRoute(act);
        if (obt != null) msg.append(isObtainium(installer(act))
                ? "\n\nObtainium이 저절로 설치하지 못했어요 (Play 프로텍트 확인이 필요할 수 있어요). Obtainium에서 [업데이트]를 눌러 주세요."
                : "\n\nObtainium에서 한 번 업데이트하면 다음부터는 저절로 설치돼요.");
        AlertDialog.Builder b = new AlertDialog.Builder(act)
                .setTitle("새 버전 · 바뀐 점")
                .setMessage(msg)
                .setNegativeButton("나중에", null);
        if (obt == null) b.setPositiveButton("업데이트", (d, w) -> startDownload(url));
        else {
            b.setPositiveButton("Obtainium으로 업데이트", (d, w) -> {
                Intent i = obtainiumOpen(act, obt);
                if (i == null) { startDownload(url); return; }
                try { act.startActivity(i); toast("Obtainium에서 epicro 상태의 [업데이트]를 누르세요"); } catch (Exception e) { startDownload(url); }
            });
            b.setNeutralButton("크롬으로 받기", (d, w) -> startDownload(url));
        }
        dialog = b.show();
    }

    /** [업데이트]: 앱이 직접 설치하지 않고 크롬(기본 브라우저)으로 APK 를 받게 함 → 받은 파일을 눌러 사용자가 설치 */
    private void startDownload(String url) {
        try {
            if (!trusted(new URL(url))) throw new Exception("허용되지 않은 주소");
            act.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE));
            toast("받기가 끝나면 알림(또는 다운로드)에서 파일을 눌러 설치하세요");
        } catch (Exception e) {
            toast("업데이트를 열 수 없습니다: " + e.getMessage());
        }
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

    private void toast(String m) {
        main.post(() -> Toast.makeText(act, m, Toast.LENGTH_LONG).show());
    }
}
