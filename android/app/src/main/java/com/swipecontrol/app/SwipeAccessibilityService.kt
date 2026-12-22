package com.swipecontrol.app

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Build
import android.util.Log
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import kotlin.math.min

/**
 * Performs the swipe in whatever app is in front. It reads nothing from the screen. It runs in its
 * own `:gestures` process so a camera problem cannot take it down with it.
 */
class SwipeAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    fun swipe(direction: Swipe): Boolean {
        val (w, h) = screenSize()
        val reach = min(w, h) * REACH
        val (dx, dy) = when (direction) {
            Swipe.LEFT -> -reach to 0f
            Swipe.RIGHT -> reach to 0f
            Swipe.UP -> 0f to -reach
            Swipe.DOWN -> 0f to reach
        }
        val path = Path().apply {
            moveTo(w / 2 - dx / 2, h / 2 - dy / 2)
            lineTo(w / 2 + dx / 2, h / 2 + dy / 2)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, DURATION_MS))
            .build()
        return try {
            dispatchGesture(gesture, null, null)
        } catch (t: Throwable) {
            Log.e("SwipeGesture", "swipe refused", t)
            false
        }
    }

    /** Current screen size in the rotation the app in front is using. */
    private fun screenSize(): Pair<Float, Float> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
            return bounds.width().toFloat() to bounds.height().toFloat()
        }
        val metrics = resources.displayMetrics
        return metrics.widthPixels.toFloat() to metrics.heightPixels.toFloat()
    }

    companion object {
        /** Short and long enough for games to read it as a flick. */
        private const val DURATION_MS = 60L
        private const val REACH = 0.35f

        /** Only set inside the `:gestures` process. */
        @Volatile
        var instance: SwipeAccessibilityService? = null
            private set
    }
}
