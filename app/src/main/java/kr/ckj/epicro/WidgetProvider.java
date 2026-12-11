package kr.ckj.epicro;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.os.SystemClock;
import android.view.View;
import android.widget.RemoteViews;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 홈 화면 위젯 (4×2): 창마다 매크로 상태·시간당 목재·축복석·목둔·용의 성지 + [원격 시작].
 * 상태는 사이트 /api/devices 에서 받음: ⟳ 누를 때, 사이트 알림이 올 때, 30분마다, 남은 시간이 끝날 때.
 * 남은 시간은 위젯이 스스로 줄여 보여 줌 (Chronometer 카운트다운)
 */
public class WidgetProvider extends AppWidgetProvider {
    static final String EXTRA_REMOTE = "widget_remote_key";
    private static final String ACT_REFRESH = "kr.ckj.epicro.WIDGET_REFRESH";
    private static final int GREEN = Color.parseColor("#7EE2A8"), RED = Color.parseColor("#FF9B8A"),
            GRAY = Color.parseColor("#9A98A0"), WHITE = Color.parseColor("#F0EEE9");
    private static final long ONLINE_MS = 60_000L;

    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        refresh(c);
        if (AlertChecker.enabled(c)) PushService.start(c); // 실시간 갱신은 알림 받기 서비스가 맡음
    }

    @Override
    public void onReceive(Context c, Intent i) {
        super.onReceive(c, i);
        if (ACT_REFRESH.equals(i.getAction())) {
            c.getSharedPreferences("widget", Context.MODE_PRIVATE).edit().remove("need_login").apply(); // ⟳ 는 직접 누른 것이니 다시 시도
            refresh(c);
        }
    }

    static boolean hasWidgets(Context c) {
        int[] ids = AppWidgetManager.getInstance(c).getAppWidgetIds(new ComponentName(c, WidgetProvider.class));
        return ids != null && ids.length > 0;
    }

    /** 이미 받은 상태로 바로 그림 (실시간 스트림용, 통신 없음) */
    static void draw(Context ctx, JSONArray devices) {
        Context c = ctx.getApplicationContext();
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        int[] ids = m.getAppWidgetIds(new ComponentName(c, WidgetProvider.class));
        if (ids == null || ids.length == 0) return;
        try { m.updateAppWidget(ids, render(c, devices)); } catch (Exception ignored) { }
    }

    /** 위젯이 있으면 상태를 새로 받아 그림 (어디서 불러도 됨) */
    static void refresh(Context ctx) {
        Context c = ctx.getApplicationContext();
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        int[] ids = m.getAppWidgetIds(new ComponentName(c, WidgetProvider.class));
        if (ids == null || ids.length == 0) return;
        android.content.SharedPreferences sp = c.getSharedPreferences("widget", Context.MODE_PRIVATE);
        if (sp.getBoolean("need_login", false)) return; // 로그인 풀림: 앱을 열 때까지 쉼 (헛요청 반복 안 함)
        new Thread(() -> {
            RemoteViews v;
            try {
                String[] r = new PushClient(c).get("/api/devices");
                if ("401".equals(r[0]) || "403".equals(r[0])) {
                    sp.edit().putBoolean("need_login", true).apply();
                    v = message(c, "로그인이 풀렸습니다 — 앱을 열어 다시 로그인해 주세요");
                } else v = "200".equals(r[0]) ? render(c, new JSONArray(r[1])) : message(c, "불러오지 못했습니다 (⟳ 로 다시)");
            } catch (Exception e) {
                v = message(c, "불러오지 못했습니다 (⟳ 로 다시)");
            }
            m.updateAppWidget(ids, v);
        }).start();
    }

    private static RemoteViews base(Context c) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget);
        v.setOnClickPendingIntent(R.id.root, openApp(c, null, 0));
        Intent ref = new Intent(c, WidgetProvider.class).setAction(ACT_REFRESH);
        v.setOnClickPendingIntent(R.id.refresh, PendingIntent.getBroadcast(c, 0, ref,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        return v;
    }

    private static RemoteViews message(Context c, String text) {
        RemoteViews v = base(c);
        v.setTextViewText(R.id.head, "");
        v.setViewVisibility(R.id.panes, View.GONE);
        v.setViewVisibility(R.id.empty, View.VISIBLE);
        v.setTextViewText(R.id.empty, text);
        return v;
    }

    private static PendingIntent openApp(Context c, String remoteKey, int req) {
        Intent i = new Intent(c, MainActivity.class)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        if (remoteKey != null) i.putExtra(EXTRA_REMOTE, remoteKey).putExtra(MainActivity.EXTRA_TOKEN, MainActivity.token(c));
        return PendingIntent.getActivity(c, 500 + req, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** 위젯에 보일 창: 켜져 있는 PC 의 War3 붙은 창부터 최대 2개 */
    private static final class Pane {
        String key, name, sub, state;
        int stateColor;
        JSONObject p;
        long elapsed; // 받은 뒤 지난 시간 (ms)
    }

    static RemoteViews render(Context c, JSONArray devices) throws Exception {
        long now = System.currentTimeMillis();
        List<Pane> panes = new ArrayList<>();
        boolean anyOnline = false;
        long newest = 0;
        for (int d = 0; d < devices.length(); d++) {
            JSONObject dev = devices.getJSONObject(d);
            JSONObject live = dev.optJSONObject("live");
            if (live == null) continue;
            long at = parseIso(live.optString("receivedAt"));
            newest = Math.max(newest, at);
            boolean online = at > 0 && now - at < ONLINE_MS;
            anyOnline |= online;
            JSONArray ps = live.optJSONObject("status") != null ? live.getJSONObject("status").optJSONArray("panes") : null;
            if (!online || ps == null) continue;
            for (int i = 0; i < ps.length() && panes.size() < 2; i++) {
                JSONObject p = ps.getJSONObject(i);
                if (!p.optBoolean("connected")) continue;
                Pane x = new Pane();
                int idx = p.optInt("index");
                x.key = dev.optString("id") + ":" + idx;
                String nick = nickname(p.optString("playerName"));
                x.name = nick.isEmpty() ? "창 " + (idx + 1) : nick;
                x.sub = nick.isEmpty() ? "" : "창 " + (idx + 1);
                if (p.optBoolean("otherGame")) { x.state = "다른 게임 중"; x.stateColor = GRAY; }
                else if (p.optBoolean("stalled")) { x.state = "진행 멈춤"; x.stateColor = RED; }
                else if (p.optBoolean("bossRunning")) { x.state = "보스 소환 중"; x.stateColor = GREEN; }
                else { x.state = "소환 꺼짐"; x.stateColor = RED; }
                x.p = p;
                x.elapsed = Math.max(0, now - at);
                panes.add(x);
            }
        }
        RemoteViews v = base(c);
        String hm = newest > 0 ? new SimpleDateFormat("HH:mm", Locale.KOREA).format(new Date(newest)) : "";
        v.setTextViewText(R.id.head, (anyOnline ? "● 연결됨" : "○ PC 꺼짐") + (hm.isEmpty() ? "" : " · " + hm + " 기준"));
        if (panes.isEmpty()) {
            v.setViewVisibility(R.id.panes, View.GONE);
            v.setViewVisibility(R.id.empty, View.VISIBLE);
            v.setTextViewText(R.id.empty, anyOnline ? "War3 를 켠 창이 없습니다" : "켜져 있는 PC 가 없습니다");
            return v;
        }
        v.setViewVisibility(R.id.empty, View.GONE);
        v.setViewVisibility(R.id.panes, View.VISIBLE);
        long soonest = Long.MAX_VALUE;
        for (int i = 0; i < 2; i++) {
            int box = i == 0 ? R.id.p0 : R.id.p1;
            if (i >= panes.size()) { v.setViewVisibility(box, View.INVISIBLE); continue; }
            v.setViewVisibility(box, View.VISIBLE);
            Pane x = panes.get(i);
            int[] id = i == 0
                    ? new int[]{R.id.p0_name, -1, R.id.p0_state, R.id.p0_wood, R.id.p0_bless, R.id.p0_bless_c, R.id.p0_mok, R.id.p0_mok_c, R.id.p0_yong, R.id.p0_yong_c, R.id.p0_btn}
                    : new int[]{R.id.p1_name, -1, R.id.p1_state, R.id.p1_wood, R.id.p1_bless, R.id.p1_bless_c, R.id.p1_mok, R.id.p1_mok_c, R.id.p1_yong, R.id.p1_yong_c, R.id.p1_btn};
            // "비숍초이씨 창 1" (창 번호는 작고 흐리게)
            android.text.SpannableStringBuilder nm = new android.text.SpannableStringBuilder(x.name);
            if (!x.sub.isEmpty()) {
                int st = nm.length();
                nm.append("  ").append(x.sub);
                nm.setSpan(new android.text.style.ForegroundColorSpan(GRAY), st, nm.length(), 0);
                nm.setSpan(new android.text.style.RelativeSizeSpan(0.8f), st, nm.length(), 0);
                nm.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.NORMAL), st, nm.length(), 0);
            }
            v.setTextViewText(id[0], nm);
            v.setTextViewText(id[2], x.state);
            v.setTextColor(id[2], x.stateColor);
            int wood = x.p.optInt("woodPerHour");
            v.setTextViewText(id[3], wood > 0 ? String.format(Locale.KOREA, "%,d/시", wood) : "-");
            // 축복석
            long bless = x.p.has("blessSeconds") && !x.p.isNull("blessSeconds") ? x.p.optLong("blessSeconds") * 1000 - x.elapsed : 0;
            soonest = Math.min(soonest, countdown(v, id[4], id[5], bless > 0 ? bless : 0, "-", WHITE));
            // 목둔·용의 성지
            soonest = Math.min(soonest, dungeon(v, id[6], id[7], x, "목둔"));
            soonest = Math.min(soonest, dungeon(v, id[8], id[9], x, "용의"));
            v.setOnClickPendingIntent(id[10], openApp(c, x.key, i + 1));
        }
        scheduleAt(c, soonest);
        return v;
    }

    /** 남은 시간이 있으면 카운트다운, 없으면 글자. 끝나는 시각(elapsedRealtime)을 돌려줌 */
    private static long countdown(RemoteViews v, int text, int chrono, long remainMs, String none, int color) {
        if (remainMs > 0) {
            long base = SystemClock.elapsedRealtime() + remainMs;
            v.setViewVisibility(text, View.GONE);
            v.setViewVisibility(chrono, View.VISIBLE);
            v.setChronometer(chrono, base, null, true);
            v.setChronometerCountDown(chrono, true);
            return base;
        }
        v.setViewVisibility(chrono, View.GONE);
        v.setViewVisibility(text, View.VISIBLE);
        v.setTextViewText(text, none);
        v.setTextColor(text, color);
        return Long.MAX_VALUE;
    }

    private static long dungeon(RemoteViews v, int text, int chrono, Pane x, String word) {
        JSONArray list = x.p.optJSONArray("dungeonTimers");
        JSONObject d = null;
        if (list != null) for (int i = 0; i < list.length(); i++) {
            JSONObject o = list.optJSONObject(i);
            if (o != null && o.optString("name").contains(word)) { d = o; break; }
        }
        if (d == null) return countdown(v, text, chrono, 0, "-", WHITE);
        String st = d.optString("state");
        if ("open".equals(st)) return countdown(v, text, chrono, 0, "입장 가능", GREEN);
        boolean waiting = ("cooldown".equals(st) || "opensSoon".equals(st)) && !d.isNull("remainingSeconds") && d.has("remainingSeconds");
        if (waiting) {
            long left = d.optLong("remainingSeconds") * 1000 - x.elapsed;
            return countdown(v, text, chrono, left > 0 ? left : 0, "곧 열림", GREEN);
        }
        String label = "running".equals(st) ? "진행 중" : "lockedOther".equals(st) ? "이번 게임 불가" : "-";
        return countdown(v, text, chrono, 0, label, WHITE);
    }

    /** 가장 먼저 끝나는 남은 시간에 맞춰 위젯을 다시 받아 옴 ("입장 가능" 등으로 바뀌게) */
    private static void scheduleAt(Context c, long elapsedAt) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        if (am == null) return;
        PendingIntent pi = PendingIntent.getBroadcast(c, 1, new Intent(c, WidgetProvider.class).setAction(ACT_REFRESH),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        am.cancel(pi);
        if (elapsedAt == Long.MAX_VALUE) return;
        am.set(AlarmManager.ELAPSED_REALTIME, elapsedAt + 5_000, pi); // 정확할 필요 없음 (폰이 깨어날 때)
    }

    /** 칭호 [..] 【..】 등을 뗀 닉네임 (사이트와 같은 규칙) */
    static String nickname(String name) {
        if (name == null) return "";
        String s = name.replaceFirst("^\\s*(?:(?:【[^】]*】|「[^」]*」|『[^』]*』|\\[[^\\]]*\\])\\s*)+", "").trim();
        return s.isEmpty() ? name.trim() : s;
    }

    static long parseIso(String s) {
        if (s == null || s.isEmpty()) return 0;
        try {
            String t = s.replaceFirst("(\\.\\d{3})\\d*", "$1").replace("Z", "+0000").replaceFirst("([+-]\\d\\d):(\\d\\d)$", "$1$2");
            String fmt = t.contains(".") ? "yyyy-MM-dd'T'HH:mm:ss.SSSZ" : "yyyy-MM-dd'T'HH:mm:ssZ";
            return new SimpleDateFormat(fmt, Locale.US).parse(t).getTime();
        } catch (Exception e) { return 0; }
    }
}
