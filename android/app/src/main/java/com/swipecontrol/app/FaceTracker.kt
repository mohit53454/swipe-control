package com.swipecontrol.app

import android.content.Context
import android.os.SystemClock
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
class FaceTracker(private val context: Context) : Tracker {
    // Which is faster differs a lot between phones, so both are timed on real frames with a face,
    // and the faster one is kept.
    private var onGpu = true
    private var choosing = true
    private val gpuTimes = mutableListOf<Long>()
    private val cpuTimes = mutableListOf<Long>()
    private var landmarker: FaceLandmarker =
        try {
            create(Delegate.GPU)
        } catch (e: RuntimeException) {
            Log.w(TAG, "GPU not available, using the CPU", e)
            useCpuOnly()
            create(Delegate.CPU)
        }
    private val frames = FrameBitmap()
    private var lastTimestamp = 0L

    override fun detect(image: ImageProxy, timestampMs: Long): DoubleArray? {
        val picture = frames.of(image)

        lastTimestamp = maxOf(timestampMs, lastTimestamp + 1)
        val input = BitmapImageBuilder(picture).build()
        val started = SystemClock.elapsedRealtime()
        val faces = try {
            landmarker.detectForVideo(input, lastTimestamp).faceLandmarks()
        } catch (e: RuntimeException) {
            // Some GPUs load the model and then fail on the first frame.
            if (!onGpu) throw e
            Log.w(TAG, "GPU failed while running, switching to the CPU", e)
            useCpuOnly()
            switchTo(Delegate.CPU)
            return null
        }
        if (faces.isEmpty()) return null
        if (choosing) compare(SystemClock.elapsedRealtime() - started)
        val face = faces[0]
        var x = 0.0
        var y = 0.0
        for (i in CENTRE_LANDMARKS) {
            x += face[i].x()
            y += face[i].y()
        }
        return doubleArrayOf(1.0 - x / CENTRE_LANDMARKS.size, y / CENTRE_LANDMARKS.size)
    }

    override fun close() = landmarker.close()

    private fun useCpuOnly() {
        onGpu = false
        choosing = false
    }

    private fun switchTo(delegate: Delegate) {
        runCatching { landmarker.close() }
        landmarker = create(delegate)
    }

    private fun compare(ms: Long) {
        val times = if (onGpu) gpuTimes else cpuTimes
        times += ms
        if (times.size < SAMPLES) return
        if (onGpu) {
            onGpu = false
            switchTo(Delegate.CPU)
            return
        }
        choosing = false
        // The first frames after loading a model are slow, the median ignores them.
        val gpu = gpuTimes.sorted()[SAMPLES / 2]
        val cpu = cpuTimes.sorted()[SAMPLES / 2]
        Log.i(TAG, "median per frame: GPU $gpu ms, CPU $cpu ms")
        if (gpu < cpu) {
            onGpu = true
            switchTo(Delegate.GPU)
        }
    }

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
        const val SAMPLES = 25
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
