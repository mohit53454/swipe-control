package com.swipecontrol.app

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import androidx.camera.core.ImageProxy
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker

/**
 * MediaPipe face landmarks, run synchronously on the camera thread. Create, use and close it on that
 * one thread: the GPU delegate requires it, and no result can arrive after it is closed.
 */
class FaceTracker(private val context: Context) {
    private var onGpu = true
    private var landmarker: FaceLandmarker =
        try {
            create(Delegate.GPU)
        } catch (e: RuntimeException) {
            Log.w(TAG, "GPU not available, using the CPU", e)
            onGpu = false
            create(Delegate.CPU)
        }
    private var frame: Bitmap? = null
    private var lastTimestamp = 0L

    /** @return head direction [x, y], or null when there is no face. */
    fun detect(image: ImageProxy, timestampMs: Long): DoubleArray? {
        val plane = image.planes[0]
        // Rows can be padded, so the bitmap may be slightly wider than the picture.
        val width = plane.rowStride / plane.pixelStride
        val height = image.height
        var bitmap = frame
        if (bitmap == null || bitmap.width != width || bitmap.height != height) {
            bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            frame = bitmap
        }
        bitmap.copyPixelsFromBuffer(plane.buffer.apply { rewind() })
        val picture = if (width == image.width) bitmap
        else Bitmap.createBitmap(bitmap, 0, 0, image.width, height)

        lastTimestamp = maxOf(timestampMs, lastTimestamp + 1)
        val input = BitmapImageBuilder(picture).build()
        val faces = try {
            landmarker.detectForVideo(input, lastTimestamp).faceLandmarks()
        } catch (e: RuntimeException) {
            // Some GPUs load the model and then fail on the first frame.
            if (!onGpu) throw e
            Log.w(TAG, "GPU failed while running, switching to the CPU", e)
            runCatching { landmarker.close() }
            onGpu = false
            landmarker = create(Delegate.CPU)
            return null
        }
        if (faces.isEmpty()) return null
        val face = faces[0]
        val w = image.width.toFloat()
        val h = height.toFloat()
        val right = face[RIGHT_EYE_OUTER]
        val left = face[LEFT_EYE_OUTER]
        val nose = face[NOSE_TIP]
        return HeadDirection.of(
            right.x() * w, right.y() * h,
            left.x() * w, left.y() * h,
            nose.x() * w, nose.y() * h,
        )
    }

    fun close() = landmarker.close()

    private fun create(delegate: Delegate): FaceLandmarker =
        FaceLandmarker.createFromOptions(
            context,
            FaceLandmarker.FaceLandmarkerOptions.builder()
                .setBaseOptions(
                    BaseOptions.builder()
                        .setModelAssetPath("face_landmarker.task")
                        .setDelegate(delegate)
                        .build()
                )
                .setRunningMode(RunningMode.VIDEO)
                .setNumFaces(1)
                .build(),
        )

    private companion object {
        const val TAG = "FaceTracker"
        const val NOSE_TIP = 1
        const val RIGHT_EYE_OUTER = 33
        const val LEFT_EYE_OUTER = 263
    }
}
