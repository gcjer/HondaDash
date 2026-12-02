package com.hondadash.app

import android.content.Context
import android.content.Intent
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 本机车联组件的探测。
 *
 * <p>HondaDash 的 CarLife 会话是「假装车机」去连本机 `127.0.0.1` 上的车联组件，
 * 协议按 **OPPO Car+** 内置组件逆向。别的厂商（小米/华为/三星）自带的车联组件
 * 端口与握手不一定相同，所以这里只做**探测与显示**：装了什么就显示什么，
 * 没有就明确告诉用户，而不是写死「OPPO Car+」。
 */
internal object CarLifeSource {

    data class Component(val packageName: String, val title: String, val activity: String?)

    /** 已知组件，越靠前越优先。 */
    private val CANDIDATES = listOf(
        Component("com.oplus.ocar", "OPPO Car+", "com.oplus.ocar.CarlifeActivity"),
        Component("com.baidu.carlife.oppo", "百度 CarLife（OPPO 版）", null),
        Component("com.baidu.carlife", "百度 CarLife", null),
        Component("com.baidu.carlife.xiaomi", "百度 CarLife（小米版）", null),
    )

    fun installed(context: Context): List<Component> = CANDIDATES.filter { present(context, it.packageName) }

    fun primary(context: Context): Component? = installed(context).firstOrNull()

    /** 首页副标题用：装了什么显示什么。 */
    fun describe(context: Context): String =
        primary(context)?.let { it.title } ?: "未检测到车联组件"

    fun launch(context: Context, component: Component): Intent? {
        val direct = component.activity?.let { Intent().setComponent(android.content.ComponentName(component.packageName, it)) }
        if (direct != null && runCatching { context.startActivity(direct) }.isSuccess) return direct
        val menu = context.packageManager.getLaunchIntentForPackage(component.packageName)
        if (menu != null && runCatching { context.startActivity(menu) }.isSuccess) return menu
        return null
    }

    /** 依次尝试已安装的组件，返回真正打开的那个。 */
    fun launchAny(context: Context): Intent? {
        for (component in installed(context)) {
            val intent = launch(context, component) ?: continue
            return intent
        }
        return null
    }

    private fun present(context: Context, packageName: String): Boolean =
        runCatching { context.packageManager.getPackageInfo(packageName, 0) }.isSuccess
}
