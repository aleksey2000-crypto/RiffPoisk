package com.kinorif.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kinorif.app.data.AuthManager
import com.kinorif.app.data.AuthResult
import com.kinorif.app.ui.components.KinoRifLogo
import com.kinorif.app.ui.theme.KinoColors
import kotlinx.coroutines.launch

@Composable
fun AuthScreen(
    authManager: AuthManager,
    onAuthenticated: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val previousLogin = authManager.currentUsername().takeUnless { it == "Гость" }.orEmpty()
    var isRegisterMode by remember { mutableStateOf(!authManager.needsTelegramLink()) }
    var username by remember { mutableStateOf(if (authManager.needsTelegramLink()) previousLogin else "") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }

    var generatedCodeHint by remember { mutableStateOf<String?>(null) }

    var isLoading by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        val pending = authManager.pendingTelegramPairing()
        if (pending != null) {
            generatedCodeHint = pending.code
            isLoading = true
            val result = runCatching { authManager.finishTelegramPairing(pending) }
                .getOrElse { AuthResult(false, it.message ?: "Не удалось проверить привязку. Проверь соединение и попробуй ещё раз.") }
            isLoading = false
            if (result.success) onAuthenticated() else errorText = result.message
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(
                        Color(0xFF280B1A),
                        Color(0xFF0D0F1A),
                        KinoColors.Background
                    )
                )
            )
            .systemBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(10.dp))
            KinoRifLogo(iconSize = 62.dp, showSubtitle = true)
            Spacer(modifier = Modifier.height(22.dp))

            // Ad-free Kinogo badge
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(KinoColors.Accent.copy(alpha = 0.14f))
                    .border(1.dp, KinoColors.Accent.copy(alpha = 0.35f), RoundedCornerShape(50))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.VerifiedUser, null, tint = KinoColors.Accent, modifier = Modifier.size(15.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "KinoGo без рекламы • Вход по Telegram-коду",
                    color = KinoColors.TextPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Mode switcher
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(KinoColors.Surface)
                    .border(1.dp, KinoColors.BorderSubtle, RoundedCornerShape(16.dp))
                    .padding(4.dp)
            ) {
                listOf("Регистрация" to true, "Войти в KinoGo" to false).forEach { (title, reg) ->
                    val active = isRegisterMode == reg
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (active) KinoColors.Accent else Color.Transparent)
                            .clickable {
                                isRegisterMode = reg
                                errorText = null
                            }
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = title,
                            color = if (active) Color.White else KinoColors.TextSecondary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(KinoColors.SurfaceGlass)
                    .border(1.dp, KinoColors.BorderSubtle, RoundedCornerShape(24.dp))
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (isRegisterMode) {
                    Text(
                        "KinoGo требует CAPTCHA для регистрации. Открой сайт, нажми «Принимаю», заполни форму и введи код с картинки. Если придёт письмо — подтверди email, затем вернись сюда.",
                        color = KinoColors.TextSecondary,
                        fontSize = 14.sp
                    )
                } else {
                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it; errorText = null },
                        label = { Text("Логин KinoGo") },
                        leadingIcon = { Icon(Icons.Rounded.Person, null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    )

                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it; errorText = null },
                        label = { Text("Пароль") },
                        leadingIcon = { Icon(Icons.Rounded.Lock, null) },
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(
                                    if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    null
                                )
                            }
                        },
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    )

                    TextButton(
                        onClick = {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://kinogo-10.biz/index.php?do=lostpassword")))
                            }.onFailure { errorText = "Не удалось открыть восстановление KinoGo. Открой kinogo-10.biz в браузере." }
                        },
                        modifier = Modifier.align(Alignment.End)
                    ) {
                        Text("Забыли пароль?", color = KinoColors.Accent, fontWeight = FontWeight.SemiBold)
                    }
                    Text(
                        "На странице KinoGo укажи логин или email аккаунта и пройди CAPTCHA. Если email привязан, KinoGo отправит письмо для сброса пароля.",
                        color = KinoColors.TextSecondary,
                        fontSize = 12.sp
                    )
                }

                if (isRegisterMode) {
                    Spacer(Modifier.height(4.dp))
                    Button(
                        onClick = {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://kinogo-10.biz/index.php?do=register")))
                                isRegisterMode = false
                                errorText = "После регистрации вернись сюда и войди с теми же логином и паролем — затем привяжем Telegram."
                            }.onFailure { errorText = "Не удалось открыть регистрацию KinoGo. Открой kinogo-10.biz в браузере." }
                        },
                        modifier = Modifier.fillMaxWidth().height(54.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = KinoColors.Accent)
                    ) {
                        Text("Открыть регистрацию KinoGo", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                    }
                }

                if (!isRegisterMode) {
                    HorizontalDivider(color = KinoColors.BorderSubtle, modifier = Modifier.padding(vertical = 4.dp))
                    Text("Код привязки создаётся на сервере. Открой Telegram, отправь его боту Riff, затем вернись сюда.", color = KinoColors.TextSecondary, fontSize = 13.sp)
                }

                if (!isRegisterMode && authManager.needsTelegramLink()) {
                    Text("История и загрузки сохранены на этом устройстве. Войди в прежний аккаунт KinoGo, чтобы продолжить.", color = KinoColors.TextSecondary, fontSize = 12.sp)
                }

                if (!isRegisterMode && generatedCodeHint != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(KinoColors.TelegramBlue.copy(alpha = 0.15f))
                            .padding(10.dp)
                    ) {
                        Text(
                            text = "Код привязки: $generatedCodeHint\nОтправь его существующему боту Riff. Код действует 15 минут.",
                            color = KinoColors.TextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                if (isRegisterMode) {
                    Spacer(modifier = Modifier.height(4.dp))
                } else {
                    Spacer(modifier = Modifier.height(4.dp))
                    Button(
                        onClick = {
                            scope.launch {
                                isLoading = true
                                val res = runCatching {
                                    val pairing = authManager.startTelegramPairing(username, "", password, register = false)
                                    generatedCodeHint = pairing.code
                                    if (pairing.botUrl.isNotBlank()) context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(pairing.botUrl)))
                                    authManager.finishTelegramPairing(pairing)
                                }.getOrElse { AuthResult(false, it.message ?: "Ошибка привязки Telegram") }
                                isLoading = false
                                if (res.success) onAuthenticated() else errorText = res.message
                            }
                        },
                        enabled = !isLoading,
                        modifier = Modifier.fillMaxWidth().height(54.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = KinoColors.Accent)
                    ) {
                        if (isLoading) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp), color = Color.White, strokeWidth = 2.dp)
                        } else {
                            Text(
                                if (generatedCodeHint == null) "Продолжить через Telegram" else "Запросить новый код",
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 15.sp
                            )
                        }
                    }
                }

                if (errorText != null) {
                    Text(
                        text = errorText!!,
                        color = KinoColors.AccentSecondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}
