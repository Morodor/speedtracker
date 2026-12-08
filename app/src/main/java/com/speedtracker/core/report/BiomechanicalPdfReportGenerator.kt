package com.speedtracker.core.report

import android.content.Context
import android.content.Intent
import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.core.content.FileProvider
import com.speedtracker.core.export.VideoFrameTrackingPoint
import com.speedtracker.core.math.RepResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.*

object BiomechanicalPdfReportGenerator {

    data class ComplexMovementAdvice(
        val movementName: String,
        val peakVelocity: Double,
        val meanVelocity: Double,
        val lossPercent: Double,
        val recommendation: String
    )

    /**
     * Resuelve el modelo VBT exacto a partir del nombre del ejercicio, diferenciando explícitamente
     * ejercicios de Sentadilla/Fuerza (Ley de Hill) de levantamientos olímpicos (DLP).
     */
    private fun resolveExerciseModel(rawName: String): com.speedtracker.core.math.VBTExerciseModel? {
        val clean = rawName.trim()
        if (clean.isBlank()) return null
        val lower = clean.lowercase(Locale.US)
        val models = com.speedtracker.core.math.VBTExerciseModel.values()

        // 1. Coincidencia exacta por shortName o displayName
        models.firstOrNull {
            it.shortName.equals(clean, ignoreCase = true) ||
                it.displayName.equals(clean, ignoreCase = true)
        }?.let { return it }

        // 2. Priorizar patrones de Sentadilla / Fuerza (VMP / Ley de Hill) para no confundir "Sentadilla de Arranque" con "Arranque"
        if (lower.contains("sentadilla") || lower.contains("squat")) {
            return when {
                lower.contains("arranque") || lower.contains("overhead") ->
                    com.speedtracker.core.math.VBTExerciseModel.OVERHEAD_SQUAT
                lower.contains("frontal") || lower.contains("front") ->
                    com.speedtracker.core.math.VBTExerciseModel.FRONT_SQUAT
                else -> com.speedtracker.core.math.VBTExerciseModel.SQUAT
            }
        }
        if (lower.contains("banca") || lower.contains("bench")) return com.speedtracker.core.math.VBTExerciseModel.BENCH_PRESS
        if (lower.contains("peso muerto") || lower.contains("deadlift")) return com.speedtracker.core.math.VBTExerciseModel.DEADLIFT
        if (lower.contains("militar") || lower.contains("press")) return com.speedtracker.core.math.VBTExerciseModel.OVERHEAD_PRESS

        // 3. Coincidencia parcial segura
        return models.firstOrNull {
            it.displayName.contains(clean, ignoreCase = true) ||
                clean.contains(it.shortName, ignoreCase = true)
        }
    }

    private fun isHillExerciseName(rawName: String): Boolean {
        val model = resolveExerciseModel(rawName)
        if (model != null) {
            return !model.usesPeakVelocity || model.family == com.speedtracker.core.math.VBTExerciseFamily.HILL_TRADITIONAL
        }
        val lower = rawName.lowercase(Locale.US)
        return lower.contains("sentadilla") || lower.contains("squat") ||
            lower.contains("banca") || lower.contains("bench") ||
            lower.contains("peso muerto") || lower.contains("deadlift") ||
            lower.contains("hip thrust") || lower.contains("militar") ||
            lower.contains("sots")
    }

    fun buildComplexMovementAdvices(
        trackingPoints: List<VideoFrameTrackingPoint>,
        peakVelocity: Double,
        repsList: List<RepResult> = emptyList(),
        exerciseSequenceNames: List<String> = emptyList()
    ): List<ComplexMovementAdvice> {
        if (exerciseSequenceNames.size <= 1) return emptyList()
        val baseReps = if (repsList.size > 1) {
            repsList
        } else {
            val detected = detectRepsFromTrackingPoints(trackingPoints)
            if (detected.size > 1) detected else repsList
        }
        val finalReps = if (exerciseSequenceNames.size > 1 && baseReps.size < exerciseSequenceNames.size && trackingPoints.size >= exerciseSequenceNames.size * 2) {
            val nPhases = exerciseSequenceNames.size
            val chunkSize = (trackingPoints.size / nPhases).coerceAtLeast(1)
            val segmented = mutableListOf<RepResult>()
            for (pIdx in 0 until nPhases) {
                val startIdx = pIdx * chunkSize
                val endIdx = if (pIdx == nPhases - 1) trackingPoints.size else ((pIdx + 1) * chunkSize).coerceAtMost(trackingPoints.size)
                val slice = trackingPoints.subList(startIdx, endIdx)
                val pPeak = slice.maxOfOrNull { it.velocityMps }?.takeIf { it > 0.1 } ?: (peakVelocity * (1.0 - pIdx * 0.04))
                val pMean = slice.filter { it.velocityMps > 0.15 }.map { it.velocityMps }.average().takeIf { !it.isNaN() } ?: (pPeak * 0.72)
                segmented.add(
                    RepResult(
                        repNumber = pIdx + 1,
                        peakVelocity = pPeak,
                        meanVelocity = pMean,
                        romMeters = 0.55,
                        isCutoffReached = false,
                        velocityLossPercent = 0.0
                    )
                )
            }
            val bestP = segmented.maxOfOrNull { it.peakVelocity } ?: peakVelocity
            segmented.map { r ->
                val loss = if (bestP > 0) ((bestP - r.peakVelocity) / bestP * 100.0).coerceAtLeast(0.0) else 0.0
                r.copy(velocityLossPercent = loss)
            }
        } else {
            baseReps
        }

        if (finalReps.size <= 1 && exerciseSequenceNames.size <= 1) return emptyList()
        val bestPeak = finalReps.maxOfOrNull { it.peakVelocity } ?: peakVelocity
        val hasDlp = exerciseSequenceNames.any { !isHillExerciseName(it) }
        val hasHill = exerciseSequenceNames.any { isHillExerciseName(it) }
        val isMixedComplex = hasDlp && hasHill

        return finalReps.mapIndexed { idx, r ->
            val rawName = exerciseSequenceNames.getOrNull(idx)?.takeIf { it.isNotBlank() }
                ?: "Movimiento ${idx + 1}"
            val matchedModel = resolveExerciseModel(rawName)
            val isHill = isHillExerciseName(rawName)
            val refMvt = matchedModel?.mvt ?: if (isHill) 0.32 else 1.65
            val estVmp = (r.meanVelocity * 1.05).coerceAtMost(r.peakVelocity)
            val dropPct = if (bestPeak > 0) ((bestPeak - r.peakVelocity) / bestPeak * 100.0).coerceAtLeast(0.0) else 0.0

            val advice = if (isHill) {
                // Evaluación por Ley de Hill (VMP vs umbral 1RM propio del ejercicio de fuerza)
                val mixedNote = if (isMixedComplex) {
                    "La menor velocidad pico frente al levantamiento olímpico previo es esperada por la naturaleza controlada de fuerza (Ley de Hill), no indica fallo técnico ni fatiga excesiva. "
                } else ""
                when {
                    estVmp >= refMvt * 2.2 ->
                        "${mixedNote}VMP excelente (${String.format(Locale.US, "%.2f", estVmp)} m/s vs umbral ${String.format(Locale.US, "%.2f", refMvt)} m/s) en $rawName: gran reserva de fuerza. Mantén control excéntrico firme, profundidad completa y empuje vertical agresivo."
                    estVmp >= refMvt * 1.45 ->
                        "${mixedNote}VMP sólida (${String.format(Locale.US, "%.2f", estVmp)} m/s) en $rawName dentro de la zona óptima de fuerza-velocidad. Cuida la rigidez del core y la alineación del torso en el punto más bajo antes de acelerar hacia arriba."
                    else ->
                        "${mixedNote}VMP cercana al umbral de carga límite (${String.format(Locale.US, "%.2f", estVmp)} m/s vs ${String.format(Locale.US, "%.2f", refMvt)} m/s) en $rawName. Refuerza la estabilidad en la base y respeta 3 min de pausa antes de volver a encadenar."
                }
            } else {
                // Evaluación por DLP (Velocidad Pico vs umbral olímpico propio)
                when {
                    r.peakVelocity < refMvt * 1.05 ->
                        "Velocidad pico (${String.format(Locale.US, "%.2f", r.peakVelocity)} m/s) cercana al umbral técnico DLP (${String.format(Locale.US, "%.2f", refMvt)} m/s) en $rawName. Prioriza completar la triple extensión y reduce 5% la carga si pierdes altura de recepción."
                    !isMixedComplex && dropPct > 18.0 ->
                        "Caída marcada (-${String.format(Locale.US, "%.0f", dropPct)}% vs pico del mismo patrón) en $rawName. Acorta el complex o añade pausa de 2-3 min para sostener la explosividad y la entrada rápida bajo la barra."
                    r.peakVelocity >= refMvt * 1.25 ->
                        "Ejecución balística sobresaliente en $rawName (VP ${String.format(Locale.US, "%.2f", r.peakVelocity)} m/s, +${String.format(Locale.US, "%.2f", r.peakVelocity - refMvt)} m/s sobre umbral DLP). Excelente transferencia de potencia y altura de barra; consolida recepción firme."
                    else ->
                        "Velocidad pico funcional en $rawName (VP ${String.format(Locale.US, "%.2f", r.peakVelocity)} m/s sobre umbral ${String.format(Locale.US, "%.2f", refMvt)} m/s). Enfatiza mantener la barra pegada al cuerpo en el segundo tirón y acelerar hasta el cierre de cadera."
                }
            }

            ComplexMovementAdvice(
                movementName = rawName,
                peakVelocity = r.peakVelocity,
                meanVelocity = r.meanVelocity,
                lossPercent = if (isMixedComplex && isHill) 0.0 else dropPct,
                recommendation = advice
            )
        }
    }

    suspend fun generateReport(
        context: Context,
        videoUri: Uri,
        athleteName: String,
        athleteWeightKg: Double,
        exerciseName: String,
        exerciseFamily: String,
        loadKg: Double,
        peakVelocity: Double,
        meanVelocity: Double,
        vmpVelocity: Double?,
        concentricDurationMs: Long?,
        timeToPeakMs: Long?,
        rfdNPerSec: Int?,
        peakPowerWatts: Double,
        relativeWattsPerKg: Double,
        peakForceN: Double,
        workJoules: Double,
        estimatedOneRM: Double,
        pctOneRM: Double,
        horizontalDeviationCm: Double?,
        trackingPoints: List<VideoFrameTrackingPoint>,
        trimStartMs: Long,
        trimEndMs: Long,
        repsList: List<RepResult> = emptyList(),
        exerciseSequenceNames: List<String> = emptyList(),
        exerciseMvt: Double? = null,
        isDarkTheme: Boolean = true,
        coachName: String = "",
        isPro: Boolean = false,
        rotateKeyframesDegrees: Int = 0,
        sourceFrameWidth: Int? = null,
        sourceFrameHeight: Int? = null,
        calibratedPlateRadius: Float? = null
    ): File = withContext(Dispatchers.IO) {
        val pdfDocument = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(595, 842, 1).create() // A4 estándar
        val page = pdfDocument.startPage(pageInfo)
        val canvas = page.canvas

        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)

        // Resolver lista final de fases ÚNICAMENTE cuando es un Complex (> 1 ejercicio)
        val isComplex = exerciseSequenceNames.size > 1
        val baseReps: List<RepResult> = if (!isComplex) {
            emptyList()
        } else if (repsList.size > 1) {
            repsList
        } else {
            val detected = detectRepsFromTrackingPoints(trackingPoints)
            if (detected.size > 1) detected else repsList
        }

        val finalReps: List<RepResult> = if (isComplex && baseReps.size < exerciseSequenceNames.size) {
            // Segmentar puntos de tracking en las N fases del complex registrado por el usuario
            val nPhases = exerciseSequenceNames.size
            val chunkSize = (trackingPoints.size / nPhases).coerceAtLeast(1)
            val segmented = mutableListOf<RepResult>()
            for (pIdx in 0 until nPhases) {
                val slice = if (trackingPoints.size >= nPhases) {
                    val startIdx = pIdx * chunkSize
                    val endIdx = if (pIdx == nPhases - 1) trackingPoints.size else ((pIdx + 1) * chunkSize).coerceAtMost(trackingPoints.size)
                    trackingPoints.subList(startIdx, endIdx)
                } else emptyList()
                val pPeak = slice.maxOfOrNull { it.velocityMps }?.takeIf { it > 0.1 } ?: (peakVelocity * (1.0 - pIdx * 0.04))
                val pMean = slice.filter { it.velocityMps > 0.15 }.map { it.velocityMps }.average().takeIf { !it.isNaN() } ?: (pPeak * 0.72)
                segmented.add(
                    RepResult(
                        repNumber = pIdx + 1,
                        peakVelocity = pPeak,
                        meanVelocity = pMean,
                        romMeters = 0.55,
                        isCutoffReached = false,
                        velocityLossPercent = 0.0
                    )
                )
            }
            val bestP = segmented.maxOfOrNull { it.peakVelocity } ?: peakVelocity
            segmented.map { r ->
                val loss = if (bestP > 0) ((bestP - r.peakVelocity) / bestP * 100.0).coerceAtLeast(0.0) else 0.0
                r.copy(velocityLossPercent = loss)
            }
        } else if (isComplex) {
            baseReps
        } else {
            emptyList()
        }

        val isMultiRepOrComplex = isComplex
        val hasDlpPhase = exerciseSequenceNames.any { !isHillExerciseName(it) }
        val hasHillPhase = exerciseSequenceNames.any { isHillExerciseName(it) }
        val isMixedDlpHillComplex = isComplex && hasDlpPhase && hasHillPhase

        val maxVelocityLoss = if (isComplex && finalReps.size > 1) {
            val bestPeak = finalReps.maxOfOrNull { it.peakVelocity } ?: peakVelocity
            val lastPeak = finalReps.last().peakVelocity
            if (bestPeak > 0) ((bestPeak - lastPeak) / bestPeak * 100.0).coerceAtLeast(0.0) else 0.0
        } else 0.0

        // Determinar la métrica principal del mejor movimiento (evitando confundir "Arranque + Sentadilla de Arranque" con Hill puro)
        val bestRepIdx = if (finalReps.isNotEmpty()) {
            finalReps.indices.maxByOrNull { finalReps[it].peakVelocity } ?: 0
        } else 0
        val primaryPhaseName = exerciseSequenceNames.getOrNull(bestRepIdx) ?: exerciseName
        val primaryPhaseModel = resolveExerciseModel(primaryPhaseName)
        val usesPeakMetric = if (primaryPhaseModel != null) {
            primaryPhaseModel.usesPeakVelocity
        } else {
            !exerciseFamily.contains("Hill", ignoreCase = true) && !isHillExerciseName(primaryPhaseName)
        }
        val effectiveMvt = primaryPhaseModel?.mvt ?: exerciseMvt ?: if (usesPeakMetric) 1.65 else 0.32

        // 1. Fondo general según tema (Oscuro por defecto / Claro)
        val pageBgColor = if (isDarkTheme) Color.parseColor("#0B0F17") else Color.parseColor("#F8FAFC")
        val cardBgColor = if (isDarkTheme) Color.parseColor("#151C28") else Color.parseColor("#FFFFFF")
        val athleteCardBgColor = if (isDarkTheme) Color.parseColor("#111827") else Color.parseColor("#F1F5F9")
        val borderColor = if (isDarkTheme) Color.parseColor("#263346") else Color.parseColor("#CBD5E1")
        val rowBorderColor = if (isDarkTheme) Color.parseColor("#1E293B") else Color.parseColor("#E2E8F0")
        val sectionTitleColor = if (isDarkTheme) Color.parseColor("#E2E8F0") else Color.parseColor("#1E293B")
        val primaryTextColor = if (isDarkTheme) Color.WHITE else Color.parseColor("#0F172A")
        val labelTextColor = if (isDarkTheme) Color.parseColor("#94A3B8") else Color.parseColor("#475569")
        val subTextColor = if (isDarkTheme) Color.parseColor("#64748B") else Color.parseColor("#94A3B8")
        val accentHighlightColor = if (isDarkTheme) Color.parseColor("#00FFCC") else Color.parseColor("#00875A")

        canvas.drawColor(pageBgColor)

        // 2. Encabezado Superior (Barra oscura moderna con acentos neón)
        paint.color = if (isDarkTheme) Color.parseColor("#111827") else Color.parseColor("#0F172A")
        paint.style = Paint.Style.FILL
        val headerRect = RectF(20f, 18f, 575f, 71f)
        canvas.drawRoundRect(headerRect, 8f, 8f, paint)

        // Título del Encabezado
        textPaint.color = Color.parseColor("#00FFCC")
        textPaint.textSize = 13.5f
        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        canvas.drawText("⚡ VBTLAB • VELOCIDAD Y TÉCNICA", 34f, 41f, textPaint)

        // Subtítulo
        textPaint.color = Color.WHITE
        textPaint.textSize = 9.0f
        textPaint.typeface = Typeface.DEFAULT
        val headerSub = if (isMultiRepOrComplex) {
            "INFORME VBT • SERIE MULTI-REP / ANÁLISIS DE COMPLEX (${finalReps.size} REPETICIONES)"
        } else {
            "INFORME OFICIAL DE RENDIMIENTO Y ANÁLISIS CINEMÁTICO VBT"
        }
        canvas.drawText(headerSub, 34f, 59f, textPaint)

        // Fecha de emisión (y Entrenador en versión Pro) a la derecha
        val sdf = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())
        val dateString = sdf.format(Date())
        if (isPro && coachName.isNotBlank()) {
            textPaint.color = Color.parseColor("#00FFCC")
            textPaint.textSize = 8.5f
            textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            val coachLabel = "Entrenador: $coachName"
            val coachW = textPaint.measureText(coachLabel)
            canvas.drawText(coachLabel, 559f - coachW, 39f, textPaint)

            textPaint.color = Color.parseColor("#94A3B8")
            textPaint.textSize = 8.5f
            textPaint.typeface = Typeface.DEFAULT
            val dateWidth = textPaint.measureText(dateString)
            canvas.drawText(dateString, 559f - dateWidth, 56f, textPaint)
        } else {
            textPaint.color = Color.parseColor("#94A3B8")
            textPaint.textSize = 8.5f
            val dateWidth = textPaint.measureText(dateString)
            canvas.drawText(dateString, 559f - dateWidth, 50f, textPaint)
        }

        // 3. Ficha de Datos del Atleta y Levantamiento
        paint.color = athleteCardBgColor
        val athleteCard = RectF(20f, 76f, 575f, 121f)
        canvas.drawRoundRect(athleteCard, 6f, 6f, paint)
        paint.color = borderColor
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f
        canvas.drawRoundRect(athleteCard, 6f, 6f, paint)
        paint.style = Paint.Style.FILL

        // Columna 1: Atleta
        textPaint.color = subTextColor
        textPaint.textSize = 7.8f
        canvas.drawText("ATLETA", 32f, 90f, textPaint)
        textPaint.color = primaryTextColor
        textPaint.textSize = 10.2f
        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        canvas.drawText(athleteName, 32f, 104f, textPaint)
        textPaint.color = labelTextColor
        textPaint.textSize = 8.2f
        textPaint.typeface = Typeface.DEFAULT
        canvas.drawText("Peso corporal: ${String.format(Locale.US, "%.1f", athleteWeightKg)} kg", 32f, 115f, textPaint)

        // Columna 2: Ejercicio (Auto-ajuste de fuente para nombres largos o complexes sin invadir Columna 3)
        textPaint.color = subTextColor
        textPaint.textSize = 7.8f
        canvas.drawText(if (exerciseSequenceNames.size > 1) "SECUENCIA COMPLEX (${exerciseSequenceNames.size} EJERCICIOS)" else "EJERCICIO / MODALIDAD", 215f, 90f, textPaint)
        textPaint.color = primaryTextColor
        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        var exFontSize = 10.0f
        textPaint.textSize = exFontSize
        while (textPaint.measureText(exerciseName) > 190f && exFontSize > 7.2f) {
            exFontSize -= 0.4f
            textPaint.textSize = exFontSize
        }
        val fittedExerciseName = if (textPaint.measureText(exerciseName) > 192f) {
            var cut = exerciseName
            while (cut.length > 10 && textPaint.measureText("$cut...") > 190f) {
                cut = cut.dropLast(1)
            }
            "$cut..."
        } else exerciseName
        canvas.drawText(fittedExerciseName, 215f, 104f, textPaint)
        textPaint.color = labelTextColor
        textPaint.textSize = 8.0f
        textPaint.typeface = Typeface.DEFAULT
        val famLabel = if (isMixedDlpHillComplex) "Complex Mixto (DLP + Hill)" else exerciseFamily
        val famSub = if (usesPeakMetric) {
            "Umbral VP (1RM): ${String.format(Locale.US, "%.2f", effectiveMvt)} m/s • $famLabel"
        } else {
            "Umbral VMP (1RM): ${String.format(Locale.US, "%.2f", effectiveMvt)} m/s • $famLabel"
        }
        canvas.drawText(famSub, 215f, 115f, textPaint)

        // Columna 3: Carga y Fatiga
        textPaint.color = subTextColor
        textPaint.textSize = 7.8f
        canvas.drawText(if (isMultiRepOrComplex) "CARGA & SERIE" else "CARGA EVALUADA", 415f, 90f, textPaint)
        textPaint.color = accentHighlightColor
        textPaint.textSize = 11.5f
        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        val loadTitle = if (isMultiRepOrComplex) "${loadKg.toInt()} kg (${finalReps.size} reps)" else "${loadKg.toInt()} kg"
        canvas.drawText(loadTitle, 415f, 104f, textPaint)
        textPaint.color = labelTextColor
        textPaint.textSize = 8.2f
        textPaint.typeface = Typeface.DEFAULT
        val loadSub = when {
            isMixedDlpHillComplex -> "DLP + Hill • 1RM Ref: ${estimatedOneRM.toInt()} kg"
            isMultiRepOrComplex -> "Fatiga: -${String.format(Locale.US, "%.1f", maxVelocityLoss)}% • 1RM: ${estimatedOneRM.toInt()} kg"
            else -> "1RM Est: ${estimatedOneRM.toInt()} kg (~${pctOneRM.toInt()}%)"
        }
        canvas.drawText(loadSub, 415f, 115f, textPaint)

        // 4. Extracción de Precisión (OPTION_CLOSEST) y Dibujo de 4 Fotogramas Biomecánicos Clave (más altos + margen superior garantizado para disco completo)
        val frameCount = 4
        val frameGap = 6f
        val frameWidth = (555f - (frameCount - 1) * frameGap) / frameCount // 134.25f
        val frameHeight = 208f
        val frameY = 136f
        val headerBandH = 14f
        val footerBandH = 14f
        val innerImgHeight = frameHeight - headerBandH - footerBandH // 180f limpios sin cintillos encima del disco
        val targetAspect = (frameWidth - 2f) / innerImgHeight

        data class KeyframeSpec(
            val title: String,
            val timeUs: Long,
            val relTimeSec: Double,
            val metricBadge: String,
            val accentColor: Int,
            val pointIndex: Int
        )

        val keyframeSpecs = mutableListOf<KeyframeSpec>()
        val accelerations = DoubleArray(trackingPoints.size)
        if (trackingPoints.isNotEmpty()) {
            for (idx in trackingPoints.indices) {
                if (idx > 0) {
                    val dt = (trackingPoints[idx].timestampMs - trackingPoints[idx - 1].timestampMs) / 1000.0
                    val dv = trackingPoints[idx].velocityMps - trackingPoints[idx - 1].velocityMps
                    accelerations[idx] = if (dt > 0.005) (dv / dt).coerceIn(-25.0, 35.0) else 0.0
                }
            }

            val firstTs = trackingPoints.first().timestampMs
            val isRelativeTs = firstTs < trimStartMs || trimStartMs == 0L
            fun toAbsMs(ptTs: Long): Long = if (isRelativeTs) (trimStartMs + ptTs) else ptTs

            // 3. Índice de Velocidad Pico (VP)
            val idxPeak = trackingPoints.indices.maxByOrNull { trackingPoints[it].velocityMps }
                ?: (trackingPoints.size / 2)

            // 1. Índice de Despegue / Punto de Inflexión (inicio real del tirón antes del pico)
            val searchEndStart = (idxPeak - 1).coerceAtLeast(0)
            val idxFirstConc = (0..searchEndStart).firstOrNull {
                trackingPoints[it].isConcentric && trackingPoints[it].velocityMps >= 0.14
            }
            val idxLowestBeforePeak = (0..searchEndStart).maxByOrNull { trackingPoints[it].y } ?: 0
            val idxStart = (idxFirstConc ?: idxLowestBeforePeak).coerceIn(0, searchEndStart)

            // 2. Índice de Máxima Aceleración / RFD (entre el despegue y la velocidad pico)
            val idxMaxAcc = if (idxPeak - idxStart >= 2) {
                ((idxStart + 1) until idxPeak).maxByOrNull { accelerations[it] }
                    ?: ((idxStart + idxPeak) / 2)
            } else {
                ((idxStart + idxPeak) / 2).coerceIn(0, trackingPoints.lastIndex)
            }

            // 4. Índice de Ápice / Recepción (altura máxima de la barra tras la velocidad pico)
            val idxCatch = if (idxPeak < trackingPoints.lastIndex) {
                (idxPeak..trackingPoints.lastIndex).minByOrNull { trackingPoints[it].y }
                    ?.takeIf { it > idxPeak }
                    ?: minOf(trackingPoints.lastIndex, idxPeak + maxOf(1, (trackingPoints.lastIndex - idxPeak) / 2))
            } else {
                trackingPoints.lastIndex
            }

            val chosenIndices = listOf(idxStart, idxMaxAcc, idxPeak, idxCatch)
            val startAbsMs = toAbsMs(trackingPoints[idxStart].timestampMs)

            val titles = listOf(
                "1. Despegue / Inicio",
                "2. Máx. Aceleración",
                "3. Velocidad Pico (VP)",
                "4. Ápice / Recepción"
            )
            val colors = listOf(
                Color.parseColor("#38BDF8"),
                Color.parseColor("#FF9100"),
                Color.parseColor("#00FFCC"),
                Color.parseColor("#FFD600")
            )

            for (k in 0 until 4) {
                val pIdx = chosenIndices[k]
                val pt = trackingPoints[pIdx]
                val absMs = toAbsMs(pt.timestampMs)
                val relSec = ((absMs - startAbsMs).coerceAtLeast(0L)) / 1000.0
                val badge = when (k) {
                    0 -> String.format(Locale.US, "V: %.2f m/s", pt.velocityMps)
                    1 -> String.format(Locale.US, "A: +%.1f m/s²", accelerations[pIdx].coerceAtLeast(0.5))
                    2 -> String.format(Locale.US, "★ %.2f m/s", maxOf(pt.velocityMps, peakVelocity))
                    else -> {
                        val startY = trackingPoints[idxStart].y
                        val liftedPx = (startY - pt.y).coerceAtLeast(0f)
                        if (liftedPx > 5f) "Ápice / Catch" else String.format(Locale.US, "V: %.2f m/s", pt.velocityMps)
                    }
                }
                keyframeSpecs.add(
                    KeyframeSpec(
                        title = titles[k],
                        timeUs = absMs * 1000L,
                        relTimeSec = relSec,
                        metricBadge = badge,
                        accentColor = colors[k],
                        pointIndex = pIdx
                    )
                )
            }
        } else {
            val durMs = (trimEndMs - trimStartMs).coerceAtLeast(400L)
            val titles = listOf("1. Despegue / Inicio", "2. Máx. Aceleración", "3. Velocidad Pico (VP)", "4. Ápice / Recepción")
            val colors = listOf(
                Color.parseColor("#38BDF8"),
                Color.parseColor("#FF9100"),
                Color.parseColor("#00FFCC"),
                Color.parseColor("#FFD600")
            )
            for (k in 0 until 4) {
                val frac = k / 3.0
                val tMs = trimStartMs + (durMs * frac).toLong()
                keyframeSpecs.add(
                    KeyframeSpec(
                        title = titles[k],
                        timeUs = tMs * 1000L,
                        relTimeSec = (tMs - trimStartMs) / 1000.0,
                        metricBadge = if (k == 2) String.format(Locale.US, "★ %.2f m/s", peakVelocity) else "--",
                        accentColor = colors[k],
                        pointIndex = -1
                    )
                )
            }
        }

        var retriever: MediaMetadataRetriever? = null
        val frameBitmaps = mutableListOf<Bitmap>()
        try {
            retriever = MediaMetadataRetriever().apply { setDataSource(context, videoUri) }
            val metaRot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0

            for (spec in keyframeSpecs) {
                // OPTION_CLOSEST garantiza extraer el fotograma exacto del milisegundo biomecánico
                var rawBmp = retriever.getFrameAtTime(spec.timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                    ?: retriever.getFrameAtTime(spec.timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                if (rawBmp != null) {
                    // Corregir orientación si MediaMetadataRetriever devolvió el frame rotado o invertido
                    var rotToApply = rotateKeyframesDegrees
                    if (rawBmp.width > rawBmp.height && (metaRot == 90 || metaRot == 270)) {
                        rotToApply = (rotToApply + metaRot) % 360
                    }
                    if (rotToApply != 0) {
                        val m = android.graphics.Matrix().apply { postRotate(rotToApply.toFloat()) }
                        val rotated = Bitmap.createBitmap(rawBmp, 0, 0, rawBmp.width, rawBmp.height, m, true)
                        if (rotated !== rawBmp) rawBmp.recycle()
                        rawBmp = rotated
                    }
                    frameBitmaps.add(
                        prepareSmartCroppedKeyframeBitmap(
                            src = rawBmp,
                            trackingPoints = trackingPoints,
                            upToIndex = spec.pointIndex,
                            startIndex = keyframeSpecs.firstOrNull()?.pointIndex ?: 0,
                            accentColor = spec.accentColor,
                            targetAspect = targetAspect,
                            sourceFrameWidth = sourceFrameWidth,
                            sourceFrameHeight = sourceFrameHeight,
                            calibratedPlateRadius = calibratedPlateRadius,
                            maxDimPx = 620
                        )
                    )
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        } finally {
            try { retriever?.release() } catch (e: Exception) {}
        }

        // Título de la Franja Visual
        textPaint.color = sectionTitleColor
        textPaint.textSize = 9.2f
        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        canvas.drawText("SECUENCIA CINEMÁTICA DE PRECISIÓN (FOTOGRAMAS EXACTOS & TRAYECTORIA)", 24f, 131f, textPaint)

        for (i in 0 until frameCount) {
            val spec = keyframeSpecs[i]
            val fx = 20f + i * (frameWidth + frameGap)
            val frameRect = RectF(fx, frameY, fx + frameWidth, frameY + frameHeight)

            paint.color = Color.parseColor("#0B111C")
            canvas.drawRoundRect(frameRect, 4f, 4f, paint)

            val imgTop = frameY + headerBandH
            val imgBottom = frameY + frameHeight - footerBandH
            val innerW = frameWidth - 2f
            val innerH = (imgBottom - imgTop).coerceAtLeast(10f)

            if (i < frameBitmaps.size) {
                val bmp = frameBitmaps[i]
                val srcRect = Rect(0, 0, bmp.width, bmp.height)
                val bmpAspect = bmp.width.toFloat() / bmp.height.coerceAtLeast(1).toFloat()
                val boxAspect = innerW / innerH
                val dstRect = if (bmpAspect < boxAspect) {
                    val fitW = innerH * bmpAspect
                    val padX = (innerW - fitW) / 2f
                    RectF(fx + 1f + padX, imgTop, fx + 1f + padX + fitW, imgBottom)
                } else {
                    val fitH = innerW / bmpAspect
                    val padY = (innerH - fitH) / 2f
                    RectF(fx + 1f, imgTop + padY, fx + frameWidth - 1f, imgTop + padY + fitH)
                }
                paint.isFilterBitmap = true
                canvas.drawBitmap(bmp, srcRect, dstRect, paint)
            }

            // Cintillo superior FUERA de la imagen para no tapar jamás el borde superior del disco
            paint.color = Color.parseColor("#111827")
            val topBarRect = RectF(fx + 1f, frameY + 1f, fx + frameWidth - 1f, imgTop)
            canvas.drawRect(topBarRect, paint)

            textPaint.color = Color.parseColor("#E2E8F0")
            textPaint.textSize = 6.9f
            textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            val timeStr = String.format(Locale.US, "+%.2fs", spec.relTimeSec)
            canvas.drawText(timeStr, fx + 4f, frameY + 10.2f, textPaint)

            textPaint.color = spec.accentColor
            textPaint.textSize = 7.1f
            val mW = textPaint.measureText(spec.metricBadge)
            canvas.drawText(spec.metricBadge, fx + frameWidth - mW - 4f, frameY + 10.2f, textPaint)

            // Cintillo inferior FUERA de la imagen con el nombre de la fase biomecánica
            paint.color = Color.parseColor("#111827")
            val labelRect = RectF(fx + 1f, imgBottom, fx + frameWidth - 1f, frameY + frameHeight - 1f)
            canvas.drawRect(labelRect, paint)

            // Indicador lateral de color de fase
            paint.color = spec.accentColor
            canvas.drawRect(RectF(fx + 1f, imgBottom, fx + 4f, frameY + frameHeight - 1f), paint)

            textPaint.color = Color.WHITE
            textPaint.textSize = 7.2f
            textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            canvas.drawText(spec.title, fx + 7f, frameY + frameHeight - 4.2f, textPaint)

            // Borde exterior con acento de fase
            paint.color = spec.accentColor
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = if (i == 2) 1.3f else 0.9f
            canvas.drawRoundRect(frameRect, 4f, 4f, paint)
            paint.style = Paint.Style.FILL
        }

        // 5. Tabla de Métricas Biomecánicas (2 Columnas x 5 Filas) con márgenes internos cómodos
        val tableTop = 358f
        textPaint.color = sectionTitleColor
        textPaint.textSize = 9.4f
        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        val metricsHeader = if (isMultiRepOrComplex) "MÉTRICAS CINEMÁTICAS (MEJOR REPETICIÓN / PICO DEL SET)" else "MÉTRICAS CINEMÁTICAS & DINÁMICAS REGISTRADAS"
        canvas.drawText(metricsHeader, 24f, tableTop, textPaint)

        val metricsLeft = listOf(
            Triple("Velocidad Pico (PV)", String.format(Locale.US, "%.2f m/s", peakVelocity), "Máxima aceleración alcanzada en el tirón"),
            Triple("Velocidad Media (MV)", String.format(Locale.US, "%.2f m/s", meanVelocity), "Promedio de la fase concéntrica completa"),
            Triple("Velocidad Propulsiva (VMP)", String.format(Locale.US, "%.2f m/s", vmpVelocity ?: meanVelocity), "Velocidad útil en fase de aceleración (a ≥ -g)"),
            Triple("Fase Concéntrica", "${concentricDurationMs ?: "--"} ms", "Duración total del tirón propulsivo"),
            Triple("Tiempo a Vel. Pico", "${timeToPeakMs ?: "--"} ms", "Rapidez de transición hacia el pico explosivo")
        )

        val metricsRight = listOf(
            Triple("RFD (Tasa de Fuerza)", "${rfdNPerSec ?: "--"} N/s", "Explosividad y reclutamiento motor en el despegue"),
            Triple("Potencia Mecánica", "${peakPowerWatts.toInt()} W (${String.format(Locale.US, "%.1f", relativeWattsPerKg)} W/kg)", "Producción de potencia pico y potencia relativa"),
            Triple("Fuerza Pico & Trabajo", "${peakForceN.toInt()} N • ${workJoules.toInt()} J", "Tensión muscular máxima y energía mecánica total"),
            Triple("1RM Estimado", "${estimatedOneRM.toInt()} kg (@ ${pctOneRM.toInt()}%)", "Capacidad máxima proyectada según perfil VBT"),
            Triple("Desvío de Barra (Drift)", if (horizontalDeviationCm != null) "${String.format(Locale.US, "%.1f", horizontalDeviationCm)} cm" else "-- cm", if ((horizontalDeviationCm ?: 0.0) <= 12.0) "Trayectoria vertical óptima y limpia" else "Desvío horizontal hacia adelante")
        )

        val rowHeight = 28f
        val rowGap = 4f
        val colWidth = 270f
        val startY = tableTop + 8f

        // Dibujar Columna Izquierda
        for (row in 0 until 5) {
            val ry = startY + row * (rowHeight + rowGap)
            val cardR = RectF(20f, ry, 20f + colWidth, ry + rowHeight)
            paint.color = cardBgColor
            canvas.drawRoundRect(cardR, 5f, 5f, paint)
            paint.color = rowBorderColor
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1f
            canvas.drawRoundRect(cardR, 5f, 5f, paint)
            paint.style = Paint.Style.FILL

            val (title, value, sub) = metricsLeft[row]
            textPaint.color = labelTextColor
            textPaint.textSize = 8.0f
            textPaint.typeface = Typeface.DEFAULT
            canvas.drawText(title, 30f, ry + 12.5f, textPaint)

            textPaint.color = primaryTextColor
            textPaint.textSize = 9.4f
            textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            val valW = textPaint.measureText(value)
            canvas.drawText(value, 20f + colWidth - valW - 10f, ry + 13f, textPaint)

            textPaint.color = subTextColor
            textPaint.textSize = 6.9f
            textPaint.typeface = Typeface.DEFAULT
            canvas.drawText(sub, 30f, ry + 23f, textPaint)
        }

        // Dibujar Columna Derecha
        for (row in 0 until 5) {
            val ry = startY + row * (rowHeight + rowGap)
            val rx = 25f + colWidth + 10f
            val cardR = RectF(rx, ry, rx + colWidth, ry + rowHeight)
            paint.color = cardBgColor
            canvas.drawRoundRect(cardR, 5f, 5f, paint)
            paint.color = rowBorderColor
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1f
            canvas.drawRoundRect(cardR, 5f, 5f, paint)
            paint.style = Paint.Style.FILL

            val (title, value, sub) = metricsRight[row]
            textPaint.color = labelTextColor
            textPaint.textSize = 8.0f
            textPaint.typeface = Typeface.DEFAULT
            canvas.drawText(title, rx + 10f, ry + 12.5f, textPaint)

            textPaint.color = accentHighlightColor
            textPaint.textSize = 9.4f
            textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            val valW = textPaint.measureText(value)
            canvas.drawText(value, rx + colWidth - valW - 10f, ry + 13f, textPaint)

            textPaint.color = subTextColor
            textPaint.textSize = 6.9f
            textPaint.typeface = Typeface.DEFAULT
            canvas.drawText(sub, rx + 10f, ry + 23f, textPaint)
        }

        val nextSectionY = startY + 5 * (rowHeight + rowGap) + 8f
        val hasTelemetryChart = trackingPoints.size >= 3

        // 6. Gráfico de Telemetría Cinemática en Página 1 (espacioso y legible; Desglose e Interpretación pasan a Página 2)
        if (hasTelemetryChart) {
            val chartTop = nextSectionY
            val chartBottom = 804f
            val chartRect = RectF(20f, chartTop, 575f, chartBottom)
            paint.color = Color.parseColor("#0F172A")
            paint.style = Paint.Style.FILL
            canvas.drawRoundRect(chartRect, 8f, 8f, paint)
            paint.color = Color.parseColor("#1E293B")
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1f
            canvas.drawRoundRect(chartRect, 8f, 8f, paint)
            paint.style = Paint.Style.FILL

            textPaint.color = Color.parseColor("#00FFCC")
            textPaint.textSize = 9.0f
            textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            canvas.drawText("📈 TELEMETRÍA CINEMÁTICA • CURVA DE VELOCIDAD (m/s) & ACELERACIÓN", 34f, chartTop + 17f, textPaint)

            // Leyenda derecha
            textPaint.textSize = 7.6f
            textPaint.color = Color.parseColor("#00FFCC")
            canvas.drawText("● Vel (m/s)", 420f, chartTop + 17f, textPaint)
            textPaint.color = Color.parseColor("#FF9800")
            canvas.drawText("● Acel (m/s²)", 485f, chartTop + 17f, textPaint)

            // Extraer todos los picos reales de la curva (y cruzar con repsList) para marcarlos y compararlos debajo
            val sortedPts = trackingPoints.sortedBy { it.timestampMs }
            data class TelemetryPeakInfo(val repIndex: Int, val timestampMs: Long, val peakVel: Double)
            val curvePeaks = mutableListOf<TelemetryPeakInfo>()
            run {
                var inEpisode = false
                var epStartMs = 0L
                var epPeakMs = 0L
                var epPeakV = 0.0
                var epCount = 0
                for (pt in sortedPts) {
                    val active = pt.isConcentric || pt.velocityMps >= 0.24
                    if (active) {
                        if (!inEpisode) {
                            inEpisode = true
                            epStartMs = pt.timestampMs
                            epPeakMs = pt.timestampMs
                            epPeakV = pt.velocityMps
                            epCount = 0
                        }
                        epCount++
                        if (pt.velocityMps >= epPeakV) {
                            epPeakV = pt.velocityMps
                            epPeakMs = pt.timestampMs
                        }
                    } else if (inEpisode) {
                        inEpisode = false
                        if ((pt.timestampMs - epStartMs) >= 120L && epPeakV >= 0.28 && epCount >= 2) {
                            // Fusionar si dos episodios quedaron separados por < 320 ms (mismo tirón)
                            val prev = curvePeaks.lastOrNull()
                            if (prev != null && (epPeakMs - prev.timestampMs) < 380L) {
                                if (epPeakV > prev.peakVel) {
                                    curvePeaks[curvePeaks.lastIndex] = prev.copy(timestampMs = epPeakMs, peakVel = epPeakV)
                                }
                            } else {
                                curvePeaks.add(TelemetryPeakInfo(curvePeaks.size + 1, epPeakMs, epPeakV))
                            }
                        }
                    }
                }
                if (inEpisode && epPeakV >= 0.28 && epCount >= 2) {
                    curvePeaks.add(TelemetryPeakInfo(curvePeaks.size + 1, epPeakMs, epPeakV))
                }
            }

            // Si repsList trae las velocidades oficiales medidas por VBTAnalyzer, sincronizarlas o usarlas como respaldo
            val comparisonPeaks: List<TelemetryPeakInfo> = when {
                curvePeaks.isNotEmpty() && repsList.size == curvePeaks.size -> {
                    curvePeaks.mapIndexed { idx, cp -> cp.copy(repIndex = idx + 1, peakVel = maxOf(cp.peakVel, repsList[idx].peakVelocity)) }
                }
                curvePeaks.isNotEmpty() -> {
                    curvePeaks.mapIndexed { idx, cp -> cp.copy(repIndex = idx + 1) }
                }
                repsList.isNotEmpty() -> {
                    val span = (sortedPts.last().timestampMs - sortedPts.first().timestampMs).coerceAtLeast(100L)
                    repsList.mapIndexed { idx, r ->
                        val estTs = sortedPts.first().timestampMs + ((idx + 1) * span / (repsList.size + 1))
                        TelemetryPeakInfo(idx + 1, estTs, r.peakVelocity)
                    }
                }
                else -> {
                    val bestPt = sortedPts.maxByOrNull { it.velocityMps } ?: sortedPts.first()
                    listOf(TelemetryPeakInfo(1, bestPt.timestampMs, maxOf(peakVelocity, bestPt.velocityMps)))
                }
            }

            val stripHeight = 33f
            val pLeft = 50f
            val pRight = 561f
            val pTop = chartTop + 21f
            val pBottom = chartBottom - stripHeight - 13f
            val pW = (pRight - pLeft).coerceAtLeast(10f)
            val pH = (pBottom - pTop).coerceAtLeast(10f)

            // Fondo del área de gráfica y líneas guía horizontales
            paint.color = Color.parseColor("#0B111C")
            canvas.drawRoundRect(RectF(pLeft, pTop, pRight, pBottom), 4f, 4f, paint)

            val tMin = sortedPts.first().timestampMs
            val tMax = sortedPts.last().timestampMs.coerceAtLeast(tMin + 100L)
            val maxVelPlot = maxOf(
                peakVelocity,
                sortedPts.maxOf { it.velocityMps },
                comparisonPeaks.maxOfOrNull { it.peakVel } ?: 0.5,
                0.5
            ) * 1.18

            val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#1E293B")
                strokeWidth = 0.7f
                pathEffect = DashPathEffect(floatArrayOf(4f, 4f), 0f)
            }
            textPaint.color = Color.parseColor("#94A3B8")
            textPaint.textSize = 6.6f
            textPaint.typeface = Typeface.DEFAULT
            for (gIdx in 0..2) {
                val frac = gIdx / 2f
                val gy = pBottom - frac * pH
                canvas.drawLine(pLeft, gy, pRight, gy, gridPaint)
                val vLabel = String.format(Locale.US, "%.1f", maxVelPlot * frac)
                canvas.drawText(vLabel, pLeft - 22f, gy + 2.3f, textPaint)
            }

            // Línea de referencia VMP
            vmpVelocity?.takeIf { it > 0.05 && it < maxVelPlot }?.let { vmp ->
                val vmpY = pBottom - (vmp / maxVelPlot).toFloat() * pH
                val vmpPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.parseColor("#8038BDF8")
                    strokeWidth = 0.9f
                    pathEffect = DashPathEffect(floatArrayOf(6f, 4f), 0f)
                }
                canvas.drawLine(pLeft, vmpY, pRight, vmpY, vmpPaint)
                textPaint.color = Color.parseColor("#38BDF8")
                textPaint.textSize = 6.3f
                canvas.drawText("VMP ${String.format(Locale.US, "%.2f", vmp)}", pRight - 44f, vmpY - 2f, textPaint)
            }

            // Calcular aceleraciones normalizadas
            val accels = DoubleArray(sortedPts.size)
            var maxAbsAcc = 1.0
            for (k in 1 until sortedPts.size) {
                val dt = ((sortedPts[k].timestampMs - sortedPts[k - 1].timestampMs) / 1000.0).coerceAtLeast(0.015)
                val a = ((sortedPts[k].velocityMps - sortedPts[k - 1].velocityMps) / dt).coerceIn(-35.0, 35.0)
                accels[k] = a
                if (kotlin.math.abs(a) > maxAbsAcc) maxAbsAcc = kotlin.math.abs(a)
            }

            val accPath = Path()
            val velPath = Path()
            val fillPath = Path()

            sortedPts.forEachIndexed { idx, pt ->
                val xFrac = ((pt.timestampMs - tMin).toFloat() / (tMax - tMin).toFloat()).coerceIn(0f, 1f)
                val px = pLeft + xFrac * pW
                val vY = pBottom - (pt.velocityMps / maxVelPlot).toFloat().coerceIn(0f, 1f) * pH
                val aFrac = ((accels[idx] / (maxAbsAcc * 1.15)) * 0.45 + 0.50).toFloat().coerceIn(0.05f, 0.95f)
                val aY = pBottom - aFrac * pH

                if (idx == 0) {
                    velPath.moveTo(px, vY)
                    fillPath.moveTo(px, pBottom)
                    fillPath.lineTo(px, vY)
                    accPath.moveTo(px, aY)
                } else {
                    velPath.lineTo(px, vY)
                    fillPath.lineTo(px, vY)
                    accPath.lineTo(px, aY)
                }
            }
            fillPath.lineTo(pRight, pBottom)
            fillPath.close()

            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(38, 0, 255, 204)
                style = Paint.Style.FILL
            }
            canvas.drawPath(fillPath, fillPaint)

            val accStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(175, 255, 152, 0)
                style = Paint.Style.STROKE
                strokeWidth = 1.1f
            }
            canvas.drawPath(accPath, accStroke)

            val velStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#00FFCC")
                style = Paint.Style.STROKE
                strokeWidth = 1.9f
            }
            canvas.drawPath(velPath, velStroke)

            // Marcar cada pico detectado directamente en la curva (R1, R2, R3...)
            val bestPeakInSeries = comparisonPeaks.maxOfOrNull { it.peakVel } ?: peakVelocity
            comparisonPeaks.forEach { pk ->
                val xFrac = ((pk.timestampMs - tMin).toFloat() / (tMax - tMin).toFloat()).coerceIn(0f, 1f)
                val pkX = pLeft + xFrac * pW
                val pkY = pBottom - (pk.peakVel / maxVelPlot).toFloat().coerceIn(0f, 1f) * pH
                val isBestPk = kotlin.math.abs(pk.peakVel - bestPeakInSeries) < 0.005

                paint.color = if (isBestPk) Color.parseColor("#00FFCC") else Color.parseColor("#38BDF8")
                canvas.drawCircle(pkX, pkY, if (isBestPk) 3.4f else 2.6f, paint)

                textPaint.color = if (isBestPk) Color.WHITE else Color.parseColor("#CBD5E1")
                textPaint.textSize = if (isBestPk) 6.6f else 6.0f
                textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                val shortTag = if (comparisonPeaks.size == 1) {
                    "VP ${String.format(Locale.US, "%.2f", pk.peakVel)} m/s"
                } else {
                    "R${pk.repIndex} ${String.format(Locale.US, "%.2f", pk.peakVel)}"
                }
                val tw = textPaint.measureText(shortTag)
                val tx = (pkX - tw / 2f).coerceIn(pLeft + 2f, pRight - tw - 2f)
                val ty = (pkY - 5f).coerceAtLeast(pTop + 8f)
                canvas.drawText(shortTag, tx, ty, textPaint)
            }

            // Etiquetas de tiempo en eje X
            textPaint.color = Color.parseColor("#94A3B8")
            textPaint.textSize = 6.4f
            textPaint.typeface = Typeface.DEFAULT
            val totalSec = (tMax - tMin) / 1000.0
            val timeY = pBottom + 9.5f
            canvas.drawText("0.0s", pLeft, timeY, textPaint)
            canvas.drawText(String.format(Locale.US, "%.1fs", totalSec / 2.0), pLeft + pW / 2f - 10f, timeY, textPaint)
            val endStr = String.format(Locale.US, "%.1fs", totalSec)
            canvas.drawText(endStr, pRight - textPaint.measureText(endStr), timeY, textPaint)

            // ── COMPARATIVA DE VELOCIDAD DE CADA PICO DEBAJO DE LA TELEMETRÍA ──
            val stripTop = pBottom + 13f
            val stripBottom = chartBottom - 4f
            paint.color = Color.parseColor("#1E293B")
            canvas.drawLine(30f, stripTop - 1.5f, 565f, stripTop - 1.5f, paint)

            val shownPeaks = comparisonPeaks.take(10)
            val countPk = shownPeaks.size.coerceAtLeast(1)
            val stripLeft = 30f
            val stripAvailW = 535f
            val pillGap = 4f
            val pillW = (stripAvailW - (countPk - 1) * pillGap) / countPk

            shownPeaks.forEachIndexed { idx, pk ->
                val rx = stripLeft + idx * (pillW + pillGap)
                val pillRect = RectF(rx, stripTop + 1f, rx + pillW, stripBottom)
                val isBestPk = kotlin.math.abs(pk.peakVel - bestPeakInSeries) < 0.005 && shownPeaks.size > 1
                val dropPct = if (bestPeakInSeries > 0.01) {
                    ((bestPeakInSeries - pk.peakVel) / bestPeakInSeries * 100.0).coerceAtLeast(0.0)
                } else 0.0

                val accentC = when {
                    isBestPk || shownPeaks.size == 1 -> Color.parseColor("#00FFCC")
                    dropPct <= 10.0 -> Color.parseColor("#38BDF8")
                    dropPct <= 20.0 -> Color.parseColor("#F59E0B")
                    else -> Color.parseColor("#EF4444")
                }

                paint.color = Color.parseColor("#131C2B")
                paint.style = Paint.Style.FILL
                canvas.drawRoundRect(pillRect, 4f, 4f, paint)

                paint.color = accentC
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = if (isBestPk) 1.1f else 0.7f
                canvas.drawRoundRect(pillRect, 4f, 4f, paint)
                paint.style = Paint.Style.FILL

                // Encabezado del pico: R1 / ★ Ref / -X%
                textPaint.color = accentC
                textPaint.textSize = if (countPk > 7) 5.8f else 6.5f
                textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                val headerTag = when {
                    shownPeaks.size == 1 -> "PICO REGISTRADO (R1)"
                    isBestPk -> "R${pk.repIndex} ★ Ref"
                    else -> String.format(Locale.US, "R%d (-%.0f%%)", pk.repIndex, dropPct)
                }
                canvas.drawText(headerTag, rx + 7f, stripTop + 10.5f, textPaint)

                // Valor de velocidad del pico
                textPaint.color = Color.WHITE
                textPaint.textSize = if (countPk > 7) 7.0f else 8.4f
                textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                val velTxt = String.format(Locale.US, "%.2f m/s", pk.peakVel)
                canvas.drawText(velTxt, rx + 7f, stripBottom - 4.5f, textPaint)
            }
        }

        // 8. Sello de agua sutil en Versión Gratis y Pie de Página
        if (!isPro) {
            canvas.save()
            canvas.rotate(-32f, 297f, 421f)
            val wmPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (isDarkTheme) Color.WHITE else Color.parseColor("#0F172A")
                alpha = 20
                textSize = 34f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText("VBTLab • VERSIÓN GRATIS", 297f, 421f, wmPaint)
            canvas.restore()
        }

        // Calcular de antemano el número exacto de páginas (soportando complexes largos de 3, 4, 5, 6+ ejercicios sin recortar)
        val moveCardH = 142f
        val moveCardGap = 8f
        val minInterpHeight = 270f
        val summaryRows = if (isMultiRepOrComplex) ((finalReps.size + 3) / 4).coerceAtLeast(1) else 0
        val summaryCardH = if (isMultiRepOrComplex) (34f + summaryRows * 46f) else 0f
        val totalPages = run {
            var pagesCount = 2
            var simY = 92f
            if (isMultiRepOrComplex) {
                simY += summaryCardH + 12f
                for (i in finalReps.indices) {
                    if (simY + moveCardH > 802f) {
                        pagesCount++
                        simY = 92f
                    }
                    simY += moveCardH + moveCardGap
                }
                simY += 4f
            }
            if (simY + minInterpHeight > 802f) {
                pagesCount++
            }
            pagesCount
        }

        textPaint.color = labelTextColor
        textPaint.textSize = 7.5f
        textPaint.typeface = Typeface.DEFAULT
        val footerText = if (isPro) {
            "VBTLab • Velocidad y Técnica • Validación Científica (González-Badillo / Sánchez-Medina / Suchomel / Soriano)"
        } else {
            "Generado con VBTLab (Versión Gratis) • Validación Científica (González-Badillo / Sánchez-Medina / Suchomel)"
        }
        canvas.drawText(footerText, 24f, 826f, textPaint)
        val copyRight = "Pág 1 de $totalPages"
        val crW = textPaint.measureText(copyRight)
        canvas.drawText(copyRight, 571f - crW, 826f, textPaint)

        pdfDocument.finishPage(page)

        // 9. Páginas 2..N (Paginación dinámica): Desglose completo de todos los movimientos + Interpretación al final
        run {
            var currentPageNum = 2
            var activePage = pdfDocument.startPage(PdfDocument.PageInfo.Builder(595, 842, currentPageNum).create())
            var c2 = activePage.canvas

            fun drawContinuationHeader(canvasPage: Canvas, titleText: String, subtitleText: String) {
                canvasPage.drawColor(pageBgColor)
                paint.color = if (isDarkTheme) Color.parseColor("#111827") else Color.parseColor("#0F172A")
                paint.style = Paint.Style.FILL
                val hRect = RectF(20f, 20f, 575f, 78f)
                canvasPage.drawRoundRect(hRect, 8f, 8f, paint)

                textPaint.color = Color.parseColor("#00FFCC")
                textPaint.textSize = 12.2f
                textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                canvasPage.drawText(titleText, 36f, 44f, textPaint)

                textPaint.color = Color.WHITE
                textPaint.textSize = 9f
                textPaint.typeface = Typeface.DEFAULT
                canvasPage.drawText(subtitleText, 36f, 64f, textPaint)
            }

            fun finishContinuationPage(canvasPage: Canvas, pageObj: PdfDocument.Page, pageIdx: Int) {
                if (!isPro) {
                    canvasPage.save()
                    canvasPage.rotate(-32f, 297f, 421f)
                    val wmPaint2 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = if (isDarkTheme) Color.WHITE else Color.parseColor("#0F172A")
                        alpha = 20
                        textSize = 34f
                        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                        textAlign = Paint.Align.CENTER
                    }
                    canvasPage.drawText("VBTLab • VERSIÓN GRATIS", 297f, 421f, wmPaint2)
                    canvasPage.restore()
                }
                textPaint.color = labelTextColor
                textPaint.textSize = 7.5f
                textPaint.typeface = Typeface.DEFAULT
                val footerP = if (isPro) {
                    "VBTLab • Velocidad y Técnica • Desglose Biomecánico & Recomendaciones"
                } else {
                    "Generado con VBTLab (Versión Gratis) • Desglose Biomecánico"
                }
                canvasPage.drawText(footerP, 24f, 826f, textPaint)
                val pStr = "Pág $pageIdx de $totalPages"
                val pW = textPaint.measureText(pStr)
                canvasPage.drawText(pStr, 571f - pW, 826f, textPaint)
                pdfDocument.finishPage(pageObj)
            }

            val p2HeaderTitle = if (isMultiRepOrComplex) {
                "⚡ DESGLOSE POR MOVIMIENTO & INTERPRETACIÓN BIOMECÁNICA"
            } else {
                "⚡ INTERPRETACIÓN BIOMECÁNICA & RECOMENDACIONES TÉCNICAS"
            }
            val p2Subtitle = if (isMultiRepOrComplex) {
                val mixTag = if (isMixedDlpHillComplex) "Complex Mixto (DLP + Ley de Hill)" else "${finalReps.size} movimientos registrados"
                "Atleta: $athleteName  •  Carga: ${loadKg.toInt()} kg  •  $mixTag"
            } else {
                "Atleta: $athleteName  •  Ejercicio: $exerciseName  •  Carga: ${loadKg.toInt()} kg"
            }
            drawContinuationHeader(c2, p2HeaderTitle, p2Subtitle)

            var p2CursorY = 92f

            fun ensureSpaceOnPage(neededHeight: Float, nextHeaderTitle: String) {
                if (p2CursorY + neededHeight > 802f) {
                    finishContinuationPage(c2, activePage, currentPageNum)
                    currentPageNum++
                    activePage = pdfDocument.startPage(PdfDocument.PageInfo.Builder(595, 842, currentPageNum).create())
                    c2 = activePage.canvas
                    drawContinuationHeader(c2, nextHeaderTitle, p2Subtitle)
                    p2CursorY = 92f
                }
            }

            if (isMultiRepOrComplex) {
                // 9A. Tarjeta Resumen de Serie / Complex (con filas dinámicas de hasta 4 ejercicios por fila)
                val multiRepTop = p2CursorY
                val multiRepHeight = summaryCardH
                val multiRepRect = RectF(20f, multiRepTop, 575f, multiRepTop + multiRepHeight)

                paint.color = Color.parseColor("#0F172A")
                paint.style = Paint.Style.FILL
                c2.drawRoundRect(multiRepRect, 8f, 8f, paint)

                paint.color = Color.parseColor("#00FFCC")
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 1f
                c2.drawRoundRect(multiRepRect, 8f, 8f, paint)
                paint.style = Paint.Style.FILL

                textPaint.color = Color.parseColor("#00FFCC")
                textPaint.textSize = 8.8f
                textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                c2.drawText("📊 DESGLOSE DE SERIE / COMPLEX • PROGRESIÓN Y RETENCIÓN DE VELOCIDAD", 34f, multiRepTop + 17f, textPaint)

                val rightBadgeText: String
                val rightBadgeColor: Int
                if (isMixedDlpHillComplex) {
                    rightBadgeText = "Complex Mixto: DLP + Hill"
                    rightBadgeColor = Color.parseColor("#38BDF8")
                } else {
                    rightBadgeText = "Pérdida Total: -${String.format(Locale.US, "%.1f", maxVelocityLoss)}%"
                    rightBadgeColor = when {
                        maxVelocityLoss <= 10.0 -> Color.parseColor("#10B981")
                        maxVelocityLoss <= 20.0 -> Color.parseColor("#F59E0B")
                        else -> Color.parseColor("#EF4444")
                    }
                }
                textPaint.color = rightBadgeColor
                textPaint.textSize = 8.4f
                textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                val lbW = textPaint.measureText(rightBadgeText)
                c2.drawText(rightBadgeText, 561f - lbW, multiRepTop + 17f, textPaint)

                val bestPeak = finalReps.maxOfOrNull { it.peakVelocity } ?: peakVelocity
                val chunks = finalReps.chunked(4)
                chunks.forEachIndexed { rowIdx, rowReps ->
                    val colsInRow = rowReps.size.coerceAtLeast(1)
                    val totalAvailableW = 527f
                    val gap = 6f
                    val repW = (totalAvailableW - (colsInRow - 1) * gap) / colsInRow
                    val ry = multiRepTop + 26f + rowIdx * 46f

                    rowReps.forEachIndexed { colIdx, r ->
                        val globalIdx = rowIdx * 4 + colIdx
                        val rx = 34f + colIdx * (repW + gap)
                        val rBox = RectF(rx, ry, rx + repW, ry + 41f)

                        paint.color = Color.parseColor("#1E293B")
                        c2.drawRoundRect(rBox, 5f, 5f, paint)

                        val rawPhaseName = exerciseSequenceNames.getOrNull(globalIdx)
                        val phaseIsHill = !rawPhaseName.isNullOrBlank() && isHillExerciseName(rawPhaseName)
                        val isBest = (r.peakVelocity == bestPeak)
                        val borderC = when {
                            isBest -> Color.parseColor("#10B981")
                            isMixedDlpHillComplex && phaseIsHill -> Color.parseColor("#38BDF8")
                            else -> Color.parseColor("#334155")
                        }
                        paint.color = borderC
                        paint.style = Paint.Style.STROKE
                        paint.strokeWidth = if (isBest) 1f else 0.7f
                        c2.drawRoundRect(rBox, 5f, 5f, paint)
                        paint.style = Paint.Style.FILL

                        textPaint.color = if (isBest) Color.parseColor("#34D399") else Color.parseColor("#94A3B8")
                        textPaint.textSize = 7.4f
                        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                        val rLabel = if (!rawPhaseName.isNullOrBlank()) {
                            val candidate = "${globalIdx + 1}. $rawPhaseName"
                            var cut = candidate
                            while (cut.length > 6 && textPaint.measureText(cut) > repW - 14f) {
                                cut = cut.dropLast(1)
                            }
                            if (cut.length < candidate.length) "$cut." else candidate
                        } else if (exerciseName.contains("+") || exerciseName.contains("Complex", ignoreCase = true)) {
                            "Fase ${globalIdx + 1}"
                        } else {
                            "Rep ${globalIdx + 1}"
                        }
                        c2.drawText(rLabel, rx + 8f, ry + 13f, textPaint)

                        textPaint.color = Color.WHITE
                        textPaint.textSize = 8.4f
                        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                        c2.drawText(String.format(Locale.US, "VP %.2f | MV %.2f", r.peakVelocity, r.meanVelocity), rx + 8f, ry + 25f, textPaint)

                        textPaint.textSize = 7.1f
                        if (isBest) {
                            textPaint.color = Color.parseColor("#10B981")
                            c2.drawText(if (isMixedDlpHillComplex) "★ PICO DLP" else "★ PICO MÁX", rx + 8f, ry + 36f, textPaint)
                        } else if (isMixedDlpHillComplex && phaseIsHill) {
                            textPaint.color = Color.parseColor("#38BDF8")
                            c2.drawText("Ley de Hill (Fuerza)", rx + 8f, ry + 36f, textPaint)
                        } else {
                            val dropPct = if (bestPeak > 0) ((bestPeak - r.peakVelocity) / bestPeak * 100.0).coerceAtLeast(0.0) else 0.0
                            textPaint.color = if (dropPct <= 10.0) Color.parseColor("#38BDF8") else if (dropPct <= 20.0) Color.parseColor("#F59E0B") else Color.parseColor("#EF4444")
                            c2.drawText(String.format(Locale.US, "-%.1f%%", dropPct), rx + 8f, ry + 36f, textPaint)
                        }
                    }
                }

                p2CursorY = multiRepTop + multiRepHeight + 12f

                // 9B. Tarjetas individuales para TODOS los movimientos (fluyen automáticamente a Página 3, 4... si es necesario)
                val safeBodyWeight = athleteWeightKg.coerceAtLeast(30.0)
                val movementAdvices = buildComplexMovementAdvices(
                    trackingPoints = trackingPoints,
                    peakVelocity = peakVelocity,
                    repsList = finalReps,
                    exerciseSequenceNames = exerciseSequenceNames
                )

                finalReps.forEachIndexed { idx, r ->
                    ensureSpaceOnPage(moveCardH, "⚡ DESGLOSE POR MOVIMIENTO (CONTINUACIÓN)")

                    val rawPhaseName = exerciseSequenceNames.getOrNull(idx)
                    val moveTitle = when {
                        !rawPhaseName.isNullOrBlank() -> "${idx + 1}. $rawPhaseName"
                        exerciseName.contains("+") || exerciseName.contains("Complex", ignoreCase = true) -> "${idx + 1}. Fase ${idx + 1}"
                        else -> "${idx + 1}. Repetición ${idx + 1}"
                    }
                    val matchedModel = if (!rawPhaseName.isNullOrBlank()) resolveExerciseModel(rawPhaseName) else null
                    val phaseIsHill = if (matchedModel != null) {
                        !matchedModel.usesPeakVelocity || matchedModel.family == com.speedtracker.core.math.VBTExerciseFamily.HILL_TRADITIONAL
                    } else if (!rawPhaseName.isNullOrBlank()) {
                        isHillExerciseName(rawPhaseName)
                    } else false

                    val cRect = RectF(20f, p2CursorY, 575f, p2CursorY + moveCardH)
                    paint.color = cardBgColor
                    paint.style = Paint.Style.FILL
                    c2.drawRoundRect(cRect, 8f, 8f, paint)

                    val isBest = r.peakVelocity == bestPeak
                    paint.color = when {
                        isBest -> accentHighlightColor
                        isMixedDlpHillComplex && phaseIsHill -> Color.parseColor("#38BDF8")
                        else -> borderColor
                    }
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = if (isBest) 1.4f else 1f
                    c2.drawRoundRect(cRect, 8f, 8f, paint)
                    paint.style = Paint.Style.FILL

                    val familySuffix = if (phaseIsHill) "  •  Ley de Hill" else "  •  DLP (Olímpico)"
                    textPaint.color = if (isBest) accentHighlightColor else primaryTextColor
                    textPaint.textSize = 10.8f
                    textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    c2.drawText(moveTitle + familySuffix, 36f, p2CursorY + 20f, textPaint)

                    val estVmp = (r.meanVelocity * 1.05).coerceAtMost(r.peakVelocity)
                    val refMvtMove = matchedModel?.mvt ?: if (phaseIsHill) 0.32 else 1.65
                    val dropPct = if (bestPeak > 0) ((bestPeak - r.peakVelocity) / bestPeak * 100.0).coerceAtLeast(0.0) else 0.0
                    val badgeTxt: String
                    val badgeCol: Int
                    if (isMixedDlpHillComplex && phaseIsHill) {
                        badgeTxt = if (estVmp >= refMvtMove * 1.5) "✓ ÓPTIMO LEY DE HILL" else "Fuerza Controlada (Hill)"
                        badgeCol = Color.parseColor("#38BDF8")
                    } else if (isBest) {
                        badgeTxt = if (isMixedDlpHillComplex) "★ PICO DLP" else "★ PICO MÁXIMO"
                        badgeCol = Color.parseColor("#10B981")
                    } else {
                        badgeTxt = String.format(Locale.US, "Pérdida: -%.1f%%", dropPct)
                        badgeCol = when {
                            dropPct <= 10.0 -> Color.parseColor("#38BDF8")
                            dropPct <= 20.0 -> Color.parseColor("#F59E0B")
                            else -> Color.parseColor("#EF4444")
                        }
                    }
                    textPaint.color = badgeCol
                    textPaint.textSize = 9.0f
                    val bW = textPaint.measureText(badgeTxt)
                    c2.drawText(badgeTxt, 559f - bW, p2CursorY + 20f, textPaint)

                    paint.color = rowBorderColor
                    c2.drawLine(36f, p2CursorY + 27f, 559f, p2CursorY + 27f, paint)

                    // Fórmulas físicas unificadas con Página 1 (coherencia 100% entre hojas)
                    val estTimeToPeakSec = if (phaseIsHill) 0.65 else 0.58
                    val estMeanAccel = (r.peakVelocity / estTimeToPeakSec).coerceIn(0.8, 9.0)
                    val estPeakAccel = (estMeanAccel * 1.45).coerceIn(1.2, 14.0)
                    val estForceN = loadKg * (9.81 + estPeakAccel)
                    val estPowerW = estForceN * r.peakVelocity
                    val estRelPower = estPowerW / safeBodyWeight
                    val romCm = (r.romMeters * 100.0).toInt().coerceAtLeast(15)

                    val estMove1RM = matchedModel?.estimateOneRM(loadKg, r.peakVelocity, r.meanVelocity)
                        ?: (loadKg / ((140.0 - 28.5 * r.peakVelocity).coerceIn(35.0, 98.0) / 100.0)).coerceAtLeast(loadKg)

                    val colsX = listOf(36f, 214f, 394f)
                    val topRowLabels = listOf(
                        "VELOCIDAD PICO (VP)" to String.format(Locale.US, "%.2f m/s", r.peakVelocity),
                        "VELOCIDAD MEDIA (MV)" to String.format(Locale.US, "%.2f m/s", r.meanVelocity),
                        "VEL. PROPULSIVA (VMP)" to String.format(Locale.US, "%.2f m/s", estVmp)
                    )
                    val botRowLabels = listOf(
                        "POTENCIA MECÁNICA" to "${estPowerW.toInt()} W (${String.format(Locale.US, "%.1f", estRelPower)} W/kg)",
                        "DESPLAZAMIENTO (ROM)" to "$romCm cm",
                        "1RM EST. / CARGA" to "${estMove1RM.toInt()} kg (${loadKg.toInt()} kg)"
                    )

                    val row1LblY = p2CursorY + 41f
                    val row1ValY = p2CursorY + 54f
                    val row2LblY = p2CursorY + 70f
                    val row2ValY = p2CursorY + 83f

                    topRowLabels.forEachIndexed { cIdx, (lbl, valStr) ->
                        val x = colsX[cIdx]
                        textPaint.color = labelTextColor
                        textPaint.textSize = 7.4f
                        textPaint.typeface = Typeface.DEFAULT
                        c2.drawText(lbl, x, row1LblY, textPaint)

                        textPaint.color = if (cIdx == 0 && !phaseIsHill) accentHighlightColor else if (cIdx == 2 && phaseIsHill) Color.parseColor("#38BDF8") else primaryTextColor
                        textPaint.textSize = 10.2f
                        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                        c2.drawText(valStr, x, row1ValY, textPaint)
                    }

                    botRowLabels.forEachIndexed { cIdx, (lbl, valStr) ->
                        val x = colsX[cIdx]
                        textPaint.color = labelTextColor
                        textPaint.textSize = 7.4f
                        textPaint.typeface = Typeface.DEFAULT
                        c2.drawText(lbl, x, row2LblY, textPaint)

                        textPaint.color = primaryTextColor
                        textPaint.textSize = 9.8f
                        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                        c2.drawText(valStr, x, row2ValY, textPaint)
                    }

                    // Análisis y sugerencia técnica detallada en párrafo completo (hasta 3 líneas sin recortar)
                    val moveAdvice = movementAdvices.getOrNull(idx)?.recommendation
                    if (!moveAdvice.isNullOrBlank()) {
                        paint.color = Color.parseColor("#1E293B")
                        val advBox = RectF(34f, p2CursorY + 91f, 561f, p2CursorY + moveCardH - 7f)
                        c2.drawRoundRect(advBox, 5f, 5f, paint)

                        textPaint.color = if (phaseIsHill && isMixedDlpHillComplex) Color.parseColor("#7DD3FC") else accentHighlightColor
                        textPaint.textSize = 7.2f
                        textPaint.typeface = Typeface.DEFAULT
                        drawWrappedParagraph(c2, "💡 $moveAdvice", 42f, p2CursorY + 103f, 510f, 10.2f, textPaint)
                    }

                    p2CursorY += moveCardH + moveCardGap
                }

                p2CursorY += 4f
            }

            // 9C. Tarjeta de Interpretación Biomecánica & Recomendaciones Técnicas SIEMPRE AL FINAL DEL INFORME
            ensureSpaceOnPage(minInterpHeight, "⚡ INTERPRETACIÓN BIOMECÁNICA & RECOMENDACIONES TÉCNICAS")

            val interpTop = p2CursorY
            val interpBottomLimit = 804f
            val interpRect = RectF(20f, interpTop, 575f, interpBottomLimit)
            paint.color = Color.parseColor("#0F172A")
            paint.style = Paint.Style.FILL
            c2.drawRoundRect(interpRect, 8f, 8f, paint)
            paint.color = Color.parseColor("#1E293B")
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1f
            c2.drawRoundRect(interpRect, 8f, 8f, paint)
            paint.style = Paint.Style.FILL

            textPaint.color = Color.parseColor("#00FFCC")
            textPaint.textSize = 10.0f
            textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            c2.drawText("⚡ INTERPRETACIÓN BIOMECÁNICA & RECOMENDACIONES TÉCNICAS", 36f, interpTop + 20f, textPaint)

            paint.color = Color.parseColor("#334155")
            c2.drawLine(36f, interpTop + 27f, 559f, interpTop + 27f, paint)

            val eval = evaluateLift(
                peakVelocity = peakVelocity,
                loadKg = loadKg,
                pctOneRM = pctOneRM,
                horizontalDeviationCm = horizontalDeviationCm,
                relativeWattsPerKg = relativeWattsPerKg,
                peakForceN = peakForceN,
                workJoules = workJoules,
                timeToPeakMs = timeToPeakMs,
                rfdNPerSec = rfdNPerSec,
                multiReps = finalReps,
                exerciseName = exerciseName,
                isMixedDlpHillComplex = isMixedDlpHillComplex,
                exerciseSequenceNames = exerciseSequenceNames
            )

            val marginX = 36f
            val contentW = 523f
            var curY = interpTop + 42f

            // Barra Visual de Reserva de Velocidad
            val measuredMetric = if (usesPeakMetric) peakVelocity else (vmpVelocity ?: meanVelocity)
            val speedReserve = (measuredMetric - effectiveMvt).coerceAtLeast(0.0)
            val gaugeRect = RectF(marginX, curY - 7f, 559f, curY + 13f)
            paint.color = Color.parseColor("#1E293B")
            c2.drawRoundRect(gaugeRect, 5f, 5f, paint)

            val fillFrac = ((measuredMetric / (effectiveMvt * 1.6).coerceAtLeast(0.45)).toFloat()).coerceIn(0.12f, 1f)
            val fillRect = RectF(marginX, curY - 7f, marginX + contentW * fillFrac, curY + 13f)
            paint.color = if (speedReserve >= (if (usesPeakMetric) 0.25 else 0.15)) Color.parseColor("#2600FFCC") else Color.parseColor("#26F59E0B")
            c2.drawRoundRect(fillRect, 5f, 5f, paint)

            paint.color = Color.parseColor("#334155")
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 0.8f
            c2.drawRoundRect(gaugeRect, 5f, 5f, paint)
            paint.style = Paint.Style.FILL

            textPaint.color = Color.parseColor("#00FFCC")
            textPaint.textSize = 7.8f
            textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            val mvtBarText = if (usesPeakMetric) {
                String.format(
                    Locale.US,
                    "⚡ PERFIL VP (DLP): Vel. Pico %.2f m/s  |  Umbral 1RM (VP): %.2f m/s  |  Reserva: +%.2f m/s",
                    measuredMetric,
                    effectiveMvt,
                    speedReserve
                )
            } else {
                String.format(
                    Locale.US,
                    "⚡ PERFIL VMP (HILL): VMP %.2f m/s  |  Umbral 1RM (VMP): %.2f m/s  |  Reserva: +%.2f m/s",
                    measuredMetric,
                    effectiveMvt,
                    speedReserve
                )
            }
            c2.drawText(mvtBarText, marginX + 10f, curY + 6f, textPaint)
            curY += 28f

            // Bloque 1: Zona de Velocidad y Potencia
            textPaint.color = Color.parseColor("#00E5FF")
            textPaint.textSize = 8.6f
            textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            c2.drawText("• ZONA CINEMÁTICA: ${eval.velocityZoneTag}", marginX, curY, textPaint)
            curY += 12f

            textPaint.color = Color.parseColor("#E2E8F0")
            textPaint.textSize = 8.0f
            textPaint.typeface = Typeface.DEFAULT
            curY = drawWrappedParagraph(c2, eval.velocityZoneDetail, marginX + 10f, curY, contentW - 14f, 11f, textPaint)

            textPaint.color = Color.parseColor("#94A3B8")
            textPaint.textSize = 7.5f
            val potLine = "Potencia relativa: ${String.format(Locale.US, "%.1f", relativeWattsPerKg)} W/kg  |  Fuerza pico: ${peakForceN.toInt()} N  |  Trabajo: ${workJoules.toInt()} J"
            c2.drawText(potLine, marginX + 10f, curY + 2f, textPaint)
            curY += 16f

            // Bloque 2: Dinámica de Serie & Fatiga o Complex Mixto DLP + Hill
            val block2Title = if (isMultiRepOrComplex) "• ${eval.fatigueTag ?: "DINÁMICA DE SERIE & FATIGA"}" else "• CONTROL TÉCNICO: ${eval.driftTag}"
            textPaint.color = if (isMixedDlpHillComplex) Color.parseColor("#38BDF8") else Color.parseColor("#FFD600")
            textPaint.textSize = 8.6f
            textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            c2.drawText(block2Title, marginX, curY, textPaint)
            curY += 12f

            textPaint.color = Color.parseColor("#E2E8F0")
            textPaint.textSize = 8.0f
            textPaint.typeface = Typeface.DEFAULT
            val block2Detail = if (isMultiRepOrComplex && eval.fatigueDetail != null) eval.fatigueDetail else eval.driftDetail
            curY = drawWrappedParagraph(c2, block2Detail, marginX + 10f, curY, contentW - 14f, 11f, textPaint)

            textPaint.color = Color.parseColor("#94A3B8")
            textPaint.textSize = 7.5f
            val block2Sub = if (isMultiRepOrComplex) {
                "Control de barra: ${eval.driftTag}  |  Desvío: ${if (horizontalDeviationCm != null) "${String.format(Locale.US, "%.1f", horizontalDeviationCm)} cm" else "-- cm"}"
            } else {
                eval.rfdDetail
            }
            c2.drawText(block2Sub, marginX + 10f, curY + 2f, textPaint)
            curY += 16f

            // Bloque 3: Caja de Prescripción de Carga Práctica para la Próxima Serie
            val recBoxTop = curY
            if (interpBottomLimit - recBoxTop >= 36f) {
                textPaint.color = Color.parseColor("#F8FAFC")
                textPaint.textSize = 7.8f
                textPaint.typeface = Typeface.DEFAULT
                val estimatedRecLines = estimateWrappedLines(eval.loadRecommendation, contentW - 24f, textPaint)
                val recBoxHeight = (22f + estimatedRecLines * 11f + 10f)
                    .coerceAtLeast(40f)
                    .coerceAtMost((interpBottomLimit - recBoxTop - 10f).coerceAtLeast(36f))

                val recBox = RectF(marginX, recBoxTop, 559f, recBoxTop + recBoxHeight)
                paint.color = Color.parseColor("#1E293B")
                paint.style = Paint.Style.FILL
                c2.drawRoundRect(recBox, 6f, 6f, paint)
                paint.color = Color.parseColor("#00FFCC")
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 0.9f
                c2.drawRoundRect(recBox, 6f, 6f, paint)
                paint.style = Paint.Style.FILL

                textPaint.color = Color.parseColor("#00FFCC")
                textPaint.textSize = 8.2f
                textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                c2.drawText("🎯 PRESCRIPCIÓN PARA LA SIGUIENTE SERIE:", marginX + 12f, recBoxTop + 14f, textPaint)

                textPaint.color = Color.parseColor("#F8FAFC")
                textPaint.textSize = 7.8f
                textPaint.typeface = Typeface.DEFAULT
                drawWrappedParagraph(c2, eval.loadRecommendation, marginX + 12f, recBoxTop + 26f, contentW - 24f, 10.8f, textPaint)
            }

            finishContinuationPage(c2, activePage, currentPageNum)
        }

        // Guardar archivo PDF en almacenamiento interno accesible para informes
        val reportsDir = File(context.filesDir, "reports").apply { mkdirs() }
        val sanitizedAthlete = athleteName.replace(" ", "_").replace(Regex("[^a-zA-Z0-9_]"), "")
        val outputFile = File(reportsDir, "Informe_${sanitizedAthlete}_${System.currentTimeMillis()}.pdf")
        val outputStream = FileOutputStream(outputFile)
        pdfDocument.writeTo(outputStream)
        outputStream.flush()
        outputStream.close()
        pdfDocument.close()

        outputFile
    }

    /**
     * Detecta repeticiones y fases concéntricas continuas a partir de trackingPoints cuando
     * se analiza un video fuera de línea con varias repeticiones o complejos motores.
     */
    fun detectRepsFromTrackingPoints(points: List<VideoFrameTrackingPoint>): List<RepResult> {
        if (points.size < 6) return emptyList()
        val reps = mutableListOf<RepResult>()

        var inConcentric = false
        var phaseStartMs = 0L
        var phasePeakV = 0.0
        val phaseVelocities = mutableListOf<Double>()
        var phaseMinY = Float.MAX_VALUE
        var phaseMaxY = Float.MIN_VALUE

        for (pt in points) {
            val isConc = pt.isConcentric || pt.velocityMps > 0.22
            if (isConc) {
                if (!inConcentric) {
                    inConcentric = true
                    phaseStartMs = pt.timestampMs
                    phasePeakV = pt.velocityMps
                    phaseVelocities.clear()
                    phaseMinY = pt.y
                    phaseMaxY = pt.y
                }
                phaseVelocities.add(pt.velocityMps)
                if (pt.velocityMps > phasePeakV) phasePeakV = pt.velocityMps
                if (pt.y < phaseMinY) phaseMinY = pt.y
                if (pt.y > phaseMaxY) phaseMaxY = pt.y
            } else {
                if (inConcentric) {
                    inConcentric = false
                    val durationMs = (pt.timestampMs - phaseStartMs).coerceAtLeast(0L)
                    if (durationMs >= 140L && phasePeakV >= 0.28 && phaseVelocities.size >= 3) {
                        val meanV = phaseVelocities.average()
                        reps.add(
                            RepResult(
                                repNumber = reps.size + 1,
                                peakVelocity = phasePeakV,
                                meanVelocity = meanV,
                                romMeters = ((phaseMaxY - phaseMinY).toDouble() / 100.0).coerceAtLeast(0.12),
                                isCutoffReached = false,
                                velocityLossPercent = 0.0
                            )
                        )
                    }
                }
            }
        }

        if (inConcentric) {
            val durationMs = ((points.lastOrNull()?.timestampMs ?: phaseStartMs) - phaseStartMs).coerceAtLeast(0L)
            if (durationMs >= 140L && phasePeakV >= 0.28 && phaseVelocities.size >= 3) {
                reps.add(
                    RepResult(
                        repNumber = reps.size + 1,
                        peakVelocity = phasePeakV,
                        meanVelocity = phaseVelocities.average(),
                        romMeters = ((phaseMaxY - phaseMinY).toDouble() / 100.0).coerceAtLeast(0.12),
                        isCutoffReached = false,
                        velocityLossPercent = 0.0
                    )
                )
            }
        }

        if (reps.size > 1) {
            val bestPeak = reps.maxOfOrNull { it.peakVelocity } ?: 1.0
            return reps.mapIndexed { _, rep ->
                val loss = if (bestPeak > 0) ((bestPeak - rep.peakVelocity) / bestPeak * 100.0).coerceAtLeast(0.0) else 0.0
                rep.copy(velocityLossPercent = loss)
            }
        }
        return reps
    }

    /**
     * Estima la cantidad de líneas que ocupará un texto con ajuste de margen
     */
    private fun estimateWrappedLines(text: String, maxWidth: Float, paint: Paint): Int {
        var lines = 1
        val words = text.split(" ")
        var currentLine = StringBuilder()
        for (word in words) {
            val testLine = if (currentLine.isEmpty()) word else "$currentLine $word"
            if (paint.measureText(testLine) > maxWidth && currentLine.isNotEmpty()) {
                lines++
                currentLine = StringBuilder(word)
            } else {
                currentLine.append(if (currentLine.isEmpty()) word else " $word")
            }
        }
        return lines
    }

    /**
     * Recorta inteligentemente el fotograma centrándose en la zona de acción del levantamiento (Smart Crop)
     * para eliminar bandas negras en videos verticales (9:16), y dibuja sobre el fotograma la línea base de
     * despegue, la estela de trayectoria (Bar Path) hasta ese milisegundo y la mira sobre el disco.
     */
    private fun prepareSmartCroppedKeyframeBitmap(
        src: Bitmap,
        trackingPoints: List<VideoFrameTrackingPoint>,
        upToIndex: Int,
        startIndex: Int,
        accentColor: Int,
        targetAspect: Float,
        sourceFrameWidth: Int? = null,
        sourceFrameHeight: Int? = null,
        calibratedPlateRadius: Float? = null,
        maxDimPx: Int = 620
    ): Bitmap {
        val origW = src.width.coerceAtLeast(1)
        val origH = src.height.coerceAtLeast(1)

        // Escala de coordenadas desde el frame de análisis (ej. 480x640) al fotograma real del video (ej. 720x1280)
        val srcW = if (sourceFrameWidth != null && sourceFrameWidth > 0) sourceFrameWidth.toFloat() else origW.toFloat()
        val srcH = if (sourceFrameHeight != null && sourceFrameHeight > 0) sourceFrameHeight.toFloat() else origH.toFloat()
        val coordScale = maxOf(origW.toFloat() / srcW, origH.toFloat() / srcH)
        val offX = (origW - srcW * coordScale) / 2f
        val offY = (origH - srcH * coordScale) / 2f

        fun mapPtX(x: Float): Float = x * coordScale + offX
        fun mapPtY(y: Float): Float = y * coordScale + offY

        val mappedPlateR = if (calibratedPlateRadius != null && calibratedPlateRadius > 8f) {
            calibratedPlateRadius * coordScale
        } else {
            origW * 0.14f
        }

        val hasValidCoords = trackingPoints.isNotEmpty() &&
            upToIndex in trackingPoints.indices &&
            trackingPoints.maxOf { mapPtX(it.x) } <= origW * 1.25f &&
            trackingPoints.maxOf { mapPtY(it.y) } <= origH * 1.25f

        // Asegurar margen superior suficiente (headroom) para que el disco completo jamás se corte arriba
        // incluso en ejercicios sobre la cabeza (Snatch, Jerk, Overhead Squat)
        val topHeadroomPx = if (hasValidCoords) {
            val minBarY = trackingPoints.minOf { mapPtY(it.y) }
            val neededTopClearance = mappedPlateR * 1.35f + origH * 0.03f
            (neededTopClearance - minBarY).toInt().coerceIn((origH * 0.04f).toInt(), (origH * 0.24f).toInt())
        } else {
            (origH * 0.04f).toInt()
        }

        val baseBmp = Bitmap.createBitmap(origW, origH + topHeadroomPx, Bitmap.Config.ARGB_8888)
        val initCanvas = Canvas(baseBmp)
        initCanvas.drawColor(Color.parseColor("#0B111C"))
        initCanvas.drawBitmap(src, 0f, topHeadroomPx.toFloat(), null)

        val w = baseBmp.width.coerceAtLeast(1)
        val h = baseBmp.height.coerceAtLeast(1)

        var cropLeft = 0
        var cropTop = 0
        var cropW = w
        var cropH = h

        if (hasValidCoords) {
            val minX = trackingPoints.minOf { mapPtX(it.x) }
            val maxX = trackingPoints.maxOf { mapPtX(it.x) }
            val cx = ((minX + maxX) / 2f).coerceIn(0f, w.toFloat())

            val srcAspect = w.toFloat() / h.toFloat()
            if (srcAspect <= targetAspect) {
                cropW = w
                cropH = h
                cropLeft = 0
                cropTop = 0
            } else {
                cropH = h
                cropW = (h * targetAspect).toInt().coerceIn(1, w)
                cropLeft = (cx - cropW / 2f).toInt().coerceIn(0, (w - cropW).coerceAtLeast(0))
                cropTop = 0
            }

            // Dibujar detalles biomecánicos directamente sobre el fotograma extendido antes del escalado
            val bmpCanvas = Canvas(baseBmp)
            val strokeScale = (maxOf(cropW, cropH) / 360f).coerceAtLeast(1f)

            // 1. Línea horizontal punteada de referencia de despegue
            val sIdx = startIndex.coerceIn(0, trackingPoints.lastIndex)
            val startY = mapPtY(trackingPoints[sIdx].y) + topHeadroomPx
            val baseLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(150, 56, 189, 248)
                style = Paint.Style.STROKE
                strokeWidth = 2f * strokeScale
                pathEffect = DashPathEffect(floatArrayOf(10f * strokeScale, 8f * strokeScale), 0f)
            }
            bmpCanvas.drawLine(cropLeft.toFloat(), startY, (cropLeft + cropW).toFloat(), startY, baseLinePaint)

            // 2. Estela de la trayectoria (Bar Path) acumulada hasta este instante
            val fromIdx = minOf(sIdx, upToIndex)
            if (upToIndex > fromIdx) {
                val path = Path()
                var started = false
                for (k in fromIdx..upToIndex) {
                    val pt = trackingPoints[k]
                    val px = mapPtX(pt.x)
                    val py = mapPtY(pt.y) + topHeadroomPx
                    if (!started) {
                        path.moveTo(px, py)
                        started = true
                    } else {
                        val prev = trackingPoints[k - 1]
                        val jump = kotlin.math.hypot(px - mapPtX(prev.x), py - (mapPtY(prev.y) + topHeadroomPx))
                        if (jump > mappedPlateR * 2.4f) path.moveTo(px, py) else path.lineTo(px, py)
                    }
                }
                val glowPathPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(95, 0, 255, 204)
                    style = Paint.Style.STROKE
                    strokeWidth = 8.0f * strokeScale
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                }
                val corePathPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.parseColor("#00FFCC")
                    style = Paint.Style.STROKE
                    strokeWidth = 3.6f * strokeScale
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                }
                bmpCanvas.drawPath(path, glowPathPaint)
                bmpCanvas.drawPath(path, corePathPaint)
            }

            // 3. Contorno completo del disco calibrado + mira central sobre la posición exacta del disco
            val curPt = trackingPoints[upToIndex]
            val curX = mapPtX(curPt.x)
            val curY = mapPtY(curPt.y) + topHeadroomPx

            val discRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = accentColor
                style = Paint.Style.STROKE
                strokeWidth = 2.8f * strokeScale
                pathEffect = DashPathEffect(floatArrayOf(10f * strokeScale, 6f * strokeScale), 0f)
            }
            bmpCanvas.drawCircle(curX, curY, mappedPlateR, discRimPaint)

            val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(95, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
                style = Paint.Style.FILL
            }
            val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = accentColor
                style = Paint.Style.STROKE
                strokeWidth = 3.2f * strokeScale
            }
            val centerDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                style = Paint.Style.FILL
            }
            bmpCanvas.drawCircle(curX, curY, 13f * strokeScale, haloPaint)
            bmpCanvas.drawCircle(curX, curY, 8.5f * strokeScale, ringPaint)
            bmpCanvas.drawCircle(curX, curY, 3.5f * strokeScale, centerDotPaint)
        } else {
            // Si no hay coordenadas, aplicar Center-Crop suave a la proporción de la tarjeta
            val srcAspect = w.toFloat() / h.toFloat()
            if (srcAspect < targetAspect) {
                cropW = w
                cropH = (w / targetAspect).toInt().coerceIn(1, h)
                cropTop = ((h - cropH) / 2).coerceAtLeast(0)
            } else {
                cropH = h
                cropW = (h * targetAspect).toInt().coerceIn(1, w)
                cropLeft = ((w - cropW) / 2).coerceAtLeast(0)
            }
        }

        val croppedBmp = try {
            Bitmap.createBitmap(baseBmp, cropLeft, cropTop, cropW, cropH)
        } catch (e: Exception) {
            baseBmp
        }

        return preparePdfSafeBitmap(croppedBmp, maxDimPx = maxDimPx)
    }

    private fun preparePdfSafeBitmap(src: Bitmap, maxDimPx: Int = 480): Bitmap {
        val softBmp = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O && src.config == Bitmap.Config.HARDWARE) {
            src.copy(Bitmap.Config.ARGB_8888, false)
        } else if (src.config != Bitmap.Config.ARGB_8888) {
            src.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            src
        }
        val w = softBmp.width.coerceAtLeast(1)
        val h = softBmp.height.coerceAtLeast(1)
        val maxSide = maxOf(w, h)
        if (maxSide <= maxDimPx) return softBmp
        val scale = maxDimPx.toFloat() / maxSide.toFloat()
        val targetW = (w * scale).toInt().coerceAtLeast(1)
        val targetH = (h * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(softBmp, targetW, targetH, true)
    }

    suspend fun renderPdfPageToBitmap(pdfFile: File): Bitmap? =
        renderPdfAllPagesToBitmaps(pdfFile).firstOrNull()

    suspend fun renderPdfAllPagesToBitmaps(pdfFile: File): List<Bitmap> = withContext(Dispatchers.IO) {
        if (!pdfFile.exists()) return@withContext emptyList()
        var pfd: android.os.ParcelFileDescriptor? = null
        var renderer: android.graphics.pdf.PdfRenderer? = null
        val bitmaps = mutableListOf<Bitmap>()
        try {
            pfd = android.os.ParcelFileDescriptor.open(pdfFile, android.os.ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = android.graphics.pdf.PdfRenderer(pfd)
            for (pageIndex in 0 until renderer.pageCount) {
                var page: android.graphics.pdf.PdfRenderer.Page? = null
                try {
                    page = renderer.openPage(pageIndex)
                    val bmpW = (page.width * 2).coerceAtLeast(595)
                    val bmpH = (page.height * 2).coerceAtLeast(842)
                    val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(bitmap)
                    canvas.drawColor(Color.parseColor("#F8FAFC"))
                    page.render(bitmap, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bitmaps.add(bitmap)
                } finally {
                    try { page?.close() } catch (e: Exception) {}
                }
            }
            bitmaps
        } catch (e: Exception) {
            e.printStackTrace()
            bitmaps
        } finally {
            try { renderer?.close() } catch (e: Exception) {}
            try { pfd?.close() } catch (e: Exception) {}
        }
    }

    fun openOrSharePdf(context: Context, pdfFile: File) {
        val uri: Uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            pdfFile
        )

        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Informe Biomecánico VBTLab - ${pdfFile.nameWithoutExtension}")
            putExtra(Intent.EXTRA_TEXT, "Adjunto informe biomecánico detallado generado por VBTLab.")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }

        context.startActivity(Intent.createChooser(intent, "Compartir Informe PDF").apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        })
    }

    fun openPdfInExternalViewer(context: Context, pdfFile: File) {
        try {
            val uri: Uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                pdfFile
            )
            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/pdf")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NO_HISTORY)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(Intent.createChooser(viewIntent, "Abrir Informe PDF").apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            })
        } catch (e: Exception) {
            openOrSharePdf(context, pdfFile)
        }
    }

    private fun drawWrappedParagraph(
        canvas: Canvas,
        text: String,
        x: Float,
        startY: Float,
        maxWidth: Float,
        lineHeight: Float,
        paint: Paint
    ): Float {
        var currentY = startY
        val words = text.split(" ")
        var currentLine = StringBuilder()

        for (word in words) {
            val testLine = if (currentLine.isEmpty()) word else "$currentLine $word"
            val testWidth = paint.measureText(testLine)
            if (testWidth > maxWidth && currentLine.isNotEmpty()) {
                canvas.drawText(currentLine.toString(), x, currentY, paint)
                currentY += lineHeight
                currentLine = StringBuilder(word)
            } else {
                currentLine.append(if (currentLine.isEmpty()) word else " $word")
            }
        }
        if (currentLine.isNotEmpty()) {
            canvas.drawText(currentLine.toString(), x, currentY, paint)
            currentY += lineHeight
        }
        return currentY
    }

    data class BiomechanicalEvaluation(
        val velocityZoneTag: String,
        val velocityZoneDetail: String,
        val driftTag: String,
        val driftDetail: String,
        val rfdDetail: String,
        val fatigueTag: String? = null,
        val fatigueDetail: String? = null,
        val loadRecommendation: String
    )

    fun evaluateLift(
        peakVelocity: Double,
        loadKg: Double,
        pctOneRM: Double,
        horizontalDeviationCm: Double?,
        relativeWattsPerKg: Double,
        peakForceN: Double,
        workJoules: Double,
        timeToPeakMs: Long?,
        rfdNPerSec: Int?,
        multiReps: List<RepResult> = emptyList(),
        exerciseName: String = "",
        isMixedDlpHillComplex: Boolean = false,
        exerciseSequenceNames: List<String> = emptyList()
    ): BiomechanicalEvaluation {
        val (velTag, velDetail) = when {
            peakVelocity >= 2.20 -> Pair(
                "VELOCIDAD EXPLOSIVA ALTA (VP ≥ 2.20 m/s)",
                "Excelente aceleración y transmisión de potencia neuromuscular en el tirón. La barra aceleró fluidamente y sin puntos de desaceleración temprana, generando alta transferencia de potencia."
            )
            peakVelocity >= 1.70 -> Pair(
                "FUERZA-POTENCIA ÓPTIMA (VP 1.70 - 2.19 m/s)",
                "Desplazamiento vertical sólido y controlado para ${loadKg.toInt()} kg (~${pctOneRM.toInt()}% 1RM). Gran sincronización concéntrica y reclutamiento motor coordinado."
            )
            else -> Pair(
                "FUERZA MÁXIMA / CONTROL DE CARGA (VP < 1.70 m/s)",
                "Ejecución en zona de fuerza controlada o carga alta. Demanda elevada de reclutamiento neuromuscular, estabilidad articular y tiempo bajo tensión mecánica."
            )
        }

        val drift = horizontalDeviationCm ?: 0.0
        val (driftTag, driftDetail) = when {
            drift <= 10.0 -> Pair(
                "TRAYECTORIA VERTICAL EFICIENTE (${String.format(Locale.US, "%.1f", drift)} cm)",
                "Desvío horizontal mínimo. La barra se mantuvo perfectamente alineada con el centro de gravedad corporal, optimizando el trabajo mecánico y la estabilidad."
            )
            drift <= 18.0 -> Pair(
                "TRAYECTORIA CONTROLADA (${String.format(Locale.US, "%.1f", drift)} cm)",
                "Desvío moderado hacia adelante. Se sugiere enfatizar codos altos en el tirón y mantener la barra próxima al cuerpo en la fase de extensión."
            )
            else -> Pair(
                "DESVÍO HORIZONTAL ELEVADO (${String.format(Locale.US, "%.1f", drift)} cm)",
                "La barra se alejó del eje vertical. Trabajar en extensiones verticales completas evitando proyectar la cadera horizontalmente hacia la barra."
            )
        }

        val rfdStr = "Tiempo a Vel. Pico: ${timeToPeakMs ?: "--"} ms | RFD: ${rfdNPerSec ?: "--"} N/s | Potencia: ${String.format(Locale.US, "%.1f", relativeWattsPerKg)} W/kg"

        var fatigueTag: String? = null
        var fatigueDetail: String? = null

        if (multiReps.size > 1) {
            val bestPeak = multiReps.maxOfOrNull { it.peakVelocity } ?: peakVelocity
            val lastPeak = multiReps.last().peakVelocity
            val lossPct = if (bestPeak > 0) ((bestPeak - lastPeak) / bestPeak * 100.0).coerceAtLeast(0.0) else 0.0
            val isComplex = exerciseName.contains("Complex", ignoreCase = true) || exerciseName.contains("+") || exerciseSequenceNames.size > 1

            if (isMixedDlpHillComplex) {
                fatigueTag = "COMPLEX MIXTO DLP + LEY DE HILL (Diferencia de velocidad esperada)"
                fatigueDetail = "Este complex combina levantamientos olímpicos balísticos (DLP, evaluados por Velocidad Pico ≥ 1.65 m/s) con ejercicios de fuerza controlada (Ley de Hill, evaluados por VMP con umbral 1RM ~0.30-0.35 m/s). Por ello, la menor velocidad pico registrada en la fase de Ley de Hill NO representa fatiga excesiva ni un problema técnico, sino la naturaleza biomecánica distinta de ambos patrones motores. Evalúa cada movimiento según su propia tarjeta individual."
            } else if (isComplex) {
                fatigueTag = "DINÁMICA DE SERIE & FATIGA: TRANSICIÓN EN COMPLEX (-${String.format(Locale.US, "%.1f", lossPct)}%)"
                fatigueDetail = when {
                    lossPct <= 10.0 -> "Excelente retención de velocidad entre los movimientos del complex. La transferencia del tirón hacia la recepción o segundo ejercicio fue inmediata y altamente dinámica."
                    lossPct <= 20.0 -> "Pérdida moderada de velocidad en el encadenamiento del complex. Asegurar fijar bien la posición intermedia y respirar antes de iniciar la segunda fase."
                    else -> "Fatiga acusada entre ejercicios de la misma familia (-${String.format(Locale.US, "%.1f", lossPct)}%). Se recomienda reducir 5-10% la carga o aumentar el descanso a 3-4 min para sostener la explosividad."
                }
            } else {
                fatigueTag = "FATIGA INTRASERIE VBT (-${String.format(Locale.US, "%.1f", lossPct)}%)"
                fatigueDetail = when {
                    lossPct <= 10.0 -> "Pérdida mínima (<10%). Estímulo de potencia pura y velocidad máxima sin fatiga metabólica acumulada. Ideal para velocidad y técnica limpia."
                    lossPct <= 20.0 -> "Pérdida moderada (10-20%). Zona óptima de volumen y desarrollo de fuerza-velocidad. La velocidad se mantuvo dentro del rango funcional recomendado."
                    else -> "Pérdida elevada (>20%). Fatiga neuromuscular y metabólica significativa. Se recomienda detener la serie o respetar mayor recuperación para evitar fallos técnicos."
                }
            }
        }

        val loadRec = when {
            isMixedDlpHillComplex -> {
                if (pctOneRM < 75.0 && peakVelocity >= 2.0) {
                    "Complex mixto (DLP + Ley de Hill) ejecutado con amplia reserva en ambos patrones. Puedes mantener ${loadKg.toInt()} kg para pulir ritmo y transiciones, o progresar +2.5 kg a +5.0 kg con pausas de 2-3 min entre series."
                } else if (pctOneRM <= 85.0) {
                    "Excelente zona de trabajo para complex mixto (${loadKg.toInt()} kg, ~${pctOneRM.toInt()}% 1RM en el movimiento olímpico). Mantén esta carga con 2-3 min de descanso para consolidar transferencia de fuerza y estabilidad."
                } else {
                    "Complex en intensidad submáxima (>85% 1RM). Respeta 3-4 min de recuperación completa entre series para preservar la explosividad del movimiento DLP y la solidez técnica en la fase de Ley de Hill."
                }
            }
            multiReps.size > 1 -> {
                val bestPeak = multiReps.maxOfOrNull { it.peakVelocity } ?: peakVelocity
                val lastPeak = multiReps.last().peakVelocity
                val lossPct = if (bestPeak > 0) ((bestPeak - lastPeak) / bestPeak * 100.0).coerceAtLeast(0.0) else 0.0
                if (lossPct > 20.0) {
                    "Descanso de 3 a 4 minutos antes de la siguiente serie o reducir 2.5-5.0 kg para mantener la velocidad pico por encima del umbral técnico."
                } else if (lossPct < 8.0 && pctOneRM < 80.0) {
                    "Gran reserva de velocidad en la serie (pérdida < 8%). Puedes incrementar de 2.5 kg a 5.0 kg en la próxima serie con total seguridad."
                } else {
                    "Carga y volumen equilibrados. Mantener los ${loadKg.toInt()} kg para la siguiente serie para consolidar la técnica y potencia."
                }
            }
            pctOneRM < 70.0 && peakVelocity > 2.0 -> "Incrementar carga (+2.5 kg a +5.0 kg): La velocidad y aceleración explosiva demuestran gran reserva neuromuscular para admitir mayor peso sin perder dinamismo."
            pctOneRM in 70.0..85.0 -> "Mantener carga actual: Estás en la franja ideal de Potencia Máxima (70-85% 1RM). Mantén este peso para consolidar adaptaciones neuromusculares rápidas."
            else -> "Carga límite / submáxima (>85% 1RM): Reclutamiento neuromuscular máximo. No incrementar carga y respetar de 3 a 5 min de descanso entre series para evitar fatiga."
        }

        return BiomechanicalEvaluation(
            velocityZoneTag = velTag,
            velocityZoneDetail = velDetail,
            driftTag = driftTag,
            driftDetail = driftDetail,
            rfdDetail = rfdStr,
            fatigueTag = fatigueTag,
            fatigueDetail = fatigueDetail,
            loadRecommendation = loadRec
        )
    }
}
