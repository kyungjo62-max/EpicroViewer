package kr.ckj.epicro;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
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
 * 홈 화면 위젯 4종 (4×2 두 창 · 2×2 한 창 · 2×1 한 창 · 4×1 두 창).
 * 창마다: 상태(보스 소환 중 / 사냥 중 / 대기 중), 벨트 켜짐·꺼짐,
 *   보스 소환 중 → 목재/시, 사냥 중(경험치가 오르는 중) → 축복석·다음 레벨, 목둔·용의 성지, [원격 시작].
 * 상태는 사이트 /api/devices 에서 받음: 화면이 켜져 있는 동안 1분마다(PushService), ⟳, 사이트 알림, 30분마다.
 * 남은 시간은 위젯이 스스로 1초씩 줄여 보여 줌 (Chronometer 카운트다운)
 */
public class WidgetProvider extends AppWidgetProvider {
    static final String EXTRA_REMOTE = "widget_remote_key";
    private static final String ACT_REFRESH = "kr.ckj.epicro.WIDGET_REFRESH";
    private static final int GREEN = Color.parseColor("#7EE2A8"), RED = Color.parseColor("#FF9B8A"),
            GRAY = Color.parseColor("#9A98A0"), WHITE = Color.parseColor("#F0EEE9"), YELLOW = Color.parseColor("#FFD38A");
    private static final long ONLINE_MS = 60_000L;

    /** 위젯 종류: 레이아웃, 창 수, 창 고르기 여부, 머리줄·다음 레벨·던전 줄 유무 */
    enum Kind {
        W4x2(R.layout.widget, 2, false, true, true, true),
        W2x2(R.layout.widget_2x2, 1, true, true, true, true),
        W2x1(R.layout.widget_2x1, 1, true, false, false, false),
        W4x1(R.layout.widget_4x1, 2, false, false, false, false);
        final int layout, slots; final boolean pick, header, rowB, dungeons;
        Kind(int layout, int slots, boolean pick, boolean header, boolean rowB, boolean dungeons) {
            this.layout = layout; this.slots = slots; this.pick = pick; this.header = header; this.rowB = rowB; this.dungeons = dungeons;
        }
    }

    /** 4×2 (이 클래스). 다른 크기는 아래 하위 클래스 */
    Kind kind() { return Kind.W4x2; }

    public static class Small2x2 extends WidgetProvider { @Override Kind kind() { return Kind.W2x2; } }
    public static class Small2x1 extends WidgetProvider { @Override Kind kind() { return Kind.W2x1; } }
    public static class Slim4x1 extends WidgetProvider { @Override Kind kind() { return Kind.W4x1; } }

    private static final Class<?>[] ALL = {WidgetProvider.class, Small2x2.class, Small2x1.class, Slim4x1.class};
    private static final Kind[] KINDS = {Kind.W4x2, Kind.W2x2, Kind.W2x1, Kind.W4x1};

    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        refresh(c);
        if (AlertChecker.enabled(c)) PushService.start(c); // 화면 켜진 동안 1분마다 갱신은 알림 받기 서비스가 맡음
    }

    @Override
    public void onReceive(Context c, Intent i) {
        super.onReceive(c, i);
        if (ACT_REFRESH.equals(i.getAction())) {
            c.getSharedPreferences("widget", Context.MODE_PRIVATE).edit().remove("need_login").apply(); // ⟳ 는 직접 누른 것이니 다시 시도
            refresh(c);
        }
    }

    @Override
    public void onDeleted(Context c, int[] ids) {
        SharedPreferences.Editor e = c.getSharedPreferences("widget", Context.MODE_PRIVATE).edit();
        for (int id : ids) e.remove("slot_" + id);
        e.apply();
    }

    private static int[] ids(Context c, Class<?> cls) {
        int[] ids = AppWidgetManager.getInstance(c).getAppWidgetIds(new ComponentName(c, cls));
        return ids == null ? new int[0] : ids;
    }

    static boolean hasWidgets(Context c) {
        for (Class<?> cls : ALL) if (ids(c, cls).length > 0) return true;
        return false;
    }

    /** 위젯이 있으면 상태를 새로 받아 모든 위젯을 그림 (어디서 불러도 됨) */
    static void refresh(Context ctx) {
        Context c = ctx.getApplicationContext();
        if (!hasWidgets(c)) return;
        SharedPreferences sp = c.getSharedPreferences("widget", Context.MODE_PRIVATE);
        if (sp.getBoolean("need_login", false)) return; // 로그인 풀림: 앱을 열 때까지 쉼 (헛요청 반복 안 함)
        new Thread(() -> {
            JSONArray data = null;
            String msg;
            try {
                String[] r = new PushClient(c).get("/api/devices");
                if ("401".equals(r[0]) || "403".equals(r[0])) {
                    sp.edit().putBoolean("need_login", true).apply();
                    msg = "로그인이 풀렸습니다 — 앱을 열어 다시 로그인해 주세요";
                } else if ("200".equals(r[0])) { data = new JSONArray(r[1]); msg = null; }
                else msg = "불러오지 못했습니다 (⟳ 로 다시)";
            } catch (Exception e) { msg = "불러오지 못했습니다 (⟳ 로 다시)"; }
            drawAll(c, data, msg);
        }).start();
    }

    private static void drawAll(Context c, JSONArray data, String msg) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        long soonest = Long.MAX_VALUE;
        for (int k = 0; k < ALL.length; k++) {
            for (int id : ids(c, ALL[k])) {
                try {
                    if (data == null) { m.updateAppWidget(id, message(c, KINDS[k], msg)); continue; }
                    long[] next = {Long.MAX_VALUE};
                    m.updateAppWidget(id, render(c, KINDS[k], id, data, next));
                    soonest = Math.min(soonest, next[0]);
                } catch (Exception ignored) { }
            }
        }
        scheduleAt(c, soonest);
    }

    /** 시험용 미리보기 */
    static RemoteViews render(Context c, Kind k, JSONArray devices) throws Exception {
        return render(c, k, 0, devices, new long[]{Long.MAX_VALUE});
    }

    // ── 그리기 ──

    private static RemoteViews base(Context c, Kind k) {
        RemoteViews v = new RemoteViews(c.getPackageName(), k.layout);
        v.setOnClickPendingIntent(R.id.root, openApp(c, null, 0));
        if (k.header) {
            Intent ref = new Intent(c, WidgetProvider.class).setAction(ACT_REFRESH);
            v.setOnClickPendingIntent(R.id.refresh, PendingIntent.getBroadcast(c, 0, ref,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        }
        return v;
    }

    private static RemoteViews message(Context c, Kind k, String text) {
        RemoteViews v = base(c, k);
        if (k.header) v.setTextViewText(R.id.head, "");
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

    /** 위젯에 보일 창 하나의 값 */
    private static final class Pane {
        String key, name, sub, state;
        int index, stateColor;
        boolean boss, hunting, belt;
        JSONObject p;
        long elapsed; // 받은 뒤 지난 시간 (ms)
    }

    /** 켜져 있는 PC 의 War3 붙은 창 전부 */
    private static List<Pane> panes(JSONArray devices, long now, boolean[] anyOnline, long[] newest) throws Exception {
        List<Pane> out = new ArrayList<>();
        for (int d = 0; d < devices.length(); d++) {
            JSONObject dev = devices.getJSONObject(d);
            JSONObject live = dev.optJSONObject("live");
            if (live == null) continue;
            long at = parseIso(live.optString("receivedAt"));
            newest[0] = Math.max(newest[0], at);
            boolean online = at > 0 && now - at < ONLINE_MS;
            anyOnline[0] |= online;
            JSONObject st = live.optJSONObject("status");
            JSONArray ps = st != null ? st.optJSONArray("panes") : null;
            if (!online || ps == null) continue;
            for (int i = 0; i < ps.length(); i++) {
                JSONObject p = ps.getJSONObject(i);
                if (!p.optBoolean("connected")) continue;
                Pane x = new Pane();
                x.index = p.optInt("index");
                x.key = dev.optString("id") + ":" + x.index;
                String nick = nickname(p.optString("playerName"));
                x.name = nick.isEmpty() ? "창 " + (x.index + 1) : nick;
                x.sub = nick.isEmpty() ? "" : "창 " + (x.index + 1);
                x.boss = p.optBoolean("bossRunning");
                x.belt = p.optBoolean("beltRunning");
                JSONObject lu = p.optJSONObject("levelUp");
                x.hunting = lu != null && !lu.optBoolean("paused", true); // 사이트처럼: 경험치가 오르는 중이면 사냥 중
                if (p.optBoolean("otherGame")) { x.state = "다른 게임 중"; x.stateColor = GRAY; }
                else if (p.optBoolean("stalled")) { x.state = "진행 멈춤"; x.stateColor = RED; }
                else if (x.boss) { x.state = "보스 소환 중"; x.stateColor = GREEN; }
                else if (x.hunting) { x.state = "사냥 중"; x.stateColor = YELLOW; }
                else { x.state = "대기 중"; x.stateColor = GRAY; }
                x.p = p;
                x.elapsed = Math.max(0, now - at);
                out.add(x);
            }
        }
        return out;
    }

    private static int id(Context c, String name) { return c.getResources().getIdentifier(name, "id", c.getPackageName()); }

    static RemoteViews render(Context c, Kind k, int widgetId, JSONArray devices, long[] soonest) throws Exception {
        long now = System.currentTimeMillis();
        boolean[] anyOnline = {false};
        long[] newest = {0};
        List<Pane> all = panes(devices, now, anyOnline, newest);
        RemoteViews v = base(c, k);
        if (k.header) {
            String hm = newest[0] > 0 ? new SimpleDateFormat("HH:mm", Locale.KOREA).format(new Date(newest[0])) : "";
            v.setTextViewText(R.id.head, k == Kind.W2x2 // 2×2 는 머리줄이 좁아 짧게
                    ? (anyOnline[0] ? "● " : "○ ") + hm
                    : (anyOnline[0] ? "● 연결됨" : "○ PC 꺼짐") + (hm.isEmpty() ? "" : " · " + hm + " 기준"));
        }
        // 보여 줄 창: 한 창짜리는 고른 창 번호, 두 창짜리는 앞의 두 개
        List<Pane> show = new ArrayList<>();
        if (k.slots == 1) {
            int want = c.getSharedPreferences("widget", Context.MODE_PRIVATE).getInt("slot_" + widgetId, 0);
            for (Pane x : all) if (x.index == want) { show.add(x); break; }
        } else for (int i = 0; i < all.size() && show.size() < 2; i++) show.add(all.get(i));

        if (show.isEmpty()) {
            v.setViewVisibility(R.id.panes, View.GONE);
            v.setViewVisibility(R.id.empty, View.VISIBLE);
            v.setTextViewText(R.id.empty, !anyOnline[0] ? "켜져 있는 PC 가 없습니다" : k.slots == 1 ? "그 창에 War3 가 없습니다" : "War3 를 켠 창이 없습니다");
            return v;
        }
        v.setViewVisibility(R.id.empty, View.GONE);
        v.setViewVisibility(R.id.panes, View.VISIBLE);
        for (int s = 0; s < k.slots; s++) {
            String P = "p" + s;
            if (s >= show.size()) { v.setViewVisibility(id(c, P), View.INVISIBLE); continue; }
            v.setViewVisibility(id(c, P), View.VISIBLE);
            Pane x = show.get(s);
            // 이름 (창 번호는 작고 흐리게; 4×1 은 칸이 좁아 이름만)
            if (k == Kind.W4x1) v.setTextViewText(id(c, P + "_name"), x.name);
            else {
                android.text.SpannableStringBuilder nm = new android.text.SpannableStringBuilder(x.name);
                if (!x.sub.isEmpty()) {
                    int st = nm.length();
                    nm.append("  ").append(x.sub);
                    nm.setSpan(new android.text.style.ForegroundColorSpan(GRAY), st, nm.length(), 0);
                    nm.setSpan(new android.text.style.RelativeSizeSpan(0.8f), st, nm.length(), 0);
                }
                v.setTextViewText(id(c, P + "_name"), nm);
            }
            v.setTextViewText(id(c, P + "_state"), x.state);
            v.setTextColor(id(c, P + "_state"), x.stateColor);
            // 벨트 켬/끔: 보스 소환 중엔 필요 없어서 숨김
            int beltId = id(c, P + "_belt");
            v.setViewVisibility(beltId, x.boss ? View.GONE : View.VISIBLE);
            v.setTextViewText(beltId, x.belt ? "벨트 켬" : "벨트 끔");
            v.setTextColor(beltId, x.belt ? GREEN : GRAY);
            // 첫 줄: 보스 → 목재/시, 사냥 → 축복석, 그 밖엔 숨김
            int aRow = id(c, P + "_aRow");
            if (x.boss) {
                v.setViewVisibility(aRow, View.VISIBLE);
                v.setTextViewText(id(c, P + "_aLbl"), "목재 ");
                long wood = x.p.optLong("woodPerHour");
                countdown(v, id(c, P + "_a"), id(c, P + "_aC"), 0, wood > 0 ? compact(wood) + "/시" : "-", WHITE);
            } else if (x.hunting) {
                v.setViewVisibility(aRow, View.VISIBLE);
                v.setTextViewText(id(c, P + "_aLbl"), "축복석 ");
                long bless = x.p.has("blessSeconds") && !x.p.isNull("blessSeconds") ? x.p.optLong("blessSeconds") * 1000 - x.elapsed : 0;
                soonest[0] = Math.min(soonest[0], countdown(v, id(c, P + "_a"), id(c, P + "_aC"), bless, "-", WHITE));
            } else v.setViewVisibility(aRow, View.GONE);
            // 둘째 줄 (4×2·2×2): 사냥 중이면 다음 레벨까지 (사이트의 '다음 레벨' 계산 그대로)
            if (k.rowB) {
                int bRow = id(c, P + "_bRow");
                if (x.hunting) {
                    JSONObject lu = x.p.optJSONObject("levelUp");
                    long sec = 0;
                    if (lu != null) sec = lu.has("seconds10m") && !lu.isNull("seconds10m") ? lu.optLong("seconds10m")
                            : lu.has("seconds1h") && !lu.isNull("seconds1h") ? lu.optLong("seconds1h") : 0;
                    v.setViewVisibility(bRow, View.VISIBLE);
                    countdown(v, id(c, P + "_b"), id(c, P + "_bC"), sec > 0 ? sec * 1000 - x.elapsed : 0, "계산 중", WHITE);
                } else v.setViewVisibility(bRow, View.GONE);
            }
            if (k.dungeons) {
                soonest[0] = Math.min(soonest[0], dungeon(v, id(c, P + "_mok"), id(c, P + "_mokC"), x, "목둔"));
                soonest[0] = Math.min(soonest[0], dungeon(v, id(c, P + "_yong"), id(c, P + "_yongC"), x, "용의"));
            }
            v.setOnClickPendingIntent(id(c, P + "_btn"), openApp(c, x.key, 1 + (widgetId % 100000) * 4 + s));
        }
        return v;
    }

    /** 717만 · 1.2억 (위젯 칸이 좁아서) */
    static String compact(long n) {
        if (n >= 100_000_000L) return String.format(Locale.KOREA, "%.1f억", n / 1e8).replace(".0억", "억");
        if (n >= 10_000L) return String.format(Locale.KOREA, "%,d만", Math.round(n / 1e4));
        return String.format(Locale.KOREA, "%,d", n);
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
        boolean waiting = ("cooldown".equals(st) || "opensSoon".equals(st)) && d.has("remainingSeconds") && !d.isNull("remainingSeconds");
        if (waiting) {
            long left = d.optLong("remainingSeconds") * 1000 - x.elapsed;
            return countdown(v, text, chrono, left > 0 ? left : 0, "곧 열림", GREEN);
        }
        String label = "running".equals(st) ? "진행 중" : "lockedOther".equals(st) ? "이번 게임 불가" : "-";
        return countdown(v, text, chrono, 0, label, WHITE);
    }

    /** 가장 먼저 끝나는 남은 시간에 맞춰 다시 받아 옴 ("입장 가능" 등으로 바뀌게) */
    private static void scheduleAt(Context c, long elapsedAt) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        if (am == null) return;
        PendingIntent pi = PendingIntent.getBroadcast(c, 1, new Intent(c, WidgetProvider.class).setAction(ACT_REFRESH),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        am.cancel(pi);
        if (elapsedAt == Long.MAX_VALUE) return;
        am.set(AlarmManager.ELAPSED_REALTIME, elapsedAt + 5_000, pi); // 정확할 필요 없음 (화면 켜져 있으면 1분마다 어차피 갱신)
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
