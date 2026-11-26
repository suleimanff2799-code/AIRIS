package com.airis.app

import com.google.mediapipe.tasks.components.containers.NormalizedLandmark
import kotlin.math.*

/** Turns hand landmarks into cursor movement, taps, long-press, drag, scroll and pause. */
class GestureEngine(private val p: Prefs) {
    private enum class St { IDLE, PENDING, HOLD, DRAG, DONE }
    private class Smp(val t: Long, val x: Float, val y: Float)

    @Volatile var paused = false
    @Volatile var hidden = false
    @Volatile var aspect = 0.75f
    @Volatile var mirror = true
    @Volatile var cx = 0f
    @Volatile var cy = 0f
    @Volatile var calibUntil = 0L
    var onCalibDone: ((Boolean) -> Unit)? = null
    private var cMinX = 1f; private var cMaxX = 0f; private var cMinY = 1f; private var cMaxY = 0f
    private var st = St.IDLE; private var pinching = false; private var hasPos = false; private var lost = true
    private var ax = 0f; private var ay = 0f; private var rx = 0f; private var ry = 0f
    private var t0 = 0L; private var lastSeen = 0L
    private var W = 1f; private var H = 1f
    private val hist = ArrayList<Smp>()

    private fun d(a: NormalizedLandmark, b: NormalizedLandmark) = hypot((a.x() - b.x()) * aspect, a.y() - b.y())
    private fun ext(l: List<NormalizedLandmark>, tip: Int, pip: Int) = d(l[tip], l[0]) > d(l[pip], l[0]) * 1.08f
    private fun mx(nx: Float) = if (mirror) 1f - nx else nx
    private fun gx(nx: Float) = (((mx(nx) - p.areaL) / (p.areaR - p.areaL) - 0.5f) * (p.cursorSens / 100f) + 0.5f).coerceIn(0f, 1f) * W
    private fun gy(ny: Float) = (((ny - p.areaT) / (p.areaB - p.areaT) - 0.5f) * (p.cursorSens / 100f) + 0.5f).coerceIn(0f, 1f) * H

    fun calibrate() {
        cMinX = 1f; cMaxX = 0f; cMinY = 1f; cMaxY = 0f
        calibUntil = android.os.SystemClock.uptimeMillis() + 6000
    }
    private fun finishCalib() {
        calibUntil = 0
        val ok = cMaxX - cMinX > 0.12f && cMaxY - cMinY > 0.12f
        if (ok) { p.areaL = cMinX; p.areaR = cMaxX; p.areaT = cMinY; p.areaB = cMaxY }
        onCalibDone?.invoke(ok)
    }

    fun reset() {
        AirisAccessibilityService.instance?.let { if (pinching && (st == St.HOLD || st == St.DRAG)) it.touchUp() }
        pinching = false; st = St.IDLE; hasPos = false; lost = true; paused = false; calibUntil = 0; hist.clear()
        AirisState.tracking = false
    }

    fun onResult(l: List<NormalizedLandmark>?, now: Long) {
        val s = AirisAccessibilityService.instance ?: return
        val cur = s.cursor ?: return
        val (w, h) = s.screen(); W = w; H = h
        cur.sizePx = p.cursorSize * s.density; cur.style = p.cursorStyle
        cur.color = Prefs.COLORS[p.cursorColor.coerceIn(0, 3)]
        if (l == null || l.size < 21) { if (now - lastSeen > 250) onLost(s, cur); return }
        lastSeen = now
        if (lost) { lost = false; AirisState.tracking = true; AirisState.status = "TRACKING"; AirisState.changed() }
        if (hidden) { cur.shown = false; return }
        cur.shown = true
        val scale = d(l[0], l[9]).coerceAtLeast(1e-4f)
        val pinchD = d(l[4], l[8]) / scale
        val gs = p.gestureSens / 100f
        val idx = ext(l, 8, 6); val mid = ext(l, 12, 10); val rng = ext(l, 16, 14); val pky = ext(l, 20, 18)
        val calibrating = calibUntil > 0
        if (calibrating) {
            val x = mx(l[8].x()); val y = l[8].y()
            cMinX = min(cMinX, x); cMaxX = max(cMaxX, x); cMinY = min(cMinY, y); cMaxY = max(cMaxY, y)
            if (now >= calibUntil) finishCalib()
        }
        if (paused) {
            if (!pinching && idx && !mid && !rng) { paused = false; AirisState.status = "TRACKING"; AirisState.changed() }
            else { cur.mode = 3; return }
        }
        if (!calibrating && !pinching && p.gPause && idx && mid && rng && pky && pinchD > 0.7f) {
            paused = true; cur.mode = 3; AirisState.status = "PAUSED - POINT TO RESUME"; AirisState.changed(); return
        }
        if (!calibrating) {
            if (!pinching && hasPos && pinchD < 0.30f * gs && d(l[8], l[0]) / scale > 1.0f) begin(l, now, cur)
            else if (pinching && pinchD > 0.50f * gs) end(s, cur, now)
        }
        if (pinching) pinch(s, cur, l, now) else free(l, now, cur, idx)
    }

    private fun free(l: List<NormalizedLandmark>, now: Long, cur: CursorView, idx: Boolean) {
        if (!idx && hasPos) { cur.mode = 0; return }
        val tx = gx(l[8].x()); val ty = gy(l[8].y())
        if (!hasPos) { cx = tx; cy = ty; hasPos = true }
        else {
            val dd = hypot(tx - cx, ty - cy) / hypot(W, H)
            if (dd > 0.0012f) { val a = 0.12f + min(1f, dd * 30f) * 0.75f; cx += (tx - cx) * a; cy += (ty - cy) * a }
        }
        cur.cx = cx; cur.cy = cy; cur.mode = 0
        hist.add(Smp(now, cx, cy))
        while (hist.isNotEmpty() && hist[0].t < now - 300) hist.removeAt(0)
    }

    private fun begin(l: List<NormalizedLandmark>, now: Long, cur: CursorView) {
        pinching = true; st = St.PENDING; t0 = now
        val a = hist.firstOrNull { it.t >= now - 130 }
        ax = a?.x ?: cx; ay = a?.y ?: cy
        cx = ax; cy = ay; rx = gx(l[5].x()); ry = gy(l[5].y())
        cur.mode = 1; cur.holdFrac = 0f; cur.cx = cx; cur.cy = cy
    }

    private fun pinch(s: AirisAccessibilityService, cur: CursorView, l: List<NormalizedLandmark>, now: Long) {
        val dx = gx(l[5].x()) - rx; val dy = gy(l[5].y()) - ry
        val disp = hypot(dx, dy); val el = now - t0; val longMs = p.longPressMs
        val dragThr = 0.025f * W; val scrollThr = 0.08f * W / (p.gestureSens / 100f)
        when (st) {
            St.PENDING -> {
                cur.holdFrac = min(1f, el / longMs.toFloat())
                if (el < longMs && disp > scrollThr) {
                    if (p.gScroll) {
                        val hd = if (abs(dx) > abs(dy)) (if (dx > 0) 3 else 2) else (if (dy > 0) 1 else 0)
                        s.swipe(if (p.invertScroll) hd xor 1 else hd, ax, ay); cur.scrollFlash(hd)
                    }
                    st = St.DONE; cur.mode = 0; cur.holdFrac = 0f
                } else if (el >= longMs) {
                    if (disp >= dragThr) {
                        if (p.gDrag) { s.touchDown(ax, ay); st = St.DRAG; cur.mode = 2; cur.holdFrac = 0f } else st = St.DONE
                    } else if (p.gLong) { s.touchDown(ax, ay); st = St.HOLD; cur.holdFrac = 1f } else st = St.DONE
                }
            }
            St.HOLD -> if (disp >= dragThr && p.gDrag) { st = St.DRAG; cur.mode = 2; cur.holdFrac = 0f }
            St.DRAG -> { cx = (ax + dx).coerceIn(0f, W); cy = (ay + dy).coerceIn(0f, H); s.touchMove(cx, cy) }
            else -> {}
        }
        cur.cx = cx; cur.cy = cy
    }

    private fun end(s: AirisAccessibilityService, cur: CursorView, now: Long) {
        when (st) {
            St.PENDING -> if (p.gTap && now - t0 < p.longPressMs) { s.tap(ax, ay); cur.tap() }
            St.HOLD, St.DRAG -> s.touchUp()
            else -> {}
        }
        pinching = false; st = St.IDLE; cur.mode = 0; cur.holdFrac = 0f; hist.clear()
    }

    private fun onLost(s: AirisAccessibilityService, cur: CursorView) {
        if (lost) return
        lost = true
        if (pinching) { if (st == St.HOLD || st == St.DRAG) s.touchUp(); pinching = false; st = St.IDLE }
        cur.mode = 3; cur.holdFrac = 0f
        AirisState.tracking = false; AirisState.status = "HAND NOT DETECTED"; AirisState.changed()
    }
}
