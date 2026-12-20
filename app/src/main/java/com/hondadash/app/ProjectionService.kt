package com.hondadash.app

import android.annotation.SuppressLint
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
    /** 用户已发起投屏：断线/仪表重启期间保持自动恢复意图。 */
    val armed: Boolean = false,
    /** 打开 App 后自动等待上次仪表，连上后自动开始投屏（默认关闭）。 */
    val autoWait: Boolean = false,
    /** 当前处于自动待命（尚未开始投屏，等待仪表出现）。 */
    val waitingForDashboard: Boolean = false,
    /** 服务请求前台 Activity 拉起车联 App 的递增序号。 */
    val carLifeLaunchRequest: Long = 0,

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
    private var armed = false
    private var standby = false
    private var autoWait = false
    @Volatile private var probingDashboard = false
    private var routeRetryAttempt = 0
    private var routeRetryTask: Runnable? = null
    private var routeProbeInFlight = false
    private var routeProbePending = false
    private var outputRetryAttempt = 0
    private var outputRetryTask: Runnable? = null
    private var sourceRetryAttempt = 0
    private var sourceRetryTask: Runnable? = null
    private var ignoreP2pCallbacks = false
    private var autoStartSuppressed = false
    private var savedHotspotAttempts = 0
    private var lastSavedHotspotAttemptAt = 0L
    private var notificationText = "会话运行中"
    private var lastRecoveryLogAt = 0L
    private var lastRecoveryLogMessage = ""
    private var wifiGeneration = 0L
    private val networkMonitor = object : android.net.ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: android.net.Network) {
            main.post {
                refreshDashboardReachability()
                if (route == null && hasIntent()) triggerRouteRecoveryNow()
            }
        }

        override fun onLost(network: android.net.Network) {
            main.post {
                if (route?.network() == network) onRouteLost("仪表 Wi-Fi 已断开")
            }
        }

        override fun onLinkPropertiesChanged(network: android.net.Network, properties: android.net.LinkProperties) {
            main.post {
                val active = route
                if (active != null && active.network() == network &&
                    properties.linkAddresses.none { it.address == active.local() }) {
                    onRouteLost("仪表网络地址已变化")
                } else if (route == null && hasIntent() &&
                    properties.linkAddresses.any {
                        it.address is java.net.Inet4Address && !it.address.isLoopbackAddress
                    }) {
                    triggerRouteRecoveryNow()
                }
            }
        }
    }
    private val networks by lazy { getSystemService(android.net.ConnectivityManager::class.java) }
    private var monitoring = false
    private val settings by lazy { getSharedPreferences("projection", MODE_PRIVATE) }

    override fun onCreate() {
        super.onCreate()
        armed = settings.getBoolean(KEY_ARMED, false)
        autoWait = settings.getBoolean(KEY_AUTO_WAIT, false)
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
                if (ignoreP2pCallbacks) return
                p2pActive = connecting
                val shown = if (!connecting && hasIntent() && route == null) "$message，等待自动恢复…" else message
                mutableState.update { current ->
                    current.copy(
                        connection = shown,
                        connecting = connecting,
                        output = if (!connecting && current.output == "正在连接 P2P 仪表") shown else current.output,
                    )
                }
                if (!connecting && route == null && hasIntent()) {
                    recoveryLog("P2P 自动重连失败，继续等待仪表恢复")
                    scheduleRouteRecovery("P2P 连接失败")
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
                armed = armed,
                autoWait = autoWait,
            )
        }
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "投屏会话", NotificationManager.IMPORTANCE_LOW))
    }

    override fun onBind(intent: Intent): IBinder = LocalBinder()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            disarmAndStopAll()
            return START_NOT_STICKY
        }
        if (intent == null) {
            // 系统重建服务（START_STICKY）时恢复用户投屏意图。
            armed = armed || settings.getBoolean(KEY_ARMED, false)
            autoWait = settings.getBoolean(KEY_AUTO_WAIT, false)
            publishIntentState()
            if (armed) main.post { resumeArmedSession() }
            else if (autoWait && hasRememberedDashboard()) main.post { startStandby() }
        }
        return if (armed || standby) START_STICKY else START_NOT_STICKY
    }

    // ------------------------------------------------------------ 无感重连意图与恢复调度

    private fun hasIntent(): Boolean = armed || standby

    private fun publishIntentState() {
        mutableState.update {
            it.copy(armed = armed, autoWait = autoWait, waitingForDashboard = standby)
        }
    }

    private fun arm() {
        armed = true
        standby = false
        autoStartSuppressed = false
        settings.edit().putBoolean(KEY_ARMED, true).apply()
        publishIntentState()
    }

    private fun clearIntent() {
        armed = false
        standby = false
        autoStartSuppressed = true
        settings.edit().putBoolean(KEY_ARMED, false).apply()
        publishIntentState()
    }

    private fun rememberedHotspotSsid(): String =
        settings.getString("dash_ssid", "")?.trim().orEmpty()

    private fun hasRememberedDashboard(): Boolean {
        if (settings.getString("last_route", "hotspot") == "p2p" && rememberedP2pTarget() != null) return true
        if (rememberedHotspotSsid().isNotBlank()) return true
        return settings.getBoolean(KEY_HAS_DASHBOARD, false)
    }

    /** 打开 App 时调用：已 armed 就恢复投屏，否则按设置进入自动待命。 */
    internal fun onUiOpened() {
        autoStartSuppressed = false
        if (armed) {
            savedHotspotAttempts = 0
            lastSavedHotspotAttemptAt = 0L
            resumeArmedSession()
            return
        }
        if (autoWait && hasRememberedDashboard()) startStandby()
    }

    private fun resumeArmedSession() {
        if (!armed) return
        ensureForeground()
        if (route == null) {
            updateForegroundText("等待仪表恢复（自动重连中）")
            triggerRouteRecoveryNow()
            return
        }
        if (source == null) {
            if (sourceRetryTask == null) {
                startCarLife(withInstrument = true, beforeConnect = { requestCarLifeLaunch() }, autoRecover = true)
            }
        } else if (output == null) {
            maybeStartOutputWhenSourceReady()
        } else {
            updateForegroundText("投屏会话运行中")
        }
    }

    private fun startStandby() {
        if (armed || standby || !autoWait || autoStartSuppressed || !hasRememberedDashboard()) return
        standby = true
        publishIntentState()
        ensureForeground()
        updateForegroundText("等待仪表连接（自动投屏）")
        record("自动投屏待命：等待上次仪表连接")
        cancelRouteRecovery()
        triggerRouteRecoveryNow()
    }

    private fun stopStandby() {
        if (!standby) return
        standby = false
        publishIntentState()
        cancelRouteRecovery()
        releaseForegroundIfIdle()
    }

    internal fun setAutoWait(enabled: Boolean) {
        autoWait = enabled
        if (enabled) autoStartSuppressed = false
        settings.edit().putBoolean(KEY_AUTO_WAIT, enabled).apply()
        publishIntentState()
        record("自动投屏：" + if (enabled) "已开启（打开 App 后连上上次仪表自动启动）" else "已关闭")
        if (!enabled && standby && !armed) stopStandby()
        if (enabled && !armed && hasRememberedDashboard()) startStandby()
    }

    /** 自动待命时发现仪表路由：自动转入 armed 并开始投屏。 */
    private fun beginAutoProjection() {
        if (armed || route == null) return
        cancelRouteRecovery()
        cancelSourceRecovery()
        cancelOutputRecovery()
        arm()
        ensureForeground()
        updateForegroundText("投屏会话运行中")
        record("已检测到仪表，自动开始投屏")
        if (source == null) {
            startCarLife(withInstrument = true, beforeConnect = { requestCarLifeLaunch() }, autoRecover = true)
        } else if (output == null) {
            maybeStartOutputWhenSourceReady()
        }
    }

    /** 路由已拿到：按当前意图恢复 CarLife 源与 PXC 输出。 */
    private fun onRouteEstablished() {
        if (route == null) return
        cancelRouteRecovery()
        if (armed) {
            if (source == null) {
                cancelSourceRecovery()
                startCarLife(withInstrument = true, beforeConnect = { requestCarLifeLaunch() }, autoRecover = true)
            } else if (output == null) {
                maybeStartOutputWhenSourceReady()
            }
        } else if (standby || (autoWait && !autoStartSuppressed)) {
            beginAutoProjection()
        }
    }

    private fun recoveryLog(message: String, force: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        if (!force && message == lastRecoveryLogMessage && now - lastRecoveryLogAt < 15_000) return
        lastRecoveryLogMessage = message
        lastRecoveryLogAt = now
        record(message)
    }

    private fun cancelRouteRecovery(resetAttempt: Boolean = true) {
        routeRetryTask?.let(main::removeCallbacks)
        routeRetryTask = null
        if (resetAttempt) routeRetryAttempt = 0
    }

    private fun cancelOutputRecovery(resetAttempt: Boolean = true) {
        outputRetryTask?.let(main::removeCallbacks)
        outputRetryTask = null
        if (resetAttempt) outputRetryAttempt = 0
    }

    private fun cancelSourceRecovery(resetAttempt: Boolean = true) {
        sourceRetryTask?.let(main::removeCallbacks)
        sourceRetryTask = null
        if (resetAttempt) sourceRetryAttempt = 0
    }

    private fun cancelAllRecovery() {
        cancelRouteRecovery()
        cancelOutputRecovery()
        cancelSourceRecovery()
    }

    private fun scheduleRouteRecovery(reason: String) {
        if (!hasIntent() || route != null) return
        if (routeRetryTask != null) return
        val delay = ReconnectPolicy.routeDelayMs(routeRetryAttempt)
        routeRetryAttempt++
        recoveryLog(
            (if (armed) "等待仪表恢复" else "等待仪表连接") +
                "：${delay / 1000} 秒后重试（$reason）",
        )
        val task = Runnable {
            routeRetryTask = null
            if (hasIntent() && route == null) attemptRouteRecovery()
        }
        routeRetryTask = task
        main.postDelayed(task, delay)
    }

    private fun triggerRouteRecoveryNow() {
        if (!hasIntent() || route != null || state.value.connecting) return
        routeRetryTask?.let(main::removeCallbacks)
        routeRetryTask = null
        if (routeProbeInFlight) {
            routeProbePending = true
            return
        }
        if (p2pActive) return
        attemptRouteRecovery()
    }

    private fun attemptRouteRecovery() {
        if (!hasIntent() || route != null) return
        val last = settings.getString("last_route", "hotspot") ?: "hotspot"
        if (last == "p2p") attemptP2pRecovery() else attemptHotspotRecovery()
    }

    private fun updateWaitingState(text: String) {
        mutableState.update {
            it.copy(
                connecting = false,
                wifiReady = route != null,
                dashboardReachable = state.value.instrumentReady,
                instrumentReady = state.value.instrumentReady,
                connection = text,
                output = if (armed && output == null) "等待仪表恢复" else it.output,
            )
        }
    }

    private fun attemptP2pRecovery() {
        if (!hasIntent() || route != null) return
        val target = rememberedP2pTarget()
        if (target == null) {
            recoveryLog("没有记住的 P2P 仪表，改为等待仪表热点")
            attemptHotspotRecovery()
            return
        }
        if (!hasP2pPermission()) {
            recoveryLog("缺少附近设备/定位权限，无法自动重连 P2P 仪表")
            scheduleRouteRecovery("缺少 P2P 权限")
            return
        }
        if (p2pActive || state.value.connecting) return
        ensureForeground()
        updateForegroundText(if (armed) "等待仪表恢复（自动重连中）" else "等待仪表连接（自动投屏）")
        p2pActive = true
        mutableState.update {
            it.copy(
                connecting = true,
                wifiReady = false,
                dashboardReachable = false,
                instrumentReady = false,
                routeMode = RouteMode.NONE,
                p2pTargetName = "",
                connection = if (armed) "等待仪表恢复 · 正在重连 P2P…" else "等待仪表连接 · 正在查找 P2P 仪表…",
                output = if (armed && output == null) "等待连接仪表" else it.output,
            )
        }
        recoveryLog((if (armed) "正在自动重连 P2P 仪表 " else "自动待命：正在查找 P2P 仪表 ") + target.name())
        p2p.connect(target, true)
    }

    private fun attemptHotspotRecovery() {
        if (!hasIntent() || route != null || state.value.connecting) return
        if (routeProbeInFlight) {
            routeProbePending = true
            return
        }
        routeProbeInFlight = true
        runCatching { receiver.execute {
            val result = runCatching {
                val candidate = WifiRoute.current(this@ProjectionService)
                val ssid = NetworkStatus.connectedSsid(this@ProjectionService)
                val saved = rememberedHotspotSsid()
                if (saved.isNotBlank() && ssid.isNotBlank() && !saved.equals(ssid, ignoreCase = true)) {
                    error("当前 Wi-Fi 不是上次的仪表热点")
                }
                val next = applyDashIp(candidate)
                val host = next.remote().hostAddress ?: error("读不到仪表地址")
                if (!CarLifeAddresses.portOpen(host, 10930, 700)) error("等待仪表 10930 就绪")
                next to ssid
            }
            main.post {
                routeProbeInFlight = false
                if (routeProbePending) {
                    routeProbePending = false
                    if (route == null && hasIntent()) triggerRouteRecoveryNow()
                    return@post
                }
                if (!hasIntent() || route != null) return@post
                val pair = result.getOrNull()
                if (pair != null) {
                    adoptHotspotRoute(pair.first, pair.second)
                    return@post
                }
                val why = result.exceptionOrNull()?.message ?: "等待仪表 Wi-Fi"
                if (connectSavedHotspotIfNeeded()) {
                    mutableState.update { it.copy(connection = "正在重连上次仪表热点…") }
                    return@post
                }
                updateWaitingState(if (armed) "等待仪表恢复…" else "等待仪表连接…")
                recoveryLog((if (armed) "等待仪表恢复" else "等待仪表连接") + "（$why）")
                scheduleRouteRecovery(why)
            }
        } }.onFailure { failure ->
            routeProbeInFlight = false
            if (hasIntent()) {
                scheduleRouteRecovery(failure.message ?: "热点探测失败")
            }
        }
    }

    /** armed 状态下如果热点凭据还在且系统没自动回连，则重发 WifiNetworkSpecifier 请求。 */
    private fun connectSavedHotspotIfNeeded(): Boolean {
        if (!armed) return false
        if (WifiConnector.isActive()) return false
        val saved = rememberedHotspotSsid()
        if (saved.isBlank() || !WifiConnector.hasRemembered(this)) return false
        val current = NetworkStatus.connectedSsid(this)
        if (current.isNotBlank() && current.equals(saved, ignoreCase = true)) return false
        val now = SystemClock.elapsedRealtime()
        if (savedHotspotAttempts >= 2 && now - lastSavedHotspotAttemptAt < 300_000) return false
        if (lastSavedHotspotAttemptAt != 0L && now - lastSavedHotspotAttemptAt < 60_000) return false
        savedHotspotAttempts++
        lastSavedHotspotAttemptAt = now
        val generation = ++wifiGeneration
        recoveryLog("正在自动重连上次仪表热点 $saved…", force = true)
        val started = WifiConnector.connectStored(
            this,
            onReady = { network ->
                main.post {
                    if (generation != wifiGeneration) return@post
                    runCatching { applyDashIp(WifiRoute.from(this, network)) }
                        .onSuccess { adoptHotspotRoute(it, saved, "热点自动重连") }
                        .onFailure { failure ->
                            val reason = "连接后读不到 IPv4：" + (failure.message ?: "未知原因")
                            mutableState.update { it.copy(connecting = false, connection = reason) }
                            record("[热点] 路由失败：" + (failure.message ?: failure.javaClass.simpleName))
                            if (hasIntent()) scheduleRouteRecovery(reason)
                        }
                }
            },
            lostNetwork = { network ->
                main.post {
                    if (generation == wifiGeneration && (route == null || route?.network() == network)) {
                        onRouteLost("仪表 Wi-Fi 已断开")
                    }
                }
            },
            onFailure = { reason ->
                main.post {
                    if (generation != wifiGeneration) return@post
                    mutableState.update { it.copy(connecting = false, connection = reason) }
                    recoveryLog("重连仪表热点失败：$reason")
                    if (hasIntent()) scheduleRouteRecovery(reason)
                }
            },
        )
        if (!started) return false
        mutableState.update { it.copy(connecting = true, connection = "正在重连上次仪表热点…") }
        return true
    }

    // ------------------------------------------------------------ 仪表路由

    /**
     * 本田仪表自己开热点、手机加入，所以不需要扫描：直接取当前 Wi-Fi 的本机 IPv4 与网关（.1）。
     * 对应 iOS 端 PxcConnection.gateway(for:)。
     */
    /** 切换路由前安静清理旧 P2P 状态，不触发自动恢复。 */
    private fun detachP2pForSwitch() {
        ignoreP2pCallbacks = true
        val hadP2p = p2pActive || routeMode == RouteMode.P2P
        p2pActive = false
        if (routeMode == RouteMode.P2P) {
            route = null
            routeMode = RouteMode.NONE
        }
        if (hadP2p && ::p2p.isInitialized) runCatching { p2p.disconnect() }
        ignoreP2pCallbacks = false
    }

    private fun adoptHotspotRoute(next: Route, ssid: String, logPrefix: String = "") {
        cancelRouteRecovery()
        cancelOutputRecovery()
        if (routeMode == RouteMode.P2P || p2pActive) detachP2pForSwitch()
        if (output != null) stopOutput("正在重新连接仪表…")
        route = next
        routeMode = RouteMode.HOTSPOT
        p2pActive = false
        savedHotspotAttempts = 0
        lastSavedHotspotAttemptAt = 0L
        val editor = settings.edit().putString("last_route", "hotspot").putBoolean(KEY_HAS_DASHBOARD, true)
        if (ssid.isNotBlank()) editor.putString("dash_ssid", ssid)
        editor.apply()
        mutableState.update {
            it.copy(
                connecting = false,
                wifiReady = true,
                wifiName = ssid.ifBlank { it.wifiName },
                routeMode = RouteMode.HOTSPOT,
                p2pTargetName = "",
                dashboardReachable = false,
                instrumentReady = false,
                connection = "Wi-Fi 路由已准备，尚未验证仪表",
                output = if (hasIntent() && output == null) "等待连接仪表" else it.output,
            )
        }
        record(if (logPrefix.isBlank()) "仪表路由：$next" else "$logPrefix 仪表路由：$next")
        onRouteEstablished()
        refreshDashboardReachability()
    }

    internal fun connectWifi() {
        if (state.value.connecting) return
        if (routeMode == RouteMode.P2P || p2pActive) detachP2pForSwitch()
        settings.edit().putString("last_route", "hotspot").apply()
        record(WifiRoute.describe(this))
        mutableState.update { it.copy(connecting = true, connection = "正在读取当前 Wi-Fi…") }
        runCatching { WifiRoute.current(this) }
            .onSuccess { base ->
                val next = applyDashIp(base)
                if (next == route && routeMode == RouteMode.HOTSPOT) {
                    mutableState.update { it.copy(connecting = false, wifiReady = true) }
                    onRouteEstablished()
                    refreshDashboardReachability()
                    return@onSuccess
                }
                wifiGeneration++
                WifiConnector.disconnect()
                val ssid = NetworkStatus.connectedSsid(this)
                if (ssid.isBlank()) settings.edit().remove("dash_ssid").apply()
                adoptHotspotRoute(next, ssid)
            }
            .onFailure { failure ->
                val message = failure.message ?: "无法使用当前 Wi-Fi"
                record(message)
                mutableState.update {
                    it.copy(
                        connecting = false,
                        wifiReady = false,
                        dashboardReachable = false,
                        connection = message,
                    )
                }
                if (hasIntent()) scheduleRouteRecovery(message)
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
        cancelRouteRecovery()
        cancelOutputRecovery()
        if (routeMode == RouteMode.HOTSPOT) {
            wifiGeneration++
            WifiConnector.disconnect()
        }
        if (output != null) stopOutput("正在切换 P2P 仪表…")
        route = null
        routeMode = RouteMode.NONE
        settings.edit().putString("last_route", "p2p")
            .putString("p2p_name", target.name())
            .putString("p2p_mac", target.mac())
            .putBoolean(KEY_HAS_DASHBOARD, true)
            .apply()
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
                output = if (hasIntent() && output == null) "等待连接仪表" else it.output,
            )
        }
        p2p.connect(target, false)
    }

    private fun onP2pRoute(target: Target?, next: Route?) {
        if (ignoreP2pCallbacks) return
        p2pActive = false
        if (next == null) {
            if (routeMode != RouteMode.P2P && route == null) {
                if (!hasIntent()) releaseForegroundIfIdle()
                return
            }
            onRouteLost("P2P 链路已断开", fromP2pCallback = true)
            return
        }
        cancelRouteRecovery()
        cancelOutputRecovery()
        if (routeMode == RouteMode.HOTSPOT) {
            wifiGeneration++
            WifiConnector.disconnect()
        }
        if (output != null) stopOutput("正在切换仪表路由…")
        route = next
        routeMode = RouteMode.P2P
        p2pActive = true
        val name = target?.name().orEmpty()
        val editor = settings.edit().putString("last_route", "p2p").putBoolean(KEY_HAS_DASHBOARD, true)
        if (target != null) {
            editor.putString("p2p_name", target.name()).putString("p2p_mac", target.mac())
        }
        editor.apply()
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
                output = if (hasIntent() && output == null) "等待连接仪表" else it.output,
            )
        }
        record("P2P 路由：$next")
        onRouteEstablished()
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

    /** 进入 WiFi 页时触发上次 P2P 仪表连接；自动待命/恢复时立即触发一次恢复探测。 */
    internal fun reconnectRememberedP2p(): Boolean {
        if (route != null || state.value.connecting || p2pActive) return false
        val target = rememberedP2pTarget() ?: return false
        if (!hasP2pPermission()) return false
        if (hasIntent()) {
            triggerRouteRecoveryNow()
            return true
        }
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
        cancelRouteRecovery()
        mutableState.update { it.copy(dashIp = ip, wifiReady = route != null, dashboardReachable = false, instrumentReady = false,
            connection = if (route != null) "Wi-Fi 路由已准备，尚未验证仪表" else "仪表未连接") }
        record(if (ip.isBlank()) "仪表 IP：自动（网关）" else "仪表 IP：$ip")
        refreshDashboardReachability()
        if (route == null && hasIntent()) triggerRouteRecoveryNow()
    }

    /**
     * 扫码连仪表热点：把手机连上这个 Wi-Fi，并记住凭据/提交系统热点建议。
     * 如果已开启自动投屏或正在投屏恢复，连上后会按当前意图自动开始投屏。
     */
    internal fun connectScanned(wifi: QrWifi.Wifi) {
        record("[QR] 扫码：" + wifi.ssid + "（" + wifi.authLabel + "）")
        if (state.value.connecting) {
            record("[QR] 正在连接中，忽略重复扫码")
            return
        }
        val generation = ++wifiGeneration
        WifiConnector.disconnect()
        cancelRouteRecovery()
        cancelOutputRecovery()
        savedHotspotAttempts = 0
        lastSavedHotspotAttemptAt = 0L
        settings.edit().putString("last_route", "hotspot").apply()
        if (routeMode == RouteMode.P2P || p2pActive) detachP2pForSwitch()
        if (output != null) stopOutput("正在切换仪表路由…")
        route = null
        routeMode = RouteMode.NONE
        mutableState.update {
            it.copy(
                connecting = true,
                wifiReady = false,
                dashboardReachable = false,
                instrumentReady = false,
                routeMode = RouteMode.NONE,
                p2pTargetName = "",
                connection = "正在连接 " + wifi.ssid + "…",
                output = if (hasIntent() && output == null) "等待连接仪表" else it.output,
            )
        }
        startWifiRequest(wifi, generation, "QR", remember = true)
    }

    private fun startWifiRequest(
        wifi: QrWifi.Wifi,
        generation: Long,
        tag: String,
        remember: Boolean,
    ) {
        var rememberedOnce = false
        val started = WifiConnector.connect(
            this, wifi,
            onReady = { network ->
                main.post {
                    if (generation != wifiGeneration) return@post
                    runCatching { applyDashIp(WifiRoute.from(this, network)) }
                        .onSuccess { next ->
                            if (remember && !rememberedOnce) {
                                rememberedOnce = true
                                record("[$tag] " + WifiConnector.rememberAndSuggest(this, wifi))
                            }
                            adoptHotspotRoute(next, wifi.ssid, "[$tag]")
                        }
                        .onFailure { failure ->
                            val reason = "连接后读不到 IPv4：" + (failure.message ?: "未知原因")
                            mutableState.update {
                                it.copy(connecting = false, wifiReady = false, connection = reason)
                            }
                            record("[$tag] 路由失败：" + (failure.message ?: failure.javaClass.simpleName))
                            if (hasIntent()) scheduleRouteRecovery(reason)
                        }
                }
            },
            lostNetwork = { network -> main.post {
                if (generation == wifiGeneration && (route == null || route?.network() == network)) {
                    onRouteLost("仪表 Wi-Fi 已断开")
                }
            } },
            onFailure = { reason ->
                main.post {
                    if (generation != wifiGeneration) return@post
                    mutableState.update { it.copy(connecting = false, wifiReady = false, connection = reason) }
                    record("[$tag] $reason")
                    if (hasIntent()) scheduleRouteRecovery(reason)
                }
            },
        )
        if (!started) mutableState.update { it.copy(connecting = false) }
    }

    /** 仪表路由丢失：有投屏意图就只关闭旧输出并等待自动恢复，不清理用户意图。 */
    private fun onRouteLost(reason: String, fromP2pCallback: Boolean = false) {
        val wasP2p = fromP2pCallback || routeMode == RouteMode.P2P
        val hadRoute = route != null || routeMode != RouteMode.NONE || output != null
        cancelOutputRecovery()
        cancelRouteRecovery()
        val session = output
        if (session != null) {
            output = null
            session.stop()
            source?.enableInstrument(false)
        }
        if (wasP2p && !fromP2pCallback && ::p2p.isInitialized) detachP2pForSwitch()
        p2pActive = false
        route = null
        routeMode = RouteMode.NONE
        if (hasIntent()) {
            ensureForeground()
            updateForegroundText("等待仪表恢复（自动重连中）")
            mutableState.update {
                it.copy(
                    wifiReady = false,
                    dashboardReachable = false,
                    instrumentReady = false,
                    connecting = false,
                    routeMode = RouteMode.NONE,
                    p2pTargetName = "",
                    outputRunning = false,
                    output = "等待仪表恢复",
                    connection = "等待仪表恢复…",
                )
            }
            record("$reason · 保持自动恢复意图，等待仪表重新连接")
            scheduleRouteRecovery(reason)
        } else {
            mutableState.update {
                it.copy(
                    wifiReady = false,
                    dashboardReachable = false,
                    instrumentReady = false,
                    connecting = false,
                    routeMode = RouteMode.NONE,
                    p2pTargetName = "",
                    outputRunning = false,
                    output = if (hadRoute) "投屏已停止" else it.output,
                    connection = reason,
                )
            }
            if (WifiConnector.isActive()) {
                WifiConnector.disconnect()
            }
            record("$reason · 仪表已断开")
            releaseForegroundIfIdle()
        }
    }

    /** 界面「断开仪表」：主动停止投屏意图，之后车机再开机也不自动连。 */
    internal fun disconnect() {
        wifiGeneration++
        clearIntent()
        cancelAllRecovery()
        WifiConnector.disconnect()
        val session = output
        if (session != null) {
            output = null
            session.stop()
            source?.enableInstrument(false)
        }
        if (routeMode == RouteMode.P2P || p2pActive) detachP2pForSwitch()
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
                outputRunning = false,
            )
        }
        record("已断开仪表路由（已停止自动重连）")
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
        appendLine("自动恢复: " + when {
            armed -> "投屏中/等待仪表恢复"
            standby -> "自动待命等待仪表"
            else -> "关闭"
        } + " · 自动投屏=" + if (autoWait) "开" else "关" +
            " · 上次路由=" + (settings.getString("last_route", "hotspot") ?: "hotspot") +
            " · 记忆热点=" + rememberedHotspotSsid().ifBlank { "无" })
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

    internal fun startCarLife(
        withInstrument: Boolean = false,
        autoRecover: Boolean = false,
        beforeConnect: () -> Unit = {},
    ) {
        if (source != null) return
        if (withInstrument) arm()
        cancelSourceRecovery(resetAttempt = false)
        ensureForeground()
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
        session.attach(previewSurface)
        mutableState.update {
            it.copy(
                sessionId = it.sessionId + 1,
                sourceLinked = false,
                carLifeRunning = true,
                carLifeFirstFrame = false,
                fullAmapPending = false,
                source = "在车联 App 里进入「无线连接」…",
            )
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
        if (withInstrument || armed) prepareInstrument(autoRecover)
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

    /** 请求前台 Activity 拉起车联 App：Service 直接 startActivity 在 ColorOS/HyperOS 上会被后台弹出限制拦截。 */
    private fun requestCarLifeLaunch() {
        if (Build.VERSION.SDK_INT >= 29 && settings.getBoolean("full_amap", false)) {
            setFullAmapPending(true)
        }
        val next = state.value.carLifeLaunchRequest + 1
        mutableState.update { it.copy(carLifeLaunchRequest = next) }
        record("[SENDER] 请求前台拉起车联 App（第 $next 次）")
        updateForegroundText("等待进入车联 App 建立连接")
    }

    private fun maybeStartOutputWhenSourceReady() {
        if (!armed || route == null || output != null) return
        val current = source ?: return
        if (!current.hasPicture) return
        startOutput()
    }

    private fun prepareInstrument(autoRecover: Boolean = false) {
        if (route != null) {
            maybeStartOutputWhenSourceReady()
            return
        }
        if (!armed) return
        if (settings.getString("last_route", "hotspot") == "p2p" && rememberedP2pTarget() != null) {
            if (!hasP2pPermission()) {
                recoveryLog("缺少附近设备/定位权限，无法自动重连 P2P 仪表")
                scheduleRouteRecovery("缺少 P2P 权限")
                return
            }
            if (p2pActive || state.value.connecting) {
                record("CarLife 自动输出 · 等待 P2P 自动重连完成")
                return
            }
            attemptP2pRecovery()
            return
        }
        mutableState.update {
            it.copy(
                output = if (state.value.connecting) "等待连接仪表" else "正在连接仪表热点",
            )
        }
        if (autoRecover) {
            record("CarLife 自动输出 · 等待当前 Wi-Fi 上的仪表")
            cancelRouteRecovery()
            triggerRouteRecoveryNow()
        } else {
            record("CarLife 自动输出 · 使用当前 Wi-Fi 仪表热点")
            if (!state.value.connecting) connectWifi()
        }
    }

    /** 启动后一直没画面时，重建 CarLife 会话（由界面在重新拉起车联后调用）。 */
    internal fun reconnectCarLife(beforeConnect: () -> Unit = {}) {
        val current = source
        if (current == null && !armed) return
        cancelSourceRecovery()
        if (current != null) {
            source = null
            stopOutput("正在重新连接 CarLife…")
            current.close()
            mutableState.update {
                it.copy(
                    sourceLinked = false,
                    carLifeRunning = false,
                    carLifeFirstFrame = false,
                    fullAmapPending = false,
                    source = "正在重新连接 CarLife…",
                )
            }
            record("正在重新连接 CarLife…")
        }
        startCarLife(withInstrument = armed, beforeConnect = beforeConnect)
    }

    /** 用户主动「停止投屏」：清除自动恢复意图，之后再连上车机也不自动恢复。 */
    internal fun stopCarLife() {
        clearIntent()
        cancelAllRecovery()
        val current = source
        source = null
        if (output != null) stopOutput("投屏已停止")
        if (current != null) {
            current.close()
            mutableState.update {
                it.copy(
                    sourceLinked = false,
                    carLifeRunning = false,
                    carLifeFirstFrame = false,
                    fullAmapPending = false,
                    source = "CarLife 已停止",
                    output = "投屏已停止",
                )
            }
            record("CarLife 已停止（已停止自动重连）")
        } else {
            mutableState.update { it.copy(output = "投屏已停止") }
            record("已停止投屏（已停止自动重连）")
        }
        releaseForegroundIfIdle()
    }

    private fun finishSource(session: CarLifeEngine, message: String) {
        if (source !== session) return
        source = null
        val shouldRecover = armed
        val active = output
        if (active != null) {
            output = null
            active.stop()
            mutableState.update { it.copy(outputRunning = false, instrumentReady = false) }
        } else {
            mutableState.update { it.copy(outputRunning = false, instrumentReady = false) }
        }
        session.close()
        mutableState.update {
            it.copy(
                sourceLinked = false,
                carLifeRunning = false,
                carLifeFirstFrame = false,
                fullAmapPending = false,
                source = message,
            )
        }
        record(message)
        if (shouldRecover) {
            ensureForeground()
            if (route == null) {
                updateForegroundText("等待仪表恢复（自动重连中）")
                mutableState.update {
                    it.copy(
                        output = "等待仪表恢复",
                        connection = "等待仪表恢复…",
                    )
                }
                scheduleRouteRecovery(message)
            } else {
                updateForegroundText("等待 CarLife 重建…")
                mutableState.update {
                    it.copy(
                        output = "等待 CarLife 重建…",
                        connection = "等待 CarLife 重建…",
                    )
                }
                scheduleSourceRecovery(message)
            }
        } else {
            mutableState.update { it.copy(output = "投屏已停止") }
            releaseForegroundIfIdle()
        }
    }

    private fun scheduleSourceRecovery(reason: String) {
        if (!armed || source != null) return
        if (sourceRetryTask != null) return
        val delay = ReconnectPolicy.sourceDelayMs(sourceRetryAttempt)
        sourceRetryAttempt++
        recoveryLog("CarLife 源已断开，${delay / 1000} 秒后自动重建（$reason）")
        val task = Runnable {
            sourceRetryTask = null
            if (!armed || source != null) return@Runnable
            if (route == null) {
                mutableState.update {
                    it.copy(output = "等待仪表恢复", connection = "等待仪表恢复…")
                }
                scheduleRouteRecovery("等待仪表恢复后重建 CarLife")
                return@Runnable
            }
            startCarLife(withInstrument = true, beforeConnect = { requestCarLifeLaunch() }, autoRecover = true)
        }
        sourceRetryTask = task
        main.postDelayed(task, delay)
    }

    // ------------------------------------------------------------ 投屏

    internal fun startOutput() {
        val target = route ?: return
        val currentSource = source ?: return
        if (output != null || !currentSource.hasPicture) return
        if (!armed) arm()
        cancelOutputRecovery()
        ensureForeground()
        acquireLinkLocks()
        updateForegroundText("投屏会话运行中")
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
                    val reason = failed ?: "仪表投屏会话已结束"
                    stopOutput(reason)
                    if (armed) {
                        if (route == null) scheduleRouteRecovery(reason)
                        else scheduleOutputRecovery(reason)
                    }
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
                    outputRetryAttempt = 0
                    routeRetryAttempt = 0
                    sourceRetryAttempt = 0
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

    private fun scheduleOutputRecovery(reason: String) {
        if (!armed || output != null) return
        if (route == null) {
            scheduleRouteRecovery(reason)
            return
        }
        if (outputRetryTask != null) return
        val delay = ReconnectPolicy.outputDelayMs(outputRetryAttempt)
        outputRetryAttempt++
        recoveryLog("投屏会话中断，${delay / 1000} 秒后自动重连（$reason）")
        val task = Runnable {
            outputRetryTask = null
            if (!armed || output != null || route == null) return@Runnable
            if (source == null) scheduleSourceRecovery("CarLife 源不可用")
            else maybeStartOutputWhenSourceReady()
        }
        outputRetryTask = task
        main.postDelayed(task, delay)
    }

    /** 用户主动「停止投屏」：只关输出，同时清除自动恢复意图；保留已启动的 CarLife 预览会话。 */
    internal fun pauseOutput() {
        clearIntent()
        cancelAllRecovery()
        stopOutput("投屏已停止")
        mutableState.update {
            it.copy(
                connection = if (route != null) it.connection else "仪表未连接",
            )
        }
        record("已停止投屏（已停止自动重连）")
        releaseForegroundIfIdle()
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
                    hasIntent() && route == null -> "等待仪表恢复…"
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
        if (wifiLock != null && wakeLock != null) return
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

    private fun buildNotification(text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 0, Intent(this, ProjectionService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_slideshow)
            .setContentTitle(Brand.NAME)
            .setContentText(Brand.TAGLINE + " · " + text)
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "停止", stop).build())
            .build()
    }

    private fun ensureForeground() {
        if (!foreground) {
            startService(Intent(this, ProjectionService::class.java))
            startForeground(1, buildNotification(notificationText))
            foreground = true
        }
        if (source != null || output != null || armed) acquireLinkLocks()
    }

    @SuppressLint("NotificationPermission")
    private fun updateForegroundText(text: String) {
        if (notificationText == text) return
        notificationText = text
        if (foreground) {
            runCatching {
                getSystemService(NotificationManager::class.java)?.notify(1, buildNotification(text))
            }
        }
    }

    private fun releaseForegroundIfIdle() {
        if (source == null && output == null && !armed && !standby) {
            if (foreground) {
                foreground = false
                releaseLinkLocks()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            } else if (wifiLock != null || wakeLock != null) {
                releaseLinkLocks()
            }
        }
    }

    private fun disarmAndStopAll() {
        disconnect()
        stopCarLife()
    }

    override fun onDestroy() {
        wifiGeneration++
        cancelAllRecovery()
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
                        sourceRetryAttempt = 0
                        mutableState.update { it.copy(carLifeFirstFrame = true) }
                        record("CarLife 已接收首个完整关键帧")
                        maybeStartOutputWhenSourceReady()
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
                if (armed && decoderRecoveries < 2) {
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
                        sourceRetryAttempt = 0
                        mutableState.update { it.copy(carLifeFirstFrame = true) }
                        record("CarOne 已接收首个完整关键帧")
                        maybeStartOutputWhenSourceReady()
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
                if (armed && decoderRecoveries < 2) {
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
        private const val KEY_ARMED = "auto_armed"
        private const val KEY_AUTO_WAIT = "auto_wait"
        private const val KEY_HAS_DASHBOARD = "has_dashboard"
    }
}
