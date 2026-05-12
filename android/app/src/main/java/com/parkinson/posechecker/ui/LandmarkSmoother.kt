package com.parkinson.posechecker.ui

import com.parkinson.posechecker.framing.PosePoint

/** EMA: новый кадр с весом 0.35 (как на вебе). */
class LandmarkSmoother(private val alpha: Float = 0.35f) {
    private val prev = mutableMapOf<Int, Pair<Float, Float>>()

    fun smooth(points: List<PosePoint>): List<PosePoint> {
        return points.mapIndexed { i, p ->
            val pr = prev[i]
            if (pr == null) {
                prev[i] = p.x to p.y
                p
            } else {
                val nx = pr.first * (1f - alpha) + p.x * alpha
                val ny = pr.second * (1f - alpha) + p.y * alpha
                prev[i] = nx to ny
                PosePoint(nx, ny, p.visibility)
            }
        }
    }

    fun reset() {
        prev.clear()
    }
}
