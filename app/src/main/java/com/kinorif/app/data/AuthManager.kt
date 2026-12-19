package com.kinorif.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

data class AuthResult(
    val success: Boolean,
    val message: String,
    val username: String = ""
)

data class SubscriptionStatus(
    val active: Boolean,
    val signedIn: Boolean,
    val message: String = ""
)

data class TelegramPairing(
    val id: String,
    val code: String,
    val botUrl: String,
    val captchaId: String = "",
    val captchaImageBase64: String = "",
    val captchaMimeType: String = "image/jpeg",
    val message: String = ""
) {
    val needsCaptcha: Boolean get() = captchaId.isNotBlank()
}

class AuthManager(private val context: Context) {
    companion object {
        @Volatile private var subActive: Boolean = false
        @Volatile private var subValidUntilMs: Long = 0L
        @Volatile private var subOwnerToken: String? = null
        @Volatile private var lastSubMessage: String = ""

        fun isSubscriptionCurrentlyActive(context: Context): Boolean {
            val prefs = context.applicationContext.getSharedPreferences("kinorif_auth", Context.MODE_PRIVATE)
            val token = prefs.getString("app_token", null)?.takeIf { it.matches(Regex("^[a-f0-9]{64}$")) } ?: return false
            return subActive && subOwnerToken == token && System.currentTimeMillis() < subValidUntilMs
        }

        fun clearSubscriptionState() {
            subActive = false
            subValidUntilMs = 0L
            subOwnerToken = null
            lastSubMessage = ""
        }

        private fun markSubscription(token: String, active: Boolean, expiresAtMs: Long, message: String) {
            subOwnerToken = token
            subActive = active
            subValidUntilMs = if (active) minOf(System.currentTimeMillis() + 300_000L, expiresAtMs.takeIf { it > 0L } ?: (System.currentTimeMillis() + 240_000L)) else 0L
            lastSubMessage = message
        }
    }

    private val prefs = context.applicationContext.getSharedPreferences("kinorif_auth", Context.MODE_PRIVATE)
    private val riffApi = "https://92.5.154.152.nip.io"

    fun appToken(): String = prefs.getString("app_token", null)?.takeIf { it.matches(Regex("^[a-f0-9]{64}$")) }.orEmpty()

    fun isLoggedIn(): Boolean =
        prefs.getBoolean("logged_in", false) &&
            prefs.getBoolean("telegram_linked", false) &&
            appToken().isNotBlank()

    fun needsTelegramLink(): Boolean =
        prefs.getBoolean("logged_in", false) && (!prefs.getBoolean("telegram_linked", false) || appToken().isBlank())

    fun isKinogoAuthorized(): Boolean =
        prefs.getBoolean("kinogo_authed", false) || KinogoClient.hasKinogoSession()

    fun currentUsername(): String = prefs.getString("username", "Гость") ?: "Гость"

    private val phone = PhoneKinogo()

    suspend fun loginWithTelegramCode(rawCode: String): AuthResult = withContext(Dispatchers.IO) {
        val code = rawCode.trim()
        if (!code.matches(Regex("^\\d{8}$"))) {
            return@withContext AuthResult(false, "Введи все 8 цифр кода из @Rifflrc_bot.")
        }
        val body = JSONObject().put("code", code)
        val request = Request.Builder().url("$riffApi/api/riffpoisk/app-login-code")
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        runCatching {
            KinogoClient.http.newCall(request).execute().use { response ->
                val data = JSONObject(response.body?.string().orEmpty().ifBlank { "{}" })
                if (response.code == 402) {
                    val msg = data.optString("error", "Подписка Riff не активна. Оформи или продли доступ в @Rifflrc_bot.")
                    return@use AuthResult(false, msg)
                }
                if (!response.isSuccessful) {
                    return@use AuthResult(false, data.optString("error", "Код истёк или уже использован."))
                }
                val token = data.optString("appToken")
                if (!token.matches(Regex("^[a-f0-9]{64}$"))) {
                    return@use AuthResult(false, "Сервер не выдал сессию. Попробуй новый код.")
                }
                val username = data.optString("login", "Riff").ifBlank { "Riff" }
                val edgeExp = data.optLong("edgeTokenExpiresAt", 0L)
                saveSession(username, "Telegram", KinogoClient.hasKinogoSession(), token)
                markSubscription(token, true, edgeExp, "")
                clearPendingTelegramPairing()
                AuthResult(true, "Вход выполнен.", username)
            }
        }.getOrElse { AuthResult(false, it.message ?: "Не удалось проверить код. Проверь интернет.") }
    }

    suspend fun checkSubscription(force: Boolean = false): SubscriptionStatus = withContext(Dispatchers.IO) {
        val token = appToken()
        if (token.isBlank()) {
            clearSubscriptionState()
            return@withContext SubscriptionStatus(active = false, signedIn = false, message = "Войди в аккаунт Riff через Telegram.")
        }
        if (!force && subOwnerToken == token && subActive && System.currentTimeMillis() < subValidUntilMs - 60_000L) {
            return@withContext SubscriptionStatus(active = true, signedIn = true, message = "")
        }
        val body = JSONObject().put("token", token)
        val request = Request.Builder().url("$riffApi/api/riffpoisk/app-subscription")
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        runCatching {
            KinogoClient.http.newCall(request).execute().use { response ->
                val data = JSONObject(response.body?.string().orEmpty().ifBlank { "{}" })
                when {
                    response.code == 401 -> {
                        logout()
                        SubscriptionStatus(active = false, signedIn = false, message = data.optString("error", "Сессия истекла. Войди через Telegram."))
                    }
                    response.code == 402 -> {
                        val msg = data.optString("error", "Подписка Riff не активна. Оформи или продли доступ в @Rifflrc_bot.")
                        markSubscription(token, false, 0L, msg)
                        SubscriptionStatus(active = false, signedIn = true, message = msg)
                    }
                    response.isSuccessful && data.optBoolean("active", false) -> {
                        val edgeExp = data.optLong("edgeTokenExpiresAt", 0L)
                        markSubscription(token, true, edgeExp, "")
                        SubscriptionStatus(active = true, signedIn = true, message = "")
                    }
                    else -> {
                        val msg = data.optString("error", "Не удалось проверить подписку Riff. Проверь интернет и повтори.")
                        markSubscription(token, false, 0L, msg)
                        SubscriptionStatus(active = false, signedIn = true, message = msg)
                    }
                }
            }
        }.getOrElse {
            if (isSubscriptionCurrentlyActive(context)) {
                SubscriptionStatus(active = true, signedIn = true, message = "")
            } else {
                val msg = "Не удалось проверить подписку Riff. Проверь интернет и повтори."
                markSubscription(token, false, 0L, msg)
                SubscriptionStatus(active = false, signedIn = true, message = msg)
            }
        }
    }

    suspend fun startTelegramPairing(login: String, email: String, password: String, register: Boolean): TelegramPairing = withContext(Dispatchers.IO) {
        if (register) {
            require(login.isNotBlank() && email.contains("@") && password.length >= 4) { "Заполни логин, email и пароль от 4 символов" }
            phone.picture()
        } else pair(login.trim(), phone.authenticate(login.trim(), password))
    }

    suspend fun completeKinogoRegistration(captchaId: String, login: String, email: String, password: String, captcha: String): TelegramPairing = withContext(Dispatchers.IO) {
        pair(login.trim(), phone.authenticate(login.trim(), password, captchaId, email.trim(), captcha))
    }

    private fun pair(login: String, cookies: List<String>): TelegramPairing {
        val body = JSONObject().put("login", login).put("cookies", org.json.JSONArray(cookies))
        val request = Request.Builder().url("$riffApi/api/riffpoisk/pair/phone")
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        return KinogoClient.http.newCall(request).execute().use { response ->
            val result = JSONObject(response.body?.string().orEmpty())
            check(response.isSuccessful) { result.optString("error", "Ошибка подключения Telegram") }
            result.toTelegramPairing().also(::savePendingPairing)
        }
    }

    fun pendingTelegramPairing(): TelegramPairing? {
        val id = prefs.getString("pairing_id", null) ?: return null
        return TelegramPairing(id, prefs.getString("pairing_code", "") ?: "", prefs.getString("pairing_bot", "") ?: "")
    }

    suspend fun finishTelegramPairing(pairing: TelegramPairing): AuthResult = withContext(Dispatchers.IO) {
        repeat(450) {
            val body = JSONObject().put("id", pairing.id)
            val request = Request.Builder().url("$riffApi/api/riffpoisk/pair/status")
                .post(body.toString().toRequestBody("application/json".toMediaType())).build()
            val response = KinogoClient.http.newCall(request).execute()
            if (response.code == 410) {
                val data = response.body?.string().orEmpty()
                response.close()
                clearPendingTelegramPairing()
                val message = runCatching { JSONObject(data).optString("error") }.getOrNull().orEmpty()
                return@withContext AuthResult(false, message.ifBlank { "Код истёк. Создай новый." })
            }
            val result = response.use { resp ->
                val data = JSONObject(resp.body?.string().orEmpty())
                check(resp.isSuccessful) { data.optString("error", "Код истёк. Создай новый.") }
                data
            }
            if (result.optString("status") == "confirmed") {
                clearPendingTelegramPairing()
                if (result.has("subscriptionActive") && !result.optBoolean("subscriptionActive", false)) {
                    return@withContext AuthResult(
                        false,
                        result.optString("error", "Подписка Riff не активна. Оформи или продли доступ в @Rifflrc_bot.")
                    )
                }
                val token = result.optString("appToken")
                if (!token.matches(Regex("^[a-f0-9]{64}$"))) {
                    return@withContext AuthResult(false, "Сессия уже была получена. Войди по 8-значному коду из @Rifflrc_bot.")
                }
                val username = result.optString("login", "KinoGo").ifBlank { "KinoGo" }
                val edgeExp = result.optLong("edgeTokenExpiresAt", 0L)
                saveSession(username, "Telegram", KinogoClient.hasKinogoSession(), token)
                markSubscription(token, true, edgeExp, "")
                return@withContext AuthResult(true, "Telegram подключён. Вход выполнен.", username)
            }
            delay(2000)
        }
        AuthResult(false, "Не дождался подтверждения. Код ещё можно подтвердить, либо запроси новый после истечения 15 минут.")
    }

    fun logout() {
        clearSubscriptionState()
        prefs.edit().clear().apply()
        KinogoClient.clearCookies()
    }

    private fun saveSession(username: String, telegram: String, kinogoAuthed: Boolean, appToken: String) {
        prefs.edit()
            .putBoolean("logged_in", true)
            .putBoolean("telegram_linked", true)
            .putBoolean("kinogo_authed", kinogoAuthed)
            .putString("username", username)
            .putString("telegram", telegram)
            .putString("app_token", appToken)
            .apply()
    }

    private fun clearPendingTelegramPairing() {
        prefs.edit().remove("pairing_id").remove("pairing_code").remove("pairing_bot").apply()
    }

    private fun JSONObject.toTelegramPairing() = TelegramPairing(
        id = optString("id"),
        code = optString("code"),
        botUrl = optString("botUrl"),
        captchaId = optString("captchaId"),
        captchaImageBase64 = optString("captchaImage"),
        captchaMimeType = optString("captchaMimeType", "image/jpeg"),
        message = optString("error")
    )

    private fun savePendingPairing(pairing: TelegramPairing) {
        prefs.edit()
            .putString("pairing_id", pairing.id)
            .putString("pairing_code", pairing.code)
            .putString("pairing_bot", pairing.botUrl)
            .apply()
    }
}
