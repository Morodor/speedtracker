package com.speedtracker.presentation.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import com.speedtracker.data.ExerciseRepository
import java.util.Locale

@Composable
fun ExercisePickerPopupDialog(
    selectedExercise: VBTExerciseModel,
    onSelectExercise: (VBTExerciseModel) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var activeFamily by remember(selectedExercise) { mutableStateOf(selectedExercise.family) }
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
                .fillMaxHeight(0.76f),
            shape = RoundedCornerShape(18.dp),
            color = Color(0xFF141B24),
            border = BorderStroke(1.2.dp, Color(0xFF00FFCC).copy(alpha = 0.45f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Seleccionar Ejercicio VBT",
                        color = Color(0xFF00FFCC),
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Cerrar", tint = Color.Gray)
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
                        val isSel = model == selectedExercise
                        val title = ExerciseRepository.getDisplayName(context, model)
                        val mvt = ExerciseRepository.getMvt(context, model)
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSel) Color(0xFF00FFCC).copy(alpha = 0.14f) else Color(0xFF1A222D),
                            border = BorderStroke(1.dp, if (isSel) Color(0xFF00FFCC) else Color(0xFF283342)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSelectExercise(model)
                                    onDismiss()
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = isSel,
                                    onClick = {
                                        onSelectExercise(model)
                                        onDismiss()
                                    },
                                    colors = RadioButtonDefaults.colors(
                                        selectedColor = Color(0xFF00FFCC),
                                        unselectedColor = Color.Gray
                                    )
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = title,
                                        color = if (isSel) Color(0xFF00FFCC) else Color.White,
                                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                        fontSize = 13.5.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (model.usesPeakVelocity) {
                                            "PV (Pico) • MVT: ${String.format(Locale.US, "%.2f", mvt)} m/s"
                                        } else {
                                            "VM (Media) • MVT: ${String.format(Locale.US, "%.2f", mvt)} m/s"
                                        },
                                        color = Color(0xFF94A3B8),
                                        fontSize = 11.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
