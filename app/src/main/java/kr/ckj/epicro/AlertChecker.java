package kr.ckj.epicro;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 알림 띄우기 + 알림 기록. 알림 내용은 사이트 웹 푸시(PushService)가 받아 옴
 * (예전 15분 확인·화면 비교 방식은 v34 에서 뺌)
 */
public class AlertChecker {

    static final String PREFS = "epicro_alerts";
    static final String CH_ALERTS = "alerts_v1";
    static final String EXTRA_URL = "open_url";
    private static final int LOG_MAX = 100;
    /** 알림 기록 읽고·고쳐 쓰기를 한 번에 하나씩 (알림 받는 쪽과 화면 쪽이 동시에 고치면 하나가 사라짐) */
    private static final Object LOG_LOCK = new Object();

    private final Context ctx;
    private final SharedPreferences sp;

    AlertChecker(Context ctx) {
        this.ctx = ctx.getApplicationContext();
        this.sp = this.ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** 백그라운드 알림(즉시) 켜짐 여부 */
    static boolean enabled(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("enabled", true);
    }

    /** 사이트 웹 푸시로 받은 알림 띄우기 + 기록. url = 누르면 열 사이트 주소 ("/#status" 등) */
    void deliverPush(String title, String text, String url, boolean seen) {
        synchronized (LOG_LOCK) { deliverLocked(title, text, url, seen); }
    }

    private void deliverLocked(String title, String text, String url, boolean seen) {
        long now = System.currentTimeMillis();
        createChannel(ctx);
        NotificationManager nm = ctx.getSystemService(NotificationManager.class);
        JSONArray log;
        try { log = new JSONArray(sp.getString("log", "[]")); } catch (Exception e) { log = new JSONArray(); }
        int nid = sp.getInt("next_id", 100);
        String where = title.replaceFirst("^epicro\\s*·?\\s*", "");
        try {
            JSONObject o = new JSONObject();
            o.put("title", title); o.put("text", where.isEmpty() ? text : where + ": " + text);
            o.put("when", now); o.put("seen", seen);
            log.put(o);
        } catch (Exception ignored) { }
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(ctx, CH_ALERTS) : new Notification.Builder(ctx);
        b.setSmallIcon(android.R.drawable.stat_sys_warning)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setWhen(now).setShowWhen(true)
                .setContentIntent(openApp(ctx, nid, url))
                .setAutoCancel(true)
                .setVisibility(Notification.VISIBILITY_SECRET)
                .setPriority(Notification.PRIORITY_HIGH);
        if (nm != null) nm.notify(nid++, b.build());
        JSONArray trimmed = new JSONArray();
        for (int i = Math.max(0, log.length() - LOG_MAX); i < log.length(); i++) trimmed.put(log.opt(i));
        sp.edit().putString("log", trimmed.toString()).putInt("next_id", nid > 10000 ? 100 : nid).apply();
    }

    /** "방금 (14:03)" / "약 12분 전 (14:03)" / 하루 넘으면 "12/10 14:03" */
    static String describeWhen(long when, long now) {
        long min = Math.max(0, (now - when) / 60_000);
        if (min >= 24 * 60) return new SimpleDateFormat("M/d HH:mm", Locale.KOREA).format(new Date(when));
        String hm = new SimpleDateFormat("HH:mm", Locale.KOREA).format(new Date(when));
        return (min == 0 ? "방금" : min < 60 ? "약 " + min + "분 전" : "약 " + (min / 60) + "시간 전") + " (" + hm + ")";
    }

    /** 기록 (최신 먼저) */
    List<String> logLines(boolean onlyUnseen, boolean markSeen) {
        List<String> out = new ArrayList<>();
        synchronized (LOG_LOCK) { try {
            JSONArray log = new JSONArray(sp.getString("log", "[]"));
            long now = System.currentTimeMillis();
            boolean changed = false;
            for (int i = log.length() - 1; i >= 0; i--) {
                JSONObject o = log.getJSONObject(i);
                if (onlyUnseen && o.optBoolean("seen")) continue;
                out.add("• " + o.optString("text") + "\n   " + describeWhen(o.optLong("when"), now));
                if (markSeen && !o.optBoolean("seen")) { o.put("seen", true); changed = true; }
            }
            if (changed) sp.edit().putString("log", log.toString()).apply();
        } catch (Exception ignored) { } }
        return out;
    }

    void clearLog() { synchronized (LOG_LOCK) { sp.edit().putString("log", "[]").apply(); } }

    static void createChannel(Context c) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationChannel ch = new NotificationChannel(CH_ALERTS, "epicro 상태 알림", NotificationManager.IMPORTANCE_HIGH);
        ch.setLockscreenVisibility(Notification.VISIBILITY_SECRET);
        c.getSystemService(NotificationManager.class).createNotificationChannel(ch);
    }

    private static PendingIntent openApp(Context c, int req, String url) {
        Intent i = new Intent(c, MainActivity.class)
                .setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                .setData(android.net.Uri.parse("epicro-alert://" + req)); // 위젯 버튼과 섞이지 않게
        if (url != null && url.startsWith("/")) i.putExtra(EXTRA_URL, url).putExtra(MainActivity.EXTRA_TOKEN, MainActivity.token(c)); // 이 앱 알림 표시
        return PendingIntent.getActivity(c, 1000 + req, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
}
