package com.hondadash.app

/**
 * 本田投屏的兜底配置。
 *
 * <p>本田各车型的仪表尺寸并不统一（480×638、768×432 等都有），所以这里不写死某一台车的尺寸：
 * 默认用 CarLife 的 768×432 占位，连上仪表后以仪表协商/探测到的尺寸为准，见 [LearnedSizes]。
 */
internal object HondaProfile {
    const val TITLE = "本田"
    val profile: StreamProfile get() = StreamProfile.honda()
}
