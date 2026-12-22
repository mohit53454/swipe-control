package com.swipecontrol.app

import org.junit.Assert.assertEquals
import org.junit.Test

class FaceMotionSwipeDetectorTest {
    private val detector = FaceMotionSwipeDetector()
    private var t = 0.0
    private var x = 600.0
    private var y = 1300.0
    private val swipes = mutableListOf<Swipe>()

    private fun move(toX: Double, toY: Double, ms: Int) {
        val frames = ms / 33
        val fromX = x
        val fromY = y
        for (i in 1..frames) {
            t += 33.0
            x = fromX + (toX - fromX) * i / frames
            y = fromY + (toY - fromY) * i / frames
            detector.update(x, y, t)?.let { swipes += it }
        }
    }

    @Test
    fun eachDirectionSwipesOnceAndReturningDoesNot() {
        move(600.0, 1300.0, 600)
        for ((dx, dy) in listOf(160.0 to 0.0, -160.0 to 0.0, 0.0 to 160.0, 0.0 to -160.0)) {
            move(600.0 + dx, 1300.0 + dy, 165)
            move(600.0 + dx, 1300.0 + dy, 200)
            move(600.0, 1300.0, 250)
            move(600.0, 1300.0, 500)
        }
        assertEquals(listOf(Swipe.RIGHT, Swipe.LEFT, Swipe.DOWN, Swipe.UP), swipes)
    }

    @Test
    fun aSmallSwingPastTheMiddleDoesNotSwipeBack() {
        move(600.0, 1300.0, 600)
        move(760.0, 1300.0, 165)
        move(760.0, 1300.0, 400)
        move(520.0, 1300.0, 250)
        move(600.0, 1300.0, 200)
        assertEquals(listOf(Swipe.RIGHT), swipes)
    }
}
