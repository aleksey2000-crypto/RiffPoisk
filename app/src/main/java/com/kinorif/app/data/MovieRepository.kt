package com.kinorif.app.data

import android.content.res.AssetManager
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

class MovieRepository(private val assets: AssetManager) {
    private val baseUrl = "https://kinogo-10.biz"

    suspend fun fetchCatalog(categoryPath: String = "/", query: String = ""): List<Movie> =
        withContext(Dispatchers.IO) {
            val html = if (query.isNotBlank()) {
                searchSite(query)
            } else {
                fetchPage("$baseUrl$categoryPath")
            }

            if (html.isNotBlank()) {
                val parsed = parseShortstories(html)
                if (parsed.isNotEmpty()) return@withContext parsed
            }
            savedCatalog(categoryPath, query)
        }

    suspend fun resolveStreamUrl(movie: Movie, preferredSeason: Int = 1, preferredEpisode: Int = 1): Movie = withContext(Dispatchers.IO) {
        if (movie.streamUrl.isNotBlank() && movie.pageUrl.isBlank()) return@withContext movie
        if (movie.pageUrl.isBlank()) return@withContext movie

        val html = fetchPage(movie.pageUrl)
        if (html.isBlank()) return@withContext movie.copy(streamUrl = "", episodes = emptyList())

        val descMatch = Regex("""<div[^>]+class="[^"]*fullstory__text[^"]*"[^>]*>(.*?)</div>""", RegexOption.DOT_MATCHES_ALL)
            .find(html)?.groupValues?.get(1)
            ?.replace(Regex("<[^>]+>"), " ")
            ?.replace(Regex("\\s+"), " ")
            ?.trim()

        val ogImage = Regex("""<meta[^>]+property="og:image"[^>]+content="([^"]+)"""")
            .find(html)?.groupValues?.get(1)

        val selection = selectPlayback(html) { url ->
            if (url.contains("api.datavex.ws")) {
                parseDatavexEmbed(url, movie.pageUrl)
            } else {
                parseCinemarEmbed(url, movie.pageUrl, preferredSeason, preferredEpisode)
            }
        }
        val resolvedStream = selection.second
        val parsedEpisodes = selection.first

        val realSeasons = if (parsedEpisodes.isNotEmpty()) {
            parsedEpisodes.map { it.season }.distinct().size.coerceAtLeast(1)
        } else 1
        val realEpisodes = if (parsedEpisodes.isNotEmpty()) {
            parsedEpisodes.filter { it.season == parsedEpisodes.first().season }.size.coerceAtLeast(1)
        } else 1

        movie.copy(
            description = if (!descMatch.isNullOrBlank()) descMatch else movie.description,
            posterUrl = if (!ogImage.isNullOrBlank()) ogImage else movie.posterUrl,
            streamUrl = resolvedStream,
            seasonsCount = realSeasons,
            episodesCount = realEpisodes,
            episodes = parsedEpisodes
        )
    }

    suspend fun resolveEpisodeStream(data: String, referer: String): String = withContext(Dispatchers.IO) {
        resolveCinemarFile(data, referer)
    }

    private fun parseDatavexEmbed(embedUrl: String, referer: String): Pair<List<Episode>, String> {
        return try {
            val body = fetchPage(embedUrl, referer)
            if (body.isBlank()) return emptyList<Episode>() to ""

            val episodes = mutableListOf<Episode>()
            val seasonsIdx = body.indexOf("seasons:")
            if (seasonsIdx != -1) {
                val arrStart = body.indexOf("[", seasonsIdx)
                if (arrStart != -1) {
                    val jsonStr = extractBalancedJsonArray(body, arrStart)
                    if (jsonStr != null) {
                        val seasonsArr = JSONArray(jsonStr)
                        for (i in 0 until seasonsArr.length()) {
                            val sObj = seasonsArr.getJSONObject(i)
                            val sNum = sObj.optInt("season", i + 1)
                            val epsArr = sObj.optJSONArray("episodes") ?: continue
                            for (j in 0 until epsArr.length()) {
                                val epObj = epsArr.getJSONObject(j)
                                val epNum = epObj.optString("episode", "${j + 1}").toIntOrNull() ?: (j + 1)
                                val hls = epObj.optString("hls", "").replace("\\/", "/")
                                val title = epObj.optString("title", "Серия $epNum")
                                if (hls.isNotBlank()) {
                                    episodes.add(Episode(sNum, epNum, title, hls))
                                }
                            }
                        }
                    }
                }
            }

            val fallbackStream = Regex("""https?://[^\s"'<>]+\.(?:m3u8|mp4)[^\s"'<>]*""")
                .find(body)?.value?.replace("\\/", "/") ?: ""

            episodes to fallbackStream
        } catch (_: Exception) {
            emptyList<Episode>() to ""
        }
    }

    private fun parseCinemarEmbed(
        embedUrl: String,
        referer: String,
        preferredSeason: Int,
        preferredEpisode: Int
    ): Pair<List<Episode>, String> {
        return try {
            val body = fetchPage(embedUrl, referer)
            val encoded = Regex(""""file"\s*:\s*"(#2[^"]+)"""").find(body)?.groupValues?.get(1)
                ?: return emptyList<Episode>() to ""
            val t = encoded.substring(2)
            val separator = t.substring(0, 2).toIntOrNull()?.toChar() ?: return emptyList<Episode>() to ""
            val chunks = t.substring(2).split(separator).map { chunk ->
                if (chunk.length > 32) {
                    val n = chunk.last().digitToIntOrNull() ?: 0
                    if (n > 0 && 2 * n < chunk.length - n - 1)
                        chunk.substring(2 * n, chunk.length - n - 1) + chunk.substring(0, n)
                    else chunk
                } else chunk
            }
            var base64 = chunks.joinToString("")
            base64 += "=".repeat((4 - base64.length % 4) % 4)
            val json = String(Base64.decode(base64, Base64.DEFAULT), Charsets.UTF_8)
            val items = JSONArray(json)
            val episodes = mutableListOf<Episode>()
            val movieChoices = mutableListOf<JSONObject>()
            for (i in 0 until items.length()) {
                val item = items.optJSONObject(i) ?: continue
                val folder = item.optJSONArray("folder")
                if (folder == null) {
                    if (item.optString("data").isNotBlank()) movieChoices.add(item)
                    continue
                }
                val seasonTitle = item.optString("title", "Сезон " + (i + 1))
                val season = Regex("""[0-9]+""").find(seasonTitle)?.value?.toIntOrNull() ?: (i + 1)
                for (j in 0 until folder.length()) {
                    val episode = folder.optJSONObject(j) ?: continue
                    val choices = episode.optJSONArray("folder")
                    val voiceOptions = if (choices == null) listOf(episode) else
                        (0 until choices.length()).mapNotNull { choices.optJSONObject(it) }
                    val selected = selectDubbing(voiceOptions) ?: continue
                    val episodeTitle = episode.optString("title", "Серия " + (j + 1))
                    val number = Regex("""[0-9]+""").find(episodeTitle)?.value?.toIntOrNull() ?: (j + 1)
                    episodes.add(Episode(season, number, episodeTitle, "", selected.optString("data")))
                }
            }
            if (movieChoices.isNotEmpty()) {
                val selected = selectDubbing(movieChoices)!!
                val stream = resolveCinemarFile(selected.optString("data"), referer)
                if (stream.isNotBlank()) episodes.add(0, Episode(1, 1, selected.optString("title", "Дубляж"), stream, selected.optString("data")))
            }
            val targetIndex = episodes.indexOfFirst { it.season == preferredSeason && it.number == preferredEpisode }
                .takeIf { it >= 0 } ?: episodes.indexOfFirst { it.sourceData.isNotBlank() }
            if (targetIndex < 0) return emptyList<Episode>() to ""
            val target = episodes[targetIndex]
            val stream = if (target.streamUrl.isNotBlank()) target.streamUrl else resolveCinemarFile(target.sourceData, referer)
            if (stream.isBlank()) return emptyList<Episode>() to ""
            episodes[targetIndex] = target.copy(streamUrl = stream)
            episodes to stream
        } catch (_: Exception) {
            emptyList<Episode>() to ""
        }
    }

    private fun selectDubbing(options: List<JSONObject>): JSONObject? =
        options.filter { it.optString("data").isNotBlank() }
            .maxByOrNull { dubbingScore(it.optString("title") + " " + it.optString("title2")) }

    private fun resolveCinemarFile(data: String, referer: String): String {
        if (data.isBlank()) return ""
        return try {
            val requestBody = org.json.JSONObject.quote(data)
                .toRequestBody("application/json; charset=utf-8".toMediaType())
            val request = Request.Builder()
                .url("https://cinemar.cc/api/playlist/load")
                .post(requestBody)
                .header("Origin", baseUrl)
                .header("Referer", referer)
                .header("Accept", "application/json, text/plain, */*")
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120.0.0.0 Mobile Safari/537.36")
                .build()
            KinogoClient.http.newCall(request)
                .apply { timeout().timeout(10, java.util.concurrent.TimeUnit.SECONDS) }
                .execute().use { response ->
                    if (!response.isSuccessful) return ""
                    val result = JSONObject(response.body?.string().orEmpty())
                    val file = result.optString("file").trim()
                    val host = runCatching { java.net.URI(file).host.orEmpty().lowercase() }.getOrDefault("")
                    if (file.startsWith("https://") && (host == "cinemap.cc" || host.endsWith(".cinemap.cc"))) file else ""
                }
        } catch (_: Exception) {
            ""
        }
    }

    private fun extractBalancedJsonArray(text: String, startIdx: Int): String? {
        var depth = 0
        var inStr = false
        var escaped = false
        for (i in startIdx until text.length) {
            val c = text[i]
            if (escaped) {
                escaped = false
                continue
            }
            if (c == '\\' && inStr) {
                escaped = true
                continue
            }
            if (c == '"') {
                inStr = !inStr
                continue
            }
            if (!inStr) {
                if (c == '[') depth++
                else if (c == ']') {
                    depth--
                    if (depth == 0) return text.substring(startIdx, i + 1)
                }
            }
        }
        return null
    }

    private fun fetchPage(url: String, referer: String = "$baseUrl/"): String {
        return try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                .header("Referer", referer)
                .build()
            KinogoClient.http.newCall(req).apply { timeout().timeout(8, java.util.concurrent.TimeUnit.SECONDS) }.execute().use { resp ->
                if (resp.isSuccessful) resp.body?.string() ?: "" else ""
            }
        } catch (_: Exception) {
            ""
        }
    }

    private fun searchSite(query: String): String {
        return try {
            val form = FormBody.Builder()
                .add("do", "search")
                .add("subaction", "search")
                .add("story", query)
                .build()
            val req = Request.Builder()
                .url("$baseUrl/index.php?do=search")
                .post(form)
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                .header("Referer", "$baseUrl/")
                .build()
            KinogoClient.http.newCall(req).apply { timeout().timeout(8, java.util.concurrent.TimeUnit.SECONDS) }.execute().use { resp ->
                if (resp.isSuccessful) resp.body?.string() ?: "" else ""
            }
        } catch (_: Exception) {
            ""
        }
    }

    private fun parseShortstories(html: String): List<Movie> {
        val list = mutableListOf<Movie>()
        val blocks = html.split("""class="shortstory"""")
        if (blocks.size <= 1) return emptyList()

        for (i in 1 until blocks.size) {
            val block = blocks[i].take(4500)
            val linkTitle = Regex("""href="(https://kinogo-10\.biz/(\d+)-[^"]+\.html)"[^>]*>\s*<h2>([^<]+)</h2>""")
                .find(block) ?: continue

            val pageUrl = linkTitle.groupValues[1]
            val id = linkTitle.groupValues[2]
            val rawTitle = linkTitle.groupValues[3].trim()
                .replace("&quot;", "\"")
                .replace("&#039;", "'")
                .replace("&amp;", "&")

            val yearMatch = Regex("""\((\d{4})\)""").find(rawTitle)
            val year = yearMatch?.groupValues?.get(1) ?: "2026"
            val cleanTitle = rawTitle.replace(Regex("""\s*\(\d{4}\)\s*$"""), "").trim()

            val rating = Regex("""class="rating__votes">([\d.]+)/5""").find(block)?.groupValues?.get(1) ?: "4.5"
            val posterRel = Regex("""data-src="([^"]+)"""").find(block)?.groupValues?.get(1)
                ?: Regex("""<img[^>]+src="([^"]+)"""").find(block)?.groupValues?.get(1)
                ?: ""
            val posterUrl = when {
                posterRel.startsWith("http") -> posterRel
                posterRel.startsWith("/") -> "$baseUrl$posterRel"
                else -> ""
            }

            val isSeries = rawTitle.contains("сезон", ignoreCase = true) ||
                block.contains("сериал", ignoreCase = true) ||
                block.contains("Серия", ignoreCase = true)

            val genre = if (isSeries) "Сериал • KinoGo" else "Фильм • KinoGo"

            list.add(
                Movie(
                    id = id,
                    title = cleanTitle,
                    year = year,
                    rating = rating,
                    genre = genre,
                    description = "Смотрите «$cleanTitle» ($year) в высоком качестве без рекламы или скачайте на устройство.",
                    posterUrl = posterUrl,
                    pageUrl = pageUrl,
                    isSeries = isSeries
                )
            )
        }
        return list.distinctBy { it.id }
    }

    private val snapshot by lazy {
        runCatching { JSONArray(assets.open("catalog.json").bufferedReader().use { it.readText() }) }
            .getOrElse { JSONArray() }
    }

    private fun savedCatalog(category: String, query: String): List<Movie> {
        val words = query.lowercase().replace('ё','е').split(Regex("""\s+"""))
        return buildList {
            for (i in 0 until snapshot.length()) {
                val m = snapshot.optJSONObject(i) ?: continue
                val page = m.optString("pageUrl")
                if (!page.startsWith("$baseUrl/")) continue
                val cats = m.optJSONArray("categories") ?: JSONArray()
                if (query.isBlank() && category != "/" && (0 until cats.length()).none { cats.optString(it) == category }) continue
                val text = listOf("title","year","genres").joinToString(" ") { m.optString(it) }.lowercase().replace('ё','е')
                if (!words.all { it in text }) continue
                add(Movie(m.optString("id"), m.optString("title"), m.optString("year"), m.optString("rating"),
                    if (m.optBoolean("isSeries")) "Сериал" else "Фильм", m.optString("description"),
                    m.optString("posterUrl"), pageUrl = page, isSeries = m.optBoolean("isSeries")))
            }
        }
    }
}

internal fun dubbingScore(raw: String): Int {
    val title = raw.lowercase().replace('ё', 'е')
    val normalized = title.replace(Regex("""[^a-zа-я0-9]+"""), " ").trim()
    val adverts = listOf("dragon money", "dragonmoney", "казино", "casino", "реклама",
        "1xbet", "melbet", "фонбет", "parimatch", "winline", "betting")
    if (adverts.any { normalized.contains(it) }) return -1000
    var score = 0
    if (normalized.contains("мосфильм") || normalized.contains("mosfilm")) score += 500
    if (normalized.contains("дубляж") || normalized.contains("дублирован")) score += 300
    if (normalized.contains("профессиональн") || normalized.contains("professional") ||
        normalized.contains("проф дубляж") || normalized.contains("проф озвучк")) score += 120
    if (normalized.contains("многоголос") || normalized.contains("много голос") ||
        normalized.contains("multivoice")) score += 100
    if (normalized.contains("одноголос") || normalized.contains("один голос") ||
        normalized.contains("single voice")) score -= 220
    if (normalized.contains("двухголос") || normalized.contains("два голоса") ||
        normalized.contains("two voice")) score -= 70
    if (normalized.contains("оригинал") || normalized.contains("original")) score -= 30
    if ((Regex("""/flags/(?!ru\.)""").containsMatchIn(title) ||
            Regex("""украин|қазақ|казах|португал|француз|немецк|английск|испанск|турецк|итальян|японск|китайск|\benglish\b|\bfrench\b|\bgerman\b|\bspanish\b|\bukrainian\b""")
                .containsMatchIn("$title $normalized")) &&
        !normalized.contains("русск") && !normalized.contains("мосфильм")
    ) score -= 600
    return score
}


internal fun selectPlayback(
    html: String,
    readPlayer: (String) -> Pair<List<Episode>, String>
): Pair<List<Episode>, String> {
    val urls = Regex("""(?:src|data-src|data-url)\s*=\s*["'](https://(?:api\.datavex\.ws|cinemar\.cc)/embed/[^"'\s]+)["']""", RegexOption.IGNORE_CASE)
        .findAll(html).map { it.groupValues[1].replace("&amp;", "&") }.distinct().take(3)
    for (url in urls) {
        val (episodes, direct) = readPlayer(url)
        val playable = episodes.filter { it.streamUrl.startsWith("https://") }
        if (playable.isNotEmpty()) return episodes to playable.first().streamUrl
        if (direct.startsWith("https://")) return emptyList<Episode>() to direct
    }
    return emptyList<Episode>() to ""
}


