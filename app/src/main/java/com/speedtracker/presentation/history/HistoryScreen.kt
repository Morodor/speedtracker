package com.speedtracker.presentation.history

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.VideoView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import com.speedtracker.core.report.BiomechanicalPdfReportGenerator
import com.speedtracker.data.UserRepository
import com.speedtracker.domain.model.Session
import com.speedtracker.presentation.theme.VBTLabColors
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    userRepository: UserRepository,
    refreshKey: Int = 0
) {
    val context = LocalContext.current
    var sessions by remember(refreshKey) { mutableStateOf(userRepository.getSessions().sortedByDescending { it.timestamp }) }
    val allUsers = remember(sessions) { userRepository.getUsers() }
    val usersMap = remember(allUsers) { allUsers.associateBy { it.id } }

    var selectedFilter by remember { mutableStateOf("ALL") } // "ALL", "HILL", "DLP", "COMPLEX"
    var selectedAthleteFilterId by remember { mutableStateOf("ALL_ATHLETES") } // Por defecto: Todos los deportistas
    var videoSessionToPlay by remember { mutableStateOf<Session?>(null) }
    var pdfSessionToView by remember { mutableStateOf<Session?>(null) }
    var summarySessionToView by remember { mutableStateOf<Session?>(null) }

    fun isComplexSession(s: Session): Boolean {
        return !s.complexSummary.isNullOrBlank() ||
            s.activityType.contains("+") ||
            s.activityType.contains("Complex", ignoreCase = true) ||
            s.activityType.contains("Dos Tiempos", ignoreCase = true) ||
            s.activityType.contains("Clean & Jerk", ignoreCase = true)
    }

    fun isHillSession(s: Session): Boolean {
        if (isComplexSession(s)) return false
        val t = s.activityType
        val isOverheadSquat = t.contains("Arranque", ignoreCase = true) || t.contains("Overhead Squat", ignoreCase = true)
        return t.contains("Ley de Hill", ignoreCase = true) ||
            (t.contains("Sentadilla", ignoreCase = true) && !isOverheadSquat) ||
            t.contains("Front Squat", ignoreCase = true) ||
            (t.contains("Squat", ignoreCase = true) && !isOverheadSquat) ||
            t.contains("Press Banca", ignoreCase = true) ||
            t.contains("Bench", ignoreCase = true) ||
            t.contains("Peso Muerto", ignoreCase = true) ||
            t.contains("Deadlift", ignoreCase = true) ||
            t.contains("Hip Thrust", ignoreCase = true) ||
            t.contains("Militar", ignoreCase = true) ||
            t.contains("Overhead Press", ignoreCase = true)
    }

    fun isDlpSession(s: Session): Boolean {
        if (isComplexSession(s) || isHillSession(s)) return false
        return !s.activityType.startsWith("Salto", ignoreCase = true)
    }

    val athleteFilteredSessions = remember(sessions, selectedAthleteFilterId) {
        if (selectedAthleteFilterId == "ALL_ATHLETES") {
            sessions
        } else {
            sessions.filter { it.userId == selectedAthleteFilterId }
        }
    }

    val filteredSessions = remember(athleteFilteredSessions, selectedFilter) {
        when (selectedFilter) {
            "HILL" -> athleteFilteredSessions.filter { isHillSession(it) }
            "DLP" -> athleteFilteredSessions.filter { isDlpSession(it) }
            "COMPLEX" -> athleteFilteredSessions.filter { isComplexSession(it) }
            else -> athleteFilteredSessions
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
                                    imageVector = Icons.Default.History,
                                    contentDescription = null,
                                    tint = VBTLabColors.AccentMint,
                                    modifier = Modifier.padding(6.dp).size(18.dp)
                                )
                            }
                            Text(
                                "Historial Completo",
                                fontWeight = FontWeight.Bold,
                                color = VBTLabColors.TextPrimary,
                                fontSize = 18.sp
                            )
                        }
                    },
                    actions = {
                        if (sessions.isNotEmpty()) {
                            IconButton(onClick = { userRepository.shareSessionsCsv(context) }) {
                                Icon(Icons.Default.Share, contentDescription = "Exportar CSV", tint = VBTLabColors.AccentMint)
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = VBTLabColors.BgTopBar,
                        titleContentColor = VBTLabColors.TextPrimary
                    )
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
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 1. Selector desplegable de tipo de entrenamiento (Todos / Ley de Hill / DLP / Complex)
            item {
                var isCategoryDropdownExpanded by remember { mutableStateOf(false) }
                val hillCount = remember(athleteFilteredSessions) { athleteFilteredSessions.count { isHillSession(it) } }
                val dlpCount = remember(athleteFilteredSessions) { athleteFilteredSessions.count { isDlpSession(it) } }
                val complexCount = remember(athleteFilteredSessions) { athleteFilteredSessions.count { isComplexSession(it) } }

                val categoryItems = listOf(
                    "ALL" to "Todos (${athleteFilteredSessions.size})",
                    "HILL" to "Ley de Hill ($hillCount)",
                    "DLP" to "DLP ($dlpCount)",
                    "COMPLEX" to "Complex ($complexCount)"
                )
                val selectedCategoryLabel = categoryItems.find { it.first == selectedFilter }?.second ?: categoryItems.first().second

                Box(modifier = Modifier.fillMaxWidth()) {
                    Surface(
                        onClick = { isCategoryDropdownExpanded = true },
                        color = Color(0xFF181D22),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, Color(0xFF00FFCC).copy(alpha = 0.45f)),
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
                                    imageVector = Icons.Default.FitnessCenter,
                                    contentDescription = null,
                                    tint = Color(0xFF00FFCC),
                                    modifier = Modifier.size(17.dp)
                                )
                                Column {
                                    Text(
                                        text = "Filtrar por Modalidad",
                                        color = Color(0xFF94A3B8),
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = selectedCategoryLabel,
                                        color = Color(0xFF00FFCC),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Icon(
                                imageVector = Icons.Default.ArrowDropDown,
                                contentDescription = "Seleccionar modalidad",
                                tint = Color(0xFF00FFCC)
                            )
                        }
                    }

                    DropdownMenu(
                        expanded = isCategoryDropdownExpanded,
                        onDismissRequest = { isCategoryDropdownExpanded = false },
                        modifier = Modifier
                            .background(Color(0xFF1A222D))
                            .fillMaxWidth(0.88f)
                    ) {
                        categoryItems.forEach { (key, label) ->
                            val isSel = selectedFilter == key
                            DropdownMenuItem(
                                text = {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = label,
                                            color = if (isSel) Color(0xFF00FFCC) else Color.White,
                                            fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                            fontSize = 13.sp
                                        )
                                        if (isSel) {
                                            Icon(
                                                imageVector = Icons.Default.Check,
                                                contentDescription = null,
                                                tint = Color(0xFF00FFCC),
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                },
                                onClick = {
                                    selectedFilter = key
                                    isCategoryDropdownExpanded = false
                                }
                            )
                        }
                    }
                }
            }

            // 2. Selector de Deportista con Pop-up (por defecto: Todos los deportistas)
            item {
                var showAthleteFilterPopup by remember { mutableStateOf(false) }
                val selectedAthleteLabel = if (selectedAthleteFilterId == "ALL_ATHLETES") {
                    "Todos los deportistas (${sessions.size})"
                } else {
                    val userObj = allUsers.find { it.id == selectedAthleteFilterId }
                    val count = sessions.count { it.userId == selectedAthleteFilterId }
                    "${userObj?.name ?: "Atleta"} ($count)"
                }

                Surface(
                    onClick = { showAthleteFilterPopup = true },
                    color = Color(0xFF181D22),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, Color(0xFF00FFCC).copy(alpha = 0.45f)),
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
                                imageVector = Icons.Default.Person,
                                contentDescription = null,
                                tint = Color(0xFF00FFCC),
                                modifier = Modifier.size(17.dp)
                            )
                            Column {
                                Text(
                                    text = "Filtrar por Deportista",
                                    color = Color(0xFF94A3B8),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = selectedAthleteLabel,
                                    color = Color(0xFF00FFCC),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Icon(
                            imageVector = Icons.Default.ArrowDropDown,
                            contentDescription = "Seleccionar deportista",
                            tint = Color(0xFF00FFCC)
                        )
                    }
                }

                if (showAthleteFilterPopup) {
                    AlertDialog(
                        onDismissRequest = { showAthleteFilterPopup = false },
                        containerColor = Color(0xFF12161D),
                        titleContentColor = Color.White,
                        textContentColor = Color.White,
                        title = {
                            Text(
                                "Seleccionar Deportista",
                                color = Color(0xFF00FFCC),
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp
                            )
                        },
                        text = {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 320.dp)
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val isAllSelected = selectedAthleteFilterId == "ALL_ATHLETES"
                                Surface(
                                    onClick = {
                                        selectedAthleteFilterId = "ALL_ATHLETES"
                                        showAthleteFilterPopup = false
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (isAllSelected) Color(0xFF00FFCC).copy(alpha = 0.16f) else Color(0xFF1B222C),
                                    border = BorderStroke(1.dp, if (isAllSelected) Color(0xFF00FFCC) else Color(0xFF2C394A)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Todos los deportistas (${sessions.size})",
                                            color = if (isAllSelected) Color(0xFF00FFCC) else Color.White,
                                            fontWeight = if (isAllSelected) FontWeight.Bold else FontWeight.Medium,
                                            fontSize = 13.sp
                                        )
                                        if (isAllSelected) {
                                            Icon(
                                                imageVector = Icons.Default.Check,
                                                contentDescription = null,
                                                tint = Color(0xFF00FFCC),
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }

                                allUsers.forEach { user ->
                                    val count = sessions.count { it.userId == user.id }
                                    val isSel = selectedAthleteFilterId == user.id
                                    Surface(
                                        onClick = {
                                            selectedAthleteFilterId = user.id
                                            showAthleteFilterPopup = false
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (isSel) Color(0xFF00FFCC).copy(alpha = 0.16f) else Color(0xFF1B222C),
                                        border = BorderStroke(1.dp, if (isSel) Color(0xFF00FFCC) else Color(0xFF2C394A)),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 10.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "${user.name} ($count)",
                                                color = if (isSel) Color(0xFF00FFCC) else Color.White,
                                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                                fontSize = 13.sp,
                                                modifier = Modifier.weight(1f)
                                            )
                                            if (isSel) {
                                                Icon(
                                                    imageVector = Icons.Default.Check,
                                                    contentDescription = null,
                                                    tint = Color(0xFF00FFCC),
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = { showAthleteFilterPopup = false }) {
                                Text("Cerrar", color = Color(0xFF00FFCC))
                            }
                        }
                    )
                }
            }

            if (filteredSessions.isEmpty()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF262626))
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("Sin registros", color = Color.White, fontWeight = FontWeight.Bold)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text("No hay mediciones guardadas en este filtro.", color = Color.Gray, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            } else {
                val isProHistory = com.speedtracker.data.AppSubscriptionManager.isPro(context)
                val visibleSessions = if (isProHistory) {
                    filteredSessions
                } else {
                    filteredSessions.take(com.speedtracker.data.AppSubscriptionManager.FREE_HISTORY_LIMIT)
                }
                items(visibleSessions) { session ->
                    val athlete = usersMap[session.userId]
                    val hasVideo = !session.videoExportPath.isNullOrEmpty() && File(session.videoExportPath).exists()
                    val hasPdf = !session.pdfReportPath.isNullOrEmpty() && File(session.pdfReportPath).exists()

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF262626)),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            // Fila 1: Ícono + Nombre completo del atleta (1 línea) + Resultado destacado + Borrar
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        if (session.activityType == "JUMP") Icons.Default.Height else Icons.Default.FitnessCenter,
                                        contentDescription = null,
                                        tint = Color(0xFF00FFCC),
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = athlete?.name ?: "Atleta Invitado",
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    val valStr = if (session.activityType == "JUMP") {
                                        "${String.format(Locale.US, "%.1f", session.result * 100)} cm"
                                    } else {
                                        "${String.format(Locale.US, "%.2f", session.result)} m/s"
                                    }
                                    Text(
                                        text = valStr,
                                        color = Color(0xFF00FFCC),
                                        fontWeight = FontWeight.Black,
                                        fontSize = 16.sp
                                    )
                                    IconButton(
                                        onClick = {
                                            userRepository.deleteSession(session.id)
                                            sessions = userRepository.getSessions().sortedByDescending { it.timestamp }
                                        },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.DeleteOutline,
                                            contentDescription = "Borrar",
                                            tint = Color.Gray,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }

                            // Fila 2: Ejercicio + Fecha en la misma línea aprovechando el ancho completo
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = session.activityType,
                                    color = Color(0xFF00E5FF),
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = formatHistoryDate(session.timestamp),
                                    color = Color.Gray,
                                    fontSize = 10.5.sp,
                                    maxLines = 1
                                )
                            }

                            // Fila 3 (si aplica): Métricas en una sola línea limpia
                            val metricsLine = if (session.activityType == "JUMP") {
                                when {
                                    session.rsi != null && session.contactTimeMs != null ->
                                        "${session.jumpType ?: "DJ"} • RSI: ${String.format(Locale.US, "%.2f", session.rsi)} • Tc: ${session.contactTimeMs}ms"
                                    session.powerWatts != null ->
                                        "${session.jumpType ?: "Salto"} • ${session.powerWatts.toInt()} W"
                                    else -> session.jumpType ?: ""
                                }
                            } else {
                                buildList {
                                    if (session.loadKg != null) add("${session.loadKg.toInt()} kg")
                                    if (session.meanVelocity != null) add("MV: ${String.format(Locale.US, "%.2f", session.meanVelocity)} m/s")
                                    if (session.horizontalDeviationCm != null) add("Desv: ${String.format(Locale.US, "%.1f", session.horizontalDeviationCm)}cm")
                                }.joinToString(" • ")
                            }

                            if (metricsLine.isNotEmpty()) {
                                Text(
                                    text = metricsLine,
                                    color = Color.LightGray,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Divider(color = Color(0xFF333333), thickness = 1.dp)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedButton(
                                    onClick = { summarySessionToView = session },
                                    modifier = Modifier.weight(1f).height(32.dp),
                                    contentPadding = PaddingValues(horizontal = 4.dp),
                                    border = BorderStroke(1.dp, Color(0xFF94A3B8)),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                                ) {
                                    Icon(Icons.Default.QueryStats, contentDescription = "Ver Datos", modifier = Modifier.size(14.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Datos", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                }
                                if (hasVideo) {
                                    OutlinedButton(
                                        onClick = { videoSessionToPlay = session },
                                        modifier = Modifier.weight(1f).height(32.dp),
                                        contentPadding = PaddingValues(horizontal = 4.dp),
                                        border = BorderStroke(1.dp, Color(0xFF00FFCC)),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF00FFCC))
                                    ) {
                                        Icon(Icons.Default.PlayCircle, contentDescription = "Ver Video", modifier = Modifier.size(14.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Video", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                    }
                                }
                                if (hasPdf) {
                                    OutlinedButton(
                                        onClick = { pdfSessionToView = session },
                                        modifier = Modifier.weight(1f).height(32.dp),
                                        contentPadding = PaddingValues(horizontal = 4.dp),
                                        border = BorderStroke(1.dp, Color(0xFF00E5FF)),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF00E5FF))
                                    ) {
                                        Icon(Icons.Default.PictureAsPdf, contentDescription = "Ver Informe PDF", modifier = Modifier.size(14.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("PDF", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item {
                val isProHistory = com.speedtracker.data.AppSubscriptionManager.isPro(context)
                if (!isProHistory && filteredSessions.size > com.speedtracker.data.AppSubscriptionManager.FREE_HISTORY_LIMIT) {
                    var showHistoryPro by remember { mutableStateOf(false) }
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF1B2430)),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFFF9800).copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                "Historial limitado a las últimas ${com.speedtracker.data.AppSubscriptionManager.FREE_HISTORY_LIMIT} sesiones (Versión Gratis)",
                                color = Color(0xFFFFB74D),
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.5.sp
                            )
                            Text(
                                "Tienes ${filteredSessions.size} mediciones registradas. Desbloquea VBTLab Pro (pago único) para acceder a tu historial completo.",
                                color = Color(0xFFCBD5E1),
                                fontSize = 11.5.sp
                            )
                            Button(
                                onClick = { showHistoryPro = true },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFFFF9800),
                                    contentColor = Color.Black
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Desbloquear Historial Completo", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        }
                    }
                    if (showHistoryPro) {
                        com.speedtracker.presentation.components.ProUpgradeDialog(
                            reasonTitle = "Historial Completo (VBTLab Pro)",
                            reasonSubtitle = "En la versión Gratis se muestran las últimas ${com.speedtracker.data.AppSubscriptionManager.FREE_HISTORY_LIMIT} sesiones. Con VBTLab Pro accedes a todo tu historial sin límite.",
                            onActivateProDemo = if (com.speedtracker.BuildConfig.DEBUG) {
                                {
                                    com.speedtracker.data.AppSubscriptionManager.setPro(context, true)
                                    showHistoryPro = false
                                }
                            } else null,
                            onDismiss = { showHistoryPro = false }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(32.dp))
            }
        }
    }

    videoSessionToPlay?.let { session ->
        val vFile = session.videoExportPath?.let { File(it) }
        if (vFile != null && vFile.exists()) {
            val athleteName = usersMap[session.userId]?.name ?: "Atleta"
            SavedVideoPlayerDialog(
                videoFile = vFile,
                title = "${session.activityType} • $athleteName",
                onDismiss = { videoSessionToPlay = null }
            )
        } else {
            videoSessionToPlay = null
        }
    }

    pdfSessionToView?.let { session ->
        val pFile = session.pdfReportPath?.let { File(it) }
        if (pFile != null && pFile.exists()) {
            val athleteName = usersMap[session.userId]?.name ?: "Atleta"
            SavedPdfReportDialog(
                pdfFile = pFile,
                title = "Informe PDF • ${session.activityType} ($athleteName)",
                onDismiss = { pdfSessionToView = null }
            )
        } else {
            pdfSessionToView = null
        }
    }

    summarySessionToView?.let { session ->
        val athlete = usersMap[session.userId]
        com.speedtracker.presentation.components.SavedSessionSummaryDialog(
            session = session,
            athleteName = athlete?.name ?: "Atleta",
            athleteWeightKg = athlete?.bodyWeightKg ?: 75.0,
            onDismiss = { summarySessionToView = null }
        )
    }
}

@Composable
fun SavedVideoPlayerDialog(
    videoFile: File,
    title: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var videoViewRef by remember { mutableStateOf<VideoView?>(null) }
    var isPlaying by remember { mutableStateOf(true) }

    androidx.compose.ui.window.Dialog(
        onDismissRequest = {
            try { videoViewRef?.stopPlayback() } catch (e: Exception) {}
            onDismiss()
        },
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .wrapContentHeight(),
            shape = RoundedCornerShape(14.dp),
            color = Color(0xFF161A20),
            border = BorderStroke(1.dp, Color(0x5500FFCC))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = title,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = {
                            try { videoViewRef?.stopPlayback() } catch (e: Exception) {}
                            onDismiss()
                        },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Cerrar", tint = Color.LightGray)
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(420.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
                    AndroidView(
                        factory = { ctx ->
                            VideoView(ctx).apply {
                                setVideoURI(Uri.fromFile(videoFile))
                                setOnPreparedListener { mp ->
                                    mp.isLooping = true
                                    start()
                                    isPlaying = true
                                }
                                videoViewRef = this
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalButton(
                        onClick = {
                            videoViewRef?.let { vv ->
                                if (vv.isPlaying) {
                                    vv.pause()
                                    isPlaying = false
                                } else {
                                    vv.start()
                                    isPlaying = true
                                }
                            }
                        },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = Color(0xFF262D37),
                            contentColor = Color(0xFF00FFCC)
                        )
                    ) {
                        Icon(
                            if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (isPlaying) "Pausar" else "Reproducir", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }

                    Button(
                        onClick = {
                            openOrShareVideoFile(context, videoFile)
                        },
                        modifier = Modifier.weight(1.2f),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF00FFCC),
                            contentColor = Color.Black
                        )
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Compartir Video", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

fun openOrShareVideoFile(context: Context, videoFile: File) {
    try {
        val contentUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            videoFile
        )
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, contentUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        context.startActivity(Intent.createChooser(shareIntent, "Compartir o Abrir Video Analizado").apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        })
    } catch (e: Exception) {
        e.printStackTrace()
    }
}

@Composable
fun SavedPdfReportDialog(
    pdfFile: File,
    title: String,
    isDarkTheme: Boolean? = null,
    onToggleTheme: ((Boolean) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var renderedPages by remember(pdfFile) { mutableStateOf<List<android.graphics.Bitmap>>(emptyList()) }
    var isLoading by remember(pdfFile) { mutableStateOf(true) }

    LaunchedEffect(pdfFile) {
        isLoading = true
        renderedPages = BiomechanicalPdfReportGenerator.renderPdfAllPagesToBitmaps(pdfFile)
        isLoading = false
    }

    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .wrapContentHeight(),
            shape = RoundedCornerShape(14.dp),
            color = Color(0xFF161A20),
            border = BorderStroke(1.dp, Color(0x5500FFCC))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = title,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.5.sp,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Cerrar", tint = Color.LightGray)
                    }
                }

                if (isDarkTheme != null && onToggleTheme != null) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Tema del informe:",
                            color = Color(0xFF94A3B8),
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(true to "🌙 Oscuro", false to "☀️ Claro").forEach { (darkOpt, label) ->
                                val isSel = isDarkTheme == darkOpt
                                Surface(
                                    onClick = { if (!isSel) onToggleTheme(darkOpt) },
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (isSel) Color(0xFF00FFCC).copy(alpha = 0.2f) else Color(0xFF1F2733),
                                    border = BorderStroke(
                                        1.dp,
                                        if (isSel) Color(0xFF00FFCC) else Color(0xFF334155)
                                    )
                                ) {
                                    Text(
                                        text = label,
                                        color = if (isSel) Color(0xFF00FFCC) else Color(0xFFCBD5E1),
                                        fontSize = 11.sp,
                                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(470.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isDarkTheme == false) Color(0xFFF8FAFC) else Color(0xFF0B0F17)),
                    contentAlignment = Alignment.Center
                ) {
                    if (isLoading) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = Color(0xFF00FFCC))
                            Spacer(modifier = Modifier.height(8.dp))
                            Text("Renderizando Informe Biomecánico...", color = Color(0xFF94A3B8), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    } else if (renderedPages.isNotEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            renderedPages.forEachIndexed { idx, bmp ->
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "Informe PDF página ${idx + 1}",
                                    contentScale = ContentScale.FillWidth,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    } else {
                        Text(
                            "Listo para abrir o compartir en visor externo.",
                            color = Color(0xFF0F172A),
                            fontSize = 12.sp
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalButton(
                        onClick = {
                            BiomechanicalPdfReportGenerator.openPdfInExternalViewer(context, pdfFile)
                        },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = Color(0xFF262D37),
                            contentColor = Color(0xFF00FFCC)
                        )
                    ) {
                        Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Visor Externo", fontWeight = FontWeight.Bold, fontSize = 11.5.sp)
                    }

                    Button(
                        onClick = {
                            BiomechanicalPdfReportGenerator.openOrSharePdf(context, pdfFile)
                        },
                        modifier = Modifier.weight(1.15f),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF00FFCC),
                            contentColor = Color.Black
                        )
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Compartir PDF", fontWeight = FontWeight.Bold, fontSize = 11.5.sp)
                    }
                }
            }
        }
    }
}

fun formatHistoryDate(timestamp: Long): String {
    val sdf = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())
    return sdf.format(Date(timestamp))
}
