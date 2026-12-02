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
 * 组装成统一的 {@link Route}，下游代码无需关心仪表是怎么连上来的。
 *
 * <p>这是 iOS 端 CarWithin-wuyang 的做法（PxcConnection.gateway(for:)），Android 侧同源移植。
 */
public final class WifiRoute {
    private WifiRoute() {}

    public static Route current(Context context) throws Exception {
        ConnectivityManager manager = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (manager == null) throw new IllegalStateException("系统没有 ConnectivityManager");

        List<Network> candidates = new ArrayList<>();
        Network active = manager.getActiveNetwork();
        if (active != null) candidates.add(active);
        for (Network network : manager.getAllNetworks()) {
            if (!candidates.contains(network)) candidates.add(network);
        }
        for (Network network : candidates) {
            Route route = routeOf(manager, network, "本田仪表 · ");
            if (route != null) return route;
        }
        throw new IllegalStateException("没有可用的 Wi-Fi：请先在系统设置里加入仪表热点再回到本应用");
    }

    /**
     * 扫码连上指定热点后，用它的 {@link Network} 构造路由。
     *
     * <p>和 {@link #current(Context)} 的区别：不看「当前默认网络」，只看刚连上的那个网络，
     * 所以不会被家庭 Wi-Fi / 移动数据抢占。
     */
    public static Route from(Context context, Network network) throws Exception {
        ConnectivityManager manager = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (manager == null) throw new IllegalStateException("系统没有 ConnectivityManager");
        Route route = routeOf(manager, network, "仪表热点 · ");
        if (route == null) throw new IllegalStateException("刚连上的 Wi-Fi 没有 IPv4 地址（可能还在获取 IP）");
        return route;
    }

    /** 从 LinkProperties 里取本机 IPv4 与网关；不是无线网卡或没有 IPv4 时返回 null。 */
    private static Route routeOf(ConnectivityManager manager, Network network, String prefix) {
        LinkProperties properties = manager.getLinkProperties(network);
        if (properties == null) return null;
        String iface = properties.getInterfaceName();
        if (iface == null || !wireless(iface)) return null;
        Inet4Address local = null;
        for (LinkAddress address : properties.getLinkAddresses()) {
            InetAddress ip = address.getAddress();
            if (ip instanceof Inet4Address && !ip.isLoopbackAddress()) {
                local = (Inet4Address) ip;
                break;
            }
        }
        if (local == null) return null;
        Inet4Address gateway = null;
        for (RouteInfo route : properties.getRoutes()) {
            InetAddress next = route.getGateway();
            if (next instanceof Inet4Address && !next.isAnyLocalAddress()) {
                gateway = (Inet4Address) next;
                break;
            }
        }
        // 仪表热点固定把自己放在网关（.1）；拿不到路由时按 iOS 的规则推一个。
        if (gateway == null) {
            try {
                gateway = octet(local, 1);
            } catch (Exception ignored) {
                return null;
            }
        }
        return new Route(prefix + local.getHostAddress(), iface, local, gateway, network);
    }

    /** 当前默认网络的描述，仅用于日志排查（VPN、移动数据抢占默认路由时看得出来）。 */
    public static String describe(Context context) {
        ConnectivityManager manager = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (manager == null) return "无 ConnectivityManager";
        Network active = manager.getActiveNetwork();
        if (active == null) return "默认网络：无";
        android.net.NetworkCapabilities capabilities = manager.getNetworkCapabilities(active);
        StringBuilder text = new StringBuilder("默认网络：").append(active);
        if (capabilities != null) {
            text.append(" [");
            if (capabilities.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)) text.append("Wi-Fi ");
            if (capabilities.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR)) text.append("移动数据 ");
            if (capabilities.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN)) text.append("VPN ");
            text.append(capabilities.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED) ? "已验证]" : "未验证]");
        }
        return text.toString();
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
