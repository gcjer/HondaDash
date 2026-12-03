package com.hondadash.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket

/**
 * CarLife 手机端并不总是把 7 个端口绑在 `127.0.0.1` 上：
 * 小米 CarWith 等会绑在手机 Wi-Fi / P2P 的 IPv4 上，只能从本机对应地址连。
 *
 * 这里按「回环 → 当前 Wi-Fi → P2P/其它 Wi-Fi 接口」的顺序探测 7240，选中第一个能连的地址，
 * 之后 7 个通道都用同一个地址（不能混用，否则会话对不上）。
 */
internal object CarLifeAddresses {

    const val CMD_PORT = 7240
    private const val MAX = 4

    fun candidates(context: Context): List<String> {
        val fromNetworks = runCatching {
            val cm = context.getSystemService(ConnectivityManager::class.java) ?: return@runCatching emptyList()
            cm.allNetworks
                .filter { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true }
                .flatMap { network ->
                    cm.getLinkProperties(network)?.linkAddresses.orEmpty().mapNotNull {
                        (it.address as? Inet4Address)?.hostAddress
                    }
                }
        }.getOrDefault(emptyList())

        val fromInterfaces = runCatching {
            java.util.Collections.list(NetworkInterface.getNetworkInterfaces())
                .filter { it.isUp && !it.isLoopback && isWifiInterface(it.name) }
                .flatMap { iface ->
                    java.util.Collections.list(iface.inetAddresses).mapNotNull {
                        (it as? Inet4Address)?.hostAddress
                    }
                }
        }.getOrDefault(emptyList())

        return (listOf("127.0.0.1") + fromNetworks + fromInterfaces)
            .filter(::usableIpv4)
            .distinct()
            .take(MAX)
    }

    /** @return 第一个 7240 可连的地址；全失败返回 null。 */
    fun probe(context: Context, timeoutMs: Int = 180): String? =
        candidates(context).firstOrNull { host -> portOpen(host, CMD_PORT, timeoutMs) }

    fun portOpen(host: String, port: Int, timeoutMs: Int = 180): Boolean {
        val socket = Socket()
        return try {
            socket.tcpNoDelay = true
            socket.connect(InetSocketAddress(host, port), timeoutMs)
            true
        } catch (_: Exception) {
            false
        } finally {
            runCatching { socket.close() }
        }
    }

    fun isWifiInterface(name: String): Boolean {
        val value = name.lowercase()
        return value.startsWith("wlan") || value.startsWith("p2p") ||
            value.startsWith("swlan") || value.startsWith("wifi") || value.matches(Regex("ap\\d+"))
    }

    /** 只接受回环和私有 IPv4，避免把公网/虚拟网卡误当成 CarLife 发送端。 */
    private fun usableIpv4(address: String): Boolean {
        if (address == "127.0.0.1") return true
        val parts = address.split('.')
        if (parts.size != 4) return false
        val numbers = parts.map { part ->
            if (part.isEmpty() || part.any { it !in '0'..'9' }) return false
            part.toIntOrNull()?.takeIf { it in 0..255 } ?: return false
        }
        return when {
            numbers[0] == 10 -> true
            numbers[0] == 172 && numbers[1] in 16..31 -> true
            numbers[0] == 192 && numbers[1] == 168 -> true
            numbers[0] == 169 && numbers[1] == 254 -> true
            numbers[0] == 100 && numbers[1] in 64..127 -> true
            else -> false
        }
    }
}
