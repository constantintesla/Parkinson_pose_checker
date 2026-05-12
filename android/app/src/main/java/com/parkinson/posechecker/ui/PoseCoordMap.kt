package com.parkinson.posechecker.ui

import android.graphics.RectF
import com.parkinson.posechecker.framing.PosePoint

object PoseCoordMap {

    /** Центральный квадрат на полном кадре в нормализованных координатах 0..1. */
    fun centerSquareNorm(vw: Float, vh: Float): RectF {
        return if (vw >= vh) {
            val w = vh / vw
            RectF((1f - w) / 2f, 0f, (1f + w) / 2f, 1f)
        } else {
            val h = vw / vh
            RectF(0f, (1f - h) / 2f, 1f, (1f + h) / 2f)
        }
    }

    fun mapLandmarksSquareToFull(lms: List<PosePoint>, vw: Int, vh: Int): List<PosePoint> {
        val sq = centerSquareNorm(vw.toFloat(), vh.toFloat())
        return lms.map { lm ->
            PosePoint(
                x = sq.left + lm.x * sq.width(),
                y = sq.top + lm.y * sq.height(),
                visibility = lm.visibility,
            )
        }
    }
}
