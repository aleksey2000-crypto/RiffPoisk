package com.kinorif.app

import android.content.Intent
import android.net.Uri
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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.text.style.TextAlign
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
import androidx.lifecycle.lifecycleScope

class MainActivity : ComponentActivity() {
    private var historyJob: kotlinx.coroutines.Job? = null
    override fun onStart() {
        super.onStart()
        historyJob = lifecycleScope.launch {
            while (true) {
                WatchHistoryManager.sync()
                kotlinx.coroutines.delay(15000)
            }
        }
    }
    override fun onStop() {
        historyJob?.cancel()
        super.onStop()
    }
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
                var subscriptionChecked by remember { mutableStateOf(false) }
                var subscriptionActive by remember { mutableStateOf(false) }
                var subscriptionMessage by remember { mutableStateOf("") }
                var showSplash by remember { mutableStateOf(true) }
                var updateInfo by remember { mutableStateOf<AppUpdateInfo?>(null) }
                var updateProgress by remember { mutableIntStateOf(-1) }
                var updateError by remember { mutableStateOf<String?>(null) }

                LaunchedEffect(isLoggedIn) {
                    if (!isLoggedIn) {
                        AuthManager.clearSubscriptionState()
                        subscriptionActive = false
                        subscriptionChecked = true
                        subscriptionMessage = ""
                        return@LaunchedEffect
                    }
                    subscriptionChecked = false
                    while (isLoggedIn) {
                        val status = authManager.checkSubscription(force = true)
                        if (!status.signedIn) {
                            isLoggedIn = false
                            subscriptionActive = false
                            subscriptionChecked = true
                            return@LaunchedEffect
                        }
                        subscriptionActive = status.active
                        subscriptionMessage = status.message
                        subscriptionChecked = true
                        delay(180_000L)
                    }
                }

                // Check before showing either the sign-in screen or the catalog.
                LaunchedEffect(showSplash) {
                    if (!showSplash) updateInfo = UpdateManager.checkForUpdate(context)
                }

                Box(modifier = Modifier.fillMaxSize().background(KinoColors.Background)) {
                    when {
                        !isLoggedIn -> {
                            AuthScreen(
                                authManager = authManager,
                                onAuthenticated = { isLoggedIn = true }
                            )
                        }
                        !subscriptionChecked -> {
                            Column(
                                modifier = Modifier.fillMaxSize().background(KinoColors.Background),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                CircularProgressIndicator(color = KinoColors.Accent)
                                Spacer(Modifier.height(14.dp))
                                Text("Проверяем подписку Riff…", color = KinoColors.TextSecondary, fontSize = 14.sp)
                            }
                        }
                        !subscriptionActive -> {
                            Column(
                                modifier = Modifier.fillMaxSize().background(KinoColors.Background).padding(28.dp),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                KinoRifLogo(iconSize = 62.dp, showSubtitle = false)
                                Spacer(Modifier.height(20.dp))
                                Text("Подписка Riff не активна", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    subscriptionMessage.ifBlank { "Оформи или продли доступ в @Rifflrc_bot, чтобы смотреть фильмы и сериалы." },
                                    color = KinoColors.TextSecondary,
                                    fontSize = 14.sp,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(Modifier.height(24.dp))
                                Button(
                                    onClick = {
                                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/Rifflrc_bot"))) }
                                    },
                                    modifier = Modifier.fillMaxWidth().height(50.dp),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = KinoColors.Accent)
                                ) {
                                    Text("Открыть @Rifflrc_bot", fontWeight = FontWeight.Bold)
                                }
                                Spacer(Modifier.height(10.dp))
                                OutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            val st = authManager.checkSubscription(force = true)
                                            if (!st.signedIn) isLoggedIn = false
                                            else {
                                                subscriptionActive = st.active
                                                subscriptionMessage = st.message
                                            }
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth().height(48.dp),
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Text("Проверить снова", color = Color.White)
                                }
                                Spacer(Modifier.height(8.dp))
                                TextButton(onClick = { authManager.logout(); isLoggedIn = false }) {
                                    Text("Выйти", color = KinoColors.TextSecondary)
                                }
                            }
                        }
                        else -> {
                            MainScreen(
                                authManager = authManager,
                                downloadManager = downloadManager,
                                repository = repository,
                                onLogout = { isLoggedIn = false }
                            )
                        }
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
