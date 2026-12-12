package com.speedtracker

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
private fun NavTabIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    selected: Boolean
) {
    Box(
        modifier = Modifier.size(width = 40.dp, height = 30.dp),
        contentAlignment = Alignment.Center
    ) {
        // Marca de selección discreta (barra fina superior): el ícono nunca queda tapado
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .size(width = 18.dp, height = 3.dp)
                .background(
                    if (selected) VBTLabColors.AccentMint else Color.Transparent,
                    RoundedCornerShape(2.dp)
                )
        )
        Icon(
            imageVector = icon,
            contentDescription = description,
            modifier = Modifier.padding(top = 4.dp).size(24.dp)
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
                // Navegación Principal con Bottom Navigation Bar estilizada VBTLab Studio
                Scaffold(
                    containerColor = VBTLabColors.BgCanvas,
                    bottomBar = {
                        Column {
                            Divider(color = VBTLabColors.BorderSubtle, thickness = 0.8.dp)
                            NavigationBar(
                                containerColor = VBTLabColors.BgNavBar,
                                contentColor = VBTLabColors.TextPrimary,
                                tonalElevation = 0.dp
                            ) {
                                val navItemColors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = VBTLabColors.AccentMint,
                                    selectedTextColor = VBTLabColors.AccentMint,
                                    indicatorColor = Color.Transparent,
                                    unselectedIconColor = VBTLabColors.TextMuted,
                                    unselectedTextColor = VBTLabColors.TextMuted
                                )
                                NavigationBarItem(
                                    selected = currentTab == "dashboard",
                                    onClick = { currentTab = "dashboard" },
                                    icon = { NavTabIcon(Icons.Default.Home, "Panel", currentTab == "dashboard") },
                                    label = { Text("Panel", fontSize = 10.sp, fontWeight = if (currentTab == "dashboard") FontWeight.Bold else FontWeight.Medium, maxLines = 1) },
                                    colors = navItemColors
                                )
                                NavigationBarItem(
                                    selected = currentTab == "exercises",
                                    onClick = { currentTab = "exercises" },
                                    icon = { NavTabIcon(Icons.Default.FitnessCenter, "Ejercicios", currentTab == "exercises") },
                                    label = { Text("Ejercicios", fontSize = 10.sp, fontWeight = if (currentTab == "exercises") FontWeight.Bold else FontWeight.Medium, maxLines = 1) },
                                    colors = navItemColors
                                )
                                NavigationBarItem(
                                    selected = currentTab == "athletes",
                                    onClick = { currentTab = "athletes" },
                                    icon = { NavTabIcon(Icons.Default.People, "Atletas", currentTab == "athletes") },
                                    label = { Text("Atletas", fontSize = 10.sp, fontWeight = if (currentTab == "athletes") FontWeight.Bold else FontWeight.Medium, maxLines = 1) },
                                    colors = navItemColors
                                )
                                NavigationBarItem(
                                    selected = currentTab == "history",
                                    onClick = { currentTab = "history" },
                                    icon = { NavTabIcon(Icons.Default.History, "Historial", currentTab == "history") },
                                    label = { Text("Historial", fontSize = 10.sp, fontWeight = if (currentTab == "history") FontWeight.Bold else FontWeight.Medium, maxLines = 1) },
                                    colors = navItemColors
                                )
                                NavigationBarItem(
                                    selected = currentTab == "settings",
                                    onClick = { currentTab = "settings" },
                                    icon = { NavTabIcon(Icons.Default.Settings, "Ajustes", currentTab == "settings") },
                                    label = { Text("Ajustes", fontSize = 10.sp, fontWeight = if (currentTab == "settings") FontWeight.Bold else FontWeight.Medium, maxLines = 1) },
                                    colors = navItemColors
                                )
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
                        // Pestañas persistentes: cada una se compone solo la primera vez y luego se conserva en memoria,
                        // por lo que el cambio entre pestañas es instantáneo (sin recomponer ni decodificar imágenes).
                        val visitedTabs = remember { mutableStateListOf("dashboard") }
                        var tabRefreshTick by remember { mutableStateOf(0) }
                        LaunchedEffect(currentTab) {
                            if (currentTab !in visitedTabs) visitedTabs.add(currentTab)
                            tabRefreshTick++
                        }
                        val tabsToCompose = if (currentTab in visitedTabs) visitedTabs.toList() else visitedTabs.toList() + currentTab

                        Box(modifier = Modifier.fillMaxSize()) {
                            tabsToCompose.forEach { tabId ->
                                val isActiveTab = tabId == currentTab
                                key(tabId) {
                                    Box(
                                        modifier = if (isActiveTab) Modifier.fillMaxSize() else Modifier.size(0.dp)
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
