package kr.ckj.epicro;

import android.app.Activity;
import android.app.AlertDialog;
import android.appwidget.AppWidgetManager;
import android.content.Intent;
import android.os.Bundle;

/** 한 창짜리 위젯(2×2·2×1)을 놓을 때: 어느 창을 보여 줄지 고름 (켜진 창 중 위 창 / 아래 창, 사이트에 보이는 순서). 위젯을 길게 눌러 다시 고를 수도 있음 */
public class WidgetConfigActivity extends Activity {
    private int widgetId = AppWidgetManager.INVALID_APPWIDGET_ID;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Intent in = getIntent();
        if (in != null && in.getExtras() != null)
            widgetId = in.getExtras().getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
        setResult(RESULT_CANCELED, new Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId));
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) { finish(); return; }
        // 이 앱의 위젯인지 확인 (다른 앱이 엉뚱한 번호로 열지 못하게)
        android.appwidget.AppWidgetProviderInfo info = AppWidgetManager.getInstance(this).getAppWidgetInfo(widgetId);
        if (info == null || info.provider == null || !getPackageName().equals(info.provider.getPackageName())) { finish(); return; }
        int cur = getSharedPreferences("widget", MODE_PRIVATE).getInt("slot_" + widgetId, 0);
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("위젯에 보여 줄 창")
                .setSingleChoiceItems(new String[]{"위 창", "아래 창"}, cur, (d, which) -> {
                    getSharedPreferences("widget", MODE_PRIVATE).edit().putInt("slot_" + widgetId, which).apply();
                    WidgetProvider.refresh(this, true);
                    setResult(RESULT_OK, new Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId));
                    d.dismiss();
                })
                .setOnDismissListener(d -> finish())
                .show();
    }
}
