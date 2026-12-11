package org.bibletoday.app;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.PersistableBundle;

import java.io.IOException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** One network attempt per calendar day for all records watching the configured channel. */
public final class ChannelScanJob extends JobService {
    static final String CHANGED = "org.bibletoday.app.SCAN_CHANGED";
    private static final int FIRST_JOB = 7100;
    private static final LocalTime TARGET_TIME = LocalTime.of(20, 0);
    private static volatile int runningJob = -1;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Thread worker;
    private JobParameters active;

    static synchronized void schedule(Context context, Diary diary) {
        LocalDate today = LocalDate.now();
        String channel = diary.channel();
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        boolean checkedToday = !channel.isEmpty() && diary.attempted(channel, today);
        LocalDate due = channel.isEmpty() ? null : nextDay(diary.sermons(), today, checkedToday);
        if (due == null) {
            for (int id = FIRST_JOB; id <= FIRST_JOB + 1; id++) {
                if (runningJob != id && scheduler.getPendingJob(id) != null) scheduler.cancel(id);
            }
            return;
        }
        int selectedId = FIRST_JOB + (int) Math.floorMod(due.toEpochDay(), 2L);
        int otherId = FIRST_JOB + FIRST_JOB + 1 - selectedId;
        JobInfo current = scheduler.getPendingJob(selectedId);
        if (runningJob == selectedId || current != null && channel.equals(current.getExtras().getString("channel"))
                && due.toString().equals(current.getExtras().getString("date"))) return;

        ZoneId zone = ZoneId.systemDefault();
        long delay = Math.max(0, Duration.between(java.time.Instant.now(),
                due.atTime(TARGET_TIME).atZone(zone).toInstant()).toMillis());
        PersistableBundle meta = new PersistableBundle();
        meta.putString("date", due.toString());
        meta.putString("channel", channel);
        int status = scheduler.schedule(new JobInfo.Builder(selectedId,
                new ComponentName(context, ChannelScanJob.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setMinimumLatency(delay)
                .setPersisted(true)
                .setExtras(meta)
                .build());
        if (status == JobScheduler.RESULT_SUCCESS && runningJob != otherId
                && scheduler.getPendingJob(otherId) != null) {
            scheduler.cancel(otherId);
        }
    }

    static boolean insideWindow(LocalDate sermon, LocalDate day) {
        return day.isAfter(sermon) && !day.isAfter(sermon.plusDays(6));
    }

    static LocalDate nextDay(List<Diary.Sermon> records, LocalDate today, boolean checkedToday) {
        LocalDate earliest = null;
        LocalDate available = checkedToday ? today.plusDays(1) : today;
        for (Diary.Sermon sermon : records) {
            if (sermon.videoId != null) continue;
            LocalDate first = sermon.date.plusDays(1);
            LocalDate due = available.isBefore(first) ? first : available;
            if (insideWindow(sermon.date, due) && (earliest == null || due.isBefore(earliest))) {
                earliest = due;
            }
        }
        return earliest;
    }

    @Override public boolean onStartJob(JobParameters params) {
        if (active != null) return false;
        active = params;
        runningJob = params.getJobId();
        worker = new Thread(() -> {
            Diary diary = Diary.open(getApplicationContext());
            try {
                scan(diary, params.getExtras().getString("channel", ""));
            } catch (RuntimeException error) {
                android.util.Log.e("BibleToday", "Channel check could not complete", error);
            } finally {
                main.post(() -> {
                    if (active != params) return;
                    active = null;
                    worker = null;
                    runningJob = -1;
                    jobFinished(params, false);
                    new Thread(() -> schedule(getApplicationContext(), diary),
                            "bible-scan-schedule").start();
                    sendBroadcast(new Intent(CHANGED).setPackage(getPackageName()));
                });
            }
        }, "bible-channel-check");
        worker.start();
        return true;
    }

    @Override public boolean onStopJob(JobParameters params) {
        if (active == params) {
            active = null;
            runningJob = -1;
            if (worker != null) worker.interrupt();
            worker = null;
        }
        return true;
    }

    private void scan(Diary diary, String channel) {
        ZoneId zone = ZoneId.systemDefault();
        LocalDate today = LocalDate.now(zone);
        if (channel.isEmpty() || !channel.equals(diary.channel())) return;
        List<Diary.Sermon> pending = new ArrayList<>();
        for (Diary.Sermon sermon : diary.sermons()) {
            if (sermon.videoId == null && insideWindow(sermon.date, today)) pending.add(sermon);
        }
        if (pending.isEmpty() || Thread.currentThread().isInterrupted() || !diary.claim(channel, today)) return;
        Map<Long, List<YouTube.Video>> matches = new LinkedHashMap<>();
        String state = "error";
        try {
            Bible bible = Bible.open(getApplicationContext());
            List<YouTube.Video> feed = YouTube.uploads(channel, zone);
            for (Diary.Sermon sermon : pending) matches.put(sermon.id, YouTube.match(sermon, bible, feed, today));
            state = "checked";
        } catch (IOException error) {
            android.util.Log.i("BibleToday", "Public channel feed unavailable");
        } finally {
            diary.finishScan(channel, today, state, matches, pending);
        }
    }
}
