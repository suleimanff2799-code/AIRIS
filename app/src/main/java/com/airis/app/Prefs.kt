package com.airis.app

import android.content.Context
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

class Prefs(c: Context) {
    val sp = c.applicationContext.getSharedPreferences("airis", Context.MODE_PRIVATE)

    @Suppress("UNCHECKED_CAST")
    private fun <T : Any> d(k: String, def: T) = object : ReadWriteProperty<Any?, T> {
        override fun getValue(thisRef: Any?, property: KProperty<*>): T = when (def) {
            is Boolean -> sp.getBoolean(k, def)
            is Int -> sp.getInt(k, def)
            is Float -> sp.getFloat(k, def)
            else -> sp.getString(k, def as String) ?: def
        } as T
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) {
            val e = sp.edit()
            when (value) {
                is Boolean -> e.putBoolean(k, value)
                is Int -> e.putInt(k, value)
                is Float -> e.putFloat(k, value)
                else -> e.putString(k, value as String)
            }
            e.apply()
        }
    }

    var voiceOn by d("voiceOn", true)
    var wake by d("wake", "hi airis")
    var voiceName by d("voiceName", "")
    var volume by d("volume", 80)
    var cursorSize by d("cursorSize", 30)
    var cursorStyle by d("cursorStyle", 0)
    var cursorColor by d("cursorColor", 0)
    var cursorSens by d("cursorSens", 110)
    var gestureSens by d("gestureSens", 100)
    var scrollSpeed by d("scrollSpeed", 100)
    var longPressMs by d("longPressMs", 450)
    var useFront by d("useFront", true)
    var gTap by d("gTap", true)
    var gLong by d("gLong", true)
    var gDrag by d("gDrag", true)
    var gScroll by d("gScroll", true)
    var gPause by d("gPause", true)
    var invertScroll by d("invertScroll", false)
    var offlineSpeech by d("offlineSpeech", true)
    var areaL by d("areaL", 0.2f)
    var areaT by d("areaT", 0.2f)
    var areaR by d("areaR", 0.8f)
    var areaB by d("areaB", 0.8f)

    companion object {
        val COLORS = intArrayOf(0xFF00E5FF.toInt(), 0xFF7C4DFF.toInt(), 0xFF00E676.toInt(), 0xFFFFFFFF.toInt())
        val COLOR_NAMES = listOf("Cyan", "Violet", "Green", "White")
    }
}
