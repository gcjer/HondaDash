package com.hondadash.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.SystemClock
import android.view.View
import kotlin.math.min

/** 微信扫一扫风格的取景框：外面压暗，四角高亮，一条扫描线。 */
internal class ScanOverlayView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val frame = RectF()
    private val dim = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(130, 0, 0, 0) }
    private val corner = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 3 * density
        strokeCap = Paint.Cap.ROUND
    }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(190, 255, 255, 255)
        strokeWidth = 2 * density
    }

    init {
        setWillNotDraw(false)
        isClickable = false
        isFocusable = false
    }

    override fun onDraw(canvas: Canvas) {
        val side = min(width, height) * 0.68f
        val left = (width - side) / 2f
        val top = (height - side) / 2f
        val right = left + side
        val bottom = top + side
        frame.set(left, top, right, bottom)

        val mask = Path().apply {
            fillType = Path.FillType.EVEN_ODD
            addRect(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW)
            addRoundRect(frame, 22 * density, 22 * density, Path.Direction.CW)
        }
        canvas.drawPath(mask, dim)

        val length = side * 0.12f
        val gap = 8 * density
        // 左上
        canvas.drawLine(left + gap, top + gap + length, left + gap, top + gap, corner)
        canvas.drawLine(left + gap, top + gap, left + gap + length, top + gap, corner)
        // 右上
        canvas.drawLine(right - gap - length, top + gap, right - gap, top + gap, corner)
        canvas.drawLine(right - gap, top + gap, right - gap, top + gap + length, corner)
        // 左下
        canvas.drawLine(left + gap, bottom - gap - length, left + gap, bottom - gap, corner)
        canvas.drawLine(left + gap, bottom - gap, left + gap + length, bottom - gap, corner)
        // 右下
        canvas.drawLine(right - gap - length, bottom - gap, right - gap, bottom - gap, corner)
        canvas.drawLine(right - gap, bottom - gap - length, right - gap, bottom - gap, corner)

        val progress = (SystemClock.uptimeMillis() % 1600L) / 1600f
        val scanY = top + gap + (side - gap * 2) * progress
        canvas.drawLine(left + gap * 2, scanY, right - gap * 2, scanY, line)
        postInvalidateOnAnimation()
    }
}
