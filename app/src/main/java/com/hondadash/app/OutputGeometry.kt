package com.hondadash.app

/** 画面在仪表画布中的真实内容矩形（已扣除显示区域留白，并包含 FIT/CROP 结果）。 */
internal data class OutputRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
}

/**
 * 绘制和触摸共用的一套坐标换算。
 *
 * <p>FIT 会留黑边，CROP 会超出可用区域；触摸必须按真实内容矩形反算，
 * 不能简单把「可用区域」映射成整个源画面。
 */
internal object OutputGeometry {

    fun contentRect(
        canvasWidth: Int,
        canvasHeight: Int,
        sourceWidth: Int,
        sourceHeight: Int,
        scale: StreamProfile.Scale,
        area: OutputDisplayArea,
    ): OutputRect? {
        if (canvasWidth <= 0 || canvasHeight <= 0 || sourceWidth <= 0 || sourceHeight <= 0) return null
        val margin = area.bounded(canvasWidth, canvasHeight)
        val usableWidth = canvasWidth - margin.left - margin.right
        val usableHeight = canvasHeight - margin.top - margin.bottom
        if (usableWidth <= 0 || usableHeight <= 0) return null
        val bounds = StreamProfile.rectFor(scale, sourceWidth, sourceHeight, usableWidth, usableHeight)
        return OutputRect(
            margin.left + bounds[0],
            margin.top + bounds[1],
            margin.left + bounds[2],
            margin.top + bounds[3],
        )
    }

    /** 屏幕上真正可见的内容矩形：FIT 是内容本身，CROP 要和留白区域取交集。 */
    fun visibleRect(content: OutputRect, canvasWidth: Int, canvasHeight: Int, area: OutputDisplayArea): OutputRect {
        val margin = area.bounded(canvasWidth, canvasHeight)
        return OutputRect(
            maxOf(content.left, margin.left.toFloat()),
            maxOf(content.top, margin.top.toFloat()),
            minOf(content.right, (canvasWidth - margin.right).toFloat()),
            minOf(content.bottom, (canvasHeight - margin.bottom).toFloat()),
        )
    }

    /** 返回源画面像素坐标；点在黑边/留白外时返回 null。 */
    fun mapTouch(
        x: Float,
        y: Float,
        canvasWidth: Int,
        canvasHeight: Int,
        sourceWidth: Int,
        sourceHeight: Int,
        scale: StreamProfile.Scale,
        area: OutputDisplayArea,
    ): Pair<Int, Int>? {
        val content = contentRect(canvasWidth, canvasHeight, sourceWidth, sourceHeight, scale, area) ?: return null
        val visible = visibleRect(content, canvasWidth, canvasHeight, area)
        if (visible.width <= 0f || visible.height <= 0f) return null
        val screenX = x * canvasWidth
        val screenY = y * canvasHeight
        if (screenX < visible.left || screenX > visible.right ||
            screenY < visible.top || screenY > visible.bottom
        ) {
            return null
        }
        val nx = ((screenX - content.left) / content.width).coerceIn(0f, 1f)
        val ny = ((screenY - content.top) / content.height).coerceIn(0f, 1f)
        return (nx * sourceWidth).toInt().coerceIn(0, sourceWidth - 1) to
            (ny * sourceHeight).toInt().coerceIn(0, sourceHeight - 1)
    }
}
