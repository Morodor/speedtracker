package com.speedtracker.presentation.camera

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.widget.Toast
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.google.mlkit.vision.pose.Pose
import com.speedtracker.core.ml.KinoveaBarbellTracker
import com.speedtracker.core.ml.OlympicPlateAutoDetector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.speedtracker.core.update.AppReleaseInfo
import com.speedtracker.core.update.AppUpdateManager
import com.speedtracker.core.update.UpdateCheckResult
import com.speedtracker.presentation.components.AppUpdateDialog
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Recording
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.CameraController
import androidx.camera.view.PreviewView
import androidx.camera.view.video.AudioConfig
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.google.mlkit.vision.pose.PoseLandmark
import com.speedtracker.core.audio.SpeedAudioCoach
import com.speedtracker.core.audio.VoiceCoachProfile
import com.speedtracker.core.export.VideoFrameTrackingPoint
import com.speedtracker.core.export.VideoOverlayExporter
import com.speedtracker.core.math.*
import com.speedtracker.core.ml.PoseAnalyzer
import com.speedtracker.data.UserRepository
import com.speedtracker.domain.model.Session
import com.speedtracker.presentation.components.ExportReportDataDialog
import com.speedtracker.presentation.video.KinoveaCircleReticleCanvas
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CameraScreen(
    userRepository: UserRepository,
    isQuickMode: Boolean = false,
    onCloseClick: () -> Unit,
    onNavigateToVideoAnalysis: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentView = androidx.compose.ui.platform.LocalView.current

    // Mantener pantalla SIEMPRE encendida y sin suspender mientras la cámara en vivo / grabación esté abierta
    DisposableEffect(currentView) {
        val prevKeepScreenOn = currentView.keepScreenOn
        currentView.keepScreenOn = true
        var ctx: Context? = context
        var hostActivity: android.app.Activity? = null
        while (ctx != null) {
            if (ctx is android.app.Activity) {
                hostActivity = ctx
                break
            }
            ctx = (ctx as? android.content.ContextWrapper)?.baseContext
        }
        hostActivity?.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        onDispose {
            currentView.keepScreenOn = prevKeepScreenOn
            hostActivity?.window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    val audioCoach = remember { SpeedAudioCoach(context) }
    DisposableEffect(Unit) {
        onDispose {
            audioCoach.shutdown()
        }
    }

    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED
        )
    }
    var hasAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        hasPermission = result[Manifest.permission.CAMERA] ?: (
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
        hasAudioPermission = result[Manifest.permission.RECORD_AUDIO] ?: (
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        )
    }

    LaunchedEffect(Unit) {
        if (!hasPermission || !hasAudioPermission) {
            permissionsLauncher.launch(
                arrayOf(
                    Manifest.permission.CAMERA,
                    Manifest.permission.RECORD_AUDIO
                )
            )
        }
        VBTAnalyzer.reset()
    }

    var vbtVelocityResult by remember { mutableStateOf<Double?>(null) }
    var isAthleteInFrame by remember { mutableStateOf(false) }

    // Plantillas de Referencia de Encuadre VBT (Opcional)
    var framingGuideType by remember { mutableStateOf(FramingGuideType.FLOOR_BAR) }
    var isFramingGuideVisible by remember { mutableStateOf(false) }

    // Métrica Principal: En Halterofilia la métrica clave es Velocidad Pico (PV)
    val vbtPrimaryMetric = VBTVelocityMetric.PEAK_VELOCITY

    // Dimensiones del frame de la cámara para proyectar el tracker
    var cameraFrameWidth by remember { mutableIntStateOf(0) }
    var cameraFrameHeight by remember { mutableIntStateOf(0) }
    var livePathPoints by remember { mutableStateOf<List<BarPathPoint>>(emptyList()) }

    // Estado de Repeticiones y Umbrales VBT (% Pérdida de Velocidad y Corte Absoluto)
    var repsList by remember { mutableStateOf<List<RepResult>>(emptyList()) }
    var isCutoffAlarmActive by remember { mutableStateOf(false) }
    var cutoffAlertMessage by remember { mutableStateOf("🚨 ¡ALTO! UMBRAL DE FATIGA ALCANZADO") }
    var showThresholdDialog by remember { mutableStateOf(false) }

    // Sistema de Actualización de la App (In-App OTA via GitHub Releases)
    var availableAppUpdate by remember { mutableStateOf<AppReleaseInfo?>(null) }
    var isCheckingUpdates by remember { mutableStateOf(false) }
    var showRepoEditDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val updateRes = AppUpdateManager.checkForUpdate(context)
        if (updateRes is UpdateCheckResult.UpdateAvailable) {
            availableAppUpdate = updateRes.release
        }
    }

    // Control por % de Pérdida de Velocidad (Fatiga VBT Intraserie)
    var isLossThresholdEnabled by remember { mutableStateOf(true) } // Activo por defecto en 20%
    var targetLossPercent by remember { mutableDoubleStateOf(20.0) } // 10%, 15%, 20%, 30%

    // Control adicional por Velocidad Mínima Absoluta (m/s)
    var minVelocityThreshold by remember { mutableDoubleStateOf(0.60) }
    var isMinVelocityEnabled by remember { mutableStateOf(false) }

    // ── RETÍCULA TÁCTIL PARA CALIBRAR EL DISCO (45 CM) ──
    var circleCenterScreen by remember { mutableStateOf<Offset?>(null) }
    var circleRadiusPx by remember { mutableFloatStateOf(85f) }
    var isPlateCalibrated by remember { mutableStateOf(false) }
    var isCalibratingPlate by remember { mutableStateOf(true) } // Visible al inicio para ubicar el disco

    var showOneRMDialog by remember { mutableStateOf(false) }
    var showVoiceCoachDialog by remember { mutableStateOf(false) }
    var selectedVoiceProfile by remember { mutableStateOf(audioCoach.currentProfile) }
    var currentSetLoadKg by remember { mutableStateOf("70") }
    var showLiveTutorialDialog by remember {
        mutableStateOf(com.speedtracker.data.AppSubscriptionManager.shouldShowLiveCameraTutorial(context))
    }
    var dontShowTutorialAgain by remember { mutableStateOf(false) }

    // Grabación de Series en Vivo (CameraX VideoCapture)
    var isRecording by remember { mutableStateOf(false) }
    var activeRecording by remember { mutableStateOf<Recording?>(null) }
    var recordingDurationSeconds by remember { mutableIntStateOf(0) }
    var recordingStartTimestampMs by remember { mutableLongStateOf(0L) }
    val liveRecordedTrackingPoints = remember { mutableListOf<VideoFrameTrackingPoint>() }
    var isExportingVideo by remember { mutableStateOf(false) }
    var exportProgress by remember { mutableFloatStateOf(0f) }
    val coroutineScope = rememberCoroutineScope()
    var lastRecordedVideoUri by remember { mutableStateOf<Uri?>(null) }
    var showPostRecordDialog by remember { mutableStateOf(false) }
    var showExportDataDialog by remember { mutableStateOf(false) }
    var generatedLivePdfFile by remember { mutableStateOf<File?>(null) }
    var generatedLiveVideoFile by remember { mutableStateOf<File?>(null) }
    var showExportResultDialog by remember { mutableStateOf(false) }
    var showLiveVideoPlayer by remember { mutableStateOf(false) }
    var showLivePdfViewer by remember { mutableStateOf(false) }
    var liveExportSummaryText by remember { mutableStateOf("") }

    LaunchedEffect(isRecording) {
        if (isRecording) {
            currentView.keepScreenOn = true
            var ctx: Context? = context
            while (ctx != null) {
                val act = ctx as? android.app.Activity
                if (act != null) {
                    act.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    break
                }
                ctx = (ctx as? android.content.ContextWrapper)?.baseContext
            }
            recordingDurationSeconds = 0
            while (isRecording) {
                delay(1000)
                recordingDurationSeconds++
            }
        }
    }

    val activeUser = remember { userRepository.getActiveUser() }

    // Sincronización de parámetros con VBTAnalyzer
    LaunchedEffect(isLossThresholdEnabled, targetLossPercent, isMinVelocityEnabled, minVelocityThreshold) {
        VBTAnalyzer.exerciseType = VBTExerciseType.FLOOR_PULL
        VBTAnalyzer.primaryMetric = vbtPrimaryMetric
        VBTAnalyzer.cutoffVelocityMps = if (isMinVelocityEnabled) minVelocityThreshold else null
        VBTAnalyzer.cutoffLossPercent = if (isLossThresholdEnabled) targetLossPercent else null

        VBTAnalyzer.onRepCompleted = { rep ->
            repsList = VBTAnalyzer.currentSetReps.toList()
            val velForVoice = if (audioCoach.speakPeakVelocity) rep.peakVelocity else rep.meanVelocity
            if (rep.isCutoffReached) {
                isCutoffAlarmActive = true
                cutoffAlertMessage = if (isLossThresholdEnabled && rep.velocityLossPercent >= targetLossPercent) {
                    "🚨 ¡LÍMITE ALCANZADO! Pérdida del ${rep.velocityLossPercent.toInt()}% (Objetivo: ${targetLossPercent.toInt()}%)"
                } else {
                    "🚨 ¡ALTO! VELOCIDAD MÍNIMA ALCANZADA (${String.format(Locale.US, "%.2f", minVelocityThreshold)} m/s)"
                }
                audioCoach.speakRepFeedback(
                    velocity = velForVoice,
                    lossPercent = rep.velocityLossPercent,
                    isCutoffReached = true,
                    targetLossPercent = if (isLossThresholdEnabled) targetLossPercent else null
                )
            } else {
                audioCoach.speakRepFeedback(
                    velocity = velForVoice,
                    lossPercent = rep.velocityLossPercent,
                    isCutoffReached = false
                )
            }
        }
    }

    // ── MOTOR UNIFICADO DE TRACKING ÓPTICO EN VIVO (Kinovea ZNCC + Pose Fallback) & SIMULADOR CON VIDEO DE GALERÍA ──
    val liveBarbellTracker = remember { KinoveaBarbellTracker() }
    var needsTrackerReinit by remember { mutableStateOf(true) }

    // Estados de diagnóstico en tiempo real para observar qué ocurre al instante
    var liveTrackerConfidence by remember { mutableFloatStateOf(1.0f) }
    var liveProcessingMs by remember { mutableDoubleStateOf(0.0) }
    var livePhaseLabel by remember { mutableStateOf("EN REPOSO") }
    var liveInstantRomCm by remember { mutableDoubleStateOf(0.0) }

    // Estados del Simulador en Vivo con Video de Galería
    var simulatedVideoUri by remember { mutableStateOf<Uri?>(null) }
    var simulatedFrameBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var latestLiveBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var latestLivePose by remember { mutableStateOf<Pose?>(null) }
    var isDetectingLivePlate by remember { mutableStateOf(false) }
    var isUsingFrontCamera by remember { mutableStateOf(false) }
    var isSimulationPlaying by remember { mutableStateOf(false) }
    var simulationCurrentTimeMs by remember { mutableLongStateOf(0L) }
    var simulationDurationMs by remember { mutableLongStateOf(0L) }
    var simulationSpeedFactor by remember { mutableFloatStateOf(1.0f) } // 1.0x tiempo real o 0.5x cámara lenta

    // Función auxiliar para calibrar disco de 45 cm
    fun applyPlateCalibration(boxW: Float, boxH: Float) {
        val center = circleCenterScreen ?: Offset(boxW / 2f, boxH * 0.62f)
        val effScreenX = if (isUsingFrontCamera && simulatedVideoUri == null) (boxW - center.x) else center.x
        if (cameraFrameWidth > 0 && cameraFrameHeight > 0) {
            val scale = maxOf(boxW / cameraFrameWidth.toFloat(), boxH / cameraFrameHeight.toFloat())
            val offX = (boxW - cameraFrameWidth * scale) / 2f
            val offY = (boxH - cameraFrameHeight * scale) / 2f
            val frameX = (effScreenX - offX) / scale
            val frameY = (center.y - offY) / scale
            val frameR = circleRadiusPx / scale
            VBTAnalyzer.setCalibratedPlate(Offset(frameX, frameY), frameR)
        } else {
            VBTAnalyzer.setCalibratedPlate(Offset(effScreenX, center.y), circleRadiusPx)
        }
        livePathPoints = emptyList()
        isPlateCalibrated = true
        needsTrackerReinit = true
    }

    fun runAutoDetectLivePlate(boxW: Float, boxH: Float) {
        if (isDetectingLivePlate || boxW <= 0f || boxH <= 0f) return
        val sourceBmp = latestLiveBitmap ?: simulatedFrameBitmap
        if (sourceBmp == null || sourceBmp.isRecycled) {
            Toast.makeText(context, "Esperando imagen de cámara...", Toast.LENGTH_SHORT).show()
            return
        }
        val bmpCopy = try {
            sourceBmp.copy(Bitmap.Config.ARGB_8888, false)
        } catch (_: Exception) {
            null
        } ?: return
        val poseSnapshot = latestLivePose
        coroutineScope.launch {
            isDetectingLivePlate = true
            try {
                val detected = withContext(Dispatchers.IO) {
                    com.speedtracker.core.ml.OlympicPlateAutoDetector.detect(bmpCopy, poseSnapshot)
                }
                if (detected != null) {
                    val fW = bmpCopy.width.toFloat().coerceAtLeast(1f)
                    val fH = bmpCopy.height.toFloat().coerceAtLeast(1f)
                    val scale = maxOf(boxW / fW, boxH / fH)
                    val offX = (boxW - fW * scale) / 2f
                    val offY = (boxH - fH * scale) / 2f
                    val rawScreenX = detected.center.x * scale + offX
                    val mirScreenX = if (isUsingFrontCamera && simulatedVideoUri == null) (boxW - rawScreenX) else rawScreenX
                    val screenX = mirScreenX.coerceIn(40f, (boxW - 40f).coerceAtLeast(40f))
                    val screenY = (detected.center.y * scale + offY).coerceIn(40f, (boxH - 40f).coerceAtLeast(40f))
                    val screenR = (detected.radiusPx * scale).coerceIn(22f, 220f)
                    circleCenterScreen = Offset(screenX, screenY)
                    circleRadiusPx = screenR
                    applyPlateCalibration(boxW, boxH)
                    Toast.makeText(context, "Disco detectado automáticamente ⚡", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, "No se detectó el disco. Ajusta el círculo manualmente.", Toast.LENGTH_SHORT).show()
                }
            } catch (_: Exception) {
                Toast.makeText(context, "No se pudo auto-detectar el disco.", Toast.LENGTH_SHORT).show()
            } finally {
                if (!bmpCopy.isRecycled) bmpCopy.recycle()
                isDetectingLivePlate = false
            }
        }
    }

    // Procesador unificado de cada fotograma en tiempo real (usado tanto por la Cámara Real como por el Simulador de Galería)
    fun processLiveFrame(
        pose: Pose?,
        frameBitmap: Bitmap?,
        frameWidth: Int,
        frameHeight: Int,
        timestampMs: Long
    ) {
        // Pausar medición y voz mientras el usuario lee el tutorial, exporta, configura o revisa el informe/video
        if (showLiveTutorialDialog || showPostRecordDialog || showExportDataDialog || isExportingVideo || showExportResultDialog || showLiveVideoPlayer || showLivePdfViewer || showOneRMDialog || showVoiceCoachDialog || showThresholdDialog) {
            return
        }
        cameraFrameWidth = frameWidth
        cameraFrameHeight = frameHeight
        if (frameBitmap != null) latestLiveBitmap = frameBitmap
        if (pose != null) latestLivePose = pose

        val tStartNs = System.nanoTime()
        var velocity: Double? = null

        val calCenter = VBTAnalyzer.calibratedPlateCenter
        val calRadius = VBTAnalyzer.calibratedPlateRadius ?: 0f

        if (frameBitmap != null && calCenter != null && calRadius > 8f) {
            isAthleteInFrame = true
            if (isCalibratingPlate && !isRecording && !isSimulationPlaying) {
                // Mientras el usuario ajusta el círculo sobre el disco, mantener listo para inicializar
                needsTrackerReinit = true
                velocity = 0.0
            } else {
                if (!liveBarbellTracker.isInitialized || needsTrackerReinit) {
                    liveBarbellTracker.initialize(frameBitmap, calCenter, calRadius)
                    needsTrackerReinit = false
                    VBTAnalyzer.anchorCurrentBarAt(liveBarbellTracker.currentCenter, timestampMs)
                    velocity = 0.0
                } else {
                    val prevX = VBTAnalyzer.currentBarX
                    val prevY = VBTAnalyzer.currentBarY
                    val barPos = liveBarbellTracker.trackFrame(frameBitmap)
                    liveTrackerConfidence = liveBarbellTracker.lastConfidence

                    // Si el tracker re-enganchó el disco en el corredor vertical tras un tirón muy rápido u oclusión,
                    // anclamos sin calcular un salto falso de velocidad en ese único fotograma.
                    if (liveBarbellTracker.didReacquireOnLastFrame) {
                        VBTAnalyzer.anchorCurrentBarAt(barPos, timestampMs)
                        velocity = 0.0
                    } else if (liveTrackerConfidence < 0.34f) {
                        // Oclusión real frente a la cámara: congelar lectura y reiniciar referencia temporal
                        if (prevX != null && prevY != null) {
                            VBTAnalyzer.anchorCurrentBarAt(Offset(prevX, prevY), timestampMs)
                        }
                        velocity = 0.0
                    } else {
                        val jumpDist = if (prevX != null && prevY != null) {
                            kotlin.math.hypot(barPos.x - prevX, barPos.y - prevY)
                        } else 0f
                        val maxPlausibleJump = (calRadius * 2.2f).coerceAtLeast(100f)
                        if (prevX != null && jumpDist > maxPlausibleJump) {
                            VBTAnalyzer.anchorCurrentBarAt(barPos, timestampMs)
                            velocity = 0.0
                        } else {
                            velocity = VBTAnalyzer.processBarPosition(barPos.x, barPos.y, timestampMs)
                        }
                    }
                }
            }
        } else if (pose != null) {
            val keyLandmark = pose.getPoseLandmark(PoseLandmark.LEFT_WRIST)
                ?: pose.getPoseLandmark(PoseLandmark.RIGHT_WRIST)
            isAthleteInFrame = keyLandmark != null && keyLandmark.inFrameLikelihood > 0.30f
            velocity = VBTAnalyzer.processPose(pose, timestampMs)
        }

        liveProcessingMs = (System.nanoTime() - tStartNs) / 1_000_000.0
        vbtVelocityResult = velocity ?: 0.0

        livePhaseLabel = when {
            VBTAnalyzer.isConcentricActive -> "🟢 CONCÉNTRICA (↑ Tirón)"
            VBTAnalyzer.isEccentricActive -> "🟡 EXCÉNTRICA (↓ Bajada)"
            else -> "⚪ REPOSO / BLOQUEO"
        }

        val curY = VBTAnalyzer.currentBarY
        val baseY = VBTAnalyzer.lowestInflectionY ?: VBTAnalyzer.originBaselineY
        liveInstantRomCm = if (curY != null && baseY != null) {
            ((baseY - curY).coerceAtLeast(0f) * VBTAnalyzer.pxToMetersRatio * 100.0)
        } else 0.0

        livePathPoints = if (VBTAnalyzer.isConcentricActive || VBTAnalyzer.isEccentricActive || VBTAnalyzer.currentRepPath.isNotEmpty()) {
            VBTAnalyzer.currentRepPath.toList()
        } else {
            VBTAnalyzer.lastCompletedRepPath.toList()
        }

        if (isRecording && VBTAnalyzer.currentBarX != null && VBTAnalyzer.currentBarY != null) {
            val relTimeMs = System.currentTimeMillis() - recordingStartTimestampMs
            liveRecordedTrackingPoints.add(
                VideoFrameTrackingPoint(
                    timestampMs = relTimeMs,
                    x = VBTAnalyzer.currentBarX!!,
                    y = VBTAnalyzer.currentBarY!!,
                    velocityMps = velocity ?: 0.0,
                    isConcentric = VBTAnalyzer.isConcentricActive,
                    isEccentric = VBTAnalyzer.isEccentricActive,
                    currentMeanVelocity = VBTAnalyzer.currentMeanVelocity,
                    currentPeakVelocity = VBTAnalyzer.currentPeakVelocity
                )
            )
        }
    }

    val simulationVideoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            simulatedVideoUri = uri
            isSimulationPlaying = false
            simulationCurrentTimeMs = 0L
            vbtVelocityResult = null
            isCutoffAlarmActive = false
            VBTAnalyzer.reset()
            repsList = emptyList()
            livePathPoints = emptyList()
            needsTrackerReinit = true
            isCalibratingPlate = true
        }
    }

    val cameraAnalysisExecutor = remember { java.util.concurrent.Executors.newSingleThreadExecutor() }

    val cameraController = remember {
        androidx.camera.view.LifecycleCameraController(context).apply {
            cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
            setEnabledUseCases(
                CameraController.IMAGE_ANALYSIS or
                CameraController.IMAGE_CAPTURE or
                CameraController.VIDEO_CAPTURE
            )
            setImageAnalysisAnalyzer(
                cameraAnalysisExecutor,
                PoseAnalyzer { pose, frameBitmap, frameWidth, frameHeight ->
                    if (simulatedVideoUri == null) {
                        processLiveFrame(
                            pose = pose,
                            frameBitmap = frameBitmap,
                            frameWidth = frameWidth,
                            frameHeight = frameHeight,
                            timestampMs = System.currentTimeMillis()
                        )
                    }
                }
            )
        }
    }

    fun switchCameraFacing() {
        try {
            val nextFront = !isUsingFrontCamera
            val nextSelector = if (nextFront) {
                CameraSelector.DEFAULT_FRONT_CAMERA
            } else {
                CameraSelector.DEFAULT_BACK_CAMERA
            }
            if (cameraController.hasCamera(nextSelector)) {
                cameraController.cameraSelector = nextSelector
                isUsingFrontCamera = nextFront
                needsTrackerReinit = true
                Toast.makeText(
                    context,
                    if (nextFront) "Cámara Frontal activada" else "Cámara Trasera activada",
                    Toast.LENGTH_SHORT
                ).show()
            } else {
                Toast.makeText(context, "Cámara no disponible en este dispositivo", Toast.LENGTH_SHORT).show()
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    DisposableEffect(hasPermission) {
        if (hasPermission) {
            cameraController.bindToLifecycle(lifecycleOwner)
        }
        onDispose {
            cameraController.unbind()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            cameraAnalysisExecutor.shutdownNow()
        }
    }

    @android.annotation.SuppressLint("MissingPermission")
    fun toggleRecording(boxW: Float = 0f, boxH: Float = 0f) {
        if (isRecording) {
            activeRecording?.stop()
            activeRecording = null
            isRecording = false
        } else {
            if (boxW > 0 && boxH > 0 && !isPlateCalibrated) {
                applyPlateCalibration(boxW, boxH)
            }
            isCalibratingPlate = false

            val videoDir = File(context.cacheDir, "videos").apply { mkdirs() }
            val videoFile = File(videoDir, "serie_${System.currentTimeMillis()}.mp4")
            val outputOptions = FileOutputOptions.Builder(videoFile).build()
            val canRecordMic = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            hasAudioPermission = canRecordMic
            val audioConfig = if (canRecordMic) AudioConfig.create(true) else AudioConfig.AUDIO_DISABLED

            liveRecordedTrackingPoints.clear()

            try {
                activeRecording = cameraController.startRecording(
                    outputOptions,
                    audioConfig,
                    ContextCompat.getMainExecutor(context)
                ) { recordEvent ->
                    when (recordEvent) {
                        is VideoRecordEvent.Start -> {
                            recordingStartTimestampMs = System.currentTimeMillis()
                            liveRecordedTrackingPoints.clear()
                            isRecording = true
                        }
                        is VideoRecordEvent.Finalize -> {
                            isRecording = false
                            audioCoach.stopSpeaking()
                            if (!recordEvent.hasError()) {
                                lastRecordedVideoUri = Uri.fromFile(videoFile)
                                showPostRecordDialog = true
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        val screenBoxW = constraints.maxWidth.toFloat()
        val screenBoxH = constraints.maxHeight.toFloat()

        // 1. Al cargar un video de galería para el Simulador en Vivo, extraer el primer frame y auto-detectar el disco de 45 cm
        LaunchedEffect(simulatedVideoUri, screenBoxW, screenBoxH) {
            val uri = simulatedVideoUri ?: return@LaunchedEffect
            if (screenBoxW <= 0f || screenBoxH <= 0f) return@LaunchedEffect
            withContext(Dispatchers.IO) {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, uri)
                    val durStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    val durMs = durStr?.toLongOrNull() ?: 5000L
                    val firstBmp = retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST)
                        ?: retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)

                    if (firstBmp != null) {
                        val softFirst = firstBmp.copy(Bitmap.Config.ARGB_8888, false)
                        val detected = OlympicPlateAutoDetector.detect(softFirst, null)
                        withContext(Dispatchers.Main) {
                            simulationDurationMs = durMs
                            simulatedFrameBitmap = softFirst
                            cameraFrameWidth = softFirst.width
                            cameraFrameHeight = softFirst.height

                            val scale = maxOf(screenBoxW / softFirst.width.toFloat(), screenBoxH / softFirst.height.toFloat())
                            val offX = (screenBoxW - softFirst.width * scale) / 2f
                            val offY = (screenBoxH - softFirst.height * scale) / 2f

                            if (detected.radiusPx > 12f) {
                                circleCenterScreen = Offset(
                                    detected.center.x * scale + offX,
                                    detected.center.y * scale + offY
                                )
                                circleRadiusPx = (detected.radiusPx * scale).coerceIn(24f, 220f)
                            } else {
                                circleCenterScreen = Offset(screenBoxW / 2f, screenBoxH * 0.62f)
                            }
                            applyPlateCalibration(screenBoxW, screenBoxH)
                        }
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                } finally {
                    try { retriever.release() } catch (e: Exception) {}
                }
            }
        }

        // 2. Bucle de Simulación en Tiempo Real: alimenta cada cuadro del video al motor en vivo
        LaunchedEffect(simulatedVideoUri, isSimulationPlaying, simulationSpeedFactor) {
            val uri = simulatedVideoUri ?: return@LaunchedEffect
            if (!isSimulationPlaying) return@LaunchedEffect

            withContext(Dispatchers.IO) {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, uri)
                    val totalDur = simulationDurationMs.coerceAtLeast(500L)
                    if (simulationCurrentTimeMs >= totalDur - 40L) {
                        simulationCurrentTimeMs = 0L
                        withContext(Dispatchers.Main) {
                            VBTAnalyzer.resetSet()
                            repsList = emptyList()
                            livePathPoints = emptyList()
                            needsTrackerReinit = true
                        }
                    }

                    val stepMs = 42L
                    while (isSimulationPlaying && simulatedVideoUri == uri && simulationCurrentTimeMs <= totalDur) {
                        val tLoopStart = System.currentTimeMillis()
                        val rawFrame = retriever.getFrameAtTime(
                            simulationCurrentTimeMs * 1000L,
                            MediaMetadataRetriever.OPTION_CLOSEST
                        ) ?: retriever.getFrameAtTime(
                            simulationCurrentTimeMs * 1000L,
                            MediaMetadataRetriever.OPTION_CLOSEST_SYNC
                        )

                        if (rawFrame != null) {
                            val softFrame = rawFrame.copy(Bitmap.Config.ARGB_8888, false)
                            val curSimTs = simulationCurrentTimeMs
                            withContext(Dispatchers.Main) {
                                simulatedFrameBitmap = softFrame
                                processLiveFrame(
                                    pose = null,
                                    frameBitmap = softFrame,
                                    frameWidth = softFrame.width,
                                    frameHeight = softFrame.height,
                                    timestampMs = curSimTs
                                )
                            }
                        }

                        simulationCurrentTimeMs += stepMs
                        val targetFrameDelay = (stepMs / simulationSpeedFactor).toLong().coerceAtLeast(16L)
                        val elapsed = System.currentTimeMillis() - tLoopStart
                        val remainingDelay = (targetFrameDelay - elapsed).coerceAtLeast(4L)
                        delay(remainingDelay)
                    }

                    if (simulationCurrentTimeMs > totalDur) {
                        withContext(Dispatchers.Main) {
                            isSimulationPlaying = false
                        }
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                    withContext(Dispatchers.Main) {
                        isSimulationPlaying = false
                    }
                } finally {
                    try { retriever.release() } catch (e: Exception) {}
                }
            }
        }

        if (simulatedVideoUri != null) {
            // ── VISTA DEL SIMULADOR EN VIVO CON VIDEO DE GALERÍA (Escala FILL_CENTER idéntica a PreviewView) ──
            val simBmp = simulatedFrameBitmap
            if (simBmp != null) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val bW = simBmp.width.toFloat().coerceAtLeast(1f)
                    val bH = simBmp.height.toFloat().coerceAtLeast(1f)
                    val scale = maxOf(size.width / bW, size.height / bH)
                    val drawW = (bW * scale).roundToInt()
                    val drawH = (bH * scale).roundToInt()
                    val offX = ((size.width - drawW) / 2f).roundToInt()
                    val offY = ((size.height - drawH) / 2f).roundToInt()

                    drawImage(
                        image = simBmp.asImageBitmap(),
                        srcOffset = IntOffset.Zero,
                        srcSize = IntSize(simBmp.width, simBmp.height),
                        dstOffset = IntOffset(offX, offY),
                        dstSize = IntSize(drawW, drawH)
                    )
                }
            }

            BarPathLiveOverlay(
                frameWidth = cameraFrameWidth,
                frameHeight = cameraFrameHeight,
                barX = VBTAnalyzer.currentBarX,
                barY = VBTAnalyzer.currentBarY,
                originBaselineY = VBTAnalyzer.lowestInflectionY ?: VBTAnalyzer.originBaselineY,
                lowestInflectionY = VBTAnalyzer.lowestInflectionY,
                exerciseType = VBTExerciseType.FLOOR_PULL,
                velocity = vbtVelocityResult ?: 0.0,
                trajectoryPoints = livePathPoints,
                isConcentric = VBTAnalyzer.isConcentricActive,
                isEccentric = VBTAnalyzer.isEccentricActive,
                isMirrored = isUsingFrontCamera && simulatedVideoUri == null
            )

            if (isCalibratingPlate && !isSimulationPlaying) {
                val activeCenter = circleCenterScreen ?: Offset(screenBoxW / 2f, screenBoxH * 0.62f)
                KinoveaCircleReticleCanvas(
                    center = activeCenter,
                    radius = circleRadiusPx,
                    onCenterChange = {
                        circleCenterScreen = it
                        applyPlateCalibration(screenBoxW, screenBoxH)
                    },
                    onRadiusChange = {
                        circleRadiusPx = it
                        applyPlateCalibration(screenBoxW, screenBoxH)
                    }
                )
            }
        } else if (hasPermission) {
            AndroidView(
                factory = { ctx ->
                    PreviewView(ctx).apply {
                        keepScreenOn = true
                        scaleType = PreviewView.ScaleType.FILL_CENTER
                        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                        controller = cameraController
                    }
                },
                modifier = Modifier.fillMaxSize()
            )

            // Guía de alineación opcional
            FramingGuideOverlay(
                selectedType = framingGuideType,
                isVisible = isFramingGuideVisible,
                onTypeSelected = { framingGuideType = it },
                onToggleVisibility = { isFramingGuideVisible = !isFramingGuideVisible }
            )

            // Tracker en Vivo de la Barra, Disco Calibrado y Línea de Trayectoria (Bar Path)
            BarPathLiveOverlay(
                frameWidth = cameraFrameWidth,
                frameHeight = cameraFrameHeight,
                barX = VBTAnalyzer.currentBarX,
                barY = VBTAnalyzer.currentBarY,
                originBaselineY = VBTAnalyzer.lowestInflectionY ?: VBTAnalyzer.originBaselineY,
                lowestInflectionY = VBTAnalyzer.lowestInflectionY,
                exerciseType = VBTExerciseType.FLOOR_PULL,
                velocity = vbtVelocityResult ?: 0.0,
                trajectoryPoints = livePathPoints,
                isConcentric = VBTAnalyzer.isConcentricActive,
                isEccentric = VBTAnalyzer.isEccentricActive,
                isMirrored = isUsingFrontCamera && simulatedVideoUri == null
            )

            // ── RETÍCULA TÁCTIL PARA CALIBRAR EL DISCO EN VIVO (OPCIÓN A) ──
            if (isCalibratingPlate && !isRecording) {
                val activeCenter = circleCenterScreen ?: Offset(screenBoxW / 2f, screenBoxH * 0.62f)

                KinoveaCircleReticleCanvas(
                    center = activeCenter,
                    radius = circleRadiusPx,
                    onCenterChange = {
                        circleCenterScreen = it
                        applyPlateCalibration(screenBoxW, screenBoxH)
                    },
                    onRadiusChange = {
                        circleRadiusPx = it
                        applyPlateCalibration(screenBoxW, screenBoxH)
                    }
                )
            }
        } else {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Se requiere permiso de cámara para continuar.", color = Color.White)
            }
        }

        // Panel Superior Limpio y Despejado (1 sola fila con separación amplia, sin cajas que tapen el video)
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 1. Botón Cerrar (Izquierda)
                IconButton(
                    onClick = onCloseClick,
                    modifier = Modifier
                        .size(34.dp)
                        .background(Color(0x990D1219), CircleShape)
                ) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = "Cerrar",
                        tint = Color.White,
                        modifier = Modifier.size(17.dp)
                    )
                }

                // 2. Grupo Central con tamaño fijo idéntico en todo estado (sin saltos al calibrar o cambiar voz)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        onClick = { isCalibratingPlate = !isCalibratingPlate },
                        modifier = Modifier
                            .width(114.dp)
                            .height(32.dp),
                        color = if (isCalibratingPlate) Color(0x3300FFCC) else Color(0xCC0D1219),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(
                            1.dp,
                            if (isCalibratingPlate) Color(0xFF00FFCC) else Color(0xFF00FFCC).copy(alpha = 0.55f)
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Text("🎯", fontSize = 10.5.sp)
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (isCalibratingPlate) "Ajustar Disco" else if (isPlateCalibrated) "Disco 45cm ✓" else "Calibrar",
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF00FFCC),
                                fontSize = 10.5.sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                        }
                    }

                    Surface(
                        onClick = { showVoiceCoachDialog = true },
                        modifier = Modifier
                            .width(82.dp)
                            .height(32.dp),
                        color = Color(0xCC0D1219),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, Color(0xFFFF9800).copy(alpha = 0.75f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Text(selectedVoiceProfile.emoji, fontSize = 10.5.sp)
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = selectedVoiceProfile.displayName.split(" ").first(),
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFFFFB74D),
                                maxLines = 1,
                                softWrap = false,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // 3. Acciones Derecha con separación clara: [🔄 Girar Cámara], [-20%] y [1RM]
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Botón para alternar entre Cámara Trasera y Cámara Frontal en cualquier modo de cámara
                    Surface(
                        onClick = { switchCameraFacing() },
                        color = if (isUsingFrontCamera) Color(0xFF00E5FF).copy(alpha = 0.28f) else Color(0x990D1219),
                        shape = CircleShape,
                        modifier = Modifier.size(34.dp),
                        border = BorderStroke(
                            1.dp,
                            if (isUsingFrontCamera) Color(0xFF00E5FF) else Color(0xFF00E5FF).copy(alpha = 0.65f)
                        )
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.Cameraswitch,
                                contentDescription = "Cambiar cámara frontal/trasera",
                                tint = if (isUsingFrontCamera) Color(0xFF00E5FF) else Color.White,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }

                    Surface(
                        onClick = { showThresholdDialog = true },
                        color = if (isLossThresholdEnabled || isMinVelocityEnabled) Color(0xFF00FFCC).copy(alpha = 0.20f) else Color(0x990D1219),
                        shape = CircleShape,
                        modifier = Modifier.size(34.dp),
                        border = BorderStroke(1.dp, Color(0xFF00FFCC).copy(alpha = 0.5f))
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (isLossThresholdEnabled) {
                                Text(
                                    "-${targetLossPercent.toInt()}%",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Black,
                                    color = Color(0xFF00FFCC)
                                )
                            } else {
                                Icon(
                                    Icons.Default.Settings,
                                    contentDescription = "Umbral",
                                    tint = if (isMinVelocityEnabled) Color(0xFF00FFCC) else Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }

                    Surface(
                        onClick = { showOneRMDialog = true },
                        color = Color(0x990D1219),
                        shape = CircleShape,
                        modifier = Modifier.size(34.dp),
                        border = BorderStroke(1.dp, Color(0xFFFF4081).copy(alpha = 0.65f))
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text("1RM", fontSize = 9.5.sp, fontWeight = FontWeight.Black, color = Color(0xFFFF4081))
                        }
                    }
                }
            }

            // Alerta visual de fatiga / umbral (Cutoff)
            if (isCutoffAlarmActive) {
                Spacer(modifier = Modifier.height(6.dp))
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    color = Color(0xEEFF1744),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            cutoffAlertMessage,
                            color = Color.White,
                            fontWeight = FontWeight.Black,
                            style = MaterialTheme.typography.bodySmall
                        )
                        TextButton(onClick = { isCutoffAlarmActive = false }) {
                            Text("OK", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        // ── PANEL INFERIOR UNIFICADO: OCUPA EL MISMO ESPACIO PARA CALIBRACIÓN O TELEMETRÍA/SIMULACIÓN ──
        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp)
                .navigationBarsPadding(),
            color = Color(0xD90D1219),
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.2.dp, if (isCalibratingPlate && !isRecording) Color(0xFF00FFCC) else Color(0xFF263342))
        ) {
            if (isCalibratingPlate && !isRecording) {
                // ── MODO 1: AJUSTE Y CALIBRACIÓN DE DISCO EN EL MISMO DOCK INFERIOR ──
                val mmPerPx = if (circleRadiusPx > 0) 450.0 / (circleRadiusPx * 2f) else 0.0
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("🎯", fontSize = 15.sp)
                            Column {
                                Text(
                                    "Calibración de Disco (45 cm)",
                                    color = Color(0xFF00FFCC),
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    "Escala: ${String.format(Locale.US, "%.2f", mmPerPx)} mm/px",
                                    color = Color.LightGray,
                                    fontSize = 11.sp
                                )
                            }
                        }

                        IconButton(
                            onClick = { isCalibratingPlate = false },
                            modifier = Modifier
                                .size(28.dp)
                                .background(Color(0xFF202834), CircleShape)
                        ) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "Cerrar",
                                tint = Color.LightGray,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }

                    // Controles de Tamaño de Círculo [-] [Slider] [+]
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilledTonalIconButton(
                            onClick = {
                                circleRadiusPx = (circleRadiusPx - 4f).coerceAtLeast(20f)
                                applyPlateCalibration(screenBoxW, screenBoxH)
                            },
                            modifier = Modifier.size(32.dp),
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = Color(0xFF202834),
                                contentColor = Color.White
                            )
                        ) {
                            Text("-", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        }

                        Slider(
                            value = circleRadiusPx.coerceIn(20f, 220f),
                            onValueChange = {
                                circleRadiusPx = it
                                applyPlateCalibration(screenBoxW, screenBoxH)
                            },
                            valueRange = 20f..220f,
                            modifier = Modifier.weight(1f),
                            colors = SliderDefaults.colors(
                                thumbColor = Color(0xFF00FFCC),
                                activeTrackColor = Color(0xFF00FFCC)
                            )
                        )

                        FilledTonalIconButton(
                            onClick = {
                                circleRadiusPx = (circleRadiusPx + 4f).coerceAtMost(220f)
                                applyPlateCalibration(screenBoxW, screenBoxH)
                            },
                            modifier = Modifier.size(32.dp),
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = Color(0xFF202834),
                                contentColor = Color(0xFF00FFCC)
                            )
                        ) {
                            Text("+", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    // Fila de 2 botones: Fijar | Detección Automática
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                applyPlateCalibration(screenBoxW, screenBoxH)
                                isCalibratingPlate = false
                                if (simulatedVideoUri != null) {
                                    isSimulationPlaying = true
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF00FFCC),
                                contentColor = Color.Black
                            ),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(38.dp)
                        ) {
                            Text(
                                text = if (simulatedVideoUri != null) "▶ Fijar e Iniciar" else "Fijar ✓",
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.5.sp,
                                maxLines = 1
                            )
                        }

                        OutlinedButton(
                            onClick = { runAutoDetectLivePlate(screenBoxW, screenBoxH) },
                            enabled = !isDetectingLivePlate,
                            border = BorderStroke(1.dp, Color(0xFF00FFCC)),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = Color(0xFF15202B),
                                contentColor = Color(0xFF00FFCC)
                            ),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(38.dp)
                        ) {
                            Text(
                                text = if (isDetectingLivePlate) "Detectando..." else "Detección Automática",
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.5.sp,
                                maxLines = 1
                            )
                        }
                    }
                }
            } else {
                // ── MODO 2: TELEMETRÍA EN VIVO Y CONTROLES INTEGRADOS (Sin tapar la pantalla) ──
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    // Micro-cintillo de estado instantáneo en 1 sola línea integrada
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = livePhaseLabel,
                            color = when {
                                VBTAnalyzer.isConcentricActive -> Color(0xFF00FFCC)
                                VBTAnalyzer.isEccentricActive -> Color(0xFFFFD600)
                                else -> Color(0xFF94A3B8)
                            },
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = String.format(
                                Locale.US,
                                "Inst: %.2f m/s • ROM: %.0f cm • Disco: %d%%",
                                vbtVelocityResult ?: 0.0,
                                liveInstantRomCm,
                                (liveTrackerConfidence * 100).roundToInt().coerceIn(0, 100)
                            ),
                            color = Color(0xFF94A3B8),
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    // Fila Principal: Velocidad Pico (PV) + Velocidad Media (VMP) y Repeticiones
                    val displayPeak = VBTAnalyzer.currentPeakVelocity.takeIf { it > 0.05 } ?: (vbtVelocityResult ?: 0.0)
                    val displayMean = VBTAnalyzer.currentMeanVelocity

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                text = String.format(Locale.US, "%.2f", displayPeak),
                                color = Color(0xFF00FFCC),
                                fontSize = 31.sp,
                                fontWeight = FontWeight.Black,
                                lineHeight = 33.sp
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Column(modifier = Modifier.padding(bottom = 2.dp)) {
                                Text("m/s", color = Color(0xFF00FFCC), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                Surface(
                                    color = Color(0xFF00FFCC).copy(alpha = 0.18f),
                                    shape = RoundedCornerShape(4.dp)
                                ) {
                                    Text(
                                        "PICO (PV)",
                                        color = Color(0xFF00FFCC),
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                    )
                                }
                            }
                        }

                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                "VMP: ${String.format(Locale.US, "%.2f", displayMean)} m/s",
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                "Reps en serie: ${repsList.size}",
                                color = Color.LightGray,
                                fontSize = 11.sp
                            )
                        }
                    }

                    // Chips horizontales compactos de repeticiones realizadas con % de Fatiga
                    if (repsList.isNotEmpty()) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            items(repsList) { rep ->
                                Surface(
                                    color = if (rep.isCutoffReached) Color(0xCCFF1744) else Color(0xFF18202A),
                                    shape = RoundedCornerShape(6.dp),
                                    border = BorderStroke(0.8.dp, if (rep.isCutoffReached) Color(0xFFFF1744) else Color(0xFF2C394A))
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("R${rep.repNumber}:", color = Color.Gray, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                        Text(
                                            "${String.format(Locale.US, "%.2f", rep.peakVelocity)} m/s",
                                            color = if (rep.isCutoffReached) Color.White else Color(0xFF00FFCC),
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 11.sp
                                        )
                                        val bestRepNum = repsList.maxByOrNull {
                                            if (vbtPrimaryMetric == VBTVelocityMetric.MEAN_VELOCITY) it.meanVelocity else it.peakVelocity
                                        }?.repNumber
                                        val isBestRef = rep.repNumber == bestRepNum
                                        val lossVal = rep.velocityLossPercent.roundToInt()
                                        if (isBestRef) {
                                            Text(
                                                text = "★ Ref",
                                                color = Color(0xFF00FFCC),
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 10.sp
                                            )
                                        } else {
                                            Text(
                                                text = if (lossVal > 0) "-$lossVal%" else "0%",
                                                color = when {
                                                    rep.isCutoffReached -> Color.Yellow
                                                    lossVal >= 15 -> Color(0xFFFF9800)
                                                    else -> Color(0xFF81C784)
                                                },
                                                fontWeight = FontWeight.Black,
                                                fontSize = 10.5.sp
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Fila Inferior de Acciones bien distribuidas (nunca se salen de pantalla)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // 1. Botón Nueva / Reiniciar
                        OutlinedButton(
                            onClick = {
                                vbtVelocityResult = null
                                isCutoffAlarmActive = false
                                VBTAnalyzer.resetSet()
                                repsList = emptyList()
                                livePathPoints = emptyList()
                                needsTrackerReinit = true
                                if (simulatedVideoUri != null) {
                                    simulationCurrentTimeMs = 0L
                                    isSimulationPlaying = true
                                }
                            },
                            modifier = Modifier.height(36.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.LightGray),
                            border = BorderStroke(1.dp, Color(0xFF334050))
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (simulatedVideoUri != null) "Reiniciar" else "Nueva", fontSize = 11.sp)
                        }

                        // 2. Botón Principal Central (Simular/Pausar o REC)
                        if (simulatedVideoUri != null) {
                            Button(
                                onClick = {
                                    if (!isPlateCalibrated) {
                                        applyPlateCalibration(screenBoxW, screenBoxH)
                                    }
                                    isCalibratingPlate = false
                                    isSimulationPlaying = !isSimulationPlaying
                                },
                                modifier = Modifier.weight(1f).height(36.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isSimulationPlaying) Color(0xFFFF9100) else Color(0xFF00E5FF),
                                    contentColor = Color.Black
                                ),
                                shape = RoundedCornerShape(18.dp)
                            ) {
                                Text(
                                    text = if (isSimulationPlaying)
                                        String.format(Locale.US, "⏸ %.1fs / %.1fs", simulationCurrentTimeMs / 1000.0, simulationDurationMs / 1000.0)
                                    else
                                        "▶ Simular",
                                    fontWeight = FontWeight.Black,
                                    fontSize = 11.sp,
                                    maxLines = 1
                                )
                            }

                            // 3. Selector de Velocidad 1.0x / 0.5x
                            OutlinedButton(
                                onClick = {
                                    simulationSpeedFactor = if (simulationSpeedFactor == 1.0f) 0.5f else 1.0f
                                },
                                modifier = Modifier.height(36.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF38BDF8)),
                                border = BorderStroke(1.dp, Color(0xFF38BDF8).copy(alpha = 0.6f))
                            ) {
                                Text(
                                    text = if (simulationSpeedFactor == 1.0f) "1.0x" else "0.5x",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp
                                )
                            }

                            // 4. Elegir Otro Video
                            OutlinedButton(
                                onClick = {
                                    isSimulationPlaying = false
                                    simulationVideoPicker.launch("video/*")
                                },
                                modifier = Modifier.height(36.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.LightGray),
                                border = BorderStroke(1.dp, Color(0xFF334050))
                            ) {
                                Text("📂", fontSize = 11.sp)
                            }
                        } else {
                            Spacer(modifier = Modifier.weight(0.2f))
                            Button(
                                onClick = { toggleRecording(screenBoxW, screenBoxH) },
                                modifier = Modifier.weight(1f).height(38.dp),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isRecording) Color(0xFFFF1744) else Color(0xFFD32F2F),
                                    contentColor = Color.White
                                ),
                                shape = RoundedCornerShape(19.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .background(if (isRecording) Color.White else Color.Red, if (isRecording) RoundedCornerShape(2.dp) else CircleShape)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (isRecording)
                                        String.format(Locale.US, "%02d:%02d", recordingDurationSeconds / 60, recordingDurationSeconds % 60)
                                    else
                                        "REC",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp
                                )
                            }
                            Spacer(modifier = Modifier.weight(0.2f))
                        }

                        // Botón Guardar Serie (disponible siempre que haya repeticiones medidas en vivo)
                        if (repsList.isNotEmpty()) {
                            Button(
                                onClick = {
                                    val targetUser = userRepository.getActiveUser() ?: userRepository.getUsers().firstOrNull()
                                    if (targetUser != null) {
                                        val bestRep = repsList.maxByOrNull { it.peakVelocity }
                                        val res = bestRep?.peakVelocity ?: (vbtVelocityResult ?: 0.0)
                                        val meanVel = bestRep?.meanVelocity
                                        val deviation = VBTAnalyzer.getHorizontalDeviationMeters() * 100.0
                                        val loadVal = currentSetLoadKg.toDoubleOrNull() ?: 70.0
                                        val estWatts = loadVal * 9.81 * res

                                        userRepository.saveSession(
                                            Session(
                                                id = UUID.randomUUID().toString(),
                                                userId = targetUser.id,
                                                activityType = "VBT (En Vivo)",
                                                result = res,
                                                timestamp = System.currentTimeMillis(),
                                                horizontalDeviationCm = deviation,
                                                meanVelocity = meanVel,
                                                loadKg = loadVal,
                                                vmpVelocity = meanVel,
                                                powerWatts = estWatts,
                                                powerWattsPerKg = if (targetUser.bodyWeightKg > 0) estWatts / targetUser.bodyWeightKg else null
                                            )
                                        )
                                        Toast.makeText(
                                            context,
                                            "Serie guardada en el historial de ${targetUser.name}",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    } else {
                                        Toast.makeText(
                                            context,
                                            "Crea primero un atleta en la pestaña Atletas para guardar",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                },
                                modifier = Modifier.height(36.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00FFCC), contentColor = Color.Black),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text("Guardar", fontWeight = FontWeight.Bold, fontSize = 11.5.sp)
                            }
                        } else {
                            Spacer(modifier = Modifier.width(65.dp))
                        }
                    }
                }
            }
        }

        // Diálogo de Control de Fatiga y Umbrales VBT (% Pérdida de Velocidad y Velocidad Mínima)
        if (showThresholdDialog) {
            AlertDialog(
                onDismissRequest = { showThresholdDialog = false },
                containerColor = Color(0xFF12161D),
                titleContentColor = Color.White,
                textContentColor = Color.White,
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("⚡", fontSize = 18.sp)
                        Text("Control de Fatiga VBT", fontWeight = FontWeight.Bold, color = Color.White)
                    }
                },
                text = {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            "Optimiza la serie deteniéndote antes del fallo neuromuscular cuando caiga la velocidad respecto a la 1.ª repetición o la mejor marca.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFCBD5E1)
                        )

                        // 1. Control por % de Pérdida de Velocidad (Fatiga Intraserie)
                        Surface(
                            color = Color(0xFF1B232D),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, if (isLossThresholdEnabled) Color(0xFF00FFCC) else Color(0xFF2A3644))
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            "Pérdida de Velocidad (% Fatiga)",
                                            color = Color.White,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp
                                        )
                                        Text(
                                            if (isLossThresholdEnabled) "Alcanzar -${targetLossPercent.toInt()}% detiene la serie" else "Desactivado",
                                            color = if (isLossThresholdEnabled) Color(0xFF00FFCC) else Color.Gray,
                                            fontSize = 11.sp
                                        )
                                    }
                                    Switch(
                                        checked = isLossThresholdEnabled,
                                        onCheckedChange = { isLossThresholdEnabled = it },
                                        colors = SwitchDefaults.colors(
                                            checkedThumbColor = Color.Black,
                                            checkedTrackColor = Color(0xFF00FFCC)
                                        )
                                    )
                                }

                                if (isLossThresholdEnabled) {
                                    // Presets científicos recomendados
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        listOf(
                                            10.0 to "10%\nFuerza",
                                            15.0 to "15%\nÓptimo",
                                            20.0 to "20%\nEstán.",
                                            30.0 to "30%\nMáx"
                                        ).forEach { (pct, label) ->
                                            val isSel = targetLossPercent == pct
                                            Surface(
                                                onClick = { targetLossPercent = pct },
                                                shape = RoundedCornerShape(8.dp),
                                                color = if (isSel) Color(0xFF00FFCC) else Color(0xFF26323F),
                                                modifier = Modifier.weight(1f).height(42.dp)
                                            ) {
                                                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 2.dp)) {
                                                    Text(
                                                        label,
                                                        fontSize = 10.sp,
                                                        lineHeight = 12.sp,
                                                        maxLines = 2,
                                                        textAlign = TextAlign.Center,
                                                        fontWeight = FontWeight.Bold,
                                                        color = if (isSel) Color.Black else Color.LightGray
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    // Slider para ajuste fino
                                    Text(
                                        "Límite permitido: -${targetLossPercent.toInt()}%",
                                        color = Color(0xFF00FFCC),
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 12.sp
                                    )

                                    Slider(
                                        value = targetLossPercent.toFloat(),
                                        onValueChange = { targetLossPercent = it.toDouble().roundToInt().toDouble() },
                                        valueRange = 5f..40f,
                                        steps = 34,
                                        colors = SliderDefaults.colors(
                                            thumbColor = Color(0xFF00FFCC),
                                            activeTrackColor = Color(0xFF00FFCC)
                                        )
                                    )
                                }
                            }
                        }

                        // 2. Corte adicional por Velocidad Mínima Absoluta (m/s)
                        Surface(
                            color = Color(0xFF1B232D),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, if (isMinVelocityEnabled) Color(0xFF00E5FF) else Color(0xFF2A3644))
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            "Corte por Velocidad Mínima",
                                            color = Color.White,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp
                                        )
                                        Text(
                                            if (isMinVelocityEnabled) "Detener si cae de ${String.format(Locale.US, "%.2f", minVelocityThreshold)} m/s" else "Desactivado",
                                            color = if (isMinVelocityEnabled) Color(0xFF00E5FF) else Color.Gray,
                                            fontSize = 11.sp
                                        )
                                    }
                                    Switch(
                                        checked = isMinVelocityEnabled,
                                        onCheckedChange = { isMinVelocityEnabled = it },
                                        colors = SwitchDefaults.colors(
                                            checkedThumbColor = Color.Black,
                                            checkedTrackColor = Color(0xFF00E5FF)
                                        )
                                    )
                                }

                                if (isMinVelocityEnabled) {
                                    Text(
                                        "Velocidad mínima: ${String.format(Locale.US, "%.2f", minVelocityThreshold)} m/s",
                                        color = Color(0xFF00E5FF),
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 12.sp
                                    )

                                    Slider(
                                        value = minVelocityThreshold.toFloat(),
                                        onValueChange = { minVelocityThreshold = it.toDouble() },
                                        valueRange = 0.30f..1.50f,
                                        steps = 23,
                                        colors = SliderDefaults.colors(
                                            thumbColor = Color(0xFF00E5FF),
                                            activeTrackColor = Color(0xFF00E5FF)
                                        )
                                    )
                                }
                            }
                        }

                        // 3. Sistema de Auto-Actualización (GitHub Releases)
                        Surface(
                            color = Color(0xFF1B232D),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, Color(0xFF2A3644))
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            "Actualización de la App",
                                            color = Color.White,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp
                                        )
                                        Text(
                                            "Versión actual: v${AppUpdateManager.getAppVersionName(context)}",
                                            color = Color(0xFF00FFCC),
                                            fontSize = 11.sp
                                        )
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.clickable { showRepoEditDialog = true }
                                        ) {
                                            Text(
                                                "GitHub: ${AppUpdateManager.getRepoOwner(context)}/${AppUpdateManager.getRepoName(context)}",
                                                color = Color(0xFF64748B),
                                                fontSize = 9.5.sp
                                            )
                                            Spacer(modifier = Modifier.width(3.dp))
                                            Icon(
                                                imageVector = Icons.Default.Edit,
                                                contentDescription = "Editar repositorio",
                                                tint = Color(0xFF64748B),
                                                modifier = Modifier.size(11.dp)
                                            )
                                        }
                                    }

                                    Button(
                                        onClick = {
                                            coroutineScope.launch {
                                                isCheckingUpdates = true
                                                val res = AppUpdateManager.checkForUpdate(context)
                                                isCheckingUpdates = false
                                                when (res) {
                                                    is UpdateCheckResult.UpdateAvailable -> {
                                                        availableAppUpdate = res.release
                                                        showThresholdDialog = false
                                                    }
                                                    is UpdateCheckResult.UpToDate -> {
                                                        Toast.makeText(context, "¡Tienes la última versión instalada (v${AppUpdateManager.getAppVersionName(context)})!", Toast.LENGTH_SHORT).show()
                                                    }
                                                    is UpdateCheckResult.Error -> {
                                                        Toast.makeText(context, res.message, Toast.LENGTH_LONG).show()
                                                    }
                                                }
                                            }
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00FFCC), contentColor = Color.Black),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                        enabled = !isCheckingUpdates
                                    ) {
                                        if (isCheckingUpdates) {
                                            CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Color.Black, strokeWidth = 2.dp)
                                        } else {
                                            Icon(Icons.Default.CloudSync, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Buscar", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = { showThresholdDialog = false },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00FFCC), contentColor = Color.Black)
                    ) {
                        Text("Guardar Configuración", fontWeight = FontWeight.Bold)
                    }
                }
            )
        }

        // Diálogo y Calculador de 1RM por Perfil Carga-Velocidad
        if (showOneRMDialog) {
            OneRMCalculatorDialog(
                currentBestVelocity = repsList.maxOfOrNull { it.peakVelocity } ?: (vbtVelocityResult ?: 0.0),
                currentBestMeanVelocity = repsList.map { it.meanVelocity }.average().takeIf { !it.isNaN() } ?: (vbtVelocityResult ?: 0.0),
                currentLoadKg = currentSetLoadKg.toDoubleOrNull() ?: 70.0,
                onDismiss = { showOneRMDialog = false },
                onApplyLoad = { newLoad ->
                    currentSetLoadKg = newLoad.toInt().toString()
                    showOneRMDialog = false
                }
            )
        }

        // Tutorial inicial breve para Grabación en Vivo (con opción "No mostrar más")
        if (showLiveTutorialDialog) {
            androidx.compose.ui.window.Dialog(
                onDismissRequest = {
                    com.speedtracker.data.AppSubscriptionManager.setHideLiveCameraTutorial(context, dontShowTutorialAgain)
                    showLiveTutorialDialog = false
                },
                properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth(0.92f)
                        .wrapContentHeight(),
                    shape = RoundedCornerShape(18.dp),
                    color = Color(0xFF12161D),
                    border = BorderStroke(1.2.dp, Color(0xFF00FFCC).copy(alpha = 0.55f))
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("⚡", fontSize = 20.sp)
                            Text(
                                text = "Guía Rápida • Grabación en Vivo",
                                color = Color(0xFF00FFCC),
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                "1. Vista Lateral de 45 cm" to "Ubica el teléfono de costado apuntando al disco olímpico estándar (45 cm) con toda la trayectoria visible.",
                                "2. Calibrar / Fijar" to "Ajusta el círculo verde al borde del disco o presiona Detección Automática y luego toca Fijar ✓.",
                                "3. Voz, -20% y 1RM" to "Elige la voz (Hombre / Mujer / Silencio) que cantará cada repetición y el umbral de pérdida de velocidad.",
                                "4. Grabar (REC)" to "La pantalla permanecerá siempre encendida. Al detener, genera tu Video con trayectoria + audio e Informe PDF."
                            ).forEach { (stepTitle, stepDesc) ->
                                Surface(
                                    color = Color(0xFF1A222D),
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, Color(0xFF283444)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = stepTitle,
                                            color = Color(0xFF00FFCC),
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.sp
                                        )
                                        Text(
                                            text = stepDesc,
                                            color = Color(0xFFCBD5E1),
                                            fontSize = 11.sp,
                                            lineHeight = 14.5.sp
                                        )
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { dontShowTutorialAgain = !dontShowTutorialAgain }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = dontShowTutorialAgain,
                                onCheckedChange = { dontShowTutorialAgain = it },
                                colors = CheckboxDefaults.colors(
                                    checkedColor = Color(0xFF00FFCC),
                                    uncheckedColor = Color(0xFF94A3B8),
                                    checkmarkColor = Color.Black
                                )
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "No mostrar más",
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }

                        Button(
                            onClick = {
                                com.speedtracker.data.AppSubscriptionManager.setHideLiveCameraTutorial(context, dontShowTutorialAgain)
                                showLiveTutorialDialog = false
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF00FFCC),
                                contentColor = Color.Black
                            ),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(44.dp)
                        ) {
                            Text("¡Entendido, empezar!", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                    }
                }
            }
        }

        // Diálogo Selector de Voces de Anime + Coach Olímpico + Personalización de Frases
        if (showVoiceCoachDialog) {
            VoiceCoachCustomizationDialog(
                audioCoach = audioCoach,
                currentProfile = selectedVoiceProfile,
                onProfileSelected = { newProfile ->
                    selectedVoiceProfile = newProfile
                    audioCoach.currentProfile = newProfile
                },
                onDismiss = { showVoiceCoachDialog = false }
            )
        }

        // Diálogo de Auto-Actualización de la App
        if (availableAppUpdate != null) {
            AppUpdateDialog(
                release = availableAppUpdate!!,
                onDismiss = { availableAppUpdate = null }
            )
        }

        // Diálogo para Configurar Repositorio de GitHub
        if (showRepoEditDialog) {
            var ownerInput by remember { mutableStateOf(AppUpdateManager.getRepoOwner(context)) }
            var repoInput by remember { mutableStateOf(AppUpdateManager.getRepoName(context)) }

            AlertDialog(
                onDismissRequest = { showRepoEditDialog = false },
                containerColor = Color(0xFF12161D),
                titleContentColor = Color.White,
                textContentColor = Color.White,
                title = { Text("Configurar Repositorio de GitHub", color = Color(0xFF00FFCC), fontWeight = FontWeight.Bold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "Indica el usuario/organización y el nombre del repositorio donde subes los releases de la app:",
                            color = Color.White,
                            fontSize = 12.sp
                        )
                        OutlinedTextField(
                            value = ownerInput,
                            onValueChange = { ownerInput = it },
                            label = { Text("Usuario / Organización (ej: bayron)") },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = Color(0xFF00FFCC),
                                focusedLabelColor = Color(0xFF00FFCC),
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            )
                        )
                        OutlinedTextField(
                            value = repoInput,
                            onValueChange = { repoInput = it },
                            label = { Text("Nombre del Repositorio (ej: SpeedTracker)") },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = Color(0xFF00FFCC),
                                focusedLabelColor = Color(0xFF00FFCC),
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            )
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            AppUpdateManager.setRepoInfo(context, ownerInput, repoInput)
                            showRepoEditDialog = false
                            Toast.makeText(context, "Repositorio guardado: $ownerInput/$repoInput", Toast.LENGTH_SHORT).show()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00FFCC), contentColor = Color.Black)
                    ) {
                        Text("Guardar", fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showRepoEditDialog = false }) {
                        Text("Cancelar", color = Color.Gray)
                    }
                }
            )
        }

        // Diálogo Posterior a la Grabación: Exportar o Analizar Cuadro a Cuadro
        if (showPostRecordDialog && lastRecordedVideoUri != null) {
            AlertDialog(
                onDismissRequest = { showPostRecordDialog = false },
                containerColor = Color(0xFF12161D),
                titleContentColor = Color.White,
                textContentColor = Color.White,
                title = {
                    Text("¡Serie Grabada con Éxito!", fontWeight = FontWeight.Bold, color = Color(0xFF00FFCC))
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "Video guardado (${recordingDurationSeconds} s). ¿Qué deseas hacer con la serie?",
                            color = Color.LightGray,
                            style = MaterialTheme.typography.bodyMedium
                        )

                        if (repsList.isNotEmpty()) {
                            val best = repsList.maxByOrNull { it.peakVelocity }
                            Surface(
                                color = Color(0xFF1E1E1E),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text("Resumen de la Serie:", fontWeight = FontWeight.Bold, color = Color(0xFF00FFCC), style = MaterialTheme.typography.labelSmall)
                                    Text("• Repeticiones: ${repsList.size}", color = Color.White, style = MaterialTheme.typography.bodySmall)
                                    Text("• Mejor PV (Pico): ${String.format(Locale.US, "%.2f", best?.peakVelocity ?: 0.0)} m/s", color = Color(0xFF00FFCC), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                                    Text("• Mejor MV (Media): ${String.format(Locale.US, "%.2f", best?.meanVelocity ?: 0.0)} m/s", color = Color.White, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }

                        Button(
                            onClick = {
                                showPostRecordDialog = false
                                onNavigateToVideoAnalysis?.invoke(lastRecordedVideoUri.toString())
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00FFCC), contentColor = Color.Black)
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("✂️ Recortar, Calibrar y Analizar Cuadro a Cuadro", fontWeight = FontWeight.Bold)
                        }

                        OutlinedButton(
                            onClick = {
                                showPostRecordDialog = false
                                showExportDataDialog = true
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Share, contentDescription = null, tint = Color.White)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Exportar y Compartir Video con Telemetría", color = Color.White)
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showPostRecordDialog = false }) {
                        Text("Cerrar", color = Color.LightGray)
                    }
                }
            )
        }

        // Diálogo para solicitar datos del informe antes de exportar el video y PDF robusto
        if (showExportDataDialog && lastRecordedVideoUri != null) {
            ExportReportDataDialog(
                initialAthleteName = activeUser?.name ?: "",
                initialLoadKg = currentSetLoadKg.toDoubleOrNull() ?: 70.0,
                initialExerciseName = "Arranque (Snatch)",
                availableAthletes = remember { userRepository.getUsers() },
                onDismiss = { showExportDataDialog = false },
                onConfirmExport = { _, _, _ -> },
                onConfirmExportComplex = { athleteName, loadKg, exerciseName, exerciseSequenceNames ->
                    showExportDataDialog = false
                    audioCoach.stopSpeaking()
                    coroutineScope.launch {
                        isExportingVideo = true
                        exportProgress = 0f
                        try {
                            val savedVideosDir = File(context.filesDir, "saved_videos").apply { mkdirs() }
                            val sanitizedAthlete = athleteName.replace(" ", "_").replace(Regex("[^a-zA-Z0-9_]"), "")
                            val outputFile = File(savedVideosDir, "Video_${sanitizedAthlete}_${System.currentTimeMillis()}.mp4")
                            val best = repsList.maxByOrNull { it.peakVelocity }
                            val bestPeak = (best?.peakVelocity ?: 0.0).coerceAtLeast(
                                liveRecordedTrackingPoints.maxOfOrNull { it.velocityMps } ?: 0.0
                            )
                            val bestMean = (best?.meanVelocity ?: (bestPeak * 0.72))
                            val vmpVel = (bestMean * 1.06).coerceAtMost(bestPeak)
                            val firstExName = exerciseSequenceNames.firstOrNull() ?: exerciseName
                            val exModel = VBTExerciseModel.values().find {
                                it.displayName.equals(firstExName, ignoreCase = true) ||
                                    it.shortName.equals(firstExName, ignoreCase = true)
                            } ?: VBTExerciseModel.SNATCH_FLOOR

                            val metricSummary = "$exerciseName • ${loadKg.toInt()} kg • VP: ${String.format(Locale.US, "%.2f", bestPeak)} m/s"

                            val finalVideoFile = VideoOverlayExporter.exportVideoWithOverlay(
                                context = context,
                                inputUri = lastRecordedVideoUri!!,
                                outputFile = outputFile,
                                mode = "VBT",
                                trackingPoints = liveRecordedTrackingPoints.toList(),
                                exerciseName = exerciseName,
                                athleteName = athleteName,
                                bestMetricSummary = metricSummary,
                                originBaselineY = VBTAnalyzer.lowestInflectionY ?: VBTAnalyzer.originBaselineY,
                                lowestInflectionY = VBTAnalyzer.lowestInflectionY,
                                calibratedPlateRadius = VBTAnalyzer.calibratedPlateRadius,
                                sourceFrameWidth = cameraFrameWidth,
                                sourceFrameHeight = cameraFrameHeight,
                                fadingTrailDurationMs = 1800L,
                                onProgress = { p -> exportProgress = p }
                            )

                            val targetUser = userRepository.getUsers().find { it.name.equals(athleteName, ignoreCase = true) }
                                ?: userRepository.saveUser(athleteName, 75.0)
                            val bodyW = targetUser.bodyWeightKg.takeIf { it > 20.0 } ?: 75.0
                            val est1RM = exModel.estimateOneRM(loadKg, bestPeak, vmpVel)
                            val pct1RM = exModel.calculatePercentOneRM(bestPeak, vmpVel)
                            val peakForce = loadKg * 9.81 * 1.35
                            val peakPower = peakForce * bestPeak
                            val relWatts = peakPower / bodyW
                            val workJ = loadKg * 9.81 * 0.65

                            val pdfFile = if (com.speedtracker.data.AppSubscriptionManager.canGeneratePdf(context)) {
                                try {
                                    val generated = com.speedtracker.core.report.BiomechanicalPdfReportGenerator.generateReport(
                                        context = context,
                                        videoUri = lastRecordedVideoUri!!,
                                        athleteName = targetUser.name,
                                        athleteWeightKg = bodyW,
                                        exerciseName = exerciseName,
                                        exerciseFamily = exModel.family.label,
                                        loadKg = loadKg,
                                        peakVelocity = bestPeak,
                                        meanVelocity = bestMean,
                                        vmpVelocity = vmpVel,
                                        concentricDurationMs = 850L,
                                        timeToPeakMs = 380L,
                                        rfdNPerSec = (peakForce / 0.38).toInt(),
                                        peakPowerWatts = peakPower,
                                        relativeWattsPerKg = relWatts,
                                        peakForceN = peakForce,
                                        workJoules = workJ,
                                        estimatedOneRM = est1RM,
                                        pctOneRM = pct1RM,
                                        horizontalDeviationCm = (VBTAnalyzer.getHorizontalDeviationMeters() * 100.0).takeIf { it > 0.05 },
                                        trackingPoints = liveRecordedTrackingPoints.toList(),
                                        trimStartMs = 0L,
                                        trimEndMs = 0L,
                                        repsList = repsList.toList(),
                                        exerciseSequenceNames = exerciseSequenceNames,
                                        exerciseMvt = exModel.mvt,
                                        isDarkTheme = true,
                                        coachName = com.speedtracker.data.AppSubscriptionManager.getCoachName(context),
                                        isPro = com.speedtracker.data.AppSubscriptionManager.isPro(context),
                                        rotateKeyframesDegrees = if (isUsingFrontCamera && simulatedVideoUri == null) 180 else 0,
                                        sourceFrameWidth = cameraFrameWidth,
                                        sourceFrameHeight = cameraFrameHeight,
                                        calibratedPlateRadius = VBTAnalyzer.calibratedPlateRadius
                                    )
                                    com.speedtracker.data.AppSubscriptionManager.recordPdfGenerated(context)
                                    generated
                                } catch (e: Exception) {
                                    e.printStackTrace()
                                    null
                                }
                            } else null

                            userRepository.saveSession(
                                Session(
                                    id = UUID.randomUUID().toString(),
                                    userId = targetUser.id,
                                    activityType = "VBT ($exerciseName)",
                                    result = bestPeak,
                                    timestamp = System.currentTimeMillis(),
                                    meanVelocity = bestMean,
                                    vmpVelocity = vmpVel,
                                    loadKg = loadKg,
                                    powerWatts = peakPower,
                                    powerWattsPerKg = relWatts,
                                    peakForceN = peakForce,
                                    workJoules = workJ,
                                    estimatedOneRM = est1RM,
                                    pctOneRM = pct1RM,
                                    pdfReportPath = pdfFile?.absolutePath,
                                    videoExportPath = finalVideoFile.absolutePath,
                                    complexSummary = if (exerciseSequenceNames.size > 1) exerciseSequenceNames.joinToString(" + ") else null
                                )
                            )

                            liveExportSummaryText = buildString {
                                append("⚡ VBTLab - Informe de Video VBT\n")
                                append("Atleta: ${targetUser.name}\n")
                                append("Ejercicio: $exerciseName\n")
                                append("Carga en Barra: ${loadKg.toInt()} kg\n")
                                append("Mejor VP (Pico): ${String.format(Locale.US, "%.2f", bestPeak)} m/s\n")
                                append("Mejor VM (Media): ${String.format(Locale.US, "%.2f", bestMean)} m/s\n")
                            }
                            generatedLiveVideoFile = finalVideoFile
                            generatedLivePdfFile = pdfFile
                            showExportResultDialog = true
                        } catch (e: Exception) {
                            e.printStackTrace()
                            android.widget.Toast.makeText(context, "Aviso exportación: ${e.localizedMessage}", android.widget.Toast.LENGTH_LONG).show()
                            shareRecordedVideo(context, lastRecordedVideoUri!!, "VBTLab")
                        } finally {
                            isExportingVideo = false
                        }
                    }
                }
            )
        }

        if (showExportResultDialog) {
            AlertDialog(
                onDismissRequest = { showExportResultDialog = false },
                containerColor = Color(0xFF141B24),
                title = {
                    Text("¡Video e Informe Listos! ⚡", color = Color(0xFF00FFCC), fontWeight = FontWeight.Bold)
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "Se guardaron en el perfil del atleta el video con trayectoria desvanecida, las métricas y el informe PDF.",
                            color = Color(0xFFCBD5E1),
                            fontSize = 13.sp
                        )
                        generatedLiveVideoFile?.takeIf { it.exists() }?.let { vFile ->
                            Button(
                                onClick = { showLiveVideoPlayer = true },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00FFCC), contentColor = Color.Black),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("🎥 Vista Previa", fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(
                                onClick = {
                                    shareVideoAndReport(
                                        context = context,
                                        videoFile = vFile,
                                        pdfFile = generatedLivePdfFile?.takeIf { it.exists() },
                                        summary = liveExportSummaryText
                                    )
                                },
                                border = BorderStroke(1.dp, Color(0xFF00FFCC)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("📤 Exportar Video + Informe VBT Lab", color = Color(0xFF00FFCC), fontWeight = FontWeight.Bold)
                            }
                        }
                        generatedLivePdfFile?.takeIf { it.exists() }?.let {
                            OutlinedButton(
                                onClick = { showLivePdfViewer = true },
                                border = BorderStroke(1.dp, Color(0xFF38BDF8)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("📄 Ver / Compartir Informe Completo PDF", color = Color(0xFF38BDF8), fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showExportResultDialog = false }) {
                        Text("Cerrar", color = Color.LightGray)
                    }
                }
            )
        }

        if (showLiveVideoPlayer) {
            generatedLiveVideoFile?.takeIf { it.exists() }?.let { vFile ->
                com.speedtracker.presentation.history.SavedVideoPlayerDialog(
                    videoFile = vFile,
                    title = "Video Analizado • Trayectoria",
                    onDismiss = { showLiveVideoPlayer = false }
                )
            } ?: run { showLiveVideoPlayer = false }
        }

        if (showLivePdfViewer) {
            generatedLivePdfFile?.takeIf { it.exists() }?.let { pdf ->
                com.speedtracker.presentation.history.SavedPdfReportDialog(
                    pdfFile = pdf,
                    title = "Informe Biomecánico • Medición en Vivo",
                    onDismiss = { showLivePdfViewer = false }
                )
            } ?: run { showLivePdfViewer = false }
        }

        // Overlay de Progreso al Exportar Video con Telemetría
        if (isExportingVideo) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = Color(0xCC000000)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(24.dp)
                    ) {
                        CircularProgressIndicator(
                            progress = exportProgress,
                            color = Color(0xFF00FFCC),
                            modifier = Modifier.size(64.dp)
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            "Exportando Video con Telemetría...",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            "${(exportProgress * 100).toInt()}% completado",
                            color = Color(0xFF00FFCC),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
        }
    }
}

/**
 * Diálogo de Perfil Carga-Velocidad y Estimación del 1RM
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OneRMCalculatorDialog(
    currentBestVelocity: Double,
    currentBestMeanVelocity: Double = currentBestVelocity,
    currentLoadKg: Double,
    onDismiss: () -> Unit,
    onApplyLoad: (Double) -> Unit
) {
    val context = LocalContext.current
    var selectedExercise by remember { mutableStateOf(VBTExerciseModel.SNATCH_FLOOR) }
    var inputLoadText by remember { mutableStateOf(currentLoadKg.toInt().toString()) }
    var showExercisePopup by remember { mutableStateOf(false) }

    val load = inputLoadText.toDoubleOrNull() ?: currentLoadKg
    val activeVelocity = if (selectedExercise.usesPeakVelocity) currentBestVelocity else currentBestMeanVelocity
    val estimated1RM = selectedExercise.estimateOneRM(load, currentBestVelocity, currentBestMeanVelocity)
    val percent1RM = selectedExercise.calculatePercentOneRM(currentBestVelocity, currentBestMeanVelocity)
    val customExerciseName = com.speedtracker.data.ExerciseRepository.getDisplayName(context, selectedExercise)
    val customThreshold = com.speedtracker.data.ExerciseRepository.getMvt(context, selectedExercise)

    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.93f)
                .wrapContentHeight(),
            shape = RoundedCornerShape(18.dp),
            color = Color(0xFF12161D),
            border = BorderStroke(1.2.dp, Color(0xFF00FFCC).copy(alpha = 0.45f))
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    "Calculador 1RM & Perfil VBT",
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF00FFCC),
                    fontSize = 18.sp
                )

                Text(
                    "Estimación científica de 1RM basada en la velocidad de la serie actual:",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFCBD5E1)
                )

                OutlinedTextField(
                    value = inputLoadText,
                    onValueChange = { inputLoadText = it },
                    label = { Text("Carga Levantada en la Serie (kg)") },
                    singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = Color(0xFF00FFCC),
                        unfocusedBorderColor = Color(0xFF334155),
                        focusedLabelColor = Color(0xFF00FFCC),
                        unfocusedLabelColor = Color(0xFF94A3B8),
                        cursorColor = Color(0xFF00FFCC)
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                Text("Ejercicio:", style = MaterialTheme.typography.labelSmall, color = Color(0xFF94A3B8))
                Surface(
                    onClick = { showExercisePopup = true },
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xFF1B232D),
                    border = BorderStroke(1.dp, Color(0xFF00FFCC).copy(alpha = 0.55f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = customExerciseName,
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.5.sp,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 8.dp)
                            )
                            Text(
                                text = "Cambiar ▾",
                                color = Color(0xFF00FFCC),
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                        Text(
                            text = selectedExercise.family.label,
                            color = Color(0xFF00FFCC),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                        Text(
                            text = "Umbral ${selectedExercise.thresholdMetricLabel}: ${String.format(Locale.US, "%.2f", customThreshold)} m/s • ${selectedExercise.formulaDescription}",
                            color = Color(0xFF94A3B8),
                            fontSize = 10.5.sp,
                            maxLines = 1
                        )
                    }
                }

                if (showExercisePopup) {
                    com.speedtracker.presentation.components.ExercisePickerPopupDialog(
                        selectedExercise = selectedExercise,
                        onSelectExercise = { selectedExercise = it },
                        onDismiss = { showExercisePopup = false }
                    )
                }

                Surface(
                    color = Color(0xFF1B232D),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, Color(0xFF00FFCC).copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("1RM Estimado", color = Color(0xFFCBD5E1), style = MaterialTheme.typography.labelMedium)
                        Spacer(modifier = Modifier.height(4.dp))
                        if (activeVelocity > 0.05) {
                            Text(
                                "${estimated1RM.toInt()} kg",
                                color = Color(0xFF00FFCC),
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Black
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            val velTag = if (selectedExercise.usesPeakVelocity) "VP" else "VMP"
                            Text(
                                "Intensidad: ${String.format(Locale.US, "%.1f", percent1RM)}% 1RM ($velTag ${String.format(Locale.US, "%.2f", activeVelocity)} m/s)",
                                color = Color(0xFF00E5FF),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center
                            )
                        } else {
                            Text(
                                "-- kg",
                                color = Color(0xFF00FFCC),
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Black
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                "Completa al menos 1 repetición para calcular tu 1RM",
                                color = Color(0xFF94A3B8),
                                style = MaterialTheme.typography.bodySmall,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .weight(0.38f)
                            .height(44.dp),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, Color(0xFF3B4858))
                    ) {
                        Text("Cerrar", color = Color.LightGray, fontSize = 12.5.sp)
                    }
                    Button(
                        onClick = { onApplyLoad(load) },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00FFCC), contentColor = Color.Black),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(0.62f)
                            .height(44.dp)
                    ) {
                        Text("Usar Esta Carga", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                    }
                }
            }
        }
    }
}

fun shareRecordedVideo(context: Context, videoUri: Uri, summary: String) {
    val shareUri = if (videoUri.scheme == "file") {
        val file = File(videoUri.path ?: "")
        FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
    } else {
        videoUri
    }

    val shareIntent = Intent(Intent.ACTION_SEND).apply {
        type = "video/mp4"
        putExtra(Intent.EXTRA_STREAM, shareUri)
        putExtra(Intent.EXTRA_TEXT, summary)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    context.startActivity(Intent.createChooser(shareIntent, "Compartir Video de la Serie").apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK
    })
}

fun shareVideoAndReport(context: Context, videoFile: File, pdfFile: File?, summary: String) {
    val authority = "${context.packageName}.fileprovider"
    val videoUri = FileProvider.getUriForFile(context, authority, videoFile)

    if (pdfFile != null && pdfFile.exists()) {
        val pdfUri = FileProvider.getUriForFile(context, authority, pdfFile)
        val uris = arrayListOf(videoUri, pdfUri)
        val clip = android.content.ClipData.newUri(context.contentResolver, "Video VBT", videoUri).apply {
            addItem(android.content.ClipData.Item(pdfUri))
        }
        val multiIntent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("video/mp4", "application/pdf"))
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            putExtra(Intent.EXTRA_SUBJECT, "Video + Informe VBT Lab")
            putExtra(Intent.EXTRA_TEXT, summary)
            clipData = clip
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(multiIntent, "Exportar Video + Informe VBT Lab").apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        })
    } else {
        shareRecordedVideo(context, Uri.fromFile(videoFile), summary)
    }
}

@Composable
fun BarPathLiveOverlay(
    frameWidth: Int,
    frameHeight: Int,
    barX: Float?,
    barY: Float?,
    originBaselineY: Float?,
    lowestInflectionY: Float?,
    exerciseType: VBTExerciseType,
    velocity: Double,
    trajectoryPoints: List<BarPathPoint>,
    isConcentric: Boolean,
    isEccentric: Boolean,
    isMirrored: Boolean = false
) {
    if (frameWidth <= 0 || frameHeight <= 0) return

    Canvas(modifier = Modifier.fillMaxSize()) {
        val canvasWidth = size.width
        val canvasHeight = size.height

        val scale = maxOf(canvasWidth / frameWidth.toFloat(), canvasHeight / frameHeight.toFloat())
        val offsetX = (canvasWidth - frameWidth * scale) / 2f
        val offsetY = (canvasHeight - frameHeight * scale) / 2f

        fun mapToScreen(x: Float, y: Float): Offset {
            val dispX = if (isMirrored) (frameWidth.toFloat() - x) else x
            return Offset(dispX * scale + offsetX, y * scale + offsetY)
        }

        // Línea horizontal dinámica de inicio / despegue (Cero universal de salida)
        val dynamicBaselineY = lowestInflectionY ?: originBaselineY
        dynamicBaselineY?.let { origY ->
            val screenOrigY = origY * scale + offsetY
            drawLine(
                color = Color(0x6600FFCC),
                start = Offset(0f, screenOrigY),
                end = Offset(canvasWidth, screenOrigY),
                strokeWidth = 2.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(15f, 15f), 0f)
            )
        }

        // Trayectoria coloreada por velocidad
        if (trajectoryPoints.size > 1) {
            for (i in 0 until trajectoryPoints.size - 1) {
                val p1 = trajectoryPoints[i]
                val p2 = trajectoryPoints[i + 1]

                val s1 = mapToScreen(p1.x, p1.y)
                val s2 = mapToScreen(p2.x, p2.y)

                val color = when {
                    p2.velocity < 0.60 -> Color(0xFF00E5FF)
                    p2.velocity < 1.10 -> Color(0xFF00E676)
                    else -> Color(0xFFFF3D00)
                }

                drawLine(
                    color = color,
                    start = s1,
                    end = s2,
                    strokeWidth = 4.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }

        // Punto o disco actual de la barra
        if (barX != null && barY != null) {
            val screenBar = mapToScreen(barX, barY)
            val trackerColor = when {
                isConcentric -> Color(0xFF00FFCC)
                isEccentric -> Color(0xFFFF9800)
                else -> Color(0xFF00E5FF)
            }

            drawCircle(
                color = trackerColor.copy(alpha = 0.25f),
                radius = 28.dp.toPx(),
                center = screenBar
            )

            drawCircle(
                color = trackerColor,
                radius = 16.dp.toPx(),
                center = screenBar,
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3.dp.toPx())
            )

            drawCircle(
                color = Color.White,
                radius = 5.dp.toPx(),
                center = screenBar
            )
        }
    }
}

@Composable
fun VoiceCoachCustomizationDialog(
    audioCoach: SpeedAudioCoach,
    currentProfile: VoiceCoachProfile,
    onProfileSelected: (VoiceCoachProfile) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var activeProfile by remember { mutableStateOf(currentProfile) }
    var speakPeak by remember { mutableStateOf(audioCoach.speakPeakVelocity) }

    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .wrapContentHeight(),
            shape = RoundedCornerShape(20.dp),
            color = Color(0xFF11161F),
            border = BorderStroke(1.4.dp, Color(0xFFFF9800))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Surface(
                            color = Color(0xFFFF9800).copy(alpha = 0.18f),
                            shape = CircleShape,
                            modifier = Modifier.size(40.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(activeProfile.emoji, fontSize = 20.sp)
                            }
                        }
                        Column {
                            Text(
                                "Voz en Vivo",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp
                            )
                            Text(
                                "Solo lectura de velocidad • ${activeProfile.displayName}",
                                color = Color(0xFFFFB74D),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(34.dp)
                            .background(Color(0xFF1E2634), CircleShape)
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Cerrar", tint = Color.LightGray, modifier = Modifier.size(18.dp))
                    }
                }

                Divider(color = Color(0xFF232E3E), thickness = 1.dp)

                // Selector de métrica dictada (Velocidad Pico vs Media)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "Métrica que dicta la voz:",
                        color = Color(0xFF00FFCC),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(true to "⚡ Pico (PV)", false to "📊 Media (VM)").forEach { (isPeakOpt, label) ->
                            val isSel = speakPeak == isPeakOpt
                            Surface(
                                onClick = {
                                    speakPeak = isPeakOpt
                                    audioCoach.speakPeakVelocity = isPeakOpt
                                },
                                shape = RoundedCornerShape(10.dp),
                                color = if (isSel) Color(0xFF00FFCC).copy(alpha = 0.22f) else Color(0xFF171F2A),
                                border = BorderStroke(1.dp, if (isSel) Color(0xFF00FFCC) else Color(0xFF273344)),
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    modifier = Modifier.padding(vertical = 9.dp, horizontal = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = label,
                                        color = if (isSel) Color(0xFF00FFCC) else Color(0xFFCBD5E1),
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    VoiceCoachProfile.values().forEach { profile ->
                        val isSelected = activeProfile == profile
                        Surface(
                            onClick = {
                                activeProfile = profile
                                onProfileSelected(profile)
                                if (profile != VoiceCoachProfile.MUTED) {
                                    audioCoach.speakPreview(profile, "NORMAL")
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSelected) Color(0xFF261E10) else Color(0xFF171F2A),
                            border = BorderStroke(
                                if (isSelected) 1.6.dp else 1.dp,
                                if (isSelected) Color(0xFFFF9800) else Color(0xFF273344)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(profile.emoji, fontSize = 20.sp)
                                    Column {
                                        Text(
                                            profile.displayName,
                                            color = if (isSelected) Color(0xFFFFB74D) else Color.White,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 14.sp
                                        )
                                        Text(
                                            profile.subtitle,
                                            color = Color(0xFF94A3B8),
                                            fontSize = 11.sp
                                        )
                                    }
                                }

                                if (profile != VoiceCoachProfile.MUTED) {
                                    OutlinedButton(
                                        onClick = {
                                            activeProfile = profile
                                            onProfileSelected(profile)
                                            audioCoach.speakPreview(profile, "NORMAL")
                                        },
                                        modifier = Modifier.height(30.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                        border = BorderStroke(1.dp, Color(0xFF00FFCC).copy(alpha = 0.7f)),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF00FFCC))
                                    ) {
                                        Text("🔊 Probar", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }

                Button(
                    onClick = {
                        onProfileSelected(activeProfile)
                        Toast.makeText(
                            context,
                            "Voz activa: ${activeProfile.displayName}",
                            Toast.LENGTH_SHORT
                        ).show()
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF00FFCC),
                        contentColor = Color.Black
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                ) {
                    Text("Guardar Voz", fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                }
            }
        }
    }
}
