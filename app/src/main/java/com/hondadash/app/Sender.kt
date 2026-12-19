package com.hondadash.app

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.SystemClock
import java.util.Locale

/**
 * 一台手机上的「车机互联」启动器。
 *
 * <p>本应用不需要为每家厂商实现投屏协议：小米 CarWith、荣耀车联、vivo 智能车载、OPPO Car+
 * 最终都跑百度 CarLife 的手机端内核，所以这里只负责**把厂商的无线连接页拉起来**，让它的
 * CarLife 开始在 `127.0.0.1:7240…9440` 上监听，剩下的交给 [CarLifeLink]。
 *
 * <p>能力边界写在 [CarLinkEcosystem]：纯 ICCOA（不带 CarLife 内核）/ HiCar 无法对接。
 */
internal interface Sender {
    /** 稳定标识，用于记住用户手选的来源。 */
    val id: String
    val title: String
    /** 任一包已安装即可认为可用。 */
    val packages: List<String>
    /** 给用户看的引导文案。 */
    val hint: String
    /** 命中 Build.BRAND / MANUFACTURER 时排到最前。 */
    val brandKeys: List<String>

    /** 手机端 CarLife 宿主协议特征：OPPO 等默认 4.0，小米 CarWith 4.1 且延后开通道。 */
    val protocolMinor: Int get() = 0
    val defersChannels: Boolean get() = false
    val officialDeviceInfo: Boolean get() = false

    fun isInstalled(context: Context): Boolean

    /**
     * 这个版本能不能真的把「无线连接」相关页拉起来。
     * 默认等于已安装；小米 CarWith 1.0.18 这类没有 CarLife 页/启动入口的版本会被判为不可用，
     * 自动选择时排到百度 CarLife+ 之后。
     */
    fun canLaunch(context: Context): Boolean = isInstalled(context)

    /** @return 是否真的拉起了一个界面。 */
    fun launch(context: Context, size: Pair<Int, Int>?, log: (String) -> Unit): Boolean
}

/** 拉起 Activity 的通用动作：硬编码入口 → 已安装 App 的 Activity 打分 → launch intent。 */
internal object Launch {

    /** NEW_TASK + RESET_TASK_IF_NEEDED：从 Service/后台拉起时必须带 NEW_TASK。 */
    private const val FLAGS = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED

    fun installed(context: Context, pkg: String): Boolean =
        runCatching { context.packageManager.getPackageInfo(pkg, 0) }.isSuccess

    fun component(
        context: Context,
        pkg: String,
        activity: String,
        size: Pair<Int, Int>?,
        log: (String) -> Unit,
    ): Boolean {
        val intent = Intent().setComponent(ComponentName(pkg, activity)).addFlags(FLAGS)
        size?.let { putSize(intent, it.first, it.second) }
        return start(context, intent, "$pkg/$activity", log)
    }

    /** 带 Intent extras 的入口（OPPO 的连接引导页需要 protocol_type/connect_type）。 */
    fun componentExtras(
        context: Context,
        pkg: String,
        activity: String,
        extras: Map<String, Any>,
        size: Pair<Int, Int>?,
        log: (String) -> Unit,
    ): Boolean {
        val intent = Intent().setComponent(ComponentName(pkg, activity)).addFlags(FLAGS)
        extras.forEach { (key, value) ->
            when (value) {
                is Int -> intent.putExtra(key, value)
                is Boolean -> intent.putExtra(key, value)
                is String -> intent.putExtra(key, value)
            }
        }
        size?.let { putSize(intent, it.first, it.second) }
        return start(context, intent, "$pkg/$activity", log)
    }

    fun app(context: Context, pkg: String, size: Pair<Int, Int>?, log: (String) -> Unit): Boolean {
        val intent = runCatching { context.packageManager.getLaunchIntentForPackage(pkg) }.getOrNull()
        if (intent != null) {
            intent.addFlags(FLAGS)
            size?.let { putSize(intent, it.first, it.second) }
            return start(context, intent, "$pkg（启动入口）", log)
        }
        // 没有 launch intent 的系统 App：显式解析 MAIN/LAUNCHER，逐个尝试。
        val launchables = runCatching {
            context.packageManager.queryIntentActivities(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(pkg), 0,
            )
        }.getOrDefault(emptyList())
        if (launchables.isEmpty()) {
            log("[SENDER] $pkg 没有可用的启动入口")
            return false
        }
        for (info in launchables) {
            if (component(context, pkg, info.activityInfo.name, size, log)) return true
        }
        return false
    }

    /** 深链 / URI（例如 vivo 的 Jovi InCar 设置首页）。 */
    fun uri(
        context: Context,
        pkg: String,
        value: String,
        size: Pair<Int, Int>?,
        log: (String) -> Unit,
    ): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(value))
            .setPackage(pkg)
            .addFlags(FLAGS)
        size?.let { putSize(intent, it.first, it.second) }
        return start(context, intent, "$pkg（$value）", log)
    }

    /** 有些厂商只暴露一个 action（例如 vivo 的 CARLIFE_WLAN）。 */
    fun action(
        context: Context,
        pkg: String,
        action: String,
        size: Pair<Int, Int>?,
        log: (String) -> Unit,
    ): Boolean {
        val intent = Intent(action).setPackage(pkg).addFlags(FLAGS)
        size?.let { putSize(intent, it.first, it.second) }
        return start(context, intent, "$pkg（$action）", log)
    }

    fun launcherIntent(context: Context, pkg: String): Intent? =
        runCatching { context.packageManager.getLaunchIntentForPackage(pkg) }.getOrNull()

    fun launcherActivities(context: Context, pkg: String): List<ActivityInfo> = runCatching {
        context.packageManager.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(pkg), 0,
        ).map { it.activityInfo }
    }.getOrDefault(emptyList())

    /** 指定包是否声明了其中某个 Activity（不需要能启动，只用来判断版本）。 */
    fun hasAnyActivity(context: Context, pkg: String, names: List<String>): Boolean {
        if (names.isEmpty()) return false
        val declared = runCatching {
            context.packageManager.getPackageInfo(pkg, PackageManager.GET_ACTIVITIES).activities.orEmpty()
                .map { it.name }
                .toSet()
        }.getOrDefault(emptySet())
        return names.any { it in declared }
    }

    /** 没有已知入口时，按 Activity 名字打分挑一个最像「无线连接」的。 */
    fun best(context: Context, pkg: String, size: Pair<Int, Int>?, log: (String) -> Unit): Boolean {
        val activities: Array<ActivityInfo> = runCatching {
            context.packageManager.getPackageInfo(pkg, PackageManager.GET_ACTIVITIES).activities
        }.getOrNull() ?: emptyArray()
        val ranked = activities
            .filter { it.exported && it.name.isNotBlank() }
            .sortedByDescending { score(it.name) }
            .take(12)
        for (activity in ranked) {
            if (component(context, pkg, activity.name, size, log)) return true
        }
        val visible = activities.map { it.name + if (it.exported) "" else "(private)" }
        log("[SENDER] $pkg 可见 Activity：" + (visible.take(40).joinToString(", ").ifBlank { "无" }))
        return app(context, pkg, size, log)
    }

    fun score(name: String): Int {
        val value = name.lowercase(Locale.ROOT)
        var score = 0
        if ("carlife" in value) score += 8
        if ("pair" in value) score += 6
        if ("connect" in value) score += 5
        if ("wireless" in value) score += 4
        if ("wlan" in value || "wifi" in value) score += 3
        if ("guide" in value) score += 2
        if ("main" in value || "home" in value) score += 1
        if ("settings" in value) score -= 2
        return score
    }

    /**
     * 把画布尺寸塞进常见参数名。系统车联 App 若支持被外部指定分辨率（OPPO Car+ 的自定义分辨率
     * 就是走这套），会直接采用；不认识的键会被忽略，无副作用。
     */
    fun putSize(intent: Intent, width: Int, height: Int) {
        val pairs = listOf(
            "width" to width, "height" to height,
            "screenWidth" to width, "screenHeight" to height,
            "displayWidth" to width, "displayHeight" to height,
            "videoWidth" to width, "videoHeight" to height,
            "dpi" to 0,
        )
        pairs.forEach { (key, value) -> intent.putExtra(key, value) }
        intent.putExtra("resolution", "${width}x$height")
        intent.putExtra("screenSize", "${width}x$height")
    }

    private fun start(context: Context, intent: Intent, label: String, log: (String) -> Unit): Boolean =
        runCatching {
            context.startActivity(intent)
            log("[SENDER] 已打开 $label")
            true
        }.getOrElse { failure ->
            log("[SENDER] $label 打不开：" + (failure.message ?: failure.javaClass.simpleName))
            false
        }

    /** 启动前核对组件存在、已启用、已导出且所需权限已授予，避免 startActivity 成功但界面不出现。 */
    fun startChecked(context: Context, intent: Intent, label: String, log: (String) -> Unit): Boolean {
        val ok = runCatching {
            val info = intent.resolveActivityInfo(context.packageManager, 0) ?: return@runCatching false
            val app = info.applicationInfo
            info.enabled && info.exported && (app == null || app.enabled) &&
                (info.permission == null ||
                    context.checkSelfPermission(info.permission) == PackageManager.PERMISSION_GRANTED)
        }.getOrDefault(false)
        if (!ok) {
            log("[SENDER] $label 不可用（组件不存在、未导出、未启用或无权限）")
            return false
        }
        return start(context, intent, label, log)
    }

    /** 查询所有有桌面入口的应用（配合 Android 11+ `<queries>` 里的 MAIN/LAUNCHER）。 */
    fun launcherPackages(context: Context): List<Pair<String, String>> = runCatching {
        context.packageManager.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0,
        ).mapNotNull { info ->
            val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
            val label = runCatching { info.loadLabel(context.packageManager).toString() }.getOrDefault("")
            pkg to label
        }.distinctBy { it.first }
    }.getOrDefault(emptyList())
}

/** 小米 CarWith：内置 CarLife 内核，入口在 `com.carwith.launcher.settings.phone.*`。 */
internal object CarWithSender : Sender {
    override val id = "carwith"
    override val title = "小米 CarWith"
    override val packages = listOf("com.miui.carlink", "com.miui.carwith", "com.xiaomi.carwith")
    override val brandKeys = listOf("xiaomi", "redmi", "poco")
    override val hint = "在小米 CarWith 里进入「CarLife → 无线连接」"
    // CarWith 4.1：在收到 HU 版本前不开放 VIDEO..DATA；设备信息走官方字段，且需要固定分辨率。
    override val protocolMinor = 1
    override val defersChannels = true
    override val officialDeviceInfo = true

    // HyperOS 实测无线 CarLife 界面导出为 CarlifeAdbActivity；UCAR_CONNECT_SETTINGS 在旧版
    // 只到蓝牙配对页、新版甚至不导出，所以放在后面兜底。其余 UCar* 是各版本可能的主页/连接页。
    private val entries = listOf(
        // CarWith 4.0.23（HyperOS）实测：这个入口直接打开百度 CarLife 无线连接页。
        "com.miui.carlink.castfwk.usb.CarlifeAdbActivity",
        "com.carwith.launcher.settings.phone.UCarScreenSettingsActivity",
        "com.carwith.launcher.settings.phone.UCarConnectInfoActivity",
        "com.carwith.launcher.settings.phone.UCarSettingsActivity",
        "com.carwith.launcher.settings.phone.UCarMainActivity",
        "com.carwith.launcher.settings.phone.UCarConnectActivity",
        "com.carwith.launcher.settings.phone.UCarHomeActivity",
        // 部分新版本 CarWith 的投屏入口（1.0.18 没有，会自动跳过）
        "com.carwith.launcher.settings.phone.carlife.CarLifeWirelessConnectActivity",
        "com.carwith.launcher.settings.phone.carlife.CarLifeWlanConnectActivity",
        "com.carwith.launcher.settings.phone.carlife.CarLifeConnectActivity",
    )
    private val homeAction = "miui.intent.action.UCAR_APP_SETTINGS"

    override fun isInstalled(context: Context) = packages.any { Launch.installed(context, it) }

    override fun canLaunch(context: Context): Boolean {
        if (!isInstalled(context)) return false
        val pkg = packages.firstOrNull { Launch.installed(context, it) } ?: return false
        // 新版本有 CarLife*Activity；或至少有 App 启动入口；两者都没有就是 1.0.18 这类旧版本。
        val carLifeEntries = entries.filter { it.contains("carlife", ignoreCase = true) }
        return Launch.hasAnyActivity(context, pkg, carLifeEntries) ||
            Launch.launcherIntent(context, pkg) != null ||
            Launch.launcherActivities(context, pkg).isNotEmpty()
    }

    override fun launch(context: Context, size: Pair<Int, Int>?, log: (String) -> Unit): Boolean {
        val installed = packages.filter { Launch.installed(context, it) }
        if (installed.isEmpty()) {
            log("[SENDER] 小米 CarWith（${packages.first()}）未安装")
            return false
        }
        for (pkg in installed) {
            for (activity in entries) {
                if (Launch.component(context, pkg, activity, size, log)) return true
            }
            if (Launch.action(context, pkg, homeAction, size, log)) return true
            if (Launch.best(context, pkg, size, log)) return true
        }
        // CarWith 页面都打不开时，退回百度 CarLife 组件（QITOU 同样兜底）
        if (CarLifeSender.launch(context, size, log)) {
            log("[SENDER] 已退回百度 CarLife 组件")
            return true
        }
        return false
    }
}

/** 荣耀车联：必须从 `com.hihonor.auto` 的「连接」页进入；CarLife+ 荣耀版单独启动只有欢迎页。 */
internal object HonorSender : Sender {
    override val id = "honor"
    override val title = "荣耀车联"
    override val packages = listOf(
        "com.hihonor.auto", "com.baidu.carlife.honor",
        "com.hihonor.carlink", "com.hihonor.carplus", "com.honor.carlink",
    )
    override val brandKeys = listOf("honor", "hihonor")
    override val hint = "在荣耀车联里点「开始连接」，等出桌面再返回"

    override fun isInstalled(context: Context) = packages.any { Launch.installed(context, it) }

    override fun launch(context: Context, size: Pair<Int, Int>?, log: (String) -> Unit): Boolean {
        // 荣耀车联无线引导页（MotoLife 的入口），比 ManagerActivity 更直接
        if (Launch.installed(context, "com.hihonor.auto")) {
            if (Launch.component(
                    context, "com.hihonor.auto",
                    "com.hihonor.auto.carlifeplus.connect.wlan.WlanGuideActivity", size, log,
                )
            ) return true
            val intent = Intent("com.hihonor.auto.action.CAR_LIFE_MANAGER_VIEW")
                .setComponent(ComponentName("com.hihonor.auto", "com.hihonor.auto.settings.ManagerActivity"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            size?.let { Launch.putSize(intent, it.first, it.second) }
            val opened = runCatching { context.startActivity(intent); true }.getOrElse { false }
            if (opened) {
                log("[SENDER] 已打开荣耀车联连接页")
                return true
            }
            log("[SENDER] 荣耀车联连接页被拒，改试 SupportCarList")
            if (Launch.component(
                    context, "com.hihonor.auto",
                    "com.hihonor.auto.SupportCarListActivity", size, log,
                )
            ) return true
        }
        if (Launch.installed(context, "com.baidu.carlife.honor")) {
            val opened = Launch.component(
                context, "com.baidu.carlife.honor", "com.baidu.carlife.CarlifeActivity", size, log,
            )
            if (opened) {
                log("[SENDER] 注意：CarLife+ 荣耀版直接启动只有欢迎页，出画面要从荣耀车联进")
                return true
            }
        }
        return Launch.best(context, "com.hihonor.auto", size, log) ||
            Launch.best(context, "com.baidu.carlife.honor", size, log)
    }
}

/** vivo / iQOO 智能车载（Jovi InCar）：兼容不同 OriginOS 版本的包名与入口。 */
internal object VivoSender : Sender {
    override val id = "vivo"
    override val title = "vivo 智能车载"
    private val knownPackages = listOf(
        "com.vivo.carlauncher", "com.vivo.car.networking", "com.vivo.carlink",
        "com.vivo.car", "com.vivo.incar",
    )
    override val packages = knownPackages
    override val brandKeys = listOf("vivo", "iqoo")
    override val hint = "在 vivo 智能车载里打开「无线连接 / 开始连接」"
    private const val VIVO_WLAN_ACTION = "vivo.carlauncher.intent.action.CARLIFE_WLAN"
    private const val VIVO_WLAN_ACTIVITY = "com.vivo.connectguide.activity.connect.CarLifeWlanConnectActivity"
    private const val VIVO_SETTINGS_ACTIVITY = "com.vivo.carlauncher.setting.phone.JoviInCarSettingActivity"

    @Volatile private var cachedPackages: List<String>? = null
    @Volatile private var cachedAt = 0L

    /** 已安装的已知包 + 从桌面入口里按 vivo/iQOO 包名与 Jovi/智能车载标签补捞。 */
    private fun installedPackages(context: Context): List<String> {
        val now = SystemClock.elapsedRealtime()
        cachedPackages?.let { if (now - cachedAt < 2_000) return it }
        val known = knownPackages.filter { Launch.installed(context, it) }
        val extra = Launch.launcherPackages(context).filter { (pkg, label) ->
            val owner = pkg.startsWith("com.vivo.") || pkg.startsWith("com.iqoo.") ||
                pkg.startsWith("com.vivo.") || pkg.contains(".vivo.")
            val looksLikeCar = pkg.contains("car") || pkg.contains("drive") ||
                pkg.contains("incar") || pkg.contains("link") || pkg.contains("launcher")
            val labelHint = label.lowercase(Locale.ROOT).contains("jovi") ||
                label.contains("智能车载") || label.contains("InCar") || label.contains("Jovi")
            owner && (looksLikeCar || labelHint)
        }.map { it.first }
        val result = (known + extra).distinct()
        cachedPackages = result
        cachedAt = now
        return result
    }

    override fun isInstalled(context: Context) = installedPackages(context).isNotEmpty()

    private fun intent(pkg: String, activity: String, action: String? = null): Intent =
        Intent().setComponent(ComponentName(pkg, activity))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            .apply { if (action != null) this.action = action }

    override fun launch(context: Context, size: Pair<Int, Int>?, log: (String) -> Unit): Boolean {
        val installed = installedPackages(context)
        if (installed.isEmpty()) {
            log("[SENDER] vivo 智能车载未安装")
            return false
        }
        val candidates = ArrayList<Pair<Intent, String>>()
        if ("com.vivo.carlauncher" in installed) {
            // 一加/OPPO 等机型实测可用的 WLAN 页：显式组件 + CARLIFE_WLAN action 同时带上。
            candidates += intent("com.vivo.carlauncher", VIVO_WLAN_ACTIVITY, VIVO_WLAN_ACTION) to
                "com.vivo.carlauncher/$VIVO_WLAN_ACTIVITY（CARLIFE_WLAN）"
            candidates += intent("com.vivo.carlauncher", VIVO_SETTINGS_ACTIVITY) to
                "com.vivo.carlauncher/$VIVO_SETTINGS_ACTIVITY"
            Launch.launcherIntent(context, "com.vivo.carlauncher")?.let {
                candidates += it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED) to
                    "com.vivo.carlauncher（启动入口）"
            }
            // 旧版本 Jovi InCar 的桌面 Activity / WLAN 页（没有 action 时兜底）。
            candidates += intent("com.vivo.carlauncher", VIVO_WLAN_ACTIVITY) to
                "com.vivo.carlauncher/$VIVO_WLAN_ACTIVITY"
            candidates += intent("com.vivo.carlauncher", "com.vivo.carlauncher.activity.CarLauncherActivity") to
                "com.vivo.carlauncher/activity.CarLauncherActivity"
        }
        if ("com.vivo.car.networking" in installed) {
            Launch.launcherIntent(context, "com.vivo.car.networking")?.let {
                candidates += it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED) to
                    "com.vivo.car.networking（启动入口）"
            }
            candidates += intent("com.vivo.car.networking", "com.vivo.car.networking.ui.MainActivity") to
                "com.vivo.car.networking/ui.MainActivity"
        }
        for (pkg in installed) {
            if (pkg == "com.vivo.carlauncher" || pkg == "com.vivo.car.networking") continue
            Launch.launcherIntent(context, pkg)?.let {
                candidates += it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED) to
                    "$pkg（启动入口）"
            }
        }
        for ((candidate, label) in candidates) {
            size?.let { Launch.putSize(candidate, it.first, it.second) }
            if (Launch.startChecked(context, candidate, label, log)) return true
        }
        // 没有已知入口：按 Activity 名字打分，再退回应用主入口。
        for (pkg in installed) {
            if (Launch.best(context, pkg, size, log)) return true
        }
        // 最后退回百度 CarLife 组件（部分 vivo 机型只暴露 CarLife 内核）。
        if (CarLifeSender.launch(context, size, log)) {
            log("[SENDER] 已退回百度 CarLife 组件")
            return true
        }
        log("[SENDER] vivo 智能车载入口都打不开，请从桌面手动打开 Jovi InCar")
        return false
    }
}

/** OPPO / 一加 / realme 的智慧车载（Car+ 车联）。 */
internal object CarPlusSender : Sender {
    override val id = "carplus"
    override val title = "OPPO 智慧车载（Car+）"
    override val packages = listOf(
        "com.oplus.ocar", "com.coloros.ocar", "com.oppo.ocar", "com.oplus.car",
        "com.heytap.carplus", "com.oplus.carplus", "com.coloros.ocs.carlink",
        "com.oplus.ocs.carlink", "com.heytap.opluscarlink", "com.oplus.carwith",
    )
    override val brandKeys = listOf("oppo", "oneplus", "realme", "oplus")
    override val hint = "在智慧车载（Car+）里连接，并把自定义分辨率设成仪表尺寸"

    // OnePlus/OPPO 实测：`CarlifeActivity` 会启动 CarLife 内核（端口 7/7）但不一定显示界面；
    // `DriveModeActivity` 是 Car+ 的驾驶模式主页。两个都拉一次：前者起引擎，后者给可见界面。
    private val bootSuffix = ".CarlifeActivity"
    private val uiSuffix = ".smartdrive.shell.DriveModeActivity"
    private val entrySuffixes = listOf(
        ".smartdrive.bluetoothmanager.CarBluetoothActivity",
        ".carmode.CarModeActivity",
        ".settings.connect.WirelessConnectGuideActivity",
        ".settings.connect.ConnectTypeRouteActivity",
        ".settings.XGuiPreferenceActivity",
    )

    override fun isInstalled(context: Context) = packages.any { Launch.installed(context, it) }

    override fun launch(context: Context, size: Pair<Int, Int>?, log: (String) -> Unit): Boolean {
        for (pkg in packages) {
            if (!Launch.installed(context, pkg)) continue
            val booted = Launch.component(context, pkg, pkg + bootSuffix, size, log)
            val shown = Launch.component(context, pkg, pkg + uiSuffix, size, log)
            if (booted || shown) return true
            if (Launch.app(context, pkg, size, log)) return true
            for (suffix in entrySuffixes) {
                // QITOU 实测：连接引导页带上协议/连接类型，直接进无线连接
                val extras = when (suffix) {
                    ".settings.connect.WirelessConnectGuideActivity" -> mapOf("type" to 3, "connect_type" to 1)
                    ".settings.connect.ConnectTypeRouteActivity" -> mapOf("protocol_type" to 3, "connect_type" to 1)
                    else -> emptyMap()
                }
                if (extras.isEmpty()) {
                    if (Launch.component(context, pkg, pkg + suffix, size, log)) return true
                } else if (Launch.componentExtras(context, pkg, pkg + suffix, extras, size, log)) {
                    return true
                }
            }
            if (Launch.best(context, pkg, size, log)) return true
        }
        log("[SENDER] 没有可启动的智慧车载（Car+）")
        return false
    }
}

/** 百度 CarLife 独立 App：所有厂商的兜底。 */
internal object CarLifeSender : Sender {
    override val id = "carlife"
    override val title = "百度 CarLife+"
    override val packages = listOf(
        "com.baidu.carlife", "com.baidu.carlife.custom",
        "com.baidu.carlife.xiaomi", "com.baidu.carlife.vivo",
        "com.baidu.carlife.oppo", "com.baidu.carlife.honor",
    )
    override val brandKeys = emptyList<String>()
    override val hint = "打开百度 CarLife 并进入「车机互联」"

    override fun isInstalled(context: Context) = packages.any { Launch.installed(context, it) }

    override fun launch(context: Context, size: Pair<Int, Int>?, log: (String) -> Unit): Boolean {
        val installed = packages.filter { Launch.installed(context, it) }
        if (installed.isEmpty()) {
            log("[SENDER] 百度 CarLife 未安装")
            return false
        }
        // 参考实现的顺序：先走 App 启动入口（通常会闪一下、启动 CarLife 内核后自己返回），
        // 不行再点名 CarlifeActivity，最后按 Activity 名打分。
        for (pkg in installed) {
            if (Launch.app(context, pkg, size, log)) return true
            if (Launch.component(context, pkg, "com.baidu.carlife.CarlifeActivity", size, log)) return true
            if (Launch.best(context, pkg, size, log)) return true
        }
        return false
    }
}
