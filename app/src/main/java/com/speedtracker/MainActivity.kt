package com.speedtracker

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.speedtracker.data.AppSubscriptionManager
import com.speedtracker.data.UserRepository
import com.speedtracker.presentation.athletes.AthletesScreen
import com.speedtracker.presentation.camera.CameraScreen
import com.speedtracker.presentation.camera.CameraTutorialScreen
import com.speedtracker.presentation.dashboard.DashboardScreen
import com.speedtracker.presentation.exercises.ExercisesScreen
import com.speedtracker.presentation.history.HistoryScreen
import com.speedtracker.presentation.settings.SettingsScreen
import com.speedtracker.presentation.splash.SplashScreen
import com.speedtracker.presentation.splash.UserSelectionScreen
import com.speedtracker.presentation.theme.VBTLabColors
import com.speedtracker.presentation.theme.VBTLabTheme
import com.speedtracker.presentation.video.TutorialGuideDialog
import com.speedtracker.presentation.video.VideoAnalysisScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.parseColor("#090D14")
        window.navigationBarColor = android.graphics.Color.parseColor("#0B1019")
        com.speedtracker.data.PlayBillingManager.initialize(this)
        setContent {
            SpeedTrackerApp()
        }
    }
}

@Composable
private fun RowScope.FastNavTabItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val tint = if (selected) VBTLabColors.AccentMint else VBTLabColors.TextMuted
    val interactionSource = remember { MutableInteractionSource() }
    Column(
        modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(width = 22.dp, height = 3.dp)
                .background(
                    if (selected) VBTLabColors.AccentMint else Color.Transparent,
                    RoundedCornerShape(2.dp)
                )
        )
        Spacer(modifier = Modifier.height(5.dp))
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(23.dp)
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = label,
            color = tint,
            fontSize = 10.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
fun SpeedTrackerApp() {
    VBTLabTheme {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = VBTLabColors.BgCanvas
        ) {
            val context = LocalContext.current
            val userRepository = remember { UserRepository(context) }

            var isSplashFinished by remember { mutableStateOf(false) }
            var currentTab by remember { mutableStateOf("dashboard") } // "dashboard", "athletes", "history"
            var activeOverlay by remember { mutableStateOf<String?>(null) } // "camera", "quick_camera", "camera_tutorial", "video_analysis", "user_select"
            var selectedVideoUri by remember { mutableStateOf<String?>(null) }

            var onboardingStage by remember {
                mutableStateOf(if (!AppSubscriptionManager.hasCompletedWelcome(context)) "welcome" else null)
            }
            var coachNameInput by remember {
                mutableStateOf(AppSubscriptionManager.getCoachName(context))
            }
            var welcomeTutorialStep by remember { mutableStateOf(0) }

            LaunchedEffect(onboardingStage) {
                if (onboardingStage == "pending_tutorial") {
                    kotlinx.coroutines.delay(140)
                    welcomeTutorialStep = 0
                    onboardingStage = "tutorial"
                }
            }

            Box(modifier = Modifier.fillMaxSize()) {

            if (!isSplashFinished) {
                SplashScreen(
                    onTimeout = {
                        isSplashFinished = true
                    }
                )
            } else if (activeOverlay != null) {
                // Vistas en Pantalla Completa (Cámara, Tutorial, Análisis Video)
                when (activeOverlay) {
                    "user_select" -> {
                        UserSelectionScreen(
                            userRepository = userRepository,
                            onUserSelected = { activeOverlay = null }
                        )
                    }
                    "camera_tutorial" -> {
                        CameraTutorialScreen(
                            onContinue = { activeOverlay = "camera" },
                            onSkipForever = {
                                userRepository.setTutorialSeen()
                                activeOverlay = "camera"
                            }
                        )
                    }
                    "camera" -> {
                        CameraScreen(
                            userRepository = userRepository,
                            isQuickMode = false,
                            onCloseClick = { activeOverlay = null },
                            onNavigateToVideoAnalysis = { uri ->
                                selectedVideoUri = uri
                                activeOverlay = "video_analysis"
                            }
                        )
                    }
                    "quick_camera" -> {
                        // ⚡ MODO RÁPIDO: Medición Express en Vivo sin registro
                        CameraScreen(
                            userRepository = userRepository,
                            isQuickMode = true,
                            onCloseClick = { activeOverlay = null },
                            onNavigateToVideoAnalysis = { uri ->
                                selectedVideoUri = uri
                                activeOverlay = "video_analysis"
                            }
                        )
                    }
                    "video_analysis" -> {
                        if (selectedVideoUri != null) {
                            VideoAnalysisScreen(
                                videoUriString = selectedVideoUri!!,
                                userRepository = userRepository,
                                onCloseClick = { activeOverlay = null }
                            )
                        } else {
                            activeOverlay = null
                        }
                    }
                }
            } else {
                // Pestañas persistentes con pre-calentamiento escalonado y cambio en GPU (0 relayout = cambio instantáneo)
                val visitedTabs = remember { mutableStateListOf("dashboard") }
                var tabRefreshTick by remember { mutableStateOf(0) }
                var hadOverlay by remember { mutableStateOf(false) }

                LaunchedEffect(activeOverlay) {
                    if (activeOverlay != null) {
                        hadOverlay = true
                    } else if (hadOverlay) {
                        hadOverlay = false
                        tabRefreshTick++
                    }
                }

                // Pre-calentar silenciosamente las pestañas restantes tras el primer frame para que incluso la 1ª visita sea instantánea
                LaunchedEffect(Unit) {
                    val preloadOrder = listOf("exercises", "athletes", "history", "settings")
                    for (tab in preloadOrder) {
                        kotlinx.coroutines.delay(140)
                        if (tab !in visitedTabs) visitedTabs.add(tab)
                    }
                }

                fun selectTab(tab: String) {
                    if (tab !in visitedTabs) visitedTabs.add(tab)
                    currentTab = tab
                }

                // Navegación Principal con Bottom Bar ultrarrápida VBTLab Studio (sin pill que tape el ícono ni delay)
                Scaffold(
                    containerColor = VBTLabColors.BgCanvas,
                    bottomBar = {
                        Surface(
                            color = VBTLabColors.BgNavBar,
                            tonalElevation = 0.dp
                        ) {
                            Column(modifier = Modifier.navigationBarsPadding()) {
                                Divider(color = VBTLabColors.BorderSubtle, thickness = 0.8.dp)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(64.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    FastNavTabItem(
                                        icon = Icons.Default.Home,
                                        label = "Panel",
                                        selected = currentTab == "dashboard",
                                        onClick = { selectTab("dashboard") }
                                    )
                                    FastNavTabItem(
                                        icon = Icons.Default.FitnessCenter,
                                        label = "Ejercicios",
                                        selected = currentTab == "exercises",
                                        onClick = { selectTab("exercises") }
                                    )
                                    FastNavTabItem(
                                        icon = Icons.Default.People,
                                        label = "Atletas",
                                        selected = currentTab == "athletes",
                                        onClick = { selectTab("athletes") }
                                    )
                                    FastNavTabItem(
                                        icon = Icons.Default.History,
                                        label = "Historial",
                                        selected = currentTab == "history",
                                        onClick = { selectTab("history") }
                                    )
                                    FastNavTabItem(
                                        icon = Icons.Default.Settings,
                                        label = "Ajustes",
                                        selected = currentTab == "settings",
                                        onClick = { selectTab("settings") }
                                    )
                                }
                            }
                        }
                    }
                ) { innerPadding ->
                    Surface(
                        color = VBTLabColors.BgCanvas,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            visitedTabs.forEach { tabId ->
                                val isActiveTab = tabId == currentTab
                                key(tabId) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .zIndex(if (isActiveTab) 1f else 0f)
                                            .graphicsLayer { alpha = if (isActiveTab) 1f else 0f }
                                            .background(VBTLabColors.BgCanvas)
                                            .then(
                                                if (isActiveTab) {
                                                    Modifier.pointerInput(Unit) {
                                                        awaitPointerEventScope {
                                                            while (true) {
                                                                val event = awaitPointerEvent()
                                                                event.changes.forEach { it.consume() }
                                                            }
                                                        }
                                                    }
                                                } else {
                                                    Modifier
                                                }
                                            )
                                    ) {
                                        when (tabId) {
                                            "dashboard" -> DashboardScreen(
                                                userRepository = userRepository,
                                                refreshKey = tabRefreshTick,
                                                onNavigateToCamera = {
                                                    if (userRepository.hasSeenTutorial()) {
                                                        activeOverlay = "camera"
                                                    } else {
                                                        activeOverlay = "camera_tutorial"
                                                    }
                                                },
                                                onNavigateToQuickCamera = {
                                                    activeOverlay = "quick_camera"
                                                },
                                                onNavigateToVideoAnalysis = { uri ->
                                                    selectedVideoUri = uri
                                                    activeOverlay = "video_analysis"
                                                }
                                            )
                                            "exercises" -> ExercisesScreen()
                                            "athletes" -> AthletesScreen(userRepository = userRepository, refreshKey = tabRefreshTick)
                                            "history" -> HistoryScreen(userRepository = userRepository, refreshKey = tabRefreshTick)
                                            "settings" -> SettingsScreen()
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Pop-up de bienvenida para el entrenador en el primer arranque
            if (isSplashFinished && onboardingStage == "welcome") {
                AlertDialog(
                    onDismissRequest = { /* Obligatorio o usar Omitir */ },
                    containerColor = Color(0xFF141B24),
                    shape = RoundedCornerShape(18.dp),
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Person,
                                contentDescription = null,
                                tint = Color(0xFF00FFCC),
                                modifier = Modifier.size(26.dp)
                            )
                            Text(
                                "¡Hola entrenador!",
                                color = Color(0xFF00FFCC),
                                fontWeight = FontWeight.Bold,
                                fontSize = 19.sp
                            )
                        }
                    },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                "¿Cómo te llamas? Guardaremos tu nombre para personalizar tus informes biomecánicos en VBTLab Pro.",
                                color = Color(0xFFE2E8F0),
                                fontSize = 13.5.sp,
                                lineHeight = 19.sp
                            )
                            OutlinedTextField(
                                value = coachNameInput,
                                onValueChange = { coachNameInput = it },
                                label = { Text("Nombre del Entrenador") },
                                placeholder = { Text("Ej. Prof. Carlos Ruiz") },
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
                        }
                    },
                    confirmButton = {
                        Button(
                            onClick = {
                                AppSubscriptionManager.setCoachName(context, coachNameInput)
                                AppSubscriptionManager.setWelcomeCompleted(context)
                                onboardingStage = "pending_tutorial"
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF00FFCC),
                                contentColor = Color.Black
                            )
                        ) {
                            Text("Ir al Tutorial", fontWeight = FontWeight.Bold)
                        }
                    },
                    dismissButton = {
                        TextButton(
                            onClick = {
                                AppSubscriptionManager.setCoachName(context, coachNameInput)
                                AppSubscriptionManager.setWelcomeCompleted(context)
                                onboardingStage = null
                            }
                        ) {
                            Text("Omitir", color = Color(0xFF94A3B8))
                        }
                    }
                )
            }

            if (isSplashFinished && onboardingStage == "tutorial") {
                TutorialGuideDialog(
                    step = welcomeTutorialStep,
                    onStepChange = { welcomeTutorialStep = it },
                    onDismiss = { onboardingStage = null },
                    initialTopic = "VBT"
                )
            }
            } // Fin Box
        }
    }
}
