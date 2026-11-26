package com.airis.app

import android.os.Handler
import android.os.Looper
import java.util.concurrent.CopyOnWriteArrayList

object AirisState {
    @Volatile var online = false
    @Volatile var tracking = false
    @Volatile var listening = false
    @Volatile var airControl = false
    @Volatile var camera = false
    @Volatile var status = "STANDBY"
    val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val h = Handler(Looper.getMainLooper())
    fun changed() { h.post { listeners.forEach { it() } } }
}
