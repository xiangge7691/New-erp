package com.tonghui.erp.pdashell;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;

/**
 * ERP PDA 壳：WebView 容器 + 可配置访问地址 + 蓝牙秤桥。
 * <p>
 * 页面仍然部署在服务器，壳只负责提供原生能力；换地址不用重新发版。
 */
public class MainActivity extends Activity {

    private static final String TAG = "MainActivity";
    private static final int REQ_BT = 1001;
    private static final String SHIM_ASSET = "shim.js";

    private AppPrefs prefs;
    private WebView webView;
    private ScaleBridge bridge;
    private PrintBridge printBridge;
    private String configuredHost = "";
    private boolean selfTest;
    private long lastBackAt;

    // region 生命周期

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = new AppPrefs(this);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        requestBluetoothPermission();

        String url = prefs.getBaseUrl();
        if (url == null || url.trim().isEmpty()) {
            showConfig();
        } else {
            openPage(url.trim());
        }
    }

    @Override
    protected void onDestroy() {
        try {
            if (bridge != null) {
                bridge.client().disconnect();
            }
            if (printBridge != null) {
                printBridge.cleanup();
            }
            if (webView != null) {
                webView.removeJavascriptInterface("PdaScaleNative");
                webView.removeJavascriptInterface("PdaPrintNative");
                webView.destroy();
                webView = null;
            }
        } catch (Exception ignored) {
            // 退出时忽略清理异常
        }
        super.onDestroy();
    }

    // endregion

    // region 配置页

    private void showConfig() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.rgb(245, 246, 248));

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(24), dp(24), dp(24), dp(24));
        scroll.addView(box, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView title = new TextView(this);
        title.setText("ERP PDA");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        title.setTextColor(Color.rgb(15, 23, 42));
        box.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("填写现场服务器地址，支持 http / https");
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        subtitle.setTextColor(Color.rgb(100, 116, 139));
        subtitle.setPadding(0, dp(6), 0, dp(18));
        box.addView(subtitle);

        final EditText urlInput = new EditText(this);
        urlInput.setHint("http://192.168.5.100:8080/pda/");
        urlInput.setText(prefs.getBaseUrl());
        urlInput.setSingleLine(true);
        urlInput.setInputType(InputType.TYPE_TEXT_VARIATION_URI);
        box.addView(label("服务器地址"), fullWidth());
        box.addView(urlInput, fullWidth());

        final EditText envInput = new EditText(this);
        envInput.setHint("环境名称（可选），如：生产 / 测试");
        envInput.setText(prefs.getEnvName());
        envInput.setSingleLine(true);
        box.addView(label("环境名称"), fullWidth());
        box.addView(envInput, fullWidth());

        final EditText deviceInput = new EditText(this);
        deviceInput.setHint("设备编号（可选），如：PDA-A03");
        deviceInput.setText(prefs.getDeviceNo());
        deviceInput.setSingleLine(true);
        box.addView(label("设备编号"), fullWidth());
        box.addView(deviceInput, fullWidth());

        Button save = new Button(this);
        save.setText("保存并打开");
        save.setAllCaps(false);
        LinearLayout.LayoutParams saveParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        saveParams.topMargin = dp(18);
        save.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String normalized = normalizeUrl(urlInput.getText().toString());
                if (normalized == null) {
                    Toast.makeText(MainActivity.this,
                            "地址格式不正确，需以 http:// 或 https:// 开头", Toast.LENGTH_LONG).show();
                    return;
                }
                prefs.setBaseUrl(normalized);
                prefs.setEnvName(envInput.getText().toString().trim());
                prefs.setDeviceNo(deviceInput.getText().toString().trim());
                openPage(normalized);
            }
        });
        box.addView(save, saveParams);

        Button clear = new Button(this);
        clear.setText("清除配置");
        clear.setAllCaps(false);
        clear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                prefs.clear();
                Toast.makeText(MainActivity.this, "配置已清除", Toast.LENGTH_SHORT).show();
            }
        });
        LinearLayout.LayoutParams clearParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        clearParams.topMargin = dp(8);
        box.addView(clear, clearParams);

        Button selfTestButton = new Button(this);
        selfTestButton.setText("本机称重测试（不进入系统）");
        selfTestButton.setAllCaps(false);
        selfTestButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openSelfTest();
            }
        });
        LinearLayout.LayoutParams selfTestParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        selfTestParams.topMargin = dp(8);
        box.addView(selfTestButton, selfTestParams);

        TextView tip = new TextView(this);
        tip.setText("提示：\n"
                + "1. 电子秤需先在系统设置里完成蓝牙配对；\n"
                + "2. 一台秤同一时间只能连一台主机；\n"
                + "3. 进入页面后，右下角齿轮可重新修改地址。");
        tip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tip.setTextColor(Color.rgb(100, 116, 139));
        tip.setPadding(0, dp(20), 0, 0);
        tip.setLineSpacing(dp(3), 1f);
        box.addView(tip);

        setContentView(scroll);
        destroyWebView();
    }

    // endregion

    // region 页面容器

    private void openPage(String url) {
        destroyWebView();
        selfTest = false;
        configuredHost = hostOf(url);

        FrameLayout root = new FrameLayout(this);
        webView = new WebView(this);
        configureWebView();
        root.addView(webView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        addSettingsButton(root);
        setContentView(root);
        webView.loadUrl(url);
    }

    /** 内置自检页：不依赖 ERP 页面，直接验证蓝牙秤能否读数。 */
    private void openSelfTest() {
        destroyWebView();
        selfTest = true;
        configuredHost = "selftest.local";

        FrameLayout root = new FrameLayout(this);
        webView = new WebView(this);
        configureWebView();
        root.addView(webView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        addSettingsButton(root);
        setContentView(root);

        try {
            String html = readAsset("selftest.html");
            webView.loadDataWithBaseURL("http://selftest.local/", html, "text/html", "UTF-8", null);
        } catch (Exception e) {
            Log.w(TAG, "load selftest failed: " + e.getMessage());
            Toast.makeText(this, "自检页加载失败", Toast.LENGTH_SHORT).show();
        }
    }

    public boolean isSelfTest() {
        return selfTest;
    }

    private String readAsset(String name) throws Exception {
        InputStream in = getAssets().open(name);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) {
            bos.write(buf, 0, n);
        }
        in.close();
        return bos.toString("UTF-8");
    }

    @SuppressWarnings("SetJavaScriptEnabled")
    private void configureWebView() {
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        settings.setUserAgentString(settings.getUserAgentString() + " ErpPdaShell/1.0");

        webView.setBackgroundColor(Color.WHITE);
        webView.setWebChromeClient(new WebChromeClient());
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                ScaleBridge.setPageHost(hostOf(url));
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                injectShim();
            }
        });

        bridge = new ScaleBridge(this);
        webView.addJavascriptInterface(bridge, "PdaScaleNative");
        printBridge = new PrintBridge(this);
        webView.addJavascriptInterface(printBridge, "PdaPrintNative");
    }

    private void addSettingsButton(FrameLayout parent) {
        TextView gear = new TextView(this);
        gear.setText("⚙");
        gear.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        gear.setGravity(Gravity.CENTER);
        gear.setTextColor(Color.rgb(51, 65, 85));
        gear.setAlpha(0.35f);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                dp(34), dp(34), Gravity.END | Gravity.BOTTOM);
        params.setMargins(0, 0, dp(4), dp(4));
        gear.setLayoutParams(params);
        gear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showConfig();
            }
        });
        parent.addView(gear);
    }

    private void destroyWebView() {
        if (printBridge != null) {
            printBridge.cleanup();
        }
        if (webView == null) {
            return;
        }
        try {
            webView.loadUrl("about:blank");
            webView.removeJavascriptInterface("PdaScaleNative");
            webView.removeJavascriptInterface("PdaPrintNative");
            webView.destroy();
        } catch (Exception ignored) {
            // 忽略
        }
        webView = null;
    }

    private void injectShim() {
        final WebView view = webView;
        if (view == null) {
            return;
        }
        try {
            InputStream in = getAssets().open(SHIM_ASSET);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
            }
            in.close();
            final String js = bos.toString("UTF-8");
            view.post(new Runnable() {
                @Override
                public void run() {
                    try {
                        view.evaluateJavascript(js, null);
                    } catch (Exception e) {
                        Log.w(TAG, "inject shim failed: " + e.getMessage());
                    }
                }
            });
        } catch (Exception e) {
            Log.w(TAG, "read shim failed: " + e.getMessage());
        }
    }

    // endregion

    // region 对外方法（供桥使用）

    public String getConfiguredHost() {
        return configuredHost;
    }

    /** 当前页面是否允许调用原生能力（自检页或与配置同域）。 */
    public boolean isTrustedPage() {
        if (selfTest) {
            return true;
        }
        if (configuredHost == null || configuredHost.isEmpty()) {
            return false;
        }
        String page = ScaleBridge.currentPageHost();
        return configuredHost.equalsIgnoreCase(page);
    }

    public WebView getWebView() {
        return webView;
    }

    public String getLastScale() {
        return prefs.getLastScale();
    }

    public void setLastScale(String address) {
        prefs.setLastScale(address);
    }

    public void pushJs(final String js) {
        final WebView view = webView;
        if (view == null) {
            return;
        }
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    view.evaluateJavascript(js, null);
                } catch (Exception ignored) {
                    // 页面可能已销毁
                }
            }
        });
    }

    // endregion

    // region 权限与返回键

    private void requestBluetoothPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, REQ_BT);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_BT) {
            boolean granted = grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            if (!granted) {
                Toast.makeText(this, "未授予蓝牙权限，将无法读取电子秤", Toast.LENGTH_LONG).show();
            }
        }
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastBackAt < 2000L) {
            super.onBackPressed();
        } else {
            lastBackAt = now;
            Toast.makeText(this, "再按一次退出", Toast.LENGTH_SHORT).show();
        }
    }

    // endregion

    // region 工具方法

    private TextView label(String text) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        view.setTextColor(Color.rgb(71, 85, 105));
        view.setPadding(0, dp(12), 0, dp(2));
        return view;
    }

    private LinearLayout.LayoutParams fullWidth() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    static String hostOf(String url) {
        try {
            Uri uri = Uri.parse(url);
            String host = uri.getHost();
            return host == null ? "" : host.toLowerCase();
        } catch (Exception e) {
            return "";
        }
    }

    private static String normalizeUrl(String raw) {
        String text = raw == null ? "" : raw.trim();
        if (text.isEmpty()) {
            return null;
        }
        if (!text.startsWith("http://") && !text.startsWith("https://")) {
            return null;
        }
        Uri uri = Uri.parse(text);
        String host = uri.getHost();
        if (host == null || host.isEmpty()) {
            return null;
        }
        if (!text.endsWith("/") && uri.getQuery() == null && uri.getFragment() == null) {
            text = text + "/";
        }
        return text;
    }

    // endregion
}
