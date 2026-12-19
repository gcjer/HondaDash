package com.hondadash.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

internal data class VehicleColor(
    val name: String,
    val imagePath: String,
)

internal data class VehicleModel(
    val id: String,
    val brandId: String,
    val brandName: String,
    val name: String,
    val code: String,
    val category: String,
    val group: String,
    val image: String,
    val colors: List<VehicleColor>,
)

internal data class VehicleBrand(
    val id: String,
    val name: String,
    val models: List<VehicleModel>,
)

internal data class VehicleSelection(
    val brandId: String,
    val brandName: String,
    val modelId: String,
    val modelName: String,
    val colorName: String,
    val imagePath: String,
    val year: String,
) {
    companion object {
        /** 与 iOS 首页示例一致，首次打开或离线时作为兜底信息。 */
        val DEFAULT = VehicleSelection(
            brandId = "wuyang-honda",
            brandName = "五羊本田",
            modelId = "nwz150",
            modelName = "NWZ150",
            colorName = "机械银",
            imagePath = "images/wuyang-honda/nwz150_d41d8cd9_93e4bd3d89.webp",
            year = "2025",
        )
    }
}

/**
 * 与 iOS 版一致：车型库 JSON 和图片都从 GitHub 在线读取，本地只做自动缓存。
 *
 * <p>线上目录：`gcjer/HondaDash-iOS` 的 `docs/catalog/`。优先 GitHub Pages，失败回退
 * raw.githubusercontent（自动走已有 GitHub 加速）和 jsDelivr；JSON 缓存 6 小时，
 * 断网时使用上次缓存。默认车型卡只保留兜底文字，不把整套图库打进 APK。
 */
internal object VehicleCatalog {
    private const val PREFS = "vehicle_catalog"
    private const val CHECKED_AT = "checked_at"
    private const val CACHE_FRESH_MS = 6 * 60 * 60 * 1000L
    private const val MAX_JSON_BYTES = 8 * 1024 * 1024
    private const val MAX_IMAGE_BYTES = 8 * 1024 * 1024
    private const val CATALOG_DIR = "vehicle_catalog"
    private const val IMAGE_DIR = "vehicle_catalog_images"

    private val baseUrls = listOf(
        "https://gcjer.github.io/HondaDash-iOS/catalog/",
        "https://raw.githubusercontent.com/gcjer/HondaDash-iOS/main/docs/catalog/",
        "https://cdn.jsdelivr.net/gh/gcjer/HondaDash-iOS@main/docs/catalog/",
    )

    @Volatile private var cached: List<VehicleBrand>? = null

    fun load(context: Context, forceRefresh: Boolean = false): List<VehicleBrand> {
        synchronized(this) {
            if (!forceRefresh) cached?.let { return it }
            val app = context.applicationContext
            val dir = File(app.filesDir, CATALOG_DIR)
            val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val fresh = !forceRefresh &&
                System.currentTimeMillis() - prefs.getLong(CHECKED_AT, 0L) < CACHE_FRESH_MS
            if (fresh) {
                parseDirectory(dir)?.let {
                    cached = it
                    return it
                }
            }
            val downloaded = runCatching { downloadCatalog(app, dir) }.getOrNull()
            val result = downloaded ?: parseDirectory(dir)
            if (!result.isNullOrEmpty()) {
                cached = result
                return result
            }
            throw IOException("车型库加载失败，请检查网络后重试")
        }
    }

    private fun downloadCatalog(context: Context, dir: File): List<VehicleBrand> {
        val manifestText = fetchText(context, "manifest.json")
        val manifest = JSONObject(manifestText)
        val brandRefs = manifest.optJSONArray("brands") ?: throw IOException("车型库格式无效")
        val files = ArrayList<Pair<String, String>>()
        val brands = ArrayList<VehicleBrand>()
        for (i in 0 until brandRefs.length()) {
            val ref = brandRefs.optJSONObject(i) ?: continue
            val brandId = ref.optString("id").trim()
            val brandName = ref.optString("name").trim()
            val modelsPath = ref.optString("models").trim()
            if (brandId.isEmpty() || modelsPath.isEmpty() || !safeRelativePath(modelsPath)) continue
            val text = fetchText(context, modelsPath)
            val brand = parseBrand(text, brandId, brandName) ?: continue
            files += modelsPath to text
            brands += brand
        }
        if (brands.isEmpty()) throw IOException("车型库没有可用车型")
        saveFile(dir, "manifest.json", manifestText)
        files.forEach { (path, text) -> saveFile(dir, path, text) }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong(CHECKED_AT, System.currentTimeMillis())
            .apply()
        return brands
    }

    private fun parseDirectory(dir: File): List<VehicleBrand>? = runCatching {
        val manifestFile = File(dir, "manifest.json")
        if (!manifestFile.isFile) return@runCatching null
        val manifest = JSONObject(manifestFile.readText(Charsets.UTF_8))
        val brandRefs = manifest.optJSONArray("brands") ?: return@runCatching null
        val brands = ArrayList<VehicleBrand>()
        for (i in 0 until brandRefs.length()) {
            val ref = brandRefs.optJSONObject(i) ?: continue
            val brandId = ref.optString("id").trim()
            val brandName = ref.optString("name").trim()
            val modelsPath = ref.optString("models").trim()
            if (brandId.isEmpty() || modelsPath.isEmpty() || !safeRelativePath(modelsPath)) continue
            val file = File(dir, modelsPath)
            if (!file.isFile) continue
            parseBrand(file.readText(Charsets.UTF_8), brandId, brandName)?.let { brands += it }
        }
        brands.ifEmpty { null }
    }.getOrNull()

    private fun parseBrand(text: String, fallbackId: String, fallbackName: String): VehicleBrand? {
        val file = runCatching { JSONObject(text) }.getOrNull() ?: return null
        val info = file.optJSONObject("brand")
        val id = info?.optString("id")?.trim().orEmpty().ifBlank { fallbackId }
        val name = info?.optString("name")?.trim().orEmpty().ifBlank { fallbackName }
        val array = file.optJSONArray("models") ?: return null
        val models = ArrayList<VehicleModel>(array.length())
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val modelId = obj.optString("id").trim()
            if (modelId.isEmpty()) continue
            val modelName = obj.optString("name").trim().ifBlank { modelId }
            val image = obj.optString("image").trim()
            val colors = ArrayList<VehicleColor>()
            val colorsArray = obj.optJSONArray("colors")
            if (colorsArray != null) {
                for (j in 0 until colorsArray.length()) {
                    val color = colorsArray.optJSONObject(j) ?: continue
                    val path = color.optString("image").trim()
                    if (path.isEmpty()) continue
                    colors += VehicleColor(color.optString("name").trim().ifBlank { "默认配色" }, path)
                }
            }
            if (colors.isEmpty() && image.isNotEmpty()) {
                colors += VehicleColor(obj.optString("color").trim().ifBlank { "默认配色" }, image)
            }
            if (colors.isEmpty()) continue
            models += VehicleModel(
                id = modelId,
                brandId = id,
                brandName = name,
                name = modelName,
                code = obj.optString("code").trim(),
                category = obj.optString("category").trim(),
                group = obj.optString("group").trim(),
                image = image.ifBlank { colors.first().imagePath },
                colors = colors,
            )
        }
        return if (models.isEmpty()) null else VehicleBrand(id, name, models)
    }

    private fun fetchText(context: Context, relativePath: String): String {
        var lastError: Exception? = null
        for (base in baseUrls) {
            val url = base + relativePath
            runCatching { GithubFetch.readText(context, url, MAX_JSON_BYTES) }
                .onSuccess { return it }
                .onFailure { lastError = it as? Exception }
        }
        throw lastError ?: IOException("网络不可用")
    }

    /** 车型图按需从 GitHub 下载，仅写入应用缓存目录，不随 APK 打包。 */
    fun fetchImage(context: Context, relativePath: String): ByteArray? {
        for (base in baseUrls) {
            val url = base + relativePath
            val bytes = runCatching {
                GithubFetch.withFallback(context, url) { candidate ->
                    readBytes(context, candidate, MAX_IMAGE_BYTES)
                }
            }.getOrNull()
            if (bytes != null && bytes.isNotEmpty()) return bytes
        }
        return null
    }

    private fun readBytes(context: Context, url: String, limit: Int): ByteArray {
        val connection = (NetworkStatus.openConnection(context, url) as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 25_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", Brand.NAME + "/" + BuildConfig.VERSION_NAME)
        }
        try {
            val code = connection.responseCode
            if (code != 200) throw IOException("HTTP $code")
            connection.inputStream.use { stream ->
                val output = ByteArrayOutputStream()
                val chunk = ByteArray(16 * 1024)
                while (true) {
                    val read = stream.read(chunk)
                    if (read < 0) break
                    if (output.size() + read > limit) throw IOException("车型图片过大")
                    output.write(chunk, 0, read)
                }
                return output.toByteArray()
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun safeRelativePath(path: String): Boolean =
        path.isNotBlank() && !path.startsWith("/") && !path.contains("..") && !path.contains('\\')

    private fun saveFile(dir: File, relativePath: String, text: String) {
        if (!safeRelativePath(relativePath)) return
        val target = File(dir, relativePath)
        val base = dir.canonicalFile
        if (!target.canonicalPath.startsWith(base.path + File.separator)) return
        target.parentFile?.mkdirs()
        target.writeText(text, Charsets.UTF_8)
    }
}

internal object VehicleProfileStore {
    private const val PREFS = "vehicle_profile"
    private const val KEY_BRAND_ID = "brand_id"
    private const val KEY_BRAND_NAME = "brand_name"
    private const val KEY_MODEL_ID = "model_id"
    private const val KEY_MODEL_NAME = "model_name"
    private const val KEY_COLOR_NAME = "color_name"
    private const val KEY_IMAGE_PATH = "image_path"
    private const val KEY_YEAR = "year"

    fun read(context: Context): VehicleSelection {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val modelId = prefs.getString(KEY_MODEL_ID, null) ?: return VehicleSelection.DEFAULT
        return VehicleSelection(
            brandId = prefs.getString(KEY_BRAND_ID, null).orEmpty().ifBlank { VehicleSelection.DEFAULT.brandId },
            brandName = prefs.getString(KEY_BRAND_NAME, null).orEmpty().ifBlank { VehicleSelection.DEFAULT.brandName },
            modelId = modelId,
            modelName = prefs.getString(KEY_MODEL_NAME, null).orEmpty().ifBlank { VehicleSelection.DEFAULT.modelName },
            colorName = prefs.getString(KEY_COLOR_NAME, null).orEmpty(),
            imagePath = prefs.getString(KEY_IMAGE_PATH, null).orEmpty().ifBlank { VehicleSelection.DEFAULT.imagePath },
            year = prefs.getString(KEY_YEAR, null).orEmpty(),
        )
    }

    fun select(context: Context, model: VehicleModel, color: VehicleColor): VehicleSelection {
        val year = Regex("(20\\d{2})").find(model.name)?.groupValues?.getOrNull(1)
            ?: if (model.id == "nwz150") "2025" else ""
        val selection = VehicleSelection(
            brandId = model.brandId,
            brandName = model.brandName,
            modelId = model.id,
            modelName = model.name,
            colorName = color.name,
            imagePath = color.imagePath,
            year = year,
        )
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_BRAND_ID, selection.brandId)
            .putString(KEY_BRAND_NAME, selection.brandName)
            .putString(KEY_MODEL_ID, selection.modelId)
            .putString(KEY_MODEL_NAME, selection.modelName)
            .putString(KEY_COLOR_NAME, selection.colorName)
            .putString(KEY_IMAGE_PATH, selection.imagePath)
            .putString(KEY_YEAR, selection.year)
            .apply()
        return selection
    }
}

/** 在线车型图：内存 LRU → 应用缓存目录 → GitHub 按需下载。 */
internal object CatalogImageCache {
    private const val IMAGE_DIR = "vehicle_catalog_images"
    private val cache = object : LruCache<String, Bitmap>(24 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }

    fun peek(path: String): ImageBitmap? = cache.get(path)?.asImageBitmap()

    fun load(context: Context, path: String): ImageBitmap? {
        cache.get(path)?.let { return it.asImageBitmap() }
        val app = context.applicationContext
        val file = cacheFile(app, path)
        val bitmap = if (file.isFile) {
            BitmapFactory.decodeFile(file.absolutePath)
        } else {
            val bytes = VehicleCatalog.fetchImage(app, path) ?: return null
            runCatching {
                file.parentFile?.mkdirs()
                file.writeBytes(bytes)
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } ?: return null
        cache.put(path, bitmap)
        return bitmap.asImageBitmap()
    }

    private fun cacheFile(context: Context, path: String): File {
        val safe = path.replace('/', '_').replace("..", "_")
        return File(File(context.cacheDir, IMAGE_DIR), safe)
    }
}
