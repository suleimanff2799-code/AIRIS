package com.airis.app

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.view.View
import kotlin.math.sin

/** Full-screen, non-touchable overlay that draws the glowing air cursor. */
class CursorView(c: Context) : View(c) {
    @Volatile var cx = 0f
    @Volatile var cy = 0f
    @Volatile var shown = false
    @Volatile var mode = 0          // 0 idle, 1 pinch/hold, 2 drag, 3 paused / hand lost
    @Volatile var sizePx = 64f
    @Volatile var style = 0
    @Volatile var color = Color.CYAN
    @Volatile var holdFrac = 0f
    private var tapT = 0L
    private var scrollT = 0L
    private var scrollDir = 0
    private val pa = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.style = Paint.Style.STROKE }
    private val pf = Paint(Paint.ANTI_ALIAS_FLAG)

    fun tap() { tapT = SystemClock.uptimeMillis() }
    fun scrollFlash(dir: Int) { scrollDir = dir; scrollT = SystemClock.uptimeMillis() }
    private fun a(al: Int) = (color and 0xFFFFFF) or (al.coerceIn(0, 255) shl 24)

    override fun onDraw(cv: Canvas) {
        if (!shown) return
        val now = SystemClock.uptimeMillis()
        val dim = mode == 3
        val r = sizePx / 2f
        val rr = r * (1f + 0.06f * sin(now / 300.0).toFloat()) * (if (mode == 1) 0.85f else 1f)
        pa.strokeWidth = r * 0.7f; pa.color = a(if (dim) 12 else 30); cv.drawCircle(cx, cy, rr, pa)
        pa.strokeWidth = r * 0.35f; pa.color = a(if (dim) 30 else 70); cv.drawCircle(cx, cy, rr, pa)
        pa.strokeWidth = 3f; pa.color = a(if (dim) 110 else 255)
        cv.drawCircle(cx, cy, rr, pa)
        if (style == 1) for ((dx, dy) in listOf(0f to -1f, 0f to 1f, -1f to 0f, 1f to 0f))
            cv.drawLine(cx + dx * rr * 0.55f, cy + dy * rr * 0.55f, cx + dx * rr * 1.3f, cy + dy * rr * 1.3f, pa)
        pf.color = a(if (dim) 110 else 255); cv.drawCircle(cx, cy, r * 0.14f, pf)
        if (mode == 2) { pf.color = a(70); cv.drawCircle(cx, cy, rr, pf) }
        if (mode == 1 && holdFrac > 0f) {
            pa.strokeWidth = 6f; pa.color = a(255)
            cv.drawArc(RectF(cx - rr * 1.25f, cy - rr * 1.25f, cx + rr * 1.25f, cy + rr * 1.25f), -90f, 360f * holdFrac, false, pa)
        }
        val t = (now - tapT) / 400f
        if (t in 0f..1f) { pa.strokeWidth = 4f; pa.color = a(((1 - t) * 255).toInt()); cv.drawCircle(cx, cy, r * (1f + t * 1.4f), pa) }
        val s = (now - scrollT) / 600f
        if (s in 0f..1f) {
            val (dx, dy) = when (scrollDir) { 0 -> 0f to -1f; 1 -> 0f to 1f; 2 -> -1f to 0f; else -> 1f to 0f }
            pa.strokeWidth = 6f; pa.color = a(((1 - s) * 255).toInt())
            val s0 = r * 1.3f; val s1 = r * (1.3f + s * 1.6f)
            cv.drawLine(cx + dx * s0, cy + dy * s0, cx + dx * s1, cy + dy * s1, pa)
            pf.color = pa.color; cv.drawCircle(cx + dx * s1, cy + dy * s1, 8f, pf)
        }
        postInvalidateOnAnimation()
    }
}
