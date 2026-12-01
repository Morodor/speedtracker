package com.speedtracker.presentation.components

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.speedtracker.core.math.VBTExerciseFamily
import com.speedtracker.core.math.VBTExerciseModel
import com.speedtracker.data.AppSubscriptionManager
import com.speedtracker.data.ExerciseRepository
import java.util.Locale

@Composable
fun ExercisePickerPopupDialog(
    selectedExercise: VBTExerciseModel,
    onSelectExercise: (VBTExerciseModel) -> Unit,
    onDismiss: () -> Unit,
    allowComplex: Boolean = false,
    initialSequence: List<VBTExerciseModel> = listOf(selectedExercise),
    onConfirmSequence: ((List<VBTExerciseModel>) -> Unit)? = null
) {
    val context = LocalContext.current
    val isPro = remember { AppSubscriptionManager.isPro(context) }
    var activeFamily by remember(selectedExercise) { mutableStateOf(selectedExercise.family) }
    var sequence by remember(initialSequence) {
        mutableStateOf(if (initialSequence.isNotEmpty()) initialSequence else listOf(selectedExercise))
    }
    val exercises = remember(activeFamily) {
        VBTExerciseModel.values().filter { it.family == activeFamily }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .fillMaxHeight(0.80f),
            shape = RoundedCornerShape(18.dp),
            color = Color(0xFF141B24),
            border = BorderStroke(1.2.dp, Color(0xFF00FFCC).copy(alpha = 0.45f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (allowComplex) "Seleccionar Ejercicio o Complex" else "Seleccionar Ejercicio VBT",
                        color = Color(0xFF00FFCC),
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.5.sp
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Cerrar", tint = Color.Gray)
                    }
                }

                // Vista de la secuencia Complex activa (si está habilitado)
                if (allowComplex && sequence.isNotEmpty()) {
                    Surface(
                        color = Color(0xFF1A2330),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, Color(0xFF00FFCC).copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = if (sequence.size > 1) {
                                    "Orden del Complex (${sequence.size} ejercicios):"
                                } else {
                                    "Ejercicio seleccionado (toca + Sumar para crear un Complex):"
                                },
                                color = Color(0xFF94A3B8),
                                fontSize = 10.5.sp
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                sequence.forEachIndexed { idx, ex ->
                                    Surface(
                                        color = Color(0xFF00FFCC).copy(alpha = 0.16f),
                                        shape = RoundedCornerShape(8.dp),
                                        border = BorderStroke(1.dp, Color(0xFF00FFCC))
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                text = "${idx + 1}. ${ex.shortName}",
                                                color = Color(0xFF00FFCC),
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                            if (sequence.size > 1) {
                                                Text(
                                                    text = "✕",
                                                    color = Color(0xFFFF6B6B),
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    modifier = Modifier.clickable {
                                                        sequence = sequence.toMutableList().apply { removeAt(idx) }
                                                    }
                                                )
                                            }
                                        }
                                    }
                                    if (idx < sequence.lastIndex) {
                                        Text("➔", color = Color(0xFF64748B), fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }
                }

                // Selector de Familia (Olímpicos DLP vs Ley de Hill)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    VBTExerciseFamily.values().forEach { fam ->
                        val isFamSel = activeFamily == fam
                        Surface(
                            onClick = { activeFamily = fam },
                            shape = RoundedCornerShape(10.dp),
                            color = if (isFamSel) Color(0xFF00FFCC) else Color(0xFF1E2631),
                            border = BorderStroke(1.dp, if (isFamSel) Color(0xFF00FFCC) else Color(0xFF334155)),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier.padding(vertical = 9.dp, horizontal = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = fam.label,
                                    color = if (isFamSel) Color.Black else Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(exercises) { model ->
                        val orderIndices = sequence.mapIndexedNotNull { idx, m -> if (m == model) idx + 1 else null }
                        val isSel = orderIndices.isNotEmpty()
                        val title = ExerciseRepository.getDisplayName(context, model)
                        val mvt = ExerciseRepository.getMvt(context, model)
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSel) Color(0xFF00FFCC).copy(alpha = 0.14f) else Color(0xFF1A222D),
                            border = BorderStroke(1.dp, if (isSel) Color(0xFF00FFCC) else Color(0xFF283342)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (!allowComplex) {
                                        onSelectExercise(model)
                                        onDismiss()
                                    } else {
                                        sequence = listOf(model)
                                    }
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = isSel,
                                    onClick = {
                                        if (!allowComplex) {
                                            onSelectExercise(model)
                                            onDismiss()
                                        } else {
                                            sequence = listOf(model)
                                        }
                                    },
                                    colors = RadioButtonDefaults.colors(
                                        selectedColor = Color(0xFF00FFCC),
                                        unselectedColor = Color.Gray
                                    )
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                                    Text(
                                        text = title,
                                        color = if (isSel) Color(0xFF00FFCC) else Color.White,
                                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                        fontSize = 13.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (model.usesPeakVelocity) {
                                            "PV (Pico) • Umbral ${model.thresholdMetricLabel}: ${String.format(Locale.US, "%.2f", mvt)} m/s"
                                        } else {
                                            "VMP (Propulsiva) • Umbral ${model.thresholdMetricLabel}: ${String.format(Locale.US, "%.2f", mvt)} m/s"
                                        },
                                        color = Color(0xFF94A3B8),
                                        fontSize = 10.5.sp
                                    )
                                }

                                if (allowComplex) {
                                    Surface(
                                        onClick = {
                                            if (sequence.isNotEmpty() && !isPro) {
                                                Toast.makeText(
                                                    context,
                                                    "Las secuencias Complex (multi-ejercicio) son exclusivas de VBTLab Pro",
                                                    Toast.LENGTH_LONG
                                                ).show()
                                            } else {
                                                sequence = sequence + model
                                            }
                                        },
                                        color = if (isSel) Color(0x3300FFCC) else Color(0xFF2B333E),
                                        shape = RoundedCornerShape(6.dp),
                                        border = BorderStroke(1.dp, if (isSel) Color(0xFF00FFCC) else Color(0xFF475569))
                                    ) {
                                        Text(
                                            text = if (!isPro && sequence.isNotEmpty()) "Complex 🔒" else "+ Sumar",
                                            color = if (isSel) Color(0xFF00FFCC) else Color.White,
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (allowComplex) {
                    Button(
                        onClick = {
                            onSelectExercise(sequence.first())
                            onConfirmSequence?.invoke(sequence)
                            onDismiss()
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF00FFCC),
                            contentColor = Color.Black
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().height(42.dp)
                    ) {
                        Text(
                            text = if (sequence.size > 1) "CONFIRMAR COMPLEX (${sequence.size})" else "CONFIRMAR EJERCICIO",
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.5.sp
                        )
                    }
                }
            }
        }
    }
}
