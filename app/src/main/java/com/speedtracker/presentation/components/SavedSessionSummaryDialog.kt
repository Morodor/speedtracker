package com.speedtracker.presentation.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.QueryStats
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.speedtracker.domain.model.Session
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SavedSessionSummaryDialog(
    session: Session,
    athleteName: String,
    athleteWeightKg: Double,
    onDismiss: () -> Unit
) {
    val dateStr = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date(session.timestamp))

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.93f)
                .padding(vertical = 20.dp),
            shape = RoundedCornerShape(18.dp),
            color = Color(0xFF12161D),
            border = BorderStroke(1.2.dp, Color(0xFF00FFCC).copy(alpha = 0.5f))
        ) {
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Default.QueryStats,
                            contentDescription = null,
                            tint = Color(0xFF00FFCC),
                            modifier = Modifier.size(22.dp)
                        )
                        Column {
                            Text(
                                text = "Datos del Análisis Guardado",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp
                            )
                            Text(
                                text = "$athleteName (${athleteWeightKg.toInt()} kg) • $dateStr",
                                color = Color(0xFF00FFCC),
                                fontSize = 11.sp
                            )
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Cerrar", tint = Color.Gray)
                    }
                }

                Surface(
                    color = Color(0xFF1B232E),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, Color(0xFF2D394A)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = session.activityType,
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                        if (session.loadKg != null) {
                            Text(
                                text = "Carga desplazada: ${session.loadKg.toInt()} kg",
                                color = Color(0xFF00FFCC),
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.5.sp
                            )
                        }
                    }
                }

                // Grid 2xN con todas las métricas de la pantalla de análisis
                val metrics = buildList {
                    add("Vel. Pico (PV)" to "${String.format(Locale.US, "%.2f", session.result)} m/s")
                    add("Vel. Media (MV)" to (session.meanVelocity?.let { "${String.format(Locale.US, "%.2f", it)} m/s" } ?: "--"))
                    add("Propulsiva (VMP)" to (session.vmpVelocity?.let { "${String.format(Locale.US, "%.2f", it)} m/s" } ?: "--"))
                    add("Potencia Pico" to (session.powerWatts?.let { "${it.toInt()} W" } ?: "--"))
                    add("Potencia Relativa" to (session.powerWattsPerKg?.let { "${String.format(Locale.US, "%.1f", it)} W/kg" } ?: "--"))
                    add("Desvío Barra (Drift)" to (session.horizontalDeviationCm?.let { "${String.format(Locale.US, "%.1f", it)} cm" } ?: "--"))
                    add("Fase Concéntrica" to (session.concentricDurationMs?.let { "$it ms" } ?: "--"))
                    add("Tiempo a Vel. Pico" to (session.timeToPeakMs?.let { "$it ms" } ?: "--"))
                    add("RFD (Explosividad)" to (session.rfdNPerSec?.let { "$it N/s" } ?: "--"))
                    add("Fuerza Pico" to (session.peakForceN?.let { "${it.toInt()} N" } ?: "--"))
                    add("Trabajo Mecánico" to (session.workJoules?.let { "${it.toInt()} J" } ?: "--"))
                    add(
                        "1RM Estimado" to (
                            session.estimatedOneRM?.let { rm ->
                                val pct = session.pctOneRM?.let { " (@ ${it.toInt()}%)" } ?: ""
                                "${rm.toInt()} kg$pct"
                            } ?: "--"
                        )
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    metrics.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            pair.forEach { (lbl, valTxt) ->
                                Surface(
                                    color = Color(0xFF1A2029),
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, Color(0xFF283240)),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        Text(lbl, color = Color(0xFF94A3B8), fontSize = 10.5.sp)
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            valTxt,
                                            color = Color(0xFF00FFCC),
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.5.sp
                                        )
                                    }
                                }
                            }
                            if (pair.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }

                if (!session.complexSummary.isNullOrBlank()) {
                    Surface(
                        color = Color(0xFF151E28),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, Color(0xFF00E5FF).copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                "Desglose Complex",
                                color = Color(0xFF00E5FF),
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
                            Text(
                                session.complexSummary,
                                color = Color(0xFFE2E8F0),
                                fontSize = 11.5.sp,
                                lineHeight = 16.sp
                            )
                        }
                    }
                }

                Button(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF00FFCC),
                        contentColor = Color.Black
                    ),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Cerrar", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
