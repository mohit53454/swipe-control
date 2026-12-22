package com.swipecontrol.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import kotlin.math.min

/** A dot that follows the head. When it leaves the inner ring, a swipe fires. */
class HeadPadView(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3 * resources.displayMetrics.density
        color = context.getColor(R.color.muted)
    }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private var x = 0f
    private var y = 0f
    private var face = false

    fun show(offsetX: Float, offsetY: Float, faceFound: Boolean) {
        x = offsetX.coerceIn(-1.5f, 1.5f)
        y = offsetY.coerceIn(-1.5f, 1.5f)
        face = faceFound
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val dotRadius = 14 * resources.displayMetrics.density
        val reach = (min(cx, cy) - dotRadius) / 1.5f
        canvas.drawCircle(cx, cy, reach, ring)
        dot.color = context.getColor(if (face) R.color.accent else R.color.muted)
        canvas.drawCircle(cx + x * reach, cy + y * reach, dotRadius, dot)
    }
}
