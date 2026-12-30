package kr.ckj.epicro;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** 폰을 켜거나 앱이 업데이트되면 알림 받기를 다시 시작 */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent intent) {
        ErrorLog.install(c);
        if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) Updater.cleanupInstalled(c); // 업데이트 설치 끝: 받아 둔 APK 지움
        if (AlertChecker.enabled(c)) PushService.start(c);
    }
}
