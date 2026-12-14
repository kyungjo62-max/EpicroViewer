package kr.ckj.epicro;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** 알림 대기 서비스가 언제 켜지고 꺼졌는지 기록 (최근 60개). 배터리 화면의 사용 시간 공백 원인 찾기용 */
final class ServiceLog {
    private static final String PREFS = "svclog";
    private static final int MAX = 60;

    private ServiceLog() { }

    static synchronized void add(Context c, String what) {
        try {
            SharedPreferences sp = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            JSONArray old = new JSONArray(sp.getString("log", "[]")), out = new JSONArray();
            out.put(new SimpleDateFormat("MM-dd HH:mm:ss", Locale.KOREA).format(new Date()) + "  " + what);
            for (int i = 0; i < old.length() && out.length() < MAX; i++) out.put(old.getString(i));
            sp.edit().putString("log", out.toString()).apply();
        } catch (Exception ignored) { }
    }

    /** 최근 것부터 */
    static List<String> lines(Context c) {
        List<String> l = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("log", "[]"));
            for (int i = 0; i < a.length(); i++) l.add(a.getString(i));
        } catch (Exception ignored) { }
        return l;
    }

    static void clear(Context c) { c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("log", "[]").apply(); }

    // ── 살아 있음 표시: 10분마다 시각을 적어 두고, 정상 종료 때 지움. 다음 시작 때 남아 있으면 "기록 없이 꺼짐" ──
    static void alive(Context c) { c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong("alive", System.currentTimeMillis()).apply(); }

    static void cleanStop(Context c) { c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove("alive").apply(); }

    /** 이전 서비스가 정상 종료 없이 사라졌으면 마지막으로 살아 있던 시각 (없으면 0) */
    static long lastAliveIfKilled(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong("alive", 0); }

    static String hm(long t) { return new SimpleDateFormat("MM-dd HH:mm", Locale.KOREA).format(new Date(t)); }
}
