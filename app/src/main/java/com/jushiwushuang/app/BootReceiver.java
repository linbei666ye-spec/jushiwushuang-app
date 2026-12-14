
package com.jushiwushuang.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;

import java.util.concurrent.TimeUnit;

public class BootReceiver extends BroadcastReceiver {

    private static final String TAG = "BootReceiver";

    private static final String PERIODIC_WORK_NAME =
            "jushiwushuang_boot_recovery";

    @Override
    public void onReceive(Context context, Intent intent) {

        if (intent == null
                || !Intent.ACTION_BOOT_COMPLETED.equals(
                        intent.getAction()
                )) {
            return;
        }

        try {

            Constraints constraints =
                    new Constraints.Builder()
                            .setRequiredNetworkType(
                                    NetworkType.CONNECTED
                            )
                            .build();

            PeriodicWorkRequest request =
                    new PeriodicWorkRequest.Builder(
                            DrawMonitorWorker.class,
                            15,
                            TimeUnit.MINUTES
                    )
                            .setConstraints(constraints)
                            .build();

            WorkManager.getInstance(
                    context.getApplicationContext()
            ).enqueueUniquePeriodicWork(
                    PERIODIC_WORK_NAME,
                    ExistingPeriodicWorkPolicy.KEEP,
                    request
            );

            Log.d(TAG, "手机开机，已安排后台数据恢复任务");

        } catch (Exception e) {

            Log.e(TAG, "开机后台任务安排失败", e);
        }
    }
}
