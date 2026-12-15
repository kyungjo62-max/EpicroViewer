package kr.ckj.epicro;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 잠수 방지 알림: 각 창의 잠수 방지 마감(사이트 afkDeadline) 5분·3분·1분 전에 알림.
 * 마감 시각에 맞춰 알람을 걸고, 울릴 때 사이트에서 다시 받아 마감이 그대로인지 확인한 뒤 알림 (게임에서 시간을 늘렸으면 다시 예약만).
 * 새 판은 잠수 방지가 72시간부터라, 마감을 알면 그 알람이 새 판보다 먼저 울려 다시 확인됨 → 따로 자주 볼 필요 없음.
 * 아무 마감도 모를 때를 위해 하루에 한 번만 확인.
 */
public class AfkAlarm extends BroadcastReceiver {
    static final String ACT_MARK = "kr.ckj.epicro.AFK_MARK", ACT_CHECK = "kr.ckj.epicro.AFK_CHECK";
    private static final String PREFS = "afk", CH = "afk_v1";
    private static final int[] MARKS = {5, 3, 1}; // 분
    private static final long CHECK_EVERY = 24 * 3600_000L, EARLY = 30_000L;

    static boolean enabled(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("on", true); }

    static void setEnabled(Context c, boolean on) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("on", on).apply();
        if (on) kick(c); else cancelAll(c);
    }

    /** 앱을 열 때 등: 곧 한 번 확인하게 (주기 확인도 다시 걸림) */
    static void kick(Context c) {
        if (!enabled(c)) return;
        setAlarm(c, 1, System.currentTimeMillis() + 5_000, false);
    }

    /** 상태를 새로 받았을 때 (위젯 갱신 등): 마감을 기억하고 다음 알림 예약 */
    static void update(Context c, JSONArray devices) {
        if (!enabled(c) || devices == null) return;
        JSONArray panes = panesOf(devices);
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("panes", panes.toString()).apply();
        schedule(c, panes);
    }

    /** 기기 목록에서 마감이 있는 창만: [{key, label, deadline}] */
    private static JSONArray panesOf(JSONArray devices) {
        JSONArray out = new JSONArray();
        long now = System.currentTimeMillis();
        for (int i = 0; i < devices.length(); i++) {
            JSONObject d = devices.optJSONObject(i);
            JSONObject live = d == null ? null : d.optJSONObject("live");
            JSONObject st = live == null ? null : live.optJSONObject("status");
            JSONArray ps = st == null ? null : st.optJSONArray("panes");
            if (ps == null) continue;
            for (int j = 0; j < ps.length(); j++) {
                JSONObject p = ps.optJSONObject(j);
                if (p == null || !p.optBoolean("connected") || p.optBoolean("otherGame")) continue;
                long dl = WidgetProvider.parseIso(p.optString("afkDeadline", ""));
                if (dl <= now) continue;
                String name = WidgetProvider.nickname(p.optString("playerName", ""));
                int idx = p.optInt("index");
                try {
                    out.put(new JSONObject().put("key", d.optString("id") + ":" + idx)
                            .put("label", "창 " + (idx + 1) + (name.isEmpty() ? "" : " · " + name))
                            .put("deadline", dl));
                } catch (Exception ignored) { }
            }
        }
        return out;
    }

    /** 아직 안 보낸 알림 중 가장 이른 시각에 정확한 알람, 그리고 하루 한 번 확인 */
    private static void schedule(Context c, JSONArray panes) {
        SharedPreferences sp = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        long now = System.currentTimeMillis(), next = Long.MAX_VALUE;
        for (int i = 0; i < panes.length(); i++) {
            JSONObject p = panes.optJSONObject(i);
            long dl = p.optLong("deadline");
            for (int m : MARKS) {
                long at = dl - m * 60_000L;
                if (at < now - EARLY || sent(sp, p.optString("key"), dl, m)) continue;
                next = Math.min(next, Math.max(at, now + 1_000));
            }
        }
        if (next != Long.MAX_VALUE) setAlarm(c, 0, next, true); else cancel(c, 0);
        setAlarm(c, 1, now + CHECK_EVERY, false);
    }

    /** 창·단계마다 마지막으로 알린 마감을 기억 (마감이 1분 넘게 바뀌면 새 판으로 보고 다시 알림). 창 수×3개라 쌓이지 않음 */
    private static String doneKey(String key, int m) { return "done:" + key + ":" + m; }
    private static boolean sent(SharedPreferences sp, String key, long deadline, int m) {
        return Math.abs(sp.getLong(doneKey(key, m), 0) - deadline) < 60_000L;
    }

    @Override
    public void onReceive(Context ctx, Intent intent) {
        Context c = ctx.getApplicationContext();
        if (!enabled(c)) return;
        PendingResult pr = goAsync();
        new Thread(() -> {
            try {
                JSONArray panes = null;
                try {
                    String[] r = new PushClient(c).get("/api/devices");
                    if ("200".equals(r[0])) panes = panesOf(new JSONArray(r[1]));
                } catch (Exception ignored) { }
                SharedPreferences sp = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                if (panes == null) { // 못 받았으면 기억해 둔 마감으로
                    try { panes = new JSONArray(sp.getString("panes", "[]")); } catch (Exception e) { panes = new JSONArray(); }
                } else sp.edit().putString("panes", panes.toString()).apply();
                notifyDue(c, panes);
                schedule(c, panes);
            } catch (Exception ignored) {
            } finally { pr.finish(); }
        }).start();
    }

    /** 지금 울려야 할 것: 창마다 지난 단계들을 모두 '보냄' 처리하고 알림은 한 번 (남은 분으로) */
    private static void notifyDue(Context c, JSONArray panes) {
        SharedPreferences sp = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        SharedPreferences.Editor ed = sp.edit();
        long now = System.currentTimeMillis();
        for (int i = 0; i < panes.length(); i++) {
            JSONObject p = panes.optJSONObject(i);
            String key = p.optString("key");
            long dl = p.optLong("deadline");
            if (dl <= now) continue;
            boolean due = false;
            for (int m : MARKS) {
                if (now >= dl - m * 60_000L - EARLY && !sent(sp, key, dl, m)) { ed.putLong(doneKey(key, m), dl); due = true; }
            }
            if (due) show(c, key, p.optString("label"), (int) Math.max(1, Math.ceil((dl - now) / 60_000.0)));
        }
        ed.apply();
    }

    private static void show(Context c, String key, String label, int minutes) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null) return;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CH, "잠수 방지 알림", NotificationManager.IMPORTANCE_HIGH);
            ch.setDescription("잠수 방지 시간이 5분·3분·1분 남았을 때");
            nm.createNotificationChannel(ch);
        }
        Intent open = new Intent(c, MainActivity.class)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                .setData(android.net.Uri.parse("epicro-afk://" + android.net.Uri.encode(key)))
                .putExtra(WidgetProvider.EXTRA_REMOTE, key).putExtra(MainActivity.EXTRA_TOKEN, MainActivity.token(c));
        int id = 3000 + (key.hashCode() & 0xfff);
        PendingIntent pi = PendingIntent.getActivity(c, id, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CH) : new Notification.Builder(c);
        b.setSmallIcon(android.R.drawable.stat_sys_warning).setContentTitle(label + " · 잠수 방지 " + minutes + "분 남음")
                .setContentText("눌러서 원격으로 게임 열기").setContentIntent(pi).setAutoCancel(true)
                .setCategory(Notification.CATEGORY_REMINDER);
        if (Build.VERSION.SDK_INT < 26) b.setPriority(Notification.PRIORITY_HIGH).setDefaults(Notification.DEFAULT_ALL);
        try { nm.notify(id, b.build()); android.util.Log.i("epicro", "AFK notify " + label + " " + minutes + "m"); } catch (SecurityException ignored) { }
    }

    /** 시험 (에뮬레이터에서만): 5분 5초 뒤 마감인 가짜 창으로 예약 → 곧 5분 알림이 와야 함 */
    static void selfTest(Context c) {
        try {
            long dl = System.currentTimeMillis() + 5 * 60_000L + 5_000L;
            String iso = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US) {{ setTimeZone(java.util.TimeZone.getTimeZone("UTC")); }}.format(new java.util.Date(dl));
            JSONArray d = new JSONArray("[{\"id\":\"test\",\"live\":{\"status\":{\"panes\":[{\"index\":0,\"connected\":true,\"playerName\":\"tester\",\"afkDeadline\":\"" + iso + "\"}]}}}]");
            update(c, d);
            android.util.Log.i("epicro", "SELFTEST AFK scheduled deadline " + iso + " exact=" + canExact(c));
        } catch (Exception e) { android.util.Log.i("epicro", "SELFTEST AFK FAIL " + e); }
    }

    // ── 알람 (0 = 알림 단계, 정확히 · 1 = 하루 한 번 확인, 대충) ──

    private static PendingIntent pending(Context c, int which) {
        Intent i = new Intent(c, AfkAlarm.class).setAction(which == 0 ? ACT_MARK : ACT_CHECK);
        return PendingIntent.getBroadcast(c, 40 + which, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static void setAlarm(Context c, int which, long at, boolean exact) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        if (am == null) return;
        PendingIntent pi = pending(c, which);
        try {
            if (exact && canExact(c)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
        } catch (SecurityException e) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
        }
    }

    static boolean canExact(Context c) {
        if (Build.VERSION.SDK_INT < 31) return true;
        AlarmManager am = c.getSystemService(AlarmManager.class);
        return am != null && am.canScheduleExactAlarms();
    }

    private static void cancel(Context c, int which) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        if (am != null) am.cancel(pending(c, which));
    }

    private static void cancelAll(Context c) { cancel(c, 0); cancel(c, 1); }
}
