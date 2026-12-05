package com.speedtracker.presentation.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Tarjeta reutilizable de Guía Rápida de Filmación (3 pasos) para maximizar la precisión del tracking VBT.
 */
@Composable
fun FilmingGuideCard(
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "GUÍA DE FILMACIÓN",
            color = Color(0xFF00FFCC),
            fontWeight = FontWeight.ExtraBold,
            fontSize = 12.sp,
            letterSpacing = 1.sp
        )

        Surface(
            color = Color(0xFF161D26),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, Color(0xFF283444)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Encabezado con ilustración vectorial
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF0F1922))
                            .border(1.dp, Color(0xFF1F3342), RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        FilmingGuideIllustration(modifier = Modifier.size(52.dp))
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Mantén el movimiento completo en el marco",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            lineHeight = 18.sp
                        )
                        Text(
                            text = "Cámara estable, disco visible y rango completo de movimiento",
                            color = Color(0xFF94A3B8),
                            fontSize = 11.5.sp,
                            lineHeight = 15.sp
                        )
                    }
                }

                // 3 pasos numerados con línea conectora vertical
                Column {
                    FilmingGuideStepRow(
                        number = "01",
                        title = "Elige un disco con buen contraste",
                        description = "Los bordes definidos y buen contraste producen un seguimiento más estable",
                        showConnector = true
                    )
                    FilmingGuideStepRow(
                        number = "02",
                        title = "Mantén el teléfono fijo y de perfil",
                        description = "Graba desde el costado en trípode o apoyo estable sin mover la cámara",
                        showConnector = true
                    )
                    FilmingGuideStepRow(
                        number = "03",
                        title = "Deja espacio para el recorrido",
                        description = "Asegúrate de que la barra y el disco no salgan del encuadre arriba ni abajo",
                        showConnector = false
                    )
                }
            }
        }
    }
}

@Composable
private fun FilmingGuideStepRow(
    number: String,
    title: String,
    description: String,
    showConnector: Boolean
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Columna izquierda: círculo numerado + línea vertical conectora
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxHeight()
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF122826))
                    .border(1.dp, Color(0xFF1E524A), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = number,
                    color = Color(0xFF00FFCC),
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp
                )
            }
            if (showConnector) {
                Box(
                    modifier = Modifier
                        .width(1.5.dp)
                        .weight(1f)
                        .background(Color(0xFF263845))
                )
            }
        }

        // Columna derecha: título y descripción
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(bottom = if (showConnector) 14.dp else 2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp
            )
            Text(
                text = description,
                color = Color(0xFF94A3B8),
                fontSize = 11.5.sp,
                lineHeight = 15.sp
            )
        }
    }
}

@Composable
private fun FilmingGuideIllustration(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val lineColor = Color(0xFFCBD5E1)
        val cyan = Color(0xFF00E5FF)
        val mint = Color(0xFF00FFCC)

        // Trípode + teléfono (izquierda)
        val phoneW = w * 0.14f
        val phoneH = h * 0.22f
        val phoneX = w * 0.12f
        val phoneY = h * 0.30f
        drawRoundRect(
            color = lineColor,
            topLeft = Offset(phoneX, phoneY),
            size = Size(phoneW, phoneH),
            cornerRadius = CornerRadius(3f, 3f),
            style = Stroke(width = 2f)
        )
        val tripodTop = Offset(phoneX + phoneW / 2f, phoneY + phoneH)
        drawLine(lineColor, tripodTop, Offset(tripodTop.x - w * 0.10f, h * 0.88f), strokeWidth = 2f, cap = StrokeCap.Round)
        drawLine(lineColor, tripodTop, Offset(tripodTop.x, h * 0.88f), strokeWidth = 2f, cap = StrokeCap.Round)
        drawLine(lineColor, tripodTop, Offset(tripodTop.x + w * 0.10f, h * 0.88f), strokeWidth = 2f, cap = StrokeCap.Round)

        // Disco olímpico de perfil (centro-derecha)
        val plateCenter = Offset(w * 0.62f, h * 0.44f)
        val plateRadius = w * 0.17f
        drawCircle(
            color = lineColor,
            radius = plateRadius,
            center = plateCenter,
            style = Stroke(width = 2.4f)
        )
        drawCircle(
            color = Color(0xFF00FFCC),
            radius = plateRadius * 0.30f,
            center = plateCenter,
            style = Stroke(width = 2f)
        )
        // Eje horizontal corto de la barra
        drawLine(
            color = lineColor,
            start = Offset(plateCenter.x - plateRadius * 1.45f, plateCenter.y),
            end = Offset(plateCenter.x - plateRadius, plateCenter.y),
            strokeWidth = 2.2f,
            cap = StrokeCap.Round
        )

        // Línea de trayectoria vertical cian con nodo brillante (extremo derecho)
        val trackX = w * 0.88f
        drawLine(
            color = cyan,
            start = Offset(trackX, h * 0.18f),
            end = Offset(trackX, h * 0.78f),
            strokeWidth = 2.4f,
            cap = StrokeCap.Round
        )
        drawCircle(color = cyan.copy(alpha = 0.30f), radius = w * 0.08f, center = Offset(trackX, h * 0.44f))
        drawCircle(color = mint, radius = w * 0.045f, center = Offset(trackX, h * 0.44f))
    }
}
