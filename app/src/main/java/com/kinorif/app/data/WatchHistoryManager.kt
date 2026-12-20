package com.kinorif.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

data class WatchHistoryItem(
    val id: String,
    val title: String,
    val posterUrl: String,
    val streamUrl: String,
    val pageUrl: String,
    val positionMs: Long,
    val durationMs: Long,
    val isSeries: Boolean,
    val season: Int,
    val episode: Int,
    val episodesJson: String = "[]",
    val isLocal: Boolean,
    val updatedAt: Long
)

object WatchHistoryManager {
    private const val PREFS_NAME = "riffpoisk_history"
    private lateinit var prefs: android.content.SharedPreferences
    private var initialized = false

    private val _history = MutableStateFlow<List<WatchHistoryItem>>(emptyList())
    val history: StateFlow<List<WatchHistoryItem>> = _history

    private val _preferredQuality = MutableStateFlow("Авто")
    val preferredQuality: StateFlow<String> = _preferredQuality

    private lateinit var auth: AuthManager
    private val io = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val pending = java.util.concurrent.atomic.AtomicBoolean()
    private var owner = ""
    private fun selectAccount() {
        val key = if(auth.isLoggedIn()) auth.currentUsername() else ""
        if(key == owner) return
        owner = key
        if(key.isNotBlank() && !prefs.contains("migrated") && prefs.contains("items")) {
            prefs.edit().putString("items:$key",prefs.getString("items","[]")).putBoolean("migrated",true).apply()
        }
        _history.value = if(key.isBlank()) emptyList() else loadHistory()
    }
    fun sync() {
        if(!initialized)return
        selectAccount()
        val user=owner
        val token=auth.appToken()
        if(user.isBlank() || token.isBlank() || !pending.compareAndSet(false,true))return
        val before=_history.value
        val removed=JSONObject(prefs.getString("removed:$user","{}") ?: "{}")
        io.execute {
            try {
                val rows=JSONArray()
                for(x in before) if(!x.isLocal && x.pageUrl.isNotBlank()) rows.put(JSONObject()
                    .put("id",x.id).put("title",x.title).put("posterUrl",x.posterUrl).put("pageUrl",x.pageUrl)
                    .put("season",(x.season-1).coerceAtLeast(0)).put("episode",(x.episode-1).coerceAtLeast(0))
                    .put("position",x.positionMs/1000).put("duration",x.durationMs/1000)
                    .put("isSeries",x.isSeries).put("updatedAt",x.updatedAt))
                removed.keys().forEach { rows.put(JSONObject().put("pageUrl",it).put("updatedAt",removed.getLong(it)).put("deleted",true)) }
                val conn=java.net.URL("https://92.5.154.152.nip.io/kino/api/watch-history").openConnection() as java.net.HttpURLConnection
                val arr=try {
                    conn.connectTimeout=6000
                    conn.readTimeout=9000
                    conn.instanceFollowRedirects=false
                    conn.requestMethod="POST"
                    conn.doOutput=true
                    conn.setRequestProperty("Cookie","rpsid=$token")
                    conn.setRequestProperty("Content-Type","application/json")
                    conn.outputStream.use { it.write(JSONObject().put("items",rows).toString().toByteArray()) }
                    JSONObject(conn.inputStream.bufferedReader().use { it.readText() }).getJSONArray("items")
                } finally { conn.disconnect() }
                val merged=before.filter { it.isLocal || it.pageUrl.isBlank() }.toMutableList()
                for(i in 0 until arr.length()){
                    val o=arr.getJSONObject(i)
                    val url=o.getString("pageUrl")
                    val old=before.find { it.pageUrl==url }
                    merged.add(WatchHistoryItem(old?.id ?: o.getString("id"),o.getString("title"),o.optString("posterUrl"),
                        old?.streamUrl.orEmpty(),url,o.getLong("position")*1000,o.getLong("duration")*1000,o.optBoolean("isSeries"),
                        o.getInt("season")+1,o.getInt("episode")+1,old?.episodesJson ?: "[]",false,o.getLong("updatedAt")))
                }
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    if(auth.appToken()==token && user==owner && before==_history.value){
                        val result=merged.sortedByDescending { it.updatedAt }.take(20)
                        _history.value=result
                        persist(result)
                        prefs.edit().remove("removed:$user").apply()
                    } else if(auth.appToken()==token) sync()
                }
            } catch (_: Exception) {
                android.util.Log.w("RiffHistory","History sync deferred")
            } finally { pending.set(false) }
        }
    }

    fun init(context: Context) {
        if (initialized) return
        prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        auth=AuthManager(context.applicationContext)
        initialized = true
        selectAccount()
        _preferredQuality.value = prefs.getString("quality", "Авто") ?: "Авто"
    }

    fun setPreferredQuality(quality: String) {
        if (!initialized) return
        _preferredQuality.value = quality
        prefs.edit().putString("quality", quality).apply()
    }

    fun saveProgress(item: WatchHistoryItem) {
        if (!initialized) return
        selectAccount()
        if(owner.isBlank())return
        val current = _history.value.filterNot { it.id == item.id }.toMutableList()
        current.add(0, item.copy(updatedAt = System.currentTimeMillis()))
        val trimmed = current.take(20)
        _history.value = trimmed
        persist(trimmed)
        sync()
    }

    fun getProgress(id: String): WatchHistoryItem? =
        _history.value.firstOrNull { it.id == id }

    fun removeItem(id: String) {
        if (!initialized) return
        selectAccount()
        _history.value.find { it.id==id && !it.isLocal }?.let {
            val key="removed:$owner"
            val obj=JSONObject(prefs.getString(key,"{}") ?: "{}")
            prefs.edit().putString(key,obj.put(it.pageUrl,System.currentTimeMillis()).toString()).apply()
        }
        val updated = _history.value.filterNot { it.id == id }
        _history.value = updated
        persist(updated)
        sync()
    }

    private fun loadHistory(): List<WatchHistoryItem> {
        val arr = runCatching { JSONArray(prefs.getString("items:$owner", "[]") ?: "[]") }
            .getOrElse { return emptyList() }
        val list = mutableListOf<WatchHistoryItem>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("id").isBlank()) continue
            list.add(
                WatchHistoryItem(
                    id = o.optString("id"),
                    title = o.optString("title"),
                    posterUrl = o.optString("posterUrl"),
                    streamUrl = o.optString("streamUrl"),
                    pageUrl = o.optString("pageUrl"),
                    positionMs = o.optLong("positionMs", 0L),
                    durationMs = o.optLong("durationMs", 0L),
                    isSeries = o.optBoolean("isSeries", false),
                    season = o.optInt("season", 1),
                    episode = o.optInt("episode", 1),
                    episodesJson = o.optString("episodesJson", "[]"),
                    isLocal = o.optBoolean("isLocal", false),
                    updatedAt = o.optLong("updatedAt", 0L)
                )
            )
        }
        return list.sortedByDescending { it.updatedAt }.distinctBy { it.id }.take(20)
    }

    private fun persist(list: List<WatchHistoryItem>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(
                JSONObject().apply {
                    put("id", it.id)
                    put("title", it.title)
                    put("posterUrl", it.posterUrl)
                    put("streamUrl", it.streamUrl)
                    put("pageUrl", it.pageUrl)
                    put("positionMs", it.positionMs)
                    put("durationMs", it.durationMs)
                    put("isSeries", it.isSeries)
                    put("season", it.season)
                    put("episode", it.episode)
                    put("episodesJson", it.episodesJson)
                    put("isLocal", it.isLocal)
                    put("updatedAt", it.updatedAt)
                }
            )
        }
        prefs.edit().putString("items:$owner", arr.toString()).apply()
    }
}
