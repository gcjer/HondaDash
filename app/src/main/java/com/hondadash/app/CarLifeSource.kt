package com.hondadash.app

import android.content.Context
import android.content.Intent

/**
 * 本机车联 App 的探测。
 *
 * <p>HondaDash 的 CarLife 会话是「假装车机」去连本机 `127.0.0.1` 上的车联组件，
 * 协议按 **OPPO Car+** 逆向。这里只列**用户能启动的车联 App**：
 *
 * <ul>
 *   <li>`com.oplus.ocar` —— OPPO / 一加 的「Car+ 车联」（首选，智慧车载里可自定义分辨率）；</li>
 *   <li>`com.baidu.carlife` —— 百度 CarLife 独立 App（若用户自己装了）。</li>
 * </ul>
 *
 * <p>刻意**不列** `com.baidu.carlife.oppo` 之类的包：那是 Car+ 内部的 CarLife 模块，
 * 没有启动入口，列出来只会让人以为可以单独用。
 */
internal object CarLifeSource {

    data class Component(val packageName: String, val title: String, val activity: String?)

    private val CANDIDATES = listOf(
        Component("com.oplus.ocar", "OPPO Car+（系统自带）", "com.oplus.ocar.CarlifeActivity"),
        Component("com.baidu.carlife", "百度 CarLife（第三方）", null),
    )

    private const val PREFS = "carlife_source"
    private const val SOURCE = "package"

    /** 官方下载页（没有车联 App 时引导安装）。 */
    const val INSTALL_URL = "https://carlife.baidu.com/"

    /** 只返回「装了且能启动」的车联 App，顺序即优先级：Car+ 在前。 */
    fun installed(context: Context): List<Component> = CANDIDATES.filter { launchable(context, it) }

    /** 用户手动选的来源；没选过或已卸载则返回 null。 */
    fun selected(context: Context): Component? {
        val packageName = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(SOURCE, null) ?: return null
        return installed(context).firstOrNull { it.packageName == packageName }
    }

    fun remember(context: Context, component: Component?) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(SOURCE, component?.packageName).apply()
    }

    /** 实际会用的来源：手动选的优先；否则自动挑「OPPO Car+ → 百度 CarLife」第一个装了的。 */
    fun primary(context: Context): Component? = selected(context) ?: installed(context).firstOrNull()

    fun installedAny(context: Context): Boolean = installed(context).isNotEmpty()

    /** 首页副标题 / 设置里显示用。 */
    fun describe(context: Context): String = when {
        selected(context) != null -> selected(context)!!.title + "（手动）"
        primary(context) != null -> "自动 · " + primary(context)!!.title
        else -> "未检测到车联 App"
    }

    fun launch(context: Context, component: Component): Intent? {
        val direct = component.activity?.let {
            Intent().setComponent(android.content.ComponentName(component.packageName, it))
        }
        if (direct != null && runCatching { context.startActivity(direct) }.isSuccess) return direct
        val menu = context.packageManager.getLaunchIntentForPackage(component.packageName)
        if (menu != null && runCatching { context.startActivity(menu) }.isSuccess) return menu
        return null
    }

    fun launchAny(context: Context): Intent? {
        for (component in installed(context)) {
            launch(context, component)?.let { return it }
        }
        return null
    }

    private fun launchable(context: Context, component: Component): Boolean {
        val present = runCatching { context.packageManager.getPackageInfo(component.packageName, 0) }.isSuccess
        if (!present) return false
        if (component.activity != null) return true
        return runCatching { context.packageManager.getLaunchIntentForPackage(component.packageName) != null }
            .getOrDefault(false)
    }
}
