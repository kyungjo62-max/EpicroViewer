package kr.ckj.epicro;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;

/**
 * 예전 앱 (v56 까지 kr.ckj.epicro). 이름이 바뀌어 새 앱(v1~)이 따로 깔리고 예전 앱은 저절로 지워지지 않음
 * (안드로이드는 앱이 다른 앱을 지우지 못하게 함) → 남아 있으면 알림으로 지우라고 안내, 지워지면 알림도 지움
 */
final class OldApp {
    static final String PKG = "kr.ckj.epicro";
    private static final int NID = 9;

    private OldApp() { }

    static boolean installed(Context c) {
        if (PKG.equals(c.getPackageName())) return false;
        try { c.getPackageManager().getPackageInfo(PKG, 0); return true; } catch (Exception e) { return false; }
    }

    /** 예전 앱 삭제 화면 (앱 정보 → [삭제]) */
    static Intent uninstallScreen() {
        return new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + PKG))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    /** 남아 있으면 알림 (소리는 처음 한 번만), 없으면 알림 지움. 앱을 열 때·알림 받기 서비스가 켜질 때 부름 */
    static void sync(Context ctx) {
        Context c = ctx.getApplicationContext();
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null) return;
        if (!installed(c)) { nm.cancel(NID); return; }
        AlertChecker.createChannel(c);
        PendingIntent pi = PendingIntent.getActivity(c, 9, uninstallScreen(),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, AlertChecker.CH_ALERTS) : new Notification.Builder(c);
        b.setSmallIcon(android.R.drawable.stat_sys_warning)
                .setContentTitle("예전 epicro 상태 앱이 남아 있어요")
                .setContentText("새 앱으로 옮겨졌어요. 눌러서 예전 앱(기본 아이콘)을 지워 주세요")
                .setStyle(new Notification.BigTextStyle().bigText("새 앱(모니터 아이콘)으로 옮겨졌어요. 예전 앱이 같이 있으면 알림이 두 번 오고 배터리도 더 써요.\n눌러서 [삭제]를 누르면 끝이에요."))
                .setContentIntent(pi)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setVisibility(Notification.VISIBILITY_SECRET);
        try { nm.notify(NID, b.build()); } catch (SecurityException ignored) { }
    }
}
