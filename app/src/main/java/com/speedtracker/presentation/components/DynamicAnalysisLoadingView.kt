package com.speedtracker.presentation.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Pantalla de carga original de VBTLab:
 * Escáner óptico circular de disco olímpico (anillo de progreso real + radar giratorio)
 * combinado con osciloscopio cinemático de velocidad en vivo.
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

    val infiniteTransition = rememberInfiniteTransition(label = "vbtLabScanner")
    val radarAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "radarAngle"
    )
    val wavePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wavePhase"
    )
    val pulseGlow by infiniteTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseGlow"
    )

    val statusTitle = when {
        percentInt < 15 -> "Calibrando Motor Óptico VBTLab"
        isJumpMode -> "Analizando Despegue y Tiempo de Vuelo"
        percentInt < 85 -> "Rastreando Velocidad y Potencia"
        else -> "Generando Telemetría Cinemática"
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        // Escáner circular biomecánico con porcentaje integrado en el núcleo
        Box(
            modifier = Modifier.size(188.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val outerR = size.minDimension * 0.46f
                val midR = size.minDimension * 0.37f
                val innerR = size.minDimension * 0.28f

                // Halo radial de laboratorio
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFF00FFCC).copy(alpha = 0.16f * pulseGlow),
                            Color(0xFF00E5FF).copy(alpha = 0.05f),
                            Color.Transparent
                        ),
                        center = Offset(cx, cy),
                        radius = outerR * 1.15f
                    ),
                    radius = outerR * 1.15f,
                    center = Offset(cx, cy)
                )

                // Pista base del anillo de progreso
                drawCircle(
                    color = Color(0xFF1C2733),
                    radius = outerR,
                    center = Offset(cx, cy),
                    style = Stroke(width = 7.dp.toPx())
                )

                // Arco de progreso real luminoso
                val sweep = (clampedProgress * 360f).coerceAtLeast(8f)
                drawArc(
                    brush = Brush.sweepGradient(
                        colors = listOf(Color(0xFF00E5FF), Color(0xFF00FFCC), Color(0xFF00E5FF))
                    ),
                    startAngle = -90f,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = Offset(cx - outerR, cy - outerR),
                    size = Size(outerR * 2f, outerR * 2f),
                    style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round)
                )

                // Anillo intermedio punteado estilo retícula de disco olímpico
                drawCircle(
                    color = Color(0xFF334E5E),
                    radius = midR,
                    center = Offset(cx, cy),
                    style = Stroke(
                        width = 1.5.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f), radarAngle * 0.5f)
                    )
                )

                // Arco radar giratorio
                drawArc(
                    color = Color(0xFF00E5FF).copy(alpha = 0.70f),
                    startAngle = radarAngle,
                    sweepAngle = 72f,
                    useCenter = false,
                    topLeft = Offset(cx - midR, cy - midR),
                    size = Size(midR * 2f, midR * 2f),
                    style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round)
                )

                // Nodo orbital sobre el anillo radar
                val radRad = Math.toRadians((radarAngle + 72f).toDouble())
                val orbX = cx + (midR * cos(radRad)).toFloat()
                val orbY = cy + (midR * sin(radRad)).toFloat()
                drawCircle(
                    color = Color(0xFF00FFCC).copy(alpha = 0.35f * pulseGlow),
                    radius = 7.dp.toPx(),
                    center = Offset(orbX, orbY)
                )
                drawCircle(
                    color = Color(0xFF00FFCC),
                    radius = 3.2.dp.toPx(),
                    center = Offset(orbX, orbY)
                )

                // Núcleo oscuro interior
                drawCircle(
                    color = Color(0xFF0E151D),
                    radius = innerR,
                    center = Offset(cx, cy)
                )
                drawCircle(
                    color = Color(0xFF1F3544),
                    radius = innerR,
                    center = Offset(cx, cy),
                    style = Stroke(width = 1.2.dp.toPx())
                )
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "$percentInt%",
                    color = Color(0xFF00FFCC),
                    fontSize = 34.sp,
                    fontWeight = FontWeight.ExtraBold,
                    lineHeight = 36.sp
                )
                Text(
                    text = "VBTLAB",
                    color = Color(0xFF64748B),
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.8.sp
                )
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        Text(
            text = statusTitle,
            color = Color.White,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(14.dp))

        // Mini osciloscopio cinemático en vivo (curva de velocidad + aceleración)
        Surface(
            color = Color(0xFF111822),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, Color(0xFF213142)),
            modifier = Modifier
                .fillMaxWidth(0.86f)
                .height(52.dp)
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                val w = size.width
                val h = size.height
                val midY = h * 0.55f

                // Línea base punteada
                drawLine(
                    color = Color(0xFF223344),
                    start = Offset(0f, midY),
                    end = Offset(w, midY),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f))
                )

                val steps = 48
                val velPath = Path()
                val accPath = Path()
                for (i in 0..steps) {
                    val t = i.toFloat() / steps.toFloat()
                    val x = t * w
                    // Envolvente suave para que las puntas mueran limpias en los bordes
                    val env = sin(t * PI).toFloat()
                    val vWave = sin(t * 10f - wavePhase) * 0.65f + sin(t * 21f - wavePhase * 1.4f) * 0.35f
                    val aWave = cos(t * 12f - wavePhase * 1.15f)
                    val vy = midY - vWave * (h * 0.40f) * env
                    val ay = midY - aWave * (h * 0.26f) * env
                    if (i == 0) {
                        velPath.moveTo(x, vy)
                        accPath.moveTo(x, ay)
                    } else {
                        velPath.lineTo(x, vy)
                        accPath.lineTo(x, ay)
                    }
                }
                drawPath(
                    path = accPath,
                    color = Color(0xFFFF9100).copy(alpha = 0.55f),
                    style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
                drawPath(
                    path = velPath,
                    color = Color(0xFF00FFCC),
                    style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Barra lineal delgada con brillo + contador de fotogramas en vivo
        Box(
            modifier = Modifier
                .fillMaxWidth(0.86f)
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(Color(0xFF1D2835))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(clampedProgress.coerceAtLeast(0.02f))
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(3.dp))
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(Color(0xFF00E5FF), Color(0xFF00FFCC))
                        )
                    )
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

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
