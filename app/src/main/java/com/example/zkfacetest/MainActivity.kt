package com.example.zkfacetest

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Button
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.camera.view.PreviewView
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.abs

class MainActivity : AppCompatActivity() {

    private lateinit var previewView: PreviewView
    private lateinit var tvStatus: TextView
    private lateinit var btnEnrollYoussef: Button

    private lateinit var cameraExecutor: ExecutorService
    private val mainHandler = Handler(Looper.getMainLooper())

    private var enrollRequested = false
    private var lastConfirmTime = 0L

    private val detector by lazy {
        val options = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_NONE)
            .build()
        FaceDetection.getClient(options)
    }

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startCamera()
        } else {
            tvStatus.setTextColor(Color.parseColor("#FF6B6B"))
            tvStatus.text = "يلزم السماح بصلاحية الكاميرا للتشغيل"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        previewView = findViewById(R.id.previewView)
        tvStatus = findViewById(R.id.tvStatus)
        btnEnrollYoussef = findViewById(R.id.btnEnrollYoussef)

        cameraExecutor = Executors.newSingleThreadExecutor()

        updateInitialPrompt()

        btnEnrollYoussef.setOnClickListener {
            enrollRequested = true
            tvStatus.setTextColor(Color.parseColor("#FFD166"))
            tvStatus.text = "انظر للكاميرا لتسجيل وجه يوسف..."
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            == PackageManager.PERMISSION_GRANTED
        ) {
            startCamera()
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun updateInitialPrompt() {
        val prefs = getSharedPreferences("zk_face_prefs", Context.MODE_PRIVATE)
        val hasYoussef = prefs.contains("youssef_ratio")
        if (hasYoussef) {
            tvStatus.setTextColor(Color.WHITE)
            tvStatus.text = "وجه يوسف مسجل — قف أمام الكاميرا للتأكيد"
        } else {
            tvStatus.setTextColor(Color.WHITE)
            tvStatus.text = "سجّل وجه يوسف أولاً أو قف أمام الكاميرا"
        }
    }

    private fun startCamera() {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(this)
        cameraProviderFuture.addListener({
            val cameraProvider = cameraProviderFuture.get()

            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(previewView.surfaceProvider)
            }

            val imageAnalysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
                .also {
                    it.setAnalyzer(cameraExecutor) { imageProxy ->
                        processImageProxy(imageProxy)
                    }
                }

            val selector = if (cameraProvider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)) {
                CameraSelector.DEFAULT_FRONT_CAMERA
            } else {
                CameraSelector.DEFAULT_BACK_CAMERA
            }

            try {
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(this, selector, preview, imageAnalysis)
            } catch (_: Exception) {
                mainHandler.post {
                    tvStatus.setTextColor(Color.parseColor("#FF6B6B"))
                    tvStatus.text = "تعذر تشغيل الكاميرا"
                }
            }
        }, ContextCompat.getMainExecutor(this))
    }

    @androidx.annotation.OptIn(androidx.camera.core.ExperimentalGetImage::class)
    private fun processImageProxy(imageProxy: ImageProxy) {
        val mediaImage = imageProxy.image
        if (mediaImage == null) {
            imageProxy.close()
            return
        }

        val inputImage = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
        detector.process(inputImage)
            .addOnSuccessListener { faces ->
                if (faces.isNotEmpty()) {
                    handleFaceDetected(faces.first())
                }
            }
            .addOnCompleteListener {
                imageProxy.close()
            }
    }

    private fun extractFaceSignature(face: Face): Float? {
        val box = face.boundingBox
        if (box.width() <= 0 || box.height() <= 0) return null
        return box.width().toFloat() / box.height().toFloat()
    }

    private fun handleFaceDetected(face: Face) {
        val signature = extractFaceSignature(face) ?: return
        val prefs = getSharedPreferences("zk_face_prefs", Context.MODE_PRIVATE)

        if (enrollRequested) {
            enrollRequested = false
            prefs.edit().putFloat("youssef_ratio", signature).apply()
            mainHandler.post {
                tvStatus.setTextColor(Color.parseColor("#4ADE80"))
                tvStatus.text = "تم تسجيل بصمة وجه يوسف بنجاح"
            }
            return
        }

        val savedRatio = if (prefs.contains("youssef_ratio")) {
            prefs.getFloat("youssef_ratio", -1f)
        } else {
            -1f
        }

        val now = System.currentTimeMillis()
        if (savedRatio > 0f && abs(signature - savedRatio) <= 0.18f && now - lastConfirmTime > 2500L) {
            lastConfirmTime = now
            mainHandler.post {
                tvStatus.setTextColor(Color.parseColor("#4ADE80"))
                tvStatus.text = "كونفيرم — تم تسجيل حضورك يا يوسف"
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraExecutor.shutdown()
        detector.close()
    }
}
