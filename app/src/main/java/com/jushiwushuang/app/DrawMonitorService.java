
package com.jushiwushuang.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.work.Constraints;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;

public class DrawMonitorService extends Service {

    private static final String TAG = "DrawMonitorService";

    private static final String CHANNEL_ID =
            "draw_monitor_service";

    private static final int SERVICE_NOTIFICATION_ID = 1002;

    private static final String CHECK_WORK_NAME =
            "jushiwushuang_draw_check_once";

    private static final long CHECK_INTERVAL_MS = 30_000L;

    private final Handler handler =
            new Handler(Looper.getMainLooper());

    private boolean serviceRunning = false;

    private final Runnable checkRunnable = new Runnable() {
        @Override
        public void run() {

            if (!serviceRunning) {
                return;
            }

            enqueueCheck();

            handler.postDelayed(
                    this,
                    CHECK_INTERVAL_MS
            );
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();

        createChannel();

        startForeground(
                SERVICE_NOTIFICATION_ID,
                buildNotification(
                        "正在后台监控开奖数据，每30秒检查一次"
                )
        );

        serviceRunning = true;

        handler.removeCallbacks(checkRunnable);
        handler.post(checkRunnable);

        Log.d(TAG, "后台开奖监控服务已启动");
    }

    @Override
    public int onStartCommand(
            Intent intent,
            int flags,
            int startId
    ) {

        if (!serviceRunning) {
            serviceRunning = true;
            handler.removeCallbacks(checkRunnable);
            handler.post(checkRunnable);
        }

        return START_STICKY;
    }

    private void enqueueCheck() {

        try {

            Constraints constraints =
                    new Constraints.Builder()
                            .setRequiredNetworkType(
                                    NetworkType.CONNECTED
                            )
                            .build();

            OneTimeWorkRequest request =
                    new OneTimeWorkRequest.Builder(
                            DrawMonitorWorker.class
                    )
                            .setConstraints(constraints)
                            .build();

            WorkManager.getInstance(
                    getApplicationContext()
            ).enqueueUniqueWork(
                    CHECK_WORK_NAME,
                    ExistingWorkPolicy.KEEP,
                    request
            );

            Log.d(TAG, "已触发后台开奖检查");

        } catch (Exception e) {

            Log.e(
                    TAG,
                    "触发后台开奖检查失败",
                    e
            );
        }
    }

    private void createChannel() {

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {

            NotificationManager manager =
                    getSystemService(NotificationManager.class);

            if (manager != null
                    && manager.getNotificationChannel(
                            CHANNEL_ID
                    ) == null) {

                NotificationChannel channel =
                        new NotificationChannel(
                                CHANNEL_ID,
                                "后台开奖监控",
                                NotificationManager.IMPORTANCE_LOW
                        );

                channel.setDescription(
                        "保持举世无双计划在后台监控开奖数据"
                );

                manager.createNotificationChannel(channel);
            }
        }
    }

    private Notification buildNotification(String text) {

        return new NotificationCompat.Builder(
                this,
                CHANNEL_ID
        )
                .setSmallIcon(
                        android.R.drawable.ic_popup_sync
                )
                .setContentTitle(
                        "举世无双计划 · 后台监控中"
                )
                .setContentText(text)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setPriority(
                        NotificationCompat.PRIORITY_LOW
                )
                .build();
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {

        Log.d(TAG, "应用任务从最近任务列表移除");

        super.onTaskRemoved(rootIntent);
    }

    @Override
    public void onDestroy() {

        serviceRunning = false;

        handler.removeCallbacks(checkRunnable);

        Log.d(TAG, "后台开奖监控服务已销毁");

        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
