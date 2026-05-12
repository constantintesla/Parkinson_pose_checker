package com.parkinson.posechecker.framing

data class FramingTestSpec(
    val id: String,
    val title: String,
    val detector: String,
    val hint: String,
    val poseProfile: String? = null,
    val handMode: String? = null,
    val minPoseLikelihood: Float? = null,
    val margin: Float? = null,
    val minFaceRelativeSize: Float? = null,
    val maxFaceRelativeSize: Float? = null,
)

enum class PlacementSignal {
    BAD,
    ADJUSTING,
    OK,
}

data class PlacementResult(
    val signal: PlacementSignal,
    val confidence01: Float,
    val detailMessage: String,
)

data class NormPoint(val x: Float, val y: Float)

/** Точка позы в нормализованных координатах квадратного кропа (как MediaPipe). */
data class PosePoint(val x: Float, val y: Float, val visibility: Float)

data class FaceBoxNorm(val left: Float, val top: Float, val right: Float, val bottom: Float)
