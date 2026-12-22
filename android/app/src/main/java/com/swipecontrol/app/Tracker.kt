package com.swipecontrol.app

import android.graphics.Bitmap
import androidx.camera.core.ImageProxy

/**
 * Finds the face in a camera frame. Create, use and close it on the camera thread.
 *
 * [detect] returns the face centre as fractions of the picture, x mirrored so that moving to the
 * user's right is positive; null when there is no face.
 */
interface Tracker {
    fun detect(image: ImageProxy, timestampMs: Long): DoubleArray?
    fun close()
}

/** Copies camera frames into one reused bitmap. */
class FrameBitmap {
    private var frame: Bitmap? = null

    fun of(image: ImageProxy): Bitmap {
        val plane = image.planes[0]
        // Rows can be padded, so the bitmap may be slightly wider than the picture.
        val width = plane.rowStride / plane.pixelStride
        var bitmap = frame
        if (bitmap == null || bitmap.width != width || bitmap.height != image.height) {
            bitmap = Bitmap.createBitmap(width, image.height, Bitmap.Config.ARGB_8888)
            frame = bitmap
        }
        bitmap.copyPixelsFromBuffer(plane.buffer.apply { rewind() })
        return if (width == image.width) bitmap
        else Bitmap.createBitmap(bitmap, 0, 0, image.width, image.height)
    }
}
