package com.hondadash.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF

/** The decoder owns its input bitmap. Copy once only for an active instrument output. */
internal class VideoPreview {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var bitmap: Bitmap? = null
    private var serial = 0L

    @Synchronized
    fun update(frame: Bitmap) {
        val previous = bitmap
        val target = if (previous?.width == frame.width && previous.height == frame.height) {
            previous
        } else {
            previous?.recycle()
            Bitmap.createBitmap(frame.width, frame.height, Bitmap.Config.ARGB_8888).also { bitmap = it }
        }
        Canvas(target).drawBitmap(frame, 0f, 0f, paint)
        serial++
    }

    @Synchronized
    fun clear() {
        bitmap?.recycle()
        bitmap = null
        serial++
    }

    fun source(profile: StreamProfile, displayArea: OutputDisplayArea, geometry: (InstrumentGeometry) -> Unit): MirrorSession.FrameSource = object : MirrorSession.FrameSource {
        private var drawn = -1L
        private var fresh = false
        private val area = RectF()

        /** 编码器画布按仪表协商结果，可能与预设不同，所以排版也用协商后的尺寸。 */
        @Volatile
        private var canvasProfile: StreamProfile = profile

        override fun layout(profile: StreamProfile) {
            canvasProfile = profile
        }

        override fun draw(canvas: Canvas, paint: Paint, frame: Int): Boolean = synchronized(this@VideoPreview) {
            val picture = bitmap ?: return@synchronized false
            if (drawn != serial) {
                val next = InstrumentGeometry.create(canvas.width, canvas.height,
                    picture.width, picture.height, canvasProfile, displayArea)
                area.set(next.left, next.top, next.right, next.bottom)
                canvas.drawColor(Color.BLACK)
                canvas.save()
                canvas.clipRect(
                    next.clipLeft, next.clipTop, next.clipRight, next.clipBottom,
                )
                canvas.drawBitmap(picture, null, area, this@VideoPreview.paint)
                canvas.restore()
                geometry(next)
                drawn = serial
                fresh = true
            }
            true
        }

        override fun hasFreshFrame(): Boolean = synchronized(this@VideoPreview) {
            bitmap != null && (drawn != serial || fresh)
        }

        override fun freshFrame() = fresh
        override fun submitted() { fresh = false }
    }
}

internal class InstrumentOutput(
    context: Context,
    route: Route,
    profile: StreamProfile,
    preview: VideoPreview?,
    displayArea: OutputDisplayArea = OutputDisplayArea(),
    onStatus: (String) -> Unit,
    onLog: (String) -> Unit,
    onFinished: () -> Unit,
    onLearned: (Int, Int, String, String) -> Unit = { _, _, _, _ -> },
    onNegotiated: (Int, Int) -> Unit = { _, _ -> },
) {
    @Volatile private var drawnGeometry: InstrumentGeometry? = null
    private val gesture = InstrumentGesture()
    private val session = MirrorSession(context, route, profile,
        preview?.source(profile, displayArea) { drawnGeometry = it }, object : MirrorSession.Listener {
        override fun log(message: String) {
            if (!message.startsWith("FPS：") && !message.startsWith("手机耗时") &&
                !message.startsWith("新来源帧") && !message.startsWith("封包/发送") &&
                !message.startsWith("节奏：")) onLog(message)
        }

        override fun stats(message: String) = onStatus(message)
        override fun finished() = onFinished()
        override fun learned(width: Int, height: Int, huid: String, name: String) =
            onLearned(width, height, huid, name)

        override fun negotiated(width: Int, height: Int) = onNegotiated(width, height)
    })

    fun run() = session.run()
    fun stop() = session.stop()

    /** 仪表触摸回传（在媒体通道上报，命令 32）。 */
    fun touchSink(sink: MirrorSession.TouchSink) = session.touchSink { action, x, y ->
        gesture.point(action, x, y, drawnGeometry)?.let { sink.touch(action, it.first, it.second) }
    }

}
