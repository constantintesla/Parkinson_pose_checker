package com.parkinson.posechecker.framing

object FramingGeometry {
    fun inFrameWithMargin(nx: Float, ny: Float, margin: Float): Boolean =
        nx >= margin && nx <= 1f - margin && ny >= margin && ny <= 1f - margin

    fun marginScore(nx: Float, ny: Float, margin: Float): Float {
        val dx =
            when {
                nx < margin -> nx / margin
                nx > 1f - margin -> (1f - nx) / margin
                else -> 1f
            }
        val dy =
            when {
                ny < margin -> ny / margin
                ny > 1f - margin -> (1f - ny) / margin
                else -> 1f
            }
        return (dx.coerceAtLeast(0f).coerceAtMost(1f))
            .coerceAtMost(dy.coerceAtLeast(0f).coerceAtMost(1f))
    }

    fun clamp01(v: Float): Float = v.coerceIn(0f, 1f)

    fun faceRelativeArea(left: Float, top: Float, right: Float, bottom: Float): Float {
        val w = kotlin.math.abs(right - left)
        val h = kotlin.math.abs(bottom - top)
        return w * h
    }

    fun faceCenter(left: Float, top: Float, right: Float, bottom: Float): NormPoint =
        NormPoint((left + right) / 2f, (top + bottom) / 2f)

    fun faceCenteredEnough(c: NormPoint, maxOffset: Float = 0.22f): Boolean =
        kotlin.math.abs(c.x - 0.5f) <= maxOffset && kotlin.math.abs(c.y - 0.5f) <= maxOffset

    fun singleDominantWrist(
        left: NormPoint?,
        leftL: Float,
        right: NormPoint?,
        rightL: Float,
        minDelta: Float,
    ): Boolean {
        if (left == null && right == null) return false
        if (left == null) return rightL >= 0.35f
        if (right == null) return leftL >= 0.35f
        return kotlin.math.abs(leftL - rightL) >= minDelta
    }

    fun wristProminenceScore(w: NormPoint, likelihood: Float, margin: Float): Float =
        clamp01(marginScore(w.x, w.y, margin) * likelihood)
}
