package com.hondadash.app

import android.content.Context
import android.os.Build
import android.os.SystemClock
import java.util.Locale

/**
 * 按手机品牌给 [Sender] 排序，并负责「要不要拉起、拉起谁、多久内不重复拉」。
 *
 * <p>排序规则：命中品牌关键字的排第一，其余按 [ALL] 顺序，百度 CarLife 永远兜底。
 * 这样同一份 APK 在小米上优先 CarWith、在荣耀上优先荣耀车联、在其它机型上退回 CarLife。
 */
internal object SenderRouter {

    val ALL: List<Sender> = listOf(
        CarWithSender,
        HonorSender,
        VivoSender,
        CarPlusSender,
        CarLifeSender,
    )

    private const val PREFS = "carlife_source"
    private const val KEY = "package"

    private var lastLaunchAt = 0L
    @Volatile private var cachedInstalled: List<Sender>? = null
    @Volatile private var cachedAt = 0L

    fun ordered(context: Context): List<Sender> {
        val identity = (Build.BRAND + " " + Build.MANUFACTURER).lowercase(Locale.ROOT)
        val preferred = ALL.firstOrNull { sender ->
            sender.brandKeys.any { identity.contains(it) }
        }
        // 品牌首选 > 其它能用的 > 百度 CarLife（能用的排前面）> 用不了的旧版本
        return ALL.sortedWith(
            compareByDescending<Sender> { it == preferred && it.canLaunch(context) }
                .thenByDescending { it.canLaunch(context) }
                .thenByDescending { it.id != CarLifeSender.id },
        )
    }

    /** 已安装的车联 App，顺序即优先级。2 秒缓存：避免 Compose 重组时反复查 PackageManager。 */
    fun installed(context: Context): List<Sender> {
        val now = SystemClock.elapsedRealtime()
        val cached = cachedInstalled
        if (cached != null && now - cachedAt < 2_000) return cached
        val result = ordered(context).filter { it.isInstalled(context) }
        cachedInstalled = result
        cachedAt = now
        return result
    }

    fun invalidate() {
        cachedInstalled = null
    }

    /** 自动挑选：第一个已安装且当前版本能拉起车联页的。 */
    fun detect(context: Context): Sender? =
        installed(context).firstOrNull { it.canLaunch(context) } ?: installed(context).firstOrNull()

    /**
     * 用户手选的来源。
     *
     * <p>兼容旧版本：老版本存的是包名，新版本存 [Sender.id]，两种都能匹配。
     */
    fun selected(context: Context): Sender? {
        val stored = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
            ?: return null
        return installed(context).firstOrNull { it.id == stored || it.packages.contains(stored) }
    }

    fun select(context: Context, sender: Sender?) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY, sender?.id)
            .apply()
        invalidate()
    }

    /** 实际会用的来源：手选优先，否则自动。 */
    fun primary(context: Context): Sender? = selected(context) ?: detect(context)

    fun describe(context: Context): String {
        selected(context)?.let { return "手动 · " + it.title }
        detect(context)?.let { return "自动 · " + it.title }
        return "未检测到车联 App"
    }

    /**
     * 拉起车联 App，但**先确认本机 CarLife 引擎是否已经在监听**：
     * 已经在跑就别再拉起，否则会把用户正在用的车联界面顶掉。
     *
     * @return true 表示「引擎已就绪」或「已成功拉起」，可以继续等端口。
     */
    fun launch(
        context: Context,
        size: Pair<Int, Int>? = null,
        force: Boolean = false,
        log: (String) -> Unit,
    ): Boolean {
        // force = 用户明确点了「启动 / 扫码」：即使 CarLife 引擎已在后台监听，也要把界面拉到前台。
        if (!force && CarLifeProbe.portOpen(7240, 120)) {
            log("[SENDER] 本机 CarLife 已在监听 7240，不再拉起")
            return true
        }
        if (force && CarLifeProbe.portOpen(7240, 120)) {
            log("[SENDER] 7240 已在监听（" + CarLifeProbe.ownerLabel(context) + "），按用户操作打开界面")
        }
        val now = SystemClock.elapsedRealtime()
        if (!force && lastLaunchAt != 0L && now - lastLaunchAt < 5_000) {
            log("[SENDER] 发送端刚已拉起，跳过重复启动")
            return true
        }
        val sender = primary(context) ?: detect(context)
        if (sender == null) {
            log("[SENDER] 未安装车联 App：请安装小米 CarWith、荣耀车联、vivo 智能车载、OPPO Car+ 或百度 CarLife+")
            return false
        }
        log("[SENDER] 使用 " + sender.title + "（" + sender.id + "）")
        val launched = sender.launch(context, size, log)
        if (launched) lastLaunchAt = SystemClock.elapsedRealtime()
        return launched
    }

    data class ActivityOption(val packageName: String, val activity: String, val exported: Boolean)

    /** 当前来源的所有 Activity，供「手动选择车联页面」兜底（按 carlife/连接/驾驶等关键词排序）。 */
    fun activities(context: Context, sender: Sender?): List<ActivityOption> {
        val target = sender ?: primary(context) ?: return emptyList()
        return target.packages
            .distinct()
            .flatMap { pkg ->
                runCatching {
                    context.packageManager
                        .getPackageInfo(pkg, android.content.pm.PackageManager.GET_ACTIVITIES)
                        .activities.orEmpty()
                }.getOrDefault(emptyArray())
                    .map { ActivityOption(pkg, it.name, it.exported) }
            }
            .distinctBy { it.packageName + "/" + it.activity }
            .sortedWith(
                compareByDescending<ActivityOption> { it.exported }
                    .thenByDescending { Launch.score(it.activity) }
                    .thenBy { it.activity },
            )
    }

    /** 只拉起，不改变用户手选的来源；供「打开车联 App」按钮使用。 */
    fun launchSelected(context: Context, log: (String) -> Unit): Boolean {
        val sender = primary(context) ?: return false
        return sender.launch(context, null, log)
    }
}
