package com.parkinson.posechecker

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Bundle
import android.os.SystemClock
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.AspectRatio
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.parkinson.posechecker.databinding.ActivityMainBinding
import com.parkinson.posechecker.framing.FramingTestSpec
import com.parkinson.posechecker.framing.PosePoint
import com.parkinson.posechecker.framing.PlacementHysteresis
import com.parkinson.posechecker.framing.PlacementResult
import com.parkinson.posechecker.framing.PlacementSignal
import com.parkinson.posechecker.framing.evaluatePlacement
import com.parkinson.posechecker.ml.FrameBitmapUtils
import com.parkinson.posechecker.ml.MlEngine
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val cameraExecutor = Executors.newSingleThreadExecutor()
    private val hysteresis = PlacementHysteresis(10, 8)
    private var mlEngine: MlEngine? = null

    @Volatile
    private var currentSpec: FramingTestSpec? = null

    private var tests: List<FramingTestSpec> = emptyList()
    private var cameraOn = false
    private var lastInferMs = 0L

    @Volatile
    private var useFrontCamera: Boolean = false

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) startCamera() else Toast.makeText(this, R.string.camera_denied, Toast.LENGTH_LONG).show()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        tests = loadTests()
        if (tests.isEmpty()) {
            binding.status.text = "Пустой framing_tests.json"
            return
        }
        currentSpec = tests[0]
        binding.hint.text = tests[0].hint
        binding.preview.scaleType = PreviewView.ScaleType.FIT_CENTER
        binding.frameOverlay.setGuideSpec(tests[0])

        val titles = tests.map { it.title }
        binding.spinnerProbe.adapter =
            ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, titles)
        binding.spinnerProbe.setSelection(0)
        binding.spinnerProbe.onItemSelectedListener =
            object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onItemSelected(
                    parent: android.widget.AdapterView<*>?,
                    view: android.view.View?,
                    position: Int,
                    id: Long,
                ) {
                    val t = tests.getOrNull(position) ?: return
                    currentSpec = t
                    binding.hint.text = t.hint
                    binding.frameOverlay.setGuideSpec(t)
                    hysteresis.clear()
                    updateStabilityUi()
                }

                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
            }

        binding.btnCamera.setOnClickListener { toggleCamera() }

        binding.btnFlipCamera.setOnClickListener {
            if (!cameraOn) {
                Toast.makeText(this, "Сначала включите камеру", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            useFrontCamera = !useFrontCamera
            updateFlipButtonLabel()
            bindCameraUseCases()
        }

        binding.btnRecord.setOnClickListener {
            Toast.makeText(
                this,
                "Запись видео в прототипе не подключена — используйте веб-MVP.",
                Toast.LENGTH_SHORT,
            ).show()
        }
        binding.btnRecord.isEnabled = false
        binding.btnFlipCamera.text = getString(R.string.btn_flip_camera)
    }

    private fun loadTests(): List<FramingTestSpec> {
        return try {
            assets.open("framing_tests.json").bufferedReader().use { reader ->
                val type = object : TypeToken<List<FramingTestSpec>>() {}.type
                Gson().fromJson(reader, type)
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun toggleCamera() {
        if (cameraOn) {
            stopCamera()
        } else {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                permissionLauncher.launch(Manifest.permission.CAMERA)
            } else {
                startCamera()
            }
        }
    }

    private fun startCamera() {
        cameraOn = true
        binding.btnCamera.setText(R.string.btn_camera_stop)
        binding.status.text = getString(R.string.models_loading)

        cameraExecutor.execute {
            if (mlEngine == null) {
                mlEngine = MlEngine(this@MainActivity)
            }
            runOnUiThread { bindCameraUseCases() }
        }
    }

    private fun stopCamera() {
        cameraOn = false
        binding.btnCamera.setText(R.string.btn_camera_start)
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener(
            {
                providerFuture.get().unbindAll()
            },
            ContextCompat.getMainExecutor(this),
        )
        hysteresis.clear()
        binding.status.text = "Камера выключена"
        binding.statusDetail.text = ""
        binding.frameOverlay.resetOverlay()
        binding.btnFlipCamera.isEnabled = false
        updateStabilityUi()
    }

    private fun bindCameraUseCases() {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(this)
        cameraProviderFuture.addListener(
            {
                val cameraProvider = cameraProviderFuture.get()
                val preview =
                    Preview.Builder()
                        .setTargetAspectRatio(AspectRatio.RATIO_4_3)
                        .build()
                preview.setSurfaceProvider(binding.preview.surfaceProvider)

                val analysis =
                    ImageAnalysis.Builder()
                        .setTargetAspectRatio(AspectRatio.RATIO_4_3)
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .setOutputImageFormat(OUTPUT_IMAGE_FORMAT_RGBA_8888)
                        .build()

                analysis.setAnalyzer(cameraExecutor) { imageProxy ->
                    if (!cameraOn) {
                        imageProxy.close()
                        return@setAnalyzer
                    }
                    val now = SystemClock.uptimeMillis()
                    if (now - lastInferMs < THROTTLE_MS) {
                        imageProxy.close()
                        return@setAnalyzer
                    }
                    lastInferMs = now

                    val spec = currentSpec ?: run {
                        imageProxy.close()
                        return@setAnalyzer
                    }

                    var square: Bitmap? = null
                    try {
                        val mirror = useFrontCamera
                        val full = FrameBitmapUtils.imageProxyToBitmap(imageProxy, mirror)
                        val fw = full.width
                        val fh = full.height
                        square = FrameBitmapUtils.centerSquare(full)

                        val posePts =
                            if (spec.detector == "face") {
                                null
                            } else {
                                mlEngine?.detectPoseForVideo(square, now)
                            }
                        val faceBox =
                            if (spec.detector == "face") {
                                mlEngine?.detectFaceBoxNorm(square, now)
                            } else {
                                null
                            }

                        val result = evaluatePlacement(spec, posePts, faceBox)
                        val poseCopy = posePts?.map { PosePoint(it.x, it.y, it.visibility) }
                        runOnUiThread {
                            binding.frameOverlay.setFrameImageSize(fw, fh)
                            binding.frameOverlay.setPoseLandmarksSquare(poseCopy, fw, fh)
                            binding.frameOverlay.setFaceBoxSquare(faceBox, fw, fh)
                            applyPlacementResult(result)
                        }
                    } catch (e: Exception) {
                        runOnUiThread {
                            binding.frameOverlay.setPoseLandmarksSquare(null, 1, 1)
                            applyPlacementResult(
                                PlacementResult(
                                    PlacementSignal.BAD,
                                    0f,
                                    "Ошибка ML: ${e.message ?: "неизвестно"}",
                                ),
                            )
                        }
                    } finally {
                        square?.recycle()
                    }
                }

                cameraProvider.unbindAll()
                try {
                    val facing =
                        if (useFrontCamera) {
                            CameraSelector.LENS_FACING_FRONT
                        } else {
                            CameraSelector.LENS_FACING_BACK
                        }
                    val cameraSelector =
                        CameraSelector.Builder()
                            .requireLensFacing(facing)
                            .build()
                    cameraProvider.bindToLifecycle(
                        this,
                        cameraSelector,
                        preview,
                        analysis,
                    )
                    runOnUiThread {
                        binding.status.text = "Анализ кадра…"
                        binding.btnFlipCamera.isEnabled = true
                        updateFlipButtonLabel()
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        Toast.makeText(this, "Камера: ${e.message}", Toast.LENGTH_LONG).show()
                        cameraOn = false
                        binding.btnCamera.setText(R.string.btn_camera_start)
                        binding.btnFlipCamera.isEnabled = false
                    }
                }
            },
            ContextCompat.getMainExecutor(this),
        )
    }

    private fun applyPlacementResult(r: PlacementResult) {
        hysteresis.push(r.signal == PlacementSignal.OK)
        binding.frameOverlay.setPlacementSignal(r.signal)
        binding.status.text = r.detailMessage
        val pct = (r.confidence01 * 100f).toInt().coerceIn(0, 100)
        binding.statusDetail.text =
            "Оценка кадра: $pct% · Зона съёмки — квадрат по центру; скелет — то, что видит нейросеть."
        updateStabilityUi()
    }

    private fun updateStabilityUi() {
        val s = hysteresis
        val extra = if (s.isStableOk) " — можно записывать (в web)" else ""
        binding.stability.text = "Стабильность: ${s.okCountInWindow}/${s.window}$extra"
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            cameraExecutor.submit {
                mlEngine?.release()
                mlEngine = null
            }.get(3, TimeUnit.SECONDS)
        } catch (_: Exception) {
            mlEngine?.release()
            mlEngine = null
        }
        cameraExecutor.shutdownNow()
    }

    private fun updateFlipButtonLabel() {
        binding.btnFlipCamera.text =
            if (useFrontCamera) getString(R.string.btn_camera_back) else getString(R.string.btn_flip_camera)
    }

    companion object {
        private const val THROTTLE_MS = 100L
    }
}
