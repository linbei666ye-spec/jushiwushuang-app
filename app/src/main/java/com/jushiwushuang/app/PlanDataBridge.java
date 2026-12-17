
package com.jushiwushuang.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.webkit.JavascriptInterface;
import android.util.Log;

import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

public class PlanDataBridge {

    private static final String TAG = "PlanDataBridge";

    private static final String PREFS =
            "jushiwushuang_background";

    // 必须使用纯网址，不能写成 Markdown 链接
    private static final String API_URL =
            "https://jushiwushuang-api.lin-bei666ye.workers.dev/api?type=current";

    private static final String[] ALLOWED_KEYS = {
            "jushiwushuang_draw_history_v2",
            "jushiwushuang_current_plan_v2",
            "jushiwushuang_plan_records_v2"
    };

    private final SharedPreferences preferences;

    public PlanDataBridge(Context context) {
        preferences = context.getSharedPreferences(
                PREFS,
                Context.MODE_PRIVATE
        );
    }

    @JavascriptInterface
    public void saveItem(String key, String value) {

        if (key == null || value == null) {
            return;
        }

        for (String allowed : ALLOWED_KEYS) {

            if (allowed.equals(key)) {

                try {
                    Object parsed =
                            new JSONTokener(value).nextValue();

                    if (parsed == null) {
                        return;
                    }

                    preferences.edit()
                            .putString(key, value)
                            .apply();

                } catch (Exception e) {
                    Log.e(TAG, "数据格式错误：" + key, e);
                }

                return;
            }
        }
    }

    @JavascriptInterface
    public String getBackgroundState() {

        JSONObject result = new JSONObject();

        try {
            for (String key : ALLOWED_KEYS) {

                if (preferences.contains(key)) {
                    result.put(
                            key,
                            preferences.getString(key, "")
                    );
                }
            }

            return result.toString();

        } catch (Exception e) {
            Log.e(TAG, "读取本地数据失败", e);
            return "{}";
        }
    }

    @JavascriptInterface
    public String getCurrentData() {

        HttpURLConnection connection = null;

        try {
            URL url = new URL(API_URL);

            connection = (HttpURLConnection)
                    url.openConnection();

            connection.setRequestMethod("GET");
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(15000);
            connection.setUseCaches(false);
            connection.setInstanceFollowRedirects(true);

            connection.setRequestProperty(
                    "Accept",
                    "application/json"
            );

            connection.setRequestProperty(
                    "Cache-Control",
                    "no-cache"
            );

            connection.setRequestProperty(
                    "User-Agent",
                    "Mozilla/5.0 Android"
            );

            int status = connection.getResponseCode();

            InputStream stream;

            if (status >= 200 && status < 300) {
                stream = connection.getInputStream();
            } else {
                stream = connection.getErrorStream();
            }

            if (stream == null) {
                JSONObject error = new JSONObject();
                error.put("success", false);
                error.put(
                        "message",
                        "服务器没有返回数据，HTTP " + status
                );
                return error.toString();
            }

            StringBuilder result = new StringBuilder();

            try (BufferedReader reader =
                         new BufferedReader(
                                 new InputStreamReader(
                                         stream,
                                         StandardCharsets.UTF_8
                                 )
                         )) {

                String line;

                while ((line = reader.readLine()) != null) {
                    result.append(line);
                }
            }

            if (status < 200 || status >= 300) {
                JSONObject error = new JSONObject();
                error.put("success", false);
                error.put(
                        "message",
                        "接口请求失败，HTTP " + status
                );
                error.put("detail", result.toString());

                return error.toString();
            }

            JSONObject data =
                    new JSONObject(result.toString());

            Log.i(TAG, "开奖接口读取成功，期号：" +
                    data.optString("issue"));

            return data.toString();

        } catch (Exception e) {

            Log.e(TAG, "开奖接口连接失败", e);

            JSONObject error = new JSONObject();

            try {
                error.put("success", false);

                error.put(
                        "message",
                        "Android读取失败：" +
                                (e.getMessage() == null
                                        ? e.getClass().getSimpleName()
                                        : e.getMessage())
                );

            } catch (Exception ignored) {
            }

            return error.toString();

        } finally {

            if (connection != null) {
                connection.disconnect();
            }
        }
    }
}
