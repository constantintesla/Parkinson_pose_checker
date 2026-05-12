package com.parkinson.posechecker.ml

import android.content.Context
import android.graphics.Bitmap
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facedetector.FaceDetector
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import com.parkinson.posechecker.framing.PosePoint
import com.parkinson.posechecker.framing.FaceBoxNorm

/**
 * Ленивая инициализация MediaPipe Tasks (VIDEO / detectForVideo), CPU.
 * Вызывать с одного и того же фонового потока (executor анализа кадров).
 */
class MlEngine(context: Context) {

    private val appContext = context.applicationContext

    private var poseLandmarker: PoseLandmarker? = null
    private var faceDetector: FaceDetector? = null

    fun ensurePose(): PoseLandmarker {
        if (poseLandmarker == null) {
            val base =
                BaseOptions.builder()
                    .setModelAssetPath("pose_landmarker_lite.task")
                    .setDelegate(Delegate.CPU)
                    .build()
            val opts =
                PoseLandmarker.PoseLandmarkerOptions.builder()
                    .setBaseOptions(base)
                    .setRunningMode(RunningMode.VIDEO)
                    .setMinPoseDetectionConfidence(0.5f)
                    .setMinTrackingConfidence(0.5f)
                    .setMinPosePresenceConfidence(0.5f)
                    .build()
            poseLandmarker = PoseLandmarker.createFromOptions(appContext, opts)
        }
        return poseLandmarker!!
    }

    fun ensureFace(): FaceDetector {
        if (faceDetector == null) {
            val base =
                BaseOptions.builder()
                    .setModelAssetPath("face_detection_short_range.tflite")
                    .setDelegate(Delegate.CPU)
                    .build()
            val opts =
                FaceDetector.FaceDetectorOptions.builder()
                    .setBaseOptions(base)
                    .setRunningMode(RunningMode.VIDEO)
                    .setMinDetectionConfidence(0.5f)
                    .build()
            faceDetector = FaceDetector.createFromOptions(appContext, opts)
        }
        return faceDetector!!
    }

    fun detectPoseForVideo(square: Bitmap, timestampMs: Long): List<PosePoint>? {
        val mpImage = BitmapImageBuilder(square).build()
        val result = ensurePose().detectForVideo(mpImage, timestampMs)
        val first = result.landmarks().firstOrNull() ?: return null
        if (first.isEmpty()) return null
        return first.map { lm ->
            PosePoint(
                lm.x(),
                lm.y(),
                lm.visibility().orElse(1f),
            )
        }
    }

    fun detectFaceBoxNorm(square: Bitmap, timestampMs: Long): FaceBoxNorm? {
        val mpImage = BitmapImageBuilder(square).build()
        val result = ensureFace().detectForVideo(mpImage, timestampMs)
        val det = result.detections().firstOrNull() ?: return null
        val b = det.boundingBox()
        val w = square.width.toFloat()
        val h = square.height.toFloat()
        if (w <= 0f || h <= 0f) return null
        return FaceBoxNorm(
            left = b.left / w,
            top = b.top / h,
            right = b.right / w,
            bottom = b.bottom / h,
        )
    }

    fun release() {
        poseLandmarker?.close()
        faceDetector?.close()
        poseLandmarker = null
        faceDetector = null
    }
}
