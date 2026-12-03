package com.hondadash.app

import org.json.JSONObject
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket

/**
 * 只读探测车机（仪表）上报的原生尺寸。
 *
 * 不完成完整投屏：监听 10921，向仪表 10930 发一次探测，仪表回连后读它的
 * 媒体配置（命令 16）里的 u16 宽高，然后立即断开。
 *
 * 用途：用户在 CarLife / Car+ 的显示设置里不知道该填多少时，先点一次探测，
 * 把读到的尺寸填进去（比在 App 里做「自适应源分辨率」更直观）。
 */
internal object PxcSizeProbe {

    data class Result(val width: Int, val height: Int)

    private const val MEDIA_PORT = 10921
    private const val PROBE_PORT = 10930

    fun probe(localIP: String, targetIP: String, packageName: String, timeoutMs: Int = 8_000): Result {
        val server = ServerSocket()
        try {
            server.reuseAddress = true
            server.bind(InetSocketAddress(localIP, MEDIA_PORT))
            server.soTimeout = timeoutMs

            Socket().use { probe ->
                runCatching { probe.bind(InetSocketAddress(localIP, 0)) }
                probe.connect(InetSocketAddress(targetIP, PROBE_PORT), 3_000)
                probe.soTimeout = 4_000
                val payload = JSONObject()
                    .put("phoneType", "Android")
                    .put("packageName", packageName)
                    .toString()
                probe.getOutputStream().write(PxcProtocol.message(0x70000010, payload))
                probe.getOutputStream().flush()
                val reply = PxcProtocol.read(probe.getInputStream(), true)
                if (reply.command != 0x70000011) {
                    throw IOException("仪表拒绝了探测（0x" + Integer.toHexString(reply.command) + "）")
                }
                val text = String(reply.payload, Charsets.UTF_8)
                val objectValue = runCatching { JSONObject(text) }.getOrNull()
                if (objectValue != null && !objectValue.optBoolean("status", true)) {
                    throw IOException("仪表拒绝了探测：" + text.take(120))
                }
            }

            server.accept().use { client ->
                client.soTimeout = timeoutMs
                val request = PxcProtocol.readAuxiliary(client.getInputStream())
                if (request.command != 16) {
                    throw IOException("仪表未上报媒体配置（收到 " + request.command + "）")
                }
                val body = request.payload
                if (body.size < 4) throw IOException("仪表媒体配置缺少尺寸")
                val width = (body[0].toInt() and 0xff) or ((body[1].toInt() and 0xff) shl 8)
                val height = (body[2].toInt() and 0xff) or ((body[3].toInt() and 0xff) shl 8)
                if (width !in 240..1920 || height !in 240..1920) {
                    throw IOException("仪表上报尺寸异常：" + width + "×" + height)
                }
                return Result(width, height)
            }
        } finally {
            runCatching { server.close() }
        }
    }
}
