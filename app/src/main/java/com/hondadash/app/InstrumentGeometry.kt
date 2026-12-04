package com.hondadash.app

/** Snapshot of the rectangle actually drawn on the instrument, in instrument pixels. */
internal data class InstrumentGeometry(
    val canvasWidth: Int,
    val canvasHeight: Int,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val clipLeft: Float,
    val clipTop: Float,
    val clipRight: Float,
    val clipBottom: Float,
) {
    fun point(x: Float, y: Float, clamp: Boolean = false): Pair<Float, Float>? {
        if (!x.isFinite() || !y.isFinite()) return null
        val px = x * canvasWidth
        val py = y * canvasHeight
        val l = maxOf(left, clipLeft)
        val t = maxOf(top, clipTop)
        val r = minOf(right, clipRight)
        val b = minOf(bottom, clipBottom)
        if (right <= left || bottom <= top || r <= l || b <= t) return null
        if (!clamp && (px < l || px > r || py < t || py > b)) return null
        return ((px.coerceIn(l, r) - left) / (right - left)).coerceIn(0f, 1f) to
            ((py.coerceIn(t, b) - top) / (bottom - top)).coerceIn(0f, 1f)
    }

    companion object {
        fun create(width: Int, height: Int, sourceWidth: Int, sourceHeight: Int,
                   profile: StreamProfile, area: OutputDisplayArea): InstrumentGeometry {
            val margin = area.bounded(width, height)
            val rect = profile.rect(sourceWidth, sourceHeight,
                width - margin.left - margin.right, height - margin.top - margin.bottom)
            return InstrumentGeometry(width, height,
                margin.left + rect[0], margin.top + rect[1],
                margin.left + rect[2], margin.top + rect[3],
                margin.left.toFloat(), margin.top.toFloat(),
                (width - margin.right).toFloat(), (height - margin.bottom).toFloat())
        }
    }
}

/** Ignore a press in black margins, but always deliver release for an accepted gesture. */
internal class InstrumentGesture {
    private var active: InstrumentGeometry? = null

    @Synchronized
    fun point(action: Int, x: Float, y: Float, geometry: InstrumentGeometry?): Pair<Float, Float>? {
        if (action == 0) {
            active = null
            val point = geometry?.point(x, y) ?: return null
            active = geometry
            return point
        }
        val current = active ?: return null
        val point = current.point(x, y, clamp = true)
        if (action == 1 || action == 3) active = null
        return point
    }
}
