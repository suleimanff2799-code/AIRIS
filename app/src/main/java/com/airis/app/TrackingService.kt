package com.airis.app

import android.Manifest
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Size
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.LiveData
import androidx.lifecycle.Observer
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import java.util.concurrent.Executors

class TrackingService : LifecycleService() {
    companion object {
        const val ACT_START = "airis.START"; const val ACT_STOP = "airis.STOP"
        const val ACT_AIR_ON = "airis.AIR_ON"; const val ACT_AIR_OFF = "airis.AIR_OFF"
        const val ACT_CALIBRATE = "airis.CALIBRATE"; const val ACT_VOICE = "airis.VOICE"
        private const val CH = "airis"
        fun send(c: Context, a: String) {
            val i = Intent(c, TrackingService::class.java).setAction(a)
            if (a == ACT_STOP) c.startService(i) else ContextCompat.startForegroundService(c, i)
        }
    }

    private lateinit var p: Prefs
    lateinit var engine: GestureEngine
    lateinit var voice: VoiceController
    private var landmarker: HandLandmarker? = null
    private var provider: ProcessCameraProvider? = null
    private var camLive: LiveData<CameraState>? = null
    private var camObs: Observer<CameraState>? = null
    private val exec = Executors.newSingleThreadExecutor()
    private val h = Handler(Looper.getMainLooper())

    private fun granted(perm: String) = checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED

    override fun onCreate() {
        super.onCreate()
        p = Prefs(this); engine = GestureEngine(p); voice = VoiceController(this, p)
        engine.onCalibDone = { ok -> voice.say(if (ok) "Calibration complete." else "Calibration failed. Please try again.") }
    }

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        super.onStartCommand(i, f, id)
        val a = i?.action
        if (a == ACT_STOP) { shutdown(); return START_NOT_STICKY }
        startFg()
        if (!AirisState.online) {
            AirisState.online = true; AirisState.status = "ONLINE"
            if (p.voiceOn && granted(Manifest.permission.RECORD_AUDIO)) voice.start()
            if (a == ACT_START) voice.say("Airis online.")
        }
        when (a) {
            ACT_AIR_ON -> airOn()
            ACT_AIR_OFF -> airOff()
            ACT_CALIBRATE -> { airOn(); if (AirisState.airControl) { engine.calibrate(); voice.say("Move your fingertip around the edges of your comfortable range.") } }
            ACT_VOICE -> { voice.stop(); if (p.voiceOn && granted(Manifest.permission.RECORD_AUDIO)) voice.start() }
        }
        AirisState.changed()
        return START_NOT_STICKY
    }

    private fun startFg() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH, "AIRIS", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 0, Intent(this, TrackingService::class.java).setAction(ACT_STOP), PendingIntent.FLAG_IMMUTABLE)
        val open = PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, CH).setContentTitle("AIRIS online")
            .setContentText("Voice and air control are available").setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentIntent(open).addAction(Notification.Action.Builder(null, "Stop", stop).build()).setOngoing(true).build()
        var t = 0
        if (granted(Manifest.permission.CAMERA)) t = t or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        if (granted(Manifest.permission.RECORD_AUDIO)) t = t or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        if (Build.VERSION.SDK_INT >= 29 && t != 0) startForeground(1, n, t) else startForeground(1, n)
    }

    fun airOn() {
        if (AirisState.airControl) return
        if (AirisAccessibilityService.instance == null) { voice.say("Please enable the Airis accessibility service first."); return }
        if (!granted(Manifest.permission.CAMERA)) { voice.say("Camera permission is required."); return }
        try { if (landmarker == null) landmarker = buildLandmarker() } catch (e: Exception) {
            AirisState.status = "MODEL ERROR"; AirisState.changed(); voice.say("The hand model failed to load."); return
        }
        engine.reset(); engine.hidden = false
        AirisAccessibilityService.instance?.showCursor(true)
        AirisState.airControl = true; AirisState.status = "SEARCHING FOR HAND"
        bindCamera(); AirisState.changed()
    }

    fun airOff() {
        AirisState.airControl = false; AirisState.camera = false; AirisState.tracking = false
        camLive?.let { l -> camObs?.let { l.removeObserver(it) } }
        try { provider?.unbindAll() } catch (e: Exception) { }
        try { landmarker?.close() } catch (e: Exception) { }
        landmarker = null; engine.reset()
        AirisAccessibilityService.instance?.showCursor(false)
        if (AirisState.online) AirisState.status = "ONLINE"
        AirisState.changed()
    }

    fun shutdown() {
        airOff(); voice.shutdown()
        AirisState.online = false; AirisState.listening = false; AirisState.status = "STANDBY"; AirisState.changed()
        stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
    }

    private fun retry() { h.postDelayed({ if (AirisState.airControl) bindCamera() }, 2500) }

    private fun bindCamera() {
        val f = ProcessCameraProvider.getInstance(this)
        f.addListener({
            try {
                val pr = f.get(); provider = pr; pr.unbindAll()
                val front = (p.useFront && pr.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)) || !pr.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)
                val sel = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                engine.mirror = front
                val an = ImageAnalysis.Builder().setTargetResolution(Size(480, 640))
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888).build()
                an.setAnalyzer(exec) { analyze(it) }
                val cam = pr.bindToLifecycle(this, sel, an)
                camLive?.let { l -> camObs?.let { o -> l.removeObserver(o) } }
                val obs = Observer<CameraState> { st ->
                    AirisState.camera = st.type == CameraState.Type.OPEN; AirisState.changed()
                    if (st.error != null && AirisState.airControl) { AirisState.status = "CAMERA INTERRUPTED"; retry() }
                }
                camObs = obs; camLive = cam.cameraInfo.cameraState; camLive!!.observe(this, obs)
            } catch (e: Exception) { AirisState.camera = false; AirisState.status = "CAMERA ERROR - RETRYING"; AirisState.changed(); retry() }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun analyze(img: ImageProxy) {
        try {
            val lm = landmarker
            if (lm != null) {
                val bmp = img.toBitmap()
                val m = Matrix().apply { postRotate(img.imageInfo.rotationDegrees.toFloat()) }
                val r = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
                engine.aspect = r.width.toFloat() / r.height
                lm.detectAsync(BitmapImageBuilder(r).build(), SystemClock.uptimeMillis())
            }
        } catch (e: Exception) {
        } finally { img.close() }
    }

    private fun buildLandmarker(): HandLandmarker {
        val o = HandLandmarker.HandLandmarkerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath("hand_landmarker.task").build())
            .setRunningMode(RunningMode.LIVE_STREAM).setNumHands(1)
            .setMinHandDetectionConfidence(0.5f).setMinHandPresenceConfidence(0.5f).setMinTrackingConfidence(0.5f)
            .setResultListener { res, _ -> engine.onResult(res.landmarks().firstOrNull(), SystemClock.uptimeMillis()) }
            .setErrorListener { _ -> AirisState.status = "VISION ERROR"; AirisState.changed() }
            .build()
        return HandLandmarker.createFromOptions(this, o)
    }

    override fun onDestroy() {
        super.onDestroy()
        airOff(); voice.shutdown(); exec.shutdown()
    }
}
