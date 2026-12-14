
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
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

public class DrawMonitorWorker extends Worker {

    private static final String API_BASE =
            "https://jushiwushuang-api.lin-bei666ye.workers.dev/api";

    private static final String CURRENT_URL =
            API_BASE + "?type=current";

    private static final String HISTORY_URL =
            API_BASE + "?type=history";

    private static final String PREFS_NAME =
            "jushiwushuang_background";

    private static final String DRAW_KEY =
            "jushiwushuang_draw_history_v2";

    private static final String PLAN_KEY =
            "jushiwushuang_current_plan_v2";

    private static final String RECORD_KEY =
            "jushiwushuang_plan_records_v2";

    private static final String CHANNEL_ID =
            "draw_update_channel";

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
            JSONObject currentRoot = requestJSON(CURRENT_URL);
            JSONObject currentData = findDrawData(currentRoot);

            if (currentData == null) {
                return Result.retry();
            }

            if (!"10037".equals(currentRoot.optString(
                    "lotCode", currentData.optString("lotCode", "10037")))) {
                return Result.retry();
            }

            JSONObject current = normalizeDraw(currentData);

            if (current == null) {
                return Result.retry();
            }

            JSONObject historyRoot = requestJSON(HISTORY_URL);

            if (!historyRoot.optBoolean("success", false)) {
                return Result.retry();
            }

            JSONArray historyArray =
                    historyRoot.optJSONArray("draws");

            if (historyArray == null) {
                return Result.retry();
            }

            ArrayList<JSONObject> allDraws =
                    new ArrayList<>();

            for (int i = 0; i < historyArray.length(); i++) {
                JSONObject item = historyArray.optJSONObject(i);
                JSONObject draw = normalizeDraw(item);

                if (draw != null) {
                    allDraws.add(draw);
                }
            }

            addOrReplaceDraw(allDraws, current);

            Collections.sort(allDraws,
                    (a, b) -> compareIssue(
                            a.optString("issue"),
                            b.optString("issue")
                    )
            );

            Context context = getApplicationContext();

            SharedPreferences prefs =
                    context.getSharedPreferences(
                            PREFS_NAME,
                            Context.MODE_PRIVATE
                    );

            String oldIssue =
                    prefs.getString("last_issue", "");

            JSONArray drawHistory = buildLatestDrawHistory(
                    readArray(prefs.getString(DRAW_KEY, "[]")),
                    allDraws
            );

            JSONArray records =
                    readArray(prefs.getString(RECORD_KEY, "[]"));

            JSONObject plan =
                    readObject(prefs.getString(PLAN_KEY, "null"));

            if (plan == null) {
                plan = createPlan(current.optString("issue"));
            }

            Map<String, String> settlementResults =
                    new HashMap<>();

            for (JSONObject draw : allDraws) {

                String issue = draw.optString("issue");

                String lastSettled =
                        plan.optString("lastSettledIssue", "");

                if (compareIssue(issue, lastSettled) <= 0) {
                    continue;
                }

                String expectedIssue = nextIssue(
                        plan.optString("startIssue", ""),
                        plan.optInt("count", 0)
                );

                int comparison =
                        compareIssue(issue, expectedIssue);

                // 尚未到计划应结算的期号。
                if (comparison < 0) {
                    continue;
                }

                // 中间期号缺失，不允许跳过。
                if (comparison > 0) {
                    break;
                }

                JSONArray numberArray =
                        draw.optJSONArray("numbers");

                if (numberArray == null ||
                        numberArray.length() != 10) {
                    continue;
                }

                ArrayList<Integer> numbers =
                        new ArrayList<>();

                for (int i = 0; i < numberArray.length(); i++) {
                    numbers.add(numberArray.optInt(i));
                }

                String result = settlePlan(
                        plan,
                        records,
                        draw,
                        numbers
                );

                if (!result.isEmpty()) {
                    settlementResults.put(issue, result);
                }

                if ("收米".equals(result) ||
                        "挂".equals(result)) {

                    plan = createPlan(issue);
                }
            }

            String currentIssue =
                    current.optString("issue");

            String resultText =
                    settlementResults.getOrDefault(
                            currentIssue, "");

            String currentNumbers =
                    joinNumbers(current.optJSONArray("numbers"));

            String currentTime =
                    current.optString("time", "");

            SharedPreferences.Editor editor =
                    prefs.edit();

            editor.putString(
                    "last_issue", currentIssue);

            editor.putString(
                    "last_numbers", currentNumbers);

            editor.putString(
                    "last_time", currentTime);

            editor.putString(
                    DRAW_KEY, drawHistory.toString());

            editor.putString(
                    PLAN_KEY, plan.toString());

            editor.putString(
                    RECORD_KEY, records.toString());

            // 一次提交，避免只写入部分状态。
            boolean saved = editor.commit();

            if (!saved) {
                return Result.retry();
            }

            if (!currentIssue.equals(oldIssue)) {
                showNotification(
                        context,
                        currentIssue,
                        currentNumbers,
                        currentTime,
                        resultText
                );
            }

            return Result.success();

        } catch (Exception e) {
            android.util.Log.e(
                    "DrawMonitorWorker",
                    "后台开奖检查失败",
                    e
            );

            return Result.retry();

        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private JSONObject requestJSON(String address)
            throws Exception {

        HttpURLConnection connection = null;

        try {
            URL url = new URL(address);

            connection =
                    (HttpURLConnection) url.openConnection();

            connection.setRequestMethod("GET");
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(15000);
            connection.setUseCaches(false);

            connection.setRequestProperty(
                    "Accept", "application/json");

            connection.setRequestProperty(
                    "Cache-Control", "no-cache");

            int status = connection.getResponseCode();

            if (status != 200) {
                throw new Exception(
                        "接口请求失败，HTTP " + status);
            }

            try (InputStream input =
                         connection.getInputStream();

                 BufferedReader reader =
                         new BufferedReader(
                                 new InputStreamReader(
                                         input,
                                         StandardCharsets.UTF_8
                                 )
                         )) {

                StringBuilder response =
                        new StringBuilder();

                String line;

                while ((line = reader.readLine()) != null) {
                    response.append(line);
                }

                return new JSONObject(response.toString());
            }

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

    private JSONObject normalizeDraw(JSONObject item) {

        if (item == null) {
            return null;
        }

        String issue = item.optString("issue", "");

        JSONArray source = item.optJSONArray("numbers");

        if (issue.isEmpty() ||
                source == null ||
                source.length() != 10) {
            return null;
        }

        JSONArray numbers = new JSONArray();

        boolean[] used = new boolean[11];

        for (int i = 0; i < 10; i++) {

            int number = source.optInt(i, -1);

            if (number < 1 ||
                    number > 10 ||
                    used[number]) {
                return null;
            }

            used[number] = true;
            numbers.put(number);
        }

        JSONObject draw = new JSONObject();

        try {
            draw.put("issue", issue);
            draw.put("time", item.optString("time", "--"));
            draw.put("numbers", numbers);

            return draw;

        } catch (Exception e) {
            return null;
        }
    }

    private JSONObject readObject(String value) {

        try {
            JSONObject object = new JSONObject(value);

            if (object.isNull("id")) {
                return null;
            }

            JSONArray codes = object.optJSONArray("codes");

            if (codes == null || codes.length() != 7) {
                return null;
            }

            if (object.optInt("position", 0) < 1 ||
                    object.optInt("position", 0) > 10) {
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

        ArrayList<Integer> selected =
                new ArrayList<>(all.subList(0, 7));

        Collections.sort(selected);

        JSONArray codes = new JSONArray();

        for (Integer number : selected) {
            codes.put(number);
        }

        JSONObject plan = new JSONObject();

        plan.put("id", System.currentTimeMillis());

        plan.put(
                "position",
                new Random().nextInt(10) + 1
        );

        plan.put("codes", codes);

        plan.put(
                "startIssue",
                nextIssue(baseIssue, 1)
        );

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
            JSONObject draw,
            ArrayList<Integer> numbers)
            throws Exception {

        int position = plan.optInt("position", 0);

        JSONArray codes = plan.optJSONArray("codes");

        if (position < 1 ||
                position > 10 ||
                codes == null ||
                codes.length() != 7) {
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

        JSONArray results =
                plan.optJSONArray("results");

        if (results == null) {
            results = new JSONArray();
        }

        JSONObject oneResult = new JSONObject();

        oneResult.put(
                "issue",
                draw.optString("issue")
        );

        oneResult.put("actual", actual);
        oneResult.put("hit", hit);

        oneResult.put(
                "time",
                draw.optString("time", "--")
        );

        results.put(oneResult);

        plan.put("count", count);

        plan.put(
                "lastSettledIssue",
                draw.optString("issue")
        );

        plan.put("results", results);

        if (hit) {
            finishPlan(plan, records, "收米");
            return "收米";
        }

        if (count >= 3) {
            finishPlan(plan, records, "挂");
            return "挂";
        }

        return "继续";
    }

    private void finishPlan(
            JSONObject plan,
            JSONArray records,
            String result)
            throws Exception {

        JSONObject finished = new JSONObject();

        finished.put("id", plan.optLong("id"));

        finished.put(
                "startIssue",
                plan.optString("startIssue")
        );

        finished.put(
                "position",
                plan.optInt("position")
        );

        finished.put(
                "codes",
                plan.optJSONArray("codes")
        );

        finished.put(
                "count",
                plan.optInt("count")
        );

        finished.put("result", result);

        finished.put(
                "results",
                plan.optJSONArray("results")
        );

        finished.put(
                "createdAt",
                plan.optString("createdAt")
        );

        finished.put("finishedAt", nowText());

        // 新记录放在最前面，旧记录向后移动。
        JSONArray updated = new JSONArray();

        updated.put(finished);

        for (int i = 0;
             i < records.length() && i < 99;
             i++) {

            updated.put(records.get(i));
        }

        while (updated.length() > 100) {
            updated.remove(updated.length() - 1);
        }

        // 正确替换原数组，避免旧记录残留。
        for (int i = records.length() - 1; i >= 0; i--) {
            records.remove(i);
        }

        for (int i = 0; i < updated.length(); i++) {
            records.put(updated.get(i));
        }
    }

    private JSONArray buildLatestDrawHistory(
            JSONArray oldHistory,
            ArrayList<JSONObject> newDraws)
            throws Exception {

        Map<String, JSONObject> map =
                new HashMap<>();

        for (int i = 0; i < oldHistory.length(); i++) {

            JSONObject item =
                    normalizeDraw(oldHistory.optJSONObject(i));

            if (item != null) {
                map.put(item.optString("issue"), item);
            }
        }

        for (JSONObject draw : newDraws) {
            map.put(draw.optString("issue"), draw);
        }

        ArrayList<JSONObject> sorted =
                new ArrayList<>(map.values());

        sorted.sort((a, b) ->
                compareIssue(
                        b.optString("issue"),
                        a.optString("issue")
                )
        );

        JSONArray result = new JSONArray();

        for (int i = 0; i < sorted.size() && i < 15; i++) {
            result.put(sorted.get(i));
        }

        return result;
    }

    private void addOrReplaceDraw(
            ArrayList<JSONObject> draws,
            JSONObject newDraw) {

        String issue = newDraw.optString("issue");

        for (int i = 0; i < draws.size(); i++) {

            if (issue.equals(
                    draws.get(i).optString("issue"))) {

                draws.set(i, newDraw);
                return;
            }
        }

        draws.add(newDraw);
    }

    private int compareIssue(String a, String b) {

        try {
            return new BigInteger(a).compareTo(
                    new BigInteger(b)
            );

        } catch (Exception e) {
            return a.compareTo(b);
        }
    }

    private String nextIssue(String issue, int step) {

        try {
            String next = new BigInteger(issue)
                    .add(BigInteger.valueOf(step))
                    .toString();

            while (next.length() < issue.length()) {
                next = "0" + next;
            }

            return next;

        } catch (Exception e) {
            return issue;
        }
    }

    private String joinNumbers(JSONArray numbers) {

        if (numbers == null) {
            return "";
        }

        StringBuilder result = new StringBuilder();

        for (int i = 0; i < numbers.length(); i++) {

            if (i > 0) {
                result.append(",");
            }

            result.append(String.format(
                    Locale.US,
                    "%02d",
                    numbers.optInt(i)
            ));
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
                        Context.NOTIFICATION_SERVICE
                );

        if (manager == null) {
            return;
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {

            NotificationChannel channel =
                    new NotificationChannel(
                            CHANNEL_ID,
                            "开奖数据更新",
                            NotificationManager.IMPORTANCE_DEFAULT
                    );

            channel.setDescription(
                    "新一期开奖数据和计划结算提醒"
            );

            manager.createNotificationChannel(channel);
        }

        String detail =
                "最新期号：" + issue +
                "\n开奖号码：" + numbers +
                "\n开奖时间：" + time;

        if (!resultText.isEmpty()) {
            detail += "\n本期计划结果：" + resultText;
        }

        Notification notification =
                new NotificationCompat.Builder(
                        context,
                        CHANNEL_ID
                )
                        .setSmallIcon(
                                android.R.drawable.ic_popup_sync
                        )
                        .setContentTitle(
                                "举世无双计划：开奖数据已更新"
                        )
                        .setContentText(
                                "第 " + issue + " 期 · " + numbers
                        )
                        .setStyle(
                                new NotificationCompat.BigTextStyle()
                                        .bigText(detail)
                        )
                        .setPriority(
                                NotificationCompat.PRIORITY_DEFAULT
                        )
                        .setAutoCancel(true)
                        .build();

        try {
            manager.notify(NOTIFICATION_ID, notification);
        } catch (SecurityException ignored) {
        }
    }
}
