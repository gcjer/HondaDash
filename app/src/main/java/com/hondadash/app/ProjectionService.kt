package com.hondadash.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.graphics.Bitmap
import android.os.Binder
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

internal data class ProjectionState(
    val source: String = "CarLife 未连接",
    val connection: String = "仪表未连接",
    val output: String = "投屏未开始",
    val connected: Boolean = false,
    val connecting: Boolean = false,
    val carLifeRunning: Boolean = false,
    /** 是否已经收到第一帧（用于「启动后一直没画面」时显示重连/提示）。 */
    val carLifeFirstFrame: Boolean = false,
    /** CarLife 画面（协商结果）。 */
    val width: Int = 480,
    val height: Int = 624,
    /** 仪表画布（回包尺寸，默认 480×624，出画后按学习结果更新）。 */
    val dashWidth: Int = 480,
    val dashHeight: Int = 624,
    val outputRunning: Boolean = false,
    val testPattern: Boolean = false,
    val fps: Int = 20,
    val learned: String = "",
    val scale: StreamProfile.Scale = StreamProfile.Scale.FIT,
    /** 向 CarLife 申请的分辨率：AUTO = 车机分辨率，其它为固定值。 */
    val carlifeCanvas: String = "AUTO",
    /** 最近一次协商结果，例如「768×432（请求 480×640 被忽略）」。 */
    val carLifeCanvasResult: String = "",
    /** 仪表 IP：空 = 自动（当前 Wi-Fi 网关）。 */
    val dashIp: String = "",
    /** CarLife 引擎：legacy = 现有 CarLifeLink；carone = 实验性 CarOne 七通道实现。 */
    val carLifeEngine: String = "legacy",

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
    private var source: CarLifeEngine? = null
    private var output: InstrumentOutput? = null
    private var foreground = false
    private var wifiLock: android.net.wifi.WifiManager.WifiLock? = null
    private var wakeLock: android.os.PowerManager.WakeLock? = null
    private var autoOutput = false
    private var reconnectAttempts = 0
    private var reconnectScheduled = false
    private val settings by lazy { getSharedPreferences("projection", MODE_PRIVATE) }

    override fun onCreate() {
        super.onCreate()
        mutableState.update {
            it.copy(
                fps = settings.getInt("fps", 20).takeIf { fps -> fps in listOf(20, 25, 30) } ?: 20,
                // 预览框和向 CarLife 申请的画布都用仪表的纵横比（本田常见 3:4 竖屏）
                width = HondaProfile.profile.width(),
                height = HondaProfile.profile.height(),
                dashWidth = HondaProfile.profile.width(),
                dashHeight = HondaProfile.profile.height(),
                learned = learnedLabel(),
                carlifeCanvas = settings.getString("carlife_canvas", "AUTO") ?: "AUTO",
                dashIp = settings.getString("dash_ip", "") ?: "",
                carLifeEngine = settings.getString("carlife_engine", "legacy") ?: "legacy",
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
        record(WifiRoute.describe(this))
        mutableState.update { it.copy(connecting = true, connection = "正在读取当前 Wi-Fi…") }
        runCatching { WifiRoute.current(this) }
            .onSuccess { base ->
                val next = applyDashIp(base)
                if (next == route) {
                    mutableState.update { it.copy(connecting = false, connected = true, connection = "已连接 " + next.name()) }
                    return@onSuccess
                }
                stopOutput()
                route = next
                record("仪表路由：" + next)
                mutableState.update {
                    it.copy(
                        connected = true,
                        connecting = false,
                        connection = "已连接 " + next.name(),
                        output = if (autoOutput) "等待连接仪表" else it.output,
                    )
                }
                if (autoOutput) startOutput(false)
            }
            .onFailure { failure ->
                record(failure.message ?: "无法使用当前 Wi-Fi")
                mutableState.update {
                    it.copy(connecting = false, connected = false, connection = failure.message ?: "无法使用当前 Wi-Fi")
                }
            }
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
        settings.edit().putString("dash_ip", ip).apply()
        route = null
        mutableState.update { it.copy(dashIp = ip, connected = false, connection = "仪表未连接") }
        record(if (ip.isBlank()) "仪表 IP：自动（网关）" else "仪表 IP：$ip")
    }

    /**
     * 扫码连仪表热点：连上后立刻起流。
     *
     * <p>顺序是「先连网 → 再起 CarLife → 再投屏」：CarLife 引擎在 `127.0.0.1` 上，与 Wi-Fi 无关；
     * 先拿到 [Route]，[prepareInstrument] 才能直接开投，不会回到「当前 Wi-Fi 当仪表」的猜测。
     */
    internal fun connectScanned(wifi: QrWifi.Wifi) {
        record("[QR] 扫码：" + wifi.ssid + "（" + wifi.authLabel + "）")
        if (state.value.connecting) {
            record("[QR] 正在连接中，忽略重复扫码")
            return
        }
        mutableState.update { it.copy(connecting = true, connection = "正在连接 " + wifi.ssid + "…") }
        val started = WifiConnector.connect(
            this, wifi,
            onReady = { network ->
                main.post {
                    runCatching { WifiRoute.from(this, network) }
                        .onSuccess { next ->
                            route = next
                            settings.edit().putString("dash_ssid", wifi.ssid).apply()
                            mutableState.update {
                                it.copy(connecting = false, connected = true, connection = "已连接 " + wifi.ssid)
                            }
                            record("[QR] 仪表路由：" + next)
                            reconnectAttempts = 0
                            if (output != null) stopOutput()
                            if (source == null) startCarLife(withInstrument = true)
                            else startOutput(false)
                        }
                        .onFailure { failure ->
                            mutableState.update {
                                it.copy(
                                    connecting = false,
                                    connected = false,
                                    connection = "连接后读不到 IPv4：" + (failure.message ?: "未知原因"),
                                )
                            }
                            record("[QR] 路由失败：" + (failure.message ?: failure.javaClass.simpleName))
                        }
                }
            },
            onFailure = { reason ->
                main.post {
                    mutableState.update { it.copy(connecting = false, connected = false, connection = reason) }
                    record("[QR] " + reason)
                }
            },
        )
        if (!started) mutableState.update { it.copy(connecting = false) }
    }

    internal fun disconnect() {
        stopOutput()
        route = null
        mutableState.update { it.copy(connected = false, connecting = false, connection = "仪表未连接", output = "投屏已停止") }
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

    internal fun selectCarLifeCanvas(value: String) {
        if (source != null || output != null) return
        settings.edit().putString("carlife_canvas", value).apply()
        mutableState.update { it.copy(carlifeCanvas = value) }
        record(
            if (value == "AUTO") "画面源分辨率：自动（请求车机分辨率）"
            else "画面源分辨率：固定 $value（仪表侧仍按车机分辨率输出）",
        )
    }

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

    internal fun clearLearned() {
        LearnedSizes.clear(this)
        mutableState.update {
            it.copy(learned = learnedLabel(),
                dashWidth = HondaProfile.profile.width(),
                dashHeight = HondaProfile.profile.height())
        }
        record("已清除仪表尺寸记忆，下次连接重新学习")
    }

    /** 清空日志：文件 + 内存列表 + 历史导出文件，全都清掉，然后留一条"已清空"。 */
    /**
     * 无需车机即可验证：带尺寸启动车联 App → 等端口就绪 → 协商一次画布，看回包是不是车机尺寸。
     * 用来判断「启动时携带尺寸」这条 Intent 路径有没有被 Car+ 接受。
     */
    internal fun testSourceResolution() {
        if (source != null) {
            record("请先停止 CarLife 会话再测试")
            return
        }
        val learned = LearnedSizes.lookup(this)
        val size = learned?.let { it.width to it.height }
            ?: (state.value.dashWidth to state.value.dashHeight)
        if (learned == null) {
            record("还没有车机尺寸，本次按兜底 " + size.first + "×" + size.second + " 测试（够用来验证启动参数是否生效）")
        }
        record("测试画面源分辨率" + (size?.let { "（目标 ${it.first}×${it.second}）" } ?: ""))
        receiver.execute {
            if (CarLifeProbe.open().size < CarLifeProbe.PORTS.size) {
                record("端口未就绪，带尺寸启动车联 App…")
                val launched = CarLifeSource.launchAny(applicationContext, size)
                record(if (!launched) "未检测到可启动的车联 App" else "已请求启动车联 App，等待端口…")
            }
            val open = waitForPorts(10, 800)
            record("CarLife 端口：" + CarLifeProbe.describe(open))
            if (open.size < CarLifeProbe.PORTS.size) {
                record("车联 App 还没开始监听：请手动打开它并进到「车机互联 / 无线连接」界面，再点一次")
                return@execute
            }
            CanvasNegotiation.probe(this, size) { line -> record(line) }
            record("测试结束：若上面回包等于目标尺寸，说明启动参数被接受；否则只能在该 App 设置里手填")
        }
    }

    /** 在同一个会话里把「尺寸 × DPI」组合试完，找 CarLife 真正接受的画布。 */
    internal fun probeCanvasNegotiation() {
        if (source != null) {
            record("请先停止 CarLife 会话再探测（会占用 CarLife 的连接）")
            return
        }
        record("开始协商画面源画布（需要车联 App 已在监听，约 30~60 秒）")
        receiver.execute {
            val dash = LearnedSizes.lookup(this)?.let { it.width to it.height }
            runCatching { CanvasNegotiation.probe(this, dash) { line -> record(line) } }
                .onFailure { record("画布协商失败：" + (it.message ?: it.javaClass.simpleName)) }
            record("画布协商结束")
        }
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
        appendLine("仪表路由: " + (active?.let { it.iface() + " " + it.local().hostAddress + " → " + it.remote().hostAddress } ?: "未连接")
            + " · " + current.connection)
        appendLine("投屏: " + current.output + " · 运行=" + current.outputRunning + " · 测试图=" + current.testPattern)
        appendLine("CarLife 端口: " + CarLifeProbe.describe() + " · 监听者=" + CarLifeProbe.ownerLabel(this@ProjectionService))
        appendLine("CarLife 发送端候选: " + CarLifeAddresses.candidates(this@ProjectionService).joinToString("、"))
        appendLine(CarLinkEcosystem.report(this@ProjectionService).prependIndent(""))
        appendLine("CarLife 组件: " + CarLifeSource.installed(this@ProjectionService)
            .joinToString("、") { it.title + "(" + it.packages.firstOrNull().orEmpty() + ")" }
            .ifBlank { "未检测到" })
    }

    /** 切换 CarLife 引擎（需要先停止会话）。 */
    internal fun selectCarLifeEngine(value: String) {
        if (source != null || output != null) return
        if (value != "legacy" && value != "carone") return
        mutableState.update { it.copy(carLifeEngine = value) }
        settings.edit().putString("carlife_engine", value).apply()
        record("CarLife 引擎：" + if (value == "carone") "CarOne（实验）" else "兼容（默认）")
    }

    internal fun selectFps(fps: Int) {
        if (source != null || output != null || fps !in listOf(20, 25, 30)) return
        mutableState.update { it.copy(fps = fps) }
        settings.edit().putInt("fps", fps).apply()
    }

    // ------------------------------------------------------------ CarLife

    /** 阻塞等待 CarLife 的 7 个端口就绪；返回最后一次探测结果。 */
    private fun waitForPorts(attempts: Int, intervalMs: Long): List<Int> {
        var open = CarLifeProbe.open()
        var waited = 0
        while (waited < attempts && open.size < CarLifeProbe.PORTS.size) {
            Thread.sleep(intervalMs)
            open = CarLifeProbe.open()
            waited += 1
        }
        return open
    }

    internal fun startCarLife(withInstrument: Boolean = false) {
        if (source != null) return
        if (state.value.testPattern) stopOutput()
        keepRunning()
        // 向 CarLife 申请「车机分辨率」：把它填进 Car+ → 智慧车载 → 自定义分辨率，
        // CarLife 就会按这个比例重排 UI。没有学习值时用预设兜底。
        val learned = LearnedSizes.lookup(this)
        val requested = settings.getString("carlife_canvas", "AUTO") ?: "AUTO"
        val canvasWidth: Int
        val canvasHeight: Int
        if (requested != "AUTO") {
            val parts = requested.split('x')
            canvasWidth = parts.getOrNull(0)?.toIntOrNull() ?: 848
            canvasHeight = parts.getOrNull(1)?.toIntOrNull() ?: 480
        } else {
            // 初始画布用 CarLife 的默认分辨率 768×432（实机 Car+ / CarLife 未指定时就是它）；
            // 连过仪表后 learned 会覆盖成车机尺寸。
            canvasWidth = (learned?.width ?: CARLIFE_DEFAULT_WIDTH) and 1.inv()
            canvasHeight = (learned?.height ?: CARLIFE_DEFAULT_HEIGHT) and 1.inv()
        }
        record("向画面源发送端申请画布 ${canvasWidth}×${canvasHeight}"
            + if (learned == null) "（CarLife 默认；连过仪表后自动换成车机尺寸）"
              else "（上次学习的车机尺寸）")
        val session: CarLifeEngine = if (state.value.carLifeEngine == "carone") {
            CarOneSession(canvasWidth, canvasHeight, canvasWidth, canvasHeight, state.value.fps)
        } else {
            CarLifeSession(canvasWidth, canvasHeight, canvasWidth, canvasHeight, state.value.fps)
        }
        source = session
        autoOutput = withInstrument
        session.attach(previewSurface)
        mutableState.update {
            it.copy(carLifeRunning = true, carLifeFirstFrame = false, source = "在车联 App 里进入「无线连接」…")
        }
        receiver.execute {
            // 车联 App 由前台页面拉起（Android 10+ 后台启动 Activity 会被拦）。
            // 这里不再自己轮询：CarLifeLink.connect 会重试 7 个端口，给用户留足手动打开车联的时间。
            record("[SENDER] 等待 " + (CarLifeSource.primary(this)?.title ?: "车联 App")
                + " 监听（最多 3 分钟，可手动打开）· 当前 " + CarLifeProbe.describe())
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
            startOutput(false)
            return
        }
        mutableState.update { it.copy(output = if (state.value.connecting) "等待连接仪表" else "正在连接仪表热点") }
        record("CarLife 自动输出 · 使用当前 Wi-Fi 仪表热点")
        if (!state.value.connecting) connectWifi()
    }

    /** 启动后一直没画面时，重建 CarLife 会话（由界面在重新拉起车联后调用）。 */
    internal fun reconnectCarLife() {
        val current = source ?: return
        finishSource(current, "正在重新连接 CarLife…")
        startCarLife(withInstrument = state.value.connected)
    }

    internal fun stopCarLife() {
        source?.let { finishSource(it, "CarLife 已停止") }
    }

    private fun finishSource(session: CarLifeEngine, message: String) {
        if (source !== session) return
        source = null
        autoOutput = false
        if (!state.value.testPattern) {
            stopOutput()
            mutableState.update { it.copy(output = "投屏已停止") }
        }
        session.close()
        mutableState.update { it.copy(carLifeRunning = false, carLifeFirstFrame = false, source = message) }
        record(message)
        releaseForegroundIfIdle()
    }

    // ------------------------------------------------------------ 投屏

    internal fun startOutput(testPattern: Boolean) {
        val target = route ?: return
        if ((!testPattern && source == null) || output != null) return
        keepRunning()
        lateinit var session: InstrumentOutput
        var failed: String? = null
        session = InstrumentOutput(
            this, target, profileFor(), if (testPattern) null else preview,
            onStatus = { status ->
                main.post {
                    if (output === session) mutableState.update { it.copy(output = status) }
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
                    mutableState.update { it.copy(dashWidth = width, dashHeight = height) }
                    LearnedSizes.remember(this, "", "", width, height)
                    mutableState.update { it.copy(learned = learnedLabel()) }
                    reconnectAttempts = 0
                    record("车机要求画布 " + width + "×" + height + "（已记住）")
                }
            },
            onLearned = { width, height, huid, name ->
                main.post {
                    LearnedSizes.remember(this, huid, name, width, height)
                    mutableState.update {
                        it.copy(learned = learnedLabel(), dashWidth = width, dashHeight = height)
                    }
                    record("已学习仪表尺寸：" + width + "×" + height + (if (name.isBlank()) "" else " · " + name))
                }
            },
        )
        output = session
        session.touchSink { action, x, y -> touch(action, x, y) }
        if (!testPattern) {
            source?.enableInstrument(true)
            record("画面：" + state.value.width + "×" + state.value.height + "（CarLife）→ 仪表 "
                + state.value.dashWidth + "×" + state.value.dashHeight
                + " · " + when (state.value.scale) {
                    StreamProfile.Scale.FIT -> "适应"
                    StreamProfile.Scale.CROP -> "铺满居中"
                    StreamProfile.Scale.CROP_RIGHT -> "铺满偏右"
                    StreamProfile.Scale.CROP_LEFT -> "铺满偏左"
                    else -> "其它"
                })
        }
        mutableState.update {
            it.copy(
                outputRunning = true,
                testPattern = testPattern,
                output = if (testPattern) "正在发送动态测试图" else "等待 CarLife 画面",
            )
        }
        sender.execute { session.run() }
    }

    /**
     * 链路被系统/仪表掐断后自动重连：CarLife 还活着、路由还在时最多重试 5 次，
     * 间隔 1/2/4/8/16 秒。用户主动停止（pauseOutput）不会触发。
     */
    private fun maybeReconnect(failed: String?) {
        if (failed == null || source == null || route == null) return
        if (reconnectAttempts >= 5 || reconnectScheduled) return
        reconnectAttempts++
        reconnectScheduled = true
        val delay = 1000L shl (reconnectAttempts - 1)
        record("链路中断，${delay / 1000} 秒后自动重连（第 ${reconnectAttempts}/5 次）")
        main.postDelayed({
            reconnectScheduled = false
            if (source != null && route != null && output == null) startOutput(false)
        }, delay)
    }

    internal fun pauseOutput() {
        reconnectAttempts = 0
        autoOutput = false
        stopOutput()
    }

    private fun stopOutput(message: String = "投屏已停止") {
        val session = output ?: return
        output = null
        session.stop()
        source?.enableInstrument(false)
        mutableState.update { it.copy(outputRunning = false, testPattern = false, output = message) }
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
        return session.touch(action, (x * width).toInt(), (y * height).toInt())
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
        WifiConnector.disconnect()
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
        fun touch(action: Int, x: Int, y: Int): Boolean
        fun close()
    }

    private inner class CarLifeSession(
        private val requestedWidth: Int,
        private val requestedHeight: Int,
        canvasWidth: Int,
        canvasHeight: Int,
        fps: Int,
    ) : CarLifeLink.Callback, H264Decoder.Listener, CarLifeEngine {
        val link = CarLifeLink(this, canvasWidth, canvasHeight, fps)
        private val surfaceDecoder = SurfaceAvcDecoder(main)
        private var instrumentDecoder: H264Decoder? = null
        private var instrumentWaitingForKey = false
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
        private var closed = false
        @Volatile override var hasPicture = false
            private set

        override val canvasWidth: Int get() = link.canvasWidth
        override val canvasHeight: Int get() = link.canvasHeight

        override fun start() {
            val host = CarLifeAddresses.probe(this@ProjectionService) ?: "127.0.0.1"
            link.setTarget(host)
            record("[CARLIFE] 发送端地址=" + host)
            link.connect(180_000)
        }

        override fun requestKeyframe() {
            if (!link.isClosed) link.requestKeyframe()
        }

        override fun touch(action: Int, x: Int, y: Int): Boolean = link.touch(action, x, y)

        override fun onState(message: String) = dispatch {
            mutableState.update { it.copy(source = message) }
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
            val accepted = width == requestedWidth && height == requestedHeight
            val result = if (accepted) {
                "已接受 " + width + "×" + height
            } else {
                width.toString() + "×" + height + "（请求 " + requestedWidth + "×" + requestedHeight + " 被忽略）"
            }
            dispatch { mutableState.update { it.copy(carLifeCanvasResult = result) } }
            val dash = LearnedSizes.lookup(this@ProjectionService)
            val mismatch = dash != null && (width != dash.width || height != dash.height)
            onState("画面源已协商 " + width + "×" + height + " · " + fps + " FPS，等待画面"
                + if (mismatch) "（与车机 " + dash.width + "×" + dash.height + " 不一致：去 Car+ → 智慧车载 → 自定义分辨率 填 "
                    + dash.width + "×" + dash.height + "，即可满屏无黑边）" else "")
        }

        @Synchronized
        override fun onVideoFrame(data: ByteArray, timestampSec: Long) {
            if (closed) return
            try {
                val bytes = Avc.annexB(data)
                lastPts = maxOf(lastPts + 1, SystemClock.elapsedRealtimeNanos() / 1000)
                received++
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
                surfaceDecoder.feed(bytes, key, sps, pps, lastPts, width, height)
                feedInstrument(bytes, key)
                report()
            } catch (error: Exception) {
                dispatch { finishSource(this, "CarLife 视频格式异常 · " + error.message) }
            }
        }

        override fun onClosed(reason: String) = dispatch { finishSource(this, reason) }
        override fun onDecoderReady(width: Int, height: Int) = Unit
        override fun onDecoderError(message: String) = dispatch {
            stopOutput("仪表转码失败 · " + message)
            record(message)
        }

        override fun onBitmap(bitmap: Bitmap) = preview.update(bitmap)
        override fun onFrameRendered(totalFrames: Long, luminance: Int) = Unit

        @Synchronized
        override fun attach(surface: Surface?) {
            if (!closed) surfaceDecoder.attach(surface)
        }

        override fun requestFrame() {
            requestKeyframe()
        }

        @Synchronized
        override fun enableInstrument(enabled: Boolean) {
            instrumentDecoder?.release()
            instrumentDecoder = if (enabled) H264Decoder(this) else null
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
            link.stop()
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
        private val requestedWidth: Int,
        private val requestedHeight: Int,
        private val requestedCanvasWidth: Int,
        private val requestedCanvasHeight: Int,
        private val fps: Int,
    ) : CarlifePlusLink.Listener, H264Decoder.Listener, CarLifeEngine {
        private val link = CarlifePlusLink()
        private val frames = AvcStream { annexB, ts, _ -> onAccessUnit(annexB, ts) }
        private val surfaceDecoder = SurfaceAvcDecoder(main)
        private var instrumentDecoder: H264Decoder? = null
        private var instrumentWaitingForKey = false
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
            val host = CarLifeAddresses.probe(this@ProjectionService) ?: "127.0.0.1"
            link.setTarget(host, 3000)
            record("[CARLIFE] 发送端地址=" + host)
            link.start()
        }

        override fun onFrame(frame: CarlifeFrame) {
            if (frame.channel == CarlifeChannel.VIDEO && frame.messageId == CarlifeChannel.MSG_VIDEO_CHUNK) {
                try {
                    frames.feed(frame.body, frame.timestamp)
                } catch (_: Exception) {
                    // 拼帧失败只丢这一块，下一块继续。
                }
            }
        }

        override fun onState(text: String, connected: Int, total: Int) {
            val message = "$text（$connected/$total）"
            if (message == lastState) return
            lastState = message
            dispatch {
                mutableState.update { it.copy(source = message) }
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

        override fun onRoundEnd(round: Int, why: String) = dispatch {
            record("[CarOne] 第 $round 轮结束：$why")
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

        override fun onDecoderError(message: String) = dispatch {
            stopOutput("仪表转码失败 · " + message)
            record(message)
        }

        override fun onBitmap(bitmap: Bitmap) = preview.update(bitmap)
        override fun onFrameRendered(totalFrames: Long, luminance: Int) = Unit

        @Synchronized
        override fun attach(surface: Surface?) {
            if (!closed) surfaceDecoder.attach(surface)
        }

        override fun requestFrame() {
            requestKeyframe()
        }

        override fun requestKeyframe() {
            if (link.isRunning()) link.resendEncoderSize()
        }

        @Synchronized
        override fun enableInstrument(enabled: Boolean) {
            instrumentDecoder?.release()
            instrumentDecoder = if (enabled) H264Decoder(this) else null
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
            link.stop()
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
