
package com.jushiwushuang.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.webkit.JavascriptInterface;

import org.json.JSONObject;

public class PlanDataBridge {

    private static final String PREFS =
            "jushiwushuang_background";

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
                preferences.edit()
                        .putString(key, value)
                        .apply();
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
            return "{}";
        }
    }
}
