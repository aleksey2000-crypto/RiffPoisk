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
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.kinorif.app.data.AuthManager
import com.kinorif.app.data.DownloadManager
import com.kinorif.app.data.KinogoClient
import com.kinorif.app.data.MovieRepository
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
        val repository = MovieRepository()

        setContent {
            KinoRifTheme {
                var isLoggedIn by remember { mutableStateOf(authManager.isLoggedIn()) }
                var showSplash by remember { mutableStateOf(true) }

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
