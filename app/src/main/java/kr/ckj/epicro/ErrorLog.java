package kr.ckj.epicro;

import android.content.Context;
import android.os.Build;

import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 오류 기록: 앱이 튕기거나 주요 오류가 나면 폰 안(앱 전용 폴더)에만 적어 둠.
 * 메뉴 [오류 기록 보내기]에서 사용자가 직접 보낼 때만 밖으로 나감 (사용자가 고른 앱으로).
 * 폰에서만 생기는 문제(에뮬레이터로 못 잡는 것)를 알아내려고 씀. 크기는 최근 48KB 만 남김
 */
final class ErrorLog {
    private ErrorLog() { }

    private static final String FILE = "errors.log";
    private static final int MAX = 48 * 1024;
    private static final String MARK = "── ";
    private static volatile boolean installed;

    /** 앱이 튕길 때 기록 (프로세스마다 한 번: 화면·서비스·수신기 어디서 먼저 시작해도) */
    static void install(Context c) {
        if (installed) return;
        installed = true;
        final Context app = c.getApplicationContext();
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try { write(app, "앱 튕김 (" + t.getName() + ")", e); } catch (Throwable ignored) { }
            if (prev != null) prev.uncaughtException(t, e);
            else { android.os.Process.killProcess(android.os.Process.myPid()); System.exit(10); }
        });
    }

    /** 튕기지는 않았지만 알아 둘 오류 */
    static void note(Context c, String what, Throwable e) {
        try { write(c.getApplicationContext(), what, e); } catch (Throwable ignored) { }
    }

    private static synchronized void write(Context c, String what, Throwable e) throws Exception {
        StringBuilder sb = new StringBuilder();
        sb.append(MARK).append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.KOREA).format(new Date()))
                .append(" · ").append(Updater.shown(BuildConfig.VERSION_CODE)).append('\n').append(what).append('\n');
        if (e != null) {
            StringWriter sw = new StringWriter();
            e.printStackTrace(new PrintWriter(sw));
            String st = sw.toString();
            sb.append(st.length() > 4000 ? st.substring(0, 4000) + "…\n" : st);
        }
        String all = read(c) + sb + "\n";
        if (all.length() > MAX) { // 오래된 것부터 버림 (항목 경계에서 자름)
            all = all.substring(all.length() - MAX);
            int k = all.indexOf("\n" + MARK);
            if (k >= 0) all = all.substring(k + 1);
        }
        try (FileOutputStream out = new FileOutputStream(new File(c.getFilesDir(), FILE))) {
            out.write(all.getBytes(StandardCharsets.UTF_8));
        }
    }

    static synchronized String read(Context c) {
        File f = new File(c.getFilesDir(), FILE);
        if (!f.exists()) return "";
        try { return new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8); }
        catch (Exception e) { return ""; }
    }

    /** 기록 건수 */
    static int count(String log) {
        int n = 0;
        for (int i = log.indexOf(MARK); i >= 0; i = log.indexOf(MARK, i + 1)) if (i == 0 || log.charAt(i - 1) == '\n') n++;
        return n;
    }

    /** 마지막 기록 시각 (없으면 "") */
    static String lastTime(String log) {
        int i = log.lastIndexOf("\n" + MARK);
        i = i >= 0 ? i + 1 : (log.startsWith(MARK) ? 0 : -1);
        if (i < 0) return "";
        int e = log.indexOf(" · ", i);
        return e > i ? log.substring(i + MARK.length(), e) : "";
    }

    static synchronized void clear(Context c) { new File(c.getFilesDir(), FILE).delete(); }

    /** 보낼 내용: 앱 버전·안드로이드 버전·기종 + 기록 */
    static String report(Context c) {
        return "epicro 상태 " + Updater.shown(BuildConfig.VERSION_CODE) + " (빌드 " + BuildConfig.VERSION_CODE + ")\n"
                + "안드로이드 " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ") · " + Build.MANUFACTURER + " " + Build.MODEL + "\n\n"
                + read(c);
    }
}
