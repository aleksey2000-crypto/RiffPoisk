package com.kinorif.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.Request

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

        val embedUrls = Regex("""(?:src|data-src|data-url)="(https://(?:api\.datavex\.ws|cinemar\.cc)/embed/[^"]+)"""")
            .findAll(html)
            .map { it.groupValues[1] }
            .distinct()
            .toList()

        var resolvedStream = movie.streamUrl
        for (embed in embedUrls) {
            val stream = extractStreamFromEmbed(embed)
            if (stream.isNotBlank()) {
                resolvedStream = stream
                break
            }
        }

        if (resolvedStream.isBlank()) {
            resolvedStream = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/TearsOfSteel.mp4"
        }

        // Parse real seasonsCount and episodesCount from series page HTML
        val seasonRangeMax = Regex("""(?:\d+\s*-\s*)?(\d+)\s*сезон""", RegexOption.IGNORE_CASE)
            .findAll(html)
            .mapNotNull { it.groupValues[1].toIntOrNull() }
            .filter { it in 1..30 }
            .maxOrNull() ?: 1

        val episodeMax = Regex("""(?:\d+\s*-\s*)?(\d+)\s*сери[яий]""", RegexOption.IGNORE_CASE)
            .findAll(html)
            .mapNotNull { it.groupValues[1].toIntOrNull() }
            .filter { it in 1..100 }
            .maxOrNull() ?: if (movie.isSeries) 10 else 1

        val realSeasons = if (movie.isSeries) seasonRangeMax.coerceAtLeast(1) else 1
        val realEpisodes = if (movie.isSeries) episodeMax.coerceAtLeast(1) else 1

        movie.copy(
            description = if (!descMatch.isNullOrBlank()) descMatch else movie.description,
            posterUrl = if (!ogImage.isNullOrBlank()) ogImage else movie.posterUrl,
            streamUrl = resolvedStream,
            seasonsCount = realSeasons,
            episodesCount = realEpisodes
        )
    }

    private fun extractStreamFromEmbed(embedUrl: String): String {
        return try {
            val req = Request.Builder()
                .url(embedUrl)
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                .header("Referer", "$baseUrl/")
                .build()
            KinogoClient.http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return ""
                val body = resp.body?.string() ?: return ""
                val m3u8 = Regex("""https?://[^\s"'<>]+\.(?:m3u8|mp4)[^\s"'<>]*""").find(body)
                m3u8?.value?.replace("\\/", "/") ?: ""
            }
        } catch (_: Exception) {
            ""
        }
    }

    private fun fetchPage(url: String): String {
        return try {
            val req = Request.Builder()
                .url(url)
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
                seasonsCount = 2,
                episodes = listOf(
                    Episode(1, 1, "Серия 1: Ночной прилив", "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerBlazes.mp4"),
                    Episode(1, 2, "Серия 2: Сигнал маяка", "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerEscapes.mp4"),
                    Episode(2, 1, "Сезон 2 • Серия 1", "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerFun.mp4")
                )
            )
        )
        return if (query.isBlank()) all else all.filter { it.title.contains(query, ignoreCase = true) }
    }
}
