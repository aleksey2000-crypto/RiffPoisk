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

    fun init(context: Context) {
        if (initialized) return
        prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        initialized = true
        _history.value = loadHistory()
        _preferredQuality.value = prefs.getString("quality", "Авто") ?: "Авто"
    }

    fun setPreferredQuality(quality: String) {
        if (!initialized) return
        _preferredQuality.value = quality
        prefs.edit().putString("quality", quality).apply()
    }

    fun saveProgress(item: WatchHistoryItem) {
        if (!initialized) return
        val current = _history.value.filterNot { it.id == item.id }.toMutableList()
        current.add(0, item.copy(updatedAt = System.currentTimeMillis()))
        val trimmed = current.take(20)
        _history.value = trimmed
        persist(trimmed)
    }

    fun getProgress(id: String): WatchHistoryItem? =
        _history.value.firstOrNull { it.id == id }

    fun removeItem(id: String) {
        if (!initialized) return
        val updated = _history.value.filterNot { it.id == id }
        _history.value = updated
        persist(updated)
    }

    private fun loadHistory(): List<WatchHistoryItem> {
        val arr = runCatching { JSONArray(prefs.getString("items", "[]") ?: "[]") }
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
        prefs.edit().putString("items", arr.toString()).apply()
    }
}
