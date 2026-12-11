package kr.ckj.epicro;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.webkit.CookieManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * 상태 확인 → 직전 상태와 비교 → 바뀐 것만 알림 + 기록.
 * 알림 종류: PC 오프라인 / War3 연결 끊김 / 보스 소환 꺼짐 / 진행 멈춤 / 목둔 던전·용의 성지 입장 가능 / 가상 메모리 95%
 */
public class AlertChecker {

    static final String PREFS = "epicro_alerts";
    static final String CH_ALERTS = "alerts_v1";
    private static final String API = "https://epicro.kr/api/devices";
    private static final long OFFLINE_MS = 60_000L;   // PC 소식이 1분 넘게 없으면 오프라인
    private static final int LOG_MAX = 100;
    private static final String[] DUNGEONS = {"목둔", "용의 성지"};

    static final class Alert {
        final String title, text;
        final long when;      // 일어난 시각(추정, 폰 시계 기준)
        final boolean exact;  // when 이 정확한지 (아니면 확인 사이 어딘가)
        Alert(String title, String text, long when, boolean exact) {
            this.title = title; this.text = text; this.when = when; this.exact = exact;
        }
    }

    private final Context ctx;
    private final SharedPreferences sp;

    AlertChecker(Context ctx) {
        this.ctx = ctx.getApplicationContext();
        this.sp = this.ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static boolean enabled(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("enabled", true);
    }

    /** 서버에서 받아 확인 (백그라운드·앱 켤 때). 반환: 새 알림 수 (-1 = 실패) */
    int run() {
        long phoneNow = System.currentTimeMillis();
        JSONArray devices;
        long serverNow;
        try {
            Response r = fetch();
            if (r.code == 401 || r.code == 403) {
                if (!sp.getBoolean("auth_warned", false)) {
                    sp.edit().putBoolean("auth_warned", true).apply();
                    List<Alert> a = new ArrayList<>();
                    a.add(new Alert("로그인 필요", "알림 확인을 위해 앱을 열어 다시 로그인해 주세요.", phoneNow, true));
                    deliver(a, phoneNow, false);
                }
                return -1;
            }
            if (r.code / 100 != 2) return -1;
            sp.edit().putBoolean("auth_warned", false).apply();
            devices = new JSONArray(r.body);
            serverNow = r.serverDate > 0 ? r.serverDate : phoneNow;
        } catch (Exception e) {
            return -1;
        }
        return process(devices, serverNow, phoneNow, false, false);
    }

    /** 앱 화면에 떠 있는 사이트의 실시간 데이터로 확인 (통신 없음). 시각은 폰 기준으로 넘어옴 */
    int runWithPage(String json, boolean seen) {
        try {
            JSONArray devices = new JSONArray(json);
            long now = System.currentTimeMillis();
            return process(devices, now, now, seen, true);
        } catch (Exception e) { return -1; }
    }

    /**
     * fromPage: 앱 화면 데이터. 백그라운드에서 화면 수신이 늦어지면 PC 가 끊긴 것처럼 보이므로,
     * 화면 데이터로는 'PC 연결 끊김'을 판단하지 않음 (서버 확인에서만 판단)
     */
    private synchronized int process(JSONArray devices, long serverNow, long phoneNow, boolean seen, boolean fromPage) {
        long skew = phoneNow - serverNow; // 서버 시각 → 폰 시각 보정

        JSONObject prev;
        try { prev = new JSONObject(sp.getString("state", "{}")); } catch (Exception e) { prev = new JSONObject(); }
        long prevCheck = sp.getLong("last_check", 0);
        boolean first = prevCheck == 0;
        JSONObject next = new JSONObject();
        List<Alert> alerts = new ArrayList<>();

        try {
            for (int i = 0; i < devices.length(); i++) {
                JSONObject d = devices.getJSONObject(i);
                String id = d.optString("id");
                String dname = d.optString("name", "PC");
                JSONObject live = d.optJSONObject("live");
                long recv = live != null ? parseIso(live.optString("receivedAt")) : 0;
                boolean online = recv > 0 && serverNow - recv < OFFLINE_MS;
                JSONObject pd = prev.optJSONObject("d:" + id);

                if (fromPage && !online) { // 화면 데이터가 오래됨: 판단 보류, 직전 상태 유지
                    if (pd != null) next.put("d:" + id, pd);
                    continue;
                }

                JSONObject nd = new JSONObject();
                nd.put("online", online);
                nd.put("recv", recv);
                next.put("d:" + id, nd);

                if (pd != null && pd.optBoolean("online") && !online && recv > 0) {
                    alerts.add(new Alert("PC 연결 끊김", dname + " 소식이 끊겼습니다 (마지막 소식 기준)", recv + skew, true));
                }
                if (!online || live == null) continue; // 오프라인이면 창 상태는 비교하지 않음 (마지막 상태 유지)

                JSONObject status = live.optJSONObject("status");
                JSONArray panes = status != null ? status.optJSONArray("panes") : null;
                if (panes == null) continue;
                for (int j = 0; j < panes.length(); j++) {
                    JSONObject p = panes.getJSONObject(j);
                    String key = "p:" + id + ":" + p.optInt("index");
                    String who = p.optString("playerName", "");
                    if (who.isEmpty() || "null".equals(who)) who = "창 " + (p.optInt("index") + 1);
                    JSONObject pp = prev.optJSONObject(key);
                    JSONObject np = new JSONObject();

                    boolean connected = p.optBoolean("connected");
                    boolean boss = p.optBoolean("bossRunning");
                    boolean stalled = p.optBoolean("stalled");
                    boolean userStop = p.optBoolean("stoppedByUser");
                    double vm = p.optDouble("virtualMemoryMb", 0), vmMax = p.optDouble("virtualLimitMb", 0);
                    boolean vmHigh = vmMax > 0 && vm >= vmMax * 0.95;
                    np.put("connected", connected);
                    np.put("boss", boss);
                    np.put("stalled", stalled);
                    np.put("vmHigh", vmHigh);

                    // 던전 입장
                    JSONObject dun = new JSONObject();
                    JSONArray timers = p.optJSONArray("dungeonTimers");
                    if (timers != null) for (int k = 0; k < timers.length(); k++) {
                        JSONObject t = timers.getJSONObject(k);
                        String name = t.optString("name");
                        if (!watched(name)) continue;
                        JSONObject nt = new JSONObject();
                        nt.put("state", t.optString("state"));
                        if (!t.isNull("remainingSeconds")) nt.put("remain", t.optDouble("remainingSeconds"));
                        nt.put("recv", recv);
                        dun.put(name, nt);
                    }
                    np.put("dun", dun);
                    next.put(key, np);

                    if (pp == null) continue; // 처음 보는 창: 기준만 저장

                    if (pp.optBoolean("connected") && !connected) {
                        alerts.add(new Alert("War3 연결 끊김", who + " 창의 War3 연결이 끊겼습니다", 0, false));
                    }
                    if (connected && pp.optBoolean("boss") && !boss) {
                        alerts.add(new Alert("보스 소환 꺼짐", who + " 보스 소환이 꺼졌습니다" + (userStop ? " (직접 끔)" : ""), 0, false));
                    }
                    if (connected && !pp.optBoolean("stalled") && stalled) {
                        alerts.add(new Alert("진행 멈춤", who + " 진행이 멈췄습니다", 0, false));
                    }
                    if (!pp.optBoolean("vmHigh") && vmHigh) {
                        alerts.add(new Alert("가상 메모리 95%", String.format(Locale.KOREA, "%s 가상 메모리 %.2f / %.0f GB", who, vm / 1024, vmMax / 1024), 0, false));
                    }
                    JSONObject pdun = pp.optJSONObject("dun");
                    java.util.Iterator<String> it = dun.keys();
                    while (it.hasNext()) {
                        String name = it.next();
                        JSONObject nt = dun.getJSONObject(name);
                        JSONObject pt = pdun != null ? pdun.optJSONObject(name) : null;
                        if (!"open".equals(nt.optString("state"))) continue;
                        if (pt == null || "open".equals(pt.optString("state"))) continue;
                        // 직전에 남은 시간을 알았으면 열린 시각을 계산 (정확), 아니면 확인 사이
                        if (pt.has("remain") && pt.optLong("recv") > 0) {
                            long openAt = pt.optLong("recv") + (long) (pt.optDouble("remain") * 1000) + skew;
                            alerts.add(new Alert(name + " 입장 가능", who + " " + name + " 입장 가능", Math.min(openAt, phoneNow), true));
                        } else {
                            alerts.add(new Alert(name + " 입장 가능", who + " " + name + " 입장 가능", 0, false));
                        }
                    }
                }
            }
            // 이번에 오프라인이라 창 상태를 못 받은 PC 는 직전 창 상태를 그대로 이어감
            java.util.Iterator<String> keys = prev.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                if (k.startsWith("p:") && !next.has(k)) next.put(k, prev.get(k));
            }
        } catch (Exception e) {
            return -1;
        }

        // 정확한 시각을 모르는 알림: 직전 확인 ~ 지금 사이
        List<Alert> fixed = new ArrayList<>();
        for (Alert a : alerts) {
            if (a.exact) fixed.add(a);
            else fixed.add(new Alert(a.title, a.text, prevCheck > 0 ? prevCheck : phoneNow, false));
        }
        sp.edit().putString("state", next.toString()).putLong("last_check", phoneNow).apply();
        if (first) return 0;
        deliver(fixed, phoneNow, seen);
        return fixed.size();
    }

    private static boolean watched(String name) {
        for (String w : DUNGEONS) if (name != null && name.startsWith(w)) return true;
        return false;
    }

    /** 알림 띄우기 + 기록 */
    private void deliver(List<Alert> alerts, long now, boolean seen) {
        if (alerts.isEmpty()) return;
        createChannel(ctx);
        NotificationManager nm = ctx.getSystemService(NotificationManager.class);
        JSONArray log;
        try { log = new JSONArray(sp.getString("log", "[]")); } catch (Exception e) { log = new JSONArray(); }
        int nid = sp.getInt("next_id", 100);
        for (Alert a : alerts) {
            String when = describeWhen(a.when, a.exact, now);
            try {
                JSONObject o = new JSONObject();
                o.put("title", a.title); o.put("text", a.text);
                o.put("when", a.when); o.put("exact", a.exact);
                o.put("found", now); o.put("seen", seen);
                log.put(o);
            } catch (Exception ignored) { }
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(ctx, CH_ALERTS) : new Notification.Builder(ctx);
            b.setSmallIcon(android.R.drawable.stat_sys_warning)
                    .setContentTitle(a.title)
                    .setContentText(a.text + " · " + when)
                    .setStyle(new Notification.BigTextStyle().bigText(a.text + "\n" + when))
                    .setWhen(a.exact ? a.when : now).setShowWhen(true)
                    .setContentIntent(openApp(ctx))
                    .setAutoCancel(true)
                    .setVisibility(Notification.VISIBILITY_SECRET)
                    .setPriority(Notification.PRIORITY_HIGH);
            if (nm != null) nm.notify(nid++, b.build());
        }
        // 오래된 기록 정리
        JSONArray trimmed = new JSONArray();
        for (int i = Math.max(0, log.length() - LOG_MAX); i < log.length(); i++) trimmed.put(log.opt(i));
        sp.edit().putString("log", trimmed.toString()).putInt("next_id", nid > 10000 ? 100 : nid).apply();
    }

    /** 사이트 웹 푸시로 받은 알림 띄우기 + 기록 (PushService) */
    void deliverPush(String title, String text, boolean seen) {
        long now = System.currentTimeMillis();
        createChannel(ctx);
        NotificationManager nm = ctx.getSystemService(NotificationManager.class);
        JSONArray log;
        try { log = new JSONArray(sp.getString("log", "[]")); } catch (Exception e) { log = new JSONArray(); }
        int nid = sp.getInt("next_id", 100);
        try {
            JSONObject o = new JSONObject();
            o.put("title", title); o.put("text", title.replaceFirst("^epicro\\s*·?\\s*", "").isEmpty() ? text : title.replaceFirst("^epicro\\s*·?\\s*", "") + ": " + text);
            o.put("when", now); o.put("exact", true); o.put("found", now); o.put("seen", seen);
            log.put(o);
        } catch (Exception ignored) { }
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(ctx, CH_ALERTS) : new Notification.Builder(ctx);
        b.setSmallIcon(android.R.drawable.stat_sys_warning)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setWhen(now).setShowWhen(true)
                .setContentIntent(openApp(ctx))
                .setAutoCancel(true)
                .setVisibility(Notification.VISIBILITY_SECRET)
                .setPriority(Notification.PRIORITY_HIGH);
        if (nm != null) nm.notify(nid++, b.build());
        JSONArray trimmed = new JSONArray();
        for (int i = Math.max(0, log.length() - LOG_MAX); i < log.length(); i++) trimmed.put(log.opt(i));
        sp.edit().putString("log", trimmed.toString()).putInt("next_id", nid > 10000 ? 100 : nid).apply();
    }

    /** "약 12분 전 (14:03)" / "14:00~14:30 사이 (최대 30분 전)" */
    static String describeWhen(long when, boolean exact, long now) {
        SimpleDateFormat hm = new SimpleDateFormat("HH:mm", Locale.KOREA);
        long min = Math.max(0, (now - when) / 60_000);
        if (exact || now - when <= 2 * 60_000L)
            return (min == 0 ? "방금" : "약 " + min + "분 전") + " (" + hm.format(new Date(when)) + ")";
        return hm.format(new Date(when)) + "~" + hm.format(new Date(now)) + " 사이 (최대 " + Math.max(1, min) + "분 전)";
    }

    /** 기록 (최신 먼저) */
    List<String> logLines(boolean onlyUnseen, boolean markSeen) {
        List<String> out = new ArrayList<>();
        try {
            JSONArray log = new JSONArray(sp.getString("log", "[]"));
            long now = System.currentTimeMillis();
            for (int i = log.length() - 1; i >= 0; i--) {
                JSONObject o = log.getJSONObject(i);
                if (onlyUnseen && o.optBoolean("seen")) continue;
                // 확인 사이 알림은 '알게 된 시각' 기준 범위로 다시 계산
                String when = o.optBoolean("exact")
                        ? describeWhen(o.optLong("when"), true, now)
                        : rangeText(o.optLong("when"), o.optLong("found"), now);
                out.add("• " + o.optString("text") + "\n   " + when);
                if (markSeen) o.put("seen", true);
            }
            if (markSeen) sp.edit().putString("log", log.toString()).apply();
        } catch (Exception ignored) { }
        return out;
    }

    private static String rangeText(long from, long found, long now) {
        SimpleDateFormat hm = new SimpleDateFormat("M/d HH:mm", Locale.KOREA);
        long minA = Math.max(0, (now - found) / 60_000), minB = Math.max(0, (now - from) / 60_000);
        if (found - from <= 2 * 60_000L) return describeWhen(found, true, now);
        return hm.format(new Date(from)) + "~" + hm.format(new Date(found)).replaceFirst("^\\d+/\\d+ ", "")
                + " 사이 (" + minA + "~" + minB + "분 전)";
    }

    void clearLog() { sp.edit().putString("log", "[]").apply(); }

    static void createChannel(Context c) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationChannel ch = new NotificationChannel(CH_ALERTS, "epicro 상태 알림", NotificationManager.IMPORTANCE_HIGH);
        ch.setLockscreenVisibility(Notification.VISIBILITY_SECRET);
        c.getSystemService(NotificationManager.class).createNotificationChannel(ch);
    }

    private static PendingIntent openApp(Context c) {
        Intent i = new Intent(c, MainActivity.class)
                .setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        return PendingIntent.getActivity(c, 2, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    // ---- 네트워크 ----

    private static final class Response { int code; String body; long serverDate; }

    private Response fetch() throws Exception {
        String cookie = sp.getString("cookie", null);
        Response r = cookie != null ? get(cookie) : null;
        if (r == null || r.code == 401 || r.code == 403) {
            String fresh = null;
            try { fresh = CookieManager.getInstance().getCookie("https://epicro.kr"); } catch (Exception ignored) { }
            if (fresh != null && !fresh.equals(cookie)) {
                sp.edit().putString("cookie", fresh).apply();
                r = get(fresh);
            }
        }
        if (r == null) { r = new Response(); r.code = 401; }
        return r;
    }

    private static Response get(String cookie) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(API).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setRequestProperty("Cookie", cookie);
        c.setRequestProperty("X-Epicro", "1");
        c.setRequestProperty("Accept", "application/json");
        c.setInstanceFollowRedirects(false);
        Response r = new Response();
        try {
            r.code = c.getResponseCode();
            r.serverDate = c.getDate();
            if (r.code / 100 == 2) {
                try (InputStream in = c.getInputStream()) {
                    ByteArrayOutputStream b = new ByteArrayOutputStream();
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
                    r.body = b.toString("UTF-8");
                }
            }
        } finally { c.disconnect(); }
        return r;
    }

    /** "2026-12-10T04:56:50.1085293Z" → ms */
    static long parseIso(String s) {
        if (s == null || s.length() < 19) return 0;
        try {
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
            f.setTimeZone(TimeZone.getTimeZone("UTC"));
            long base = f.parse(s.substring(0, 19)).getTime();
            int dot = s.indexOf('.', 19);
            if (dot == 19) {
                int end = dot + 1;
                while (end < s.length() && Character.isDigit(s.charAt(end))) end++;
                String frac = (s.substring(dot + 1, end) + "000").substring(0, 3);
                base += Integer.parseInt(frac);
            }
            return base;
        } catch (Exception e) { return 0; }
    }
}
