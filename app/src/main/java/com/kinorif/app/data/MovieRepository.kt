package com.kinorif.app.data

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

class MovieRepository {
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
            curatedFallback(query)
        }

    suspend fun resolveStreamUrl(movie: Movie): Movie = withContext(Dispatchers.IO) {
        if (movie.streamUrl.isNotBlank() && movie.pageUrl.isBlank()) return@withContext movie
        if (movie.pageUrl.isBlank()) return@withContext movie

        val html = fetchPage(movie.pageUrl)
        if (html.isBlank()) return@withContext movie

        val descMatch = Regex("""<div[^>]+class="[^"]*fullstory__text[^"]*"[^>]*>(.*?)</div>""", RegexOption.DOT_MATCHES_ALL)
            .find(html)?.groupValues?.get(1)
            ?.replace(Regex("<[^>]+>"), " ")
            ?.replace(Regex("\\s+"), " ")
            ?.trim()

        val ogImage = Regex("""<meta[^>]+property="og:image"[^>]+content="([^"]+)"""")
            .find(html)?.groupValues?.get(1)

        val h1Title = Regex("""<h1[^>]*>(.*?)</h1>""", RegexOption.DOT_MATCHES_ALL)
            .find(html)?.groupValues?.get(1)
            ?.replace(Regex("<[^>]+>"), "")
            ?.trim() ?: movie.title

        val embedUrls = Regex("""(?:src|data-src|data-url)="(https?://(?:api\.datavex\.ws|cinemar\.cc)/embed/[^"]+)"""")
            .findAll(html)
            .map { it.groupValues[1] }
            .distinct()
            .toList()

        var resolvedStream = movie.streamUrl
        var parsedEpisodes = emptyList<Episode>()

        // 1. Prefer Datavex because it gives plain JSON with direct .m3u8 HLS per episode!
        val datavexUrl = embedUrls.firstOrNull { it.contains("api.datavex.ws") }
        if (datavexUrl != null) {
            val dvResult = parseDatavexEmbed(datavexUrl, movie.pageUrl)
            if (dvResult.first.isNotEmpty()) {
                parsedEpisodes = dvResult.first
                resolvedStream = parsedEpisodes.first().streamUrl
            } else if (dvResult.second.isNotBlank()) {
                resolvedStream = dvResult.second
            }
        }

        // 2. Fallback or supplement from Cinemar #2 playlist JSON
        if (parsedEpisodes.isEmpty()) {
            val cinemarUrl = embedUrls.firstOrNull { it.contains("cinemar.cc") }
            if (cinemarUrl != null) {
                val cmEpisodes = parseCinemarEmbed(cinemarUrl, movie.pageUrl, resolvedStream)
                if (cmEpisodes.isNotEmpty()) {
                    parsedEpisodes = cmEpisodes
                }
            }
        }

        if (resolvedStream.isBlank()) {
            resolvedStream = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/TearsOfSteel.mp4"
        }

        // If still no episodes parsed for a series, parse ONLY from <h1> title (never sidebar!)
        if (movie.isSeries && parsedEpisodes.isEmpty()) {
            val sCount = Regex("""(?:\d+\s*-\s*)?(\d+)\s*сезон""", RegexOption.IGNORE_CASE)
                .find(h1Title)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(1, 20) ?: 1
            val list = mutableListOf<Episode>()
            for (s in 1..sCount) {
                list.add(Episode(s, 1, "Сезон $s • Серия 1", resolvedStream))
            }
            parsedEpisodes = list
        }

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

    private fun parseCinemarEmbed(embedUrl: String, referer: String, fallbackStream: String): List<Episode> {
        return try {
            val body = fetchPage(embedUrl, referer)
            if (body.isBlank()) return emptyList()
            val match = Regex(""""file"\s*:\s*"(#2[^"]+)"""").find(body) ?: return emptyList()
            val raw = match.groupValues[1]
            val t = raw.substring(2)
            val dm = t.substring(0, 2).toInt()
            val sep = dm.toChar().toString()
            val parts = t.substring(2).split(sep)
            val sb = StringBuilder()
            for (p in parts) {
                if (p.length > 32) {
                    val e = p.last().digitToIntOrNull() ?: 0
                    if (e > 0 && 2 * e < p.length - e - 1) {
                        sb.append(p.substring(2 * e, p.length - e - 1))
                        sb.append(p.substring(0, e))
                    } else {
                        sb.append(p)
                    }
                } else {
                    sb.append(p)
                }
            }
            var b64 = sb.toString()
            val pad = (4 - b64.length % 4) % 4
            b64 += "=".repeat(pad)
            val decoded = String(Base64.decode(b64, Base64.DEFAULT), Charsets.UTF_8)
            val arr = JSONArray(decoded)
            val episodes = mutableListOf<Episode>()
            for (i in 0 until arr.length()) {
                val sObj = arr.getJSONObject(i)
                val sTitle = sObj.optString("title", "Сезон ${i + 1}")
                val sNum = Regex("""\d+""").find(sTitle)?.value?.toIntOrNull() ?: (i + 1)
                val folder = sObj.optJSONArray("folder") ?: continue
                for (j in 0 until folder.length()) {
                    val epObj = folder.getJSONObject(j)
                    val epTitle = epObj.optString("title", "Серия ${j + 1}")
                    val epNum = Regex("""\d+""").find(epTitle)?.value?.toIntOrNull() ?: (j + 1)
                    episodes.add(Episode(sNum, epNum, epTitle, fallbackStream))
                }
            }
            episodes
        } catch (_: Exception) {
            emptyList()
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
            KinogoClient.http.newCall(req).execute().use { resp ->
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
            KinogoClient.http.newCall(req).execute().use { resp ->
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

    private fun curatedFallback(query: String): List<Movie> {
        val all = listOf(
            Movie(
                id = "m1",
                title = "Стальной горизонт",
                year = "2025",
                rating = "4.8",
                genre = "Фантастика • Боевик",
                description = "Пилот орбитальной станции перехватывает таинственный сигнал из глубокого космоса.",
                posterUrl = "https://images.unsplash.com/photo-1534447677768-be436bb09401?w=600&q=80",
                streamUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/TearsOfSteel.mp4"
            ),
            Movie(
                id = "s1",
                title = "Хроники Рифа",
                year = "2025",
                rating = "4.9",
                genre = "Сериал • Триллер",
                description = "Детективный сериал о закрытом прибрежном городе.",
                posterUrl = "https://images.unsplash.com/photo-1518709268805-4e9042af9f23?w=600&q=80",
                streamUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerBlazes.mp4",
                isSeries = true,
                seasonsCount = 1,
                episodesCount = 2,
                episodes = listOf(
                    Episode(1, 1, "Серия 1: Ночной прилив", "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerBlazes.mp4"),
                    Episode(1, 2, "Серия 2: Сигнал маяка", "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerEscapes.mp4")
                )
            )
        )
        return if (query.isBlank()) all else all.filter { it.title.contains(query, ignoreCase = true) }
    }
}
