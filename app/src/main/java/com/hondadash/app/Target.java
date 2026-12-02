package com.hondadash.app;

import java.util.Locale;

public record Target(String name, String mac) {
    public Target {
        name = name.trim(); mac = mac.trim().toLowerCase(Locale.ROOT);
        if (name.isEmpty() || !mac.matches("(?:[0-9a-f]{2}:){5}[0-9a-f]{2}"))
            throw new IllegalArgumentException("请输入完整设备名称和 MAC 地址");
    }
    /** 仪表自己当热点时没有 Wi-Fi Direct MAC，用一个不会命中的占位地址。
     *  这种路由只由用户手动"加入仪表 Wi-Fi"后创建，不做设备身份核对。 */
    public static Target unverified(String name) {
        return new Target(name, "00:00:00:00:00:00");
    }
    public boolean unverified() { return mac.equals("00:00:00:00:00:00"); }
    public boolean matches(String deviceName, String address) {
        return name.equals(deviceName) && mac.equalsIgnoreCase(address);
    }
    public boolean matchesOwner(String deviceName, String networkName, String address) {
        return mac.equalsIgnoreCase(address) && (name.equals(deviceName) || name.equals(networkName));
    }
}
