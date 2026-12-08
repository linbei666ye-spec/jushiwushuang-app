
package com.jushiwushuang.app;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;

import java.util.concurrent.TimeUnit;

public class MainActivity extends AppCompatActivity {

    private WebView webView;

    private static final String PAGE_URL =
            "https://linbei666ye-spec.github.io/jushiwushuang-app/";

    private static final String WORK_NAME =
            "jushiwushuang_draw_monitor";

    private static final String FIRST_WORK_NAME =
            "jushiwushuang_first_check";

    private static final int NOTIFICATION_PERMISSION_CODE = 2001;

    private boolean restoringBackgroundData = false;
    private boolean monitorStarted = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        webView = new WebView(this);
        setContentView(webView);

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);

        webView.addJavascriptInterface(
                new PlanDataBridge(this),
                "AndroidPlanBridge"
        );

        webView.setWebViewClient(new WebViewClient() {

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);

                if (url == null || !url.startsWith(PAGE_URL)) {
                    return;
                }

                restoreBackgroundData();
            }
        });

        webView.setWebChromeClient(new WebChromeClient());
        webView.setOverScrollMode(View.OVER_SCROLL_NEVER);

        if (savedInstanceState == null) {
            webView.loadUrl(PAGE_URL);
        } else {
            webView.restoreState(savedInstanceState);
        }

        requestNotificationPermission();
    }

    private void restoreBackgroundData() {

        if (webView == null) {
            return;
        }

        if (restoringBackgroundData) {
            return;
        }

        restoringBackgroundData = true;

        String javascript =
                "(function() {" +
                "try {" +

                "if (!window.AndroidPlanBridge) return 'error';" +

                "var state = JSON.parse(" +
                "window.AndroidPlanBridge.getBackgroundState()" +
                ");" +

                "var keys = [" +
                "'jushiwushuang_draw_history_v2'," +
                "'jushiwushuang_current_plan_v2'," +
                "'jushiwushuang_plan_records_v2'" +
                "];" +

                "var changed = false;" +

                "keys.forEach(function(key) {" +
                "if (Object.prototype.hasOwnProperty.call(state,key)) {" +

                "var oldValue = localStorage.getItem(key);" +
                "var newValue = state[key];" +

                "if (oldValue !== newValue) {" +
                "localStorage.setItem(key,newValue);" +
                "changed = true;" +
                "}" +

                "}" +
                "});" +

                "return changed ? 'reload' : 'same';" +

                "} catch(e) {" +
                "return 'error';" +
                "}" +
                "})();";

        webView.evaluateJavascript(javascript, value -> {

            restoringBackgroundData = false;

            if (webView == null) {
                return;
            }

            if ("\"reload\"".equals(value)) {
                webView.reload();
            } else {
                syncPlanDataToAndroid();
                startDrawMonitorOnce();
            }
        });
    }

    private void syncPlanDataToAndroid() {

        if (webView == null) {
            return;
        }

        String javascript =
                "(function() {" +

                "var keys = [" +
                "'jushiwushuang_draw_history_v2'," +
                "'jushiwushuang_current_plan_v2'," +
                "'jushiwushuang_plan_records_v2'" +
                "];" +

                "function sync(key) {" +
                "try {" +

                "var value = localStorage.getItem(key);" +

                "if (value !== null && window.AndroidPlanBridge) {" +
                "window.AndroidPlanBridge.saveItem(key,value);" +
                "}" +

                "} catch(e) {}" +
                "}" +

                "keys.forEach(sync);" +

                "if (!window.__androidPlanSyncInstalled) {" +

                "window.__androidPlanSyncInstalled = true;" +

                "var originalSet = localStorage.setItem;" +

                "localStorage.setItem = function(key,value) {" +

                "originalSet.call(this,key,value);" +

                "if (keys.indexOf(key) !== -1) {" +
                "sync(key);" +
                "}" +

                "};" +
                "}" +

                "})();";

        webView.evaluateJavascript(javascript, null);
    }

    private void requestNotificationPermission() {

        if (Build.VERSION.SDK_INT >= 33) {

            if (checkSelfPermission(
                    Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {

                ActivityCompat.requestPermissions(
                        this,
                        new String[]{
                                Manifest.permission.POST_NOTIFICATIONS
                        },
                        NOTIFICATION_PERMISSION_CODE
                );
            }
        }
    }

    private void startDrawMonitorOnce() {

        if (monitorStarted) {
            return;
        }

        monitorStarted = true;

        Constraints constraints = new Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build();

        OneTimeWorkRequest firstCheck =
                new OneTimeWorkRequest.Builder(DrawMonitorWorker.class)
                        .setConstraints(constraints)
                        .build();

        WorkManager.getInstance(this).enqueueUniqueWork(
                FIRST_WORK_NAME,
                ExistingWorkPolicy.KEEP,
                firstCheck
        );

        PeriodicWorkRequest periodicCheck =
                new PeriodicWorkRequest.Builder(
                        DrawMonitorWorker.class,
                        15,
                        TimeUnit.MINUTES
                )
                        .setConstraints(constraints)
                        .build();

        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                periodicCheck
        );
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {

        if (webView != null) {
            webView.saveState(outState);
        }

        super.onSaveInstanceState(outState);
    }

    @Override
    public void onBackPressed() {

        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {

        if (webView != null) {
            webView.destroy();
            webView = null;
        }

        super.onDestroy();
    }
}
