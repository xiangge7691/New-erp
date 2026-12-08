package com.tonghui.erp.pdashell;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 壳的本地配置（服务器地址、设备号、上次连接的秤）。
 */
public final class AppPrefs {

    private static final String NAME = "pda_shell";

    private final SharedPreferences sp;

    public AppPrefs(Context context) {
        this.sp = context.getApplicationContext().getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    public String getBaseUrl() {
        return sp.getString("base_url", "");
    }

    public void setBaseUrl(String value) {
        sp.edit().putString("base_url", value == null ? "" : value).apply();
    }

    public String getEnvName() {
        return sp.getString("env_name", "");
    }

    public void setEnvName(String value) {
        sp.edit().putString("env_name", value == null ? "" : value).apply();
    }

    public String getDeviceNo() {
        return sp.getString("device_no", "");
    }

    public void setDeviceNo(String value) {
        sp.edit().putString("device_no", value == null ? "" : value).apply();
    }

    public String getLastScale() {
        return sp.getString("last_scale", "");
    }

    public void setLastScale(String value) {
        sp.edit().putString("last_scale", value == null ? "" : value).apply();
    }

    public void clear() {
        sp.edit().clear().apply();
    }
}
