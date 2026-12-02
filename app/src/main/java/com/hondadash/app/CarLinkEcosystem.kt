package com.hondadash.app

import android.content.Context

/**
 * 车联生态识别：告诉你这台手机装的是哪一类车联，以及**能不能用**。
 *
 * <p>现实情况（决定了这个 App 的能力边界）：
 * <ul>
 *   <li><b>CarLife（百度）</b>：OPPO/一加 的 Car+ 用的就是它，HU 侧协议已逆向，本项目支持；</li>
 *   <li><b>ICCOA CarLink</b>：小米 CarWith、vivo Jovi InCar 走这套，协议实现在闭源
 *       `icar-sdk.dex`（公开项目只有签名桩），没有 SDK 无法实现；</li>
 *   <li><b>HiCar</b>：华为私有协议 + 需华为认证 SDK，无法实现。</li>
 * </ul>
 *
 * <p>包名是「尽力而为」的：系统里没有就什么都不显示，识别到了则明确标注可用性，
 * 避免用户以为是配置问题而反复折腾。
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
        Entry("com.oplus.ocar", "OPPO Car+（系统自带）", Kind.CARLIFE, true,
            "可用。系统自带车联，内部调用 CarLife 内核；分辨率在「智慧车载 → 自定义分辨率」里设成车机尺寸"),
        Entry("com.baidu.carlife", "百度 CarLife（第三方 App）", Kind.CARLIFE, true,
            "可用，但只支持预设分辨率。打开后进「车机互联」让它开始监听 7 个端口"),
        Entry("com.baidu.carlife.oppo", "Car+ 内置 CarLife 模块", Kind.CARLIFE, false,
            "不能单独启动：它由 Car+ 通过 AIDL 调用，画布也由 Car+ 决定"),
        Entry("com.xiaomi.carwith", "小米 CarWith", Kind.ICCOA, false,
            "ICCOA 协议闭源，但它同时内置 CarLife 内核：打开后进「车机互联」，用「CarLife 端口」验证是否 7/7"),
        Entry("com.miui.carwith", "小米 CarWith", Kind.ICCOA, false,
            "ICCOA 协议闭源，但它同时内置 CarLife 内核：打开后进「车机互联」，用「CarLife 端口」验证是否 7/7"),
        Entry("com.vivo.incar", "vivo Jovi InCar", Kind.ICCOA, false,
            "ICCOA 协议闭源；是否也内置 CarLife 内核未验证：打开后进「车机互联」，用「CarLife 端口」看是否 7/7"),
        Entry("com.vivo.car.networking", "vivo Jovi InCar", Kind.ICCOA, false,
            "ICCOA 协议闭源；是否也内置 CarLife 内核未验证：打开后进「车机互联」，用「CarLife 端口」看是否 7/7"),
        Entry("com.huawei.hicar", "华为 HiCar", Kind.HICAR, false,
            "华为私有协议 + 需华为认证 SDK，无法实现"),
        Entry("com.huawei.auto", "华为 HiCar", Kind.HICAR, false,
            "华为私有协议 + 需华为认证 SDK，无法实现"),
    )

    fun detected(context: Context): List<Entry> = KNOWN.filter { present(context, it.packageName) }

    fun usable(context: Context): List<Entry> = detected(context).filter { it.usable }

    /** 诊断/导出用的多行说明。 */
    fun report(context: Context): String {
        val found = detected(context)
        return buildString {
            if (found.isEmpty()) {
                appendLine("车联生态：未检测到已知车联 App（本机需要 OPPO Car+ 或百度 CarLife）")
            } else {
                found.forEach { entry ->
                    appendLine("车联生态：" + entry.title + "（" + entry.kind.title + "，" + entry.packageName + "）"
                        + (if (entry.usable) " ✅ 可用" else " ❌ 不可用") + " —— " + entry.note)
                }
            }
            appendLine("说明：本应用对接的是 CarLife 的 HU 侧协议。判断某车联 App 能否用，看它内部有没有 CarLife 内核：" +
                "有（OPPO Car+、小米 CarWith 已验证）就能连，没有（纯 ICCOA / HiCar）就不行。" +
                "验证方法：「车联端口」是否 7/7。")
        }.trim()
    }

    private fun present(context: Context, packageName: String): Boolean =
        runCatching { context.packageManager.getPackageInfo(packageName, 0) }.isSuccess
}
