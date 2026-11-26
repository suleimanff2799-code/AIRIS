package com.airis.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.*

class OrbView(c: Context) : View(c) {
    var online = false
        set(v) { field = v; invalidate() }
    var label = "INITIALISE\nAIRIS"
        set(v) { field = v; invalidate() }
    private var ang = 0f
    private var boost = 0f
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var core: RadialGradient? = null
    private val anim = ValueAnimator.ofFloat(0f, 360f).apply {
        duration = 9000; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator()
        addUpdateListener { ang = it.animatedValue as Float; invalidate() }
    }
    private val cyan = 0xFF00E5FF.toInt()

    override fun onAttachedToWindow() { super.onAttachedToWindow(); anim.start() }
    override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val r = min(w, h) / 2f * 0.9f
        core = RadialGradient(w / 2f, h / 2f, r * 0.62f, intArrayOf(cyan, 0x6600B8D4, 0x00000000), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
    }
    fun boot() { ValueAnimator.ofFloat(0f, 1f).apply { duration = 1500; addUpdateListener { boost = it.animatedValue as Float; invalidate() }; start() } }

    override fun onDraw(cv: Canvas) {
        val cx = width / 2f; val cy = height / 2f; val r = min(width, height) / 2f * 0.9f
        val a = if (online) 1f else 0.45f
        val pulse = if (online) 1f + 0.03f * sin(System.currentTimeMillis() / 400.0).toFloat() else 1f
        p.style = Paint.Style.FILL; p.shader = core; p.alpha = (255 * (if (online) 0.55f else 0.22f)).toInt()
        cv.drawCircle(cx, cy, r * 0.62f * pulse, p); p.shader = null
        p.style = Paint.Style.STROKE; p.color = cyan
        p.strokeWidth = 4f; p.alpha = (255 * a).toInt()
        cv.drawArc(RectF(cx - r, cy - r, cx + r, cy + r), ang, 90f, false, p)
        cv.drawArc(RectF(cx - r, cy - r, cx + r, cy + r), ang + 180f, 90f, false, p)
        val r2 = r * 0.84f; p.strokeWidth = 6f; p.alpha = (200 * a).toInt()
        cv.drawArc(RectF(cx - r2, cy - r2, cx + r2, cy + r2), -ang * 1.4f, 140f, false, p)
        val r3 = r * 0.72f; p.strokeWidth = 2f; p.alpha = (140 * a).toInt()
        p.pathEffect = DashPathEffect(floatArrayOf(6f, 12f), ang); cv.drawCircle(cx, cy, r3, p); p.pathEffect = null
        p.strokeWidth = 2f; p.alpha = (110 * a).toInt()
        for (i in 0 until 60) {
            val t = Math.toRadians(i * 6.0 + ang * 0.2); val l0 = r * 1.0f; val l1 = r * (if (i % 5 == 0) 1.07f else 1.035f)
            cv.drawLine(cx + cos(t).toFloat() * l0, cy + sin(t).toFloat() * l0, cx + cos(t).toFloat() * l1, cy + sin(t).toFloat() * l1, p)
        }
        if (boost in 0.01f..0.99f) { p.strokeWidth = 5f; p.alpha = ((1 - boost) * 255).toInt(); cv.drawCircle(cx, cy, r * (0.5f + boost * 0.6f), p) }
        p.style = Paint.Style.FILL; p.color = Color.WHITE; p.alpha = 255
        p.textAlign = Paint.Align.CENTER; p.textSize = r * 0.16f; p.letterSpacing = 0.15f
        p.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val lines = label.split("\n")
        lines.forEachIndexed { i, s -> cv.drawText(s, cx, cy + (i - (lines.size - 1) / 2f) * r * 0.22f + r * 0.055f, p) }
    }
}
