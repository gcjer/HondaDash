package com.hondadash.app

import android.content.Context

/**
 * 本机车联 App 的门面。
 *
 * <p>真正的实现拆到 [Sender] / [SenderRouter]：小米 CarWith、荣耀车联、vivo 智能车载、
 * OPPO Car+、百度 CarLife+。它们最终都提供 CarLife 手机端内核，本应用假装车机连
 * `127.0.0.1` 的 7 个端口即可。
 *
 * <p>这里保留原来的公开 API，UI 与 [ProjectionService] 不需要知道有哪些厂商。
 */
internal object CarLifeSource {

    /** 官方下载页（没有车联 App 时引导安装）。 */
    const val INSTALL_URL = "https://carlife.baidu.com/"

    /** 已安装且能启动的车联 App，顺序即优先级。 */
    fun installed(context: Context): List<Sender> = SenderRouter.installed(context)

    /** 用户手选的来源；没选过或已卸载则返回 null。 */
    fun selected(context: Context): Sender? = SenderRouter.selected(context)

    fun remember(context: Context, sender: Sender?) = SenderRouter.select(context, sender)

    /** 实际会用的来源：手选优先；否则按手机品牌自动挑。 */
    fun primary(context: Context): Sender? = SenderRouter.primary(context)

    fun installedAny(context: Context): Boolean = SenderRouter.detect(context) != null

    /** 首页副标题 / 设置里显示用。 */
    fun describe(context: Context): String = SenderRouter.describe(context)

    /** 启动指定来源；[size] 会塞进常见的 intent 参数（系统车联可识别时直接采用）。 */
    fun launch(context: Context, sender: Sender, size: Pair<Int, Int>? = null): Boolean =
        sender.launch(context, size) { }

    /** 启动第一个可用的来源，返回是否真的拉起。 */
    fun launchAny(context: Context, size: Pair<Int, Int>? = null): Boolean {
        val sender = primary(context) ?: return false
        return launch(context, sender, size)
    }
}
