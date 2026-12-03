package com.hondadash.app

/**
 * 按手机品牌给出的「怎么连接」步骤。
 *
 * 文案来自 QITOU 的实机提示与本次实测：不同厂商的车联入口不一样，
 * 只写「去连接」用户经常停在欢迎页/找不到无线页。
 */
internal data class VendorGuide(
    val title: String,
    val steps: List<String>,
    val note: String? = null,
    /** 是否给一个「打开车联 App」按钮（百度 CarLife 这类不需要额外设置页）。 */
    val openSettings: Boolean = false,
)

internal object VendorGuides {

    fun forSender(sender: Sender?): VendorGuide = when (sender?.id) {
        CarWithSender.id -> VendorGuide(
            "小米 CarWith 怎么连",
            listOf(
                "确认手机已连车机蓝牙（部分车型需要）",
                "打开 CarWith，点「CarLife 连接」",
                "看到 CarWith 桌面后返回 HondaDash，会自动探测端口",
            ),
            "不要先打开百度 CarLife 主界面，否则会停在欢迎页；建议在 CarWith 里关闭「竖屏显示」。CarWith 1.0.18 等旧版本没有投屏入口，请直接用百度 CarLife+。投上后手机/耳机没声音：先把 CarWith 的声音输出改成手机/蓝牙，或关掉「互联通道传输音频」；仍不行再点设置里的「修复蓝牙音乐」。",
            openSettings = true,
        )
        HonorSender.id -> VendorGuide(
            "荣耀车联怎么连",
            listOf(
                "打开「荣耀车联」",
                "选「无线 WLAN 连接」→ 点「开始连接」",
                "看到车联桌面后返回 HondaDash",
            ),
            "不要直接打开「CarLife+ 荣耀版」，它只有欢迎页；必须从荣耀车联进入。",
            openSettings = true,
        )
        VivoSender.id -> VendorGuide(
            "vivo / iQOO 智能车载（Jovi InCar）怎么连",
            listOf(
                "先连车机蓝牙",
                "打开 Jovi InCar，选「百度 CarLife+ Wi-Fi Direct」",
                "点「开始连接」，看到车联桌面后返回 HondaDash",
            ),
            "如果一直停在等待状态，重新打开这个连接页再试。",
            openSettings = true,
        )
        CarPlusSender.id -> VendorGuide(
            "OPPO / 一加 / realme 智慧车载（Car+）怎么连",
            listOf(
                "打开「智慧车载」（Car+ 车联）",
                "连接车辆 → 选「无线连接」",
                "在智慧车载（Car+）的自定义分辨率里填「探测车机尺寸」读到的值",
            ),
            "如果提示重复会话，先在智慧车载（Car+）里「断开」再点一次连接。投上后手机/耳机没声音：在智慧车载（Car+）设置里关掉「互联通道传输音频」，让声音走手机或蓝牙；需要车机出声时再打开。",
            openSettings = true,
        )
        CarLifeSender.id -> VendorGuide(
            "百度 CarLife / CarLife+ 怎么连",
            listOf(
                "打开百度 CarLife / CarLife+",
                "进入「车机互联」或「无线连接」",
                "保持在该页面，HondaDash 会自动探测 7 个端口",
            ),
            "如果一直没画面，回到 HondaDash 点「重新连接 CarLife」。",
        )
        else -> VendorGuide(
            "怎么连接",
            listOf(
                "在手机上打开车联 App（OPPO/一加/realme 智慧车载（Car+）、小米 CarWith、vivo/iQOO 智能车载（Jovi InCar）、荣耀车联、百度 CarLife+）",
                "进入「无线连接」或「车机互联」",
                "保持在该页面，HondaDash 会自动探测 7 个端口",
            ),
            "不知道分辨率填多少时，先在设置 → 画面点「探测车机尺寸」。手机/耳机没声音：在车联 App 设置里关掉「互联通道传输音频」，把声音输出改成手机/蓝牙。",
        )
    }
}
