package com.swipecontrol.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class SwipeEngineTest {
    private val engine = SwipeEngine()
    private var t = 0.0
    private var x = 0.0
    private var y = 0.45
    private val swipes = mutableListOf<Swipe>()

    /** Moves the head smoothly to the target over [ms], at 30 frames per second. */
    private fun move(toX: Double, toY: Double, ms: Int) {
        val frames = maxOf(1, ms / 33)
        val fromX = x
        val fromY = y
        for (i in 1..frames) {
            t += 33.0
            x = fromX + (toX - fromX) * i / frames
            y = fromY + (toY - fromY) * i / frames
            engine.update(x, y, t)?.let { swipes += it }
        }
    }

    private fun hold(ms: Int) = move(x, y, ms)

    @Test
    fun eachDirectionGivesOneSwipe() {
        hold(600)
        for ((dx, dy) in listOf(0.11 to 0.0, -0.11 to 0.0, 0.0 to 0.09, 0.0 to -0.09)) {
            move(dx, 0.45 + dy, 150)
            hold(300)
            move(0.0, 0.45, 150)
            hold(400)
        }
        assertEquals(listOf(Swipe.RIGHT, Swipe.LEFT, Swipe.DOWN, Swipe.UP), swipes)
    }

    @Test
    fun firesBeforeTheTurnIsFinished() {
        hold(600)
        val start = t
        var firedAt = -1.0
        for (i in 1..6) {
            t += 33.0
            if (engine.update(0.12 * i / 6, 0.45, t) != null && firedAt < 0) firedAt = t
        }
        assertTrue(firedAt - start in 1.0..170.0)
    }

    @Test
    fun quickRepeatsAllCount() {
        hold(600)
        repeat(4) {
            move(0.11, 0.45, 130)
            move(0.0, 0.45, 130)
            hold(100)
        }
        assertEquals(List(4) { Swipe.RIGHT }, swipes)
    }

    @Test
    fun holdingTheHeadTurnedDoesNotRepeat() {
        hold(600)
        move(0.12, 0.45, 150)
        hold(3000)
        assertEquals(listOf(Swipe.RIGHT), swipes)
    }

    @Test
    fun overshootOnTheWayBackIsIgnored() {
        hold(600)
        move(0.11, 0.45, 150)
        move(-0.095, 0.45, 165)
        move(0.0, 0.45, 100)
        hold(400)
        assertEquals(listOf(Swipe.RIGHT), swipes)
    }

    @Test
    fun jitterSlowDriftAndDiagonalsDoNothing() {
        hold(600)
        for (i in 0 until 150) {
            t += 33.0
            assertNull(engine.update(0.012 * sin(i * 2.1), 0.45 + 0.01 * sin(i * 1.3), t))
        }
        move(0.2, 0.45, 6000)
        move(0.0, 0.45, 6000)
        hold(800)
        move(0.11, 0.54, 150)
        assertTrue(swipes.isEmpty())
    }

    @Test
    fun aNewRestingPositionIsLearned() {
        hold(600)
        move(0.12, 0.45, 150)
        hold(1500)
        swipes.clear()
        move(0.23, 0.45, 150)
        assertEquals(listOf(Swipe.RIGHT), swipes)
    }

    @Test
    fun losingTheFaceDoesNotFire() {
        hold(600)
        t += 2000.0
        x = 0.2
        assertNull(engine.update(x, y, t))
        hold(600)
        assertTrue(swipes.isEmpty())
    }

    @Test
    fun headDirectionIgnoresPositionSizeAndTilt() {
        val straight = HeadDirection.of(100f, 100f, 200f, 100f, 150f, 150f)!!
        val movedAndBigger = HeadDirection.of(300f, 300f, 500f, 300f, 400f, 400f)!!
        val tilted = HeadDirection.of(100f, 100f, 100f, 200f, 50f, 150f)!!
        for (other in listOf(movedAndBigger, tilted)) {
            assertEquals(straight[0], other[0], 1e-6)
            assertEquals(straight[1], other[1], 1e-6)
        }
        // Unmirrored frame: the nose moving to the picture's left is a turn to the user's right.
        assertTrue(HeadDirection.of(100f, 100f, 200f, 100f, 140f, 150f)!![0] > 0)
        assertNotNull(straight)
        assertNull(HeadDirection.of(100f, 100f, 105f, 100f, 102f, 103f))
    }
}
