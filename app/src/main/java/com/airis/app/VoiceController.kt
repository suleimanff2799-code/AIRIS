package com.airis.app

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/**
 * Wake-phrase gated voice assistant. Audio is only acted on after the wake phrase
 * (12 s window); recognition prefers on-device models. Needs the foreground service to keep the mic.
 */
class VoiceController(private val svc: TrackingService, private val p: Prefs) {
    private val h = Handler(Looper.getMainLooper())
    private var rec: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private val pending = ArrayList<String>()
    private var active = false; private var speaking = false; private var listening = false
    private var awakeUntil = 0L

    init {
        h.post {
            tts = TextToSpeech(svc) { st ->
                if (st == TextToSpeech.SUCCESS) {
                    tts?.let { t ->
                        t.language = Locale.UK; t.setPitch(0.85f); t.setSpeechRate(0.95f)
                        t.voices?.firstOrNull { it.name == p.voiceName }?.let { t.voice = it }
                        t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                            override fun onStart(id: String?) {}
                            override fun onDone(id: String?) { done() }
                            @Deprecated("") override fun onError(id: String?) { done() }
                        })
                    }
                    ttsReady = true; pending.forEach { speak(it) }; pending.clear()
                }
            }
        }
    }

    private fun done() = h.post { speaking = false; if (active) h.postDelayed({ listen() }, 200) }

    fun say(text: String) { h.post { if (!ttsReady) pending.add(text) else speak(text) } }

    private fun speak(text: String) {
        rec?.cancel(); listening = false; AirisState.listening = false; AirisState.changed()
        speaking = true
        val b = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, p.volume / 100f) }
        if (tts?.speak(text, TextToSpeech.QUEUE_ADD, b, "u" + System.nanoTime()) != TextToSpeech.SUCCESS) speaking = false
    }

    fun start() {
        active = true
        h.post {
            if (rec == null) {
                if (!SpeechRecognizer.isRecognitionAvailable(svc)) { AirisState.status = "SPEECH ENGINE UNAVAILABLE"; AirisState.changed(); return@post }
                rec = SpeechRecognizer.createSpeechRecognizer(svc).apply { setRecognitionListener(l) }
            }
            listen()
        }
    }

    fun stop() {
        active = false
        h.post { rec?.destroy(); rec = null; listening = false; AirisState.listening = false; AirisState.changed() }
    }

    fun shutdown() { stop(); h.postDelayed({ tts?.shutdown(); tts = null }, 2500) }

    private fun listen() {
        if (!active || speaking || listening) return
        val r = rec ?: return
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, p.offlineSpeech)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US")
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
        listening = true; AirisState.listening = true; AirisState.changed()
        try { r.startListening(i) } catch (e: Exception) { listening = false }
    }

    private val l = object : RecognitionListener {
        override fun onReadyForSpeech(b: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(v: Float) {}
        override fun onBufferReceived(b: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onPartialResults(b: Bundle?) {}
        override fun onEvent(t: Int, b: Bundle?) {}
        override fun onError(e: Int) {
            listening = false; AirisState.listening = false; AirisState.changed()
            if (e == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) { active = false; return }
            val d = if (e == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) { rec?.cancel(); 1500L } else if (e == SpeechRecognizer.ERROR_NO_MATCH || e == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) 200L else 1200L
            h.postDelayed({ listen() }, d)
        }
        override fun onResults(b: Bundle?) {
            listening = false; AirisState.listening = false; AirisState.changed()
            b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.takeIf { it.isNotEmpty() }?.let { handle(it) }
            h.postDelayed({ listen() }, 250)
        }
    }

    private fun handle(all: List<String>) {
        val c = all.map { it.lowercase().trim() }
        AirisState.status = "HEARD: " + c[0]; AirisState.changed()
        val wake = p.wake.lowercase().trim()
        val rx = if (wake == "hi airis")
            Regex("^(?:ok(?:ay)?\\s+)?(?:(?:hi|hey|high|hay|hai)\\s+)?(?:airis|iris|aris|eris|harris|hairis|ayris|ares)\\b")
        else Regex("^(?:ok(?:ay)?\\s+)?" + Regex.escape(wake))
        val now = SystemClock.uptimeMillis()
        for (t in c) {
            val m = rx.find(t) ?: continue
            val rest = t.substring(m.range.last + 1).trim()
            awakeUntil = now + 12000
            if (rest.isEmpty()) { say("Greetings."); return }
            run(rest); return
        }
        if (now > awakeUntil) return
        awakeUntil = now + 12000
        run(c[0])
    }

    private fun run(t: String) {
        val c = t.replace(" ", "")
        val s = AirisAccessibilityService.instance
        val e = svc.engine
        fun pos(): Pair<Float, Float> {
            val (w, h2) = s?.screen() ?: (0f to 0f)
            return if (AirisState.airControl && e.cx > 0f) e.cx to e.cy else w / 2 to h2 / 2
        }
        when {
            c.contains("deactivateairis") || c.contains("deactivateiris") || c.contains("shutdown") -> {
                say("Airis deactivated."); h.postDelayed({ svc.shutdown() }, 1800)
            }
            Regex("(deactivate|stop|disable|end)aircontrol").containsMatchIn(c) || c.contains("aircontroloff") -> { svc.airOff(); say("Air control deactivated.") }
            c.contains("aircontrol") || c.contains("activatecursor") || c.contains("showcursor") -> {
                e.hidden = false; e.paused = false; svc.airOn()
                if (AirisState.airControl) say(if (c.contains("aircontrol")) "Air control initiated." else "Cursor active.")
            }
            c.contains("hidecursor") -> { e.hidden = true; s?.cursor?.shown = false; say("Cursor hidden.") }
            c.contains("pausetracking") -> { e.paused = true; say("Tracking paused.") }
            c.contains("resumetracking") -> { e.paused = false; e.hidden = false; say("Tracking resumed.") }
            t.startsWith("open") -> {
                val name = t.removePrefix("open").trim()
                val r = s?.openApp(name)
                say(if (s == null) "Please enable the accessibility service first." else if (r != null) "Opening $r." else "I could not open $name.")
            }
            c.contains("scrolldown") -> { val (x, y) = pos(); s?.swipe(0, x, y); say("Scrolling down.") }
            c.contains("scrollup") -> { val (x, y) = pos(); s?.swipe(1, x, y); say("Scrolling up.") }
            c.contains("scrollleft") -> { val (x, y) = pos(); s?.swipe(3, x, y); say("Scrolling left.") }
            c.contains("scrollright") -> { val (x, y) = pos(); s?.swipe(2, x, y); say("Scrolling right.") }
            c.contains("goback") || c == "back" -> { s?.back(); say("Going back.") }
            c.contains("gohome") || c == "home" -> { s?.home(); say("Going home.") }
            c.contains("longpress") -> { val (x, y) = pos(); s?.touchDown(x, y); h.postDelayed({ s?.touchUp() }, 800); say("Long press.") }
            c.contains("click") || c == "tap" -> { val (x, y) = pos(); s?.tap(x, y); s?.cursor?.tap() }
            else -> say("Command not recognised.")
        }
    }
}
