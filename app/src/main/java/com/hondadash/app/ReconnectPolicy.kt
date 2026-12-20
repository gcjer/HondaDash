package com.hondadash.app

/**
 * 无感重连退避策略：用户投屏意图（armed）期间无限重试，只做退避封顶，不设次数上限。
 *
 * <p>路由探测优先靠 Wi-Fi/P2P 系统回调触发，这里的定时器只是兜底；CarLife 源重建成本高，
 * 退避更保守一些。
 */
internal object ReconnectPolicy {
    /** 等待仪表路由恢复：1/2/4/8/10 秒封顶。 */
    fun routeDelayMs(attempt: Int): Long = delayMs(1_000L, 10_000L, attempt)

    /** 仪表投屏会话失败重开：1/2/4/8/15 秒封顶。 */
    fun outputDelayMs(attempt: Int): Long = delayMs(1_000L, 15_000L, attempt)

    /** CarLife 源重建：2/4/8/16/30 秒封顶。 */
    fun sourceDelayMs(attempt: Int): Long = delayMs(2_000L, 30_000L, attempt)

    private fun delayMs(startMs: Long, maxMs: Long, attempt: Int): Long {
        var value = startMs.coerceAtMost(maxMs)
        repeat(attempt.coerceIn(0, 10)) {
            value = (value * 2).coerceAtMost(maxMs)
        }
        return value.coerceAtMost(maxMs)
    }
}
