package com.hondadash.app

import android.content.Context

/** CarLife 音频输出偏好；只影响本应用播放的 PCM，不改变系统全局路由。 */
internal object AudioRoute {
    private const val PREFS = "projection"
    private const val KEY = "audio_route"

    enum class Mode(val value: String, val label: String) {
        AUTO("auto", "自动（耳机优先，否则扬声器）"),
        SPEAKER("speaker", "手机扬声器"),
        BLUETOOTH("bluetooth", "蓝牙耳机"),
    }

    fun get(context: Context): Mode {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, Mode.AUTO.value)
        return Mode.entries.firstOrNull { it.value == raw } ?: Mode.AUTO
    }

    fun set(context: Context, mode: Mode) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, mode.value).apply()
    }

    fun label(context: Context): String = get(context).label
}
