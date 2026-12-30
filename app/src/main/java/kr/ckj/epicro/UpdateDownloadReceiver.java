package kr.ckj.epicro;

import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * 업데이트 파일을 다 받았을 때 (안드로이드 다운로드가 보냄, 보내는 쪽 권한으로 막아 둠).
 * 이 앱이 시작한 그 다운로드인지·정말 다 받았는지 확인한 뒤 "받기 완료 · 눌러서 설치" 알림을 띄움.
 * (안드로이드 다운로드의 완료 알림은 폰에 따라 눌러도 설치 화면이 안 열려서 쓰지 않음)
 */
public class UpdateDownloadReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        ErrorLog.install(c);
        if (!DownloadManager.ACTION_DOWNLOAD_COMPLETE.equals(i.getAction())) return;
        long id = i.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1);
        if (id < 0) return;
        PendingResult r = goAsync();
        Context app = c.getApplicationContext();
        new Thread(() -> {
            try { Updater.downloadFinished(app, id); } catch (Exception ignored) { }
            finally { r.finish(); }
        }).start();
    }
}
