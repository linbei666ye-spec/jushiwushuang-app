
package com.jushiwushuang.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.core.app.NotificationCompat;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

public class DrawMonitorWorker extends Worker {

    private static final String API_URL =
            "https://jushiwushuang-api.lin-bei666ye.workers.dev/api?type=current";

    private static final String CHANNEL_ID = "draw_update_channel";
    private static final int NOTIFICATION_ID = 1001;

    public DrawMonitorWorker(
            @NonNull Context context,
            @NonNull WorkerParameters params) {
        super(context, params);
    }

    @NonNull
    @Override
    public Result doWork() {

        HttpURLConnection connection = null;

        try {
            URL url = new URL(API_URL);
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(15000);
            connection.setRequestProperty("Accept", "application/json");

            int status = connection.getResponseCode();

            if (status != 200) {
                return Result.retry();
            }

            InputStream input = connection.getInputStream();
            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(input, "UTF-8"));

            StringBuilder response = new StringBuilder();
            String line;

            while ((line = reader.readLine()) != null) {
                response.append(line);
            }

            reader.close();
            input.close();

            JSONObject root = new JSONObject(response.toString());
            JSONObject data = findDrawData(root);

            if (data == null) {
                return Result.retry();
            }

            String issue = data.optString("issue", "");
            String time = data.optString("time", "");
            String nextIssue = data.optString("nextIssue", "");
            String nextDrawTime = data.optString("nextDrawTime", "");
            JSONArray numbers = data.optJSONArray("numbers");

            if (issue.isEmpty() || numbers == null || numbers.length() != 10) {
                return Result.retry();
            }

            StringBuilder numberText = new StringBuilder();

            for (int i = 0; i < numbers.length(); i++) {
                int number = numbers.optInt(i, -1);

                if (number < 1 || number > 10) {
                    return Result.retry();
                }

                if (i > 0) {
                    numberText.append(",");
                }

                numberText.append(String.format("%02d", number));
            }

            Context context = getApplicationContext();

            SharedPreferences prefs = context.getSharedPreferences(
                    "jushiwushuang_background",
                    Context.MODE_PRIVATE);

            String oldIssue = prefs.getString("last_issue", "");

            prefs.edit()
                    .putString("last_issue", issue)
                    .putString("last_numbers", numberText.toString())
                    .putString("last_time", time)
                    .putString("next_issue", nextIssue)
                    .putString("next_draw_time", nextDrawTime)
                    .apply();

            if (!issue.equals(oldIssue)) {
                showNotification(context, issue, numberText.toString(), time);
            }

            return Result.success();

        } catch (Exception e) {
            return Result.retry();

        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private JSONObject findDrawData(JSONObject root) {

        if (root == null) {
            return null;
        }

        if (root.has("success")
                && root.optBoolean("success")
                && root.has("numbers")
                && root.has("issue")) {
            return root;
        }

        JSONObject data = root.optJSONObject("data");

        if (data != null) {
            JSONObject found = findDrawData(data);

            if (found != null) {
                return found;
            }
        }

        JSONObject result = root.optJSONObject("result");

        if (result != null) {
            JSONObject found = findDrawData(result);

            if (found != null) {
                return found;
            }
        }

        return null;
    }

    private void showNotification(
            Context context,
            String issue,
            String numbers,
            String time) {

        NotificationManager manager =
                (NotificationManager) context.getSystemService(
                        Context.NOTIFICATION_SERVICE);

        if (manager == null) {
            return;
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "开奖数据更新",
                    NotificationManager.IMPORTANCE_DEFAULT);

            channel.setDescription("新一期开奖数据更新提醒");
            manager.createNotificationChannel(channel);
        }

        Notification notification =
                new NotificationCompat.Builder(context, CHANNEL_ID)
                        .setSmallIcon(android.R.drawable.ic_popup_sync)
                        .setContentTitle("举世无双计划：开奖数据已更新")
                        .setContentText("第 " + issue + " 期 号码：" + numbers)
                        .setStyle(new NotificationCompat.BigTextStyle()
                                .bigText(
                                        "最新期号：" + issue
                                                + "\n开奖号码：" + numbers
                                                + "\n开奖时间：" + time))
                        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                        .setAutoCancel(true)
                        .build();

        try {
            manager.notify(NOTIFICATION_ID, notification);
        } catch (SecurityException ignored) {
            // 用户未授予通知权限时，不显示通知。
        }
    }
}
