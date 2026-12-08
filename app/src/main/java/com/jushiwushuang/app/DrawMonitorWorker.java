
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
import java.math.BigInteger;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.Locale;
import java.util.Random;

public class DrawMonitorWorker extends Worker {

    private static final String API_URL =
            "https://jushiwushuang-api.lin-bei666ye.workers.dev/api?type=current";

    private static final String CHANNEL_ID = "draw_update_channel";
    private static final int NOTIFICATION_ID = 1001;

    private static final String DRAW_KEY =
            "jushiwushuang_draw_history_v2";

    private static final String PLAN_KEY =
            "jushiwushuang_current_plan_v2";

    private static final String RECORD_KEY =
            "jushiwushuang_plan_records_v2";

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
            JSONArray numbers = data.optJSONArray("numbers");

            if (issue.isEmpty() || numbers == null
                    || numbers.length() != 10) {
                return Result.retry();
            }

            ArrayList<Integer> cleanNumbers = new ArrayList<>();

            for (int i = 0; i < numbers.length(); i++) {
                int number = numbers.optInt(i, -1);

                if (number < 1 || number > 10) {
                    return Result.retry();
                }

                cleanNumbers.add(number);
            }

            Context context = getApplicationContext();

            SharedPreferences prefs = context.getSharedPreferences(
                    "jushiwushuang_background",
                    Context.MODE_PRIVATE);

            String oldIssue = prefs.getString("last_issue", "");
            boolean isNewDraw = !issue.equals(oldIssue);

            JSONObject draw = new JSONObject();
            draw.put("issue", issue);
            draw.put("time", time);
            draw.put("numbers", new JSONArray(cleanNumbers));

            JSONArray drawHistory = readArray(
                    prefs.getString(DRAW_KEY, "[]"));

            addDrawHistory(drawHistory, draw);

            JSONArray records = readArray(
                    prefs.getString(RECORD_KEY, "[]"));

            String planText = prefs.getString(PLAN_KEY, "null");
            JSONObject plan = readObject(planText);

            String resultText = "";

            if (plan == null) {
                plan = createPlan(issue);
            } else {
                String lastSettled = plan.optString(
                        "lastSettledIssue", "");

                if (compareIssue(issue, lastSettled) > 0
                        && "进行中".equals(
                        plan.optString("status", "进行中"))) {

                    resultText = settlePlan(
                            plan, records, issue, time, cleanNumbers);

                    if ("收米".equals(resultText)
                            || "挂".equals(resultText)) {

                        plan = createPlan(issue);
                    }
                }
            }

            prefs.edit()
                    .putString("last_issue", issue)
                    .putString("last_numbers", joinNumbers(cleanNumbers))
                    .putString("last_time", time)
                    .putString(DRAW_KEY, drawHistory.toString())
                    .putString(PLAN_KEY, plan.toString())
                    .putString(RECORD_KEY, records.toString())
                    .apply();

            if (isNewDraw) {
                showNotification(
                        context,
                        issue,
                        joinNumbers(cleanNumbers),
                        time,
                        resultText
                );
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

        if (root.optBoolean("success")
                && root.has("numbers")
                && root.has("issue")) {
            return root;
        }

        JSONObject data = root.optJSONObject("data");

        if (data != null) {
            JSONObject found = findDrawData(data);
            if (found != null) return found;
        }

        JSONObject result = root.optJSONObject("result");

        if (result != null) {
            JSONObject found = findDrawData(result);
            if (found != null) return found;
        }

        return null;
    }

    private JSONObject readObject(String value) {
        try {
            JSONObject object = new JSONObject(value);

            if (object.isNull("id")) {
                return null;
            }

            return object;

        } catch (Exception e) {
            return null;
        }
    }

    private JSONArray readArray(String value) {
        try {
            return new JSONArray(value);
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    private JSONObject createPlan(String baseIssue)
            throws Exception {

        ArrayList<Integer> all = new ArrayList<>();

        for (int i = 1; i <= 10; i++) {
            all.add(i);
        }

        Collections.shuffle(all);

        JSONArray codes = new JSONArray();

        ArrayList<Integer> selected = new ArrayList<>(
                all.subList(0, 7));

        Collections.sort(selected);

        for (Integer number : selected) {
            codes.put(number);
        }

        JSONObject plan = new JSONObject();

        plan.put("id", System.currentTimeMillis());
        plan.put("position", new Random().nextInt(10) + 1);
        plan.put("codes", codes);
        plan.put("startIssue", nextIssue(baseIssue));
        plan.put("lastSettledIssue", baseIssue);
        plan.put("count", 0);
        plan.put("results", new JSONArray());
        plan.put("status", "进行中");
        plan.put("createdAt", nowText());

        return plan;
    }

    private String settlePlan(
            JSONObject plan,
            JSONArray records,
            String issue,
            String time,
            ArrayList<Integer> numbers) throws Exception {

        int position = plan.optInt("position", 0);

        if (position < 1 || position > 10) {
            return "";
        }

        JSONArray codes = plan.optJSONArray("codes");

        if (codes == null || codes.length() != 7) {
            return "";
        }

        int actual = numbers.get(position - 1);
        boolean hit = false;

        for (int i = 0; i < codes.length(); i++) {
            if (codes.optInt(i) == actual) {
                hit = true;
                break;
            }
        }

        int count = plan.optInt("count", 0) + 1;

        JSONArray results = plan.optJSONArray("results");

        if (results == null) {
            results = new JSONArray();
        }

        JSONObject oneResult = new JSONObject();
        oneResult.put("issue", issue);
        oneResult.put("actual", actual);
        oneResult.put("hit", hit);
        oneResult.put("time", time);

        results.put(oneResult);

        plan.put("count", count);
        plan.put("lastSettledIssue", issue);
        plan.put("results", results);

        if (hit) {
            finishPlan(plan, records, "收米");
            return "收米";
        }

        if (count >= 3) {
            finishPlan(plan, records, "挂");
            return "挂";
        }

        return hit ? "中" : "挂";
    }

    private void finishPlan(
            JSONObject plan,
            JSONArray records,
            String result) throws Exception {

        JSONObject finished = new JSONObject();

        finished.put("id", plan.optLong("id"));
        finished.put("startIssue", plan.optString("startIssue"));
        finished.put("position", plan.optInt("position"));
        finished.put("codes", plan.optJSONArray("codes"));
        finished.put("count", plan.optInt("count"));
        finished.put("result", result);
        finished.put("results", plan.optJSONArray("results"));
        finished.put("createdAt", plan.optString("createdAt"));
        finished.put("finishedAt", nowText());

        JSONArray updated = new JSONArray();
        updated.put(finished);

        for (int i = 0; i < records.length() && i < 99; i++) {
            updated.put(records.get(i));
        }

        while (updated.length() > 100) {
            updated.remove(updated.length() - 1);
        }

        for (int i = 0; i < updated.length(); i++) {
            records.put(i, updated.get(i));
        }

        while (records.length() > 100) {
            records.remove(records.length() - 1);
        }
    }

    private void addDrawHistory(
            JSONArray history,
            JSONObject draw) throws Exception {

        String issue = draw.optString("issue");

        for (int i = 0; i < history.length(); i++) {
            JSONObject old = history.optJSONObject(i);

            if (old != null
                    && issue.equals(old.optString("issue"))) {
                return;
            }
        }

        JSONArray updated = new JSONArray();
        updated.put(draw);

        for (int i = 0; i < history.length() && i < 14; i++) {
            updated.put(history.get(i));
        }

        while (updated.length() > 15) {
            updated.remove(updated.length() - 1);
        }

        for (int i = 0; i < updated.length(); i++) {
            history.put(i, updated.get(i));
        }

        while (history.length() > 15) {
            history.remove(history.length() - 1);
        }
    }

    private int compareIssue(String a, String b) {
        try {
            return new BigInteger(a).compareTo(new BigInteger(b));
        } catch (Exception e) {
            return a.compareTo(b);
        }
    }

    private String nextIssue(String issue) {
        try {
            String next = new BigInteger(issue)
                    .add(BigInteger.ONE).toString();

            while (next.length() < issue.length()) {
                next = "0" + next;
            }

            return next;

        } catch (Exception e) {
            return issue;
        }
    }

    private String joinNumbers(ArrayList<Integer> numbers) {
        StringBuilder result = new StringBuilder();

        for (int i = 0; i < numbers.size(); i++) {
            if (i > 0) result.append(",");

            result.append(String.format(
                    Locale.US, "%02d", numbers.get(i)));
        }

        return result.toString();
    }

    private String nowText() {
        return new SimpleDateFormat(
                "yyyy-MM-dd HH:mm:ss",
                Locale.getDefault()
        ).format(new Date());
    }

    private void showNotification(
            Context context,
            String issue,
            String numbers,
            String time,
            String resultText) {

        NotificationManager manager =
                (NotificationManager) context.getSystemService(
                        Context.NOTIFICATION_SERVICE);

        if (manager == null) return;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "开奖数据更新",
                    NotificationManager.IMPORTANCE_DEFAULT);

            channel.setDescription("新一期开奖数据和计划结算提醒");
            manager.createNotificationChannel(channel);
        }

        String detail =
                "最新期号：" + issue
                        + "\n开奖号码：" + numbers
                        + "\n开奖时间：" + time;

        if (!resultText.isEmpty()) {
            detail += "\n本期计划结果：" + resultText;
        }

        Notification notification =
                new NotificationCompat.Builder(context, CHANNEL_ID)
                        .setSmallIcon(android.R.drawable.ic_popup_sync)
                        .setContentTitle("举世无双计划：开奖数据已更新")
                        .setContentText("第 " + issue + " 期 · " + numbers)
                        .setStyle(new NotificationCompat.BigTextStyle()
                                .bigText(detail))
                        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                        .setAutoCancel(true)
                        .build();

        try {
            manager.notify(NOTIFICATION_ID, notification);
        } catch (SecurityException ignored) {
        }
    }
}
