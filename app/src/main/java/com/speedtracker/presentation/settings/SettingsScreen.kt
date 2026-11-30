package com.speedtracker.presentation.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.speedtracker.BuildConfig
import com.speedtracker.core.update.AppReleaseInfo
import com.speedtracker.core.update.AppUpdateManager
import com.speedtracker.core.update.UpdateCheckResult
import com.speedtracker.data.AppSubscriptionManager
import com.speedtracker.presentation.components.AppUpdateDialog
import com.speedtracker.presentation.components.ProUpgradeDialog
import kotlinx.coroutines.launch

private data class ScientificPaper(
    val title: String,
    val authorsYear: String,
    val journal: String,
    val summary: String,
    val url: String
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen() {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("speed_tracker_settings", Context.MODE_PRIVATE) }

    var defaultPlateMm by remember {
        mutableStateOf(prefs.getInt("default_plate_mm", 450).toString())
    }
    var defaultPdfDark by remember {
        mutableStateOf(prefs.getBoolean("default_pdf_dark", true))
    }

    var isCheckingUpdate by remember { mutableStateOf(false) }
    var availableRelease by remember { mutableStateOf<AppReleaseInfo?>(null) }

    var coachName by remember { mutableStateOf(AppSubscriptionManager.getCoachName(context)) }
    var isPro by remember { mutableStateOf(AppSubscriptionManager.isPro(context)) }
    var showUpgradeDialog by remember { mutableStateOf(false) }
    val remainingFreePdfs = remember(isPro) { AppSubscriptionManager.getRemainingFreePdfsToday(context) }
    val voicePrefs = remember { context.getSharedPreferences("speed_audio_coach_prefs", Context.MODE_PRIVATE) }
    var speakPeakVelocity by remember { mutableStateOf(voicePrefs.getBoolean("speak_peak_velocity", true)) }

    val papers = remember {
        listOf(
            ScientificPaper(
                title = "Movement velocity as a measure of loading intensity in resistance training",
                authorsYear = "González-Badillo & Sánchez-Medina (2010)",
                journal = "Int J Sports Med • PMID: 20180176",
                summary = "Base científica de la relación carga–velocidad (Ley de Hill) usada para estimar el %1RM mediante Velocidad Media Propulsiva (VMP).",
                url = "https://pubmed.ncbi.nlm.nih.gov/20180176/"
            ),
            ScientificPaper(
                title = "Velocity loss as an indicator of neuromuscular fatigue during resistance training",
                authorsYear = "Sánchez-Medina & González-Badillo (2011)",
                journal = "Med Sci Sports Exerc • PMID: 21311352",
                summary = "Valida la pérdida porcentual de velocidad intraserie como indicador objetivo de fatiga neuromuscular y metabólica.",
                url = "https://pubmed.ncbi.nlm.nih.gov/21311352/"
            ),
            ScientificPaper(
                title = "Effects of velocity loss during resistance training on athletic performance, strength gains and muscle adaptations",
                authorsYear = "Pareja-Blanco et al. (2017)",
                journal = "Scand J Med Sci Sports • PMID: 27038416",
                summary = "Demuestra que limitar la pérdida de velocidad al 10–20% optimiza fuerza y potencia sin generar fatiga residual excesiva.",
                url = "https://pubmed.ncbi.nlm.nih.gov/27038416/"
            ),
            ScientificPaper(
                title = "Weightlifting Pulling Derivatives: Rationale for Implementation and Application",
                authorsYear = "Suchomel, Comfort & Stone (2015)",
                journal = "Sports Medicine • DOI: 10.1007/s40279-015-0314-y",
                summary = "Fundamenta el uso de derivados del levantamiento olímpico (DLP) y la Velocidad Pico (PV) para medir potencia y triple extensión.",
                url = "https://doi.org/10.1007/s40279-015-0314-y"
            )
        )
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
                            imageVector = Icons.Default.Settings,
                            contentDescription = null,
                            tint = Color(0xFF00FFCC),
                            modifier = Modifier.size(22.dp)
                        )
                        Text(
                            "Ajustes & Respaldo",
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF00FFCC)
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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Preferencias generales
            item {
                Surface(
                    color = Color(0xFF161D26),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, Color(0xFF283444)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            "Preferencias de VBTLab",
                            color = Color(0xFF00FFCC),
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )

                        // Nombre del Entrenador
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                "Nombre del Entrenador",
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp
                            )
                            Text(
                                "Visible en los informes PDF en VBTLab Pro",
                                color = Color(0xFF94A3B8),
                                fontSize = 11.sp
                            )
                            OutlinedTextField(
                                value = coachName,
                                onValueChange = {
                                    coachName = it
                                    AppSubscriptionManager.setCoachName(context, it)
                                },
                                placeholder = { Text("Ej. Prof. Carlos Ruiz", color = Color(0xFF64748B)) },
                                singleLine = true,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = Color(0xFF00FFCC),
                                    unfocusedTextColor = Color.White,
                                    focusedBorderColor = Color(0xFF00FFCC),
                                    unfocusedBorderColor = Color(0xFF334155)
                                ),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        Divider(color = Color(0xFF263140))

                        // Plan de Suscripción
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Text(
                                    if (isPro) "Plan: VBTLab Pro ⚡" else "Plan: Versión Gratis",
                                    color = if (isPro) Color(0xFF00FFCC) else Color.White,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp
                                )
                                Text(
                                    if (isPro) {
                                        "PDFs ilimitados • Medición en vivo • Firma de entrenador"
                                    } else {
                                        "$remainingFreePdfs/${AppSubscriptionManager.FREE_DAILY_PDF_LIMIT} informes PDF disponibles hoy"
                                    },
                                    color = Color(0xFF94A3B8),
                                    fontSize = 11.sp
                                )
                            }
                            if (!isPro) {
                                Button(
                                    onClick = { showUpgradeDialog = true },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xFFFF9800),
                                        contentColor = Color.Black
                                    ),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Text("Ser Pro", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                }
                            }
                        }

                        if (BuildConfig.DEBUG) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "Simular VBTLab Pro (Solo Debug)",
                                    color = Color(0xFFFBBF24),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                Switch(
                                    checked = isPro,
                                    onCheckedChange = { enabled ->
                                        isPro = enabled
                                        AppSubscriptionManager.setPro(context, enabled)
                                    },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = Color.Black,
                                        checkedTrackColor = Color(0xFF00FFCC)
                                    )
                                )
                            }
                        }

                        Divider(color = Color(0xFF263140))

                        // Diámetro del disco por defecto
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Text(
                                    "Diámetro de disco (mm)",
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp
                                )
                                Text(
                                    "Estándar olímpico IWF: 450 mm",
                                    color = Color(0xFF94A3B8),
                                    fontSize = 11.sp
                                )
                            }
                            OutlinedTextField(
                                value = defaultPlateMm,
                                onValueChange = { v ->
                                    val clean = v.filter { it.isDigit() }.take(3)
                                    defaultPlateMm = clean
                                    clean.toIntOrNull()?.takeIf { it in 100..600 }?.let { mm ->
                                        prefs.edit().putInt("default_plate_mm", mm).apply()
                                    }
                                },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = Color(0xFF00FFCC),
                                    unfocusedTextColor = Color.White,
                                    focusedBorderColor = Color(0xFF00FFCC),
                                    unfocusedBorderColor = Color(0xFF334155)
                                ),
                                modifier = Modifier.width(88.dp)
                            )
                        }

                        Divider(color = Color(0xFF263140))

                        // Tema por defecto del informe PDF
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "Tema de informes PDF",
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp
                                )
                                Text(
                                    if (defaultPdfDark) "Oscuro (por defecto)" else "Claro",
                                    color = Color(0xFF94A3B8),
                                    fontSize = 11.sp
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(true to "🌙 Oscuro", false to "☀️ Claro").forEach { (darkOpt, label) ->
                                    val isSel = defaultPdfDark == darkOpt
                                    Surface(
                                        onClick = {
                                            defaultPdfDark = darkOpt
                                            prefs.edit().putBoolean("default_pdf_dark", darkOpt).apply()
                                        },
                                        shape = RoundedCornerShape(8.dp),
                                        color = if (isSel) Color(0xFF00FFCC).copy(alpha = 0.2f) else Color(0xFF222A35),
                                        border = BorderStroke(1.dp, if (isSel) Color(0xFF00FFCC) else Color(0xFF334155))
                                    ) {
                                        Text(
                                            text = label,
                                            color = if (isSel) Color(0xFF00FFCC) else Color(0xFFCBD5E1),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                        )
                                    }
                                }
                            }
                        }

                        Divider(color = Color(0xFF263140))

                        // Métrica dictada por voz en vivo
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    "Métrica dictada por voz",
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp
                                )
                                Text(
                                    if (speakPeakVelocity) "Velocidad Pico (PV) • Olímpico" else "Velocidad Media (VM) • Fuerza",
                                    color = Color(0xFF94A3B8),
                                    fontSize = 11.sp
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(true to "Pico (PV)", false to "Media (VM)").forEach { (isPeak, label) ->
                                    val isSel = speakPeakVelocity == isPeak
                                    Surface(
                                        onClick = {
                                            speakPeakVelocity = isPeak
                                            voicePrefs.edit().putBoolean("speak_peak_velocity", isPeak).apply()
                                        },
                                        shape = RoundedCornerShape(8.dp),
                                        color = if (isSel) Color(0xFF00FFCC).copy(alpha = 0.2f) else Color(0xFF222A35),
                                        border = BorderStroke(1.dp, if (isSel) Color(0xFF00FFCC) else Color(0xFF334155))
                                    ) {
                                        Text(
                                            text = label,
                                            color = if (isSel) Color(0xFF00FFCC) else Color(0xFFCBD5E1),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp)
                                        )
                                    }
                                }
                            }
                        }

                        Divider(color = Color(0xFF263140))

                        // Actualizaciones OTA
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "Versión instalada",
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp
                                )
                                Text(
                                    "VBTLab v${AppUpdateManager.getAppVersionName(context)}",
                                    color = Color(0xFF00FFCC),
                                    fontSize = 11.5.sp
                                )
                            }
                            Button(
                                onClick = {
                                    coroutineScope.launch {
                                        isCheckingUpdate = true
                                        when (val res = AppUpdateManager.checkForUpdate(context)) {
                                            is UpdateCheckResult.UpdateAvailable -> availableRelease = res.release
                                            is UpdateCheckResult.UpToDate -> Toast.makeText(
                                                context,
                                                "¡Ya tienes la última versión (v${AppUpdateManager.getAppVersionName(context)})!",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                            is UpdateCheckResult.Error -> Toast.makeText(context, res.message, Toast.LENGTH_LONG).show()
                                        }
                                        isCheckingUpdate = false
                                    }
                                },
                                enabled = !isCheckingUpdate,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFF00FFCC),
                                    contentColor = Color.Black
                                ),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                if (isCheckingUpdate) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Color.Black, strokeWidth = 2.dp)
                                } else {
                                    Icon(Icons.Default.CloudSync, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(5.dp))
                                    Text("Buscar", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }

            // 2. Respaldo Científico con enlaces directos a los estudios originales
            item {
                Surface(
                    color = Color(0xFF161D26),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, Color(0xFF00FFCC).copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.MenuBook,
                                contentDescription = null,
                                tint = Color(0xFF00FFCC),
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                "Respaldo Científico (Publicaciones Originales)",
                                color = Color(0xFF00FFCC),
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.5.sp
                            )
                        }
                        Text(
                            "Toca cualquier estudio para abrir la publicación original en PubMed / DOI:",
                            color = Color(0xFF94A3B8),
                            fontSize = 11.sp
                        )

                        papers.forEach { paper ->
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
                                shape = RoundedCornerShape(10.dp),
                                color = Color(0xFF1E2631),
                                border = BorderStroke(1.dp, Color(0xFF2D394A)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(11.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        Text(
                                            text = paper.authorsYear,
                                            color = Color(0xFF00FFCC),
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.sp,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Icon(
                                            imageVector = Icons.Default.OpenInNew,
                                            contentDescription = "Abrir publicación",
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
                }
            }

            // 3. Privacidad y Descargo Deportivo (Play Store)
            item {
                Surface(
                    color = Color(0xFF161D26),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, Color(0xFF283444)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.VerifiedUser,
                                contentDescription = null,
                                tint = Color(0xFF10B981),
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                "Privacidad & Uso Deportivo",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.5.sp
                            )
                        }
                        Text(
                            "• Procesamiento 100% Local: Todos los videos, fotogramas, informes PDF y fichas de atletas se procesan y almacenan exclusivamente en tu dispositivo. VBTLab no envía videos a servidores externos.",
                            color = Color(0xFFCBD5E1),
                            fontSize = 11.sp,
                            lineHeight = 15.sp
                        )
                        Text(
                            "• Descargo Biomecánico: Las mediciones de velocidad, potencia, fatiga y estimación de 1RM son herramientas de apoyo al entrenamiento deportivo y no reemplazan la evaluación de un profesional ni diagnóstico médico.",
                            color = Color(0xFF94A3B8),
                            fontSize = 11.sp,
                            lineHeight = 15.sp
                        )
                    }
                }
            }
        }
    }

    if (availableRelease != null) {
        AppUpdateDialog(
            release = availableRelease!!,
            onDismiss = { availableRelease = null }
        )
    }

    if (showUpgradeDialog) {
        ProUpgradeDialog(
            reasonTitle = "Desbloquea VBTLab Pro",
            reasonSubtitle = "Obtén exportación ilimitada de informes PDF diarios, Medición en Vivo en tiempo real y tu nombre como Entrenador en cada reporte.",
            onActivateProDemo = if (BuildConfig.DEBUG) {
                {
                    AppSubscriptionManager.setPro(context, true)
                    isPro = true
                    showUpgradeDialog = false
                }
            } else null,
            onDismiss = { showUpgradeDialog = false }
        )
    }
}
