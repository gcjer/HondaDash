package com.hondadash.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import javax.net.ssl.HttpsURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * App 内更新：直接下载 APK → 校验 sha256 → 拉起系统安装器覆盖安装。
 *
 * <p>签名必须一致才能覆盖安装，本仓库的 keystore 与本机/CI 相同，所以升级不会丢数据。
 * 首次安装需要用户允许「安装未知应用」，这里会引导到系统设置页。
 */
internal object UpdateInstaller {

    suspend fun download(
        context: Context,
        update: AndroidUpdates.Update,
        onProgress: (Int) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val directory = File(context.cacheDir, "updates").apply { mkdirs() }
        val target = File(directory, "HondaDash-${update.version}.apk")

        // 已经下过且完整就直接复用
        if (target.isFile && target.length() == update.size && sha256(target) == update.sha256) {
            onProgress(100)
            return@withContext target
        }

        val connection = (URL(update.download).openConnection() as HttpsURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 20_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", Brand.NAME + "/" + BuildConfig.VERSION_NAME)
        }
        try {
            connection.connect()
            val code = connection.responseCode
            if (code != 200) throw IOException("下载失败：HTTP $code")
            val total = connection.contentLengthLong.takeIf { it > 0 } ?: update.size.toLong()
            var lastPercent = -1
            connection.inputStream.use { input ->
                FileOutputStream(target).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var received = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        received += read
                        val percent = ((received * 100) / total.coerceAtLeast(1)).toInt().coerceIn(0, 100)
                        if (percent != lastPercent) {
                            lastPercent = percent
                            onProgress(percent)
                        }
                    }
                }
            }
        } finally {
            connection.disconnect()
        }

        if (target.length() != update.size) {
            target.delete()
            throw IOException("下载不完整：${target.length()} / ${update.size} 字节")
        }
        val actual = sha256(target)
        if (!actual.equals(update.sha256, ignoreCase = true)) {
            target.delete()
            throw IOException("校验失败：sha256 与清单不一致（可能下载被截断或被篡改）")
        }
        onProgress(100)
        target
    }

    fun canInstall(context: Context): Boolean = context.packageManager.canRequestPackageInstalls()

    fun requestInstallPermission(context: Context) {
        val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.packageName))
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
            .onFailure {
                runCatching { context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
    }

    fun install(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    fun cachedFile(context: Context, update: AndroidUpdates.Update): File =
        File(File(context.cacheDir, "updates"), "HondaDash-${update.version}.apk")

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { stream ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
