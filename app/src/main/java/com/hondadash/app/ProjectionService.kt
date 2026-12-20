package com.hondadash.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.view.Surface
import com.hondadash.app.carlife.AvcStream
import com.hondadash.app.carlife.CarlifeChannel
import com.hondadash.app.carlife.CarlifeFrame
import com.hondadash.app.carlife.CarlifePlusLink
import com.hondadash.app.carlife.CarlifeTouch
import com.hondadash.app.vendor.carlife.CarLifeLink
import com.hondadash.app.vendor.media.H264Decoder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.Executors

internal enum class CarLifeResolutionMode(val title: String, val note: String) {
    INSTRUMENT_PROPORTIONAL("车机等比高清", "默认·按当前仪表比例放大"),
    INSTRUMENT_SMOOTH("车机等比流畅", "低延迟，适合性能吃紧的手机"),
    PHONE_PROPORTIONAL("手机等比横屏", "按手机屏幕比例自动适配"),
    HD_1080("1920×1080", "16:9 1080p"),
    HD_900("1600×900", "16:9 超清"),
    HD_720("1280×720", "16:9 偏大字"),
    SD_480("848×480", "小屏大字"),
}

private val DEFAULT_CARLIFE_RESOLUTION_MODE = CarLifeResolutionMode.INSTRUMENT_PROPORTIONAL

internal fun proportionalCanvasSize(
    sourceWidth: Int,
    sourceHeight: Int,
    forceLandscape: Boolean,
    maxLong: Int = 1920,
    maxShort: Int = 1080,
): Pair<Int, Int> {
    val rawW = sourceWidth.coerceAtLeast(1)
    val rawH = sourceHeight.coerceAtLeast(1)
    val (w, h) = if (forceLandscape && rawH > rawW) rawH to rawW else rawW to rawH
    val landscape = w >= h
    val limitW = if (landscape) maxLong else maxShort
    val limitH = if (landscape) maxShort else maxLong
    val scale = minOf(limitW.toDouble() / w, limitH.toDouble() / h)
    fun align8(value: Double, limit: Int): Int {
        val rounded = ((value / 8.0) + 0.5).toInt() * 8
        return rounded.coerceIn(320, limit and -8)
    }
    return align8(w * scale, limitW) to align8(h * scale, limitH)
}

internal fun resolveCarLifeCanvas(
    mode: CarLifeResolutionMode,
    dashWidth: Int,
    dashHeight: Int,
    phoneWidth: Int,
    phoneHeight: Int,
): Pair<Int, Int> = when (mode) {
    CarLifeResolutionMode.PHONE_PROPORTIONAL ->
        proportionalCanvasSize(phoneWidth, phoneHeight, forceLandscape = true)
    CarLifeResolutionMode.INSTRUMENT_SMOOTH -> {
        val maxLong = maxOf(1104, maxOf(dashWidth, dashHeight)).coerceAtMost(1920)
        val maxShort = maxOf(720, minOf(dashWidth, dashHeight)).coerceAtMost(1080)
        proportionalCanvasSize(dashWidth, dashHeight, forceLandscape = false, maxLong = maxLong, maxShort = maxShort)
    }
    CarLifeResolutionMode.INSTRUMENT_PROPORTIONAL ->
        proportionalCanvasSize(dashWidth, dashHeight, forceLandscape = false)
    CarLifeResolutionMode.HD_1080 -> 1920 to 1080
    CarLifeResolutionMode.HD_900 -> 1600 to 900
    CarLifeResolutionMode.HD_720 -> 1280 to 720
    CarLifeResolutionMode.SD_480 -> 848 to 480
}

internal enum class RouteMode { NONE, HOTSPOT, P2P }

internal data class ProjectionState(
    val source: String = "CarLife 未连接",
    val connection: String = "仪表未连接",
    val output: String = "投屏未开始",
    val wifiReady: Boolean = false,
    /** 当前仪表链路类型：尚未连接 / 仪表热点 / Wi-Fi Direct P2P。 */
    val routeMode: RouteMode = RouteMode.NONE,
    /** 当前/上次 P2P 仪表名称，用于界面显示。 */
    val p2pTargetName: String = "",
    /** P2P 扫描到的设备列表。 */
    val p2pPeers: List<P2pController.Peer> = emptyList(),
    val p2pScanning: Boolean = false,
    /** 当前 Wi-Fi 名称（SSID），读不到时为空。 */
    val wifiName: String = "",
    /** 当前 Wi-Fi 的仪表 10930 端口是否可达（绿点依据）。 */
    val dashboardReachable: Boolean = false,
    val instrumentReady: Boolean = false,
    val sessionId: Long = 0,
    val sourceLinked: Boolean = false,
    val connecting: Boolean = false,
    val carLifeRunning: Boolean = false,
    /** 开启高德完整地图时，首帧后需要把手机版高德切到车机虚拟显示屏。 */
    val fullAmapPending: Boolean = false,
    /** 是否已经收到第一帧（用于「启动后一直没画面」时显示重连/提示）。 */
    val carLifeFirstFrame: Boolean = false,
    /** CarLife 画面（协商结果）。初始按 CarLife 默认 768×432，避免首页预览先大后小。 */
    val width: Int = 768,
    val height: Int = 432,
    /** 仪表画布（回包尺寸）。未学习前用 CarLife 默认 768×432 占位，出画后换成仪表真实尺寸。 */
    val dashWidth: Int = 768,
    val dashHeight: Int = 432,
    val outputRunning: Boolean = false,
    val fps: Int = 20,
    val learned: String = "",
    val scale: StreamProfile.Scale = StreamProfile.Scale.FIT,
    /** 仪表 IP：空 = 自动（当前 Wi-Fi 网关）。 */
    val dashIp: String = "",
    /** 最近一次「探测车机尺寸」的结果，例如 480×638。 */
    val dashProbeResult: String = "",
    /** 仪表显示区域四边留白（像素）。 */
    val outputArea: OutputDisplayArea = OutputDisplayArea(),
    /** CarLife 引擎：legacy = 现有 CarLifeLink；carone = 实验性 CarOne 七通道实现。 */
    val carLifeEngine: String = "legacy",
    /** 开启高德完整地图时请求的画布分辨率档位。 */
    val resolutionMode: CarLifeResolutionMode = DEFAULT_CARLIFE_RESOLUTION_MODE,

    val logs: List<String> = emptyList(),
)

/**
 * 前台服务：持有本机 CarLife 会话、仪表路由与投屏会话。
 *
 * <p>只有一条投屏路径——本田 PXC：仪表开热点、手机加入，会话自己监听 10920/10921/10922。
 */
class ProjectionService : Service() {
    internal inner class LocalBinder : Binder() {
        val service get() = this@ProjectionService
    }

    private val main = Handler(Looper.getMainLooper())
    private val receiver = Executors.newSingleThreadExecutor()
    private val sender = Executors.newSingleThreadExecutor()
    private val mutableState = MutableStateFlow(ProjectionState())
    internal val state = mutableState.asStateFlow()
    private val preview = VideoPreview()
    private var previewSurface: Surface? = null
    private var route: Route? = null
    private var routeMode = RouteMode.NONE
    private lateinit var p2p: P2pController
    private var p2pActive = false
    @Volatile private var source: CarLifeEngine? = null
    @Volatile private var output: InstrumentOutput? = null
    private var foreground = false
    private var wifiLock: android.net.wifi.WifiManager.WifiLock? = null
    private var wakeLock: android.os.PowerManager.WakeLock? = null
    private var autoOutput = false
    @Volatile private var probingDashboard = false
    private var reconnectAttempts = 0
    private var reconnectTask: Runnable? = null
    private var wifiGeneration = 0L
    private val networkMonitor = object : android.net.ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: android.net.Network) {
            main.post { refreshDashboardReachability() }
        }

        override fun onLost(network: android.net.Network) {
            if (route?.network() == network) loseRoute()
        }

        override fun onLinkPropertiesChanged(network: android.net.Network, properties: android.net.LinkProperties) {
            val active = route ?: return
            if (active.network() == network && properties.linkAddresses.none { it.address == active.local() }) loseRoute()
        }
    }
    private val networks by lazy { getSystemService(android.net.ConnectivityManager::class.java) }
    private var monitoring = false
    private val settings by lazy { getSharedPreferences("projection", MODE_PRIVATE) }

    override fun onCreate() {
        super.onCreate()
        monitoring = runCatching {
            requireNotNull(networks).registerNetworkCallback(android.net.NetworkRequest.Builder()
                .removeCapability(android.net.NetworkCapabilities.NET_CAPABILITY_TRUSTED)
                .removeCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED)
                .removeCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                .addTransportType(android.net.NetworkCapabilities.TRANSPORT_WIFI).build(), networkMonitor, main)
        }.isSuccess
        p2p = P2pController(this, object : P2pController.Listener {
            override fun log(message: String) = record(message)
            override fun peers(peers: List<P2pController.Peer>) {
                mutableState.update { it.copy(p2pPeers = peers) }
            }
            override fun scanning(active: Boolean) {
                mutableState.update { it.copy(p2pScanning = active) }
            }
            override fun route(target: Target?, next: Route?) = onP2pRoute(target, next)
            override fun connectionStatus(message: String, connecting: Boolean) {
                if (routeMode == RouteMode.HOTSPOT && route != null) return
                p2pActive = connecting
                mutableState.update { current ->
                    current.copy(
                        connection = message,
                        connecting = connecting,
                        output = if (!connecting && current.output == "正在连接 P2P 仪表") message else current.output,
                    )
                }
            }
        })
        val remembered = LearnedSizes.lookup(this)
        mutableState.update {
            it.copy(
                // 源帧率跟随仪表协商值（默认 30）；旧安装里遗留的 20/25 不再沿用，否则帧率被卡在 20。
                fps = 30,
                // 预览框按 CarLife 默认 16:9；仪表画布优先用上次学到的真实尺寸
                width = CARLIFE_DEFAULT_WIDTH,
                height = CARLIFE_DEFAULT_HEIGHT,
                dashWidth = remembered?.width ?: HondaProfile.profile.width(),
                dashHeight = remembered?.height ?: HondaProfile.profile.height(),
                learned = learnedLabel(),
                dashIp = settings.getString("dash_ip", "") ?: "",
                outputArea = OutputDisplayArea.decode(settings.getString("output_area", null)),
                carLifeEngine = settings.getString("carlife_engine", "legacy") ?: "legacy",
                resolutionMode = CarLifeResolutionMode.entries.find {
                    it.name == settings.getString("carlife_resolution_mode", null)
                } ?: DEFAULT_CARLIFE_RESOLUTION_MODE,
                scale = when (settings.getString("scale", StreamProfile.Scale.FIT.name)) {
                    StreamProfile.Scale.CROP.name -> StreamProfile.Scale.CROP
                    StreamProfile.Scale.CROP_LEFT.name -> StreamProfile.Scale.CROP_LEFT
                    StreamProfile.Scale.CROP_RIGHT.name -> StreamProfile.Scale.CROP_RIGHT
                    else -> StreamProfile.Scale.FIT
                },
            )
        }
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "投屏会话", NotificationManager.IMPORTANCE_LOW))
        main.post {
            if (route == null && !state.value.connecting && rememberedP2pTarget() != null) {
                record("P2P 自动重连 · 检查上次仪表")
                reconnectRememberedP2p()
            }
        }
    }

    override fun onBind(intent: Intent): IBinder = LocalBinder()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            stopOutput()
            stopCarLife()
        }
        return START_NOT_STICKY
    }

    // ------------------------------------------------------------ 仪表路由

    /**
     * 本田仪表自己开热点、手机加入，所以不需要扫描：直接取当前 Wi-Fi 的本机 IPv4 与网关（.1）。
     * 对应 iOS 端 PxcConnection.gateway(for:)。
     */
    internal fun connectWifi() {
        if (state.value.connecting) return
        if (routeMode == RouteMode.P2P || p2pActive) {
            p2p.disconnect()
            p2pActive = false
            route = null
            routeMode = RouteMode.NONE
            mutableState.update { it.copy(routeMode = RouteMode.NONE, p2pTargetName = "") }
        }
        record(WifiRoute.describe(this))
        mutableState.update { it.copy(connecting = true, connection = "正在读取当前 Wi-Fi…") }
        runCatching { WifiRoute.current(this) }
            .onSuccess { base ->
                val next = applyDashIp(base)
                if (next == route && routeMode == RouteMode.HOTSPOT) {
                    mutableState.update { it.copy(connecting = false, wifiReady = true) }
                    if (autoOutput && output == null) startOutput()
                    refreshDashboardReachability()
                    return@onSuccess
                }
                cancelReconnect()
                stopOutput()
                route = next
                routeMode = RouteMode.HOTSPOT
                settings.edit().putString("last_route", "hotspot").apply()
                record("仪表路由：" + next)
                mutableState.update {
                    it.copy(
                        wifiReady = true,
                        routeMode = RouteMode.HOTSPOT,
                        p2pTargetName = "",
                        dashboardReachable = false,
                        connecting = false,
                        connection = "Wi-Fi 路由已准备，尚未验证仪表",
                        output = if (autoOutput) "等待连接仪表" else it.output,
                    )
                }
                if (autoOutput) startOutput()
                refreshDashboardReachability()
            }
            .onFailure { failure ->
                disconnect()
                record(failure.message ?: "无法使用当前 Wi-Fi")
                mutableState.update {
                    it.copy(connecting = false, wifiReady = false, dashboardReachable = false, connection = failure.message ?: "无法使用当前 Wi-Fi")
                }
            }
    }

    // ------------------------------------------------------------ P2P（Wi-Fi Direct）

    internal fun scanP2p() {
        if (state.value.connecting) {
            record("正在连接中，请稍候再扫描 P2P")
            return
        }
        mutableState.update { it.copy(p2pPeers = emptyList(), p2pScanning = true) }
        p2p.scan()
    }

    internal fun connectP2p(peer: P2pController.Peer) {
        if (state.value.connecting) {
            record("正在连接中，请稍候")
            return
        }
        val target = runCatching { Target(peer.name(), peer.address()) }.getOrElse { failure ->
            record("P2P 设备信息无效：" + (failure.message ?: "缺少名称或 MAC"))
            return
        }
        if (routeMode == RouteMode.P2P && route != null &&
            state.value.p2pTargetName == target.name() &&
            settings.getString("p2p_mac", "")?.equals(target.mac(), ignoreCase = true) == true) {
            record("P2P 已连接 " + target.name())
            return
        }
        cancelReconnect()
        stopOutput()
        if (routeMode == RouteMode.HOTSPOT) {
            WifiConnector.disconnect()
            route = null
            routeMode = RouteMode.NONE
        }
        p2pActive = true
        mutableState.update {
            it.copy(
                connecting = true,
                wifiReady = false,
                dashboardReachable = false,
                instrumentReady = false,
                routeMode = RouteMode.NONE,
                p2pTargetName = "",
                connection = "正在查找 " + target.name() + "…",
                output = if (autoOutput) "等待连接仪表" else it.output,
            )
        }
        p2p.connect(target, false)
    }

    private fun onP2pRoute(target: Target?, next: Route?) {
        if (next == null) {
            p2pActive = false
            if (routeMode != RouteMode.P2P) return
            cancelReconnect()
            stopOutput()
            route = null
            routeMode = RouteMode.NONE
            mutableState.update {
                it.copy(
                    wifiReady = false,
                    dashboardReachable = false,
                    instrumentReady = false,
                    connecting = false,
                    routeMode = RouteMode.NONE,
                    p2pTargetName = "",
                    connection = "仪表未连接",
                    output = "投屏已停止",
                )
            }
            record("P2P 路由已断开")
            releaseForegroundIfIdle()
            return
        }
        cancelReconnect()
        stopOutput()
        if (routeMode == RouteMode.HOTSPOT) WifiConnector.disconnect()
        route = next
        routeMode = RouteMode.P2P
        p2pActive = true
        val name = target?.name().orEmpty()
        settings.edit().putString("last_route", "p2p").apply()
        if (target != null) {
            settings.edit().putString("p2p_name", target.name())
                .putString("p2p_mac", target.mac()).apply()
        }
        val waiting = autoOutput && output == null
        mutableState.update {
            it.copy(
                wifiReady = true,
                wifiName = "",
                routeMode = RouteMode.P2P,
                p2pTargetName = name,
                dashboardReachable = false,
                instrumentReady = false,
                connecting = false,
                connection = "P2P 已连接 " + name,
                output = if (waiting) "等待连接仪表" else it.output,
            )
        }
        record("P2P 路由：" + next)
        if (waiting) startOutput()
        refreshDashboardReachability()
    }

    /** 上次成功使用的 P2P 仪表（仅当最近一次连接方式是 P2P）。 */
    private fun rememberedP2pTarget(): Target? {
        if (settings.getString("last_route", "hotspot") != "p2p") return null
        val name = settings.getString("p2p_name", null) ?: return null
        val mac = settings.getString("p2p_mac", null) ?: return null
        return runCatching { Target(name, mac) }.getOrNull()
    }

    private fun hasP2pPermission(): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= 33) android.Manifest.permission.NEARBY_WIFI_DEVICES
            else android.Manifest.permission.ACCESS_FINE_LOCATION
        return checkSelfPermission(permission) == android.content.pm.PackageManager.PERMISSION_GRANTED
    }

    /** 应用启动/进入 WiFi 页时自动重连上次的 P2P 仪表，避免第二次还要手动扫描选择。 */
    internal fun reconnectRememberedP2p(): Boolean {
        if (route != null || state.value.connecting) return false
        val target = rememberedP2pTarget() ?: return false
        if (!hasP2pPermission()) return false
        p2pActive = true
        p2p.connect(target, true)
        return true
    }

    /**
     * 探测当前 Wi-Fi 的仪表 10930，只有端口真的可访问才算“仪表 Wi-Fi 已连接”。
     * 只探测网关或手填的仪表 IP，不扫描整个网段。
     */
    internal fun refreshDashboardReachability() {
        if (routeMode != RouteMode.P2P) {
            val ssid = NetworkStatus.connectedSsid(this)
            if (state.value.wifiName != ssid) {
                mutableState.update { it.copy(wifiName = ssid) }
            }
        }
        if (state.value.instrumentReady) {
            if (!state.value.dashboardReachable) mutableState.update { it.copy(dashboardReachable = true) }
            return
        }
        val target = route ?: (if (routeMode != RouteMode.P2P) {
            runCatching { WifiRoute.current(this) }.getOrNull()
        } else null) ?: return
        val host = target.remote().hostAddress ?: return
        if (probingDashboard) return
        probingDashboard = true
        runCatching {
            receiver.execute {
                val reachable = runCatching { CarLifeAddresses.portOpen(host, 10930, 700) }.getOrDefault(false)
                main.post {
                    probingDashboard = false
                    val previous = state.value.dashboardReachable
                    val next = state.value.instrumentReady || reachable
                    mutableState.update { it.copy(dashboardReachable = next) }
                    if (previous != next) {
                        val label = if (routeMode == RouteMode.P2P) "仪表 P2P" else "仪表热点"
                        record(if (next) "$label 已连接（$host:10930 可访问）"
                        else "$label 未连接（$host:10930 不可访问）")
                    }
                }
            }
        }.onFailure { probingDashboard = false }
    }

    /** 手填了仪表 IP 就用它替换网关地址。 */
    private fun applyDashIp(base: Route): Route {
        val ip = settings.getString("dash_ip", "")?.trim().orEmpty()
        if (ip.isEmpty()) return base
        val remote = runCatching { java.net.InetAddress.getByName(ip) as java.net.Inet4Address }.getOrNull() ?: run {
            record("仪表 IP 无效：" + ip + "，仍用网关 " + base.remote().hostAddress)
            return base
        }
        return Route(base.name(), base.iface(), base.local(), remote, base.network())
    }

    internal fun selectDashIp(ip: String) {
        if (state.value.carLifeRunning || state.value.outputRunning || state.value.connecting) return
        if (ip.isNotBlank() && !isDashboardIpv4(ip)) return
        if (routeMode == RouteMode.P2P) {
            settings.edit().putString("dash_ip", ip).apply()
            mutableState.update { it.copy(dashIp = ip) }
            record("当前使用 P2P 直连，仪表 IP 由 P2P 组自动提供；手填 IP 仅在热点模式生效")
            return
        }
        settings.edit().putString("dash_ip", ip).apply()
        route = route?.network()?.let { network -> runCatching { applyDashIp(WifiRoute.from(this, network)) }.getOrNull() }
        cancelReconnect()
        mutableState.update { it.copy(dashIp = ip, wifiReady = route != null, dashboardReachable = false, instrumentReady = false,
            connection = if (route != null) "Wi-Fi 路由已准备，尚未验证仪表" else "仪表未连接") }
        record(if (ip.isBlank()) "仪表 IP：自动（网关）" else "仪表 IP：$ip")
        refreshDashboardReachability()
    }

    /**
     * 扫码连仪表热点：只负责把手机连上这个 Wi-Fi。
     *
     * <p>不自动启动 CarLife、不自动投屏；用户回首页点「启动」时，
     * 才按这条 [Route] 去连仪表。
     */
    internal fun connectScanned(wifi: QrWifi.Wifi) {
        record("[QR] 扫码：" + wifi.ssid + "（" + wifi.authLabel + "）")
        if (state.value.connecting) {
            record("[QR] 正在连接中，忽略重复扫码")
            return
        }
        disconnect()
        val generation = wifiGeneration
        mutableState.update { it.copy(connecting = true, connection = "正在连接 " + wifi.ssid + "…") }
        val started = WifiConnector.connect(
            this, wifi,
            onReady = { network ->
                main.post {
                    if (generation != wifiGeneration) return@post
                    runCatching { applyDashIp(WifiRoute.from(this, network)) }
                        .onSuccess { next ->
                            route = next
                            routeMode = RouteMode.HOTSPOT
                            p2pActive = false
                            settings.edit().putString("dash_ssid", wifi.ssid)
                                .putString("last_route", "hotspot").apply()
                            mutableState.update {
                                it.copy(
                                    connecting = false,
                                    wifiReady = true,
                                    routeMode = RouteMode.HOTSPOT,
                                    p2pTargetName = "",
                                    connection = "已加入 Wi-Fi " + wifi.ssid + "（尚未连接仪表）",
                                )
                            }
                            record("[QR] 仪表路由：" + next + "；只连 Wi-Fi，投屏等用户点启动")
                            reconnectAttempts = 0
                        }
                        .onFailure { failure ->
                            mutableState.update {
                                it.copy(
                                    connecting = false,
                                    wifiReady = false,
                                    connection = "连接后读不到 IPv4：" + (failure.message ?: "未知原因"),
                                )
                            }
                            record("[QR] 路由失败：" + (failure.message ?: failure.javaClass.simpleName))
                        }
                }
            },
            lostNetwork = { network -> main.post {
                if (generation == wifiGeneration && (route == null || route?.network() == network)) loseRoute()
            } },
            onFailure = { reason ->
                main.post {
                    if (generation != wifiGeneration) return@post
                    mutableState.update { it.copy(connecting = false, wifiReady = false, connection = reason) }
                    record("[QR] " + reason)
                }
            },
        )
        if (!started) mutableState.update { it.copy(connecting = false) }
    }

    private fun loseRoute() {
        disconnect()
        mutableState.update { it.copy(connection = "仪表 Wi-Fi 已断开") }
        record("仪表 Wi-Fi 已断开，请重新连接")
    }

    internal fun disconnect() {
        wifiGeneration++
        WifiConnector.disconnect()
        cancelReconnect()
        autoOutput = false
        stopOutput()
        if (p2pActive || routeMode == RouteMode.P2P) p2p.disconnect()
        p2pActive = false
        route = null
        routeMode = RouteMode.NONE
        mutableState.update {
            it.copy(
                wifiReady = false,
                dashboardReachable = false,
                instrumentReady = false,
                connecting = false,
                routeMode = RouteMode.NONE,
                p2pTargetName = "",
                connection = "仪表未连接",
                output = "投屏已停止",
            )
        }
        record("已断开仪表路由")
        releaseForegroundIfIdle()
    }

    // ------------------------------------------------------------ 设置

    private fun learnedLabel(): String =
        LearnedSizes.lookup(this)?.let {
            it.width.toString() + "×" + it.height + (if (it.name.isBlank()) "" else " · " + it.name)
        }.orEmpty()

    /** 尺寸完全自适应：回包尺寸交由仪表协商；这里只决定「CarLife 画面怎么放进仪表画布」。 */
    private fun profileFor(): StreamProfile {
        val base = HondaProfile.profile
        val scale = when (settings.getString("scale", StreamProfile.Scale.FIT.name)) {
            StreamProfile.Scale.CROP.name -> StreamProfile.Scale.CROP
            StreamProfile.Scale.CROP_LEFT.name -> StreamProfile.Scale.CROP_LEFT
            StreamProfile.Scale.CROP_RIGHT.name -> StreamProfile.Scale.CROP_RIGHT
            else -> StreamProfile.Scale.FIT
        }
        return if (scale == base.scale()) base
        else StreamProfile(base.width(), base.height(), base.fps(), base.bitrate(), 0, 0, scale)
    }

    internal fun saveDisplayArea(area: OutputDisplayArea) {
        val current = state.value
        if (current.outputRunning) return
        val bounded = area.bounded(current.dashWidth, current.dashHeight)
        settings.edit().putString("output_area", bounded.encode()).apply()
        mutableState.update { it.copy(outputArea = bounded) }
        record("显示区域：" + if (bounded.isEmpty()) "默认（无留白）" else bounded.encode())
    }

    internal fun displayArea(): OutputDisplayArea = state.value.outputArea

    internal fun selectScale(scale: StreamProfile.Scale) {
        if (state.value.outputRunning) return
        settings.edit().putString("scale", scale.name).apply()
        mutableState.update { it.copy(scale = scale) }
        record("画面填充：" + when (scale) {
            StreamProfile.Scale.FIT -> "适应（留黑边，画面完整）"
            StreamProfile.Scale.CROP -> "铺满居中（两侧都裁一点）"
            StreamProfile.Scale.CROP_RIGHT -> "铺满偏右（保留导航地图）"
            StreamProfile.Scale.CROP_LEFT -> "铺满偏左（保留媒体卡）"
            else -> "其它"
        })
    }

    internal fun selectResolutionMode(mode: CarLifeResolutionMode) {
        if (source != null || output != null) {
            record("请先停止 CarLife / 投屏，再切换画布分辨率")
            return
        }
        settings.edit().putString("carlife_resolution_mode", mode.name).apply()
        mutableState.update { it.copy(resolutionMode = mode) }
        val (w, h) = resolvedCanvasFor(mode)
        record("高德完整地图画布：" + mode.title + "（${w}×${h}）")
    }

    internal fun resolvedCanvasFor(mode: CarLifeResolutionMode = state.value.resolutionMode): Pair<Int, Int> {
        val current = state.value
        val dm = resources.displayMetrics
        return resolveCarLifeCanvas(
            mode,
            current.dashWidth.coerceAtLeast(1),
            current.dashHeight.coerceAtLeast(1),
            dm.widthPixels.coerceAtLeast(1),
            dm.heightPixels.coerceAtLeast(1),
        )
    }

    internal fun setFullAmapPending(pending: Boolean) {
        mutableState.update { it.copy(fullAmapPending = pending && it.carLifeRunning) }
    }

    internal fun probeDashboardSize() {
        if (source != null || output != null || state.value.connecting) {
            record("请先停止连接 / CarLife / 投屏，再探测车机尺寸")
            return
        }
        val base = route ?: if (routeMode != RouteMode.P2P)
            runCatching { WifiRoute.current(this) }.getOrNull() else null
        if (base == null) {
            record("探测失败：请先连接仪表热点或 P2P 仪表，或填写仪表 IP")
            return
        }
        val local = base.local().hostAddress ?: return
        val typed = if (routeMode == RouteMode.P2P) "" else (settings.getString("dash_ip", "") ?: "").trim()
        val target = typed.ifEmpty { base.remote().hostAddress ?: return }
        record("开始探测车机尺寸：仪表 " + target + ":10930（请让仪表停在投屏页面）")
        receiver.execute {
            try {
                val result = PxcSizeProbe.probe(local, target, packageName)
                record("车机尺寸：" + result.width + "×" + result.height
                    + "（在 CarLife / Car+ 的显示设置里填这个值）")
                mutableState.update { it.copy(dashProbeResult = result.width.toString() + "×" + result.height) }
            } catch (error: Exception) {
                record("车机尺寸探测失败：" + (error.message ?: error.javaClass.simpleName))
            }
        }
    }

    internal fun clearLearned() {
        if (source != null || output != null) return
        LearnedSizes.clear(this)
        mutableState.update {
            it.copy(learned = learnedLabel(),
                dashWidth = HondaProfile.profile.width(),
                dashHeight = HondaProfile.profile.height())
        }
        record("已清除仪表尺寸记忆，下次连接重新学习")
    }

    internal fun clearLogs() {
        Diagnostics.clear(this)
        mutableState.update { it.copy(logs = emptyList()) }
        record("日志已清空")
    }

    internal fun exportDiagnostics() {
        receiver.execute {
            runCatching { Diagnostics.export(this) { diagnosticsText() } }
                .onSuccess { file ->
                    record("诊断日志已导出：" + file.name + "（" + file.length() / 1024 + " KiB）")
                    main.post {
                        runCatching { Diagnostics.share(applicationContext, file) }
                            .onFailure { record("分享失败：" + (it.message ?: it.javaClass.simpleName)) }
                    }
                }
                .onFailure { record("导出失败：" + (it.message ?: it.javaClass.simpleName)) }
        }
    }

    /** 导出文件头部用的状态快照。 */
    internal fun diagnosticsText(): String = buildString {
        val current = state.value
        val active = route
        appendLine("输出: 本田 · " + HondaProfile.profile.label())
        appendLine("已学习尺寸: " + current.learned.ifBlank { "无" })
        appendLine("CarLife: " + (if (current.carLifeRunning) "运行中" else "未运行") + " · " + current.source)
        appendLine("CarLife 画布: " + current.width + "x" + current.height + " · 目标帧率 " + current.fps)
        appendLine("连接方式: " + when (current.routeMode) {
            RouteMode.P2P -> "P2P（Wi-Fi Direct）" + if (current.p2pTargetName.isNotBlank()) " · " + current.p2pTargetName else ""
            RouteMode.HOTSPOT -> "仪表热点"
            else -> "未连接"
        })
        appendLine("仪表路由: " + (active?.let { it.iface() + " " + it.local().hostAddress + " → " + it.remote().hostAddress } ?: "未连接")
            + " · " + current.connection)
        appendLine("投屏: " + current.output + " · 运行=" + current.outputRunning)
        appendLine("Wi-Fi 路由就绪=" + current.wifiReady + " · 仪表会话就绪=" + current.instrumentReady)
        if (current.p2pPeers.isNotEmpty()) appendLine("P2P 扫描: " + current.p2pPeers.joinToString("、") { it.name + "(" + it.address + ")" })
        appendLine("CarLife 端口: " + if (current.carLifeRunning) {
            "会话运行中，跳过主动探测 · 已建链=" + current.sourceLinked
        } else {
            CarLifeProbe.describe(CarLifeProbe.open(this@ProjectionService))
        })
        appendLine("CarLife 发送端候选: " + CarLifeAddresses.candidates(this@ProjectionService).joinToString("、"))
        appendLine(CarLinkEcosystem.report(this@ProjectionService).prependIndent(""))
        appendLine("CarLife 组件: " + CarLifeSource.installed(this@ProjectionService)
            .joinToString("、") { it.title + "(" + it.packages.firstOrNull().orEmpty() + ")" }
            .ifBlank { "未检测到" })
    }

    internal fun selectCarLifeEngine(value: String) {
        if (source != null || output != null) return
        if (value != "legacy" && value != "carone") return
        mutableState.update { it.copy(carLifeEngine = value) }
        settings.edit().putString("carlife_engine", value).apply()
        record("CarLife 引擎：" + if (value == "carone") "CarOne（实验）" else "兼容（默认）")
    }

    // ------------------------------------------------------------ CarLife

    /** 手机车联可能在页面打开数秒后才监听，并且不一定在回环地址上。 */
    private fun awaitSourceHost(session: CarLifeEngine, deadline: Long): String? {
        while (source === session && SystemClock.elapsedRealtime() < deadline) {
            CarLifeAddresses.probe(this)?.let { return it }
            try { Thread.sleep(600) } catch (_: InterruptedException) { return null }
        }
        return null
    }

    internal fun startCarLife(withInstrument: Boolean = false, beforeConnect: () -> Unit = {}) {
        if (source != null) return
        cancelReconnect()
        keepRunning()
        // 优先按上次学到的车机尺寸申请源画布，减少手机端解码/缩放压力；
        // 开启高德完整地图时改用高清等比画布，保证虚拟屏能完整显示高德与输入法。
        val remembered = LearnedSizes.lookup(this)
        val fullAmap = Build.VERSION.SDK_INT >= 29 && settings.getBoolean("full_amap", false)
        val (canvasWidth, canvasHeight) = if (fullAmap) {
            resolvedCanvasFor(state.value.resolutionMode)
        } else {
            (remembered?.width ?: CARLIFE_DEFAULT_WIDTH) to (remembered?.height ?: CARLIFE_DEFAULT_HEIGHT)
        }
        record(
            "向画面源发送端申请画布 ${canvasWidth}×${canvasHeight}" +
                if (fullAmap) "（高德完整地图 · ${state.value.resolutionMode.title}）"
                else if (remembered != null) "（按已学习的车机尺寸）" else "（CarLife 默认；连过仪表后按真实尺寸申请）",
        )
        val session: CarLifeEngine = if (state.value.carLifeEngine == "carone") {
            CarOneSession(canvasWidth, canvasHeight, state.value.fps)
        } else {
            CarLifeSession(canvasWidth, canvasHeight, state.value.fps)
        }
        source = session
        autoOutput = withInstrument
        session.attach(previewSurface)
        mutableState.update {
            it.copy(sessionId = it.sessionId + 1, sourceLinked = false, carLifeRunning = true,
                carLifeFirstFrame = false, fullAmapPending = false, source = "在车联 App 里进入「无线连接」…")
        }
        // Launch the phone-side app on the UI thread before opening any session sockets.
        beforeConnect()
        receiver.execute {
            if (source !== session) return@execute
            // 车联 App 由前台页面拉起（Android 10+ 后台启动 Activity 会被拦）。
            // 地址发现持续到手机端出现监听；选定同一地址后建立七通道。
            record("[SENDER] 等待 " + (CarLifeSource.primary(this)?.title ?: "车联 App")
                + " 监听（最多 3 分钟，可手动打开）")
            session.start()
        }
        if (autoOutput) prepareInstrument()
        main.postDelayed({
            if (source === session && !session.hasPicture) {
                receiver.execute { session.requestKeyframe() }
            }
        }, 50_000)
        main.postDelayed({
            if (source === session && !session.hasPicture) {
                finishSource(session, "等待 CarLife 首帧超时，请检查车联 App 版本和界面")
            }
        }, 240_000)
    }

    private fun prepareInstrument() {
        if (route != null) {
            startOutput()
            return
        }
        val remembered = rememberedP2pTarget()
        if (remembered != null && hasP2pPermission()) {
            mutableState.update {
                it.copy(output = if (state.value.connecting) "等待连接仪表" else "正在连接 P2P 仪表",
                    connection = if (state.value.connecting) it.connection else "正在重连 " + remembered.name() + "…")
            }
            if (state.value.connecting) {
                record("CarLife 自动输出 · 等待 P2P 自动重连完成")
                return
            }
            record("CarLife 自动输出 · 重连上次 P2P 仪表 " + remembered.name())
            p2pActive = true
            p2p.connect(remembered, true)
            return
        }
        mutableState.update { it.copy(output = if (state.value.connecting) "等待连接仪表" else "正在连接仪表热点") }
        record("CarLife 自动输出 · 使用当前 Wi-Fi 仪表热点")
        if (!state.value.connecting) connectWifi()
    }

    /** 启动后一直没画面时，重建 CarLife 会话（由界面在重新拉起车联后调用）。 */
    internal fun reconnectCarLife(beforeConnect: () -> Unit = {}) {
        val current = source ?: return
        val resumeOutput = autoOutput
        finishSource(current, "正在重新连接 CarLife…")
        startCarLife(withInstrument = resumeOutput, beforeConnect = beforeConnect)
    }

    internal fun stopCarLife() {
        source?.let { finishSource(it, "CarLife 已停止") }
    }

    private fun finishSource(session: CarLifeEngine, message: String) {
        if (source !== session) return
        source = null
        cancelReconnect()
        autoOutput = false
        stopOutput()
        mutableState.update { it.copy(output = "投屏已停止") }
        session.close()
        mutableState.update { it.copy(sourceLinked = false, carLifeRunning = false, carLifeFirstFrame = false,
            fullAmapPending = false, source = message) }
        record(message)
        releaseForegroundIfIdle()
    }

    // ------------------------------------------------------------ 投屏

    internal fun startOutput() {
        val target = route ?: return
        if (source == null || output != null) return
        autoOutput = true
        reconnectTask?.let(main::removeCallbacks)
        reconnectTask = null
        keepRunning()
        lateinit var session: InstrumentOutput
        var failed: String? = null
        var nextOutputLogAt = 0L
        session = InstrumentOutput(
            this, target, profileFor(), preview,
            displayArea = state.value.outputArea,
            onStatus = { status ->
                main.post {
                    if (output === session) {
                        mutableState.update { it.copy(output = status) }
                        val now = SystemClock.elapsedRealtime()
                        if (now >= nextOutputLogAt) {
                            nextOutputLogAt = now + 10_000
                            record("[OUTPUT] " + status.replace('\n', ' '))
                        }
                    }
                }
            },
            onLog = { message ->
                main.post {
                    if (output === session) {
                        if (message.contains("失败")) failed = message
                        record(message)
                    }
                }
            },
            onFinished = {
                main.post {
                    if (output !== session) return@post
                    stopOutput(failed ?: "仪表投屏会话已结束")
                    maybeReconnect(failed)
                }
            },
            onNegotiated = { width, height ->
                main.post {
                    if (output !== session) return@post
                    source?.setInstrumentSize(width, height)
                    mutableState.update { it.copy(dashWidth = width, dashHeight = height) }
                    // 仪表会话已就绪才开第二路解码：之前还没连上就转码，白抢读线程。
                    source?.enableInstrument(true)
                    record("车机要求画布 " + width + "×" + height + "（出画成功后记忆）")
                }
            },
            onLearned = { width, height, huid, name ->
                main.post {
                    if (output !== session) return@post
                    reconnectAttempts = 0
                    LearnedSizes.remember(this, huid, name, width, height)
                    mutableState.update {
                        it.copy(instrumentReady = true, connection = "仪表会话已就绪（已发送画面）", learned = learnedLabel(), dashWidth = width, dashHeight = height)
                    }
                    record("已学习仪表尺寸：" + width + "×" + height + (if (name.isBlank()) "" else " · " + name))
                }
            },
        )
        output = session
        session.touchSink { action, x, y -> if (output === session) touch(action, x, y) }
        record("画面：" + state.value.width + "×" + state.value.height + "（CarLife）→ 仪表 "
            + state.value.dashWidth + "×" + state.value.dashHeight
            + " · " + when (state.value.scale) {
                StreamProfile.Scale.FIT -> "适应"
                StreamProfile.Scale.CROP -> "铺满居中"
                StreamProfile.Scale.CROP_RIGHT -> "铺满偏右"
                StreamProfile.Scale.CROP_LEFT -> "铺满偏左"
                else -> "其它"
            })
        mutableState.update {
            it.copy(outputRunning = true, output = "等待 CarLife 画面")
        }
        sender.execute { session.run() }
    }

    /**
     * 链路被系统/仪表掐断后自动重连：CarLife 还活着、路由还在时最多重试 5 次，
     * 间隔 1/2/4/8/16 秒。用户主动停止（pauseOutput）不会触发。
     */
    private fun maybeReconnect(failed: String?) {
        val expectedSource = source ?: return
        val expectedRoute = route ?: return
        if (failed == null || !autoOutput || reconnectAttempts >= 5 || reconnectTask != null) return
        val delay = 1000L shl reconnectAttempts
        reconnectAttempts++
        record("链路中断，${delay / 1000} 秒后自动重连（第 ${reconnectAttempts}/5 次）")
        val task = Runnable {
            reconnectTask = null
            if (autoOutput && source === expectedSource && route === expectedRoute && output == null) startOutput()
        }
        reconnectTask = task
        main.postDelayed(task, delay)
    }

    private fun cancelReconnect() {
        reconnectTask?.let(main::removeCallbacks)
        reconnectTask = null
        reconnectAttempts = 0
    }

    internal fun pauseOutput() {
        cancelReconnect()
        autoOutput = false
        stopOutput()
    }

    private fun stopOutput(message: String = "投屏已停止") {
        val session = output ?: return
        output = null
        session.stop()
        source?.enableInstrument(false)
        mutableState.update {
            it.copy(
                outputRunning = false,
                instrumentReady = false,
                output = message,
                connection = when {
                    it.routeMode == RouteMode.P2P -> if (it.p2pTargetName.isNotBlank())
                        "P2P 已连接 " + it.p2pTargetName else "P2P 路由已准备"
                    it.wifiReady -> "Wi-Fi 路由已准备，尚未验证仪表"
                    else -> it.connection
                },
            )
        }
        releaseForegroundIfIdle()
    }

    // ------------------------------------------------------------ 预览与触控

    internal fun attachPreview(surface: Surface) {
        previewSurface = surface
        source?.let { session ->
            session.attach(surface)
            receiver.execute { session.requestFrame() }
        }
    }

    internal fun detachPreview(surface: Surface) {
        if (previewSurface !== surface) return
        previewSurface = null
        source?.attach(null)
    }

    internal fun touch(action: Int, x: Float, y: Float): Boolean {
        val session = source ?: return false
        val width = session.canvasWidth
        val height = session.canvasHeight
        if (!session.hasPicture || width <= 0 || height <= 0) return false
        if (!x.isFinite() || !y.isFinite()) return false
        return session.touch(action,
            (x.coerceIn(0f, 1f) * width).toInt().coerceAtMost(width - 1),
            (y.coerceIn(0f, 1f) * height).toInt().coerceAtMost(height - 1))
    }

    internal fun record(message: String) {
        if (message.isBlank()) return
        android.util.Log.i(Brand.LOG_TAG, message)
        Diagnostics.append(this, message)
        mutableState.update { it.copy(logs = (listOf(message) + it.logs).take(30)) }
    }

    // ------------------------------------------------------------ 前台通知

    /**
     * 投屏期间别让系统把 Wi-Fi 挂起：仪表热点没有外网，vivo / OPPO 这类系统
     * 容易在熄屏或后台时回收 Wi-Fi，表现为 `Software caused connection abort`。
     */
    private fun acquireLinkLocks() {
        runCatching {
            if (wifiLock == null) {
                val wifi = applicationContext.getSystemService(android.net.wifi.WifiManager::class.java)
                wifiLock = wifi?.createWifiLock(android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF, "HondaDash:link")
                    ?.apply { setReferenceCounted(false); acquire() }
            }
            if (wakeLock == null) {
                val power = getSystemService(android.os.PowerManager::class.java)
                wakeLock = power?.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "HondaDash:cast")
                    ?.apply { setReferenceCounted(false); acquire() }
            }
            record("已持有 Wi-Fi 高性能锁与部分唤醒锁（防止系统挂起链路）")
        }.onFailure { record("获取链路锁失败：" + (it.message ?: it.javaClass.simpleName)) }
    }

    private fun releaseLinkLocks() {
        runCatching { wifiLock?.takeIf { it.isHeld }?.release() }
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        wifiLock = null
        wakeLock = null
    }

    private fun keepRunning() {
        if (foreground) return
        startService(Intent(this, ProjectionService::class.java))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 0, Intent(this, ProjectionService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_slideshow)
            .setContentTitle(Brand.NAME)
            .setContentText(Brand.TAGLINE + " · 会话运行中")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "停止", stop).build())
            .build()
        startForeground(1, notification)
        foreground = true
        acquireLinkLocks()
    }

    private fun releaseForegroundIfIdle() {
        if (source == null && output == null && foreground) {
            foreground = false
            releaseLinkLocks()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    override fun onDestroy() {
        wifiGeneration++
        cancelReconnect()
        if (monitoring) runCatching { networks?.unregisterNetworkCallback(networkMonitor) }
        WifiConnector.disconnect()
        if (::p2p.isInitialized) {
            if (p2pActive || routeMode == RouteMode.P2P) runCatching { p2p.disconnect() }
            p2p.close()
        }
        releaseLinkLocks()
        output?.stop()
        output = null
        val session = source
        source = null
        session?.close()
        receiver.shutdownNow()
        sender.shutdown()
        main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun carWithPhysicalOutput(): android.media.AudioDeviceInfo? {
        val audio = getSystemService(android.media.AudioManager::class.java)
        val outputs = audio.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS)
        val externalTypes = setOf(
            android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            android.media.AudioDeviceInfo.TYPE_BLE_HEADSET,
            android.media.AudioDeviceInfo.TYPE_BLE_SPEAKER,
            android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET,
            android.media.AudioDeviceInfo.TYPE_USB_HEADSET,
        )
        val external = outputs.filter { it.type in externalTypes }
        // With multiple devices respect the system's route instead of guessing from enumeration order.
        return if (external.isEmpty()) outputs.firstOrNull {
            it.type == android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
        } else external.singleOrNull()
    }

    // ------------------------------------------------------------ 本机 CarLife 会话

    /** 两种 CarLife 引擎（兼容/实验）共用的会话接口。 */
    private interface CarLifeEngine {
        val hasPicture: Boolean
        val canvasWidth: Int
        val canvasHeight: Int
        fun start()
        fun attach(surface: Surface?)
        fun requestFrame()
        fun requestKeyframe()
        fun enableInstrument(enabled: Boolean)
        fun setInstrumentSize(width: Int, height: Int)
        fun touch(action: Int, x: Int, y: Int): Boolean
        fun close()
    }

    private inner class CarLifeSession(
        canvasWidth: Int,
        canvasHeight: Int,
        fps: Int,
    ) : CarLifeLink.Callback, H264Decoder.Listener, CarLifeEngine {
        private val sender = CarLifeSource.primary(this@ProjectionService)
        val link = CarLifeLink(this, canvasWidth, canvasHeight, fps).apply {
            sender?.let { configureHost(it.protocolMinor, it.defersChannels, it.officialDeviceInfo) }
        }
        private val surfaceDecoder = SurfaceAvcDecoder(main)

        // 与上游 CarWithin 1.2.1 完全一致的音频配置与路由。
        private val xiaomi = sender?.id == CarWithSender.id
        private val physicalOutput: (() -> android.media.AudioDeviceInfo?)? =
            if (sender?.id == VivoSender.id || sender?.id == CarPlusSender.id) ::carWithPhysicalOutput else null
        private val excludeFromCapture = xiaomi || physicalOutput != null
        private val mediaAudio = CarLifeAudio(
            null,
            navigation = false,
            excludeFromCapture = excludeFromCapture,
            physicalOutput = physicalOutput,
            phoneUsage = if (xiaomi) android.media.AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE
                else android.media.AudioAttributes.USAGE_MEDIA,
        )
        private val navigationAudio = CarLifeAudio(
            null, navigation = true, excludeFromCapture = excludeFromCapture, physicalOutput = physicalOutput,
        )
        private val devices = object : android.media.AudioDeviceCallback() {
            private fun refresh() {
                if (source !== this@CarLifeSession || closed) return
                mediaAudio.refreshRoute()
                navigationAudio.refreshRoute()
            }
            override fun onAudioDevicesAdded(added: Array<out android.media.AudioDeviceInfo>) = refresh()
            override fun onAudioDevicesRemoved(removed: Array<out android.media.AudioDeviceInfo>) = refresh()
        }
        private val routing = if (physicalOutput == null) null else runCatching {
            getSystemService(android.media.AudioManager::class.java).also {
                it.registerAudioDeviceCallback(devices, main)
            }
        }.getOrNull()
        @Volatile private var instrumentDecoder: H264Decoder? = null
        private var instrumentWaitingForKey = false
        private var decoderRecoveries = 0
        private var convertedFrames = 0L
        private var lastPerformanceLog = 0L
        private var sps: ByteArray? = null
        private var pps: ByteArray? = null
        private var received = 0L
        private var lastReceived = 0L
        private var lastRendered = 0L
        private var lastRequested = 0L
        private var width = canvasWidth
        private var height = canvasHeight
        private var lastPts = 0L
        private var lastReport = 0L
        private var lastFrameAt = 0L
        private var intervalCount = 0L
        private var intervalSum = 0L
        private var intervalMax = 0L
        private var burstFrames = 0L
        private var previewDecodeUs = 0L
        private var previewDecodeMaxUs = 0L
        private var instrumentDecodeUs = 0L
        private var instrumentDecodeMaxUs = 0L
        private var decodeSamples = 0L
        private var closed = false
        @Volatile override var hasPicture = false
            private set

        override val canvasWidth: Int get() = link.canvasWidth
        override val canvasHeight: Int get() = link.canvasHeight

        override fun start() {
            if (source !== this) return
            val hosts = CarLifeAddresses.candidates(this@ProjectionService)
            link.setTargets(hosts)
            record("[CARLIFE] 正式连接候选=" + hosts.joinToString("、"))
            link.connect(180_000)
        }

        override fun requestKeyframe() {
            if (!link.isClosed) link.requestKeyframe()
        }

        override fun touch(action: Int, x: Int, y: Int): Boolean = link.touch(action, x, y)

        override fun onState(message: String) = dispatch {
            mutableState.update { it.copy(source = message, sourceLinked = it.sourceLinked || link.channelsConnected) }
            record(message)
        }

        @Synchronized
        override fun onVideoInit(width: Int, height: Int, fps: Int) {
            if (width !in 16..3840 || height !in 16..2160) {
                dispatch { finishSource(this, "收到不支持的 CarLife 画布 " + width + "×" + height) }
                return
            }
            this.width = width
            this.height = height
            dispatch { mutableState.update { it.copy(width = width, height = height) } }
            if (height > 0) settings.edit().putFloat("carlife_aspect", width.toFloat() / height).apply()
            val dash = LearnedSizes.lookup(this@ProjectionService)
            val mismatch = dash != null && (width != dash.width || height != dash.height)
            onState("画面源已协商 " + width + "×" + height + " · " + fps + " FPS，等待画面"
                + if (mismatch) "（与车机 " + dash.width + "×" + dash.height + " 不一致：去 智慧车载（Car+）→ 自定义分辨率 填 "
                    + dash.width + "×" + dash.height + "，即可满屏无黑边）" else "")
        }

        override fun onAudioFormat(navigation: Boolean, rate: Int, channels: Int, format: Int) {
            (if (navigation) navigationAudio else mediaAudio).configure(rate, channels, format)
        }

        override fun onAudioFrame(navigation: Boolean, data: ByteArray, aac: Boolean) {
            (if (navigation) navigationAudio else mediaAudio).accept(data, aac)
        }

        override fun onAudioStopped(navigation: Boolean, pause: Boolean) {
            val audio = if (navigation) navigationAudio else mediaAudio
            when {
                pause -> audio.pause()
                navigation -> audio.endPrompt()
                else -> audio.reset()
            }
        }

        override fun onVideoFrame(data: ByteArray, timestampSec: Long) {
            if (closed) return
            try {
                val bytes = Avc.annexB(data)
                lastPts = maxOf(lastPts + 1, SystemClock.elapsedRealtimeNanos() / 1000)
                received++
                val now = SystemClock.elapsedRealtime()
                if (lastFrameAt > 0) {
                    val interval = now - lastFrameAt
                    intervalCount++
                    intervalSum += interval
                    if (interval > intervalMax) intervalMax = interval
                    if (interval < 20) burstFrames++
                }
                lastFrameAt = now
                val key = Avc.hasNal(bytes, 5)
                sps = Avc.parameterSet(bytes, 7) ?: sps
                pps = Avc.parameterSet(bytes, 8) ?: pps
                if (key && sps != null && pps != null && !hasPicture) {
                    hasPicture = true
                    dispatch {
                        mutableState.update { it.copy(carLifeFirstFrame = true) }
                        record("CarLife 已接收首个完整关键帧")
                    }
                }
                val previewStart = System.nanoTime()
                surfaceDecoder.feed(bytes, key, sps, pps, lastPts, width, height)
                val instrumentStart = System.nanoTime()
                feedInstrument(bytes, key)
                val decodeEnd = System.nanoTime()
                val previewUs = (instrumentStart - previewStart) / 1000
                val instrumentUs = (decodeEnd - instrumentStart) / 1000
                previewDecodeUs += previewUs
                if (previewUs > previewDecodeMaxUs) previewDecodeMaxUs = previewUs
                instrumentDecodeUs += instrumentUs
                if (instrumentUs > instrumentDecodeMaxUs) instrumentDecodeMaxUs = instrumentUs
                decodeSamples++
                report()
            } catch (error: Exception) {
                dispatch { finishSource(this, "CarLife 视频格式异常 · " + error.message) }
            }
        }

        override fun onClosed(reason: String) = dispatch { finishSource(this, reason) }
        override fun onDecoderReady(width: Int, height: Int) = Unit
        override fun onDecoderError(message: String) {
            val expectedOutput = output ?: return
            dispatch {
                if (output !== expectedOutput) return@dispatch
                record(message)
                if (autoOutput && decoderRecoveries < 2) {
                    decoderRecoveries++
                    record("仪表解码器恢复（第 " + decoderRecoveries + "/2 次），等待新关键帧")
                    enableInstrument(true)
                } else {
                    pauseOutput()
                    mutableState.update { it.copy(output = "仪表解码失败，请重新启动投屏") }
                }
            }
        }

        override fun onBitmap(bitmap: Bitmap): Bitmap? {
            convertedFrames++
            return preview.update(bitmap)
        }
        override fun onFrameRendered(totalFrames: Long, luminance: Int) = Unit

        @Synchronized
        override fun attach(surface: Surface?) {
            if (!closed) surfaceDecoder.attach(surface)
        }

        override fun requestFrame() {
            requestKeyframe()
        }

        override fun setInstrumentSize(width: Int, height: Int) {
            instrumentDecoder?.setOutputSize(width, height)
        }

        @Synchronized
        override fun enableInstrument(enabled: Boolean) {
            instrumentDecoder?.release()
            instrumentDecoder = if (enabled) H264Decoder(this, state.value.dashWidth, state.value.dashHeight) else null
            instrumentWaitingForKey = enabled
            preview.clear()
            if (enabled) receiver.execute { requestFrame() }
        }

        private fun feedInstrument(bytes: ByteArray, key: Boolean) {
            val decoder = instrumentDecoder ?: return
            var frame = bytes
            if (instrumentWaitingForKey) {
                if (!key) return
                val serial = sps ?: return
                val picture = pps ?: return
                frame = Avc.join(Avc.join(serial, picture), bytes)
                instrumentWaitingForKey = false
            }
            decoder.feed(frame, 0, frame.size, lastPts, width, height)
        }

        private fun report() {
            val now = SystemClock.elapsedRealtime()
            if (lastReport == 0L) {
                lastReport = now
                return
            }
            val duration = now - lastReport
            if (duration < 1000) return
            val rendered = surfaceDecoder.framesRendered
            val actualWidth = surfaceDecoder.width.takeIf { it > 0 } ?: width
            val actualHeight = surfaceDecoder.height.takeIf { it > 0 } ?: height
            val actualRate = (received - lastReceived) * 1000.0 / duration
            val description = String.format(
                java.util.Locale.ROOT,
                "源画面 %d×%d · 接收 %.1f / 预览 %.1f FPS",
                actualWidth, actualHeight,
                actualRate,
                (rendered - lastRendered) * 1000.0 / duration,
            )
            if (now - lastPerformanceLog >= 10_000 && decodeSamples > 0) {
                lastPerformanceLog = now
                val frames = intervalCount.coerceAtLeast(1)
                record(String.format(
                    java.util.Locale.ROOT,
                    "%s · 帧间隔 平均 %.1fms / 最大 %dms / 突发 %d 帧 · 解码 预览 %.1f/%.1fms · 仪表 %.1f/%.1fms（均/峰） · 累计转换 %d 帧",
                    description,
                    intervalSum.toDouble() / frames, intervalMax, burstFrames,
                    previewDecodeUs.toDouble() / decodeSamples / 1000.0,
                    previewDecodeMaxUs.toDouble() / 1000.0,
                    instrumentDecodeUs.toDouble() / decodeSamples / 1000.0,
                    instrumentDecodeMaxUs.toDouble() / 1000.0,
                    convertedFrames,
                ))
                intervalCount = 0
                intervalSum = 0
                intervalMax = 0
                burstFrames = 0
                previewDecodeUs = 0
                previewDecodeMaxUs = 0
                instrumentDecodeUs = 0
                instrumentDecodeMaxUs = 0
                decodeSamples = 0
            }
            lastReport = now
            lastReceived = received
            lastRendered = rendered
            android.util.Log.i(Brand.LOG_TAG + "Preview", description + " · 解码输入丢帧 " + surfaceDecoder.dropped)
            dispatch { mutableState.update { it.copy(source = description, width = actualWidth, height = actualHeight) } }
            if (surfaceDecoder.needsKeyFrame && now - lastRequested >= 3000) {
                lastRequested = now
                receiver.execute { requestFrame() }
            }
        }

        private fun dispatch(block: () -> Unit) {
            main.post { if (source === this) block() }
        }

        @Synchronized
        override fun close() {
            closed = true
            runCatching { routing?.unregisterAudioDeviceCallback(devices) }
            link.stop()
            mediaAudio.close()
            navigationAudio.close()
            surfaceDecoder.closeCodec()
            instrumentDecoder?.release()
            instrumentDecoder = null
            preview.clear()
        }
    }

    /**
     * CarOne（GPL-3.0）移植的 CarLife 七通道车机端。
     *
     * 与 [CarLifeSession] 并列，用 `carlife_engine=carone` 启用；默认仍走现有 CarLifeLink，
     * 方便同一台手机对比两套实现。视频经 [AvcStream] 拼帧后复用同一套预览/仪表解码。
     */
    private inner class CarOneSession(
        private val requestedCanvasWidth: Int,
        private val requestedCanvasHeight: Int,
        private val fps: Int,
    ) : CarlifePlusLink.Listener, H264Decoder.Listener, CarLifeEngine {
        private val link = CarlifePlusLink()
        private var mediaPayload = CarLifeAudioPayload(false)
        private var ttsPayload = CarLifeAudioPayload(true)
        private val frames = AvcStream { annexB, ts, _ -> onAccessUnit(annexB, ts) }
        private val surfaceDecoder = SurfaceAvcDecoder(main)
        private val sender = CarLifeSource.primary(this@ProjectionService)
        private val xiaomi = sender?.id == CarWithSender.id
        private val physicalOutput: (() -> android.media.AudioDeviceInfo?)? =
            if (sender?.id == VivoSender.id || sender?.id == CarPlusSender.id) ::carWithPhysicalOutput else null
        private val excludeFromCapture = xiaomi || physicalOutput != null
        private val mediaAudio = CarLifeAudio(
            null,
            navigation = false,
            excludeFromCapture = excludeFromCapture,
            physicalOutput = physicalOutput,
            phoneUsage = if (xiaomi) android.media.AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE
                else android.media.AudioAttributes.USAGE_MEDIA,
        )
        private val navigationAudio = CarLifeAudio(
            null, navigation = true, excludeFromCapture = excludeFromCapture, physicalOutput = physicalOutput,
        )
        private val devices = object : android.media.AudioDeviceCallback() {
            private fun refresh() {
                if (source !== this@CarOneSession || closed) return
                mediaAudio.refreshRoute()
                navigationAudio.refreshRoute()
            }
            override fun onAudioDevicesAdded(added: Array<out android.media.AudioDeviceInfo>) = refresh()
            override fun onAudioDevicesRemoved(removed: Array<out android.media.AudioDeviceInfo>) = refresh()
        }
        private val routing = if (physicalOutput == null) null else runCatching {
            getSystemService(android.media.AudioManager::class.java).also {
                it.registerAudioDeviceCallback(devices, main)
            }
        }.getOrNull()
        @Volatile private var instrumentDecoder: H264Decoder? = null
        private var instrumentWaitingForKey = false
        private var decoderRecoveries = 0
        private var convertedFrames = 0L
        private var lastPerformanceLog = 0L
        private var sps: ByteArray? = null
        private var pps: ByteArray? = null
        private var received = 0L
        private var lastReceived = 0L
        private var lastRendered = 0L
        private var lastRequested = 0L
        private var width = requestedCanvasWidth
        private var height = requestedCanvasHeight
        private var lastPts = 0L
        private var lastReport = 0L
        private var closed = false
        private var lastState = ""
        @Volatile override var hasPicture = false
            private set

        init {
            link.setCarScreen(requestedCanvasWidth, requestedCanvasHeight)
            link.setFirstFrame(CarlifePlusLink.FirstFrame.HANDSHAKE)
            link.setListener(this)
        }

        override val canvasWidth: Int get() = if (width > 0) width else requestedCanvasWidth
        override val canvasHeight: Int get() = if (height > 0) height else requestedCanvasHeight

        override fun start() {
            val host = awaitSourceHost(this, SystemClock.elapsedRealtime() + 180_000) ?: run {
                dispatch { finishSource(this, "等待车联监听超时") }
                return
            }
            if (source !== this) return
            link.setTarget(host, 3000)
            record("[CARLIFE] 发送端地址=" + host)
            link.start()
        }

        override fun onFrame(frame: CarlifeFrame) {
            if (closed) return
            if (frame.channel == CarlifeChannel.MEDIA || frame.channel == CarlifeChannel.TTS) {
                val payload = if (frame.channel == CarlifeChannel.TTS) ttsPayload else mediaPayload
                val body = payload.decode(frame.messageId, frame.body, link.sessionKey())
                handleAudioFrame(frame.channel == CarlifeChannel.TTS, frame.messageId, body)
                return
            }
            if (frame.channel == CarlifeChannel.VIDEO && frame.messageId == CarlifeChannel.MSG_VIDEO_CHUNK) {
                try {
                    frames.feed(frame.body, frame.timestamp)
                } catch (_: Exception) {
                    // 拼帧失败只丢这一块，下一块继续。
                }
            }
        }

        private fun handleAudioFrame(navigation: Boolean, id: Int, body: ByteArray) {
            val audio = if (navigation) navigationAudio else mediaAudio
            when (id) {
                0x00030002, 0x00030003, 0x00040002 -> {
                    val pause = id == 0x00030003
                    when {
                        pause -> audio.pause()
                        navigation -> audio.endPrompt()
                        else -> audio.reset()
                    }
                }
                0x00030001, 0x00040001 -> {
                    val format = CarLifeAudioFormat.parse(body) ?: return
                    audio.configure(format.rate, format.channels, format.bits)
                }
                0x00030006, 0x00040003 -> audio.accept(body, false)
                0x00030007, 0x00040004 -> audio.accept(body, true)
            }
        }

        override fun onState(text: String, connected: Int, total: Int) {
            val message = "$text（$connected/$total）"
            if (message == lastState) return
            lastState = message
            dispatch {
                mutableState.update { it.copy(source = message, sourceLinked = connected == total && total > 0) }
                record("[CarOne] $text")
            }
        }

        override fun onPeerSize(w: Int, h: Int) {
            if (w !in 16..3840 || h !in 16..2160) return
            width = w
            height = h
            dispatch { mutableState.update { it.copy(width = w, height = h) } }
            if (h > 0) settings.edit().putFloat("carlife_aspect", w.toFloat() / h).apply()
        }

        override fun onPeerProfile(w: Int, h: Int) {
            // 对端自有编码档位；回包尺寸由 CarOne 的 EncodeSize 决定，这里只用于日志。
        }

        override fun onRoundEnd(round: Int, why: String) {
            mediaPayload = CarLifeAudioPayload(false)
            ttsPayload = CarLifeAudioPayload(true)
            mediaAudio.reset()
            navigationAudio.reset()
            dispatch { record("[CarOne] 第 $round 轮结束：$why") }
        }

        override fun onNeedCarPlus(round: Int, attempt: Int) = dispatch {
            record("[CarOne] 车联端口未监听（第 $attempt 次）：请打开车联 App 并进入无线连接")
        }

        private fun onAccessUnit(annexB: ByteArray, ts: Long) {
            if (closed) return
            try {
                val bytes = Avc.annexB(annexB)
                lastPts = maxOf(lastPts + 1, SystemClock.elapsedRealtimeNanos() / 1000)
                received++
                val key = Avc.hasNal(bytes, 5)
                sps = Avc.parameterSet(bytes, 7) ?: sps
                pps = Avc.parameterSet(bytes, 8) ?: pps
                if (key && sps != null && pps != null && !hasPicture) {
                    hasPicture = true
                    dispatch {
                        mutableState.update { it.copy(carLifeFirstFrame = true) }
                        record("CarOne 已接收首个完整关键帧")
                    }
                }
                surfaceDecoder.feed(bytes, key, sps, pps, lastPts, width, height)
                feedInstrument(bytes, key)
                report()
            } catch (error: Exception) {
                dispatch { finishSource(this, "CarOne 视频格式异常 · " + error.message) }
            }
        }

        override fun onDecoderReady(width: Int, height: Int) = Unit

        override fun onDecoderError(message: String) {
            val expectedOutput = output ?: return
            dispatch {
                if (output !== expectedOutput) return@dispatch
                record(message)
                if (autoOutput && decoderRecoveries < 2) {
                    decoderRecoveries++
                    record("仪表解码器恢复（第 " + decoderRecoveries + "/2 次），等待新关键帧")
                    enableInstrument(true)
                } else {
                    pauseOutput()
                    mutableState.update { it.copy(output = "仪表解码失败，请重新启动投屏") }
                }
            }
        }

        override fun onBitmap(bitmap: Bitmap): Bitmap? {
            convertedFrames++
            return preview.update(bitmap)
        }
        override fun onFrameRendered(totalFrames: Long, luminance: Int) = Unit

        @Synchronized
        override fun attach(surface: Surface?) {
            if (!closed) surfaceDecoder.attach(surface)
        }

        override fun requestFrame() {
            requestKeyframe()
        }

        override fun setInstrumentSize(width: Int, height: Int) {
            instrumentDecoder?.setOutputSize(width, height)
        }

        override fun requestKeyframe() {
            if (link.isRunning()) link.resendEncoderSize()
        }

        @Synchronized
        override fun enableInstrument(enabled: Boolean) {
            instrumentDecoder?.release()
            instrumentDecoder = if (enabled) H264Decoder(this, state.value.dashWidth, state.value.dashHeight) else null
            instrumentWaitingForKey = enabled
            preview.clear()
            if (enabled) receiver.execute { requestFrame() }
        }

        private fun feedInstrument(bytes: ByteArray, key: Boolean) {
            val decoder = instrumentDecoder ?: return
            var frame = bytes
            if (instrumentWaitingForKey) {
                if (!key) return
                val serial = sps ?: return
                val picture = pps ?: return
                frame = Avc.join(Avc.join(serial, picture), bytes)
                instrumentWaitingForKey = false
            }
            decoder.feed(frame, 0, frame.size, lastPts, width, height)
        }

        private fun report() {
            val now = SystemClock.elapsedRealtime()
            if (lastReport == 0L) {
                lastReport = now
                return
            }
            val duration = now - lastReport
            if (duration < 1000) return
            val rendered = surfaceDecoder.framesRendered
            val actualWidth = surfaceDecoder.width.takeIf { it > 0 } ?: width
            val actualHeight = surfaceDecoder.height.takeIf { it > 0 } ?: height
            val description = String.format(
                java.util.Locale.ROOT,
                "源画面 %d×%d · 接收 %.1f / 预览 %.1f FPS",
                actualWidth, actualHeight,
                (received - lastReceived) * 1000.0 / duration,
                (rendered - lastRendered) * 1000.0 / duration,
            )
            if (now - lastPerformanceLog >= 10_000 && instrumentDecoder != null) {
                lastPerformanceLog = now
                record(description + " · 仪表累计转换 " + convertedFrames + " 帧")
            }
            lastReport = now
            lastReceived = received
            lastRendered = rendered
            android.util.Log.i(Brand.LOG_TAG + "Preview", "[CarOne] " + description)
            dispatch { mutableState.update { it.copy(source = description, width = actualWidth, height = actualHeight) } }
            if (surfaceDecoder.needsKeyFrame && now - lastRequested >= 3000) {
                lastRequested = now
                receiver.execute { requestFrame() }
            }
        }

        private fun dispatch(block: () -> Unit) {
            main.post { if (source === this) block() }
        }

        @Synchronized
        override fun touch(action: Int, x: Int, y: Int): Boolean {
            if (closed || !link.isRunning()) return false
            val messageId = when (action) {
                android.view.MotionEvent.ACTION_DOWN -> CarlifeTouch.MSG_DOWN
                android.view.MotionEvent.ACTION_UP -> CarlifeTouch.MSG_UP
                else -> CarlifeTouch.MSG_MOVE
            }
            return link.sendTouch(messageId, CarlifeTouch.body(x.coerceAtLeast(0), y.coerceAtLeast(0)))
        }

        @Synchronized
        override fun close() {
            closed = true
            runCatching { routing?.unregisterAudioDeviceCallback(devices) }
            link.stop()
            mediaAudio.close()
            navigationAudio.close()
            frames.reset()
            surfaceDecoder.closeCodec()
            instrumentDecoder?.release()
            instrumentDecoder = null
            preview.clear()
        }
    }

    companion object {
        /** CarLife 未协商出尺寸时的默认画布（实机 Car+ / CarLife 的默认值）。 */
        const val CARLIFE_DEFAULT_WIDTH = 768
        const val CARLIFE_DEFAULT_HEIGHT = 432
        private const val CHANNEL = "projection"
        private const val STOP = "com.hondadash.app.STOP_PROJECTION"
    }
}
