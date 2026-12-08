package com.tonghui.erp.pdashell;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.webkit.JavascriptInterface;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Set;

/**
 * 暴露给网页的原生桥：window.PdaScaleNative
 * <p>
 * 只返回原始帧与状态，协议解析留在网页，保证 PC/秤/壳共用同一套 parser。
 * 安全：仅当页面 host 等于配置的服务器 host 时才允许调用。
 */
public final class ScaleBridge implements SppClient.Listener {

    private static volatile String pageHost = "";

    private final MainActivity activity;
    private final SppClient client;

    private volatile boolean connected;
    private volatile String error = "";
    private volatile String name = "";
    private volatile String address = "";
    private volatile String lastFrame = "";
    private volatile long lastTs;

    public ScaleBridge(MainActivity activity) {
        this.activity = activity;
        this.client = new SppClient(this);
    }

    /** 页面切换时由 Activity 调用，记录当前页面域名。 */
    public static void setPageHost(String host) {
        pageHost = host == null ? "" : host.toLowerCase();
    }

    /** 当前页面域名（供打印桥复用同一套白名单判断）。 */
    public static String currentPageHost() {
        return pageHost;
    }

    public SppClient client() {
        return client;
    }

    // region 安全校验

    private boolean trusted() {
        if (activity.isSelfTest()) {
            return true;
        }
        String allowed = activity.getConfiguredHost();
        if (allowed == null || allowed.isEmpty()) {
            return false;
        }
        return allowed.equalsIgnoreCase(pageHost);
    }

    // endregion

    // region JS 接口

    @JavascriptInterface
    public String getVersion() {
        return "1.0";
    }

    @JavascriptInterface
    public boolean isTrusted() {
        return trusted();
    }

    @JavascriptInterface
    public String listDevices() {
        JSONArray array = new JSONArray();
        if (!trusted()) {
            return array.toString();
        }
        try {
            BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
            if (adapter == null || !adapter.isEnabled()) {
                return array.toString();
            }
            Set<BluetoothDevice> bonded = adapter.getBondedDevices();
            if (bonded == null) {
                return array.toString();
            }
            for (BluetoothDevice device : bonded) {
                JSONObject item = new JSONObject();
                String deviceName = "";
                try {
                    deviceName = device.getName();
                } catch (Exception ignored) {
                    // 权限不足时名称取不到
                }
                item.put("name", deviceName == null ? "" : deviceName);
                item.put("address", device.getAddress());
                array.put(item);
            }
        } catch (Exception ignored) {
            // 蓝牙未授权或无适配器时返回空列表
        }
        return array.toString();
    }

    @JavascriptInterface
    public String connect(String deviceAddress) {
        JSONObject result = new JSONObject();
        try {
            if (!trusted()) {
                result.put("error", "当前页面不在允许的域名内");
                return result.toString();
            }
            BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
            if (adapter == null) {
                result.put("error", "设备不支持蓝牙");
                return result.toString();
            }
            if (!adapter.isEnabled()) {
                result.put("error", "请先在系统设置中打开蓝牙");
                return result.toString();
            }
            String target = deviceAddress == null ? "" : deviceAddress.trim();
            if (target.isEmpty()) {
                target = activity.getLastScale();
            }
            if (target == null || target.isEmpty()) {
                result.put("error", "请先选择电子秤");
                return result.toString();
            }
            BluetoothDevice device = adapter.getRemoteDevice(target);
            activity.setLastScale(target);
            client.connect(device);
            result.put("ok", true);
        } catch (Exception e) {
            try {
                result.put("error", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            } catch (Exception ignored) {
                // 组包失败时返回空对象
            }
        }
        return result.toString();
    }

    @JavascriptInterface
    public void disconnect() {
        try {
            client.disconnect();
        } catch (Exception ignored) {
            // 断开失败忽略
        }
    }

    @JavascriptInterface
    public String sendCommand(String command) {
        JSONObject result = new JSONObject();
        try {
            String cmd = command == null ? "" : command.trim().toUpperCase();
            if (!"R".equals(cmd) && !"T".equals(cmd) && !"Z".equals(cmd)) {
                result.put("ok", false);
                result.put("error", "只允许发送 R/T/Z");
                return result.toString();
            }
            boolean sent = client.send(cmd);
            result.put("ok", sent);
            if (!sent) {
                result.put("error", "串口不可写，请确认秤已连接");
            }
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

    @JavascriptInterface
    public String getState() {
        JSONObject state = new JSONObject();
        try {
            state.put("connected", connected);
            state.put("name", name);
            state.put("address", address);
            state.put("error", error);
            state.put("lastFrame", lastFrame);
            state.put("ts", lastTs);
        } catch (Exception ignored) {
            // 组包失败返回空对象
        }
        return state.toString();
    }

    // endregion

    // region SppClient.Listener

    @Override
    public void onState(boolean isConnected, String deviceName, String deviceAddress, String message) {
        connected = isConnected;
        name = deviceName == null ? "" : deviceName;
        address = deviceAddress == null ? "" : deviceAddress;
        error = message == null ? "" : message;
        activity.pushJs("window.__pdaScaleNativeEmit && window.__pdaScaleNativeEmit('state',"
                + getState() + ")");
    }

    @Override
    public void onFrame(String frame, long timeMillis) {
        lastFrame = frame;
        lastTs = timeMillis;
        JSONObject payload = new JSONObject();
        try {
            payload.put("frame", frame);
            payload.put("ts", timeMillis);
        } catch (Exception ignored) {
            // 忽略
        }
        activity.pushJs("window.__pdaScaleNativeEmit && window.__pdaScaleNativeEmit('frame',"
                + payload.toString() + ")");
    }

    // endregion
}
