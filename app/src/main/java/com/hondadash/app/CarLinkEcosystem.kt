package com.hondadash.app

import android.content.Context

/**
 * 车联生态识别：告诉你这台手机装的是哪一类车联，以及**能不能用**。
 *
 * <p>现实情况（决定了这个 App 的能力边界）：
 * <ul>
 *   <li><b>CarLife（百度）</b>：OPPO/一加 的 Car+ 用的就是它，HU 侧协议已逆向，本项目支持；</li>
 *   <li><b>小米 CarWith / 荣耀车联 / vivo 智能车载</b>：主协议是 ICCOA 等闭源实现，
 *       但它们同时内置 CarLife 内核；本应用通过 [Sender] 拉起它们的「无线连接」页，
 *       再用 CarLife HU 协议连本机回环即可；</li>
 *   <li><b>HiCar</b>：华为私有协议 + 需华为认证 SDK，无法实现。</li>
 * </ul>
 *
 * <p>判断某车联 App 能不能用，看它内部有没有 CarLife 内核：「诊断 → CarLife 端口」7/7 即可。
 */
internal object CarLinkEcosystem {

    enum class Kind(val title: String) { CARLIFE("CarLife（百度）"), ICCOA("ICCOA CarLink"), HICAR("HiCar（华为）"), OTHER("其它") }

    data class Entry(
        val packageName: String,
        val title: String,
        val kind: Kind,
        val usable: Boolean,
        val note: String,
    )

    private val KNOWN = listOf(
        Entry("com.oplus.ocar", "OPPO 智慧车载（Car+，系统自带）", Kind.CARLIFE, true,
            "可用。系统自带车联，内部调用 CarLife 内核；分辨率在「智慧车载（Car+）→ 自定义分辨率」里设成车机尺寸"),
        Entry("com.coloros.ocar", "OPPO 智慧车载（Car+，ColorOS）", Kind.CARLIFE, true,
            "可用。与 com.oplus.ocar 同源，入口相同"),
        Entry("com.oppo.ocar", "OPPO 智慧车载（Car+，旧包名）", Kind.CARLIFE, true,
            "可用。旧版 ColorOS 的 Car+ 包名"),
        Entry("com.oplus.car", "OPPO 智慧车载（旧包名）", Kind.CARLIFE, true,
            "可用。旧版 ColorOS 的车联包名"),
        Entry("com.baidu.carlife", "百度 CarLife+（独立 App）", Kind.CARLIFE, true,
            "可用。打开后进「车机互联」，让它开始监听 7 个端口"),
        Entry("com.baidu.carlife.custom", "百度 CarLife+（定制版）", Kind.CARLIFE, true,
            "可用。定制版包名，入口与独立版一致"),
        Entry("com.baidu.carlife.oppo", "智慧车载（Car+）内置 CarLife 模块", Kind.CARLIFE, false,
            "不能单独启动：它由 Car+ 通过 AIDL 调用，画布也由 Car+ 决定；请直接启动智慧车载（Car+）"),
        Entry("com.miui.carlink", "小米 CarWith", Kind.ICCOA, true,
            "可用。CarWith 内置 CarLife 内核：打开后进「CarLife → 无线连接」，用「CarLife 端口」确认 7/7"),
        Entry("com.hihonor.auto", "荣耀车联", Kind.ICCOA, true,
            "待实机验证：荣耀车联是否内置 CarLife 内核取决于机型和版本。点「开始连接」后，用「诊断车联」看是否 7/7"),
        Entry("com.baidu.carlife.honor", "CarLife+ 荣耀版", Kind.CARLIFE, true,
            "待实机验证。CarLife+ 荣耀版单独启动只有欢迎页，出画面必须从「荣耀车联」进入"),
        Entry("com.vivo.car.networking", "vivo 智能车载（Jovi InCar）", Kind.ICCOA, true,
            "待实机验证：开启无线连接后用「诊断车联」看是否 7/7"),
        Entry("com.vivo.carlauncher", "vivo 车载 launcher", Kind.ICCOA, true,
            "待实机验证。与 com.vivo.car.networking 配套"),
        Entry("com.huawei.hicar", "华为 HiCar", Kind.HICAR, false,
            "华为私有协议 + 需华为认证 SDK，无法实现"),
        Entry("com.huawei.auto", "华为 HiCar（旧包名）", Kind.HICAR, false,
            "华为私有协议 + 需华为认证 SDK，无法实现"),
    )

    fun detected(context: Context): List<Entry> = KNOWN.filter { present(context, it.packageName) }

    fun usable(context: Context): List<Entry> = detected(context).filter { it.usable }

    /** 诊断/导出用的多行说明。 */
    fun report(context: Context): String {
        val found = detected(context)
        return buildString {
            if (found.isEmpty()) {
                appendLine("车联生态：未检测到已知车联 App（本机需要 OPPO/一加/realme 智慧车载（Car+）、小米 CarWith、荣耀车联、vivo/iQOO 智能车载（Jovi InCar）或百度 CarLife+）")
            } else {
                found.forEach { entry ->
                    appendLine("车联生态：" + entry.title + "（" + entry.kind.title + "，" + entry.packageName + "）"
                        + (if (entry.usable) " ✅ 可用" else " ❌ 不可用") + " —— " + entry.note)
                }
            }
            appendLine("说明：本应用对接的是 CarLife 的 HU 侧协议。判断某车联 App 能否用，看它内部有没有 CarLife 内核：" +
                "目前只有 OPPO/一加/realme 智慧车载（Car+）在实机验证过；小米 CarWith / 荣耀车联 / vivo 智能车载需用「诊断车联」确认是否 7/7。" +
                "HiCar 与纯 ICCOA 不带 CarLife 内核，无法使用。")
        }.trim()
    }

    private fun present(context: Context, packageName: String): Boolean =
        runCatching { context.packageManager.getPackageInfo(packageName, 0) }.isSuccess
}
