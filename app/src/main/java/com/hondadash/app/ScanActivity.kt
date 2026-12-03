package com.hondadash.app

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Color
import android.hardware.camera2.CaptureRequest
import android.os.Bundle
import android.util.Size
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.LuminanceSource
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 扫仪表屏幕上的 Wi-Fi 二维码。
 *
 * <p>只识别二维码，不做 Wi-Fi 连接：解析与连接分别在 [QrWifi] / [WifiConnector] 里，
 * 这样扫码、解析、连接三段都能单独测试。
 */
class ScanActivity : ComponentActivity() {

    companion object {
        const val EXTRA_TEXT = "text"
    }

    private var preview: PreviewView? = null
    private var provider: ProcessCameraProvider? = null
    private var analysis: ImageAnalysis? = null
    private var handled = false
    private val worker = Executors.newSingleThreadExecutor()
    private val pickImage = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@registerForActivityResult
        worker.execute {
            val text = decodeImage(uri)
            runOnUiThread {
                if (text.isNullOrBlank()) {
                    Toast.makeText(this, "图片里没有识别到二维码，换一张清晰的截图试试", Toast.LENGTH_LONG).show()
                } else {
                    onText(text)
                }
            }
        }
    }
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            startCamera()
        } else {
            Toast.makeText(this, "需要相机权限才能扫码", Toast.LENGTH_LONG).show()
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(buildLayout())
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startCamera()
        } else {
            permission.launch(Manifest.permission.CAMERA)
        }
    }

    private fun buildLayout(): FrameLayout {
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        val view = PreviewView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT,
            )
        }
        preview = view
        root.addView(view)
        val gallery = TextView(this).apply {
            text = "相册"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setPadding((20 * resources.displayMetrics.density).toInt(), (16 * resources.displayMetrics.density).toInt(),
                (20 * resources.displayMetrics.density).toInt(), (16 * resources.displayMetrics.density).toInt())
            setOnClickListener { pickImage.launch("image/*") }
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.START,
            )
        }
        root.addView(gallery)
        val hint = TextView(this).apply {
            text = "把仪表屏幕上的 Wi-Fi 二维码放进取景框；扫不上可点左上角「相册」选截图"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            gravity = Gravity.CENTER
            setShadowLayer(6f, 0f, 2f, Color.BLACK)
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM,
            ).apply { bottomMargin = (72 * resources.displayMetrics.density).toInt() }
        }
        root.addView(hint)
        val cancel = TextView(this).apply {
            text = "取消"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setPadding((20 * resources.displayMetrics.density).toInt(), (16 * resources.displayMetrics.density).toInt(),
                (20 * resources.displayMetrics.density).toInt(), (16 * resources.displayMetrics.density).toInt())
            setOnClickListener { finish() }
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END,
            )
        }
        root.addView(cancel)
        return root
    }

    @androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
    private fun startCamera() {
        val context = this
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val cameraProvider = runCatching { future.get() }.getOrNull()
            if (cameraProvider == null) {
                Toast.makeText(context, "无法打开相机", Toast.LENGTH_LONG).show()
                finish()
                return@addListener
            }
            provider = cameraProvider
            val previewUseCase = Preview.Builder().build().also {
                it.setSurfaceProvider(preview?.surfaceProvider)
            }
            val analysisBuilder = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                // 保留细节给 QR，同时别用最高分辨率拖慢每帧解码。
                .setResolutionSelector(
                    ResolutionSelector.Builder()
                        .setResolutionStrategy(
                            ResolutionStrategy(
                                Size(1600, 1200),
                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                            ),
                        )
                        .build(),
                )
            // 仪表屏幕常有反光/偏暗，强制连续对焦，避免固定焦距扫不清。
            runCatching {
                Camera2Interop.Extender(analysisBuilder)
                    .setCaptureRequestOption(
                        CaptureRequest.CONTROL_AF_MODE,
                        CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE,
                    )
            }
            val analyzer = analysisBuilder.build()
                .also { it.setAnalyzer(worker, QrAnalyzer { text -> runOnUiThread { onText(text) } }) }
            analysis = analyzer
            runCatching {
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, previewUseCase, analyzer)
            }.onFailure {
                Toast.makeText(context, "相机启动失败：" + (it.message ?: "未知原因"), Toast.LENGTH_LONG).show()
                finish()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun decodeImage(uri: android.net.Uri): String? = runCatching {
        contentResolver.openInputStream(uri)?.use { stream ->
            val bitmap = BitmapFactory.decodeStream(stream) ?: return@use null
            val width = bitmap.width
            val height = bitmap.height
            val pixels = IntArray(width * height)
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
            bitmap.recycle()
            val source = RGBLuminanceSource(width, height, pixels)
            decodeSource(source)
        }
    }.getOrNull()

    private fun decodeSource(source: LuminanceSource): String? {
        val reader = MultiFormatReader().apply {
            setHints(
                mapOf(
                    DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                    DecodeHintType.TRY_HARDER to true,
                    DecodeHintType.ALSO_INVERTED to true,
                ),
            )
        }
        reader.reset()
        val normal = runCatching {
            reader.decodeWithState(BinaryBitmap(HybridBinarizer(source)))
        }.getOrNull()
        if (normal != null) return normal.text
        reader.reset()
        return runCatching {
            reader.decodeWithState(BinaryBitmap(HybridBinarizer(source.invert())))
        }.getOrNull()?.text
    }

    private fun onText(text: String) {
        if (handled) return
        handled = true
        setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_TEXT, text))
        finish()
    }

    override fun onDestroy() {
        runCatching { analysis?.clearAnalyzer() }
        runCatching { provider?.unbindAll() }
        provider = null
        analysis = null
        worker.shutdownNow()
        super.onDestroy()
    }

    /** 只认二维码；Y 平面直接交给 ZXing，避免多一次 YUV→RGB 转换。 */
    private class QrAnalyzer(private val onText: (String) -> Unit) : ImageAnalysis.Analyzer {
        private val reader = MultiFormatReader().apply {
            setHints(
                mapOf(
                    DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                    DecodeHintType.TRY_HARDER to true,
                    DecodeHintType.ALSO_INVERTED to true,
                ),
            )
        }
        private val busy = AtomicBoolean(false)

        override fun analyze(image: ImageProxy) {
            if (!busy.compareAndSet(false, true)) {
                image.close()
                return
            }
            try {
                val plane = image.planes.firstOrNull() ?: return
                val width = image.width
                val height = image.height
                if (width <= 0 || height <= 0) return
                val buffer = plane.buffer
                val rowStride = plane.rowStride
                val pixelStride = plane.pixelStride.coerceAtLeast(1)
                val data = ByteArray(width * height)
                if (pixelStride == 1 && rowStride == width) {
                    buffer.get(data, 0, minOf(buffer.remaining(), data.size))
                } else {
                    val row = ByteArray(rowStride)
                    var offset = 0
                    for (y in 0 until height) {
                        if (buffer.remaining() < rowStride) break
                        buffer.get(row, 0, rowStride)
                        for (x in 0 until width) data[offset + x] = row[x * pixelStride]
                        offset += width
                    }
                }
                val (oriented, orientedWidth, orientedHeight) = rotateY(
                    data, width, height, image.imageInfo.rotationDegrees,
                )
                val source = PlanarYUVLuminanceSource(
                    oriented, orientedWidth, orientedHeight, 0, 0, orientedWidth, orientedHeight, false,
                )
                val value = decode(source)
                if (!value.isNullOrBlank()) onText(value)
            } catch (_: Exception) {
                // 没扫到/帧不完整都走这里，忽略即可。
            } finally {
                reader.reset()
                busy.set(false)
                image.close()
            }
        }

        private fun decode(source: LuminanceSource): String? {
            reader.reset()
            val normal = runCatching {
                reader.decodeWithState(BinaryBitmap(HybridBinarizer(source)))
            }.getOrNull()
            if (normal != null) return normal.text
            reader.reset()
            return runCatching {
                reader.decodeWithState(BinaryBitmap(HybridBinarizer(source.invert())))
            }.getOrNull()?.text
        }

        /** 相机 YUV 帧不随屏幕旋转；按 rotationDegrees 把亮度平面转正，ZXing 才认竖着扫的二维码。 */
        private fun rotateY(data: ByteArray, width: Int, height: Int, degrees: Int): Triple<ByteArray, Int, Int> {
            val d = ((degrees % 360) + 360) % 360
            if (d == 0) return Triple(data, width, height)
            val out = ByteArray(data.size)
            when (d) {
                90 -> {
                    for (y in 0 until height) for (x in 0 until width) {
                        out[x * height + (height - 1 - y)] = data[y * width + x]
                    }
                    return Triple(out, height, width)
                }
                180 -> {
                    for (i in data.indices) out[i] = data[data.size - 1 - i]
                    return Triple(out, width, height)
                }
                else -> {
                    for (y in 0 until height) for (x in 0 until width) {
                        out[(width - 1 - x) * height + y] = data[y * width + x]
                    }
                    return Triple(out, height, width)
                }
            }
        }
    }
}
