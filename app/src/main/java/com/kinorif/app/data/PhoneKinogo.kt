package com.kinorif.app.data

import okhttp3.*
import android.util.Base64
import java.util.UUID

internal class PhoneKinogo : CookieJar {
    private val site = "https://kinogo-10.biz/"
    private val register = site + "index.php?do=register"
    private val cookies = mutableMapOf<String, Cookie>()
    private val client = KinogoClient.http.newBuilder().cookieJar(this)
        .retryOnConnectionFailure(false).followRedirects(false).build()
    private var challenge = ""

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        cookies.forEach { this.cookies[it.name] = it }
    }
    override fun loadForRequest(url: HttpUrl) =
        cookies.values.filter { it.matches(url) && it.expiresAt > System.currentTimeMillis() }

    private fun request(url: String, vararg fields: Pair<String,String>): Response {
        val builder = Request.Builder().url(url).header("User-Agent", "Mozilla/5.0")
            .header("Referer", if (url == site) site else register)
        if (fields.isNotEmpty()) {
            val form = FormBody.Builder()
            fields.forEach { form.add(it.first, it.second) }
            builder.header("Origin", site.dropLast(1)).post(form.build())
        }
        var response = client.newCall(builder.build()).execute()
        repeat(5) {
            if (!response.isRedirect) {
                if (response.isSuccessful) return response
                response.close()
                error("KinoGo временно недоступен (HTTP ${response.code}). Попробуй позже.")
            }
            val next = response.request.url.resolve(response.header("Location").orEmpty())
            response.close()
            check(next != null && next.isHttps && next.host == "kinogo-10.biz" && next.port == 443) { "Неожиданный адрес KinoGo" }
            response = client.newCall(Request.Builder().url(next).header("User-Agent","Mozilla/5.0").build()).execute()
        }
        response.close()
        error("Слишком много переходов KinoGo")
    }

    fun picture(): TelegramPairing {
        cookies.clear()
        request(register).close()
        val html = request(register, "do" to "register", "dle_rules_accept" to "yes").use { it.body!!.string() }
        check(html.contains("sec_code") && html.contains("antibot.php")) { "KinoGo не открыл проверку регистрации" }
        val bytes = request(site + "engine/modules/antibot/antibot.php").use {
            check(it.header("Content-Type").orEmpty().startsWith("image/")) { "KinoGo не прислал картинку" }
            it.body!!.bytes()
        }
        challenge = UUID.randomUUID().toString()
        return TelegramPairing("", "", "", challenge, Base64.encodeToString(bytes, Base64.NO_WRAP))
    }

    private fun session() = loadForRequest(Request.Builder().url(site).build().url)
        .associate { it.name to it.value }
    private fun signedIn() = (session()["dle_user_id"]?.toLongOrNull() ?: 0L) > 0 &&
        !session()["dle_password"].isNullOrBlank()

    fun authenticate(login: String, password: String, id: String = "", email: String = "", code: String = ""): List<String> {
        require(login.isNotBlank() && password.isNotEmpty()) { "Введи логин и пароль" }
        if (id.isNotEmpty()) {
            check(id == challenge && code.isNotBlank()) { "Введи код с актуальной картинки" }
            val html = request(register, "do" to "register", "submit_reg" to "submit_reg",
                "name" to login, "email" to email, "password1" to password, "password2" to password,
                "sec_code" to code.trim()).use { it.body!!.string() }
            check(!html.contains("password1") || !html.contains("sec_code")) {
                "KinoGo не принял регистрацию. Проверь данные и обнови картинку."
            }
        } else {
            cookies.clear()
            check(request(site).use { it.body!!.string().contains("login_name") }) { "KinoGo не открыл форму входа" }
        }
        if (!signedIn()) {
            request(site, "login_name" to login, "login_password" to password, "login" to "submit").close()
        }
        check(signedIn()) { "KinoGo не подтвердил сессию. Проверь, нужно ли подтвердить email." }
        val page = request(site).use { it.body!!.string() }
        check(signedIn() && page.contains("logout", true)) { "KinoGo не подтвердил вход в профиль" }
        return session().filterKeys { it in setOf("dle_user_id","dle_password","PHPSESSID") }
            .map { "${it.key}=${it.value}" }
    }
}
