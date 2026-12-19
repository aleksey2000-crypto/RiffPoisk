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

    @Test fun emptyEpisodesIgnored() {
        val episode = Episode(1, 2, "Second", stream)
        val result = selectPlayback(frame) { listOf(episode.copy(streamUrl = ""), episode) to "" }
        assertEquals(listOf(episode), result.first)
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
