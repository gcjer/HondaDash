package com.hondadash.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import androidx.core.content.ContextCompat
import java.net.Inet4Address

/**
 * 用二维码里的 SSID/密码连接仪表热点。
 *
 * <p>Android 10 起用 [WifiNetworkSpecifier]：系统会弹一次确认，连上后只把该 [Network] 交给本应用，
 * 不影响其它 App 的网络。**不要** `bindProcessToNetwork`：绑定后 `127.0.0.1` 的 CarLife 回环可能连不上，
 * 只把 Network 挂到 [Route] 上给 socket 用即可。
 *
 * <p>Android 10 以下没有该 API，直接提示去系统 Wi-Fi 列表手选（系统会记住密码）。
 */
internal object WifiConnector {

    /** 扫码直连需要的运行时权限：Android 13+ 是「附近设备」，10–12 是「位置」。 */
    fun requiredPermission(): String? = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> Manifest.permission.NEARBY_WIFI_DEVICES
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> Manifest.permission.ACCESS_FINE_LOCATION
        else -> null
    }

    fun hasPermission(context: Context): Boolean {
        val permission = requiredPermission() ?: return false
        return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }

    private var callback: ConnectivityManager.NetworkCallback? = null
    private var manager: ConnectivityManager? = null

    /**
     * @param onReady 连上并且能读到 IPv4 时回调（在主线程）。
     * @param onFailure 失败原因（在主线程）。
     */
    @SuppressLint("MissingPermission") // 调用方在 Manifest 声明并在设置里引导授权；失败会被 runCatching 兜住
    fun connect(
        context: Context,
        wifi: QrWifi.Wifi,
        onReady: (Network) -> Unit,
        onFailure: (String) -> Unit,
        lostNetwork: (Network) -> Unit,
    ): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            onFailure("Android 10 以下不能扫码直连：请先在系统 Wi-Fi 里加入 " + wifi.ssid)
            return false
        }
        if (wifi.auth == "WEP") {
            onFailure("系统 API 不支持用二维码连 WEP 热点：请在系统 Wi-Fi 里手动加入 " + wifi.ssid)
            return false
        }
        if (!wifi.isOpen && wifi.password.length !in 8..63) {
            onFailure("二维码里的 Wi-Fi 密码长度不合法")
            return false
        }
        val cm = context.getSystemService(ConnectivityManager::class.java)
        if (cm == null) {
            onFailure("系统没有 ConnectivityManager")
            return false
        }
        val request = runCatching {
            val specifier = WifiNetworkSpecifier.Builder()
                .setSsid(wifi.ssid)
                .apply {
                    when (wifi.auth) {
                        "WPA3" -> setWpa3Passphrase(wifi.password)
                        "WPA" -> setWpa2Passphrase(wifi.password)
                    }
                }
                .build()
            NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                // 仪表热点通常没有外网；去掉 INTERNET 要求，避免系统一直等联网验证。
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .setNetworkSpecifier(specifier)
                .build()
        }.getOrElse { failure ->
            onFailure("二维码里的 Wi-Fi 参数系统不接受：" + (failure.message ?: failure.javaClass.simpleName))
            return false
        }
        disconnect()
        manager = cm
        var delivered = false
        fun deliver(network: Network, properties: LinkProperties?) {
            if (delivered) return
            val props = properties ?: cm.getLinkProperties(network)
            val hasIpv4 = props?.linkAddresses?.any {
                it.address is Inet4Address && !it.address.isLoopbackAddress
            } == true
            if (!hasIpv4) return
            delivered = true
            onReady(network)
        }
        val networkCallback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                // 有些机型 onAvailable 时还没有 IPv4，等 onLinkPropertiesChanged 再交付。
                deliver(network, null)
            }

            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                deliver(network, linkProperties)
            }

            override fun onUnavailable() {
                if (!delivered) {
                    onFailure("连接 " + wifi.ssid + " 超时：密码不对、热点没开，或系统拒绝（可去系统 Wi-Fi 列表手选）")
                }
            }

            override fun onLost(network: Network) {
                lostNetwork(network)
            }
        }
        callback = networkCallback
        return runCatching {
            cm.requestNetwork(request, networkCallback, 30_000)
            true
        }.getOrElse { failure ->
            onFailure("发起连接失败：" + (failure.message ?: failure.javaClass.simpleName))
            false
        }
    }

    fun disconnect() {
        val cm = manager
        val cb = callback
        manager = null
        callback = null
        if (cm != null && cb != null) runCatching { cm.unregisterNetworkCallback(cb) }
    }

    /** 打开系统 Wi-Fi 列表（低版本或扫码失败时的降级入口）。 */
    fun openWifiSettings(context: Context) {
        val intent = android.content.Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }
}
