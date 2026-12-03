package com.hondadash.app

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.SystemClock
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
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
import androidx.compose.runtime.Composable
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
import com.hondadash.app.ui.theme.HondaDashTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URLEncoder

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
    /** 最近一次拉起车联 App 的时间（用于「启动后一直没画面」的提示/重连）。 */
    private var lastSourceLaunchAt = 0L
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            projection = (binder as ProjectionService.LocalBinder).service
        }

        override fun onServiceDisconnected(name: ComponentName) {
            projection = null
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        bound = bindService(Intent(this, ProjectionService::class.java), connection, Context.BIND_AUTO_CREATE)
        setContent { HondaDashTheme { Interface() } }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        val service = projection ?: return
        val state = service.state.value
        if (state.carLifeRunning && !state.carLifeFirstFrame &&
            SystemClock.elapsedRealtime() - lastSourceLaunchAt < 20_000
        ) {
            lifecycleScope.launch {
                val open = withContext(Dispatchers.IO) { CarLifeProbe.open() }
                if (open.size < CarLifeProbe.PORTS.size) {
                    service.record("[SENDER] 车联未监听（" + open.size + "/7）；可在首页点「重新连接 CarLife」")
                }
            }
        }
    }

    override fun onPause() {
        resumed = false
        super.onPause()
    }

    override fun onDestroy() {
        if (bound) unbindService(connection)
        super.onDestroy()
    }

    private enum class Page { HOME, SETTINGS, LOGS, DONATE }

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
        var accelerated by remember { mutableStateOf(GithubFetch.accelerated(this@MainActivity)) }
        var detail by remember { mutableStateOf<Detail?>(null) }
        var install by remember { mutableStateOf<Installing?>(null) }
        var ports by remember { mutableStateOf("—") }
        var probing by remember { mutableStateOf(false) }
        var qr by remember { mutableStateOf<QrWifi.Wifi?>(null) }
        var qrError by remember { mutableStateOf<String?>(null) }
        var pendingWifi by remember { mutableStateOf<QrWifi.Wifi?>(null) }
        var activityPicker by remember { mutableStateOf<List<SenderRouter.ActivityOption>?>(null) }
        var diagnosing by remember { mutableStateOf(false) }
        var guide by remember { mutableStateOf<VendorGuide?>(null) }
        var pendingStart by remember { mutableStateOf<Boolean?>(null) }

        val wifiPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val wifi = pendingWifi
            pendingWifi = null
            if (!granted) {
                qrError = "连接仪表热点需要「附近设备」（Android 13+）或「位置」（Android 10–12）权限。\n" +
                    "请在系统设置 → 应用 → HondaDash → 权限 里允许后重试。"
            } else if (wifi != null) {
                val target = projection
                if (target == null) qrError = "服务还没准备好，请稍后重试"
                else {
                    target.connectScanned(wifi)
                }
            }
        }

        fun diagnoseCarLife() {
            if (diagnosing) return
            diagnosing = true
            lifecycleScope.launch {
                val open = withContext(Dispatchers.IO) { CarLifeProbe.open() }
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
        val idle = service != null && !state.carLifeRunning && !state.outputRunning && !state.connecting

        fun startFromUi() {
            val target = service ?: return
            if (state.carLifeRunning) {
                target.stopCarLife()
                return
            }
            val sender = CarLifeSource.primary(this@MainActivity)
            if (sender != null && shouldShowGuide(sender)) {
                pendingStart = true
                guide = VendorGuides.forSender(sender)
            } else {
                openCarLife(this@MainActivity, target)
                target.startCarLife(withInstrument = true)
            }
        }

        fun probePorts() {
            if (probing) return
            probing = true
            lifecycleScope.launch {
                val open = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { CarLifeProbe.open() }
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
            Page.DONATE -> Page.SETTINGS
            else -> Page.HOME
        }
        fun back() {
            if (fullscreen) {
                fullscreen = false
            } else {
                parent(page)?.let { page = it }
            }
        }
        BackHandler(enabled = fullscreen || page != Page.HOME) { back() }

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
                ) { AndroidView(modifier = Modifier.fillMaxSize(), factory = { PreviewView(it, service) }) }
                Row(Modifier.align(Alignment.TopStart).statusBarsPadding().padding(8.dp)) {
                    TextButton(onClick = { fullscreen = false }) { Text("完成", color = UiColor.White) }
                }
            }
        } else {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                bottomBar = {
                    if (page != Page.DONATE) {
                        NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                            NavigationBarItem(
                                selected = page == Page.HOME,
                                onClick = { page = Page.HOME },
                                icon = { Icon(Icons.Outlined.Home, null) },
                                label = { Text("连接") },
                            )
                            NavigationBarItem(
                                selected = page == Page.SETTINGS,
                                onClick = { page = Page.SETTINGS },
                                icon = { Icon(Icons.Outlined.Settings, null) },
                                label = { Text("设置") },
                            )
                            NavigationBarItem(
                                selected = page == Page.LOGS,
                                onClick = { page = Page.LOGS },
                                icon = { Icon(Icons.Outlined.Menu, null) },
                                label = { Text("日志") },
                            )
                        }
                    }
                },
            ) { padding ->
                // 注意：Scaffold 的 padding 已包含状态栏 inset，这里不能再 statusBarsPadding()，否则顶部空一大块
                Column(Modifier.fillMaxSize().padding(padding)) {
                    TopBar(page, onBack = { page = Page.SETTINGS })
                    AnimatedContent(
                        targetState = page,
                        modifier = Modifier.fillMaxSize(),
                        transitionSpec = {
                            val forward = targetState.ordinal > initialState.ordinal
                            val direction = if (forward) 1 else -1
                            (slideInHorizontally(tween(220)) { direction * it / 6 } + fadeIn(tween(180))) togetherWith
                                (slideOutHorizontally(tween(200)) { -direction * it / 8 } + fadeOut(tween(140)))
                        },
                        label = "page",
                    ) { visible ->
                        Column(
                            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                                .padding(horizontal = 20.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            when (visible) {
                                Page.HOME -> if (service == null) Waiting()
                                else Home(
                                    service, state,
                                    fullscreen = { fullscreen = true },
                                    onStart = { startFromUi() },
                                    onGuide = {
                                        guide = VendorGuides.forSender(CarLifeSource.primary(this@MainActivity))
                                    },
                                    onScan = { scan() },
                                    onShow = { title, message, url -> detail = Detail(title, message, url = url) },
                                )
                                Page.SETTINGS -> Settings(
                                    state = state, idle = idle, accelerated = accelerated,
                                    onScan = { scan() },
                                    onPickActivity = {
                                        activityPicker = SenderRouter.activities(
                                            this@MainActivity, CarLifeSource.primary(this@MainActivity),
                                        )
                                    },
                                    onDiagnose = { diagnoseCarLife() },
                                    onGuide = {
                                        guide = VendorGuides.forSender(CarLifeSource.primary(this@MainActivity))
                                    },
                                    onDonate = { page = Page.DONATE },
                                    onAccelerated = {
                                        accelerated = it
                                        GithubFetch.setAccelerated(this@MainActivity, it)
                                    },
                                    service = service,
                                    onCheck = { check(true) }, checking = checking,
                                    ports = ports, probing = probing,
                                    onShow = { title, message, url -> detail = Detail(title, message, url = url) },
                                )
                                Page.LOGS -> Logs(state, service)
                                Page.DONATE -> Donation()
                            }
                            Spacer(Modifier.height(12.dp))
                        }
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
                            openCarLife(this@MainActivity, target)
                            target.startCarLife(withInstrument = withInstrument)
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
                            openCarLife(this@MainActivity, target)
                            target.startCarLife(withInstrument = withInstrument)
                        }
                    }) { Text("不再提示") }
                },
            )
        }

        activityPicker?.let { options ->
            AlertDialog(
                onDismissRequest = { activityPicker = null },
                title = { Text("选择车联页面") },
                text = {
                    Column(
                        Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            "自动打开的页面不对时逐个试；找到能出车联界面的那个后，回来正常启动即可。" +
                                "带 (private) 的没有导出，系统不允许外部打开。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        options.forEach { option ->
                            TextButton(
                                enabled = option.exported,
                                onClick = {
                                    val opened = Launch.component(
                                        this@MainActivity, option.packageName, option.activity, null,
                                    ) { service?.record(it) }
                                    service?.record(
                                        (if (opened) "[SENDER] 已打开 " else "[SENDER] 打不开 ") +
                                            option.packageName + "/" + option.activity,
                                    )
                                    activityPicker = null
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    (if (option.exported) "" else "(private) ") +
                                        option.activity.substringAfterLast('.'),
                                )
                            }
                        }
                        if (options.isEmpty()) Text("没有读到可见的 Activity")
                    }
                },
                confirmButton = { TextButton(onClick = { activityPicker = null }) { Text("关闭") } },
            )
        }
    }

    // ------------------------------------------------------------------ 顶部与通用件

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
                if (page == Page.DONATE) {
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
                        Page.SETTINGS -> "设置"
                        Page.LOGS -> "日志"
                        Page.DONATE -> "捐赠"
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
        Card {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("正在启动投屏服务…", style = MaterialTheme.typography.bodyMedium)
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
            Modifier.padding(start = 4.dp, top = 4.dp),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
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
                        .clip(RoundedCornerShape(16.dp)).background(UiColor(0xFF0B0D12)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (state.carLifeRunning) {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { PreviewView(it, service) },
                        )
                        Text(
                            "源画面 ${state.width}×${state.height}",
                            modifier = Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = 10.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = UiColor.White.copy(alpha = 0.35f),
                        )
                        Surface(
                            modifier = Modifier.align(Alignment.TopEnd).padding(10.dp),
                            shape = CircleShape,
                            color = UiColor.Black.copy(alpha = 0.45f),
                        ) {
                            Text(
                                if (state.outputRunning) "投送中" else "未投送",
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
                        if (state.carLifeRunning) "停止 " + (source?.title ?: "车联")
                        else "启动 " + (source?.title ?: "车联"),
                        style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                }
                if (!state.carLifeRunning) {
                    Text(
                        "默认把当前 Wi-Fi 当作仪表；要换仪表就扫码连接它的热点。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (state.connected) {
                        NetworkStatus.carWifiWarning(this@MainActivity)?.let { warning ->
                            Text(
                                warning,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = onScan,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        Text("扫码连接仪表 Wi-Fi")
                    }
                    TextButton(
                        onClick = { openCarLife(this@MainActivity, service) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("打开 " + (source?.title ?: "车联 App") + "（自动打开失败时用）")
                    }
                    TextButton(
                        onClick = {
                            openCarLife(this@MainActivity, service)
                            service.startCarLife(withInstrument = false)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("只在本机预览（不连仪表）")
                    }
                } else if (!state.carLifeFirstFrame) {
                    TextButton(
                        onClick = {
                            openCarLife(this@MainActivity, service)
                            service.reconnectCarLife()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("重新连接 CarLife（一直没画面时用）")
                    }
                }
            }
        }

        Card {
            Item("仪表", if (state.connected) "已连接" else if (state.connecting) "连接中…" else "未连接")
            if (!state.connected && !state.connecting) {
                Separator()
                Item("连接当前 Wi-Fi 上的仪表", "已加入仪表热点时点这里") { service.connectWifi() }
            }
            if (state.connected) {
                Separator()
                Item("断开仪表", null) { service.disconnect() }
                Separator()
                Item(
                    if (state.outputRunning) "停止投送" else "投送到仪表",
                    if (state.outputRunning) "进行中" else null,
                    enabled = state.carLifeRunning || state.outputRunning,
                ) {
                    if (state.outputRunning) service.pauseOutput() else service.startOutput(false)
                }
            }
        }
    }

    // ------------------------------------------------------------------ 设置

    @Composable
    private fun Settings(
        state: ProjectionState,
        idle: Boolean,
        accelerated: Boolean,
        onScan: () -> Unit,
        onPickActivity: () -> Unit,
        onDiagnose: () -> Unit,
        onGuide: () -> Unit,
        onDonate: () -> Unit,
        onAccelerated: (Boolean) -> Unit,
        service: ProjectionService?,
        onCheck: () -> Unit,
        checking: Boolean,
        ports: String,
        probing: Boolean,
        onShow: (String, String, String?) -> Unit,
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
            Separator()
            Item("连接说明", CarLifeSource.primary(this@MainActivity)?.title ?: "按手机品牌") { onGuide() }
        }

        Card {
            var ipEdit by remember { mutableStateOf<String?>(null) }
            Item("仪表 IP", if (state.dashIp.isBlank()) "自动（网关）" else state.dashIp) {
                ipEdit = if (state.dashIp.isBlank()) "" else state.dashIp
            }
            ipEdit?.let { text ->
                val valid = text.isBlank() || text.trim().matches(Regex("(?:\\d{1,3}\\.){3}\\d{1,3}"))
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
                                "自动 = 当前 Wi-Fi 的网关。若仪表不在网关地址（探测 10930 一直 ECONNREFUSED），" +
                                    "就在这里手填仪表 IP。",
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
            Separator()
            Item(
                "探测车机尺寸",
                state.dashProbeResult.ifBlank { "不知道 CarLife 填多少时点一次" },
                enabled = service != null && !state.carLifeRunning,
            ) { service?.probeDashboardSize() }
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
            Separator()
            Item("CarLife 源", "${state.width}×${state.height}")
            Separator()
            Item("仪表画布", "${state.dashWidth}×${state.dashHeight}")
            Separator()
            Item(
                "显示区域",
                if (state.outputArea.isEmpty()) "默认（无留白）" else state.outputArea.encode(),
            ) { editingArea = true }
        }

        Section("投屏")
        Card {
            if (state.connected) {
                Item("断开仪表", null) { service?.disconnect() }
                Separator()
            } else {
                Item("连接当前 Wi-Fi 上的仪表", "已加入仪表热点时点这里") { service?.connectWifi() }
                Separator()
            }
            Item(
                "省电策略",
                "设为无限制",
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
            Separator()
            Item("清除学习尺寸", state.learned.ifBlank { "暂无" }, enabled = service != null) {
                service?.clearLearned()
            }
            Separator()
            var audioMenu by remember { mutableStateOf(false) }
            var audioMode by remember { mutableStateOf(AudioRoute.get(this@MainActivity)) }
            Box {
                Item("声音输出", audioMode.label) { audioMenu = true }
                DropdownMenu(audioMenu, { audioMenu = false }) {
                    AudioRoute.Mode.entries.forEach { mode ->
                        DropdownMenuItem(text = { Text(mode.label) }, onClick = {
                            AudioRoute.set(this@MainActivity, mode)
                            audioMode = mode
                            service?.record("声音输出：" + mode.label + "（下次音频启动生效）")
                            audioMenu = false
                        })
                    }
                }
            }
            Separator()
            Item("修复蓝牙音乐", "投屏后没声音时点一次") {
                val result = AudioRouteFix.fix(this@MainActivity)
                service?.record(result)
                android.widget.Toast.makeText(this@MainActivity, result, android.widget.Toast.LENGTH_LONG).show()
            }
            Separator()
            Item("声音没声？", "车联 App 里关闭「互联通道传输音频」") {
                onShow(
                    "投屏没声音",
                    "最快的办法：在智慧车载（Car+）/ CarWith / 车联 App 的设置里关闭「互联通道传输音频」，" +
                        "把声音输出改成手机或蓝牙；需要车机出声时再打开。\n\n" +
                        "HondaDash 只负责投视频；关闭后手机的音乐、导航会继续走手机扬声器或耳机。\n\n" +
                        "如果已经关闭还是没声，再点「修复蓝牙音乐」复位音频通道。",
                    null,
                )
            }
            Separator()
            Item("手机网络", NetworkStatus.summary(this@MainActivity)) {
                val warning = NetworkStatus.carWifiWarning(this@MainActivity)
                onShow(
                    "手机网络",
                    buildString {
                        appendLine("当前：" + NetworkStatus.summary(this@MainActivity))
                        appendLine()
                        if (warning != null) {
                            appendLine(warning)
                            appendLine()
                        }
                        appendLine("车机热点只用来投屏，不要让它当手机上网的默认网络。")
                        appendLine("如果手机没网：")
                        appendLine("1. 打开系统「移动数据」；")
                        appendLine("2. 系统 Wi-Fi 里点车机热点，关闭「自动连接」或「智能切换移动数据」；")
                        appendLine("3. 扫码连接时本应用申请的是本地网络，不会接管其它 App 的上网；")
                        append("4. 仍然不行时，先开移动数据，再连车机热点。")
                    },
                    null,
                )
            }
        }

        Section("更新")
        Card {
            Item(
                "GitHub 加速",
                if (accelerated) "已开启" else "直连",
                trailing = { Switch(accelerated, onCheckedChange = onAccelerated) },
            )
            Separator()
            Item(if (checking) "正在检查…" else "检查更新", enabled = !checking) { onCheck() }
        }

        Section("诊断")
        Card {
            Item("车联诊断", if (probing) "探测中…" else ports, enabled = !probing) { onDiagnose() }
            Separator()
            Item("选择车联页面…", "自动打开不对时逐个试") { onPickActivity() }
        }

        Section("关于")
        Card {
            Item("版本", BuildConfig.VERSION_NAME) {
                onShow(
                    "关于 " + Brand.NAME,
                    "${Brand.NAME} · 基于 CarWithin 修改 · AGPL-3.0\n本田仪表投屏，需要手机端有 CarLife 内核的车联 App。",
                    null,
                )
            }
            Separator()
            Item("捐赠支持开发", "请作者喝杯咖啡") { onDonate() }
            Separator()
            Item("GitHub 项目", "打开") { open(AndroidUpdates.REPO) }
            Separator()
            Item("抖音", Brand.DOUYIN_NAME) { openDouyin() }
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
            Item("导出为文件", "分享", enabled = service != null) { service?.exportDiagnostics() }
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
                    state.logs.forEach {
                        Text(it, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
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
    private fun openCarLife(activity: Activity, service: ProjectionService) {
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
        if (CarLifeProbe.portOpen(7240, 120)) {
            service.record("[SENDER] 7240 已在监听（" + CarLifeProbe.ownerLabel(activity) + "），仍打开界面")
        }
        val opened = SenderRouter.launch(activity, size, force = true) { service.record(it) }
        if (!opened) {
            if (chosen != null) {
                service.record("[SENDER] " + chosen.title + " 已安装但自动打开失败；请在桌面或系统设置里手动打开")
                android.widget.Toast.makeText(
                    activity, "请在桌面手动打开 " + chosen.title, android.widget.Toast.LENGTH_LONG,
                ).show()
            } else {
                service.record("[SENDER] 没有可打开的车联组件；请安装小米 CarWith、荣耀车联、vivo 智能车载、OPPO Car+ 或百度 CarLife+")
                android.widget.Toast.makeText(activity, "未检测到可用的车联 App", android.widget.Toast.LENGTH_LONG).show()
            }
        } else {
            service.record("[SENDER] 已请求打开：" + (chosen?.title ?: "车联"))
            lastSourceLaunchAt = SystemClock.elapsedRealtime()
            val sender = chosen
            lifecycleScope.launch {
                delay(2_500)
                val open = withContext(Dispatchers.IO) { CarLifeProbe.open() }
                if (isFinishing) return@launch
                if (open.isNotEmpty()) {
                    // 车联已经开始监听：像参考实现一样自动回到本应用（车联界面留在后台）。
                    if (!resumed) returnToApp(service)
                    return@launch
                }
                val hint = VendorGuides.forSender(sender)
                launchHint = LaunchHint(
                    hint.title,
                    buildString {
                        hint.steps.forEachIndexed { index, step -> appendLine("${index + 1}. $step") }
                        hint.note?.let { appendLine(); appendLine(it) }
                        appendLine()
                        append("HondaDash 会继续等待最多 3 分钟，连上后自动投屏。")
                    },
                    action = if (hint.openSettings) {
                        { openCarLife(this@MainActivity, service) }
                    } else {
                        null
                    },
                    actionLabel = "打开车联 App",
                )
            }
        }
    }

    /** 把 HondaDash 拉回前台。后台启动 Activity 可能被系统拦截，失败时还有常驻通知可点。 */
    private fun returnToApp(service: ProjectionService) {
        service.record("[SENDER] 车联已在监听，返回 HondaDash")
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

    private fun settingsSsid(): String =
        getSharedPreferences("projection", MODE_PRIVATE).getString("dash_ssid", "").orEmpty()

    private fun guideKey(sender: Sender?): String = "vendorGuideShown." + (sender?.id ?: "generic")

    private fun shouldShowGuide(sender: Sender?): Boolean =
        !getSharedPreferences("projection", MODE_PRIVATE).getBoolean(guideKey(sender), false)

    private fun markGuideSeen(sender: Sender?) {
        getSharedPreferences("projection", MODE_PRIVATE).edit()
            .putBoolean(guideKey(sender), true).apply()
    }
}

private class PreviewView(context: Context, private val service: ProjectionService) :
    SurfaceView(context), SurfaceHolder.Callback {
    private var surface: android.view.Surface? = null
    private var dragging = false
    private var lastX = 0f
    private var lastY = 0f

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
        cancelTouch()
        surface?.let(service::detachPreview)
        surface = null
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragging = send(event, MotionEvent.ACTION_DOWN)
                if (dragging) parent.requestDisallowInterceptTouchEvent(true)
                return dragging
            }
            MotionEvent.ACTION_MOVE -> if (dragging) send(event, MotionEvent.ACTION_MOVE)
            MotionEvent.ACTION_UP -> {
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

    private fun send(event: MotionEvent, action: Int): Boolean {
        if (width <= 0 || height <= 0) return false
        lastX = (event.x / width).coerceIn(0f, 1f)
        lastY = (event.y / height).coerceIn(0f, 1f)
        return service.touch(action, lastX, lastY)
    }

    private fun cancelTouch() {
        if (dragging) {
            service.touch(MotionEvent.ACTION_UP, lastX, lastY)
            parent?.requestDisallowInterceptTouchEvent(false)
            dragging = false
        }
    }
}
