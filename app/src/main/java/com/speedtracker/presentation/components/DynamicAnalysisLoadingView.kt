package com.speedtracker.presentation.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Pantalla de carga dinámica durante el análisis biomecánico del video:
 * - Ilustración vectorial animada (trípode + atleta/barra + punto de tracking cian)
 * - Porcentaje grande destacado
 * - Barra de progreso segmentada por bloques
 * - Contador en vivo de fotogramas procesados y rastreados
 */
@Composable
fun DynamicAnalysisLoadingView(
    progress: Float,
    processedFrames: Int,
    trackedFrames: Int,
    isJumpMode: Boolean,
    modifier: Modifier = Modifier
) {
    val clampedProgress = progress.coerceIn(0f, 1f)
    val percentInt = (clampedProgress * 100f).toInt().coerceIn(0, 100)

    val infiniteTransition = rememberInfiniteTransition(label = "vbtAnalysisLoading")
    // Fase de levantamiento (0f = abajo, 1f = arriba)
    val liftPhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1250, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "liftPhase"
    )
    // Pulso de brillo del nodo de tracking
    val pulseGlow by infiniteTransition.animateFloat(
        initialValue = 0.55f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 700, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseGlow"
    )

    val statusTitle = when {
        percentInt < 15 -> "Inicializando Visión Biomecánica"
        isJumpMode -> "Midiendo Vuelo y Despegue"
        percentInt < 88 -> "Midiendo Cada Repetición"
        else -> "Calculando Curva de Velocidad"
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        // Tarjeta con ilustración vectorial animada
        Surface(
            color = Color(0xFF141A22),
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.dp, Color(0xFF233240)),
            modifier = Modifier
                .width(196.dp)
                .height(148.dp)
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp)
                ) {
                    val w = size.width
                    val h = size.height
                    val lineColor = Color(0xFFE2E8F0)
                    val accentMint = Color(0xFF00FFCC)
                    val accentCyan = Color(0xFF00E5FF)

                    // 1. Trípode + teléfono (izquierda)
                    val phoneW = w * 0.11f
                    val phoneH = h * 0.22f
                    val phoneX = w * 0.12f
                    val phoneY = h * 0.34f
                    drawRoundRect(
                        color = lineColor,
                        topLeft = Offset(phoneX, phoneY),
                        size = Size(phoneW, phoneH),
                        cornerRadius = CornerRadius(4f, 4f),
                        style = Stroke(width = 2.4f)
                    )
                    // Lente/indicador rojo sutil del teléfono
                    drawCircle(
                        color = Color(0xFFFF5252).copy(alpha = pulseGlow),
                        radius = 2.4f,
                        center = Offset(phoneX + phoneW * 0.5f, phoneY + phoneH * 0.28f)
                    )
                    val tripodApex = Offset(phoneX + phoneW * 0.5f, phoneY + phoneH)
                    drawLine(lineColor, tripodApex, Offset(tripodApex.x - w * 0.09f, h * 0.90f), 2.4f, StrokeCap.Round)
                    drawLine(lineColor, tripodApex, Offset(tripodApex.x, h * 0.90f), 2.4f, StrokeCap.Round)
                    drawLine(lineColor, tripodApex, Offset(tripodApex.x + w * 0.09f, h * 0.90f), 2.4f, StrokeCap.Round)

                    // 2. Levantador + barra/disco animado verticalmente (centro)
                    val barY = h * (0.62f - liftPhase * 0.34f)
                    val hipY = h * (0.68f - liftPhase * 0.14f)
                    val shoulderY = h * (0.44f - liftPhase * 0.12f)
                    val athleteX = w * 0.52f

                    // Piernas (estilizadas)
                    val footL = Offset(athleteX - w * 0.09f, h * 0.90f)
                    val footR = Offset(athleteX + w * 0.07f, h * 0.90f)
                    val kneeX = athleteX + w * (0.04f - liftPhase * 0.03f)
                    val kneeY = h * (0.76f - liftPhase * 0.04f)
                    drawLine(lineColor, footL, Offset(kneeX - w * 0.05f, kneeY), 2.6f, StrokeCap.Round)
                    drawLine(lineColor, Offset(kneeX - w * 0.05f, kneeY), Offset(athleteX - w * 0.02f, hipY), 2.6f, StrokeCap.Round)
                    drawLine(lineColor, footR, Offset(kneeX + w * 0.03f, kneeY), 2.6f, StrokeCap.Round)
                    drawLine(lineColor, Offset(kneeX + w * 0.03f, kneeY), Offset(athleteX - w * 0.02f, hipY), 2.6f, StrokeCap.Round)

                    // Torso y cabeza
                    val shoulderPos = Offset(athleteX + w * 0.03f, shoulderY)
                    drawLine(lineColor, Offset(athleteX - w * 0.02f, hipY), shoulderPos, 3f, StrokeCap.Round)
                    drawCircle(
                        color = lineColor,
                        radius = w * 0.055f,
                        center = Offset(shoulderPos.x + w * 0.01f, shoulderPos.y - h * 0.11f),
                        style = Stroke(width = 2.4f)
                    )

                    // Barra + Disco olímpico (en perfil, subiendo y bajando con liftPhase)
                    val plateCenter = Offset(w * 0.66f, barY)
                    val plateRadius = h * 0.17f
                    // Brazo hacia la barra
                    drawLine(lineColor, shoulderPos, Offset(plateCenter.x - plateRadius * 0.7f, barY), 2.4f, StrokeCap.Round)
                    // Disco exterior e interior
                    drawCircle(
                        color = Color(0xFF1F2B38),
                        radius = plateRadius,
                        center = plateCenter
                    )
                    drawCircle(
                        color = lineColor,
                        radius = plateRadius,
                        center = plateCenter,
                        style = Stroke(width = 2.6f)
                    )
                    drawCircle(
                        color = accentMint,
                        radius = plateRadius * 0.28f,
                        center = plateCenter,
                        style = Stroke(width = 2.2f)
                    )

                    // 3. Eje vertical de trayectoria cian con nodo brillante sincronizado (derecha)
                    val trackX = w * 0.89f
                    val trackTop = h * 0.22f
                    val trackBottom = h * 0.72f
                    drawLine(
                        color = accentCyan.copy(alpha = 0.75f),
                        start = Offset(trackX, trackTop),
                        end = Offset(trackX, trackBottom),
                        strokeWidth = 2.6f,
                        cap = StrokeCap.Round
                    )
                    drawCircle(color = accentCyan, radius = 3.5f, center = Offset(trackX, trackTop))
                    drawCircle(color = accentCyan, radius = 3.5f, center = Offset(trackX, trackBottom))

                    // Halo + nodo móvil sincronizado con la altura real del disco
                    drawCircle(
                        color = accentCyan.copy(alpha = 0.28f * pulseGlow),
                        radius = 12f,
                        center = Offset(trackX, barY)
                    )
                    drawCircle(
                        color = accentMint,
                        radius = 5.5f,
                        center = Offset(trackX, barY)
                    )
                    drawCircle(
                        color = Color.White,
                        radius = 2.4f,
                        center = Offset(trackX, barY)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(22.dp))

        // Porcentaje grande destacado (estilo Power VBT)
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.Center
        ) {
            Text(
                text = "$percentInt",
                color = Color(0xFF00FFCC),
                fontSize = 46.sp,
                fontWeight = FontWeight.ExtraBold,
                lineHeight = 46.sp
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = "%",
                color = Color(0xFFCBD5E1),
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(bottom = 7.dp)
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = statusTitle,
            color = Color.White,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(14.dp))

        // Barra de progreso segmentada por 20 bloques
        val totalSegments = 20
        val filledSegments = ((clampedProgress * totalSegments).toInt()).coerceIn(0, totalSegments)
        Row(
            modifier = Modifier
                .fillMaxWidth(0.86f)
                .height(10.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            for (idx in 0 until totalSegments) {
                val isFilled = idx < filledSegments
                val isLeading = idx == filledSegments && percentInt < 100
                val segColor = when {
                    isFilled -> Color(0xFF00FFCC)
                    isLeading -> Color(0xFF00FFCC).copy(alpha = 0.35f + 0.45f * pulseGlow)
                    else -> Color(0xFF23303B)
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(3.dp))
                        .background(segColor)
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Contador real en vivo de fotogramas procesados y rastreados
        Text(
            text = if (processedFrames > 0) {
                "$processedFrames fotogramas procesados · $trackedFrames rastreados"
            } else {
                "Preparando decodificador de fotogramas..."
            },
            color = Color(0xFF94A3B8),
            fontSize = 12.sp,
            textAlign = TextAlign.Center
        )
    }
}
