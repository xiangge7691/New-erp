package com.tonghui.erp.pdashell;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.util.Log;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.util.UUID;

/**
 * 经典蓝牙 SPP 连接（安衡 ZCS+R 等串口秤）。
 * <p>
 * 只负责把字节流按行切开交给上层，协议解析放在网页里，保证只维护一份实现。
 * 连接按三档降级：标准 SPP → 不安全 SPP → 反射 channel 1。
 */
public final class SppClient {

    private static final String TAG = "SppScale";
    private static final UUID SPP_UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");

    /** 连接状态与数据回调（在后台线程触发，调用方需自行切到主线程）。 */
    public interface Listener {
        void onState(boolean connected, String deviceName, String deviceAddress, String error);

        void onFrame(String frame, long timeMillis);
    }

    private final Listener listener;

    private volatile BluetoothSocket socket;
    private volatile OutputStream output;
    private volatile boolean running;
    private volatile boolean stateNotified;
    private volatile boolean suppressState;
    private Thread worker;

    private String deviceName = "";
    private String deviceAddress = "";

    public SppClient(Listener listener) {
        this.listener = listener;
    }

    // region 连接

    public synchronized void connect(final BluetoothDevice device) {
        shutdown();
        running = true;
        stateNotified = false;
        nameOf(device);
        deviceAddress = device.getAddress();

        worker = new Thread(new Runnable() {
            @Override
            public void run() {
                doConnect(device);
            }
        }, "spp-scale");
        worker.setDaemon(true);
        worker.start();
    }

    private void nameOf(BluetoothDevice device) {
        try {
            String n = device.getName();
            deviceName = n == null ? "" : n;
        } catch (Exception e) {
            deviceName = "";
        }
    }

    private void doConnect(BluetoothDevice device) {
        try {
            BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
            if (adapter != null && adapter.isDiscovering()) {
                adapter.cancelDiscovery();
            }
        } catch (Exception ignored) {
            // 取消发现失败不影响连接
        }

        BluetoothSocket s = null;
        Exception last = null;

        try {
            s = device.createRfcommSocketToServiceRecord(SPP_UUID);
            s.connect();
        } catch (Exception e) {
            last = e;
            closeQuietly(s);
            s = null;
        }

        if (s == null && running) {
            try {
                s = device.createInsecureRfcommSocketToServiceRecord(SPP_UUID);
                s.connect();
            } catch (Exception e) {
                last = e;
                closeQuietly(s);
                s = null;
            }
        }

        if (s == null && running) {
            try {
                Method m = device.getClass().getMethod("createRfcommSocket", int.class);
                Object o = m.invoke(device, Integer.valueOf(1));
                if (o instanceof BluetoothSocket) {
                    s = (BluetoothSocket) o;
                    s.connect();
                }
            } catch (Exception e) {
                last = e;
                closeQuietly(s);
                s = null;
            }
        }

        if (s == null) {
            running = false;
            notifyState(false, "连接失败：" + messageOf(last));
            return;
        }

        socket = s;
        notifyState(true, "");
        readLoop(s);
    }

    // endregion

    // region 读取

    private void readLoop(BluetoothSocket s) {
        StringBuilder line = new StringBuilder();
        try {
            output = s.getOutputStream();
            InputStream in = s.getInputStream();
            byte[] buf = new byte[512];
            while (running) {
                int n;
                try {
                    n = in.read(buf);
                } catch (IOException e) {
                    break;
                }
                if (n < 0) {
                    break;
                }
                for (int i = 0; i < n; i++) {
                    int b = buf[i] & 0xFF;
                    if (b == 0x03 || b == '\n') {
                        flushFrame(line);
                    } else if (b == 0x02) {
                        line.setLength(0);
                    } else if (b != '\r') {
                        if (line.length() < 256) {
                            line.append((char) b);
                        }
                    }
                }
            }
        } catch (IOException e) {
            Log.w(TAG, "read loop end: " + e.getMessage());
        } finally {
            shutdown();
            notifyState(false, "电子秤连接已断开");
        }
    }

    private void flushFrame(StringBuilder line) {
        String text = line.toString().trim();
        line.setLength(0);
        if (text.isEmpty()) {
            return;
        }
        listener.onFrame(text, System.currentTimeMillis());
    }

    // endregion

    // region 发送与状态

    public boolean send(String command) {
        OutputStream out = output;
        if (out == null || command == null || command.isEmpty()) {
            return false;
        }
        try {
            out.write((command + "\r\n").getBytes("US-ASCII"));
            out.flush();
            return true;
        } catch (IOException e) {
            Log.w(TAG, "send failed: " + e.getMessage());
            return false;
        }
    }

    public boolean isConnected() {
        BluetoothSocket s = socket;
        return s != null && s.isConnected();
    }

    public String getDeviceName() {
        return deviceName;
    }

    public String getDeviceAddress() {
        return deviceAddress;
    }

    public synchronized void disconnect() {
        suppressState = true;
        shutdown();
        suppressState = false;
        stateNotified = false;
    }

    private void shutdown() {
        running = false;
        output = null;
        BluetoothSocket s = socket;
        socket = null;
        closeQuietly(s);
    }

    private void notifyState(boolean connected, String error) {
        if (stateNotified || suppressState) {
            return;
        }
        if (!connected) {
            stateNotified = true;
        }
        listener.onState(connected, deviceName, deviceAddress, error);
    }

    private static void closeQuietly(BluetoothSocket s) {
        if (s == null) {
            return;
        }
        try {
            s.close();
        } catch (Exception ignored) {
            // 关闭异常无需处理
        }
    }

    private static String messageOf(Exception e) {
        if (e == null) {
            return "未知错误";
        }
        String m = e.getMessage();
        if (m == null || m.trim().isEmpty()) {
            return e.getClass().getSimpleName();
        }
        return m;
    }

    // endregion
}
