package com.swipecontrol.app

import android.content.Context
import androidx.camera.core.ImageProxy
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facedetector.FaceDetector

/** A small face detector: eyes, nose and mouth only, many times cheaper than the full face mesh. */
class FastTracker(context: Context) : Tracker {
    private val detector = FaceDetector.createFromOptions(
        context,
        FaceDetector.FaceDetectorOptions.builder()
            .setBaseOptions(
                BaseOptions.builder()
                    .setModelAssetPath("blaze_face_short_range.tflite")
                    .setDelegate(Delegate.CPU)
                    .build()
            )
            .setRunningMode(RunningMode.VIDEO)
            .build(),
    )
    private val frames = FrameBitmap()
    private var lastTimestamp = 0L

    override fun detect(image: ImageProxy, timestampMs: Long): DoubleArray? {
        lastTimestamp = maxOf(timestampMs, lastTimestamp + 1)
        val input = BitmapImageBuilder(frames.of(image)).build()
        // The largest face is the user, not somebody behind them.
        val face = detector.detectForVideo(input, lastTimestamp).detections()
            .maxByOrNull { it.boundingBox().width() } ?: return null
        val points = face.keypoints().orElse(null) ?: return null
        if (points.size < FRONT_POINTS) return null
        var x = 0.0
        var y = 0.0
        for (i in 0 until FRONT_POINTS) {
            x += points[i].x()
            y += points[i].y()
        }
        return doubleArrayOf(1.0 - x / FRONT_POINTS, y / FRONT_POINTS)
    }

    override fun close() = detector.close()

    private companion object {
        /** Both eyes, nose tip and mouth; the two ear points that follow are left out. */
        const val FRONT_POINTS = 4
    }
}
