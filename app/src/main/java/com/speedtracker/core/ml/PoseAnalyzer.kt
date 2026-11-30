package com.speedtracker.core.ml

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Handler
import android.os.Looper
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.pose.Pose
import com.google.mlkit.vision.pose.PoseDetection
import com.google.mlkit.vision.pose.accurate.AccuratePoseDetectorOptions
import com.speedtracker.core.math.VBTAnalyzer
import java.util.concurrent.atomic.AtomicBoolean

class PoseAnalyzer(
    private val onPoseDetected: (pose: Pose?, frameBitmap: Bitmap?, frameWidth: Int, frameHeight: Int) -> Unit
) : ImageAnalysis.Analyzer {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val isDispatching = AtomicBoolean(false)

    private val options = AccuratePoseDetectorOptions.Builder()
        .setDetectorMode(AccuratePoseDetectorOptions.STREAM_MODE)
        .build()

    private val poseDetector = PoseDetection.getClient(options)

    @SuppressLint("UnsafeOptInUsageError")
    override fun analyze(imageProxy: ImageProxy) {
        try {
            // Si el hilo principal aún procesa el cuadro anterior, descartar este cuadro para mantener latencia cero
            if (!isDispatching.compareAndSet(false, true)) {
                imageProxy.close()
                return
            }
            val rotation = imageProxy.imageInfo.rotationDegrees
            val rawBmp = imageProxy.toBitmap()
            val uprightBmp = if (rotation != 0) {
                val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
                val rotated = Bitmap.createBitmap(rawBmp, 0, 0, rawBmp.width, rawBmp.height, matrix, true)
                if (rotated !== rawBmp) rawBmp.recycle()
                rotated
            } else {
                rawBmp
            }

            val frameWidth = uprightBmp.width
            val frameHeight = uprightBmp.height

            // Si el disco de 45 cm ya está calibrado, ejecutamos tracking óptico directo de alta velocidad (30+ FPS)
            if (VBTAnalyzer.calibratedPlateCenter != null && (VBTAnalyzer.calibratedPlateRadius ?: 0f) > 8f) {
                imageProxy.close()
                mainHandler.post {
                    try {
                        onPoseDetected(null, uprightBmp, frameWidth, frameHeight)
                    } finally {
                        isDispatching.set(false)
                    }
                }
                return
            }

            val mediaImage = imageProxy.image
            if (mediaImage != null) {
                val image = InputImage.fromMediaImage(mediaImage, rotation)
                poseDetector.process(image)
                    .addOnSuccessListener { pose ->
                        mainHandler.post {
                            try {
                                onPoseDetected(pose, uprightBmp, frameWidth, frameHeight)
                            } finally {
                                isDispatching.set(false)
                            }
                        }
                    }
                    .addOnFailureListener { e ->
                        e.printStackTrace()
                        isDispatching.set(false)
                    }
                    .addOnCompleteListener {
                        imageProxy.close()
                    }
            } else {
                imageProxy.close()
                mainHandler.post {
                    try {
                        onPoseDetected(null, uprightBmp, frameWidth, frameHeight)
                    } finally {
                        isDispatching.set(false)
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
            isDispatching.set(false)
            imageProxy.close()
        }
    }
}
