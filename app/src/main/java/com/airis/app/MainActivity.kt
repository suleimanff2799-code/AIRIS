package com.airis.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {
    private lateinit var orb: OrbView
    private lateinit var statusLine: TextView
    private lateinit var bootTv: TextView
    private lateinit var airBtn: Button
    private lateinit var banner: TextView
    private val vals = LinkedHashMap<String, TextView>()
    private var pending: (() -> Unit)? = null
    private val cy = 0xFF00E5FF.toInt()
    private val listener: () -> Unit = { refresh() }
    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { pending?.invoke(); pending = null }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun has(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    private fun glass(strokeAlpha: Int = 90) = GradientDrawable().apply {
        setColor(0x66101C2E); cornerRadius = dp(18).toFloat(); setStroke(dp(1), (cy and 0xFFFFFF) or (strokeAlpha shl 24))
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val root = ScrollView(this).apply { setBackgroundColor(Color.BLACK); isFillViewport = true }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(dp(20), dp(28), dp(20), dp(24)) }
        root.addView(col); setContentView(root)

        col.addView(TextView(this).apply { text = "AIRIS"; setTextColor(cy); textSize = 34f; letterSpacing = 0.45f; typeface = Typeface.create("sans-serif-thin", Typeface.BOLD); gravity = Gravity.CENTER })
        col.addView(TextView(this).apply { text = "AI GESTURE & VOICE CONTROL SYSTEM"; setTextColor(0xFF6E8CA8.toInt()); textSize = 10f; letterSpacing = 0.25f; gravity = Gravity.CENTER })

        orb = OrbView(this).apply { setOnClickListener { onOrb() } }
        col.addView(orb, LinearLayout.LayoutParams(dp(270), dp(270)).apply { topMargin = dp(18) })

        statusLine = TextView(this).apply { setTextColor(0xFF9FE9F7.toInt()); textSize = 12f; letterSpacing = 0.2f; gravity = Gravity.CENTER }
        col.addView(statusLine)
        bootTv = TextView(this).apply { setTextColor(0xFF00B8D4.toInt()); textSize = 11f; typeface = Typeface.MONOSPACE; minLines = 4; setPadding(0, dp(6), 0, dp(6)) }
        col.addView(bootTv)

        val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = glass(); setPadding(dp(16), dp(12), dp(16), dp(12)) }
        for (k in listOf("AI SYSTEM", "HAND TRACKING", "VOICE RECOGNITION", "AIR CONTROL", "CAMERA")) {
            val row = LinearLayout(this).apply { setPadding(0, dp(5), 0, dp(5)) }
            row.addView(TextView(this).apply { text = k; setTextColor(0xFFB8C7D9.toInt()); textSize = 12f; letterSpacing = 0.1f }, LinearLayout.LayoutParams(0, -2, 1f))
            val v = TextView(this).apply { textSize = 12f; typeface = Typeface.DEFAULT_BOLD; letterSpacing = 0.1f }
            vals[k] = v; row.addView(v); card.addView(row)
        }
        col.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

        airBtn = btn { onAir() }
        col.addView(airBtn, LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(14) })
        col.addView(btn("SETTINGS") { startActivity(Intent(this, SettingsActivity::class.java)) }, LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(8) })

        banner = TextView(this).apply {
            text = "Accessibility service is off. Tap to enable AIRIS system-wide control."
            setTextColor(0xFFFFC107.toInt()); textSize = 12f; gravity = Gravity.CENTER; setPadding(dp(8), dp(14), dp(8), 0)
            setOnClickListener { explainAccessibility() }
        }
        col.addView(banner)
    }

    private fun btn(t: String = "", f: () -> Unit) = Button(this).apply {
        text = t; setTextColor(cy); letterSpacing = 0.15f; background = glass(160); setOnClickListener { f() }
    }

    override fun onStart() { super.onStart(); AirisState.listeners.add(listener); refresh() }
    override fun onStop() { AirisState.listeners.remove(listener); super.onStop() }
    override fun onResume() { super.onResume(); refresh() }

    private fun refresh() {
        fun set(k: String, on: String, off: String, v: Boolean) { vals[k]?.apply { text = if (v) on else off; setTextColor(if (v) 0xFF00E676.toInt() else 0xFF607D8B.toInt()) } }
        val s = AirisState
        set("AI SYSTEM", "ONLINE", "OFFLINE", s.online); set("HAND TRACKING", "ACTIVE", "INACTIVE", s.tracking)
        set("VOICE RECOGNITION", "LISTENING", "IDLE", s.listening); set("AIR CONTROL", "ACTIVE", "INACTIVE", s.airControl)
        set("CAMERA", "CONNECTED", "DISCONNECTED", s.camera)
        statusLine.text = s.status
        orb.online = s.online; orb.label = if (s.online) "AIRIS\nONLINE" else "INITIALISE\nAIRIS"
        airBtn.text = if (s.airControl) "DEACTIVATE AIRCONTROL" else "ACTIVATE AIRCONTROL"
        banner.visibility = if (AirisAccessibilityService.instance == null) View.VISIBLE else View.GONE
    }

    private fun ensurePerms(next: () -> Unit) {
        val need = mutableListOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) need.add(Manifest.permission.POST_NOTIFICATIONS)
        val miss = need.filter { !has(it) }
        if (miss.isEmpty()) { next(); return }
        AlertDialog.Builder(this).setTitle("Permissions")
            .setMessage("Camera: track your hand (only while Air Control is on).\nMicrophone: hear your wake phrase and commands.\nNotifications: show the required 'AIRIS online' status while active.\n\nNothing is recorded or uploaded; speech recognition prefers on-device models.")
            .setPositiveButton("Continue") { _, _ ->
                pending = { if (has(Manifest.permission.CAMERA) || has(Manifest.permission.RECORD_AUDIO)) next() else Toast.makeText(this, "Camera or microphone permission is required.", Toast.LENGTH_LONG).show() }
                permLauncher.launch(miss.toTypedArray())
            }.setNegativeButton("Cancel", null).show()
    }

    private fun onOrb() {
        if (AirisState.online) { TrackingService.send(this, TrackingService.ACT_STOP); return }
        ensurePerms {
            orb.boot(); boot()
            TrackingService.send(this, TrackingService.ACT_START)
            if (AirisAccessibilityService.instance == null) explainAccessibility()
        }
    }

    private fun onAir() {
        if (AirisState.airControl) { TrackingService.send(this, TrackingService.ACT_AIR_OFF); return }
        if (AirisAccessibilityService.instance == null) { explainAccessibility(); return }
        ensurePerms { TrackingService.send(this, TrackingService.ACT_AIR_ON) }
    }

    private fun explainAccessibility() {
        AlertDialog.Builder(this).setTitle("Enable AIRIS accessibility service")
            .setMessage("AIRIS needs Android's Accessibility API to perform touches, swipes, Back and Home on your behalf, and to draw the cursor above other apps.\n\nIt does not read your screen, passwords or messages. Find 'AIRIS' under Accessibility > Installed apps and switch it on.")
            .setPositiveButton("Open settings") { _, _ -> startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            .setNegativeButton("Later", null).show()
    }

    private fun boot() {
        val lines = listOf("> CORE .......... OK", "> VISION MODULE .. READY", "> VOICE LINK ..... READY", "> AIRIS ONLINE")
        val h = Handler(Looper.getMainLooper()); bootTv.text = ""
        lines.forEachIndexed { i, s -> h.postDelayed({ bootTv.append(s + "\n") }, 350L * (i + 1)) }
        h.postDelayed({ bootTv.text = "" }, 3500)
    }
}
