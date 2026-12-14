package com.kinorif.app.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.URI

class DownloadManager(private val context: Context) {
    private val prefs = context.getSharedPreferences("kinorif_downloads", Context.MODE_PRIVATE)

    private val _downloads = MutableStateFlow<List<DownloadedItem>>(loadSaved())
    val downloads: StateFlow<List<DownloadedItem>> = _downloads

    private val _progress = MutableStateFlow<Map<String, Int>>(emptyMap())
    val progress: StateFlow<Map<String, Int>> = _progress

    fun startDownload(
        id: String,
        title: String,
        subtitle: String,
        posterUrl: String,
        streamUrl: String,
        isSeries: Boolean
    ) {
        if (_progress.value.containsKey(id) || streamUrl.isBlank()) return

        CoroutineScope(Dispatchers.IO).launch {
            try {
                updateProgress(id, 1)
                val dir = File(context.filesDir, "offline_movies").apply { mkdirs() }
                val safeId = id.replace("[^a-zA-Z0-9_-]".toRegex(), "_")
                val isHls = streamUrl.contains(".m3u8", ignoreCase = true)
                val outFile = File(dir, if (isHls) "$safeId.ts" else "$safeId.mp4")

                val ok = if (isHls) {
                    downloadHls(id, streamUrl, outFile)
                } else {
                    downloadDirect(id, streamUrl, outFile)
                }

                if (!ok || !outFile.exists() || outFile.length() == 0L) {
                    outFile.delete()
                    clearProgress(id)
                    return@launch
                }

                val sizeMb = (outFile.length() / (1024 * 1024)).coerceAtLeast(1)
                val item = DownloadedItem(
                    id = id,
                    title = title,
                    subtitle = subtitle,
                    posterUrl = posterUrl,
                    localPath = outFile.absolutePath,
                    isSeries = isSeries,
                    sizeMb = sizeMb
                )
                val updated = _downloads.value.filterNot { it.id == id } + item
                _downloads.value = updated
                saveList(updated)
                clearProgress(id)
            } catch (_: Exception) {
                clearProgress(id)
            }
        }
    }

    private fun downloadDirect(id: String, url: String, outFile: File): Boolean {
        val req = Request.Builder()
            .url(url)
            .header("Referer", "https://kinogo-10.biz/")
            .build()
        KinogoClient.http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return false
            val body = resp.body ?: return false
            val total = body.contentLength()
            var downloaded = 0L
            val buf = ByteArray(16 * 1024)
            body.byteStream().use { input ->
                FileOutputStream(outFile).use { output ->
                    while (true) {
                        val read = input.read(buf)
                        if (read == -1) break
                        output.write(buf, 0, read)
                        downloaded += read
                        if (total > 0) {
                            updateProgress(id, ((downloaded * 100) / total).toInt().coerceIn(1, 99))
                        }
                    }
                }
            }
        }
        return true
    }

    private fun downloadHls(id: String, masterUrl: String, outFile: File): Boolean {
        var playlistUrl = masterUrl
        var playlistText = fetchText(playlistUrl) ?: return false

        // If master playlist, pick first variant stream
        if (playlistText.contains("#EXT-X-STREAM-INF")) {
            val variantLine = playlistText.lines()
                .map { it.trim() }
                .firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
                ?: return false
            playlistUrl = resolveUrl(playlistUrl, variantLine)
            playlistText = fetchText(playlistUrl) ?: return false
        }

        val segments = playlistText.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .map { resolveUrl(playlistUrl, it) }

        if (segments.isEmpty()) return false

        FileOutputStream(outFile).use { output ->
            segments.forEachIndexed { idx, segUrl ->
                val req = Request.Builder()
                    .url(segUrl)
                    .header("Referer", "https://kinogo-10.biz/")
                    .build()
                KinogoClient.http.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        resp.body?.bytes()?.let { output.write(it) }
                    }
                }
                val pct = (((idx + 1) * 100) / segments.size).coerceIn(1, 99)
                updateProgress(id, pct)
            }
        }
        return true
    }

    private fun fetchText(url: String): String? {
        val req = Request.Builder()
            .url(url)
            .header("Referer", "https://kinogo-10.biz/")
            .build()
        return KinogoClient.http.newCall(req).execute().use { resp ->
            if (resp.isSuccessful) resp.body?.string() else null
        }
    }

    private fun resolveUrl(base: String, rel: String): String {
        return if (rel.startsWith("http")) rel else URI(base).resolve(rel).toString()
    }

    fun deleteDownload(id: String) {
        val item = _downloads.value.find { it.id == id }
        if (item != null) {
            runCatching { File(item.localPath).delete() }
        }
        val updated = _downloads.value.filterNot { it.id == id }
        _downloads.value = updated
        saveList(updated)
    }

    private fun updateProgress(id: String, pct: Int) {
        _progress.value = _progress.value + (id to pct)
    }

    private fun clearProgress(id: String) {
        _progress.value = _progress.value - id
    }

    private fun loadSaved(): List<DownloadedItem> {
        val arr = runCatching { JSONArray(prefs.getString("items", "[]") ?: "[]") }
            .getOrElse { return emptyList() }
        val list = mutableListOf<DownloadedItem>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("id").isBlank()) continue
            val path = o.optString("localPath")
            if (path.isNotBlank() && File(path).isFile) {
                list.add(
                    DownloadedItem(
                        id = o.optString("id"),
                        title = o.optString("title"),
                        subtitle = o.optString("subtitle"),
                        posterUrl = o.optString("posterUrl"),
                        localPath = path,
                        isSeries = o.optBoolean("isSeries", false),
                        sizeMb = o.optLong("sizeMb", 1)
                    )
                )
            }
        }
        return list
    }

    private fun saveList(list: List<DownloadedItem>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(
                JSONObject().apply {
                    put("id", it.id)
                    put("title", it.title)
                    put("subtitle", it.subtitle)
                    put("posterUrl", it.posterUrl)
                    put("localPath", it.localPath)
                    put("isSeries", it.isSeries)
                    put("sizeMb", it.sizeMb)
                }
            )
        }
        prefs.edit().putString("items", arr.toString()).apply()
    }
}
