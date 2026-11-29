package com.speedtracker.presentation.exercises

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.speedtracker.core.math.VBTExerciseFamily
import com.speedtracker.core.math.VBTExerciseModel
import com.speedtracker.data.ExerciseRepository
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExercisesScreen() {
    val context = LocalContext.current
    var refreshVersion by remember { mutableIntStateOf(0) }
    var selectedFamilyFilter by remember { mutableStateOf<VBTExerciseFamily?>(null) }
    var editingExercise by remember { mutableStateOf<VBTExerciseModel?>(null) }
    var showConfirmResetAll by remember { mutableStateOf(false) }

    val exercises = remember(selectedFamilyFilter, refreshVersion) {
        VBTExerciseModel.values().filter {
            selectedFamilyFilter == null || it.family == selectedFamilyFilter
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.FitnessCenter,
                            contentDescription = null,
                            tint = Color(0xFF00FFCC),
                            modifier = Modifier.size(22.dp)
                        )
                        Text(
                            "Ejercicios VBT",
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF00FFCC)
                        )
                    }
                },
                actions = {
                    TextButton(onClick = { showConfirmResetAll = true }) {
                        Icon(
                            imageVector = Icons.Default.RestartAlt,
                            contentDescription = "Restaurar",
                            tint = Color(0xFFFF9800),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            "Restaurar",
                            color = Color(0xFFFF9800),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF121212))
            )
        },
        containerColor = Color(0xFF1E1E1E)
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Explicación de los dos sistemas: DLP y Ley de Hill
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(VBTExerciseFamily.DLP_OLYMPIC, VBTExerciseFamily.HILL_TRADITIONAL).forEach { fam ->
                        val (title, desc) = ExerciseRepository.getFamilyExplanation(fam)
                        val isDlp = fam == VBTExerciseFamily.DLP_OLYMPIC
                        val accent = if (isDlp) Color(0xFF00FFCC) else Color(0xFF38BDF8)
                        Surface(
                            color = Color(0xFF161D26),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Info,
                                        contentDescription = null,
                                        tint = accent,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = title,
                                        color = accent,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.5.sp
                                    )
                                }
                                Text(
                                    text = desc,
                                    color = Color(0xFFCBD5E1),
                                    fontSize = 11.sp,
                                    lineHeight = 15.sp
                                )
                            }
                        }
                    }
                }
            }

            // Filtros por familia
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val tabs = listOf(
                        null to "Todos (${VBTExerciseModel.values().size})",
                        VBTExerciseFamily.DLP_OLYMPIC to "Olímpicos (DLP)",
                        VBTExerciseFamily.HILL_TRADITIONAL to "Ley de Hill"
                    )
                    tabs.forEach { (fam, label) ->
                        val isSel = selectedFamilyFilter == fam
                        Surface(
                            onClick = { selectedFamilyFilter = fam },
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSel) Color(0xFF00FFCC) else Color(0xFF262626),
                            border = BorderStroke(
                                1.dp,
                                if (isSel) Color(0xFF00FFCC) else Color(0xFF3A3A3A)
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(36.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 4.dp)) {
                                Text(
                                    text = label,
                                    color = if (isSel) Color.Black else Color.LightGray,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }

            // Lista de ejercicios editables
            items(exercises, key = { it.name }) { model ->
                val custom = remember(model, refreshVersion) {
                    ExerciseRepository.getCustomization(context, model)
                }
                val isDlp = model.family == VBTExerciseFamily.DLP_OLYMPIC
                val badgeColor = if (isDlp) Color(0xFF00FFCC) else Color(0xFF38BDF8)

                Surface(
                    color = Color(0xFF242830),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(
                        1.dp,
                        if (custom.isCustomized) Color(0xFF00FFCC).copy(alpha = 0.6f) else Color(0xFF323844)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = custom.customName,
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.5.sp
                                )
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (isDlp) "DLP • Vel. Pico (PV)" else "Ley de Hill • Vel. Media (VM)",
                                        color = badgeColor,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "• MVT: ${String.format(Locale.US, "%.2f", custom.customMvt)} m/s",
                                        color = Color(0xFF94A3B8),
                                        fontSize = 10.5.sp
                                    )
                                }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (custom.isCustomized) {
                                    IconButton(
                                        onClick = {
                                            ExerciseRepository.resetExercise(context, model)
                                            refreshVersion++
                                            Toast.makeText(context, "Ejercicio restaurado", Toast.LENGTH_SHORT).show()
                                        },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.RestartAlt,
                                            contentDescription = "Restaurar",
                                            tint = Color(0xFFFF9800),
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = { editingExercise = model },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Edit,
                                        contentDescription = "Editar ejercicio",
                                        tint = Color(0xFF00FFCC),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }

                        Text(
                            text = custom.customDescription,
                            color = Color(0xFFCBD5E1),
                            fontSize = 11.5.sp,
                            lineHeight = 16.sp
                        )
                    }
                }
            }
        }
    }

    // Pop-up para editar un ejercicio
    editingExercise?.let { model ->
        val current = remember(model, refreshVersion) {
            ExerciseRepository.getCustomization(context, model)
        }
        var nameInput by remember(model) { mutableStateOf(current.customName) }
        var descInput by remember(model) { mutableStateOf(current.customDescription) }
        var mvtInput by remember(model) { mutableStateOf(String.format(Locale.US, "%.2f", current.customMvt)) }

        AlertDialog(
            onDismissRequest = { editingExercise = null },
            containerColor = Color(0xFF12161D),
            titleContentColor = Color.White,
            textContentColor = Color.White,
            title = {
                Text(
                    "Editar Ejercicio",
                    color = Color(0xFF00FFCC),
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { nameInput = it },
                        label = { Text("Nombre del ejercicio") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = Color(0xFF00FFCC),
                            unfocusedBorderColor = Color(0xFF334155),
                            focusedLabelColor = Color(0xFF00FFCC),
                            unfocusedLabelColor = Color(0xFF94A3B8)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = mvtInput,
                        onValueChange = { mvtInput = it },
                        label = { Text("Umbral MVT 1RM (m/s)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = Color(0xFF00FFCC),
                            unfocusedBorderColor = Color(0xFF334155),
                            focusedLabelColor = Color(0xFF00FFCC),
                            unfocusedLabelColor = Color(0xFF94A3B8)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = descInput,
                        onValueChange = { descInput = it },
                        label = { Text("Descripción / Qué entrena") },
                        minLines = 3,
                        maxLines = 5,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = Color(0xFF00FFCC),
                            unfocusedBorderColor = Color(0xFF334155),
                            focusedLabelColor = Color(0xFF00FFCC),
                            unfocusedLabelColor = Color(0xFF94A3B8)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val parsedMvt = mvtInput.replace(",", ".").toDoubleOrNull() ?: model.mvt
                        ExerciseRepository.saveCustomization(context, model, nameInput, descInput, parsedMvt)
                        refreshVersion++
                        editingExercise = null
                        Toast.makeText(context, "Cambios guardados", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00FFCC), contentColor = Color.Black)
                ) {
                    Text("Guardar", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                Row {
                    TextButton(
                        onClick = {
                            ExerciseRepository.resetExercise(context, model)
                            refreshVersion++
                            editingExercise = null
                            Toast.makeText(context, "Restaurado al original", Toast.LENGTH_SHORT).show()
                        }
                    ) {
                        Text("Restaurar", color = Color(0xFFFF9800))
                    }
                    TextButton(onClick = { editingExercise = null }) {
                        Text("Cancelar", color = Color.Gray)
                    }
                }
            }
        )
    }

    if (showConfirmResetAll) {
        AlertDialog(
            onDismissRequest = { showConfirmResetAll = false },
            containerColor = Color(0xFF12161D),
            titleContentColor = Color.White,
            textContentColor = Color.White,
            title = { Text("Restaurar Ejercicios", color = Color(0xFFFF9800), fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "¿Deseas restaurar todos los nombres, descripciones y umbrales MVT a sus valores científicos originales?",
                    color = Color(0xFFCBD5E1),
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        ExerciseRepository.resetAll(context)
                        refreshVersion++
                        showConfirmResetAll = false
                        Toast.makeText(context, "Todos los ejercicios restaurados", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF9800), contentColor = Color.Black)
                ) {
                    Text("Restaurar Todo", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmResetAll = false }) {
                    Text("Cancelar", color = Color.Gray)
                }
            }
        )
    }
}
