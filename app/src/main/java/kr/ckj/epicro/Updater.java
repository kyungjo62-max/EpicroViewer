package kr.ckj.epicro;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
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

    /** @param manual true면 "최신 버전입니다"/오류도 알려줌 (메뉴 [업데이트 확인]: 언제든) */
    void check(boolean manual) {
        if (running) { if (manual) toast("업데이트 확인 중…"); return; }
        running = true;
        android.content.SharedPreferences p = act.getSharedPreferences("epicro", android.content.Context.MODE_PRIVATE);
        new Thread(() -> {
            try {
                JSONArray list = new JSONArray(new String(get(API), "UTF-8"));
                p.edit().putLong("upd_checked", System.currentTimeMillis()).apply(); // 받아 왔을 때만 기록 (망이 없어 실패하면 다음에 돌아올 때 다시)
                int current = BuildConfig.VERSION_CODE, latest = 0;
                String apkUrl = null;
                java.util.TreeMap<Integer, String> notes = new java.util.TreeMap<>(java.util.Collections.reverseOrder()); // 새 버전부터
                for (int r = 0; r < list.length(); r++) {
                    JSONObject rel = list.getJSONObject(r);
                    if (rel.optBoolean("draft") || rel.optBoolean("prerelease")) continue;
                    int v;
                    try { v = Integer.parseInt(rel.optString("tag_name", "").replaceAll("[^0-9]", "")); } catch (Exception e) { continue; }
                    if (v <= current) continue;
                    notes.put(v, rel.optString("body", ""));
                    if (v > latest) {
                        String apk = null;
                        JSONArray assets = rel.optJSONArray("assets");
                        if (assets != null) for (int i = 0; i < assets.length(); i++) {
                            JSONObject a = assets.getJSONObject(i);
                            if (a.optString("name").endsWith(".apk")) { apk = a.optString("browser_download_url"); break; }
                        }
                        if (apk != null) { latest = v; apkUrl = apk; }
                    }
                }
                final String url = apkUrl;
                final int newest = latest;
                final CharSequence what = changes(notes);
                if (newest > current && url != null) {
                    main.post(() -> askUpdate(newest, current, url, what));
                } else if (manual) {
                    toast("최신 버전입니다 (" + shown(current) + ")");
                }
            } catch (Exception e) {
                if (manual) toast("업데이트 확인 실패: " + e.getMessage());
            } finally {
                main.post(() -> running = false);
            }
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
        android.text.SpannableStringBuilder msg = new android.text.SpannableStringBuilder(shown(current) + " → " + shown(latest));
        if (what.length() > 0) msg.append("\n\n").append(what);
        dialog = new AlertDialog.Builder(act)
                .setTitle("새 버전 · 바뀐 점")
                .setMessage(msg)
                .setPositiveButton("업데이트", (d, w) -> startDownload(url))
                .setNegativeButton("나중에", null)
                .show();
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
