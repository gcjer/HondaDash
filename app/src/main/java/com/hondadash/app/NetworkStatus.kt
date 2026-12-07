package com.hondadash.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import java.net.URL
import java.net.URLConnection

/**
 * 车机热点通常没有外网。部分手机会把它当成默认网络，导致「投上了但手机没网」。
 * 这层只做两件事：给界面一个明确提示；本应用的更新请求优先走已验证的移动数据。
 */
internal object NetworkStatus {

    data class Snapshot(
        val wifi: Boolean,
        val cellular: Boolean,
        val validated: Boolean,
        val wifiName: String,
        val hasCellularInternet: Boolean,
    )

    fun inspect(context: Context): Snapshot {
        val cm = context.getSystemService(ConnectivityManager::class.java)
            ?: return Snapshot(false, false, false, "", false)
        val active = cm.activeNetwork
        val caps = active?.let { cm.getNetworkCapabilities(it) }
        val wifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        val cellular = caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
        val validated = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        val wifiName = if (wifi) {
            runCatching {
                @Suppress("DEPRECATION")
                context.getSystemService(android.net.wifi.WifiManager::class.java)
                    ?.connectionInfo?.ssid
                    ?.trim('"')
                    .orEmpty()
            }.getOrDefault("")
        } else ""
        val hasCellularInternet = cm.allNetworks.any { network ->
            val c = cm.getNetworkCapabilities(network) ?: return@any false
            c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
                c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }
        return Snapshot(wifi, cellular, validated, wifiName, hasCellularInternet)
    }

    /** 当前 Wi-Fi 的 SSID；不要求它是不是系统默认网络。读不到时返回空串。 */
    fun connectedSsid(context: Context): String {
        val info = runCatching {
            @Suppress("DEPRECATION")
            context.getSystemService(android.net.wifi.WifiManager::class.java)?.connectionInfo
        }.getOrNull() ?: return ""
        if (info.networkId == -1) return ""
        val name = info.ssid?.trim('"').orEmpty()
        return if (name.isBlank() || name == "<unknown ssid>" || name == "0x") "" else name
    }

    /** 当前默认网络像车机热点、又没有外网时返回提示；否则 null。 */
    fun carWifiWarning(context: Context): String? {
        val info = inspect(context)
        if (!info.wifi || info.validated) return null
        return "车机 Wi-Fi 没有外网，手机可能把它当默认网络。若手机没网：打开移动数据，" +
            "并在系统 Wi-Fi 设置里别让车机热点自动当默认网络。"
    }

    fun summary(context: Context): String {
        val info = inspect(context)
        val active = when {
            info.wifi -> "Wi-Fi" + if (info.wifiName.isNotBlank()) "（${info.wifiName}）" else ""
            info.cellular -> "移动数据"
            else -> "无默认网络"
        }
        return active + if (info.validated) " · 可上网" else " · 无外网" +
            if (info.hasCellularInternet) "；移动数据可用" else ""
    }

    /**
     * 优先用已验证的移动数据打开 HTTP，避免车机 Wi-Fi 把更新请求带到没有外网的网络。
     * 没有移动数据时退回系统默认网络。
     */
    fun openConnection(context: Context, url: String): URLConnection {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val network = cm?.allNetworks?.firstOrNull { candidate ->
            val caps = cm.getNetworkCapabilities(candidate) ?: return@firstOrNull false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) &&
                (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))
        }
        return network?.openConnection(URL(url)) ?: URL(url).openConnection()
    }
}
