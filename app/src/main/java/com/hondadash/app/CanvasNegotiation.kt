package com.hondadash.app

import android.content.Context
import com.hondadash.app.vendor.carlife.CarLifeLink
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * CarLife 画布协商探针：在**同一个会话**里反复请求画布，找出 MD 到底接受什么。
 *
 * <p>动机：只发 `{w,h,fps}` 时，OPPO Car+ 与百度 CarLife 都会回自己定的 768×432，
 * 说明画布不是这三个字段决定的。真实车机很可能还带第 4 个字段（DPI/密度），
 * 所以这里把「尺寸 × DPI」的组合一次试完，并打印 MD 的真实回包。
 */
internal object CanvasNegotiation {

    data class Attempt(val width: Int, val height: Int, val dpi: Int, val reply: String?, val honored: Boolean)

    /** 候选：仪表分辨率 + 常见竖屏/横屏 + 几档 DPI。 */
    private val SIZES = listOf(480 to 640, 480 to 800, 720 to 1280, 800 to 480, 848 to 480, 1024 to 600)
    private val DPIS = listOf(0, 160, 240, 320)

    fun probe(context: Context, dash: Pair<Int, Int>?, fps: Int = 30, onLine: (String) -> Unit): List<Attempt> {
        val results = mutableListOf<Attempt>()
        val connected = CountDownLatch(1)
        val ready = CountDownLatch(1)
        val first = AtomicInteger(0)
        val link = CarLifeLink(
            object : CarLifeLink.Callback {
                override fun onState(state: String) {
                    if (state.contains("加密")) ready.countDown()
                }

                override fun onVideoInit(width: Int, height: Int, fps: Int) {
                    first.set(width * 10000 + height)
                    connected.countDown()
                }

                override fun onVideoFrame(data: ByteArray, timestampSec: Long) = Unit
                override fun onClosed(reason: String) {
                    connected.countDown()
                    ready.countDown()
                }
            },
            dash?.first ?: 480,
            dash?.second ?: 640,
            fps,
        )
        try {
            link.setAutoStartVideo(false)
            link.connect(6_000)
            if (!connected.await(10, TimeUnit.SECONDS)) {
                onLine("首轮画布协商未完成（端口没开或车联 App 未就绪），探测中止")
                return results
            }
            if (first.get() == 0) {
                onLine("首轮没有拿到画布回包，探测中止：请确认车联 App 停在 CarLife 界面后重试")
                return results
            }
            onLine("首轮：请求 " + (dash?.let { "${it.first}×${it.second}" } ?: "480×640") + " → 回 "
                + (first.get() / 10000) + "×" + (first.get() % 10000))
            val sizes = buildList {
                dash?.let { add(it) }
                addAll(SIZES)
            }.distinct()
            var misses = 0
            loop@ for ((width, height) in sizes) {
                for (dpi in DPIS) {
                    val reply = link.renegotiate(width, height, fps, dpi, 3_000)
                    val text = reply?.let { "${it[0]}×${it[1]}@${it[2]}" }
                    val honored = reply != null && reply[0] == width && reply[1] == height
                    misses = if (reply == null) misses + 1 else 0
                    if (misses >= 4) {
                        onLine("连续 4 次无回包，探测提前结束（会话可能已断）")
                        break@loop
                    }
                    results += Attempt(width, height, dpi, text, honored)
                    onLine("请求 ${width}×${height}@${fps}" + (if (dpi > 0) " dpi=$dpi" else " 无 dpi")
                        + " → " + (text ?: "无回包") + if (honored) "  ✅ 接受" else "")
                    if (honored && width < height) {
                        onLine("找到可用的竖屏画布：${width}×${height}（dpi=$dpi），可以直接用它")
                    }
                }
            }
        } catch (e: Exception) {
            onLine("探测异常：" + (e.message ?: e.javaClass.simpleName))
        } finally {
            runCatching { link.stop() }
        }
        return results
    }
}
