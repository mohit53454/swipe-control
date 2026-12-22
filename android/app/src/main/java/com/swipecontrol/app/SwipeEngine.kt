package com.swipecontrol.app

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

enum class Swipe { LEFT, RIGHT, UP, DOWN }

/**
 * Turns head direction into swipes.
 *
 * Input is where the nose points relative to the eyes, in units of eye distance, so moving the body
 * or the phone does not count; only turning (x, right is positive) or nodding (y, down is positive).
 *
 * One movement gives one swipe: after firing, the head has to come back towards the middle.
 */
class SwipeEngine(
    /** 1 (large head movement needed) .. 10 (very small). */
    var sensitivity: Int = 5,
) {
    private val filterX = Smoother()
    private val filterY = Smoother()
    private var centerX = 0.0
    private var centerY = 0.0
    private var lastX = 0.0
    private var lastY = 0.0
    private var lastT = Double.NaN
    private var lastMag = 0.0
    private var warmUntil = 0.0
    private var armed = false
    private var peakSpeed = 0.0
    private var stillSince = Double.NaN
    private var rearmedAt = 0.0
    private var lastSwipe: Swipe? = null

    /** Head offset as a fraction of the trigger distance, for the on-screen indicator. */
    var offsetX = 0.0
        private set
    var offsetY = 0.0
        private set

    private val scale get() = 1.5 - (sensitivity.coerceIn(1, 10) - 1) * 0.1
    private val thresholdX get() = 0.085 * scale
    private val thresholdY get() = 0.065 * scale

    fun reset() {
        filterX.reset()
        filterY.reset()
        lastT = Double.NaN
        armed = false
        lastSwipe = null
        offsetX = 0.0
        offsetY = 0.0
    }

    fun update(x: Double, y: Double, tMs: Double): Swipe? {
        if (!x.isFinite() || !y.isFinite()) return null
        // A gap means the face was lost: start again instead of reading the jump as a movement.
        if (!lastT.isNaN() && tMs - lastT > MAX_GAP_MS) reset()
        if (lastT.isNaN()) {
            centerX = filterX.filter(x, 0.0)
            centerY = filterY.filter(y, 0.0)
            lastX = centerX
            lastY = centerY
            lastT = tMs
            lastMag = 0.0
            warmUntil = tMs + WARM_UP_MS
            peakSpeed = 0.0
            stillSince = Double.NaN
            return null
        }
        val dt = max(tMs - lastT, 1.0) / 1000.0
        val fx = filterX.filter(x, dt)
        val fy = filterY.filter(y, dt)
        val speed = hypot((fx - lastX) / thresholdX, (fy - lastY) / thresholdY) / dt
        lastX = fx
        lastY = fy
        lastT = tMs

        if (tMs < warmUntil) {
            centerX = fx
            centerY = fy
            return null
        }

        val nx = (fx - centerX) / thresholdX
        val ny = (fy - centerY) / thresholdY
        offsetX = nx
        offsetY = ny
        val mag = max(abs(nx), abs(ny))
        val outward = (mag - lastMag) / dt
        lastMag = mag

        if (speed < STILL_SPEED) {
            if (stillSince.isNaN()) stillSince = tMs
        } else {
            stillSince = Double.NaN
        }
        // Holding still away from the middle means the resting position moved.
        val restingElsewhere =
            !stillSince.isNaN() && tMs - stillSince >= RECENTER_MS && mag >= REARM

        if (!armed) {
            if (mag < REARM) {
                armed = true
                rearmedAt = tMs
                peakSpeed = 0.0
            } else if (restingElsewhere) {
                recenter(fx, fy)
            }
            // The very first frames after warm-up are not a re-arm after a swipe.
            return null
        }

        if (restingElsewhere) {
            recenter(fx, fy)
            return null
        }
        if (mag < REARM) {
            peakSpeed = 0.0
            if (speed < DRIFT_SPEED) {
                val k = min(1.0, dt / DRIFT_SECONDS)
                centerX += (fx - centerX) * k
                centerY += (fy - centerY) * k
            }
            return null
        }
        peakSpeed = max(peakSpeed, speed)

        val horizontal = abs(nx) >= abs(ny)
        val minor = min(abs(nx), abs(ny))
        if (mag < minor * DOMINANCE) return null // diagonal: not clearly one direction

        val full = mag >= 1.0 && peakSpeed >= MIN_SPEED
        val flick = mag >= EARLY && outward >= FLICK_SPEED
        if (!full && !flick) return null

        val swipe = if (horizontal) {
            if (nx > 0) Swipe.RIGHT else Swipe.LEFT
        } else {
            if (ny > 0) Swipe.DOWN else Swipe.UP
        }
        // Overshooting while returning must not fire the opposite swipe.
        if (swipe == lastSwipe?.opposite() && tMs - rearmedAt < OVERSHOOT_MS) return null

        lastSwipe = swipe
        armed = false
        peakSpeed = 0.0
        return swipe
    }

    private fun recenter(x: Double, y: Double) {
        centerX = x
        centerY = y
        lastMag = 0.0
        peakSpeed = 0.0
        stillSince = Double.NaN
        armed = true
        rearmedAt = 0.0
        lastSwipe = null
    }

    private fun Swipe.opposite() = when (this) {
        Swipe.LEFT -> Swipe.RIGHT
        Swipe.RIGHT -> Swipe.LEFT
        Swipe.UP -> Swipe.DOWN
        Swipe.DOWN -> Swipe.UP
    }

    /** One Euro filter: smooth when the head is still, almost no lag when it moves. */
    private class Smoother {
        private var value = Double.NaN
        private var slope = 0.0

        fun reset() {
            value = Double.NaN
            slope = 0.0
        }

        fun filter(x: Double, dt: Double): Double {
            if (value.isNaN() || dt <= 0.0) {
                value = x
                return x
            }
            slope += alpha(1.0, dt) * ((x - value) / dt - slope)
            value += alpha(2.5 + 25.0 * abs(slope), dt) * (x - value)
            return value
        }

        private fun alpha(cutoff: Double, dt: Double) = 1.0 / (1.0 + 1.0 / (2.0 * PI * cutoff * dt))
    }

    private companion object {
        const val WARM_UP_MS = 300.0
        const val MAX_GAP_MS = 250.0
        const val REARM = 0.45
        const val EARLY = 0.65
        const val DOMINANCE = 1.25
        // Speeds are in trigger distances per second.
        const val MIN_SPEED = 1.5
        const val FLICK_SPEED = 5.0
        const val STILL_SPEED = 0.8
        const val DRIFT_SPEED = 1.5
        const val DRIFT_SECONDS = 0.6
        const val RECENTER_MS = 600.0
        const val OVERSHOOT_MS = 200.0
    }
}
