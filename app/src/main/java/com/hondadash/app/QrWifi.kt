package com.hondadash.app

import java.net.URLDecoder

/**
 * Wi-Fi 二维码解析。
 *
 * <p>支持三种常见写法：
 * <ol>
 *   <li>标准 Wi-Fi 码：`WIFI:T:WPA;S:MyNet;P:12345678;H:false;;`（`;` `,` `:` `\` 用 `\` 转义）；</li>
 *   <li>URL 查询串：`https://…?ssid=MyNet&pwd=12345678`（键名兼容 ssid/name、pwd/password/psk）；
 *       五羊本田/新大洲本田的卡比特（carbit）二维码就是这种形式，`sn/mac/bm` 是可选字段。</li>
 *   <li>`WIFI:` 的变体：`T:NOPASS` / `T:OPEN` / `T:NONE` 视为开放网络。</li>
 * </ol>
 *
 * <p>故意**不**接受「裸 SSID」文本：扫码场景里误把普通二维码当 Wi-Fi 码的代价太高。
 * 纯 Kotlin，无 Android 依赖，单测见 `QrWifiTest`。
 */
internal object QrWifi {

    data class Wifi(val ssid: String, val password: String, val auth: String) {
        val isOpen: Boolean get() = auth == "open" || password.isEmpty()
        val authLabel: String get() = if (isOpen) "开放网络" else auth.uppercase()
    }

    private val QUERY_KEYS = listOf("ssid=", "name=", "pwd=", "password=", "psk=")

    fun parse(raw: String?): Wifi? {
        val text = raw?.trim().orEmpty()
        if (text.length < 8) return null
        if (text.startsWith("WIFI:", ignoreCase = true)) return parseWifiScheme(text.substring(5))
        val looksLikeQuery = text.contains('?') && QUERY_KEYS.any { text.contains(it, ignoreCase = true) }
        if (looksLikeQuery) return parseQuery(text)
        return null
    }

    /** `T:WPA;S:ssid;P:pwd;;`，按 `;` 分段，值里可以有 `:`，反斜杠转义下一个字符。 */
    private fun parseWifiScheme(body: String): Wifi? {
        val fields = LinkedHashMap<String, String>()
        val key = StringBuilder()
        val value = StringBuilder()
        var inValue = false
        var index = 0
        while (index < body.length) {
            val c = body[index]
            when {
                c == '\\' && index + 1 < body.length -> {
                    if (inValue) value.append(body[index + 1]) else key.append(body[index + 1])
                    index += 2
                    continue
                }
                c == ':' && !inValue -> inValue = true
                c == ';' -> {
                    if (key.isNotEmpty()) fields[key.toString().trim().uppercase()] = value.toString()
                    key.clear(); value.clear(); inValue = false
                }
                else -> if (inValue) value.append(c) else key.append(c)
            }
            index += 1
        }
        if (key.isNotEmpty()) fields[key.toString().trim().uppercase()] = value.toString()
        return build(
            ssid = fields["S"].orEmpty(),
            password = fields["P"].orEmpty(),
            type = fields["T"].orEmpty().ifBlank { "WPA" },
        )
    }

    private fun parseQuery(text: String): Wifi? {
        val query = text.substringAfter('?', text)
        val fields = LinkedHashMap<String, String>()
        for (pair in query.split('&', ';')) {
            if (pair.isBlank()) continue
            val name = pair.substringBefore('=', "").trim().lowercase()
            if (name.isEmpty()) continue
            val value = pair.substringAfter('=', "")
            fields[name] = runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
        }
        fun first(vararg names: String): String =
            names.firstNotNullOfOrNull { fields[it] }?.trim().orEmpty()
        // 本田二维码里 ssid 和 name 可能不同：SDH 的 name=SDH-827AC8，
        // 实际热点是 DIRECT-go-SDH-827AC8；连网必须优先用 ssid。
        return build(
            ssid = first("ssid", "s", "name"),
            password = first("pwd", "password", "psk", "pass", "p"),
            type = first("auth", "type", "t", "security").ifBlank { "WPA" },
        )
    }

    private fun build(ssid: String, password: String, type: String): Wifi? {
        val name = ssid.trim()
        if (name.isEmpty() || name.toByteArray(Charsets.UTF_8).size > 32) return null
        val normalized = when (type.trim().lowercase().replace('_', '-')) {
            "nopass", "none", "open", "" -> "open"
            "wep" -> "WEP"
            "wpa", "wpa2", "wpa-psk", "wpa2-psk", "wpa/wpa2" -> "WPA"
            "wpa3", "wpa3-sae", "sae" -> "WPA3"
            else -> return null
        }
        if (normalized == "open") return Wifi(name, "", "open")
        val length = password.length
        val valid = if (normalized == "WEP") length == 5 || length == 13 || length == 10 || length == 26
        else length in 8..63
        return if (valid) Wifi(name, password, normalized) else null
    }
}
