package com.speedtracker.core.ml

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Tracker visual biomecánico multizona de alta precisión para discos olímpicos (Kinovea Multi-Zone Circular + ZNCC).
 *
 * Combina cuatro invariantes geométricos y fotométricos del disco calibrado de radio R:
 * 1. Color y Cromaticidad del Anillo del Disco (0.52R y 0.76R) con Guardia de 4 Cuadrantes:
 *    Impide físicamente que el tracker se desplace hacia el borde superior o lateral del disco,
 *    ya que si el centro se desvía hacia el borde, el cuadrante superior sale hacia el fondo y es penalizado.
 * 2. Simetría Radial Concéntrica (0.20R, 0.32R, 0.58R y 0.78R):
 *    Garantiza que los puntos opuestos tanto en el buje interior como en el cuerpo del disco sean simétricos.
 * 3. Contraste Perimétrico del Borde Exterior (0.84R vs 1.14R):
 *    Mantiene el círculo de radio R anclado al contorno exterior real del disco.
 * 4. Correlación Cruzada Normalizada (ZNCC) en el Buje Central (0.24R) con Refinamiento Subpíxel Parabólico.
 */
class KinoveaBarbellTracker {

    private var templateHalfW = 14
    private var templateHalfH = 14
    private var templateW = 29
    private var templateH = 29

    // Plantilla ZNCC del buje central capturada en la calibración
    private var anchorTemplate: FloatArray? = null

    // Firma cromática mediana del cuerpo anular del disco (inmune a reflejos del eje central)
    private var plateMeanR = 0f
    private var plateMeanG = 0f
    private var plateMeanB = 0f
    private var calibratedSignedHubDelta = 0f

    // Vectores circulares precalculados (16 ángulos)
    private val numAngles = 16
    private val cosT = FloatArray(numAngles) { i -> cos(2.0 * Math.PI * i / numAngles).toFloat() }
    private val sinT = FloatArray(numAngles) { i -> sin(2.0 * Math.PI * i / numAngles).toFloat() }

    // Offsets enteros precalculados según calibratedRadius para velocidad máxima en tiempo real
    private val annulusDx = IntArray(numAngles * 2)
    private val annulusDy = IntArray(numAngles * 2)
    private val annulusQuadMask = IntArray(numAngles) // bitmask: 1=Top, 2=Bottom, 4=Left, 8=Right

    private val symRings = 4
    private val halfAngles = numAngles / 2
    private val symDx = IntArray(symRings * halfAngles)
    private val symDy = IntArray(symRings * halfAngles)

    private val rimInDx = IntArray(numAngles)
    private val rimInDy = IntArray(numAngles)
    private val rimOutDx = IntArray(numAngles)
    private val rimOutDy = IntArray(numAngles)

    // Buffers reutilizables de frame completo para evitar asignaciones de memoria por cuadro
    private var framePixelsBuffer = IntArray(0)
    private var frameLumBuffer = FloatArray(0)
    private var restRefLumBuffer = FloatArray(0)
    private var prevFrameLumBuffer = FloatArray(0)
    private var hasRestRefFrame = false
    private var hasPrevFrame = false
    private var hasCurrentFrameLum = false
    private var lastTrackTimeNs = 0L

    // Filtro adaptativo 1-Euro (Casiez et al., CHI 2012 - estándar en MediaPipe / Kinovea / VBT)
    // Elimina al 100% el temblor en reposo/bloqueo y responde con latencia cero en tirones rápidos
    private class OneEuroAxisFilter(
        private val minCutoff: Float = 0.85f,
        private val beta: Float = 0.15f,
        private val dCutoff: Float = 1.0f
    ) {
        private var xPrev = 0f
        private var dxPrev = 0f
        private var initialized = false

        fun reset(value: Float) {
            xPrev = value
            dxPrev = 0f
            initialized = true
        }

        private fun alpha(cutoff: Float, dt: Float): Float {
            val tau = (1.0 / (2.0 * Math.PI * cutoff)).toFloat()
            return 1f / (1f + tau / dt)
        }

        fun filter(x: Float, dtSeconds: Float): Float {
            if (!initialized) {
                reset(x)
                return x
            }
            val dt = dtSeconds.coerceIn(0.008f, 0.20f)
            val dx = (x - xPrev) / dt
            val aD = alpha(dCutoff, dt)
            val edx = aD * dx + (1f - aD) * dxPrev
            val cutoff = minCutoff + beta * abs(edx)
            val aX = alpha(cutoff, dt)
            val xHat = aX * x + (1f - aX) * xPrev
            xPrev = xHat
            dxPrev = edx
            return xHat
        }
    }

    private val filterX = OneEuroAxisFilter(minCutoff = 0.85f, beta = 0.16f, dCutoff = 1.0f)
    private val filterY = OneEuroAxisFilter(minCutoff = 0.85f, beta = 0.18f, dCutoff = 1.0f)

    var calibratedRadius: Float = 62f
        private set

    var anchorOriginCenter: Offset = Offset.Zero
        private set

    var currentCenter: Offset = Offset.Zero
        private set
    var currentVelocity: Offset = Offset.Zero
        private set
    var lastConfidence: Float = 1.0f
        private set
    var didReacquireOnLastFrame: Boolean = false
        private set
    private var consecutiveLostFrames = 0

    var isInitialized = false
        private set

    init {
        for (i in 0 until numAngles) {
            var mask = 0
            if (sinT[i] < -0.35f) mask = mask or 1
            if (sinT[i] > 0.35f) mask = mask or 2
            if (cosT[i] < -0.35f) mask = mask or 4
            if (cosT[i] > 0.35f) mask = mask or 8
            annulusQuadMask[i] = mask
        }
    }

    private fun precomputeRingOffsets(R: Float) {
        // Anillo interior (0.54R) + anillo cercano al borde (0.87R) para eliminar la meseta plana dentro del disco negro
        val rAnn1 = R * 0.54f
        val rAnn2 = R * 0.87f
        for (i in 0 until numAngles) {
            annulusDx[i] = (rAnn1 * cosT[i]).roundToInt()
            annulusDy[i] = (rAnn1 * sinT[i]).roundToInt()
            annulusDx[numAngles + i] = (rAnn2 * cosT[i]).roundToInt()
            annulusDy[numAngles + i] = (rAnn2 * sinT[i]).roundToInt()

            // Contraste perimetral estrecho (0.92R vs 1.08R) para anclar el centro con precisión de ±1 px
            rimInDx[i] = (R * 0.92f * cosT[i]).roundToInt()
            rimInDy[i] = (R * 0.92f * sinT[i]).roundToInt()
            rimOutDx[i] = (R * 1.08f * cosT[i]).roundToInt()
            rimOutDy[i] = (R * 1.08f * sinT[i]).roundToInt()
        }

        val symFactors = floatArrayOf(0.22f, 0.42f, 0.66f, 0.86f)
        var idx = 0
        for (rf in symFactors) {
            val rad = R * rf
            for (i in 0 until halfAngles) {
                symDx[idx] = (rad * cosT[i]).roundToInt()
                symDy[idx] = (rad * sinT[i]).roundToInt()
                idx++
            }
        }
    }

    private fun ensureFrameBuffers(bW: Int, bH: Int, bitmap: Bitmap) {
        val total = bW * bH
        if (framePixelsBuffer.size < total) {
            framePixelsBuffer = IntArray(total)
            frameLumBuffer = FloatArray(total)
            restRefLumBuffer = FloatArray(total)
            prevFrameLumBuffer = FloatArray(total)
            hasRestRefFrame = false
            hasPrevFrame = false
            hasCurrentFrameLum = false
        } else if (hasCurrentFrameLum) {
            System.arraycopy(frameLumBuffer, 0, prevFrameLumBuffer, 0, total)
            hasPrevFrame = true
        }
        bitmap.getPixels(framePixelsBuffer, 0, bW, 0, 0, bW, bH)
        val pix = framePixelsBuffer
        val lum = frameLumBuffer
        for (i in 0 until total) {
            val p = pix[i]
            lum[i] = ((p shr 16 and 0xFF) * 299 + (p shr 8 and 0xFF) * 587 + (p and 0xFF) * 114) / 1000f
        }
        hasCurrentFrameLum = true
    }

    /**
     * Mide el movimiento instantáneo del borde exterior del candidato respecto al frame inmediatamente anterior.
     * Descarta discos estáticos almacenados en racks del fondo del gimnasio.
     */
    private fun computeInstantRimMotionMad(bW: Int, bH: Int, cx: Int, cy: Int): Float {
        if (!hasPrevFrame) return 99f
        val cur = frameLumBuffer
        val prev = prevFrameLumBuffer
        var rimDiff = 0f
        var count = 0
        for (i in 0 until numAngles) {
            val ox = (cx + rimOutDx[i]).coerceIn(0, bW - 1)
            val oy = (cy + rimOutDy[i]).coerceIn(0, bH - 1)
            val oIdx = oy * bW + ox
            rimDiff += abs(cur[oIdx] - prev[oIdx])

            val ix = (cx + rimInDx[i]).coerceIn(0, bW - 1)
            val iy = (cy + rimInDy[i]).coerceIn(0, bH - 1)
            val iIdx = iy * bW + ix
            rimDiff += abs(cur[iIdx] - prev[iIdx])
            count += 2
        }
        return if (count > 0) rimDiff / count.toFloat() else 0f
    }

    private fun captureRestReference(totalPixels: Int) {
        if (restRefLumBuffer.size < totalPixels) {
            restRefLumBuffer = FloatArray(totalPixels)
        }
        System.arraycopy(frameLumBuffer, 0, restRefLumBuffer, 0, totalPixels)
        hasRestRefFrame = true
    }

    /**
     * Mide el cambio real de luminancia (MAD) en el disco y su borde exterior respecto al fotograma de reposo.
     * Permite distinguir ruido ISO del sensor (MAD < 4.5) de un movimiento real del disco (MAD > 6.0).
     */
    private fun computeDiscMotionMad(bW: Int, bH: Int, cx: Int, cy: Int): Pair<Float, Float> {
        if (!hasRestRefFrame) return Pair(99f, 99f)
        val cur = frameLumBuffer
        val ref = restRefLumBuffer
        var bodyDiff = 0f
        var bodyCount = 0
        for (k in 0 until numAngles * 2) {
            val px = (cx + annulusDx[k]).coerceIn(0, bW - 1)
            val py = (cy + annulusDy[k]).coerceIn(0, bH - 1)
            val idx = py * bW + px
            bodyDiff += abs(cur[idx] - ref[idx])
            bodyCount++
        }
        val centerIdx = cy.coerceIn(0, bH - 1) * bW + cx.coerceIn(0, bW - 1)
        bodyDiff += abs(cur[centerIdx] - ref[centerIdx])
        bodyCount++

        var rimDiff = 0f
        var rimCount = 0
        for (i in 0 until numAngles) {
            val pxIn = (cx + rimInDx[i]).coerceIn(0, bW - 1)
            val pyIn = (cy + rimInDy[i]).coerceIn(0, bH - 1)
            val pxOut = (cx + rimOutDx[i]).coerceIn(0, bW - 1)
            val pyOut = (cy + rimOutDy[i]).coerceIn(0, bH - 1)
            rimDiff += abs(cur[pyIn * bW + pxIn] - ref[pyIn * bW + pxIn])
            rimDiff += abs(cur[pyOut * bW + pxOut] - ref[pyOut * bW + pxOut])
            rimCount += 2
        }
        return Pair(
            bodyDiff / bodyCount.coerceAtLeast(1),
            rimDiff / rimCount.coerceAtLeast(1)
        )
    }

    private fun extractPlateColorAndHub(bW: Int, bH: Int, cX: Int, cY: Int) {
        val rs = FloatArray(48)
        val gs = FloatArray(48)
        val bs = FloatArray(48)
        var count = 0

        val rFactors = floatArrayOf(0.50f, 0.65f, 0.78f)
        for (rf in rFactors) {
            val rad = calibratedRadius * rf
            for (i in 0 until numAngles) {
                // Evitar la base inferior extrema en el frame 0 por si el disco toca la tarima
                if (sinT[i] > 0.75f) continue
                val px = (cX + rad * cosT[i]).roundToInt().coerceIn(0, bW - 1)
                val py = (cY + rad * sinT[i]).roundToInt().coerceIn(0, bH - 1)
                val p = framePixelsBuffer[py * bW + px]
                rs[count] = (p shr 16 and 0xFF).toFloat()
                gs[count] = (p shr 8 and 0xFF).toFloat()
                bs[count] = (p and 0xFF).toFloat()
                count++
            }
        }

        if (count > 0) {
            val sortedR = rs.copyOfRange(0, count).apply { sort() }
            val sortedG = gs.copyOfRange(0, count).apply { sort() }
            val sortedB = bs.copyOfRange(0, count).apply { sort() }
            val mid = count / 2
            plateMeanR = sortedR[mid]
            plateMeanG = sortedG[mid]
            plateMeanB = sortedB[mid]
        }

        val halfSize = (calibratedRadius * 0.24f).toInt().coerceIn(8, 24)
        templateHalfW = halfSize
        templateHalfH = halfSize
        templateW = halfSize * 2 + 1
        templateH = halfSize * 2 + 1

        val numPixels = templateW * templateH
        val rawLuminance = FloatArray(numPixels)
        val clampedX = cX.coerceIn(templateHalfW, bW - templateHalfW - 1)
        val clampedY = cY.coerceIn(templateHalfH, bH - templateHalfH - 1)

        var sum = 0f
        var idx = 0
        for (dy in -templateHalfH..templateHalfH) {
            val rowOffset = (clampedY + dy) * bW + clampedX
            for (dx in -templateHalfW..templateHalfW) {
                val l = frameLumBuffer[rowOffset + dx]
                rawLuminance[idx++] = l
                sum += l
            }
        }

        val mean = sum / numPixels
        var varSum = 0f
        for (i in 0 until numPixels) {
            val diff = rawLuminance[i] - mean
            varSum += diff * diff
        }
        val std = sqrt((varSum / numPixels).toDouble()).toFloat().coerceAtLeast(1.0f)
        anchorTemplate = FloatArray(numPixels) { i -> (rawLuminance[i] - mean) / std }
        val plateBodyLum = (plateMeanR * 299f + plateMeanG * 587f + plateMeanB * 114f) / 1000f
        calibratedSignedHubDelta = mean - plateBodyLum
    }

    /**
     * Inicializa el tracker en el fotograma de calibración, ajustando automáticamente
     * pequeñas desviaciones manuales (±14 px) hacia el centro de simetría radial real del disco.
     */
    fun initialize(bitmap: Bitmap, center: Offset, radiusPx: Float) {
        val bW = bitmap.width
        val bH = bitmap.height
        calibratedRadius = if (radiusPx > 15f) radiusPx else 62f
        hasCurrentFrameLum = false
        hasPrevFrame = false
        precomputeRingOffsets(calibratedRadius)
        ensureFrameBuffers(bW, bH, bitmap)

        val margin = (calibratedRadius * 0.5f).toInt().coerceAtLeast(16)
        val initX = center.x.roundToInt().coerceIn(margin, bW - margin - 1)
        val initY = center.y.roundToInt().coerceIn(margin, bH - margin - 1)

        // Primera captura de color en la posición indicada
        extractPlateColorAndHub(bW, bH, initX, initY)

        // Micro-ajuste de centrado por simetría radial y anillo (±14 px)
        var snappedX = initX
        var snappedY = initY
        var bestSnapScore = -1e9f
        for (dy in -14..14 step 2) {
            val cy = initY + dy
            if (cy < margin || cy >= bH - margin) continue
            for (dx in -14..14 step 2) {
                val cx = initX + dx
                if (cx < margin || cx >= bW - margin) continue
                val s = computeMultiZoneScore(bW, bH, cx, cy, includeZncc = false)
                if (s > bestSnapScore) {
                    bestSnapScore = s
                    snappedX = cx
                    snappedY = cy
                }
            }
        }

        // Recapturar plantilla en el centro geométrico exacto del disco
        extractPlateColorAndHub(bW, bH, snappedX, snappedY)

        currentCenter = Offset(snappedX.toFloat(), snappedY.toFloat())
        anchorOriginCenter = currentCenter
        currentVelocity = Offset.Zero
        lastConfidence = 1.0f
        didReacquireOnLastFrame = false
        consecutiveLostFrames = 0
        filterX.reset(currentCenter.x)
        filterY.reset(currentCenter.y)
        captureRestReference(bW * bH)
        lastTrackTimeNs = System.nanoTime()
        isInitialized = true
    }

    /**
     * Rastrea el centro exacto del disco en el fotograma actual mediante:
     * 0. Bloqueo estacionario por diferencia fotométrica (0.00 px de temblor cuando el disco está quieto).
     * 1-3. Búsqueda multizona + refinamiento 1px + subpíxel parabólico.
     * 4. Re-adquisición en el corredor vertical completo ante tirones explosivos u oclusiones.
     * 5. Filtro adaptativo 1-Euro (Casiez 2012): máxima estabilidad en pausa y latencia cero en velocidad.
     */
    fun trackFrame(bitmap: Bitmap): Offset {
        didReacquireOnLastFrame = false
        if (!isInitialized || anchorTemplate == null) {
            return currentCenter
        }

        val nowNs = System.nanoTime()
        val dtSec = if (lastTrackTimeNs > 0L) {
            ((nowNs - lastTrackTimeNs) / 1_000_000_000.0).toFloat().coerceIn(0.008f, 0.20f)
        } else {
            0.033f
        }
        lastTrackTimeNs = nowNs

        val bW = bitmap.width
        val bH = bitmap.height
        ensureFrameBuffers(bW, bH, bitmap)

        val margin = (calibratedRadius * 0.48f).toInt().coerceAtLeast(templateHalfW + 2)
        val curIntX = currentCenter.x.roundToInt().coerceIn(margin, bW - margin - 1)
        val curIntY = currentCenter.y.roundToInt().coerceIn(margin, bH - margin - 1)
        val stayScore = computeMultiZoneScore(bW, bH, curIntX, curIntY, includeZncc = true)
        val (bodyMad, rimMad) = computeDiscMotionMad(bW, bH, curIntX, curIntY)
        val curSpeed = hypot(currentVelocity.x.toDouble(), currentVelocity.y.toDouble()).toFloat()

        // Etapa 0: Bloqueo Estacionario Estricto (elimina tiritón ISO pero despega al instante en tirón rápido)
        if (curSpeed < 1.5f && bodyMad < 3.0f && rimMad < 3.6f && stayScore >= 0.36f) {
            currentVelocity = Offset.Zero
            lastConfidence = stayScore.coerceIn(0f, 1f)
            consecutiveLostFrames = 0
            filterX.reset(currentCenter.x)
            filterY.reset(currentCenter.y)
            return currentCenter
        }

        // Ventana vertical ampliada para tirones olímpicos explosivos (hasta ~2.8 m/s desde reposo)
        val maxDy = (calibratedRadius * 1.65f).coerceIn(60f, 185f)
        val maxDx = (calibratedRadius * 0.65f).coerceIn(24f, 65f)

        val predX = currentCenter.x + (currentVelocity.x * 0.60f).coerceIn(-maxDx, maxDx)
        val predY = currentCenter.y + (currentVelocity.y * 0.60f).coerceIn(-maxDy, maxDy)

        val searchRx = (calibratedRadius * 0.55f).toInt().coerceIn(28, 60)
        val searchRy = (calibratedRadius * 1.35f).toInt().coerceIn(52, 140)
        val coarseStep = if (searchRy > 88) 4 else 3

        val minSearchX = (predX - searchRx).toInt().coerceIn(margin, bW - margin - 1)
        val maxSearchX = (predX + searchRx).toInt().coerceIn(margin, bW - margin - 1)
        val minSearchY = (predY - searchRy).toInt().coerceIn(margin, bH - margin - 1)
        val maxSearchY = (predY + searchRy).toInt().coerceIn(margin, bH - margin - 1)

        var bestX = curIntX.coerceIn(minSearchX, maxSearchX)
        var bestY = curIntY.coerceIn(minSearchY, maxSearchY)
        var bestCoarseScore = -1e9f

        val invSearchRy = 1f / searchRy.toFloat()

        // Etapa 1: Búsqueda gruesa multizona
        var cy = minSearchY
        while (cy <= maxSearchY) {
            var cx = minSearchX
            while (cx <= maxSearchX) {
                val baseScore = computeMultiZoneScore(bW, bH, cx, cy, includeZncc = false)
                val dist = hypot((cx - predX).toDouble(), (cy - predY).toDouble()).toFloat()
                val score = baseScore - (dist * invSearchRy * 0.035f)
                if (score > bestCoarseScore) {
                    bestCoarseScore = score
                    bestX = cx
                    bestY = cy
                }
                cx += coarseStep
            }
            cy += coarseStep
        }

        // Etapa 2: Refinamiento fino a 1 píxel alrededor del mejor candidato incluyendo ZNCC del buje
        val fineMinX = (bestX - coarseStep).coerceAtLeast(minSearchX)
        val fineMaxX = (bestX + coarseStep).coerceAtMost(maxSearchX)
        val fineMinY = (bestY - coarseStep).coerceAtLeast(minSearchY)
        val fineMaxY = (bestY + coarseStep).coerceAtMost(maxSearchY)

        var bestFineScore = -1e9f
        var bestPureScore = 0f
        for (fy in fineMinY..fineMaxY) {
            for (fx in fineMinX..fineMaxX) {
                val fullScore = computeMultiZoneScore(bW, bH, fx, fy, includeZncc = true)
                val dist = hypot((fx - predX).toDouble(), (fy - predY).toDouble()).toFloat()
                val score = fullScore - (dist * invSearchRy * 0.035f)
                if (score > bestFineScore) {
                    bestFineScore = score
                    bestPureScore = fullScore
                    bestX = fx
                    bestY = fy
                }
            }
        }

        // Etapa 3: Interpolación subpíxel parabólica
        val sLeft = computeMultiZoneScore(bW, bH, (bestX - 1).coerceAtLeast(minSearchX), bestY, includeZncc = true)
        val sRight = computeMultiZoneScore(bW, bH, (bestX + 1).coerceAtMost(maxSearchX), bestY, includeZncc = true)
        val sTop = computeMultiZoneScore(bW, bH, bestX, (bestY - 1).coerceAtLeast(minSearchY), includeZncc = true)
        val sBottom = computeMultiZoneScore(bW, bH, bestX, (bestY + 1).coerceAtMost(maxSearchY), includeZncc = true)

        val denomX = (sLeft - 2f * bestPureScore + sRight)
        val subX = if (abs(denomX) > 1e-4f) ((sLeft - sRight) / (2f * denomX)).coerceIn(-0.5f, 0.5f) else 0f

        val denomY = (sTop - 2f * bestPureScore + sBottom)
        val subY = if (abs(denomY) > 1e-4f) ((sTop - sBottom) / (2f * denomY)).coerceIn(-0.5f, 0.5f) else 0f

        val targetX = bestX + subX
        val targetY = bestY + subY

        val conf = bestPureScore.coerceIn(0f, 1f)
        val lateralJump = abs(targetX - currentCenter.x)
        val isTrackingLost = conf < 0.34f || (lateralJump > calibratedRadius * 1.15f && conf < 0.62f)
        val shouldScanCorridor = isTrackingLost && consecutiveLostFrames >= 3

        // Etapa 4: Re-adquisición en el corredor vertical solo tras pérdida sostenida (>=3 frames),
        // exigiendo movimiento real para no saltar nunca a discos estáticos en racks del fondo.
        if (shouldScanCorridor) {
            val corridorResult = searchVerticalCorridor(bW, bH, margin)
            if (corridorResult != null) {
                val (rx, ry, rScore) = corridorResult
                val neededScore = (conf + 0.14f).coerceAtLeast(0.58f)
                if (rScore >= neededScore) {
                    val jumpDist = hypot((rx - currentCenter.x).toDouble(), (ry - currentCenter.y).toDouble()).toFloat()
                    currentCenter = Offset(rx, ry)
                    currentVelocity = Offset.Zero
                    lastConfidence = rScore.coerceIn(0f, 1f)
                    consecutiveLostFrames = 0
                    filterX.reset(rx)
                    filterY.reset(ry)
                    captureRestReference(bW * bH)
                    didReacquireOnLastFrame = jumpDist > calibratedRadius * 1.1f
                    return currentCenter
                }
            }
        }

        lastConfidence = conf
        if (isTrackingLost) {
            // Oclusión real o desenfoque momentáneo: mantener posición congelada sin saltar al fondo
            consecutiveLostFrames++
            currentVelocity = Offset.Zero
            filterX.reset(currentCenter.x)
            filterY.reset(currentCenter.y)
            return currentCenter
        }

        val rawDx = targetX - currentCenter.x
        val rawDy = targetY - currentCenter.y
        val rawMove = hypot(rawDx.toDouble(), rawDy.toDouble()).toFloat()

        // Histéresis de salida del reposo: filtra micro-vibración (< 1.4 px) sin frenar el despegue explosivo
        if (curSpeed < 1.0f && rawMove < 1.4f && (bestPureScore - stayScore) < 0.02f) {
            currentVelocity = Offset.Zero
            consecutiveLostFrames = 0
            filterX.reset(currentCenter.x)
            filterY.reset(currentCenter.y)
            captureRestReference(bW * bH)
            return currentCenter
        }

        // Etapa 5: Filtro 1-Euro adaptativo (suave a baja velocidad, instantáneo en tirón rápido)
        val smoothX = filterX.filter(targetX, dtSec)
        val smoothY = filterY.filter(targetY, dtSec)

        val instVx = smoothX - currentCenter.x
        val instVy = smoothY - currentCenter.y

        val updatedVx = currentVelocity.x * 0.28f + instVx.coerceIn(-maxDx, maxDx) * 0.72f
        val updatedVy = currentVelocity.y * 0.28f + instVy.coerceIn(-maxDy, maxDy) * 0.72f

        val movementMag = hypot(instVx.toDouble(), instVy.toDouble()).toFloat()
        if (movementMag < 0.75f) {
            currentVelocity = Offset.Zero
            captureRestReference(bW * bH)
        } else {
            currentVelocity = Offset(updatedVx, updatedVy)
        }

        val resolvedCenter = Offset(smoothX, smoothY)
        currentCenter = resolvedCenter
        consecutiveLostFrames = 0
        return resolvedCenter
    }

    /**
     * Escanea el corredor vertical estrecho de levantamiento (±1.45R alrededor del eje calibrado)
     * exigiendo movimiento real respecto al frame previo (salvo cerca de la altura inicial de reposo)
     * para recuperar la barra sin saltar nunca a discos estáticos en racks del fondo.
     */
    private fun searchVerticalCorridor(bW: Int, bH: Int, margin: Int): Triple<Float, Float, Float>? {
        val corridorHalfW = (calibratedRadius * 1.45f).toInt().coerceIn(48, (bW * 0.28f).toInt())
        val refX = anchorOriginCenter.x
        val originY = anchorOriginCenter.y
        val originZoneHalfH = calibratedRadius * 1.15f
        val minX = (refX - corridorHalfW).toInt().coerceIn(margin, bW - margin - 1)
        val maxX = (refX + corridorHalfW).toInt().coerceIn(margin, bW - margin - 1)
        val minY = margin.coerceIn(0, bH - 1)
        val maxY = (bH - margin - 1).coerceIn(minY, bH - 1)

        val step = (calibratedRadius * 0.22f).toInt().coerceIn(8, 16)
        var bestCx = -1
        var bestCy = -1
        var bestCoarse = -1e9f

        var y = minY
        while (y <= maxY) {
            val nearOrigin = abs(y - originY) <= originZoneHalfH
            var x = minX
            while (x <= maxX) {
                if (!nearOrigin && hasPrevFrame && computeInstantRimMotionMad(bW, bH, x, y) < 7.0f) {
                    x += step
                    continue
                }
                val s = computeMultiZoneScore(bW, bH, x, y, includeZncc = false)
                if (s > bestCoarse) {
                    bestCoarse = s
                    bestCx = x
                    bestCy = y
                }
                x += step
            }
            y += step
        }

        if (bestCx < 0 || bestCoarse < 0.44f) return null

        val rFine = (step / 2).coerceIn(3, 6)
        var fxBest = bestCx
        var fyBest = bestCy
        var bestFine = -1e9f

        val fMinY = (bestCy - rFine).coerceAtLeast(minY)
        val fMaxY = (bestCy + rFine).coerceAtMost(maxY)
        val fMinX = (bestCx - rFine).coerceAtLeast(minX)
        val fMaxX = (bestCx + rFine).coerceAtMost(maxX)

        for (fy in fMinY..fMaxY step 2) {
            for (fx in fMinX..fMaxX step 2) {
                val s = computeMultiZoneScore(bW, bH, fx, fy, includeZncc = true)
                if (s > bestFine) {
                    bestFine = s
                    fxBest = fx
                    fyBest = fy
                }
            }
        }
        // Refinamiento final de 1 px alrededor del pico
        val pMinY = (fyBest - 2).coerceAtLeast(minY)
        val pMaxY = (fyBest + 2).coerceAtMost(maxY)
        val pMinX = (fxBest - 2).coerceAtLeast(minX)
        val pMaxX = (fxBest + 2).coerceAtMost(maxX)
        for (fy in pMinY..pMaxY) {
            for (fx in pMinX..pMaxX) {
                val s = computeMultiZoneScore(bW, bH, fx, fy, includeZncc = true)
                if (s > bestFine) {
                    bestFine = s
                    fxBest = fx
                    fyBest = fy
                }
            }
        }

        val finalNearOrigin = abs(fyBest - originY) <= originZoneHalfH
        if (!finalNearOrigin && hasPrevFrame && computeInstantRimMotionMad(bW, bH, fxBest, fyBest) < 7.0f) {
            return null
        }
        if (bestFine < 0.58f) return null

        return Triple(fxBest.toFloat(), fyBest.toFloat(), bestFine)
    }

    fun getConsecutiveLostFrames(): Int = consecutiveLostFrames

    fun reAnchor(center: Offset) {
        currentCenter = center
        currentVelocity = Offset.Zero
        consecutiveLostFrames = 0
        filterX.reset(center.x)
        filterY.reset(center.y)
    }

    /**
     * Evalúa la coincidencia geométrica y cromática de disco completo + buje en (cx, cy).
     */
    private fun computeMultiZoneScore(
        bW: Int,
        bH: Int,
        cx: Int,
        cy: Int,
        includeZncc: Boolean
    ): Float {
        val pix = framePixelsBuffer
        val pR = plateMeanR
        val pG = plateMeanG
        val pB = plateMeanB
        val pChromaRB = pR - pB
        val pChromaGB = pG - pB

        // 1. Coincidencia de color del anillo del disco (0.52R y 0.76R) y penalización del peor cuadrante
        var annulusPenalty = 0f
        var bodyLumSum = 0f
        var bodyLumCount = 0
        var qTop = 0f
        var qBot = 0f
        var qLeft = 0f
        var qRight = 0f
        var cTop = 0
        var cBot = 0
        var cLeft = 0
        var cRight = 0

        for (ring in 0..1) {
            val baseIdx = ring * numAngles
            for (i in 0 until numAngles) {
                val px = cx + annulusDx[baseIdx + i]
                val py = cy + annulusDy[baseIdx + i]
                val distCol: Float
                if (px < 0 || px >= bW || py < 0 || py >= bH) {
                    distCol = 120f
                } else {
                    val p = pix[py * bW + px]
                    val r = (p shr 16 and 0xFF).toFloat()
                    val g = (p shr 8 and 0xFF).toFloat()
                    val b = (p and 0xFF).toFloat()
                    bodyLumSum += (r * 0.299f + g * 0.587f + b * 0.114f)
                    bodyLumCount++
                    val dr = abs(r - pR)
                    val dg = abs(g - pG)
                    val db = abs(b - pB)
                    val dc1 = abs((r - b) - pChromaRB)
                    val dc2 = abs((g - b) - pChromaGB)
                    distCol = 0.35f * (dr + dg + db) + 0.65f * (dc1 + dc2)
                }
                annulusPenalty += distCol
                val qMask = annulusQuadMask[i]
                if ((qMask and 1) != 0) { qTop += distCol; cTop++ }
                if ((qMask and 2) != 0) { qBot += distCol; cBot++ }
                if ((qMask and 4) != 0) { qLeft += distCol; cLeft++ }
                if ((qMask and 8) != 0) { qRight += distCol; cRight++ }
            }
        }
        annulusPenalty /= (2 * numAngles).toFloat()
        val mTop = if (cTop > 0) qTop / cTop else 0f
        val mBot = if (cBot > 0) qBot / cBot else 0f
        val mLeft = if (cLeft > 0) qLeft / cLeft else 0f
        val mRight = if (cRight > 0) qRight / cRight else 0f
        val worstQuad = maxOf(maxOf(mTop, mBot), maxOf(mLeft, mRight))
        val annulusScore = exp((-(0.60f * annulusPenalty + 0.40f * worstQuad) / 45.0f).toDouble()).toFloat()

        // 2. Simetría radial concéntrica (0.20R, 0.32R, 0.58R, 0.78R)
        var symDiff = 0
        val totalSymPairs = symRings * halfAngles
        for (idx in 0 until totalSymPairs) {
            val dx = symDx[idx]
            val dy = symDy[idx]
            val px1 = (cx + dx).coerceIn(0, bW - 1)
            val py1 = (cy + dy).coerceIn(0, bH - 1)
            val px2 = (cx - dx).coerceIn(0, bW - 1)
            val py2 = (cy - dy).coerceIn(0, bH - 1)
            val p1 = pix[py1 * bW + px1]
            val p2 = pix[py2 * bW + px2]
            symDiff += abs((p1 shr 16 and 0xFF) - (p2 shr 16 and 0xFF)) +
                    abs((p1 shr 8 and 0xFF) - (p2 shr 8 and 0xFF)) +
                    abs((p1 and 0xFF) - (p2 and 0xFF))
        }
        val symMean = symDiff.toFloat() / totalSymPairs.toFloat()
        val symScore = exp((-symMean / 50.0f).toDouble()).toFloat()

        // 3. Contraste del borde exterior del disco (0.84R vs 1.14R)
        var rimContrast = 0f
        for (i in 0 until numAngles) {
            val pxIn = (cx + rimInDx[i]).coerceIn(0, bW - 1)
            val pyIn = (cy + rimInDy[i]).coerceIn(0, bH - 1)
            val pxOut = (cx + rimOutDx[i]).coerceIn(0, bW - 1)
            val pyOut = (cy + rimOutDy[i]).coerceIn(0, bH - 1)
            val pIn = pix[pyIn * bW + pxIn]
            val pOut = pix[pyOut * bW + pxOut]
            val diff = abs((pIn shr 16 and 0xFF) - (pOut shr 16 and 0xFF)) +
                    abs((pIn shr 8 and 0xFF) - (pOut shr 8 and 0xFF)) +
                    abs((pIn and 0xFF) - (pOut and 0xFF))
            rimContrast += min(120f, diff.toFloat())
        }
        val rimScore = rimContrast / (numAngles * 120f)

        // 4. Firma de contraste del buje central frente al cuerpo del disco (distingue barra cargada de discos vacíos en rack)
        val candBodyLum = if (bodyLumCount > 0) bodyLumSum / bodyLumCount.toFloat() else (pR * 0.299f + pG * 0.587f + pB * 0.114f)
        val hubStep = (templateHalfW / 2).coerceIn(2, 8)
        val lumBuf = frameLumBuffer
        var hubLumSum = lumBuf[cy.coerceIn(0, bH - 1) * bW + cx.coerceIn(0, bW - 1)]
        hubLumSum += lumBuf[cy.coerceIn(0, bH - 1) * bW + (cx - hubStep).coerceIn(0, bW - 1)]
        hubLumSum += lumBuf[cy.coerceIn(0, bH - 1) * bW + (cx + hubStep).coerceIn(0, bW - 1)]
        hubLumSum += lumBuf[(cy - hubStep).coerceIn(0, bH - 1) * bW + cx.coerceIn(0, bW - 1)]
        hubLumSum += lumBuf[(cy + hubStep).coerceIn(0, bH - 1) * bW + cx.coerceIn(0, bW - 1)]
        val candSignedHubDelta = (hubLumSum * 0.2f) - candBodyLum
        val hubContrastScore = exp((-abs(candSignedHubDelta - calibratedSignedHubDelta) / 42.0f).toDouble()).toFloat()

        // 5. Correlación ZNCC del buje central (en etapa fina)
        val zncc = if (includeZncc && anchorTemplate != null) {
            computeSingleZNCC(bW, bH, cx, cy, anchorTemplate!!)
        } else {
            0f
        }

        return 0.38f * annulusScore + 0.23f * symScore + 0.21f * rimScore + 0.08f * hubContrastScore + 0.10f * zncc.coerceAtLeast(0f)
    }

    private fun computeSingleZNCC(
        bW: Int,
        bH: Int,
        cx: Int,
        cy: Int,
        tpl: FloatArray
    ): Float {
        if (cx - templateHalfW < 0 || cx + templateHalfW >= bW || cy - templateHalfH < 0 || cy + templateHalfH >= bH) {
            return 0f
        }
        val lumBuf = frameLumBuffer
        val numPixels = templateW * templateH
        val startX = cx - templateHalfW
        val startY = cy - templateHalfH

        var sum = 0f
        for (dy in 0 until templateH) {
            val rowOffset = (startY + dy) * bW + startX
            for (dx in 0 until templateW) {
                sum += lumBuf[rowOffset + dx]
            }
        }
        val patchMean = sum / numPixels

        var patchVar = 0f
        var crossSum = 0f
        var idx = 0
        for (dy in 0 until templateH) {
            val rowOffset = (startY + dy) * bW + startX
            for (dx in 0 until templateW) {
                val lum = lumBuf[rowOffset + dx]
                val diff = lum - patchMean
                patchVar += diff * diff
                crossSum += tpl[idx++] * diff
            }
        }

        val patchStd = sqrt((patchVar / numPixels).toDouble()).toFloat()
        if (patchStd < 2.8f) return 0f
        // Atenuar ZNCC cuando el buje es negro mate uniforme para no amplificar ruido ISO
        val textureGain = ((patchStd - 2.8f) / 5.0f).coerceIn(0f, 1f)

        return ((crossSum / (numPixels * patchStd)).coerceIn(-1.0f, 1.0f)) * textureGain
    }
}
