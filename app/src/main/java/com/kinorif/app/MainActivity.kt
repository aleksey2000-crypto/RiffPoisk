package com.kinorif.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.shape.RoundedCornerShape
import com.kinorif.app.data.AppUpdateInfo
import com.kinorif.app.data.AuthManager
import com.kinorif.app.data.DownloadManager
import com.kinorif.app.data.KinogoClient
import com.kinorif.app.data.MovieRepository
import com.kinorif.app.data.UpdateManager
import com.kinorif.app.data.WatchHistoryManager
import com.kinorif.app.ui.components.KinoRifLogo
import com.kinorif.app.ui.screens.AuthScreen
import com.kinorif.app.ui.screens.MainScreen
import com.kinorif.app.ui.theme.KinoColors
import com.kinorif.app.ui.theme.KinoRifTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        KinogoClient.init(applicationContext)
        WatchHistoryManager.init(applicationContext)
        val authManager = AuthManager(applicationContext)
        val downloadManager = DownloadManager(applicationContext)
        val repository = MovieRepository(assets)

        setContent {
            KinoRifTheme {
                val context = LocalContext.current
                val scope = rememberCoroutineScope()
                var isLoggedIn by remember { mutableStateOf(authManager.isLoggedIn()) }
                var showSplash by remember { mutableStateOf(true) }
                var updateInfo by remember { mutableStateOf<AppUpdateInfo?>(null) }
                var updateProgress by remember { mutableIntStateOf(-1) }
                var updateError by remember { mutableStateOf<String?>(null) }

                // Check before showing either the sign-in screen or the catalog.
                LaunchedEffect(showSplash) {
                    if (!showSplash) updateInfo = UpdateManager.checkForUpdate(context)
                }

                Box(modifier = Modifier.fillMaxSize().background(KinoColors.Background)) {
                    if (!isLoggedIn) {
                        AuthScreen(
                            authManager = authManager,
                            onAuthenticated = { isLoggedIn = true }
                        )
                    } else {
                        MainScreen(
                            authManager = authManager,
                            downloadManager = downloadManager,
                            repository = repository,
                            onLogout = { isLoggedIn = false }
                        )
                    }

                    // "Вжух" launch splash animation
                    AnimatedVisibility(
                        visible = showSplash,
                        exit = fadeOut(tween(320)) + scaleOut(
                            targetScale = 1.6f,
                            animationSpec = tween(320, easing = FastOutSlowInEasing)
                        )
                    ) {
                        SplashVroomScreen(onFinished = { showSplash = false })
                    }

                    val info = updateInfo
                    if (info != null) {
                        AlertDialog(
                            onDismissRequest = { if (updateProgress < 0) updateInfo = null },
                            containerColor = KinoColors.Surface,
                            title = {
                                Text(
                                    "Доступно обновление ${info.versionName}",
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold
                                )
                            },
                            text = {
                                Column {
                                    Text(info.changelog, color = KinoColors.TextSecondary, fontSize = 13.sp)
                                    if (updateError != null) {
                                        Spacer(Modifier.height(10.dp))
                                        Text(updateError!!, color = KinoColors.TextSecondary, fontSize = 12.sp)
                                    }
                                    if (updateProgress >= 0) {
                                        Spacer(Modifier.height(14.dp))
                                        LinearProgressIndicator(
                                            progress = { updateProgress.coerceIn(0, 100) / 100f },
                                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                                            color = KinoColors.Accent
                                        )
                                        Text(
                                            "Загрузка обновления: $updateProgress%",
                                            color = KinoColors.AccentSecondary,
                                            fontSize = 12.sp
                                        )
                                    }
                                }
                            },
                            confirmButton = {
                                Button(
                                    onClick = {
                                        scope.launch {
                                            updateProgress = 0
                                            updateError = null
                                            val installed = UpdateManager.downloadAndInstall(context, info.apkUrl) {
                                                updateProgress = it
                                            }
                                            if (installed) {
                                                updateInfo = null
                                                updateProgress = -1
                                            } else {
                                                updateError = "Не удалось скачать APK. Проверь интернет и попробуй ещё раз."
                                                updateProgress = -1
                                            }
                                        }
                                    },
                                    enabled = updateProgress < 0,
                                    colors = ButtonDefaults.buttonColors(containerColor = KinoColors.Accent)
                                ) {
                                    Text("Обновить", fontWeight = FontWeight.Bold)
                                }
                            },
                            dismissButton = {
                                if (updateProgress < 0) {
                                    TextButton(onClick = { updateInfo = null }) {
                                        Text("Позже", color = KinoColors.TextSecondary)
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SplashVroomScreen(onFinished: () -> Unit) {
    val scale = remember { Animatable(0.35f) }
    val offsetX = remember { Animatable(-240f) }
    val alpha = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        launch {
            alpha.animateTo(1f, tween(260, easing = FastOutSlowInEasing))
        }
        launch {
            offsetX.animateTo(
                0f,
                spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMediumLow)
            )
        }
        launch {
            scale.animateTo(
                1.08f,
                spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMediumLow)
            )
            scale.animateTo(1f, tween(180))
        }
        delay(850)
        onFinished()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(Color(0xFF260914), Color(0xFF000000))
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .graphicsLayer {
                    translationX = offsetX.value
                }
                .scale(scale.value)
                .alpha(alpha.value)
        ) {
            KinoRifLogo(iconSize = 68.dp, showSubtitle = true)
        }
    }
}
