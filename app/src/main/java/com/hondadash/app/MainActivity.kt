package com.hondadash.app

import android.app.Activity
import android.app.ActivityManager
import android.app.ActivityOptions
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Bitmap
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.ViewConfiguration
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Share
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Color as UiColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import com.hondadash.app.ui.components.DashboardBackground
import com.hondadash.app.ui.components.DashboardPalette
import com.hondadash.app.ui.components.DashboardTab
import com.hondadash.app.ui.components.DashboardTabBar
import com.hondadash.app.ui.components.GlassCard
import com.hondadash.app.ui.screens.AboutScreen
import com.hondadash.app.ui.screens.DonationScreen
import com.hondadash.app.ui.screens.HomeScreen
import com.hondadash.app.ui.screens.LogsScreen
import com.hondadash.app.ui.screens.SettingsScreen
import com.hondadash.app.ui.screens.SourceChoice
import com.hondadash.app.ui.screens.VehiclePickerScreen
import com.hondadash.app.ui.screens.WifiScreen
import com.hondadash.app.ui.theme.HondaDashTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URLEncoder
import kotlin.math.abs

private const val SUMMARIZE_LIMIT = 220

class MainActivity : ComponentActivity() {
    private data class LaunchHint(
        val title: String,
        val message: String,
        val action: (() -> Unit)? = null,
        val actionLabel: String = "打开系统设置",
    )
    private var launchHint by mutableStateOf<LaunchHint?>(null)
    private var projection by mutableStateOf<ProjectionService?>(null)
    private var bound = false
    private var resumed by mutableStateOf(false)
    private var uiOpened = false
    private var handledCarLifeLaunch = 0L
    private val navigationPreferences by lazy { getSharedPreferences("projection", MODE_PRIVATE) }
    private var fullAmapEnabled by mutableStateOf(false)
    private var unrestricted by mutableStateOf(true)
    /** 同一时刻只观察一个启动请求；停止或换会话后旧观察任务退出。 */
    private var launchWatch: kotlinx.coroutines.Job? = null
    private val sourceLaunchGate = SourceLaunchGate()
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            val service = (binder as ProjectionService.LocalBinder).service
            projection = service
            if (resumed && !uiOpened) {
                uiOpened = true
                service.onUiOpened()
            }
        }

        override fun onServiceDisconnected(name: ComponentName) {
            projection = null
            uiOpened = false
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        fullAmapEnabled = Build.VERSION.SDK_INT >= 29 && navigationPreferences.getBoolean("full_amap", false)
        enableEdgeToEdge()
        bound = bindService(Intent(this, ProjectionService::class.java), connection, Context.BIND_AUTO_CREATE)
        setContent { HondaDashTheme { Interface() } }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        unrestricted = isUnrestricted()
        val service = projection
        if (service != null && !uiOpened) {
            uiOpened = true
            service.onUiOpened()
        }
    }

    override fun onPause() {
        resumed = false
        super.onPause()
    }

    override fun onDestroy() {
        uiOpened = false
        if (bound) unbindService(connection)
        super.onDestroy()
    }

    private enum class Page { HOME, WIFI, SETTINGS, VEHICLE, LOGS, ABOUT, DONATE }

    private data class Installing(
        val update: AndroidUpdates.Update,
        val percent: Int = -1,
        val error: String? = null,
        val file: java.io.File? = null,
    )

    private data class Detail(
        val title: String,
        val message: String,
        val update: AndroidUpdates.Update? = null,
        val url: String? = null,
        val updatePrompt: Boolean = false,
    )

    @Composable
    private fun Interface() {
        var page by rememberSaveable { mutableStateOf(Page.HOME) }
        var fullscreen by rememberSaveable { mutableStateOf(false) }
        var checking by remember { mutableStateOf(false) }
        var autoChecked by rememberSaveable { mutableStateOf(false) }
        var detail by remember { mutableStateOf<Detail?>(null) }
        var install by remember { mutableStateOf<Installing?>(null) }
        var ports by remember { mutableStateOf("—") }
        var probing by remember { mutableStateOf(false) }
        var qr by remember { mutableStateOf<QrWifi.Wifi?>(null) }
        var qrError by remember { mutableStateOf<String?>(null) }
        var pendingWifi by remember { mutableStateOf<QrWifi.Wifi?>(null) }
        var askedWifiNamePermission by rememberSaveable { mutableStateOf(false) }
        var diagnosing by remember { mutableStateOf(false) }
        var guide by remember { mutableStateOf<VendorGuide?>(null) }
        var pendingStart by remember { mutableStateOf<Boolean?>(null) }
        var editingArea by remember { mutableStateOf(false) }
        var sourceTick by remember { mutableStateOf(0) }
        var vehicle by remember { mutableStateOf(VehicleProfileStore.read(this@MainActivity)) }
        var vehicleReturnPage by remember { mutableStateOf(Page.HOME) }

        val wifiPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val wifi = pendingWifi
            pendingWifi = null
            if (!granted) {
                if (wifi != null) {
                    qrError = "连接仪表热点需要「附近设备」（Android 13+）或「位置」（Android 10–12）权限。\n" +
                        "请在系统设置 → 应用 → HondaDash → 权限 里允许后重试。"
                }
            } else if (wifi != null) {
                val target = projection
                if (target == null) qrError = "服务还没准备好，请稍后重试"
                else {
                    target.connectScanned(wifi)
                }
            } else {
                projection?.refreshDashboardReachability()
            }
        }
        val p2pPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                projection?.scanP2p()
            } else {
                projection?.record("扫描 P2P 需要「附近设备」（Android 13+）或「位置」权限，请授权后重试")
            }
        }
        fun scanP2p() {
            val permission = if (Build.VERSION.SDK_INT >= 33) android.Manifest.permission.NEARBY_WIFI_DEVICES
                else android.Manifest.permission.ACCESS_FINE_LOCATION
            if (androidx.core.content.ContextCompat.checkSelfPermission(this@MainActivity, permission)
                == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                projection?.scanP2p()
            } else {
                p2pPermission.launch(permission)
            }
        }

        fun diagnoseCarLife() {
            if (projection?.state?.value?.carLifeRunning == true) {
                launchHint = LaunchHint("车联诊断", "请先停止车联，再检测监听端口，避免探测连接干扰正在运行的会话。")
                return
            }
            if (diagnosing) return
            diagnosing = true
            lifecycleScope.launch {
                val open = withContext(Dispatchers.IO) { CarLifeProbe.open(this@MainActivity) }
                val owner = withContext(Dispatchers.IO) { CarLifeProbe.ownerLabel(this@MainActivity) }
                diagnosing = false
                val sender = CarLifeSource.primary(this@MainActivity)
                launchHint = LaunchHint(
                    "车联诊断",
                    buildString {
                        appendLine("端口：" + CarLifeProbe.describe(open))
                        appendLine("监听者：" + owner)
                        appendLine()
                        appendLine(
                            when {
                                open.size == CarLifeProbe.PORTS.size ->
                                    "✅ 7/7：这个车联 App 带 CarLife 内核，可以使用。"
                                open.isEmpty() ->
                                    "❌ 0/7：没有 CarLife 内核，或还没进入「无线连接」页。"
                                else ->
                                    "⚠️ 只开了 " + open.size + "/7：可能还在启动，或端口被别的 App 占用。"
                            },
                        )
                        appendLine()
                        appendLine("候选地址：" + CarLifeAddresses.candidates(this@MainActivity).joinToString("、"))
                        appendLine()
                        appendLine("当前来源：" + (sender?.title ?: "未检测到") + "。HiCar / 纯 ICCOA 不在此列，无法使用。")
                        appendLine()
                        append(CarLinkEcosystem.report(this@MainActivity))
                    },
                    if (projection != null) {
                        { projection?.let { openCarLife(this@MainActivity, it) } }
                    } else null,
                    actionLabel = "打开车联 App",
                )
            }
        }

        fun connectQr(wifi: QrWifi.Wifi) {
            val target = projection
            if (target == null) {
                qrError = "服务还没准备好，请稍后重试"
                return
            }
            if (!WifiConnector.hasPermission(this@MainActivity)) {
                val permission = WifiConnector.requiredPermission()
                if (permission == null) {
                    qrError = "Android 10 以下不能扫码直连，请先在系统 Wi-Fi 里加入 " + wifi.ssid
                } else {
                    pendingWifi = wifi
                    wifiPermission.launch(permission)
                }
                return
            }
            target.connectScanned(wifi)
        }

        val scanner = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
            val text = result.data?.getStringExtra(ScanActivity.EXTRA_TEXT)
            val parsed = QrWifi.parse(text)
            if (parsed == null) qrError = "这不是 Wi-Fi 二维码，或内容不完整。\n请对准仪表屏幕上显示 Wi-Fi 名称与密码的二维码。"
            else qr = parsed
        }
        fun scan() {
            runCatching { scanner.launch(Intent(this@MainActivity, ScanActivity::class.java)) }
                .onFailure { qrError = "打不开相机：" + (it.message ?: it.javaClass.simpleName) }
        }

        val service = projection
        val state = service?.state?.collectAsState()?.value ?: ProjectionState()

        // 服务请求拉起车联 App 时，由前台 Activity 调 startActivity（Service 直接启动会被 ColorOS/HyperOS 拦截）。
        LaunchedEffect(state.carLifeLaunchRequest, resumed, service) {
            if (service != null && resumed &&
                state.carLifeLaunchRequest > handledCarLifeLaunch &&
                state.carLifeRunning && !state.sourceLinked && !state.carLifeFirstFrame) {
                handledCarLifeLaunch = state.carLifeLaunchRequest
                if (fullAmapEnabled && CarLifeSource.primary(this@MainActivity)?.id == CarWithSender.id) {
                    warmUpAmapForXiaomi()
                }
                openCarLife(this@MainActivity, service, userInitiated = false, forceLaunch = true)
            }
        }

        // Android 13+ 不授权「附近设备」时，系统会把 SSID 隐藏成 <unknown ssid>。
        // 连上仪表 Wi-Fi 后申请一次，只影响名称显示，不阻塞投屏。
        LaunchedEffect(state.wifiReady, state.wifiName) {
            if (!state.wifiReady || state.wifiName.isNotBlank() || askedWifiNamePermission) return@LaunchedEffect
            val permission = WifiConnector.requiredPermission() ?: return@LaunchedEffect
            if (WifiConnector.hasPermission(this@MainActivity)) return@LaunchedEffect
            askedWifiNamePermission = true
            wifiPermission.launch(permission)
        }
        val idle = service != null && !state.carLifeRunning && !state.outputRunning && !state.connecting
        val installedSources = remember(sourceTick) { CarLifeSource.installed(this@MainActivity) }
        val primarySource = remember(sourceTick) { CarLifeSource.primary(this@MainActivity) }
        val sourceLabel = remember(sourceTick) { CarLifeSource.describe(this@MainActivity) }
        val sourceChoices = remember(installedSources) {
            installedSources.map { SourceChoice(it.id, it.title) }
        }
        val networkWarning = if (state.wifiReady && state.routeMode == RouteMode.HOTSPOT && !state.dashboardReachable) {
            NetworkStatus.carWifiWarning(this@MainActivity)
        } else null

        fun showInstallHelp() {
            val incompatible = CarLinkEcosystem.detected(this@MainActivity).filter { !it.usable }
            detail = Detail(
                if (incompatible.isEmpty()) "未检测到车联 App" else "车联 App 协议不兼容",
                buildString {
                    if (incompatible.isNotEmpty()) {
                        appendLine("检测到：" + incompatible.joinToString("、") { it.title })
                        appendLine("这类车联走 " + incompatible.first().kind.title + "，协议闭源。")
                        appendLine("但它可能同时内置 CarLife 内核（OPPO Car+、小米 CarWith 就带）：" +
                            "打开它进「车机互联」，再到诊断里看「CarLife 端口」是否 7/7 即可判断。")
                        appendLine()
                    }
                    appendLine("本应用需要手机上有 CarLife 手机端（HU 侧协议才能对接）：")
                    appendLine("• OPPO / 一加：系统自带「智慧车载」（Car+ 车联）")
                    appendLine("• 其它机型：安装「百度 CarLife」，打开后进入「车机互联」")
                    appendLine()
                    append("装好后回到本页，标题处会显示「自动 · 百度 CarLife」。")
                },
                url = CarLifeSource.INSTALL_URL,
            )
        }

        LaunchedEffect(resumed, state.carLifeFirstFrame, state.fullAmapPending) {
            if (resumed && state.carLifeFirstFrame && state.fullAmapPending && service != null) {
                // 车联宿主可能在首帧后仍把默认导航切到前面，等 2.5 秒再切手机版高德。
                delay(2_500)
                openFullAmap(service, state.width, state.height)
                service.setFullAmapPending(false)
            }
        }

        fun startFromUi() {
            val target = service ?: return
            if (state.waitingForDashboard && !state.armed && !state.carLifeRunning) {
                target.disconnect()
                return
            }
            if (state.carLifeRunning || state.armed) {
                target.stopCarLife()
                return
            }
            val sender = CarLifeSource.primary(this@MainActivity)
            if (sender != null && shouldShowGuide(sender)) {
                pendingStart = true
                guide = VendorGuides.forSender(sender)
            } else {
                startLocalCarLife(target, true) { openCarLife(this@MainActivity, target, userInitiated = false) }
            }
        }

        fun probePorts() {
            if (projection?.state?.value?.carLifeRunning == true) return
            if (probing) return
            probing = true
            lifecycleScope.launch {
                val open = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { CarLifeProbe.open(this@MainActivity) }
                val owner = CarLifeProbe.ownerLabel(this@MainActivity)
                ports = "${open.size}/${CarLifeProbe.PORTS.size} · " + if (open.isEmpty()) "无监听" else owner
                service?.record("CarLife 端口：" + CarLifeProbe.describe(open) + " · 监听者=" + owner)
                if (open.isEmpty()) service?.record("7 个端口都没在监听：先在车联 App 里进到 CarLife 界面再探")
                probing = false
            }
        }

        fun check(manual: Boolean) {
            if (checking) return
            checking = true
            lifecycleScope.launch {
                try {
                    val update = AndroidUpdates.inspect(this@MainActivity)
                    AndroidUpdates.markChecked(this@MainActivity, true)
                    val current = projection?.state?.value
                    val stillIdle = current != null && !current.carLifeRunning && !current.outputRunning && !current.connecting
                    val newVersion = update != null &&
                        update.build > BuildConfig.VERSION_CODE &&
                        update.minSdk <= Build.VERSION.SDK_INT
                    val ignored = update != null && AndroidUpdates.isIgnored(this@MainActivity, update)
                    if (manual || (resumed && stillIdle && newVersion && !ignored)) {
                        val title = when {
                            update == null -> "尚无 Android 发布"
                            update.build <= BuildConfig.VERSION_CODE -> "已是最新版本"
                            update.minSdk > Build.VERSION.SDK_INT -> "发现更新 · 系统版本不兼容"
                            else -> "发现新版本"
                        }
                        detail = Detail(
                            title,
                            update?.notes.orEmpty().ifBlank {
                                if (update == null) "公开发布后，可在这里查看版本与下载入口。" else update.release.name
                            },
                            update,
                            updatePrompt = newVersion,
                        )
                    }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    AndroidUpdates.markChecked(this@MainActivity, false)
                    if (manual) detail = Detail("检查更新失败", failure.message ?: "请稍后重试")
                } finally {
                    checking = false
                }
            }
        }

        fun startDownload(update: AndroidUpdates.Update) {
            install = Installing(update)
            lifecycleScope.launch {
                try {
                    val file = UpdateInstaller.download(this@MainActivity, update) { percent ->
                        install = install?.copy(percent = percent)
                    }
                    install = install?.copy(percent = 100, file = file)
                    if (UpdateInstaller.canInstall(this@MainActivity)) {
                        UpdateInstaller.install(this@MainActivity, file)
                        install = null
                    } else {
                        UpdateInstaller.requestInstallPermission(this@MainActivity)
                    }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    install = install?.copy(error = failure.message ?: "下载失败")
                }
            }
        }

        LaunchedEffect(page) {
            if (page == Page.SETTINGS && ports == "—") probePorts()
        }
        LaunchedEffect(resumed, idle, page) {
            // 每次真正打开 App（不是切页面/转屏）检查一次；失败不反复打扰。
            if (resumed && idle && page == Page.HOME && !autoChecked) {
                autoChecked = true
                delay(1_500)
                check(false)
            }
        }

        fun parent(target: Page): Page? = when (target) {
            Page.HOME -> null
            Page.WIFI, Page.SETTINGS -> Page.HOME
            Page.VEHICLE -> vehicleReturnPage
            Page.LOGS, Page.ABOUT -> Page.SETTINGS
            Page.DONATE -> Page.ABOUT
        }
        fun back() {
            if (fullscreen) {
                fullscreen = false
            } else {
                parent(page)?.let { page = it }
            }
        }
        BackHandler(enabled = fullscreen || page != Page.HOME) { back() }
        val hasModal = detail != null || install != null || qr != null || qrError != null ||
            launchHint != null || guide != null
        val previewVisible = fullscreen ||
            (page == Page.HOME && service != null && state.carLifeRunning && state.carLifeFirstFrame)
        val preserveVirtualIme = previewVisible && fullAmapEnabled && !hasModal
        val previewFocusFlag = if (fullscreen) WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            else WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM
        DisposableEffect(preserveVirtualIme, previewFocusFlag) {
            if (preserveVirtualIme) window.addFlags(previewFocusFlag)
            onDispose {
                if (preserveVirtualIme) window.clearFlags(previewFocusFlag)
            }
        }

        // 第二次进入 WiFi 页时自动重连上次 P2P 仪表，无需再手动扫描选择。
        LaunchedEffect(page, service) {
            if (page == Page.WIFI && service != null && !state.connecting && !state.wifiReady) {
                service.reconnectRememberedP2p()
            }
        }

        // 首页 / WiFi 页定时探测仪表 10930，绿点代表端口真的可达。
        LaunchedEffect(page, service, state.instrumentReady) {
            if (service == null || (page != Page.HOME && page != Page.WIFI) || state.instrumentReady) return@LaunchedEffect
            while (true) {
                service.refreshDashboardReachability()
                delay(5_000)
            }
        }

        // 全屏时隐藏状态栏/导航栏，退出时恢复
        LaunchedEffect(fullscreen) {
            val controller = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
            if (fullscreen) {
                controller.systemBarsBehavior =
                    androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            } else {
                controller.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            }
        }

        if (fullscreen && service != null) {
            // 等比放进可用区域：横竖屏都不会溢出，多出来的地方是黑边
            BoxWithConstraints(Modifier.fillMaxSize().background(UiColor(0xFF06070A))) {
                val ratio = state.width.toFloat() / state.height.coerceAtLeast(1)
                val width = androidx.compose.ui.unit.min(maxWidth, maxHeight * ratio)
                Box(
                    Modifier.align(Alignment.Center).width(width).aspectRatio(ratio),
                ) { AndroidView(modifier = Modifier.fillMaxSize(), factory = { previewView(it, service) }) }
                Row(Modifier.align(Alignment.TopStart).statusBarsPadding().padding(8.dp)) {
                    TextButton(onClick = { fullscreen = false }) { Text("完成", color = UiColor.White) }
                }
            }
        } else {
            DashboardBackground(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize().statusBarsPadding()) {
                    AnimatedContent(
                        targetState = page,
                        modifier = Modifier.fillMaxSize().navigationBarsPadding(),
                        transitionSpec = {
                            val forward = targetState.ordinal > initialState.ordinal
                            val direction = if (forward) 1 else -1
                            (slideInHorizontally(tween(220)) { direction * it / 6 } + fadeIn(tween(180))) togetherWith
                                (slideOutHorizontally(tween(200)) { -direction * it / 8 } + fadeOut(tween(140)))
                        },
                        label = "page",
                    ) { visible ->
                        when (visible) {
                            Page.HOME -> if (service == null) Waiting() else HomeScreen(
                                state = state,
                                vehicle = vehicle,
                                sourceTitle = primarySource?.title ?: "选择车联来源",
                                sourceDescription = sourceLabel,
                                sourceInstalled = primarySource != null,
                                fullAmapEnabled = fullAmapEnabled,
                                unrestricted = unrestricted,
                                networkWarning = networkWarning,
                                preview = {
                                    AndroidView(modifier = Modifier.fillMaxSize(), factory = { previewView(it, service) })
                                },
                                onStart = { startFromUi() },
                                onOpenCarLife = { openCarLife(this@MainActivity, service) },
                                onFullscreen = { fullscreen = true },
                                onReconnect = {
                                    reconnectLocalCarLife(service) { openCarLife(this@MainActivity, service, userInitiated = false) }
                                },
                                onOpenFullAmap = {
                                    lifecycleScope.launch {
                                        openFullAmap(service, state.width, state.height, resumeExisting = true)
                                    }
                                },
                                onOpenBatterySettings = { openBatteryOptimizationSettings() },
                                onInstallHelp = { showInstallHelp() },
                                onDisconnect = { service.disconnect() },
                                onToggleOutput = {
                                    if (state.outputRunning) service.pauseOutput() else service.startOutput()
                                },
                                onOpenSettings = { page = Page.SETTINGS },
                                onOpenVehicle = {
                                    vehicleReturnPage = Page.HOME
                                    page = Page.VEHICLE
                                },
                                modifier = Modifier.fillMaxSize(),
                            )
                            Page.WIFI -> WifiScreen(
                                state = state,
                                networkWarning = networkWarning,
                                onScan = { scan() },
                                onScanP2p = { scanP2p() },
                                onConnectP2p = { service?.connectP2p(it) },
                                onOpenSystemWifi = { WifiConnector.openWifiSettings(this@MainActivity) },
                                onConnectCurrentWifi = { service?.connectWifi() },
                                onDisconnect = { service?.disconnect() },
                                modifier = Modifier.fillMaxSize(),
                            )
                            Page.SETTINGS -> SettingsScreen(
                                state = state,
                                idle = idle,
                                sourceLabel = sourceLabel,
                                sourceChoices = sourceChoices,
                                onSelectSource = { id ->
                                    val sender = if (id == null) null else installedSources.firstOrNull { it.id == id }
                                    CarLifeSource.remember(this@MainActivity, sender)
                                    sourceTick++
                                },
                                onSaveDashIp = { service?.selectDashIp(it) },
                                onSelectScale = { service?.selectScale(it) },
                                vehicleLabel = listOf(vehicle.brandName, vehicle.modelName, vehicle.colorName)
                                    .filter { it.isNotBlank() }.joinToString(" · "),
                                onOpenVehicle = {
                                    vehicleReturnPage = Page.SETTINGS
                                    page = Page.VEHICLE
                                },
                                fullAmapEnabled = fullAmapEnabled,
                                onToggleFullAmap = { enabled ->
                                    fullAmapEnabled = enabled
                                    if (!enabled) service?.setFullAmapPending(false)
                                    navigationPreferences.edit().putBoolean("full_amap", enabled).apply()
                                },
                                onSelectResolution = { service?.selectResolutionMode(it) },
                                onOpenBatterySettings = { openBatteryOptimizationSettings() },
                                autoWait = state.autoWait,
                                onToggleAutoWait = { service?.setAutoWait(it) },
                                onCheckUpdate = { check(true) },
                                checkingUpdate = checking,
                                ports = ports,
                                probing = probing,
                                onDiagnose = { diagnoseCarLife() },
                                onProbeSize = { service?.probeDashboardSize() },
                                onEditDisplayArea = { editingArea = true },
                                onClearLearned = { service?.clearLearned() },
                                onOpenLogs = { page = Page.LOGS },
                                onOpenAbout = { page = Page.ABOUT },
                                onGuide = {
                                    guide = VendorGuides.forSender(CarLifeSource.primary(this@MainActivity))
                                },
                                serviceReady = service != null,
                                modifier = Modifier.fillMaxSize(),
                            )
                            Page.VEHICLE -> Column(Modifier.fillMaxSize()) {
                                SubPageHeader("选择车型", onBack = { page = vehicleReturnPage })
                                VehiclePickerScreen(
                                    selected = vehicle,
                                    onSelect = { model, color ->
                                        vehicle = VehicleProfileStore.select(this@MainActivity, model, color)
                                        page = vehicleReturnPage
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Page.LOGS -> Column(Modifier.fillMaxSize()) {
                                SubPageHeader("日志", onBack = { page = Page.SETTINGS })
                                LogsScreen(
                                    state = state,
                                    serviceReady = service != null,
                                    onExport = { service?.exportDiagnostics() },
                                    onClear = { service?.clearLogs() },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Page.ABOUT -> Column(Modifier.fillMaxSize()) {
                                SubPageHeader("关于", onBack = { page = Page.SETTINGS })
                                AboutScreen(
                                    versionName = BuildConfig.VERSION_NAME,
                                    onOpenDonate = { page = Page.DONATE },
                                    onOpenGithub = { open(AndroidUpdates.REPO) },
                                    onOpenDouyin = { openDouyin() },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Page.DONATE -> Column(Modifier.fillMaxSize()) {
                                SubPageHeader("捐赠", onBack = { page = Page.ABOUT })
                                DonationScreen(
                                    onOpenAlipay = { openAlipayDonation() },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                    if (page == Page.HOME || page == Page.WIFI || page == Page.SETTINGS) {
                        DashboardTabBar(
                            selectedIndex = when (page) {
                                Page.HOME -> 0
                                Page.WIFI -> 1
                                else -> 2
                            },
                            items = listOf(
                                DashboardTab("显示设置", Icons.Outlined.Home),
                                DashboardTab("WiFi 设置", Icons.Outlined.Share),
                                DashboardTab("设置", Icons.Outlined.Settings),
                            ),
                            onSelect = { index ->
                                page = when (index) {
                                    0 -> Page.HOME
                                    1 -> Page.WIFI
                                    else -> Page.SETTINGS
                                }
                            },
                            modifier = Modifier.align(Alignment.BottomCenter)
                                .navigationBarsPadding()
                                .padding(horizontal = 18.dp),
                        )
                    }
                }
            }
        }

        install?.let { flow ->
            AlertDialog(
                onDismissRequest = { if (flow.file == null) install = null },
                title = {
                    Text(when {
                        flow.error != null -> "下载失败"
                        flow.file != null -> "准备安装"
                        else -> "正在下载更新"
                    })
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("${Brand.NAME} ${flow.update.version}（${flow.update.build}）",
                            fontWeight = FontWeight.SemiBold)
                        when {
                            flow.error != null -> Text(flow.error)
                            flow.file != null -> {
                                Text("文件已下载并校验 sha256。点「立即安装」覆盖安装，数据与设置都会保留。")
                                Text("若系统提示，请允许 HondaDash 安装未知应用后再次点「立即安装」。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            else -> {
                                LinearProgressIndicator(
                                    progress = { if (flow.percent <= 0) 0f else flow.percent / 100f },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Text(
                                    if (flow.percent < 0) "连接下载…" else "已下载 ${flow.percent}%",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                },
                confirmButton = {
                    when {
                        flow.error != null -> TextButton(onClick = { startDownload(flow.update) }) { Text("重试") }
                        flow.file != null -> TextButton(onClick = {
                            val file = flow.file
                            if (UpdateInstaller.canInstall(this@MainActivity)) {
                                UpdateInstaller.install(this@MainActivity, file)
                                install = null
                            } else {
                                UpdateInstaller.requestInstallPermission(this@MainActivity)
                            }
                        }) { Text("立即安装") }
                        else -> TextButton(onClick = { install = null }) { Text("取消") }
                    }
                },
                dismissButton = if (flow.error != null || flow.file != null) {
                    { TextButton(onClick = { install = null }) { Text("关闭") } }
                } else null,
            )
        }

        detail?.let { shown ->
            AlertDialog(
                onDismissRequest = { detail = null },
                title = { Text(shown.title) },
                text = {
                    Column(Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        shown.update?.let { Text("Android ${it.version}（${it.build}）", fontWeight = FontWeight.SemiBold) }
                        Text(summarize(shown.message))
                        if (shown.message.length > SUMMARIZE_LIMIT) {
                            Text("完整说明点「发布详情」", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                },
                confirmButton = {
                    val update = shown.update
                    if (shown.updatePrompt && update != null) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            TextButton(onClick = { detail = null; startDownload(update) }) { Text("现在更新") }
                            TextButton(onClick = { detail = null }) { Text("下次再说") }
                            TextButton(onClick = {
                                AndroidUpdates.ignore(this@MainActivity, update)
                                detail = null
                            }) { Text("此版本不再提醒") }
                        }
                    } else {
                        when {
                            update != null && update.build > BuildConfig.VERSION_CODE && update.minSdk <= Build.VERSION.SDK_INT ->
                                TextButton(onClick = { detail = null; startDownload(update) }) { Text("下载并安装") }
                            update != null -> TextButton(onClick = { detail = null; open(update.release.url) }) { Text("发布详情") }
                            shown.url != null -> TextButton(onClick = { detail = null; open(shown.url) }) { Text("打开链接") }
                            else -> TextButton(onClick = { detail = null }) { Text("完成") }
                        }
                    }
                },
                dismissButton = if (shown.updatePrompt) {
                    null
                } else if (shown.update != null || shown.url != null) {
                    { TextButton(onClick = { detail = null }) { Text("关闭") } }
                } else null,
            )
        }

        qr?.let { wifi ->
            AlertDialog(
                onDismissRequest = { qr = null },
                title = { Text("连接仪表 Wi-Fi") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(wifi.ssid, fontWeight = FontWeight.SemiBold)
                        Text(wifi.authLabel, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            if (wifi.isOpen) "密码：无（开放网络）" else "密码：${wifi.password}",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (!wifi.isOpen) {
                            TextButton(
                                onClick = {
                                    copyToClipboard("仪表 Wi-Fi 密码", wifi.password)
                                },
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                            ) { Text("复制密码") }
                        }
                        Text(
                            "如果手机没有自动连上，打开系统 Wi-Fi，手动选择上面的 SSID 并输入密码。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(
                            onClick = {
                                if (!wifi.isOpen) copyToClipboard("仪表 Wi-Fi 密码", wifi.password)
                                WifiConnector.openWifiSettings(this@MainActivity)
                            },
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                        ) { Text("打开系统 Wi-Fi（手动连接）") }
                        Text("只负责把手机连上仪表 Wi-Fi，不会启动投屏。连上后回首页点「启动」，投屏仍在车联 App 里操作。仪表热点没有外网，系统提示「无法上网」时选保持连接即可。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        qr = null
                        connectQr(wifi)
                    }) { Text("连接 Wi-Fi") }
                },
                dismissButton = { TextButton(onClick = { qr = null }) { Text("取消") } },
            )
        }

        qrError?.let { message ->
            AlertDialog(
                onDismissRequest = { qrError = null },
                title = { Text("扫码失败") },
                text = { Text(message) },
                confirmButton = { TextButton(onClick = { qrError = null }) { Text("知道了") } },
            )
        }

        launchHint?.let { hint ->
            AlertDialog(
                onDismissRequest = { launchHint = null },
                title = { Text(hint.title) },
                text = {
                    Column(
                        Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                    ) { Text(hint.message) }
                },
                confirmButton = {
                    val action = hint.action
                    if (action != null) {
                        TextButton(onClick = { action(); launchHint = null }) { Text(hint.actionLabel) }
                    } else {
                        TextButton(onClick = { launchHint = null }) { Text("知道了") }
                    }
                },
                dismissButton = if (hint.action != null) {
                    { TextButton(onClick = { launchHint = null }) { Text("知道了") } }
                } else null,
            )
        }

        guide?.let { g ->
            AlertDialog(
                onDismissRequest = {
                    guide = null
                    pendingStart = null
                },
                title = { Text(g.title) },
                text = {
                    Column(
                        Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        g.steps.forEachIndexed { index, step ->
                            Text("${index + 1}. $step", style = MaterialTheme.typography.bodyMedium)
                        }
                        g.note?.let {
                            Text(
                                it,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                confirmButton = {
                    val target = service
                    val withInstrument = pendingStart
                    TextButton(onClick = {
                        guide = null
                        markGuideSeen(CarLifeSource.primary(this@MainActivity))
                        if (target != null && withInstrument != null) {
                            pendingStart = null
                            startLocalCarLife(target, withInstrument) { openCarLife(this@MainActivity, target, userInitiated = false) }
                        }
                    }) {
                        Text(if (withInstrument != null) "开始连接" else "知道了")
                    }
                },
                dismissButton = {
                    val target = service
                    val withInstrument = pendingStart
                    TextButton(onClick = {
                        markGuideSeen(CarLifeSource.primary(this@MainActivity))
                        guide = null
                        pendingStart = null
                        if (target != null && withInstrument != null) {
                            startLocalCarLife(target, withInstrument) { openCarLife(this@MainActivity, target, userInitiated = false) }
                        }
                    }) { Text("不再提示") }
                },
            )
        }

        if (editingArea && service != null) {
            OutputDisplayAreaDialog(
                width = state.dashWidth,
                height = state.dashHeight,
                initial = state.outputArea,
                dismiss = { editingArea = false },
                apply = {
                    service.saveDisplayArea(it)
                    editingArea = false
                },
            )
        }

    }

    // ------------------------------------------------------------------ 顶部与通用件

    @Composable
    private fun SubPageHeader(title: String, onBack: () -> Unit) {
        androidx.compose.foundation.layout.Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = 6.dp, end = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Outlined.ArrowBack,
                    "返回",
                    tint = DashboardPalette.accent,
                )
            }
            Text(
                title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = DashboardPalette.primaryText,
            )
        }
    }

    @Composable
    private fun TopBar(page: Page, onBack: () -> Unit) {
        androidx.compose.foundation.layout.Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = 8.dp, end = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (page == Page.HOME) {
                Spacer(Modifier.width(12.dp))
                Text(Brand.NAME, style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp)
                Spacer(Modifier.width(10.dp))
                Text("本田", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
            } else {
                if (page == Page.DONATE || page == Page.ABOUT) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回",
                            tint = MaterialTheme.colorScheme.primary)
                    }
                    Spacer(Modifier.width(2.dp))
                } else {
                    Spacer(Modifier.width(12.dp))
                }
                Text(
                    when (page) {
                        Page.WIFI -> "WiFi 设置"
                        Page.SETTINGS -> "设置"
                        Page.VEHICLE -> "选择车型"
                        Page.LOGS -> "日志"
                        Page.DONATE -> "捐赠"
                        Page.ABOUT -> "关于"
                        Page.HOME -> ""
                    },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(Modifier.weight(1f))
        }
    }

    @Composable
    private fun Waiting() {
        GlassCard(Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "正在启动投屏服务…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = DashboardPalette.secondaryText,
                )
            }
        }
    }

    @Composable
    private fun Card(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
        ) { Column(Modifier.fillMaxWidth(), content = content) }
    }

    @Composable
    private fun Section(text: String) {
        Text(
            text,
            Modifier.padding(start = 4.dp, top = 10.dp, bottom = 2.dp),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.SemiBold,
        )
    }

    @Composable
    private fun Pill(text: String, color: UiColor) {
        Surface(shape = CircleShape, color = color.copy(alpha = 0.12f)) {
            Text(
                text,
                Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                style = MaterialTheme.typography.labelSmall,
                color = color,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }

    @Composable
    private fun StatusDot(color: UiColor) {
        Box(Modifier.size(9.dp).background(color, CircleShape))
    }

    @Composable
    private fun Item(
        label: String,
        detail: String? = null,
        enabled: Boolean = true,
        trailing: (@Composable () -> Unit)? = null,
        onClick: (() -> Unit)? = null,
    ) {
        val modifier = if (onClick == null) Modifier else Modifier.clickable(enabled = enabled, onClick = onClick)
        androidx.compose.foundation.layout.Row(
            modifier.fillMaxWidth().heightIn(min = 54.dp).padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 长值（分辨率、端口、来源说明）放到标题下面，避免被挤成一行省略号或看起来像缩进。
            val longDetail = detail != null && (detail.length > 10 || detail.contains('·'))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    label,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (longDetail) {
                    Text(
                        detail.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (detail != null && !longDetail) {
                Text(
                    detail,
                    Modifier.padding(start = 12.dp).widthIn(max = 150.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.End,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (trailing != null) {
                Spacer(Modifier.width(12.dp))
                trailing()
            } else if (onClick != null) {
                Spacer(Modifier.width(6.dp))
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null,
                    tint = MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.size(18.dp))
            }
        }
    }

    @Composable
    private fun Separator() {
        HorizontalDivider(Modifier.padding(start = 20.dp, end = 20.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
    }

    // ------------------------------------------------------------------ 首页

    @Composable
    private fun Home(
        service: ProjectionService,
        state: ProjectionState,
        fullscreen: () -> Unit,
        onStart: () -> Unit,
        onGuide: () -> Unit,
        onScan: () -> Unit,
        onShow: (String, String, String?) -> Unit,
    ) {
        Card {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            CarLifeSource.primary(this@MainActivity)?.title ?: "选择车联来源",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            if (state.carLifeRunning) state.source
                            else CarLifeSource.describe(this@MainActivity) + " · 未启动",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                        )
                        Text(
                            "怎么连接？",
                            Modifier.clickable { onGuide() }.padding(top = 2.dp),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    if (state.carLifeRunning) {
                        Pill("运行中", MaterialTheme.colorScheme.primary)
                    }
                }
                // 按 CarLife 源画面比例直接铺满，不套仪表画布外框。
                val videoRatio = state.width.toFloat() / state.height.coerceAtLeast(1)
                Box(
                    Modifier.fillMaxWidth().aspectRatio(videoRatio)
                        .clip(RoundedCornerShape(20.dp)).background(UiColor(0xFF0B0D12)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (state.carLifeRunning) {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { previewView(it, service) },
                        )
                        Surface(
                            modifier = Modifier.align(Alignment.TopEnd).padding(10.dp),
                            shape = CircleShape,
                            color = UiColor.Black.copy(alpha = 0.45f),
                        ) {
                            Text(
                                if (state.outputRunning) "投屏中" else "未投屏",
                                Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = UiColor.White.copy(alpha = 0.92f),
                            )
                        }
                        TextButton(onClick = fullscreen, modifier = Modifier.align(Alignment.BottomEnd)) {
                            Text("全屏", color = UiColor.White.copy(alpha = 0.9f))
                        }
                    } else {
                        Column(horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Image(painterResource(R.drawable.brand_mark), null,
                                Modifier.size(56.dp).clip(RoundedCornerShape(14.dp)))
                            Text("点下方按钮开始", color = UiColor.White.copy(alpha = 0.45f),
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                val source = CarLifeSource.primary(this@MainActivity)
                if (source == null) {
                    val incompatible = CarLinkEcosystem.detected(this@MainActivity).filter { !it.usable }
                    OutlinedButton(
                        onClick = {
                            onShow(
                                if (incompatible.isEmpty()) "未检测到车联 App" else "车联 App 协议不兼容",
                                buildString {
                                    if (incompatible.isNotEmpty()) {
                                        appendLine("检测到：" + incompatible.joinToString("、") { it.title })
                                        appendLine("这类车联走 " + incompatible.first().kind.title + "，协议闭源。")
                                        appendLine("但它可能同时内置 CarLife 内核（OPPO Car+、小米 CarWith 就带）：" +
                                            "打开它进「车机互联」，再到诊断里看「CarLife 端口」是否 7/7 即可判断。")
                                        appendLine()
                                    }
                                    appendLine("本应用需要手机上有 CarLife 手机端（HU 侧协议才能对接）：")
                                    appendLine("• OPPO / 一加：系统自带「智慧车载」（Car+ 车联）")
                                    appendLine("• 其它机型：安装「百度 CarLife」，打开后进入「车机互联」")
                                    appendLine()
                                    append("装好后回到本页，标题处会显示「自动 · 百度 CarLife」。")
                                },
                                CarLifeSource.INSTALL_URL,
                            )
                        },
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        Text(
                            if (CarLinkEcosystem.detected(this@MainActivity).any { !it.usable })
                                "车联 App 协议不兼容 · 了解如何安装可用版本"
                            else "未安装车联 App · 了解如何安装",
                        )
                    }
                }
                Button(
                    onClick = onStart,
                    enabled = source != null || state.carLifeRunning,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Text(
                        if (state.carLifeRunning) "停止投屏" else "启动投屏",
                        style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                }
                if (fullAmapEnabled && state.carLifeRunning) {
                    // 车联宿主可能自己切回桌面，这个按钮可再次把高德手机版切到车机虚拟屏。
                    FilledTonalButton(
                        onClick = {
                            lifecycleScope.launch {
                                openFullAmap(service, state.width, state.height, resumeExisting = true)
                            }
                        },
                        enabled = state.carLifeFirstFrame,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(16.dp),
                    ) { Text("在车机画面打开高德完整地图") }
                    if (CarLifeSource.primary(this@MainActivity)?.id == CarWithSender.id) {
                        Text(
                            "若导航无语音或没有退出键，请在 CarWith 中将其他地图排在高德前面。无法打开时，先在手机上启动一次高德再试。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (!unrestricted) {
                        TextButton(onClick = ::openAppDetails, modifier = Modifier.fillMaxWidth()) {
                            Text("锁屏会断流 · 把省电策略设为「无限制」", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
                if (!state.carLifeRunning) {
                    Text(
                        "自动检测当前 Wi-Fi 上的仪表；换仪表请扫码。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (state.wifiReady && !state.dashboardReachable) {
                        NetworkStatus.carWifiWarning(this@MainActivity)?.let { warning ->
                            Text(
                                warning,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                    androidx.compose.foundation.layout.Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = onScan,
                            modifier = Modifier.weight(1f).height(48.dp),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Text("扫码连 Wi-Fi")
                        }
                        OutlinedButton(
                            onClick = { openCarLife(this@MainActivity, service) },
                            modifier = Modifier.weight(1f).height(48.dp),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Text("车联设置")
                        }
                    }
                } else if (!state.carLifeFirstFrame) {
                    TextButton(
                        onClick = {
                            reconnectLocalCarLife(service) { openCarLife(this@MainActivity, service, userInitiated = false) }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("重新连接 CarLife（一直没画面时用）")
                    }
                }
            }
            Separator()
            val reachable = state.instrumentReady || state.dashboardReachable
            val dotColor = when {
                reachable -> MaterialTheme.colorScheme.tertiary
                state.wifiReady -> UiColor(0xFFE0A100)
                else -> MaterialTheme.colorScheme.outlineVariant
            }
            val wifiLabel = state.wifiName.ifBlank { "当前 Wi-Fi" }
            Item(
                "状态",
                when {
                    state.instrumentReady -> "$wifiLabel · 投屏中 · 仪表已连接"
                    state.dashboardReachable -> "$wifiLabel · 仪表 Wi-Fi 已连接 · 等待投屏"
                    state.outputRunning -> "$wifiLabel · 正在连接仪表…"
                    state.connecting -> "正在连接 Wi-Fi…"
                    state.wifiReady -> "$wifiLabel · 仪表 10930 未响应"
                    else -> state.connection
                },
                trailing = { StatusDot(dotColor) },
            )
            if (state.wifiReady) {
                Separator()
                Item("断开仪表", null) { service.disconnect() }
                Separator()
                Item(
                    if (state.outputRunning) "停止投屏" else "投屏到仪表",
                    if (state.instrumentReady) "进行中" else if (state.outputRunning) "正在连接" else null,
                    enabled = state.carLifeRunning || state.outputRunning,
                ) {
                    if (state.outputRunning) service.pauseOutput() else service.startOutput()
                }
            }
        }
    }

    // ------------------------------------------------------------------ 设置

    @Composable
    private fun Settings(
        state: ProjectionState,
        idle: Boolean,
        onScan: () -> Unit,
        onDiagnose: () -> Unit,
        onAbout: () -> Unit,
        service: ProjectionService?,
        onCheck: () -> Unit,
        checking: Boolean,
        ports: String,
        probing: Boolean,
    ) {
        var editingArea by remember { mutableStateOf(false) }
        Section("连接")
        Card {
            var sourceMenu by remember { mutableStateOf(false) }
            var sourceLabel by remember { mutableStateOf(CarLifeSource.describe(this@MainActivity)) }
            Box {
                Item("车联来源", sourceLabel, enabled = idle) { sourceMenu = true }
                DropdownMenu(sourceMenu, { sourceMenu = false }) {
                    DropdownMenuItem(text = { Text("自动（按手机品牌）") }, onClick = {
                        CarLifeSource.remember(this@MainActivity, null)
                        sourceLabel = CarLifeSource.describe(this@MainActivity)
                        sourceMenu = false
                    })
                    CarLifeSource.installed(this@MainActivity).forEach { sender ->
                        DropdownMenuItem(text = { Text(sender.title) }, onClick = {
                            CarLifeSource.remember(this@MainActivity, sender)
                            sourceLabel = CarLifeSource.describe(this@MainActivity)
                            sourceMenu = false
                        })
                    }
                    if (!CarLifeSource.installedAny(this@MainActivity)) {
                        DropdownMenuItem(text = { Text("未安装任何车联 App") }, enabled = false, onClick = {})
                    }
                }
            }
            Separator()
            Item(
                "扫码连接仪表 Wi-Fi",
                "只连 Wi-Fi，不启动投屏；连上后回首页点「启动」",
                enabled = idle,
            ) { onScan() }
        }

        Card {
            var ipEdit by remember { mutableStateOf<String?>(null) }
            Item("仪表 IP", if (state.dashIp.isBlank()) "自动（网关）" else state.dashIp, enabled = idle) {
                ipEdit = if (state.dashIp.isBlank()) "" else state.dashIp
            }
            ipEdit?.let { text ->
                val valid = text.isBlank() || isDashboardIpv4(text.trim())
                AlertDialog(
                    onDismissRequest = { ipEdit = null },
                    title = { Text("仪表 IP") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(
                                value = text,
                                onValueChange = { ipEdit = it },
                                singleLine = true,
                                isError = !valid,
                                label = { Text("例如 192.168.6.1，留空为自动") },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Text(
                                "留空自动用网关；探测不到仪表时再手填。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    confirmButton = {
                        TextButton(enabled = valid, onClick = {
                            service?.selectDashIp(text.trim())
                            ipEdit = null
                        }) { Text("保存") }
                    },
                    dismissButton = { TextButton(onClick = { ipEdit = null }) { Text("取消") } },
                )
            }
        }

        Section("画面")
        Card {
            var scaleMenu by remember { mutableStateOf(false) }
            Box {
                Item(
                    "适配方式",
                    when (state.scale) {
                        StreamProfile.Scale.CROP -> "铺满居中"
                        StreamProfile.Scale.CROP_RIGHT -> "铺满偏右"
                        StreamProfile.Scale.CROP_LEFT -> "铺满偏左"
                        else -> "适应（留黑边）"
                    },
                    enabled = !state.outputRunning,
                ) { scaleMenu = true }
                DropdownMenu(scaleMenu, { scaleMenu = false }) {
                    listOf(
                        StreamProfile.Scale.FIT to "适应（留黑边）",
                        StreamProfile.Scale.CROP to "铺满（居中裁）",
                        StreamProfile.Scale.CROP_RIGHT to "铺满（偏右，留地图）",
                        StreamProfile.Scale.CROP_LEFT to "铺满（偏左，留媒体卡）",
                    ).forEach { (scale, title) ->
                        DropdownMenuItem(text = { Text(title) }, onClick = {
                            service?.selectScale(scale)
                            scaleMenu = false
                        })
                    }
                }
            }
            Text(
                "源 ${state.width}×${state.height} · 仪表 ${state.dashWidth}×${state.dashHeight}",
                Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (Build.VERSION.SDK_INT >= 29) {
            Section("导航")
            Card {
                Item("高德完整地图", if (fullAmapEnabled) "已开启" else "关闭", trailing = {
                    Switch(fullAmapEnabled, onCheckedChange = { enabled ->
                        fullAmapEnabled = enabled
                        if (!enabled) service?.setFullAmapPending(false)
                        navigationPreferences.edit().putBoolean("full_amap", enabled).apply()
                    })
                })
                if (fullAmapEnabled) {
                    Separator()
                    var resolutionMenu by remember { mutableStateOf(false) }
                    Box {
                        val currentCanvas = service?.resolvedCanvasFor(state.resolutionMode)
                        val resolutionLabel = when (state.resolutionMode) {
                            CarLifeResolutionMode.INSTRUMENT_PROPORTIONAL,
                            CarLifeResolutionMode.INSTRUMENT_SMOOTH,
                            CarLifeResolutionMode.PHONE_PROPORTIONAL ->
                                if (currentCanvas != null)
                                    "${state.resolutionMode.title}（${currentCanvas.first}×${currentCanvas.second}）"
                                else state.resolutionMode.title
                            else -> state.resolutionMode.title
                        }
                        Item("画布分辨率", resolutionLabel, enabled = idle) { resolutionMenu = true }
                        DropdownMenu(resolutionMenu, { resolutionMenu = false }) {
                            CarLifeResolutionMode.entries.forEach { mode ->
                                val size = service?.resolvedCanvasFor(mode)
                                val label = when (mode) {
                                    CarLifeResolutionMode.INSTRUMENT_PROPORTIONAL,
                                    CarLifeResolutionMode.INSTRUMENT_SMOOTH,
                                    CarLifeResolutionMode.PHONE_PROPORTIONAL ->
                                        if (size != null) "${mode.title} · ${size.first}×${size.second}（${mode.note}）"
                                        else "${mode.title}（${mode.note}）"
                                    else -> "${mode.title}（${mode.note}）"
                                }
                                DropdownMenuItem(text = { Text(label) }, onClick = {
                                    service?.selectResolutionMode(mode)
                                    resolutionMenu = false
                                })
                            }
                        }
                    }
                    Separator()
                    Item(
                        "锁屏继续投屏",
                        if (unrestricted) "已允许" else "去设置",
                    ) { openAppDetails() }
                }
                Text(
                    "适用于 OPPO Car+ 与小米 CarWith。启动后在车机画面打开手机版高德；Car+ 点左栏图标可返回当前导航。" +
                        "小米手机需把本应用「省电策略」设为「无限制」，否则锁屏几秒后系统会冻结本应用，画面停止。",
                    Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Section("投屏")
        Card {
            if (state.wifiReady) {
                Item("断开仪表", null) { service?.disconnect() }
                Separator()
            } else {
                Item("连接当前 Wi-Fi 上的仪表", "已加入仪表热点时点这里") { service?.connectWifi() }
                Separator()
            }
            Item(
                "省电策略",
                "防止后台被系统杀掉（设为无限制）",
                onClick = {
                    val intent = Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                        .setData(android.net.Uri.parse("package:" + packageName))
                    if (runCatching { startActivity(intent) }.isFailure) {
                        runCatching {
                            startActivity(
                                Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                                    .setData(android.net.Uri.parse("package:" + packageName)),
                            )
                        }
                    }
                },
            )
        }

        Section("更新")
        Card {
            Item(if (checking) "正在检查…" else "检查更新", enabled = !checking) { onCheck() }
        }

        Section("高级与诊断")
        Card {
            Item("车联诊断", if (probing) "探测中…" else ports, enabled = !probing && !state.carLifeRunning) { onDiagnose() }
            Separator()
            Item(
                "探测车机尺寸",
                state.dashProbeResult.ifBlank { "不知道 CarLife 填多少时点一次" },
                enabled = service != null && !state.carLifeRunning,
            ) { service?.probeDashboardSize() }
            Separator()
            Item(
                "显示区域",
                if (state.outputArea.isEmpty()) "默认（无留白）" else state.outputArea.encode(),
                enabled = service != null && !state.outputRunning,
            ) { editingArea = true }
            Separator()
            Item(
                "清除学习尺寸",
                "当前：${state.learned.ifBlank { "暂无" }}；清除后下次按默认尺寸申请",
                enabled = service != null && state.learned.isNotBlank() && idle,
            ) { service?.clearLearned() }
        }

        Section("关于")
        Card {
            Item("关于", "版本 " + BuildConfig.VERSION_NAME) { onAbout() }
        }

        Text(
            "${Brand.NAME} · 基于 CarWithin 修改 · AGPL-3.0",
            Modifier.padding(horizontal = 4.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (editingArea && service != null) {
            OutputDisplayAreaDialog(
                width = state.dashWidth,
                height = state.dashHeight,
                initial = state.outputArea,
                dismiss = { editingArea = false },
                apply = {
                    service.saveDisplayArea(it)
                    editingArea = false
                },
            )
        }
    }

    // ------------------------------------------------------------------ 关于

    @Composable
    private fun About(onDonate: () -> Unit) {
        Card {
            Item("版本", BuildConfig.VERSION_NAME)
            Separator()
            Item("HondaDash", "基于 CarWithin 修改 · AGPL-3.0")
            Separator()
            Text(
                "本田仪表投屏，需要手机端有 CarLife 内核的车联 App。",
                Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Card {
            Item("捐赠支持开发", "请作者喝杯咖啡") { onDonate() }
            Separator()
            Item("GitHub 项目", "打开") { open(AndroidUpdates.REPO) }
            Separator()
            Item("抖音", Brand.DOUYIN_NAME) { openDouyin() }
        }
    }

    // ------------------------------------------------------------------ 捐赠

    @Composable
    private fun Donation() {
        Card {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("请作者喝杯咖啡", style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold)
                Text(
                    "HondaDash 一直免费、无广告。如果它帮你省了时间，欢迎自愿支持一下；" +
                        "捐赠不会解锁额外功能，也不影响后续更新。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        DonationCard(
            title = "支付宝",
            note = "推荐 · 支持信用卡 / 花呗",
            image = R.drawable.donation_alipay,
            ratio = 700f / 710f,
            action = {
                OutlinedButton(onClick = { openAlipayDonation() }) {
                    Text("用支付宝打开")
                }
            },
        )
        DonationCard(
            title = "微信赞赏码",
            note = "扫码请作者喝杯咖啡",
            image = R.drawable.donation_wechat,
            ratio = 1f,
        )

        Text(
            "二维码只用于赞赏/捐赠，不会获取任何支付信息。长按图片保存，或截图后用支付宝 / 微信扫一扫。",
            Modifier.padding(horizontal = 4.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    @Composable
    private fun DonationCard(
        title: String,
        note: String,
        image: Int,
        ratio: Float,
        action: (@Composable () -> Unit)? = null,
    ) {
        Card {
            Column(
                Modifier.fillMaxWidth().padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(note, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Image(
                    painterResource(image),
                    contentDescription = title + " 捐赠二维码",
                    modifier = Modifier.fillMaxWidth(0.78f).aspectRatio(ratio)
                        .clip(RoundedCornerShape(16.dp)),
                    contentScale = ContentScale.Fit,
                )
                action?.invoke()
            }
        }
    }

    /** 支付宝收款码解出的直达链接；优先用 alipays scheme，失败再退回网页。 */
    private fun openAlipayDonation() {
        val qr = "https://qr.alipay.com/2m618677wdnlhsqsdyo9gf8"
        val encoded = runCatching { URLEncoder.encode(qr, "UTF-8") }.getOrDefault(qr)
        val candidates = listOf(
            "alipays://platformapi/startapp?saId=10000007&qrcode=$encoded",
            "alipayqr://platformapi/startapp?saId=10000007&qrcode=$encoded",
            qr,
        )
        for (target in candidates) {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(target))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (packageManager.resolveActivity(intent, 0) == null) continue
            if (runCatching { startActivity(intent) }.isSuccess) return
        }
        android.widget.Toast.makeText(
            this,
            "没有找到支付宝，或系统拦截了跳转；请直接扫上面的二维码。",
            android.widget.Toast.LENGTH_LONG,
        ).show()
    }

    // ------------------------------------------------------------------ 日志

    @Composable
    private fun Logs(state: ProjectionState, service: ProjectionService?) {
        Card {
            Item("导出诊断日志", null, enabled = service != null) { service?.exportDiagnostics() }
            Separator()
            Item("清空日志", null, enabled = service != null) { service?.clearLogs() }
        }
        Card {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (state.logs.isEmpty()) {
                    Text("暂无日志", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    state.logs.takeLast(200).forEach {
                        val color = when {
                            it.contains("失败") || it.contains("异常") || it.contains("错误") ||
                                it.contains("不可用") || it.contains("超时") ||
                                it.contains("断开") || it.contains("拒绝") -> MaterialTheme.colorScheme.error
                            it.contains("成功") || it.contains("通过") || it.contains("就绪") ||
                                it.contains("已连接") || it.contains("全部连通") ||
                                it.contains("运行中") -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Text(it, style = MaterialTheme.typography.bodySmall, color = color)
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ 动作

    /** 先尝试唤起抖音 App 搜索该作者，没装抖音就退到网页搜索。 */
    private fun openDouyin() {
        val keyword = android.net.Uri.encode(Brand.DOUYIN_NAME)
        val app = Intent(Intent.ACTION_VIEW, android.net.Uri.parse("snssdk1128://search?keyword=$keyword"))
        if (runCatching { startActivity(app) }.isSuccess) return
        open(Brand.DOUYIN_URL)
    }

    /** 更新弹窗只显示前几行，避免长说明把弹窗撑满。 */
    private fun summarize(message: String): String {
        val lines = message.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.take(4).toList()
        val joined = lines.joinToString("\n")
        return if (joined.length <= SUMMARIZE_LIMIT) joined
        else joined.take(SUMMARIZE_LIMIT).trimEnd() + " …"
    }

    private fun open(url: String) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))) }
            .onFailure {
                android.widget.Toast.makeText(this, "找不到可打开此链接的应用", android.widget.Toast.LENGTH_SHORT).show()
            }
    }

    /**
     * 打开本机车联界面：装了什么开什么（见 [CarLifeSource]）。
     *
     * 小米 CarWith / 荣耀车联 / vivo 智能车载 / OPPO Car+ 最终都提供 CarLife 内核，
     * 所以这里只负责把它们的前台页面拉起来；端口/握手是否对得上，看日志里的
     * `[SENDER] CarLife 端口` 与监听者。
     */
    private fun openCarLife(
        activity: Activity,
        service: ProjectionService,
        userInitiated: Boolean = true,
        forceLaunch: Boolean = false,
    ) {
        val launchState = service.state.value
        if (launchState.sourceLinked || launchState.carLifeFirstFrame) {
            service.record("[SENDER] 车联会话已建立，保持当前连接，不重复拉起")
            if (userInitiated) {
                android.widget.Toast.makeText(activity, "车联已连接，正在投屏", android.widget.Toast.LENGTH_SHORT).show()
            }
            return
        }
        val now = android.os.SystemClock.elapsedRealtime()
        val gateAllowed = sourceLaunchGate.allow(now)
        // 用户明确点击「打开车联 App」时不能被自动启动的节流吞掉，否则看起来像没反应。
        if (!userInitiated && !forceLaunch && !gateAllowed) {
            service.record("[SENDER] 刚请求过打开车联，请等待连接完成")
            return
        }
        launchWatch?.cancel()
        launchHint = null
        val known = CarLifeSource.installed(activity)
        val chosen = CarLifeSource.primary(activity)
        chosen?.packages?.forEach { pkg ->
            runCatching {
                val info = activity.packageManager.getPackageInfo(pkg, android.content.pm.PackageManager.GET_ACTIVITIES)
                val names = info.activities?.filter { it.exported }?.map { it.name }.orEmpty()
                service.record("[SENDER] $pkg v${info.versionName ?: "?"} exported Activity：" +
                    names.take(80).joinToString(", ").ifBlank { "无" })
            }
        }
        val current = service.state.value
        val size = current.dashWidth to current.dashHeight
        service.record("车联组件：" + (known.joinToString("、") { it.title }.ifBlank { "未检测到" })
            + " · 本次使用：" + (chosen?.title ?: "无")
            + " · 启动时携带尺寸 " + size.first + "×" + size.second
            + if (current.learned.isBlank()) "（兜底值，尚未连过仪表）" else "（车机上报值）")
        val opened = SenderRouter.launch(activity, size, force = true) { service.record(it) }
        if (!opened) {
            if (chosen != null) {
                service.record("[SENDER] " + chosen.title + " 已安装但自动打开失败；请在桌面或系统设置里手动打开")
                android.widget.Toast.makeText(
                    activity, "无法自动打开 " + chosen.title + "，请从桌面或系统设置手动打开",
                    android.widget.Toast.LENGTH_LONG,
                ).show()
            } else {
                service.record("[SENDER] 没有可打开的车联组件；请安装小米 CarWith、荣耀车联、vivo 智能车载、OPPO Car+ 或百度 CarLife+")
                android.widget.Toast.makeText(activity, "未检测到可用的车联 App", android.widget.Toast.LENGTH_LONG).show()
            }
        } else {
            service.record("[SENDER] 已请求打开：" + (chosen?.title ?: "车联"))
            if (userInitiated && chosen != null) {
                android.widget.Toast.makeText(
                    activity, "正在打开 " + chosen.title + "…", android.widget.Toast.LENGTH_SHORT,
                ).show()
            }
            val sender = chosen
            if (!current.carLifeRunning || current.carLifeFirstFrame) return
            launchWatch = lifecycleScope.launch {
                var retries = 0
                repeat(90) {
                    delay(2_000L)
                    val now = service.state.value
                    if (isFinishing || !now.carLifeRunning || now.sessionId != current.sessionId) return@launch
                    if (now.carLifeFirstFrame) {
                        launchHint = null
                        if (!resumed) returnToApp(service)
                        return@launch
                    }
                    if (!now.sourceLinked && (it == 2 || it == 5) && sender === CarWithSender && resumed && retries < 2) {
                        retries++
                        service.record("[SENDER] CarWith 尚未建立会话，重新打开连接页（第 "+retries+" 次）")
                        SenderRouter.launch(activity, size, force = true) { service.record(it) }
                    }
                    if (it == 6 && !now.sourceLinked && resumed) showConnectionHint(sender, service)
                }
            }
        }
    }

    private fun showConnectionHint(sender: Sender?, service: ProjectionService) {
        val hint = VendorGuides.forSender(sender)
        launchHint = LaunchHint(
            hint.title,
            buildString {
                hint.steps.forEachIndexed { index, step -> appendLine("${index + 1}. $step") }
                hint.note?.let { appendLine(); appendLine(it) }
                appendLine()
                append("请在车联 App 中完成连接，HondaDash 会继续等待画面。")
            },
            action = if (hint.openSettings) {
                { openCarLife(this@MainActivity, service) }
            } else null,
            actionLabel = "打开车联 App",
        )
    }

    /** 把 HondaDash 拉回前台。后台启动 Activity 可能被系统拦截，失败时还有常驻通知可点。 */
    private fun returnToApp(service: ProjectionService) {
        launchHint = null
        service.record("[SENDER] 已收到车联首帧，返回 HondaDash")
        runCatching {
            startActivity(
                Intent(this@MainActivity, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
        }
        runCatching {
            getSystemService(android.app.ActivityManager::class.java)?.moveTaskToFront(taskId, 0)
        }
    }

    private fun copyToClipboard(label: String, text: String) {
        val clipboard = getSystemService(ClipboardManager::class.java)
        if (clipboard == null) {
            android.widget.Toast.makeText(this, "系统剪贴板不可用", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
        android.widget.Toast.makeText(this, "已复制，可粘贴到系统 Wi-Fi 密码框", android.widget.Toast.LENGTH_SHORT).show()
    }

    private fun settingsSsid(): String =
        getSharedPreferences("projection", MODE_PRIVATE).getString("dash_ssid", "").orEmpty()

    private fun guideKey(sender: Sender?): String = "vendorGuideShown." + (sender?.id ?: "generic")

    private fun shouldShowGuide(sender: Sender?): Boolean =
        !getSharedPreferences("projection", MODE_PRIVATE).getBoolean(guideKey(sender), false)

    private fun markGuideSeen(sender: Sender?) {
        getSharedPreferences("projection", MODE_PRIVATE).edit()
            .putBoolean(guideKey(sender), true).apply()
    }

    private fun startLocalCarLife(service: ProjectionService, withInstrument: Boolean, open: () -> Unit) {
        service.startCarLife(withInstrument) {
            service.setFullAmapPending(fullAmapEnabled)
            if (fullAmapEnabled && !unrestricted) {
                service.record("省电策略未设为无限制，锁屏后 CarLife 会断流")
            }
            if (fullAmapEnabled && CarLifeSource.primary(this)?.id == CarWithSender.id) warmUpAmapForXiaomi()
            open()
        }
    }

    private fun reconnectLocalCarLife(service: ProjectionService, open: () -> Unit) {
        service.reconnectCarLife {
            service.setFullAmapPending(fullAmapEnabled)
            if (fullAmapEnabled && !unrestricted) {
                service.record("省电策略未设为无限制，锁屏后 CarLife 会断流")
            }
            if (fullAmapEnabled && CarLifeSource.primary(this)?.id == CarWithSender.id) warmUpAmapForXiaomi()
            open()
        }
    }

    private fun previewView(context: Context, service: ProjectionService) = PreviewView(
        context, service, { fullAmapEnabled },
    ) {
        if (!service.state.value.fullAmapPending) {
            val state = service.state.value
            lifecycleScope.launch { openFullAmap(service, state.width, state.height, resumeExisting = true) }
        }
    }

    /**
     * HyperOS 可能拦截跨屏冷启动高德。先拉起高德再立刻回到本应用，保留导航任务，
     * 等首帧后直接用现有任务切到车机虚拟屏。
     */
    private fun warmUpAmapForXiaomi() {
        val amap = packageManager.getLaunchIntentForPackage("com.autonavi.minimap")
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            ?: return
        val self = Intent(this, MainActivity::class.java)
            .addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NO_ANIMATION,
            )
        runCatching { startActivities(arrayOf(amap, self)) }
    }

    private suspend fun openFullAmap(
        service: ProjectionService,
        width: Int,
        height: Int,
        resumeExisting: Boolean = false,
    ) {
        if (Build.VERSION.SDK_INT < 29 || !fullAmapEnabled) return
        val xiaomi = CarLifeSource.primary(this)?.id == CarWithSender.id
        val amap = if (resumeExisting || xiaomi) {
            // 用启动入口把高德任务切到前面，不结束当前导航。
            packageManager.getLaunchIntentForPackage("com.autonavi.minimap")
                ?.addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        } else {
            Intent(Intent.ACTION_VIEW, Uri.parse("androidamap://rootmap?sourceApplication=HondaDash"))
                .setPackage("com.autonavi.minimap")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (amap == null || amap.resolveActivity(packageManager) == null) {
            service.record("未安装高德地图（com.autonavi.minimap）")
            return
        }
        val displays = getSystemService(DisplayManager::class.java)
        val tasks = getSystemService(ActivityManager::class.java)
        repeat(8) {
            if (!fullAmapEnabled || !service.state.value.carLifeFirstFrame) return
            // OPPO Car+ 的虚拟屏名是 Mirage_car_display；小米 CarWith 是 com.miui.carlink。
            // CarWith 另有更小的卡片地图屏 com.xiaomi.ucar.minimap，用尺寸过滤掉。
            val target = displays.displays.singleOrNull {
                it.name in CAR_DISPLAYS &&
                    it.mode.physicalWidth == width && it.mode.physicalHeight == height
            }
            if (target != null) {
                val id = target.displayId
                val opened = runCatching {
                    check(tasks.isActivityStartAllowedOnDisplay(this, id, amap))
                    startActivity(amap, ActivityOptions.makeBasic().setLaunchDisplayId(id).toBundle())
                }.isSuccess
                service.record(
                    when {
                        !opened -> "系统暂未允许在车机显示屏打开高德手机版"
                        resumeExisting -> "已在车机画面打开高德手机版"
                        else -> "已打开高德手机版 · 搜索目的地后选骑行 → 电动车，或摩托车"
                    },
                )
                return
            }
            delay(250)
        }
        service.record("未识别到与 CarLife 画面匹配的车机显示屏")
    }

    /** HyperOS 锁屏几秒后会冻结未设「无限制」的应用，导致 CarLife 视频读取中断。 */
    private fun isUnrestricted(): Boolean =
        getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)

    private fun openBatteryOptimizationSettings() {
        val intent = Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
            .setData(Uri.parse("package:" + packageName))
        if (runCatching { startActivity(intent) }.isFailure) openAppDetails()
    }

    private fun openAppDetails() {
        runCatching {
            startActivity(
                Intent(
                    android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", packageName, null),
                ),
            )
        }
    }
}

private val CAR_DISPLAYS = setOf("Mirage_car_display", "com.miui.carlink")

private class PreviewView(
    context: Context,
    private val service: ProjectionService,
    private val fullAmapEnabled: () -> Boolean,
    private val openAmap: () -> Unit,
) :
    SurfaceView(context), SurfaceHolder.Callback {
    private var surface: android.view.Surface? = null
    private var dragging = false
    private var lastX = 0f
    private var lastY = 0f
    private var dockDown: Pair<Float, Float>? = null
    private var gesture = 0
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val ui = Handler(Looper.getMainLooper())

    init {
        holder.addCallback(this)
        contentDescription = "CarLife 画面与触控区域"
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        surface = holder.surface
        service.attachPreview(holder.surface)
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        gesture++
        cancelTouch()
        surface?.let(service::detachPreview)
        surface = null
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                gesture++
                if (fullAmapEnabled() && width > 0 && height > 0 && service.state.value.carLifeFirstFrame &&
                    AmapDock.isInSlot(event.x / width, event.y / height)
                ) {
                    dockDown = event.x to event.y
                    parent.requestDisallowInterceptTouchEvent(true)
                    return true
                }
                dragging = send(event, MotionEvent.ACTION_DOWN)
                if (dragging) parent.requestDisallowInterceptTouchEvent(true)
                return dragging
            }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_POINTER_DOWN -> {
                val down = dockDown
                if (down != null) {
                    if (event.actionMasked == MotionEvent.ACTION_MOVE &&
                        abs(event.x - down.first) <= touchSlop && abs(event.y - down.second) <= touchSlop
                    ) return true
                    dockDown = null
                    dragging = service.touch(MotionEvent.ACTION_DOWN, down.first / width, down.second / height)
                }
                if (dragging && event.actionMasked == MotionEvent.ACTION_MOVE) send(event, MotionEvent.ACTION_MOVE)
            }
            MotionEvent.ACTION_UP -> {
                val down = dockDown
                if (down != null) {
                    dockDown = null
                    parent.requestDisallowInterceptTouchEvent(false)
                    handleDockTap(down, event.x, event.y)
                    performClick()
                    return true
                }
                if (!dragging) return false
                send(event, MotionEvent.ACTION_UP)
                dragging = false
                parent.requestDisallowInterceptTouchEvent(false)
                performClick()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                cancelTouch()
                return true
            }
        }
        return dragging
    }

    override fun performClick(): Boolean = super.performClick()

    private fun handleDockTap(down: Pair<Float, Float>, x: Float, y: Float) {
        val startX = down.first / width
        val startY = down.second / height
        val endX = x / width
        val endY = y / height
        fun forward() {
            service.touch(MotionEvent.ACTION_DOWN, startX, startY)
            service.touch(MotionEvent.ACTION_UP, endX, endY)
        }
        if (!AmapDock.isInSlot(endX, endY) ||
            abs(x - down.first) > touchSlop || abs(y - down.second) > touchSlop
        ) {
            forward()
            return
        }

        val serial = gesture
        // 先缩放成固定大小再取像素：解码缓冲尺寸可能与 View 尺寸不同。
        val pixels = Bitmap.createBitmap(320, 150, Bitmap.Config.ARGB_8888)
        try {
            PixelCopy.request(this, pixels, { result ->
                val isAmap = result == PixelCopy.SUCCESS && AmapDock.matches(
                    pixels.getPixel(7, 40), pixels.getPixel(10, 44), pixels.getPixel(12, 46),
                )
                pixels.recycle()
                if (gesture == serial && isAttachedToWindow && service.state.value.carLifeFirstFrame) {
                    if (isAmap && fullAmapEnabled()) openAmap() else forward()
                }
            }, ui)
        } catch (_: IllegalArgumentException) {
            pixels.recycle()
            forward()
        }
    }

    private fun send(event: MotionEvent, action: Int): Boolean {
        if (width <= 0 || height <= 0) return false
        lastX = (event.x / width).coerceIn(0f, 1f)
        lastY = (event.y / height).coerceIn(0f, 1f)
        return service.touch(action, lastX, lastY)
    }

    private fun cancelTouch() {
        if (dockDown != null) {
            dockDown = null
            parent?.requestDisallowInterceptTouchEvent(false)
        }
        if (dragging) {
            service.touch(MotionEvent.ACTION_UP, lastX, lastY)
            parent?.requestDisallowInterceptTouchEvent(false)
            dragging = false
        }
    }
}
