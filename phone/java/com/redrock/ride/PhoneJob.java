package com.redrock.ride;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;

/** Syncs about every half hour while the phone is on Wi-Fi, also after a restart. */
public final class PhoneJob extends JobService {
    static void schedule(Context c) {
        JobScheduler s = c.getSystemService(JobScheduler.class); if (s.getPendingJob(1) != null) return;
        s.schedule(new JobInfo.Builder(1, new ComponentName(c, PhoneJob.class)).setPeriodic(30 * 60_000).setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED).setPersisted(true).build());
    }
    @Override public boolean onStartJob(JobParameters p) { new Thread(() -> { PhoneSync.run(this); jobFinished(p, false); }).start(); return true; }
    /** Out of time. Every finished ride is already noted, so the next run carries on from there. */
    @Override public boolean onStopJob(JobParameters p) { return false; }
}
