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
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import android.net.wifi.WifiNetworkSuggestion
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.ContextCompat
import java.net.Inet4Address
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 用二维码里的 SSID/密码连接仪表热点。
 *
 * <p>Android 10 起用 [WifiNetworkSpecifier]：系统会弹一次确认，连上后只把该 [Network] 交给本应用，
 * 不影响其它 App 的网络。**不要** `bindProcessToNetwork`：绑定后 `127.0.0.1` 的 CarLife 回环可能连不上，
 * 只把 Network 挂到 [Route] 上给 socket 用即可。
 *
 * <p>连接成功后同时通过 [WifiNetworkSuggestion] 把热点提交给系统，之后系统在范围内可自动回连；
 * 凭据用 Android Keystore 加密保存在应用私有目录，供断线后重发连接请求。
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
    private var activeSsid: String? = null

    /** 当前是否有由本应用发起的仪表热点请求（用于断线时决定是否重发）。 */
    fun isActive(): Boolean = callback != null

    fun activeSsid(): String? = activeSsid

    /**
     * @param onReady 连上并且能读到 IPv4 时回调（在主线程）。网络断开后重新恢复时会再次回调。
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
        activeSsid = wifi.ssid
        var delivered = false
        lateinit var networkCallback: ConnectivityManager.NetworkCallback
        fun deliver(network: Network, properties: LinkProperties?) {
            if (callback !== networkCallback || delivered) return
            val props = properties ?: cm.getLinkProperties(network)
            val hasIpv4 = props?.linkAddresses?.any {
                it.address is Inet4Address && !it.address.isLoopbackAddress()
            } == true
            if (!hasIpv4) return
            delivered = true
            onReady(network)
        }
        networkCallback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                // 有些机型 onAvailable 时还没有 IPv4，等 onLinkPropertiesChanged 再交付。
                deliver(network, null)
            }

            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                deliver(network, linkProperties)
            }

            override fun onUnavailable() {
                if (callback !== networkCallback || delivered) return
                manager = null
                callback = null
                activeSsid = null
                onFailure("连接 " + wifi.ssid + " 超时：密码不对、热点没开，或系统拒绝（可去系统 Wi-Fi 列表手选）")
            }

            override fun onLost(network: Network) {
                if (callback !== networkCallback) return
                // ConnectivityManager 的请求继续保留：热点回来时系统会自动重连并再次 onAvailable。
                delivered = false
                lostNetwork(network)
            }
        }
        callback = networkCallback
        return runCatching {
            cm.requestNetwork(request, networkCallback, 30_000)
            true
        }.getOrElse { failure ->
            if (callback === networkCallback) {
                manager = null
                callback = null
                activeSsid = null
            }
            onFailure("发起连接失败：" + (failure.message ?: failure.javaClass.simpleName))
            false
        }
    }

    fun hasRemembered(context: Context): Boolean = WifiCredentialStore.load(context) != null

    /** 读取上次扫码保存的热点凭据并重新发起请求（失败时由调用方决定是否退避重试）。 */
    fun connectStored(
        context: Context,
        onReady: (Network) -> Unit,
        onFailure: (String) -> Unit,
        lostNetwork: (Network) -> Unit,
    ): Boolean {
        val wifi = remembered(context) ?: return false
        return connect(context, wifi, onReady, onFailure, lostNetwork)
    }

    /**
     * 记住扫码热点并提交系统热点建议，供以后自动回连。
     * @return 给日志/界面看的结果说明。
     */
    @SuppressLint("MissingPermission")
    fun rememberAndSuggest(context: Context, wifi: QrWifi.Wifi): String {
        remembered(context, wifi)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return "已记录热点信息；Android 10 以下请先在系统 Wi-Fi 中保存"
        }
        if (wifi.auth == "WEP") {
            return "已记录热点信息；系统不支持建议 WEP 热点"
        }
        val manager = context.getSystemService(WifiManager::class.java)
            ?: return "已记录热点信息；系统没有 WifiManager"
        val suggestion = runCatching {
            val builder = WifiNetworkSuggestion.Builder().setSsid(wifi.ssid)
            when (wifi.auth) {
                "WPA3" -> builder.setWpa3Passphrase(wifi.password)
                "WPA" -> builder.setWpa2Passphrase(wifi.password)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                builder.setIsUserInteractionRequired(false)
                builder.setIsAppInteractionRequired(false)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                builder.setIsInitialAutojoinEnabled(true)
            }
            builder.build()
        }.getOrNull() ?: return "已记录热点信息；热点建议参数不被系统接受"
        return runCatching {
            val status = manager.addNetworkSuggestions(listOf(suggestion))
            when (status) {
                WifiManager.STATUS_NETWORK_SUGGESTIONS_SUCCESS ->
                    "已把仪表热点保存为系统建议（首次可能需在系统通知中确认），以后靠近可自动连"
                WifiManager.STATUS_NETWORK_SUGGESTIONS_ERROR_ADD_DUPLICATE ->
                    "系统已保存过该仪表热点建议"
                else -> "系统未接受热点建议（状态 $status）"
            }
        }.getOrElse { failure ->
            "已记录热点信息；提交系统热点建议失败：" + (failure.message ?: failure.javaClass.simpleName)
        }
    }

    private fun remembered(context: Context, wifi: QrWifi.Wifi? = null): QrWifi.Wifi? {
        if (wifi != null) {
            WifiCredentialStore.save(context, wifi)
            return wifi
        }
        return WifiCredentialStore.load(context)
    }

    fun disconnect() {
        val cm = manager
        val cb = callback
        manager = null
        callback = null
        activeSsid = null
        if (cm != null && cb != null) runCatching { cm.unregisterNetworkCallback(cb) }
    }

    /** 打开系统 Wi-Fi 列表（低版本或扫码失败时的降级入口）。 */
    fun openWifiSettings(context: Context) {
        val intent = android.content.Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }
}

/** 仪表热点凭据：存应用私有 SharedPreferences，密码用 Android Keystore AES/GCM 加密。 */
private object WifiCredentialStore {
    private const val PREFS = "wifi_hotspot"
    private const val KEY_SSID = "ssid"
    private const val KEY_AUTH = "auth"
    private const val KEY_PASSWORD = "password"
    private const val KEY_ALIAS = "hondadash_wifi_hotspot"

    fun save(context: Context, wifi: QrWifi.Wifi) {
        val encrypted = if (wifi.password.isEmpty()) "" else runCatching { seal(wifi.password) }.getOrNull().orEmpty()
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_SSID, wifi.ssid)
            .putString(KEY_AUTH, wifi.auth)
            .putString(KEY_PASSWORD, encrypted)
            .apply()
    }

    fun load(context: Context): QrWifi.Wifi? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val ssid = prefs.getString(KEY_SSID, null)?.takeIf { it.isNotBlank() } ?: return null
        val auth = prefs.getString(KEY_AUTH, "WPA") ?: "WPA"
        val stored = prefs.getString(KEY_PASSWORD, "") ?: ""
        val password = if (stored.isEmpty()) "" else runCatching { unseal(stored) }.getOrNull() ?: return null
        if (auth != "open" && password.length !in 8..63) return null
        return QrWifi.Wifi(ssid, password, auth)
    }

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }

    private fun seal(plain: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(iv.size + encrypted.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(encrypted, 0, combined, iv.size, encrypted.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    private fun unseal(text: String): String {
        val raw = Base64.decode(text, Base64.NO_WRAP)
        if (raw.size <= 12) return ""
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, raw, 0, 12))
        return String(cipher.doFinal(raw, 12, raw.size - 12), Charsets.UTF_8)
    }
}
