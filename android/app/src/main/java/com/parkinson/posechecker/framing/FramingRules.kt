package com.parkinson.posechecker.framing

import com.parkinson.posechecker.framing.FramingGeometry.clamp01
import com.parkinson.posechecker.framing.FramingGeometry.faceCenter
import com.parkinson.posechecker.framing.FramingGeometry.faceCenteredEnough
import com.parkinson.posechecker.framing.FramingGeometry.faceRelativeArea
import com.parkinson.posechecker.framing.FramingGeometry.inFrameWithMargin
import com.parkinson.posechecker.framing.FramingGeometry.marginScore
import com.parkinson.posechecker.framing.FramingGeometry.singleDominantWrist
import com.parkinson.posechecker.framing.FramingGeometry.wristProminenceScore
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/** Индексы BlazePose (33 точки). */
object PoseIdx {
    const val NOSE = 0
    const val L_SHOULDER = 11
    const val R_SHOULDER = 12
    const val L_WRIST = 15
    const val R_WRIST = 16
    const val L_HIP = 23
    const val R_HIP = 24
    const val L_KNEE = 25
    const val R_KNEE = 26
    const val L_ANKLE = 27
    const val R_ANKLE = 28
}

private fun vis(lm: PosePoint?): Float = lm?.visibility ?: 0f

private fun norm(lm: PosePoint?): NormPoint? =
    lm?.let { NormPoint(it.x, it.y) }

private data class ScoreSet(
    val ok: Boolean,
    val conf: Float,
    val msgOk: String,
    val msgBad: String,
)

private fun scoreSet(
    lms: List<PosePoint>,
    indices: IntArray,
    minL: Float,
    margin: Float,
): ScoreSet {
    var sum = 0f
    var count = 0
    var hardFail = 0
    for (i in indices) {
        val lm = lms.getOrNull(i)
        val v = vis(lm)
        if (lm == null || v < minL) {
            hardFail++
            continue
        }
        if (!inFrameWithMargin(lm.x, lm.y, margin)) hardFail++
        sum += marginScore(lm.x, lm.y, margin) * v
        count++
    }
    if (count == 0) {
        return ScoreSet(
            ok = false,
            conf = 0f,
            msgOk = "",
            msgBad = "Недостаточно видимых точек тела — отойдите или улучшите свет.",
        )
    }
    val conf = clamp01(sum / count)
    val ok = hardFail == 0 && conf >= 0.5f
    return ScoreSet(
        ok = ok,
        conf = conf,
        msgOk = "Кадр подходит.",
        msgBad = "Целиком поместите тело в рамку с небольшими полями.",
    )
}

private fun scoreFeetLower(lms: List<PosePoint>, minL: Float, margin: Float): ScoreSet {
    val ankles = intArrayOf(PoseIdx.L_ANKLE, PoseIdx.R_ANKLE)
    val knees = intArrayOf(PoseIdx.L_KNEE, PoseIdx.R_KNEE)
    var sum = 0f
    var n = 0
    var lowerOk = 0
    val all = intArrayOf(PoseIdx.L_ANKLE, PoseIdx.R_ANKLE, PoseIdx.L_KNEE, PoseIdx.R_KNEE)
    for (i in all) {
        val lm = lms.getOrNull(i) ?: continue
        if (vis(lm) < minL) continue
        sum += marginScore(lm.x, lm.y, margin) * vis(lm)
        n++
        val isAnkle = i == PoseIdx.L_ANKLE || i == PoseIdx.R_ANKLE
        if (isAnkle && lm.y >= 0.45f && inFrameWithMargin(lm.x, lm.y, margin)) lowerOk++
    }
    val conf = if (n == 0) 0f else clamp01(sum / n)
    val ok = lowerOk >= 1 && conf >= 0.45f
    return ScoreSet(
        ok = ok,
        conf = conf,
        msgOk = "Стопы в нижней части кадра — хорошо.",
        msgBad = "Покажите стопы и голени ниже, ближе к нижнему краю кадра.",
    )
}

private fun eitherWrist(lms: List<PosePoint>, spec: FramingTestSpec): PlacementResult {
    val minL = spec.minPoseLikelihood ?: 0.4f
    val margin = spec.margin ?: 0.1f
    val lw = lms.getOrNull(PoseIdx.L_WRIST)
    val rw = lms.getOrNull(PoseIdx.R_WRIST)
    var ln: NormPoint? = null
    var rn: NormPoint? = null
    var ll = 0f
    var rl = 0f
    if (lw != null && vis(lw) >= minL * 0.8f) {
        ln = norm(lw)
        ll = vis(lw)
    }
    if (rw != null && vis(rw) >= minL * 0.8f) {
        rn = norm(rw)
        rl = vis(rw)
    }
    var best = 0f
    if (ln != null) best = max(best, wristProminenceScore(ln, ll, margin))
    if (rn != null) best = max(best, wristProminenceScore(rn, rl, margin))
    val ok = best >= 0.42f
    return PlacementResult(
        signal = when {
            ok -> PlacementSignal.OK
            best > 0.2f -> PlacementSignal.ADJUSTING
            else -> PlacementSignal.BAD
        },
        confidence01 = best,
        detailMessage = if (ok) "Кисть в кадре — можно начинать." else spec.hint,
    )
}

private fun closeWrist(lms: List<PosePoint>, spec: FramingTestSpec): PlacementResult {
    val minL = spec.minPoseLikelihood ?: 0.45f
    val margin = spec.margin ?: 0.12f
    fun score(p: NormPoint, l: Float): Float {
        val d = hypot((p.x - 0.5f).toDouble(), (p.y - 0.5f).toDouble()).toFloat()
        val center = clamp01(1f - d / 0.45f)
        return wristProminenceScore(p, l, margin) * 0.65f + center * 0.35f
    }
    var best = 0f
    val lw = lms.getOrNull(PoseIdx.L_WRIST)
    val rw = lms.getOrNull(PoseIdx.R_WRIST)
    if (lw != null && vis(lw) >= minL * 0.8f) best = max(best, score(norm(lw)!!, vis(lw)))
    if (rw != null && vis(rw) >= minL * 0.8f) best = max(best, score(norm(rw)!!, vis(rw)))
    val ok = best >= 0.48f
    return PlacementResult(
        signal = when {
            ok -> PlacementSignal.OK
            best > 0.22f -> PlacementSignal.ADJUSTING
            else -> PlacementSignal.BAD
        },
        confidence01 = best,
        detailMessage =
            if (ok) "Рука у центра — подходит для постукивания пальцами." else spec.hint,
    )
}

private fun singleDominant(lms: List<PosePoint>, spec: FramingTestSpec): PlacementResult {
    val minL = spec.minPoseLikelihood ?: 0.45f
    val margin = spec.margin ?: 0.12f
    val lw = lms.getOrNull(PoseIdx.L_WRIST)
    val rw = lms.getOrNull(PoseIdx.R_WRIST)
    val ln = if (lw != null && vis(lw) >= minL * 0.8f) norm(lw) else null
    val rn = if (rw != null && vis(rw) >= minL * 0.8f) norm(rw) else null
    val ll = if (lw != null) vis(lw) else 0f
    val rl = if (rw != null) vis(rw) else 0f
    val dom = singleDominantWrist(ln, ll, rn, rl, 0.12f)
    var best = 0f
    if (ln != null) best = max(best, wristProminenceScore(ln, ll, margin))
    if (rn != null) best = max(best, wristProminenceScore(rn, rl, margin))
    val centerOk =
        (ln != null && abs(ln.x - 0.5f) < 0.28f && abs(ln.y - 0.5f) < 0.32f) ||
            (rn != null && abs(rn.x - 0.5f) < 0.28f && abs(rn.y - 0.5f) < 0.32f)
    val ok = dom && best >= 0.45f && centerOk
    return PlacementResult(
        signal = when {
            ok -> PlacementSignal.OK
            best > 0.25f -> PlacementSignal.ADJUSTING
            else -> PlacementSignal.BAD
        },
        confidence01 = best * if (dom) 1f else 0.6f,
        detailMessage =
            if (ok) "Одна рука доминирует в кадре — можно снимать пронацию/супинацию." else spec.hint,
    )
}

fun evaluatePose(spec: FramingTestSpec, lms: List<PosePoint>?): PlacementResult {
    if (lms == null || lms.size < 29) {
        return PlacementResult(
            PlacementSignal.BAD,
            0f,
            "Поза не обнаружена — встаньте полностью в кадр.",
        )
    }
    val minL = spec.minPoseLikelihood ?: 0.35f
    val margin = spec.margin ?: 0.08f
    val profile = spec.poseProfile ?: "full_body"

    val r: ScoreSet =
        when (profile) {
            "full_body" ->
                scoreSet(
                    lms,
                    intArrayOf(
                        PoseIdx.NOSE,
                        PoseIdx.L_SHOULDER,
                        PoseIdx.R_SHOULDER,
                        PoseIdx.L_HIP,
                        PoseIdx.R_HIP,
                        PoseIdx.L_KNEE,
                        PoseIdx.R_KNEE,
                        PoseIdx.L_ANKLE,
                        PoseIdx.R_ANKLE,
                    ),
                    minL,
                    margin,
                )
            "torso_sit" ->
                scoreSet(
                    lms,
                    intArrayOf(
                        PoseIdx.L_SHOULDER,
                        PoseIdx.R_SHOULDER,
                        PoseIdx.L_HIP,
                        PoseIdx.R_HIP,
                        PoseIdx.L_KNEE,
                        PoseIdx.R_KNEE,
                    ),
                    minL,
                    margin,
                )
            else -> scoreFeetLower(lms, minL, margin)
        }

    val msg =
        when (profile) {
            "full_body" -> if (r.ok) "Фигура в кадре — можно снимать походку." else r.msgBad
            "torso_sit" -> if (r.ok) "Туловище и колени в кадре — подходит для вставания." else r.msgBad
            else -> if (r.ok) r.msgOk else r.msgBad
        }

    return PlacementResult(
        signal =
            when {
                r.ok -> PlacementSignal.OK
                r.conf > 0.35f -> PlacementSignal.ADJUSTING
                else -> PlacementSignal.BAD
            },
        confidence01 = r.conf,
        detailMessage = msg,
    )
}

fun evaluatePoseHands(spec: FramingTestSpec, lms: List<PosePoint>?): PlacementResult {
    if (lms == null || lms.size < 17) {
        return PlacementResult(
            PlacementSignal.BAD,
            0f,
            "Руки не видны — попробуйте другой ракурс или свет.",
        )
    }
    return when (spec.handMode ?: "either_wrist") {
        "close_wrist" -> closeWrist(lms, spec)
        "single_dominant_wrist" -> singleDominant(lms, spec)
        else -> eitherWrist(lms, spec)
    }
}

fun evaluateFace(spec: FramingTestSpec, box: FaceBoxNorm?): PlacementResult {
    if (box == null) {
        return PlacementResult(
            PlacementSignal.BAD,
            0f,
            "Лицо не найдено — повернитесь к камере.",
        )
    }
    val minS = spec.minFaceRelativeSize ?: 0.08f
    val maxS = spec.maxFaceRelativeSize ?: 0.55f
    val margin = spec.margin ?: 0.12f
    val area = faceRelativeArea(box.left, box.top, box.right, box.bottom)
    val c = faceCenter(box.left, box.top, box.right, box.bottom)
    val sizeOk = area >= minS && area <= maxS
    val marginOk =
        inFrameWithMargin(box.left, box.top, margin) &&
            inFrameWithMargin(box.right, box.top, margin) &&
            inFrameWithMargin(box.left, box.bottom, margin) &&
            inFrameWithMargin(box.right, box.bottom, margin)
    val centered = faceCenteredEnough(c)
    var conf = 0.4f * clamp01(area / maxS) + (if (centered) 0.35f else 0.1f) + if (marginOk) 0.25f else 0f
    conf = clamp01(conf)
    val ok = sizeOk && marginOk && centered
    return PlacementResult(
        signal =
            when {
                ok -> PlacementSignal.OK
                conf > 0.4f -> PlacementSignal.ADJUSTING
                else -> PlacementSignal.BAD
            },
        confidence01 = conf,
        detailMessage =
            if (ok) "Лицо в кадре — можно записывать мимику."
            else "Центрируйте лицо; избегайте слишком далёкого или крупного плана.",
    )
}

fun evaluatePlacement(
    spec: FramingTestSpec,
    poseLms: List<PosePoint>?,
    faceBox: FaceBoxNorm?,
): PlacementResult =
    when (spec.detector) {
        "face" -> evaluateFace(spec, faceBox)
        "pose_hands" -> evaluatePoseHands(spec, poseLms)
        else -> evaluatePose(spec, poseLms)
    }
