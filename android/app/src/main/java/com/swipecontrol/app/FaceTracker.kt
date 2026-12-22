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

    /**
     * @return centre of the whole face as fractions of the picture, x mirrored so that moving to the
     * user's right is positive; null when there is no face.
     */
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
        var x = 0.0
        var y = 0.0
        for (i in CENTRE_LANDMARKS) {
            x += face[i].x()
            y += face[i].y()
        }
        return doubleArrayOf(1.0 - x / CENTRE_LANDMARKS.size, y / CENTRE_LANDMARKS.size)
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
        // Nose, forehead, chin and jaw, cheeks, eyes and mouth: the whole face.
        val CENTRE_LANDMARKS = intArrayOf(
            1, 2, 4, 5, 6, 8, 9, 10, 151, 152, 168, 197, 195,
            33, 133, 160, 159, 158, 157, 173, 144, 145, 153,
            362, 263, 387, 386, 385, 384, 398, 373, 374, 380,
            61, 291, 0, 17, 84, 181, 314, 405, 321, 375,
            234, 454, 93, 132, 58, 172, 136, 150, 149, 176, 148, 152,
            361, 288, 397, 365, 379, 378, 400, 377,
        )
    }
}
