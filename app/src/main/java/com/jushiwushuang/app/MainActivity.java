
package com.jushiwushuang.app;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.webkit.ConsoleMessage;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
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

    private static final String TAG = "Jushiwushuang";

    private static final String PAGE_URL =
            "https://linbei666ye-spec.github.io/jushiwushuang-app/";

    private static final String WORK_NAME =
            "jushiwushuang_draw_monitor";

    private static final String FIRST_WORK_NAME =
            "jushiwushuang_first_check";

    private static final int NOTIFICATION_PERMISSION_CODE = 2001;

    private WebView webView;

    private boolean restoringBackgroundData = false;
    private boolean monitorStarted = false;
    private boolean errorPageShowing = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        WebView.setWebContentsDebuggingEnabled(true);

        webView = new WebView(this);
        setContentView(webView);

        WebSettings settings = webView.getSettings();

        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setJavaScriptCanOpenWindowsAutomatically(true);
        settings.setLoadsImagesAutomatically(true);
        settings.setAllowContentAccess(true);
        settings.setAllowFileAccess(false);
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        settings.setCacheMode(WebSettings.LOAD_NO_CACHE);

        if (Build.VERSION.SDK_INT >= 21) {
            settings.setMixedContentMode(
                    WebSettings.MIXED_CONTENT_NEVER_ALLOW
            );
        }

        if (Build.VERSION.SDK_INT >= 26) {
            settings.setSafeBrowsingEnabled(true);
        }

        webView.addJavascriptInterface(
                new PlanDataBridge(this),
                "AndroidPlanBridge"
        );

        webView.addJavascriptInterface(
                new PageActions(),
                "AndroidPageActions"
        );

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onConsoleMessage(ConsoleMessage message) {
                Log.e(
                        TAG,
                        "网页控制台：" + message.message()
                                + "，行号：" + message.lineNumber()
                );
                return true;
            }
        });

        webView.setWebViewClient(new WebViewClient() {

            @Override
            public void onPageStarted(
                    WebView view,
                    String url,
                    android.graphics.Bitmap favicon
            ) {
                super.onPageStarted(view, url, favicon);

                if (isAppPage(url)) {
                    errorPageShowing = false;
                }
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);

                Log.d(TAG, "网页加载完成：" + url);

                if (!errorPageShowing && isAppPage(url)) {
                    restoreBackgroundData();
                }
            }

            @Override
            public void onReceivedError(
                    WebView view,
                    WebResourceRequest request,
                    WebResourceError error
            ) {
                super.onReceivedError(view, request, error);

                if (Build.VERSION.SDK_INT >= 23
                        && request.isForMainFrame()) {

                    String failedUrl = request.getUrl().toString();
                    String description =
                            error.getDescription().toString();
                    int errorCode = error.getErrorCode();

                    Log.e(
                            TAG,
                            "主网页加载失败：" + failedUrl
                                    + "，错误：" + description
                                    + "，错误代码：" + errorCode
                    );

                    showLoadError(errorCode, description);
                }
            }

            @Override
            public void onReceivedHttpError(
                    WebView view,
                    WebResourceRequest request,
                    android.webkit.WebResourceResponse response
            ) {
                super.onReceivedHttpError(view, request, response);

                if (Build.VERSION.SDK_INT >= 23
                        && request.isForMainFrame()) {

                    int status = response.getStatusCode();

                    Log.e(TAG, "网页HTTP错误：" + status);

                    showLoadError(
                            status,
                            "服务器返回 HTTP " + status
                    );
                }
            }
        });

        webView.setOverScrollMode(View.OVER_SCROLL_NEVER);

        if (savedInstanceState == null) {
            webView.loadUrl(PAGE_URL);
        } else {
            webView.restoreState(savedInstanceState);

            if (webView.getUrl() == null) {
                webView.loadUrl(PAGE_URL);
            }
        }

        requestNotificationPermission();
    }

    private void showLoadError(int code, String description) {
        if (webView == null || errorPageShowing) {
            return;
        }

        errorPageShowing = true;

        String safeDescription =
                android.text.TextUtils.htmlEncode(description);

        String html =
                "<!DOCTYPE html>" +
                "<html lang='zh-CN'>" +
                "<head>" +
                "<meta charset='UTF-8'>" +
                "<meta name='viewport' content='width=device-width,initial-scale=1'>" +
                "<title>页面加载失败</title>" +
                "<style>" +
                "body{margin:0;background:#0b1020;color:#e8edf8;" +
                "font-family:Arial,sans-serif;padding:28px 20px;}" +
                ".box{max-width:500px;margin:60px auto;background:#172238;" +
                "padding:24px;border-radius:16px;}" +
                "h2{color:#ff7777;margin-top:0;}" +
                "p{line-height:1.8;word-break:break-all;}" +
                "button{width:100%;padding:14px;margin-top:14px;" +
                "border:0;border-radius:10px;font-size:16px;" +
                "background:#2677ed;color:white;}" +
                ".second{background:#34445f;}" +
                "</style>" +
                "</head>" +
                "<body>" +
                "<div class='box'>" +
                "<h2>网页暂时无法加载</h2>" +
                "<p>举世无双计划的数据和记录没有被清除。</p>" +
                "<p>错误代码：" + code + "</p>" +
                "<p>错误原因：" + safeDescription + "</p>" +
                "<button onclick='retryPage()'>重新加载网页</button>" +
                "<button class='second' onclick='openBrowser()'>用手机浏览器打开</button>" +
                "</div>" +
                "<script>" +
                "function retryPage(){" +
                "window.location.href='" + PAGE_URL + "';" +
                "}" +
                "function openBrowser(){" +
                "if(window.AndroidPageActions){" +
                "window.AndroidPageActions.openInBrowser();" +
                "}" +
                "}" +
                "</script>" +
                "</body></html>";

        webView.loadDataWithBaseURL(
                "https://local-error.invalid/",
                html,
                "text/html",
                "UTF-8",
                null
        );
    }

    private class PageActions {

        @JavascriptInterface
        public void openInBrowser() {
            runOnUiThread(() -> {
                try {
                    Intent intent = new Intent(
                            Intent.ACTION_VIEW,
                            Uri.parse(PAGE_URL)
                    );
                    startActivity(intent);
                } catch (Exception e) {
                    Log.e(TAG, "打开手机浏览器失败", e);
                }
            });
        }
    }

    private boolean isAppPage(String url) {
        if (url == null) {
            return false;
        }

        try {
            Uri uri = Uri.parse(url);

            return "https".equals(uri.getScheme())
                    && "linbei666ye-spec.github.io".equals(uri.getHost())
                    && uri.getPath() != null
                    && uri.getPath().startsWith("/jushiwushuang-app");

        } catch (Exception e) {
            return false;
        }
    }

    private void restoreBackgroundData() {
        if (webView == null || restoringBackgroundData) {
            return;
        }

        restoringBackgroundData = true;

        String javascript =
                "(function() {" +
                "try {" +
                "if (!window.AndroidPlanBridge) return 'bridge_missing';" +
                "var raw = window.AndroidPlanBridge.getBackgroundState();" +
                "var state = JSON.parse(raw || '{}');" +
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
                "if (newValue !== null && newValue !== undefined && oldValue !== newValue) {" +
                "localStorage.setItem(key,String(newValue));" +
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

            Log.d(TAG, "后台数据恢复结果：" + value);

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
                    Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED) {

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
            webView.stopLoading();
            webView.destroy();
            webView = null;
        }

        super.onDestroy();
    }
}
