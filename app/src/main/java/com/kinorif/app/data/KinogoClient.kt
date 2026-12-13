package com.kinorif.app.data

import android.content.Context
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

object KinogoClient {
    private var initialized = false
    private lateinit var prefs: android.content.SharedPreferences

    fun init(context: Context) {
        if (initialized) return
        prefs = context.applicationContext.getSharedPreferences("kinorif_cookies", Context.MODE_PRIVATE)
        initialized = true
    }

    private val cookieJar = object : CookieJar {
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            if (!initialized) return
            val existing = loadMap().toMutableMap()
            cookies.forEach { c ->
                existing["${url.host}|${c.name}"] = c.value
            }
            val arr = JSONArray()
            existing.forEach { (k, v) ->
                arr.put(JSONObject().apply {
                    put("k", k)
                    put("v", v)
                })
            }
            prefs.edit().putString("cookies", arr.toString()).apply()
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            if (!initialized) return emptyList()
            val map = loadMap()
            return map.entries
                .filter { it.key.startsWith("${url.host}|") }
                .map {
                    val name = it.key.substringAfter("|")
                    Cookie.Builder()
                        .domain(url.host)
                        .path("/")
                        .name(name)
                        .value(it.value)
                        .build()
                }
        }

        private fun loadMap(): Map<String, String> {
            val raw = prefs.getString("cookies", "[]") ?: "[]"
            val arr = JSONArray(raw)
            val map = mutableMapOf<String, String>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                map[o.optString("k")] = o.optString("v")
            }
            return map
        }
    }

    fun clearCookies() {
        if (initialized) prefs.edit().clear().apply()
    }

    fun importCookies(values: List<String>) {
        if (!initialized) return
        val arr = JSONArray()
        values.forEach { value ->
            val pair = value.substringBefore(';').split('=', limit = 2)
            if (pair.size == 2 && pair[0].isNotBlank()) arr.put(JSONObject().put("k", "kinogo-10.biz|${pair[0]}").put("v", pair[1]))
        }
        prefs.edit().putString("cookies", arr.toString()).apply()
    }

    fun hasKinogoSession(): Boolean {
        if (!initialized) return false
        val raw = prefs.getString("cookies", "[]") ?: "[]"
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).any { index ->
                val cookie = arr.getJSONObject(index)
                cookie.optString("k") == "kinogo-10.biz|dle_user_id" &&
                    cookie.optString("v").isNotBlank() && cookie.optString("v") != "0"
            }
        }.getOrDefault(false)
    }

    val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .cookieJar(cookieJar)
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }
}
