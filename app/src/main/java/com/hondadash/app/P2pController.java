package com.hondadash.app;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.*;
import android.content.pm.PackageManager;
import android.net.*;
import android.net.wifi.WpsInfo;
import android.net.wifi.p2p.*;
import android.os.*;
import java.net.*;
import java.util.*;

/**
 * Wi-Fi Direct（P2P）仪表链路。
 *
 * <p>只负责把手机与仪表组成一个 P2P 局域网并产出统一的 {@link Route}，
 * 之后的本田 PXC 投屏仍然走 10920/10921/10922 与 10930 探测。
 * 当前按上游 CarWithin 的做法：手机作为 P2P Client，仪表作为 Group Owner。
 */
@SuppressLint("MissingPermission")
public final class P2pController {
    public record Peer(String name, String address, int status) {
        public String statusLabel() {
            return switch (status) {
                case WifiP2pDevice.CONNECTED -> "已连接";
                case WifiP2pDevice.INVITED -> "已邀请";
                case WifiP2pDevice.FAILED -> "连接失败";
                case WifiP2pDevice.AVAILABLE -> "可用";
                case WifiP2pDevice.UNAVAILABLE -> "不可用";
                default -> "";
            };
        }
    }

    public interface Listener {
        void log(String message);
        void peers(List<Peer> peers);
        void scanning(boolean active);
        /** route 为 null 表示当前 P2P 链路已断开。 */
        void route(Target target, Route route);
        void connectionStatus(String message, boolean connecting);
    }

    private final Context context;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final WifiP2pManager manager;
    private WifiP2pManager.Channel channel;
    private Target target;
    private Target activeTarget;
    private Route route;
    private int generation, verification;
    private boolean closed, connecting, awaitingGroup;
    private long lastDiscoveryAt;

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            String action = i.getAction();
            if (WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION.equals(action)) {
                boolean enabled = i.getIntExtra(WifiP2pManager.EXTRA_WIFI_STATE, -1)
                        == WifiP2pManager.WIFI_P2P_STATE_ENABLED;
                listener.log(enabled ? "P2P 可用" : "P2P 未启用，请检查 Wi-Fi 和系统定位开关");
                if (!enabled) fail("请开启 Wi-Fi 后重试");
            } else if (WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION.equals(action)) {
                refreshPeers();
            } else if (WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION.equals(action)) {
                NetworkInfo info = i.getParcelableExtra(WifiP2pManager.EXTRA_NETWORK_INFO);
                if (info != null && !info.isConnected()) {
                    if (route != null) fail("P2P 链路已断开");
                } else {
                    verify(generation);
                }
            }
        }
    };

    public P2pController(Context context, Listener listener) {
        this.context = context;
        this.listener = listener;
        manager = (WifiP2pManager) context.getSystemService(Context.WIFI_P2P_SERVICE);
        if (manager != null) {
            channel = manager.initialize(context, Looper.getMainLooper(), () -> {
                channel = null;
                fail("P2P 系统通道已关闭，请重新打开 App");
            });
        }
        IntentFilter filter = new IntentFilter();
        filter.addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION);
        filter.addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION);
        filter.addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION);
        if (Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            context.registerReceiver(receiver, filter);
        }
    }

    private boolean ready() {
        if (closed || manager == null || channel == null) {
            listener.log("此设备的 P2P 服务不可用");
            return false;
        }
        String permission = Build.VERSION.SDK_INT >= 33
                ? Manifest.permission.NEARBY_WIFI_DEVICES
                : Manifest.permission.ACCESS_FINE_LOCATION;
        if (context.checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
            listener.log("请先授予附近 Wi-Fi / 定位权限");
            return false;
        }
        return true;
    }

    public void scan() {
        if (connecting) {
            listener.scanning(false);
            return;
        }
        if (!ready()) {
            listener.scanning(false);
            return;
        }
        listener.scanning(true);
        manager.discoverPeers(channel, new WifiP2pManager.ActionListener() {
            @Override public void onSuccess() {
                refreshPeers();
            }

            @Override public void onFailure(int reason) {
                listener.scanning(false);
                String message = "P2P 扫描失败（" + reason + "），请检查 Wi-Fi 和定位开关";
                listener.log(message);
                if (!connecting && route == null) listener.connectionStatus(message, false);
            }
        });
    }

    private void refreshPeers() {
        if (!ready()) {
            listener.scanning(false);
            return;
        }
        manager.requestPeers(channel, list -> {
            if (closed) {
                listener.scanning(false);
                return;
            }
            List<Peer> result = new ArrayList<>();
            for (WifiP2pDevice device : list.getDeviceList()) {
                result.add(new Peer(
                        device.deviceName == null ? "" : device.deviceName,
                        device.deviceAddress == null ? "" : device.deviceAddress,
                        device.status));
            }
            listener.peers(result);
            listener.scanning(false);
            listener.log("P2P 扫描到 " + result.size() + " 台设备");
        });
    }

    public void connect(Target wanted, boolean automatic) {
        if (!ready()) {
            listener.connectionStatus("P2P 不可用，请检查 Wi-Fi 和附近设备权限", false);
            return;
        }
        if (connecting) return;
        if (route != null && activeTarget != null && activeTarget.equals(wanted)) return;
        int gen = ++generation;
        target = wanted;
        invalidate();
        connecting = true;
        awaitingGroup = false;
        updateStatus(automatic ? "正在尝试重连上次的 P2P 仪表…" : "正在查找所选仪表…");
        manager.requestGroupInfo(channel, group -> {
            if (!current(gen)) return;
            long deadline = SystemClock.elapsedRealtime() + (automatic ? 20000 : 10000);
            if (group == null) {
                findTarget(gen, deadline, true);
            } else if (matchesGroup(group)) {
                awaitingGroup = true;
                verify(gen);
            } else {
                updateStatus(automatic ? "正在清理旧 P2P 连接…" : "正在清理旧组…");
                manager.removeGroup(channel, action("清理旧组",
                        () -> findTarget(gen, deadline, true), gen));
            }
        });
        main.postDelayed(() -> {
            if (!current(gen) || !connecting) return;
            fail("P2P 连接超时，请检查仪表投屏模式后重试");
            if (ready()) manager.cancelConnect(channel, null);
        }, 30000);
    }

    private void findTarget(int gen, long deadline, boolean startDiscovery) {
        if (!current(gen) || target == null) return;
        manager.requestPeers(channel, list -> {
            if (!current(gen) || target == null) return;
            WifiP2pDevice found = null;
            for (WifiP2pDevice peer : list.getDeviceList()) {
                if (target.matches(peer.deviceName, peer.deviceAddress)) {
                    found = peer;
                    break;
                }
            }
            // 部分机型每次 P2P 会话会随机化 MAC 或设备名；自动重连时按名称或 MAC 兜底匹配，
            // 命中后更新 Target，后续连接成功会把新的地址写回。
            if (found == null) {
                for (WifiP2pDevice peer : list.getDeviceList()) {
                    String peerName = peer.deviceName == null ? "" : peer.deviceName.trim();
                    String peerAddress = peer.deviceAddress == null ? "" : peer.deviceAddress.trim();
                    boolean sameName = !peerName.isEmpty() && target.name().equals(peerName);
                    boolean sameMac = !peerAddress.isEmpty() && target.mac().equalsIgnoreCase(peerAddress);
                    if (sameName || sameMac) {
                        found = peer;
                        break;
                    }
                }
            }
            if (found != null && found.deviceAddress != null && !found.deviceAddress.trim().isEmpty()) {
                try {
                    String name = found.deviceName == null || found.deviceName.trim().isEmpty()
                            ? target.name() : found.deviceName.trim();
                    target = new Target(name, found.deviceAddress.trim());
                } catch (IllegalArgumentException ignored) {
                }
                startConnect(gen, found.deviceAddress.trim());
                return;
            }
            long now = SystemClock.elapsedRealtime();
            if (now >= deadline) {
                fail("未找到所选仪表，请开启仪表投屏后重试");
                return;
            }
            if (startDiscovery || now - lastDiscoveryAt >= 4000) {
                lastDiscoveryAt = now;
                manager.discoverPeers(channel, new WifiP2pManager.ActionListener() {
                    @Override public void onSuccess() {
                    }

                    @Override public void onFailure(int reason) {
                        if (current(gen) && reason != WifiP2pManager.BUSY) {
                            listener.log("P2P 扫描请求失败（" + reason + "），继续等待设备");
                        }
                    }
                });
            }
            main.postDelayed(() -> findTarget(gen, deadline, false), 800);
        });
    }

    private void startConnect(int gen, String address) {
        WifiP2pConfig config = new WifiP2pConfig();
        config.deviceAddress = address;
        config.wps.setup = WpsInfo.PBC;
        config.groupOwnerIntent = 0;
        updateStatus("正在连接 " + target.name() + "，请留意系统提示");
        manager.connect(channel, config, action("连接请求", () -> {
            awaitingGroup = true;
            verify(gen);
        }, gen));
    }

    private boolean matchesGroup(WifiP2pGroup group) {
        WifiP2pDevice owner = group.getOwner();
        return !group.isGroupOwner() && owner != null && target != null &&
                target.matchesOwner(owner.deviceName, group.getNetworkName(), owner.deviceAddress);
    }

    private void updateStatus(String message) {
        listener.connectionStatus(message, connecting);
        listener.log(message);
    }

    private void fail(String message) {
        generation++;
        target = null;
        connecting = false;
        awaitingGroup = false;
        invalidate();
        updateStatus(message);
    }

    private boolean current(int gen) {
        return !closed && generation == gen;
    }

    private void verify(int gen) {
        if (!awaitingGroup || target == null || !ready()) return;
        int check = ++verification;
        manager.requestConnectionInfo(channel, info -> {
            if (!current(gen) || verification != check) return;
            if (!info.groupFormed) {
                if (route != null) fail("P2P 链路已断开");
                else retryVerification(gen, check);
                return;
            }
            manager.requestGroupInfo(channel, group -> {
                if (!current(gen) || verification != check) return;
                if (group == null) {
                    retryVerification(gen, check);
                    return;
                }
                if (info.isGroupOwner || !matchesGroup(group)) {
                    fail("P2P 组主身份与所选仪表不符，连接未通过核对");
                    return;
                }
                try {
                    if (!(info.groupOwnerAddress instanceof Inet4Address))
                        throw new IllegalStateException("未获得仪表 IPv4");
                    String iface = group.getInterface();
                    NetworkInterface ni = NetworkInterface.getByName(iface);
                    if (ni == null) throw new IllegalStateException("P2P 接口尚未就绪");
                    Inet4Address local = null;
                    for (InetAddress ip : Collections.list(ni.getInetAddresses())) {
                        if (ip instanceof Inet4Address && !ip.isLoopbackAddress()) local = (Inet4Address) ip;
                    }
                    if (local == null) {
                        retryVerification(gen, check);
                        return;
                    }
                    ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
                    Network network = null;
                    if (cm != null) {
                        for (Network n : cm.getAllNetworks()) {
                            LinkProperties lp = cm.getLinkProperties(n);
                            if (lp != null && iface.equals(lp.getInterfaceName())) network = n;
                        }
                    }
                    Route next = new Route(
                            "P2P · " + target.name(),
                            iface,
                            local,
                            (Inet4Address) info.groupOwnerAddress,
                            network);
                    connecting = false;
                    if (route != null && sameRoute(route, next) && target.equals(activeTarget)) return;
                    route = next;
                    activeTarget = target;
                    listener.log("P2P 身份已核对：" + target.mac() + "，" + iface + " "
                            + local.getHostAddress() + " → " + next.remote().getHostAddress());
                    listener.route(target, next);
                } catch (Exception e) {
                    if (connecting) retryVerification(gen, check);
                    else fail("P2P 路由不可用：" + e.getMessage());
                }
            });
        });
    }

    private static boolean sameRoute(Route a, Route b) {
        return Objects.equals(a.iface(), b.iface())
                && Objects.equals(a.local(), b.local())
                && Objects.equals(a.remote(), b.remote())
                && Objects.equals(a.network(), b.network());
    }

    private void retryVerification(int gen, int check) {
        if (connecting) {
            main.postDelayed(() -> {
                if (current(gen) && verification == check) verify(gen);
            }, 500);
        }
    }

    private WifiP2pManager.ActionListener action(String name, Runnable success, int gen) {
        return new WifiP2pManager.ActionListener() {
            @Override public void onSuccess() {
                if (current(gen)) success.run();
            }

            @Override public void onFailure(int reason) {
                if (current(gen)) fail(name + "失败（" + reason + "），请检查 Wi-Fi 和仪表状态");
            }
        };
    }

    private void invalidate() {
        verification++;
        boolean hadRoute = route != null;
        route = null;
        activeTarget = null;
        if (hadRoute) listener.route(null, null);
    }

    public void disconnect() {
        fail("已断开 P2P");
        if (ready()) {
            manager.cancelConnect(channel, null);
            manager.requestGroupInfo(channel, group -> {
                if (group != null) manager.removeGroup(channel, null);
            });
        }
    }

    public void close() {
        generation++;
        closed = true;
        main.removeCallbacksAndMessages(null);
        invalidate();
        try {
            context.unregisterReceiver(receiver);
        } catch (Exception ignored) {
        }
        if (channel != null) {
            if (Build.VERSION.SDK_INT >= 27) channel.close();
            channel = null;
        }
    }
}
