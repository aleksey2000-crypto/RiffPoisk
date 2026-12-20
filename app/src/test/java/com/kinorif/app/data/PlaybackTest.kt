package com.kinorif.app.data

import com.kinorif.app.isMoviePage
import org.junit.Test
import org.junit.Assert.*

class PlaybackTest {
    private val frame = "<iframe src='https://api.datavex.ws/embed/one'></iframe>"
    private val stream = "https://example.org/main.m3u8"

    @Test fun emptyPageHasNoSample() {
        assertEquals("", selectPlayback("") { error("unexpected request") }.second)
    }

    @Test fun missingFirstPlayerUsesSecond() {
        var count = 0
        val result = selectPlayback(frame + frame + frame.replace("/one","/two")) {
            count++
            emptyList<Episode>() to if (it.endsWith("/two")) stream else ""
        }
        assertEquals(2, count)
        assertEquals(stream, result.second)
    }

    @Test fun unresolvedEpisodeMetadataIsKeptAlongsidePlayableEpisode() {
        val episode = Episode(1, 2, "Second", stream)
        val unresolved = episode.copy(number = 1, streamUrl = "", sourceData = "encoded")
        val result = selectPlayback(frame) { listOf(unresolved, episode) to "" }
        assertEquals(listOf(unresolved, episode), result.first)
        assertEquals(stream, result.second)
    }

    @Test fun retainsAllEpisodesWhenOnlyCurrentEpisodeHasResolvedStream() {
        val current = Episode(1, 1, "Серия 1", stream, "current")
        val laterSeason = Episode(2, 1, "Серия 1", "", "next-season-data")
        val result = selectPlayback(frame) { listOf(current, laterSeason) to stream }
        assertEquals(listOf(current, laterSeason), result.first)
        assertEquals(stream, result.second)
    }

    @Test fun dubbingAvoidsCasinoAndPrefersProfessionalTracks() {
        assertTrue(dubbingScore("Дубляж (Мосфильм)") > dubbingScore("Дубляж (Пифагор)"))
        assertTrue(dubbingScore("Дубляж (Пифагор)") > dubbingScore("Профессиональный многоголосый"))
        assertTrue(dubbingScore("Профессиональный многоголосый дубляж") >
            dubbingScore("Дубляж"))
        assertTrue(dubbingScore("Дубляж") > dubbingScore("Дубляж (Dragon Money Studio)"))
        assertTrue(dubbingScore("Дубляж") > dubbingScore("Одноголосая озвучка"))
        assertTrue(dubbingScore("Дубляж") > dubbingScore("Двухголосый перевод"))
    }

    @Test fun onlyMoviePagesOpen() {
        assertTrue(isMoviePage("https://kinogo-10.biz/123-film.html"))
        assertFalse(isMoviePage("https://kinogo-10.biz.example.org/123-film.html"))
        assertFalse(isMoviePage("https://kinogo-10.biz/"))
    }
}
