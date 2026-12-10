package kr.ckj.epicro;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;

/** 15분마다 상태 확인 (안드로이드가 배터리에 맞춰 묶어서 실행) */
public class AlertJobService extends JobService {

    private static final int JOB_ID = 100;
    private static final long PERIOD_MS = 15 * 60_000L;
    private static final long FLEX_MS = 5 * 60_000L;

    static void schedule(Context c) {
        JobScheduler js = c.getSystemService(JobScheduler.class);
        if (js == null) return;
        if (!AlertChecker.enabled(c)) { js.cancel(JOB_ID); return; }
        for (JobInfo j : js.getAllPendingJobs()) {
            if (j.getId() == JOB_ID && j.getIntervalMillis() == PERIOD_MS) return; // 이미 예약됨
        }
        JobInfo job = new JobInfo.Builder(JOB_ID, new ComponentName(c, AlertJobService.class))
                .setPeriodic(PERIOD_MS, FLEX_MS)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true) // 재부팅 후에도 유지
                .build();
        try { js.schedule(job); } catch (Exception ignored) { } // 예약 실패해도 앱은 계속 동작
    }

    static void cancel(Context c) {
        JobScheduler js = c.getSystemService(JobScheduler.class);
        if (js != null) js.cancel(JOB_ID);
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        new Thread(() -> {
            try { new AlertChecker(this).run(); } catch (Exception ignored) { }
            jobFinished(params, false);
        }).start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) { return false; }
}
