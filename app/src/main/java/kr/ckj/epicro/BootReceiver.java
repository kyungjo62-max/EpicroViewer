package kr.ckj.epicro;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** 폰을 켜거나 앱이 업데이트되면 알림 받기를 다시 시작 */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent intent) {
        String a = intent != null ? intent.getAction() : null;
        ServiceLog.add(c, Intent.ACTION_MY_PACKAGE_REPLACED.equals(a) ? "앱 업데이트됨 → 서비스 다시 시작" : "폰 켜짐 → 서비스 다시 시작");
        if (AlertChecker.enabled(c)) PushService.start(c);
        AfkAlarm.kick(c); // 다시 켜지면 알람이 지워지므로 다시 예약
    }
}
