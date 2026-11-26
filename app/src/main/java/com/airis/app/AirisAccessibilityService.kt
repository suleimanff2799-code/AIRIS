package com.airis.app

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.accessibilityservice.GestureDescription.StrokeDescription
import android.content.Intent
import android.graphics.Path
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent

class AirisAccessibilityService : AccessibilityService() {
    companion object { @Volatile var instance: AirisAccessibilityService? = null }

    private val main = Handler(Looper.getMainLooper())
    private lateinit var wm: WindowManager
    @Volatile var cursor: CursorView? = null
    private lateinit var prefs: Prefs
    val density get() = resources.displayMetrics.density

    // continuous-touch stream (long press / drag)
    private var stroke: StrokeDescription? = null
    private var streaming = false; private var ending = false; private var busy = false
    private var sx = 0f; private var sy = 0f
    @Volatile private var px = 0f
    @Volatile private var py = 0f
    private val step = 40L

    override fun onServiceConnected() {
        instance = this
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        prefs = Prefs(this)
        AirisState.changed()
    }
    override fun onAccessibilityEvent(e: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    override fun onUnbind(intent: Intent?): Boolean {
        showCursor(false); instance = null; AirisState.changed()
        return super.onUnbind(intent)
    }

    fun screen(): Pair<Float, Float> {
        val dm = DisplayMetrics()
        @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(dm)
        return dm.widthPixels.toFloat() to dm.heightPixels.toFloat()
    }

    fun showCursor(show: Boolean) = main.post {
        if (show && cursor == null) {
            val v = CursorView(this)
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT)
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            val (w, h) = screen(); v.cx = w / 2; v.cy = h / 2; v.mode = 3; v.shown = true
            try { wm.addView(v, lp); cursor = v } catch (e: Exception) { }
        } else if (!show) {
            cursor?.let { try { wm.removeView(it) } catch (e: Exception) { } }
            cursor = null
        }
    }

    fun tap(x: Float, y: Float) = main.post {
        val p = Path().apply { moveTo(x, y); lineTo(x, y) }
        try { dispatchGesture(GestureDescription.Builder().addStroke(StrokeDescription(p, 0, 45)).build(), null, null) } catch (e: Exception) { }
    }

    /** dir = direction the FINGER travels: 0 up, 1 down, 2 left, 3 right. */
    fun swipe(dir: Int, x: Float, y: Float) = main.post {
        val (w, h) = screen(); val sp = prefs.scrollSpeed / 100f
        val dist = (if (dir < 2) h else w) * 0.38f * sp
        val x0 = x.coerceIn(w * 0.15f, w * 0.85f); val y0 = y.coerceIn(h * 0.2f, h * 0.8f)
        var x1 = x0; var y1 = y0
        when (dir) {
            0 -> y1 = (y0 - dist).coerceAtLeast(h * 0.05f)
            1 -> y1 = (y0 + dist).coerceAtMost(h * 0.95f)
            2 -> x1 = (x0 - dist).coerceAtLeast(w * 0.05f)
            else -> x1 = (x0 + dist).coerceAtMost(w * 0.95f)
        }
        val p = Path().apply { moveTo(x0, y0); lineTo(x1, y1) }
        val dur = (260f / sp).toLong().coerceIn(120L, 600L)
        try { dispatchGesture(GestureDescription.Builder().addStroke(StrokeDescription(p, 0, dur)).build(), null, null) } catch (e: Exception) { }
    }

    fun touchDown(x: Float, y: Float) = main.post {
        if (streaming) return@post
        streaming = true; ending = false; sx = x; sy = y; px = x; py = y; send(true)
    }
    fun touchMove(x: Float, y: Float) { px = x; py = y }
    fun touchUp() = main.post { if (streaming) { ending = true; if (!busy) send(false) } }

    private fun send(first: Boolean) {
        if (!streaming) return
        val p = Path().apply { moveTo(sx, sy); lineTo(px, py) }
        val will = !ending
        val s = if (first || stroke == null) StrokeDescription(p, 0, step, will) else stroke!!.continueStroke(p, 0, step, will)
        stroke = s; sx = px; sy = py; busy = true
        val ok = try {
            dispatchGesture(GestureDescription.Builder().addStroke(s).build(), object : GestureResultCallback() {
                override fun onCompleted(g: GestureDescription?) { busy = false; if (will) send(false) else { streaming = false; stroke = null } }
                override fun onCancelled(g: GestureDescription?) { busy = false; streaming = false; stroke = null }
            }, null)
        } catch (e: Exception) { false }
        if (!ok) { busy = false; streaming = false; stroke = null }
    }

    fun back() = performGlobalAction(GLOBAL_ACTION_BACK)
    fun home() = performGlobalAction(GLOBAL_ACTION_HOME)

    /** Returns the matched app label, or null. */
    fun openApp(name: String): String? {
        val q = name.lowercase().replace(Regex("\\b(the|app|application)\\b"), "").replace(" ", "")
        if (q.isBlank()) return null
        val pm = packageManager
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val m = pm.queryIntentActivities(i, 0).map { it to it.loadLabel(pm).toString() }.filter {
            val l = it.second.lowercase().replace(" ", "")
            l.contains(q) || (l.length >= 3 && q.contains(l))
        }.minByOrNull { it.second.length } ?: return null
        val launch = pm.getLaunchIntentForPackage(m.first.activityInfo.packageName) ?: return null
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try { startActivity(launch); m.second } catch (e: Exception) { null }
    }
}
