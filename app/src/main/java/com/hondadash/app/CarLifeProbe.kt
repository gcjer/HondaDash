package com.hondadash.app

import android.content.Context
import java.net.InetSocketAddress
import java.net.Socket

/**
 * CarLife 车机端协议的 7 个端口探测。
 *
 * <p>用途：判断「是不是还没进 CarLife」——端口 0/7 说明手机端组件没在监听（多半是没进 CarLife 界面），
 * 7/7 说明可以连。这是排查"连不上"最有用的一个数字。
 */
internal object CarLifeProbe {

    val PORTS = intArrayOf(7240, 8240, 9240, 9241, 9242, 9340, 9440)

    fun open(timeoutMs: Int = 150): List<Int> = PORTS.filter { portOpen(it, timeoutMs) }

    fun portOpen(port: Int, timeoutMs: Int = 150): Boolean {
        val socket = Socket()
        return try {
            socket.connect(InetSocketAddress("127.0.0.1", port), timeoutMs)
            true
        } catch (_: Exception) {
            false
        } finally {
            runCatching { socket.close() }
        }
    }

    fun describe(open: List<Int> = open()): String {
        val detail = PORTS.joinToString(" ") { if (it in open) "$it✓" else "$it✗" }
        return "${open.size}/${PORTS.size} · $detail"
    }
}
