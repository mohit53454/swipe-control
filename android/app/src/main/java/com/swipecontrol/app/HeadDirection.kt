package com.swipecontrol.app

/**
 * Where the nose points relative to the two outer eye corners, in an unmirrored camera frame.
 *
 * Measured along the eye line and across it, and divided by the eye distance, so the result does not
 * change with head tilt, distance to the camera or the position of the face in the picture.
 */
object HeadDirection {
    /**
     * @return [x, y]: x is positive when the user turns to their right, y when they look down.
     * Null when the face is too small to measure.
     */
    fun of(
        rightEyeX: Float, rightEyeY: Float,
        leftEyeX: Float, leftEyeY: Float,
        noseX: Float, noseY: Float,
    ): DoubleArray? {
        val ex = (leftEyeX - rightEyeX).toDouble()
        val ey = (leftEyeY - rightEyeY).toDouble()
        val squared = ex * ex + ey * ey
        if (squared < MIN_EYE_DISTANCE_PX * MIN_EYE_DISTANCE_PX) return null
        val dx = noseX - (rightEyeX + leftEyeX) / 2.0
        val dy = noseY - (rightEyeY + leftEyeY) / 2.0
        return doubleArrayOf(-(dx * ex + dy * ey) / squared, (dy * ex - dx * ey) / squared)
    }

    private const val MIN_EYE_DISTANCE_PX = 20.0
}
