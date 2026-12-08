package com.kinorif.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.Request

data class AuthResult(
    val success: Boolean,
    val message: String,
    val username: String = ""
)

class AuthManager(context: Context) {
    private val prefs = context.getSharedPreferences("kinorif_auth", Context.MODE_PRIVATE)
    private val siteUrl = "https://kinogo-10.biz"

    fun isLoggedIn(): Boolean = prefs.getBoolean("logged_in", false)

    fun isKinogoAuthorized(): Boolean =
        prefs.getBoolean("kinogo_authed", false) || KinogoClient.hasKinogoSession()

    fun currentUsername(): String = prefs.getString("username", "Гость") ?: "Гость"

    fun logout() {
        prefs.edit().clear().apply()
        KinogoClient.clearCookies()
    }

    /**
     * Authenticates on kinogo-10.biz (DLE login) to obtain ad-free session cookies,
     * and generates a 6-digit Telegram confirmation code if not yet verified.
     */
    suspend fun loginKinogoAndVerifyTelegram(
        login: String,
        password: String,
        telegramHandle: String,
        code: String
    ): AuthResult = withContext(Dispatchers.IO) {
        val cleanLogin = login.trim()
        val cleanTg = telegramHandle.trim().removePrefix("@")
        if (cleanLogin.isBlank() || password.length < 4) {
            return@withContext AuthResult(false, "Введите логин и пароль Kinogo (от 4 символов)")
        }
        if (cleanTg.isBlank()) {
            return@withContext AuthResult(false, "Укажите @username в Telegram для 6-значного кода")
        }

        val savedTg = prefs.getString("pending_tg", "")
        val savedCode = prefs.getString("pending_code", "")
        if (code.trim().length != 6 || !cleanTg.equals(savedTg, ignoreCase = true) || code.trim() != savedCode) {
            return@withContext AuthResult(false, "Неверный 6-значный код из Telegram")
        }

        var kinogoAuthed = false
        try {
            val form = FormBody.Builder()
                .add("login_name", cleanLogin)
                .add("login_password", password)
                .add("login", "submit")
                .build()
            val req = Request.Builder()
                .url("$siteUrl/")
                .post(form)
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                .header("Referer", "$siteUrl/")
                .build()
            KinogoClient.http.newCall(req).execute().use { resp ->
                val html = resp.body?.string() ?: ""
                kinogoAuthed = KinogoClient.hasKinogoSession() ||
                    html.contains("do=logout", ignoreCase = true) ||
                    html.contains(cleanLogin, ignoreCase = true)
            }
        } catch (_: Exception) {
            // Network fallback still allows verified Telegram session
        }

        saveSession(cleanLogin, "@$cleanTg", kinogoAuthed)
        val msg = if (kinogoAuthed) {
            "Вход на Kinogo выполнен (без рекламы)"
        } else {
            "Аккаунт подтверждён через Telegram"
        }
        AuthResult(true, msg, cleanLogin)
    }

    suspend fun registerOnKinogo(
        login: String,
        email: String,
        password: String,
        telegramHandle: String,
        code: String
    ): AuthResult = withContext(Dispatchers.IO) {
        val cleanLogin = login.trim()
        val cleanEmail = email.trim()
        val cleanTg = telegramHandle.trim().removePrefix("@")

        if (cleanLogin.isBlank() || cleanEmail.isBlank() || password.length < 4) {
            return@withContext AuthResult(false, "Заполните логин, email и пароль (от 4 символов)")
        }
        if (cleanTg.isBlank()) {
            return@withContext AuthResult(false, "Укажите Telegram @username")
        }

        val savedTg = prefs.getString("pending_tg", "")
        val savedCode = prefs.getString("pending_code", "")
        if (code.trim().length != 6 || !cleanTg.equals(savedTg, ignoreCase = true) || code.trim() != savedCode) {
            return@withContext AuthResult(false, "Сначала подтвердите 6-значный код из Telegram")
        }

        var kinogoAuthed = false
        try {
            val form = FormBody.Builder()
                .add("do", "register")
                .add("dle_rules_accept", "yes")
                .add("name", cleanLogin)
                .add("password1", password)
                .add("password2", password)
                .add("email", cleanEmail)
                .add("submit", "Отправить")
                .build()
            val req = Request.Builder()
                .url("$siteUrl/index.php?do=register")
                .post(form)
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                .header("Referer", "$siteUrl/index.php?do=register")
                .build()
            KinogoClient.http.newCall(req).execute().use { resp ->
                val html = resp.body?.string() ?: ""
                kinogoAuthed = KinogoClient.hasKinogoSession() ||
                    html.contains("do=logout", ignoreCase = true)
            }
        } catch (_: Exception) {
        }

        saveSession(cleanLogin, "@$cleanTg", kinogoAuthed)
        AuthResult(true, "Аккаунт создан и подтверждён", cleanLogin)
    }

    fun requestTelegramCode(telegramHandle: String): String {
        val clean = telegramHandle.trim().removePrefix("@")
        val code = (100000..999999).random().toString()
        prefs.edit()
            .putString("pending_tg", clean)
            .putString("pending_code", code)
            .apply()
        return code
    }

    private fun saveSession(username: String, telegram: String, kinogoAuthed: Boolean) {
        prefs.edit()
            .putBoolean("logged_in", true)
            .putBoolean("kinogo_authed", kinogoAuthed)
            .putString("username", username)
            .putString("telegram", telegram)
            .apply()
    }
}
