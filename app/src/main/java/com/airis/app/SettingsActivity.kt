package com.airis.app

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.text.Editable
import android.text.TextWatcher
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat

class SettingsActivity : AppCompatActivity() {
    private lateinit var p: Prefs
    private lateinit var box: LinearLayout
    private var tts: TextToSpeech? = null
    private val cy = 0xFF00E5FF.toInt()
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun head(t: String) = box.addView(TextView(this).apply { text = t; setTextColor(cy); textSize = 13f; letterSpacing = 0.2f; setPadding(0, dp(24), 0, dp(6)) })
    private fun note(t: String) = box.addView(TextView(this).apply { text = t; setTextColor(0xFF8FA3B8.toInt()); textSize = 12f; setPadding(0, dp(4), 0, dp(4)) })
    private fun sw(t: String, get: () -> Boolean, set: (Boolean) -> Unit) = box.addView(SwitchCompat(this).apply {
        text = t; setTextColor(Color.WHITE); isChecked = get(); setPadding(0, dp(6), 0, dp(6)); setOnCheckedChangeListener { _, c -> set(c) }
    })
    private fun sk(t: String, min: Int, max: Int, get: () -> Int, set: (Int) -> Unit, u: String = "") {
        val lab = TextView(this).apply { text = "$t: ${get()}$u"; setTextColor(Color.WHITE); setPadding(0, dp(8), 0, 0) }
        val sb = SeekBar(this).apply {
            this.max = max - min; progress = get() - min
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, v: Int, user: Boolean) { if (user) { set(v + min); lab.text = "$t: ${v + min}$u" } }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        box.addView(lab); box.addView(sb)
    }
    private fun btn(t: String, f: () -> Unit) = box.addView(Button(this).apply { text = t; setOnClickListener { f() } })
    private fun choice(t: String, opts: List<String>, get: () -> Int, set: (Int) -> Unit) {
        val b = Button(this)
        fun lab() { b.text = "$t: ${opts[get().coerceIn(0, opts.size - 1)]}" }
        lab(); b.setOnClickListener { set((get() + 1) % opts.size); lab() }; box.addView(b)
    }

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        p = Prefs(this)
        tts = TextToSpeech(this) { }
        box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(24), dp(20), dp(40)) }
        setContentView(ScrollView(this).apply { setBackgroundColor(Color.BLACK); addView(box) })
        box.addView(TextView(this).apply { text = "SETTINGS"; setTextColor(cy); textSize = 24f; letterSpacing = 0.3f })

        head("VOICE")
        sw("Voice activation", { p.voiceOn }, { p.voiceOn = it; if (AirisState.online) TrackingService.send(this, TrackingService.ACT_VOICE) })
        box.addView(TextView(this).apply { text = "Wake phrase (default: hi airis)"; setTextColor(Color.WHITE); setPadding(0, dp(8), 0, 0) })
        box.addView(EditText(this).apply {
            setText(p.wake); setTextColor(Color.WHITE); setSingleLine()
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(e: Editable?) { val w = e.toString().trim().lowercase(); if (w.length >= 3) p.wake = w }
                override fun beforeTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
                override fun onTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
            })
        })
        btn("Choose voice" + if (p.voiceName.isNotEmpty()) " (${p.voiceName})" else "") { pickVoice() }
        sk("Speech volume", 10, 100, { p.volume }, { p.volume = it }, "%")
        btn("Test voice") { tts?.speak("Greetings.", TextToSpeech.QUEUE_FLUSH, android.os.Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, p.volume / 100f) }, "t") }
        note("Voice and wake phrase changes apply immediately; voice choice applies after restarting AIRIS.")

        head("CURSOR")
        sk("Cursor size", 16, 64, { p.cursorSize }, { p.cursorSize = it }, " dp")
        choice("Cursor style", listOf("Ring + dot", "Crosshair ring"), { p.cursorStyle }, { p.cursorStyle = it })
        choice("Cursor colour", Prefs.COLOR_NAMES, { p.cursorColor }, { p.cursorColor = it })
        sk("Cursor sensitivity", 60, 200, { p.cursorSens }, { p.cursorSens = it }, "%")

        head("GESTURES")
        sk("Gesture sensitivity (pinch)", 60, 150, { p.gestureSens }, { p.gestureSens = it }, "%")
        sk("Scroll speed", 50, 200, { p.scrollSpeed }, { p.scrollSpeed = it }, "%")
        sk("Long-press duration", 250, 1200, { p.longPressMs }, { p.longPressMs = it }, " ms")
        sw("Tap (quick pinch)", { p.gTap }, { p.gTap = it })
        sw("Long press (hold pinch)", { p.gLong }, { p.gLong = it })
        sw("Drag and drop (hold, then move)", { p.gDrag }, { p.gDrag = it })
        sw("Scroll (pinch and swing)", { p.gScroll }, { p.gScroll = it })
        sw("Open palm pauses tracking", { p.gPause }, { p.gPause = it })
        sw("Invert scroll direction", { p.invertScroll }, { p.invertScroll = it })
        note("Default: hand swings up -> page moves up, like a finger on the screen.")
        choice("Camera", listOf("Front", "Back"), { if (p.useFront) 0 else 1 }, { p.useFront = it == 0 })
        btn("Calibrate reach area") {
            if (AirisAccessibilityService.instance == null) Toast.makeText(this, "Enable the accessibility service first.", Toast.LENGTH_LONG).show()
            else { TrackingService.send(this, TrackingService.ACT_CALIBRATE); Toast.makeText(this, "For 6 seconds, sweep your fingertip around the edges of your comfortable range.", Toast.LENGTH_LONG).show() }
        }

        head("PERMISSIONS & BATTERY")
        btn("Accessibility service") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        btn("App permissions (camera, mic, notifications)") { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:$packageName"))) }
        btn("Battery optimisation") { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        note("Samsung: Settings > Battery > Background usage limits > Never sleeping apps > add AIRIS. This keeps voice listening alive with the screen off.")

        head("PRIVACY")
        sw("Prefer on-device speech recognition", { p.offlineSpeech }, { p.offlineSpeech = it })
        note("The camera only runs while Air Control is on. Frames are processed on-device and never stored or sent. The microphone is only acted on after the wake phrase. Android shows its camera/mic indicator whenever they are in use.")
        btn("Reset all AIRIS settings") { p.sp.edit().clear().apply(); recreate() }
    }

    private fun pickVoice() {
        val v = tts?.voices?.filter { it.locale.language == "en" }?.sortedBy { it.name }
        if (v.isNullOrEmpty()) { Toast.makeText(this, "No voices available yet.", Toast.LENGTH_SHORT).show(); return }
        AlertDialog.Builder(this).setTitle("Voice").setItems(v.map { it.name }.toTypedArray()) { _, i -> p.voiceName = v[i].name; tts?.voice = v[i]; recreate() }.show()
    }

    override fun onDestroy() { tts?.shutdown(); super.onDestroy() }
}
