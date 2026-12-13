package com.kinorif.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import kotlinx.coroutines.delay

data class AuthResult(
    val success: Boolean,
    val message: String,
    val username: String = ""
)
data class TelegramPairing(val id: String, val code: String, val botUrl: String)

class AuthManager(context: Context) {
    private val prefs = context.getSharedPreferences("kinorif_auth", Context.MODE_PRIVATE)
    private val riffApi = "https://92.5.154.152.nip.io"

    fun isLoggedIn(): Boolean = prefs.getBoolean("logged_in", false) && prefs.getBoolean("telegram_linked", false)

    fun needsTelegramLink(): Boolean = prefs.getBoolean("logged_in", false) && !prefs.getBoolean("telegram_linked", false)

    fun isKinogoAuthorized(): Boolean =
        prefs.getBoolean("kinogo_authed", false) || KinogoClient.hasKinogoSession()

    fun currentUsername(): String = prefs.getString("username", "Гость") ?: "Гость"

    suspend fun startTelegramPairing(login: String, email: String, password: String, register: Boolean): TelegramPairing = withContext(Dispatchers.IO) {
        val body = JSONObject().put("login", login.trim()).put("email", email.trim()).put("password", password).put("mode", if(register) "register" else "login")
        val request = Request.Builder().url("$riffApi/api/riffpoisk/pair/start")
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        KinogoClient.http.newCall(request).execute().use { response ->
            val result = JSONObject(response.body?.string().orEmpty())
            check(response.isSuccessful) { result.optString("error", "Не удалось начать привязку Telegram") }
            TelegramPairing(result.getString("id"), result.getString("code"), result.optString("botUrl")).also {
                prefs.edit().putString("pairing_id", it.id).putString("pairing_code", it.code).putString("pairing_bot", it.botUrl).apply()
            }
        }
    }

    fun pendingTelegramPairing(): TelegramPairing? {
        val id = prefs.getString("pairing_id", null) ?: return null
        return TelegramPairing(id, prefs.getString("pairing_code", "") ?: "", prefs.getString("pairing_bot", "") ?: "")
    }

    suspend fun finishTelegramPairing(pairing: TelegramPairing): AuthResult = withContext(Dispatchers.IO) {
        repeat(300) {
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
            val result = response.use { response ->
                val data = JSONObject(response.body?.string().orEmpty())
                check(response.isSuccessful) { data.optString("error", "Код истёк. Создай новый.") }
                data
            }
            if (result.optString("status") == "confirmed") {
                val cookies = result.optJSONArray("cookies")
                KinogoClient.importCookies((0 until (cookies?.length() ?: 0)).map { cookies!!.getString(it) })
                val username = result.optString("login", "KinoGo")
                if (!KinogoClient.hasKinogoSession()) {
                    clearPendingTelegramPairing()
                    return@withContext AuthResult(false, "KinoGo не вернул авторизованную сессию. Проверь логин и пароль.")
                }
                saveSession(username, "Telegram", true)
                clearPendingTelegramPairing()
                return@withContext AuthResult(true, "Telegram подключён. Вход выполнен.", username)
            }
            delay(2000)
        }
        AuthResult(false, "Не дождался подтверждения. Код ещё можно подтвердить, либо запроси новый после истечения 10 минут.")
    }

    fun logout() {
        prefs.edit().clear().apply()
        KinogoClient.clearCookies()
    }

    private fun saveSession(username: String, telegram: String, kinogoAuthed: Boolean) {
        prefs.edit()
            .putBoolean("logged_in", true)
            .putBoolean("telegram_linked", true)
            .putBoolean("kinogo_authed", kinogoAuthed)
            .putString("username", username)
            .putString("telegram", telegram)
            .apply()
    }

    private fun clearPendingTelegramPairing() {
        prefs.edit().remove("pairing_id").remove("pairing_code").remove("pairing_bot").apply()
    }
}
