package com.parkinson.posechecker.ml

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.camera.core.ImageProxy
import kotlin.math.min

object FrameBitmapUtils {

    /**
     * RGBA ImageProxy → Bitmap с учётом поворота и опционального зеркала (передняя камера).
     * Закрывает [imageProxy].
     */
    fun imageProxyToBitmap(imageProxy: ImageProxy, mirrorHorizontal: Boolean): Bitmap {
        try {
            val bitmap =
                Bitmap.createBitmap(
                    imageProxy.width,
                    imageProxy.height,
                    Bitmap.Config.ARGB_8888,
                )
            bitmap.copyPixelsFromBuffer(imageProxy.planes[0].buffer)
            var current = bitmap
            val rotation = imageProxy.imageInfo.rotationDegrees
            if (rotation != 0) {
                val m = Matrix().apply { postRotate(rotation.toFloat()) }
                val rotated =
                    Bitmap.createBitmap(current, 0, 0, current.width, current.height, m, true)
                if (rotated != current) current.recycle()
                current = rotated
            }
            if (mirrorHorizontal) {
                val m = Matrix().apply {
                    postScale(-1f, 1f, current.width / 2f, current.height / 2f)
                }
                val mirrored =
                    Bitmap.createBitmap(current, 0, 0, current.width, current.height, m, true)
                if (mirrored != current) current.recycle()
                current = mirrored
            }
            return current
        } finally {
            imageProxy.close()
        }
    }

    /** Центральный квадратный кроп (как drawVideoCenterSquare на вебе). */
    fun centerSquare(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        val side = min(w, h)
        val x = (w - side) / 2
        val y = (h - side) / 2
        val out = Bitmap.createBitmap(src, x, y, side, side)
        if (out != src) src.recycle()
        return out
    }
}
