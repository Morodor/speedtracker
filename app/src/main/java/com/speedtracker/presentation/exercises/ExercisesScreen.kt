package com.speedtracker.presentation.exercises

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.OpenInNew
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.speedtracker.core.math.VBTExerciseFamily
import com.speedtracker.core.math.VBTExerciseModel
import com.speedtracker.data.ExerciseRepository
import com.speedtracker.data.ScientificReferences
import com.speedtracker.presentation.theme.VBTLabColors
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExercisesScreen() {
    val context = LocalContext.current
    var refreshVersion by remember { mutableIntStateOf(0) }
    var selectedFamilyFilter by remember { mutableStateOf<VBTExerciseFamily?>(null) }
    var editingExercise by remember { mutableStateOf<VBTExerciseModel?>(null) }
    var showConfirmResetAll by remember { mutableStateOf(false) }
    var showStudiesDialog by remember { mutableStateOf(false) }
    var expandedDlp by remember { mutableStateOf(false) }
    var expandedHill by remember { mutableStateOf(false) }

    val exercises = remember(selectedFamilyFilter, refreshVersion) {
        VBTExerciseModel.values().filter {
            selectedFamilyFilter == null || it.family == selectedFamilyFilter
        }
    }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                color = VBTLabColors.AccentMint.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(0.8.dp, VBTLabColors.AccentMint.copy(alpha = 0.45f))
                            ) {
                                Icon(
                                    imageVector = Icons.Default.FitnessCenter,
                                    contentDescription = null,
                                    tint = VBTLabColors.AccentMint,
                                    modifier = Modifier.padding(6.dp).size(18.dp)
                                )
                            }
                            Text(
                                "Ejercicios VBT",
                                fontWeight = FontWeight.Bold,
                                color = VBTLabColors.TextPrimary,
                                fontSize = 18.sp
                            )
                        }
                    },
                    actions = {
                        TextButton(onClick = { showConfirmResetAll = true }) {
                            Icon(
                                imageVector = Icons.Default.RestartAlt,
                                contentDescription = "Restaurar",
                                tint = VBTLabColors.AccentAmber,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                "Restaurar",
                                color = VBTLabColors.AccentAmber,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = VBTLabColors.BgTopBar)
                )
                Divider(color = VBTLabColors.BorderSubtle, thickness = 0.8.dp)
            }
        },
        containerColor = VBTLabColors.BgCanvas
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Explicación desplegable de los dos sistemas: DLP y Ley de Hill
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(VBTExerciseFamily.DLP_OLYMPIC, VBTExerciseFamily.HILL_TRADITIONAL).forEach { fam ->
                        val (title, desc) = ExerciseRepository.getFamilyExplanation(fam)
                        val isDlp = fam == VBTExerciseFamily.DLP_OLYMPIC
                        val isExpanded = if (isDlp) expandedDlp else expandedHill
                        val accent = if (isDlp) Color(0xFF00FFCC) else Color(0xFF38BDF8)
                        val shortSummary = if (isDlp) {
                            "Movimientos olímpicos/balísticos • Vel. Pico (PV: 1.25–1.85 m/s)"
                        } else {
                            "Fuerza tradicional (Hill, 1938) • Vel. Media Propulsiva (VMP: 0.15–0.35 m/s)"
                        }
                        Surface(
                            onClick = {
                                if (isDlp) expandedDlp = !expandedDlp else expandedHill = !expandedHill
                            },
                            color = Color(0xFF161D26),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, accent.copy(alpha = if (isExpanded) 0.55f else 0.30f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Info,
                                            contentDescription = null,
                                            tint = accent,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = title,
                                                color = accent,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 12.5.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (!isExpanded) {
                                                Text(
                                                    text = shortSummary,
                                                    color = Color(0xFF94A3B8),
                                                    fontSize = 10.5.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                    Icon(
                                        imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                        contentDescription = if (isExpanded) "Contraer" else "Desplegar",
                                        tint = accent,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                AnimatedVisibility(
                                    visible = isExpanded,
                                    enter = expandVertically(),
                                    exit = shrinkVertically()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(top = 6.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Divider(color = accent.copy(alpha = 0.2f), thickness = 0.6.dp)
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = desc,
                                            color = Color(0xFFCBD5E1),
                                            fontSize = 11.5.sp,
                                            lineHeight = 16.5.sp
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Acceso directo único a los estudios científicos revisados por pares
                    Surface(
                        onClick = { showStudiesDialog = true },
                        color = Color(0xFF13202B),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, Color(0xFF00FFCC).copy(alpha = 0.55f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.MenuBook,
                                    contentDescription = null,
                                    tint = Color(0xFF00FFCC),
                                    modifier = Modifier.size(18.dp)
                                )
                                Column {
                                    Text(
                                        text = "📚 Consultar Estudios Científicos (${ScientificReferences.papers.size})",
                                        color = Color(0xFF00FFCC),
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp
                                    )
                                    Text(
                                        text = "Hill (1938), González-Badillo, Sánchez-Medina, Suchomel, Gourgoulis...",
                                        color = Color(0xFF94A3B8),
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Text(
                                text = "Ver ▸",
                                color = Color(0xFF00FFCC),
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.5.sp
                            )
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
                                        text = if (isDlp) "DLP • Vel. Pico (PV)" else "Ley de Hill • VMP",
                                        color = badgeColor,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "• Umbral ${model.thresholdMetricLabel}: ${String.format(Locale.US, "%.2f", custom.customMvt)} m/s",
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
                        Text(
                            text = "📚 Ref: ${model.referenceCitation}",
                            color = Color(0xFF38BDF8),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }

    if (showStudiesDialog) {
        Dialog(
            onDismissRequest = { showStudiesDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth(0.93f)
                    .fillMaxHeight(0.84f),
                shape = RoundedCornerShape(18.dp),
                color = Color(0xFF12161D),
                border = BorderStroke(1.2.dp, Color(0xFF00FFCC).copy(alpha = 0.5f))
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
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Respaldo Científico VBT (${ScientificReferences.papers.size})",
                                color = Color(0xFF00FFCC),
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp
                            )
                            Text(
                                text = "Toca cualquier estudio para abrirlo en PubMed",
                                color = Color(0xFF94A3B8),
                                fontSize = 11.sp
                            )
                        }
                        IconButton(onClick = { showStudiesDialog = false }) {
                            Icon(Icons.Default.Close, contentDescription = "Cerrar", tint = Color.Gray)
                        }
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ScientificReferences.papers.forEach { paper ->
                            Surface(
                                onClick = {
                                    try {
                                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(paper.url)).apply {
                                            flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                        }
                                        context.startActivity(intent)
                                    } catch (_: Exception) {
                                        Toast.makeText(context, "No se pudo abrir el enlace", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                color = Color(0xFF18202B),
                                border = BorderStroke(1.dp, Color(0xFF2B394B)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "${paper.authorsYear} • ${paper.category}",
                                            color = Color(0xFF00FFCC),
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 11.5.sp,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Icon(
                                            imageVector = Icons.Default.OpenInNew,
                                            contentDescription = "Abrir PubMed",
                                            tint = Color(0xFF00FFCC),
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                    Text(
                                        text = paper.title,
                                        color = Color.White,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 11.5.sp,
                                        lineHeight = 15.sp
                                    )
                                    Text(
                                        text = paper.journal,
                                        color = Color(0xFF38BDF8),
                                        fontSize = 10.5.sp
                                    )
                                    Text(
                                        text = paper.summary,
                                        color = Color(0xFFCBD5E1),
                                        fontSize = 11.sp,
                                        lineHeight = 15.sp
                                    )
                                }
                            }
                        }
                    }

                    Button(
                        onClick = { showStudiesDialog = false },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00FFCC), contentColor = Color.Black),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().height(42.dp)
                    ) {
                        Text("Cerrar", fontWeight = FontWeight.Bold)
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
                        label = { Text(if (model.usesPeakVelocity) "Umbral VP 1RM (m/s)" else "Umbral VMP 1RM (m/s)") },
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
