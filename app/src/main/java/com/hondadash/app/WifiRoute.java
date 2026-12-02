package com.hondadash.app;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.RouteInfo;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;

/**
 * 仪表自己当热点时的路由。
 *
 * <p>五羊本田 / 新大洲本田等 PXC 仪表是「仪表开热点、手机加入」，不能用 Wi-Fi Direct 扫描，
 * 所以这里直接从当前 Wi-Fi 的 {@link LinkProperties} 取本机 IPv4 与网关（仪表固定是 .1），
 * 组装成和 P2P 完全一样的 {@link P2pController.Route}，下游代码无需区分。
 *
 * <p>这是 iOS 端 CarWithin-wuyang 的做法（PxcConnection.gateway(for:)），Android 侧同源移植。
 */
public final class WifiRoute {
    private WifiRoute() {}

    public static P2pController.Route current(Context context) throws Exception {
        ConnectivityManager manager = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (manager == null) throw new IllegalStateException("系统没有 ConnectivityManager");

        List<Network> candidates = new ArrayList<>();
        Network active = manager.getActiveNetwork();
        if (active != null) candidates.add(active);
        for (Network network : manager.getAllNetworks()) {
            if (!candidates.contains(network)) candidates.add(network);
        }
        for (Network network : candidates) {
            LinkProperties properties = manager.getLinkProperties(network);
            if (properties == null) continue;
            String iface = properties.getInterfaceName();
            if (iface == null || !wireless(iface)) continue;
            Inet4Address local = null;
            for (LinkAddress address : properties.getLinkAddresses()) {
                InetAddress ip = address.getAddress();
                if (ip instanceof Inet4Address && !ip.isLoopbackAddress()) {
                    local = (Inet4Address) ip;
                    break;
                }
            }
            if (local == null) continue;
            Inet4Address gateway = null;
            for (RouteInfo route : properties.getRoutes()) {
                InetAddress next = route.getGateway();
                if (next instanceof Inet4Address && !next.isAnyLocalAddress()) {
                    gateway = (Inet4Address) next;
                    break;
                }
            }
            // 仪表热点固定把自己放在网关（.1）；拿不到路由时按 iOS 的规则推一个。
            if (gateway == null) gateway = octet(local, 1);
            Target target = Target.unverified("本田仪表 · " + local.getHostAddress());
            return new P2pController.Route(target, iface, local, gateway, network);
        }
        throw new IllegalStateException("没有可用的 Wi-Fi：请先在系统设置里加入仪表热点再回到本应用");
    }

    private static boolean wireless(String iface) {
        return iface.startsWith("wlan") || iface.startsWith("ap") || iface.startsWith("swlan") || iface.startsWith("wifi");
    }

    private static Inet4Address octet(Inet4Address address, int last) throws Exception {
        byte[] raw = address.getAddress();
        raw[3] = (byte) last;
        return (Inet4Address) InetAddress.getByAddress(raw);
    }
}
