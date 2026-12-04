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

    fun open(context: Context, timeoutMs: Int = 150): List<Int> {
        val host = CarLifeAddresses.probe(context, timeoutMs) ?: return emptyList()
        return listOf(PORTS.first()) + PORTS.drop(1).filter { CarLifeAddresses.portOpen(host, it, timeoutMs) }
    }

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

    /**
     * 谁在监听这些端口（读 `/proc/net/tcp` 的 uid 再映射包名，不需要 root）。
     *
     * <p>用来区分「端口是 Car+ 内置的 CarLife 模块（com.baidu.carlife.oppo）」还是
     * 「百度 CarLife 独立版（com.baidu.carlife）」——切换来源时如果 Car+ 还在跑，
     * 端口往往仍是 Car+ 那个模块的，我们的请求自然被它的画布策略覆盖。
     */
    fun owners(context: Context): Map<Int, String> {
        val wanted = PORTS.toSet()
        val result = LinkedHashMap<Int, String>()
        for (path in listOf("/proc/net/tcp", "/proc/net/tcp6")) {
            runCatching {
                java.io.File(path).forEachLine { line ->
                    val parts = line.trim().split(Regex("\\s+"))
                    if (parts.size < 8 || parts[3] != "0A") return@forEachLine
                    val local = parts[1]
                    val port = local.substringAfterLast(':').toIntOrNull(16) ?: return@forEachLine
                    if (port !in wanted) return@forEachLine
                    val uid = parts[7].toIntOrNull() ?: return@forEachLine
                    val owner = runCatching {
                        context.packageManager.getPackagesForUid(uid)?.firstOrNull()
                    }.getOrNull() ?: "uid=$uid"
                    result.putIfAbsent(port, owner)
                }
            }
        }
        return result
    }

    fun ownerLabel(context: Context): String {
        val owners = owners(context).values.distinct()
        return if (owners.isEmpty()) "监听者未知" else owners.joinToString("、")
    }

    fun describe(open: List<Int>): String {
        val detail = PORTS.joinToString(" ") { if (it in open) "$it✓" else "$it✗" }
        return "${open.size}/${PORTS.size} · $detail"
    }
}
