package com.tonghui.erp.pdashell;

import android.content.Context;
import android.print.PrintAttributes;
import android.print.PrintDocumentAdapter;
import android.print.PrintManager;
import android.util.Log;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import org.json.JSONObject;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * 原生打印桥：把网页生成的标签 HTML 交给 Android 打印框架。
 * <p>
 * 背景：Android WebView 不支持 window.print()，window.open 也会返回 null，
 * 页面里那套"弹窗 + printWindow.print()"在壳内必然失败，所以这里接管打印。
 */
public final class PrintBridge {

    private static final String TAG = "PdaPrint";
    /** 打印视图保留时长：系统打印是异步的，过早销毁会导致白页。 */
    private static final long KEEP_ALIVE_MS = 10 * 60 * 1000L;

    private final MainActivity activity;
    private FrameLayout host;
    private WebView printView;

    public PrintBridge(MainActivity activity) {
        this.activity = activity;
    }

    // region JS 接口

    /** 打印一段完整 HTML（标签页）。 */
    @JavascriptInterface
    public String printHtml(String html, String jobName) {
        JSONObject result = new JSONObject();
        try {
            if (!activity.isTrustedPage()) {
                result.put("ok", false);
                result.put("error", "当前页面不允许调用打印");
                return result.toString();
            }
            if (html == null || html.trim().isEmpty()) {
                result.put("ok", false);
                result.put("error", "没有可打印内容");
                return result.toString();
            }
            final String content = html;
            final String name = (jobName == null || jobName.trim().isEmpty()) ? "标签打印" : jobName.trim();
            activity.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    startHtmlPrint(content, name);
                }
            });
            result.put("ok", true);
        } catch (Exception e) {
            try {
                result.put("ok", false);
                result.put("error", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            } catch (Exception ignored) {
                // 组包失败
            }
        }
        return result.toString();
    }

    /** 打印当前页面（依赖页面自身的 @media print 样式）。 */
    @JavascriptInterface
    public String printPage() {
        JSONObject result = new JSONObject();
        try {
            if (!activity.isTrustedPage()) {
                result.put("ok", false);
                result.put("error", "当前页面不允许调用打印");
                return result.toString();
            }
            final WebView page = activity.getWebView();
            if (page == null) {
                result.put("ok", false);
                result.put("error", "页面未就绪");
                return result.toString();
            }
            activity.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    submitJob(page, "当前页面");
                }
            });
            result.put("ok", true);
        } catch (Exception e) {
            try {
                result.put("ok", false);
                result.put("error", String.valueOf(e.getMessage()));
            } catch (Exception ignored) {
                // 忽略
            }
        }
        return result.toString();
    }

    /** 打印框架是否可用（有无打印服务由系统决定，这里只判断 API 是否可用）。 */
    @JavascriptInterface
    public boolean isAvailable() {
        return activity.getSystemService(Context.PRINT_SERVICE) != null;
    }

    // endregion

    // region 打印实现

    private void startHtmlPrint(String html, String jobName) {
        cleanup();

        host = new FrameLayout(activity);
        int width = activity.dp(1200);
        int height = activity.dp(900);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(width, height);
        params.leftMargin = -width - 200;
        params.topMargin = -height - 200;
        activity.addContentView(host, params);

        printView = new WebView(activity);
        printView.getSettings().setJavaScriptEnabled(false);
        printView.setBackgroundColor(0xFFFFFFFF);
        printView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(final WebView view, String url) {
                // 等图片（二维码 data URL）解码完成，否则可能打出空白标签
                view.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        submitJob(view, jobName);
                    }
                }, 600);
            }
        });
        host.addView(printView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        printView.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null);

        host.postDelayed(new Runnable() {
            @Override
            public void run() {
                cleanup();
            }
        }, KEEP_ALIVE_MS);
    }

    private void submitJob(WebView view, String jobName) {
        try {
            PrintManager manager = (PrintManager) activity.getSystemService(Context.PRINT_SERVICE);
            if (manager == null) {
                Log.w(TAG, "PrintManager unavailable");
                return;
            }
            PrintDocumentAdapter adapter = view.createPrintDocumentAdapter(jobName);
            manager.print(jobName, adapter, buildAttributes());
        } catch (Exception e) {
            Log.w(TAG, "submit print job failed: " + e.getMessage());
        }
    }

    /**
     * 构造打印属性：A4 横向、无页边距、彩色。
     * <p>
     * 注意：编译用的 API 37 里 {@code PrintAttributes} 已没有 orientation 相关 API，
     * 而目标机（Android 12）有，所以这里用反射设置，保证两边都能编译运行。
     */
    private PrintAttributes buildAttributes() {
        PrintAttributes.Builder builder = new PrintAttributes.Builder();
        builder.setMediaSize(PrintAttributes.MediaSize.ISO_A4);
        builder.setColorMode(PrintAttributes.COLOR_MODE_COLOR);
        builder.setMinMargins(PrintAttributes.Margins.NO_MARGINS);

        boolean landscape = false;
        try {
            Method setOrientation = builder.getClass().getMethod("setOrientation", int.class);
            Field constant = PrintAttributes.class.getField("ORIENTATION_LANDSCAPE");
            setOrientation.invoke(builder, constant.getInt(null));
            landscape = true;
        } catch (Exception e) {
            Log.w(TAG, "setOrientation not available: " + e.getMessage());
        }
        if (!landscape) {
            // 高版本 SDK 没有 orientation API 时，用横向尺寸的自定义纸张兜底
            builder.setMediaSize(new PrintAttributes.MediaSize(
                    "a4_landscape", "A4 横向", 11693, 8268));
        }
        return builder.build();
    }

    /** 释放离屏打印视图。 */
    public void cleanup() {
        final FrameLayout container = host;
        final WebView view = printView;
        host = null;
        printView = null;
        if (container == null) {
            return;
        }
        activity.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    if (view != null) {
                        container.removeView(view);
                        view.destroy();
                    }
                    ViewGroup parent = (ViewGroup) container.getParent();
                    if (parent != null) {
                        parent.removeView(container);
                    }
                } catch (Exception e) {
                    Log.w(TAG, "cleanup print view failed: " + e.getMessage());
                }
            }
        });
    }

    // endregion
}
