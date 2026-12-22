package com.swipecontrol.app

import android.content.Context

/** User choices. Read by the tracking service on every frame, written by the screen. */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("swipe_control", Context.MODE_PRIVATE)

    var sensitivity: Int
        get() = prefs.getInt("sensitivity", 5)
        set(value) = prefs.edit().putInt("sensitivity", value).apply()

    var fastTracking: Boolean
        get() = prefs.getBoolean("fast", true)
        set(value) = prefs.edit().putBoolean("fast", value).apply()

    var reverseHorizontal: Boolean
        get() = prefs.getBoolean("reverse_x", false)
        set(value) = prefs.edit().putBoolean("reverse_x", value).apply()

    var reverseVertical: Boolean
        get() = prefs.getBoolean("reverse_y", false)
        set(value) = prefs.edit().putBoolean("reverse_y", value).apply()

    var batteryAsked: Boolean
        get() = prefs.getBoolean("battery_asked", false)
        set(value) = prefs.edit().putBoolean("battery_asked", value).apply()
}
