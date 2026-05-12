package com.parkinson.posechecker.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import com.parkinson.posechecker.framing.FaceBoxNorm
import com.parkinson.posechecker.framing.FramingTestSpec
import com.parkinson.posechecker.framing.PosePoint
import com.parkinson.posechecker.framing.PlacementSignal
import kotlin.math.max
import kotlin.math.min

/**
 * Рамки зоны съёмки + скелет поверх [androidx.camera.view.PreviewView] (масштаб FIT_CENTER, как на вебе).
 */
class FrameGuideOverlayView(context: Context, attrs: AttributeSet?) : View(context, attrs) {

    private var spec: FramingTestSpec? = null
    private var signal: PlacementSignal = PlacementSignal.BAD
    private var imageWidth = 0
    private var imageHeight = 0

    private val smoother = LandmarkSmoother()
    private var displayPts: List<PosePoint>? = null
    private var faceRectFullNorm: RectF? = null

    private val paintDim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val paintGuideFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val paintGuideStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val paintFaceBox = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4f
        pathEffect = android.graphics.DashPathEffect(floatArrayOf(12f, 8f), 0f)
    }
    private val paintSkelLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val paintSkelJoint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val paintLabel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 36f
        isFakeBoldText = true
    }
    private val paintLabelStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        style = Paint.Style.STROKE
        textSize = 36f
        strokeWidth = 6f
        color = Color.argb(200, 0, 0, 0)
    }

    private val pathTmp = Path()
    private val matrixNormToView = Matrix()

    fun setGuideSpec(s: FramingTestSpec) {
        spec = s
        smoother.reset()
        displayPts = null
        faceRectFullNorm = null
        invalidate()
    }

    fun setPlacementSignal(s: PlacementSignal) {
        signal = s
        invalidate()
    }

    fun setFrameImageSize(w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        imageWidth = w
        imageHeight = h
    }

    fun setPoseLandmarksSquare(squareLms: List<PosePoint>?, frameW: Int, frameH: Int) {
        val sp = spec
        if (sp == null || squareLms == null || squareLms.size < 2 || sp.detector == "face") {
            displayPts = null
            invalidate()
            return
        }
        displayPts = smoother.smooth(PoseCoordMap.mapLandmarksSquareToFull(squareLms, frameW, frameH))
        invalidate()
    }

    fun setFaceBoxSquare(box: FaceBoxNorm?, frameW: Int, frameH: Int) {
        val sp = spec
        if (sp == null || box == null || sp.detector != "face") {
            faceRectFullNorm = null
            invalidate()
            return
        }
        val sq = PoseCoordMap.centerSquareNorm(frameW.toFloat(), frameH.toFloat())
        faceRectFullNorm =
            RectF(
                sq.left + box.left * sq.width(),
                sq.top + box.top * sq.height(),
                sq.left + box.right * sq.width(),
                sq.top + box.bottom * sq.height(),
            )
        invalidate()
    }

    fun resetOverlay() {
        smoother.reset()
        displayPts = null
        faceRectFullNorm = null
        imageWidth = 0
        imageHeight = 0
        invalidate()
    }

    private fun mainColor(): Int =
        when (signal) {
            PlacementSignal.OK -> Color.parseColor("#2dd4bf")
            PlacementSignal.ADJUSTING -> Color.parseColor("#fbbf24")
            PlacementSignal.BAD -> Color.parseColor("#fb7185")
        }

    private fun lineColorSkel(): Int =
        when (signal) {
            PlacementSignal.OK -> Color.argb(200, 45, 212, 191)
            PlacementSignal.ADJUSTING -> Color.argb(200, 251, 191, 36)
            PlacementSignal.BAD -> Color.argb(200, 251, 113, 133)
        }

    private fun jointColorSkel(): Int =
        when (signal) {
            PlacementSignal.OK -> Color.argb(220, 45, 212, 191)
            PlacementSignal.ADJUSTING -> Color.argb(220, 251, 191, 36)
            PlacementSignal.BAD -> Color.argb(220, 251, 113, 133)
        }

    private fun fillColorGuide(): Int {
        val c = mainColor()
        return Color.argb(35, Color.red(c), Color.green(c), Color.blue(c))
    }

    /** FIT_CENTER: нормализованные координаты полного кадра 0..1 → экран. */
    private fun normToScreen(nx: Float, ny: Float): Pair<Float, Float> {
        val iw = imageWidth.toFloat()
        val ih = imageHeight.toFloat()
        if (iw <= 0f || ih <= 0f) return nx * width to ny * height
        val s = min(width / iw, height / ih)
        val ox = (width - s * iw) / 2f
        val oy = (height - s * ih) / 2f
        return ox + nx * iw * s to oy + ny * ih * s
    }

    private fun normRectToScreen(r: RectF): RectF {
        val (l, t) = normToScreen(r.left, r.top)
        val (ri, b) = normToScreen(r.right, r.bottom)
        return RectF(l, t, ri, b)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val sp = spec ?: return
        if (imageWidth <= 0 || imageHeight <= 0) return

        val sqN = PoseCoordMap.centerSquareNorm(imageWidth.toFloat(), imageHeight.toFloat())
        val sqScreen = normRectToScreen(sqN)

        // Затемнение вне центрального квадрата
        paintDim.color = Color.argb(120, 15, 23, 42)
        canvas.drawRect(0f, 0f, width.toFloat(), sqScreen.top, paintDim)
        canvas.drawRect(0f, sqScreen.bottom, width.toFloat(), height.toFloat(), paintDim)
        canvas.drawRect(0f, sqScreen.top, sqScreen.left, sqScreen.bottom, paintDim)
        canvas.drawRect(sqScreen.right, sqScreen.top, width.toFloat(), sqScreen.bottom, paintDim)

        // Подложка квадрата
        paintGuideFill.color = Color.argb(45, 15, 23, 42)
        val rr = min(sqScreen.width(), sqScreen.height()) * 0.04f
        canvas.drawRoundRect(sqScreen, rr, rr, paintGuideFill)

        paintGuideStroke.color = mainColor()
        paintGuideStroke.strokeWidth = max(4f, min(sqScreen.width(), sqScreen.height()) * 0.008f)

        updateNormToViewMatrix()
        drawGuidesForSpec(canvas, sp, sqN)
        drawCornerAccents(canvas, sqScreen)

        // Лицо: рамка детектора
        faceRectFullNorm?.let { fr ->
            val r = normRectToScreen(fr)
            paintFaceBox.color = mainColor()
            canvas.drawRect(r, paintFaceBox)
        }

        // Скелет
        val pts = displayPts
        if (pts != null && pts.size >= 29 && sp.detector != "face") {
            val minVis = 0.28f
            paintSkelLine.color = lineColorSkel()
            paintSkelJoint.color = jointColorSkel()
            for ((start, end) in BlazePoseConnections.PAIRS) {
                    val a = pts.getOrNull(start) ?: continue
                    val b = pts.getOrNull(end) ?: continue
                    if (a.visibility < minVis || b.visibility < minVis) continue
                    val (ax, ay) = normToScreen(a.x, a.y)
                    val (bx, by) = normToScreen(b.x, b.y)
                    val vis = min(a.visibility, b.visibility)
                    paintSkelLine.strokeWidth = max(3f, min(width, height) * 0.004f * (0.5f + vis))
                    paintSkelLine.alpha = (115 + (72 * vis).toInt()).coerceIn(0, 255)
                    canvas.drawLine(ax, ay, bx, by, paintSkelLine)
                }
                paintSkelLine.alpha = 255
                val baseR = max(4f, min(width, height) * 0.009f)
                pts.forEach { p ->
                    if (p.visibility < minVis) return@forEach
                    val (cx, cy) = normToScreen(p.x, p.y)
                    val r = baseR * (0.45f + 0.55f * p.visibility)
                    paintSkelJoint.alpha = (90 + (115 * p.visibility).toInt()).coerceIn(0, 255)
                    canvas.drawCircle(cx, cy, r, paintSkelJoint)
                }
                paintSkelJoint.alpha = 255
        }
    }

    private fun updateNormToViewMatrix() {
        val iw = imageWidth.toFloat()
        val ih = imageHeight.toFloat()
        val s = min(width / iw, height / ih)
        val ox = (width - s * iw) / 2f
        val oy = (height - s * ih) / 2f
        matrixNormToView.reset()
        matrixNormToView.postScale(s * iw, s * ih)
        matrixNormToView.postTranslate(ox, oy)
    }

    private fun drawPathNorm(canvas: Canvas, path: Path) {
        pathTmp.set(path)
        pathTmp.transform(matrixNormToView)
        paintGuideFill.color = fillColorGuide()
        canvas.drawPath(pathTmp, paintGuideFill)
        canvas.drawPath(pathTmp, paintGuideStroke)
        pathTmp.rewind()
    }

    private fun drawGuidesForSpec(canvas: Canvas, sp: FramingTestSpec, sqN: RectF) {
        when (sp.detector) {
            "face" -> {
                val cx = sqN.centerX()
                val cy = sqN.top + sqN.height() * 0.36f
                val rx = sqN.width() * 0.34f
                val ry = sqN.height() * 0.28f
                val path = Path().apply { addOval(RectF(cx - rx, cy - ry, cx + rx, cy + ry), Path.Direction.CW) }
                drawPathNorm(canvas, path)
                drawLabelNorm(canvas, "Лицо в овале", cx, cy - ry - 0.03f)
            }
            "pose_hands" -> {
                val rw = sqN.width() * 0.72f
                val rh = sqN.height() * 0.52f
                val cx = sqN.centerX()
                val cy = sqN.top + sqN.height() * 0.48f
                val rr = min(rw, rh) * 0.08f
                val left = cx - rw / 2f
                val top = cy - rh / 2f
                val path = roundedRectPath(left, top, rw, rh, rr)
                drawPathNorm(canvas, path)
                val sub =
                    when (sp.handMode) {
                        "single_dominant_wrist" -> "Одна рука в зоне"
                        "close_wrist" -> "Рука ближе к центру"
                        else -> "Кисти в зоне"
                    }
                drawLabelNorm(canvas, sub, cx, top - 0.04f)
            }
            else -> {
                when (sp.poseProfile ?: "full_body") {
                    "feet_lower" -> {
                        val x = sqN.left + sqN.width() * 0.08f
                        val y = sqN.top + sqN.height() * 0.46f
                        val w = sqN.width() * 0.84f
                        val h = sqN.height() * 0.5f
                        val rr = min(w, h) * 0.06f
                        val path = roundedRectPath(x, y, w, h, rr)
                        drawPathNorm(canvas, path)
                        drawLabelNorm(canvas, "Стопы в нижней зоне", sqN.centerX(), y - 0.03f)
                    }
                    "torso_sit" -> {
                        val inset = 0.07f
                        val path = innerRoundedRect(sqN, inset)
                        drawPathNorm(canvas, path)
                        drawLabelNorm(canvas, "Туловище и колени", sqN.centerX(), sqN.top + sqN.height() * inset - 0.02f)
                    }
                    else -> {
                        val inset = 0.06f
                        val path = innerRoundedRect(sqN, inset)
                        drawPathNorm(canvas, path)
                        drawLabelNorm(canvas, "Вся фигура в рамке", sqN.centerX(), sqN.top + sqN.height() * inset - 0.035f)
                    }
                }
            }
        }
    }

    private fun innerRoundedRect(sq: RectF, inset: Float): Path {
        val x = sq.left + sq.width() * inset
        val y = sq.top + sq.height() * inset
        val w = sq.width() * (1f - 2f * inset)
        val h = sq.height() * (1f - 2f * inset)
        val cornerR = min(w, h) * 0.06f
        return roundedRectPath(x, y, w, h, cornerR)
    }

    private fun roundedRectPath(x: Float, y: Float, w: Float, h: Float, r: Float): Path {
        val rr = minOf(r, w / 2f, h / 2f)
        val p = Path()
        p.moveTo(x + rr, y)
        p.lineTo(x + w - rr, y)
        p.quadTo(x + w, y, x + w, y + rr)
        p.lineTo(x + w, y + h - rr)
        p.quadTo(x + w, y + h, x + w - rr, y + h)
        p.lineTo(x + rr, y + h)
        p.quadTo(x, y + h, x, y + h - rr)
        p.lineTo(x, y + rr)
        p.quadTo(x, y, x + rr, y)
        p.close()
        return p
    }

    private fun drawCornerAccents(canvas: Canvas, sq: RectF) {
        val L = min(sq.width(), sq.height()) * 0.07f
        val t = max(3f, min(sq.width(), sq.height()) * 0.005f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = t
            color = Color.argb(220, 255, 255, 255)
            strokeCap = Paint.Cap.ROUND
        }
        fun corner(x: Float, y: Float, path: Path) {
            path.rewind()
            when {
                x == sq.left && y == sq.top -> {
                    path.moveTo(x, y + L)
                    path.lineTo(x, y)
                    path.lineTo(x + L, y)
                }
                x == sq.right && y == sq.top -> {
                    path.moveTo(x, y + L)
                    path.lineTo(x, y)
                    path.lineTo(x - L, y)
                }
                x == sq.left && y == sq.bottom -> {
                    path.moveTo(x, y - L)
                    path.lineTo(x, y)
                    path.lineTo(x + L, y)
                }
                else -> {
                    path.moveTo(x, y - L)
                    path.lineTo(x, y)
                    path.lineTo(x - L, y)
                }
            }
            canvas.drawPath(path, paint)
        }
        val p = Path()
        corner(sq.left, sq.top, p)
        corner(sq.right, sq.top, p)
        corner(sq.left, sq.bottom, p)
        corner(sq.right, sq.bottom, p)
    }

    private fun drawLabelNorm(canvas: Canvas, text: String, nx: Float, ny: Float) {
        val (x, y) = normToScreen(nx, ny)
        paintLabel.textSize = max(28f, min(width, height) * 0.035f)
        paintLabelStroke.textSize = paintLabel.textSize
        paintLabelStroke.strokeWidth = max(4f, paintLabel.textSize * 0.12f)
        paintLabel.color = mainColor()
        canvas.drawText(text, x, y.coerceAtLeast(paintLabel.textSize * 0.5f), paintLabelStroke)
        canvas.drawText(text, x, y.coerceAtLeast(paintLabel.textSize * 0.5f), paintLabel)
    }
}
