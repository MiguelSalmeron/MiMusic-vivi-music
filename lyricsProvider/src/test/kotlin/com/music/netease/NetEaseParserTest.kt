package com.music.netease

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NetEaseParserTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun parseYrcToLrc_extractsWordsEndTimesAndTranslations() {
        val yrc = """
            {"t":0,"c":[{"tx":"作词: "},{"tx":"Test Writer"}]}
            [12000,4500](12000,600,0)Are (12600,700,0)you (13300,800,0)sick (14100,900,0)of (15000,1500,0)me?
            [17000,3200](17000,700,0)Would (17700,700,0)you (18400,1800,0)stay?
        """.trimIndent()
        val tlyric = """
            [00:12.05]¿Estás harto de mí?
            [00:17.10]¿Te quedarías?
        """.trimIndent()
        val romalrc = """
            [00:12.00]aa yu sik of mi
        """.trimIndent()

        val lrc = NetEase.parseYrcToLrc(
            yrcText = yrc,
            tlyricText = tlyric,
            romalrcText = romalrc,
            songMs = 180_000L,
        )

        assertNotNull(lrc)
        val text = lrc!!
        assertTrue(text.contains("[00:12.00]Are you sick of me?"))
        assertTrue(text.contains("<Are:12.0:12.6|you:12.6:13.3|sick:13.3:14.1|of:14.1:15.0|me?:15.0:16.5>"))
        assertTrue(text.contains("<end:16500>"))
        assertTrue(text.contains("<tr@zh-Hans:¿Estás harto de mí?>"))
        assertTrue(text.contains("<rm:aa yu sik of mi>"))
        assertFalse(text.contains("Test Writer"))
    }

    @Test
    fun neteaseMatches_handlesBaseTitleAndAlternateReleases() {
        val songsJson = """
            [
              {"name": "孤勇者", "ar": [{"name": "陈奕迅", "alias": ["Eason Chan"]}], "dt": 256000, "id": 1},
              {"name": "孤勇者 (Live)", "ar": [{"name": "陈奕迅", "alias": ["Eason Chan"]}], "dt": 257000, "id": 2}
            ]
        """.trimIndent()
        val songs = json.parseToJsonElement(songsJson).jsonArray

        assertEquals("孤勇者", NetEase.neteaseBaseTitle("孤勇者 - Warrior of the Darkness"))
        val picked = NetEase.selectBestSongIds(songs, "孤勇者 - Warrior of the Darkness", "Eason Chan", 256_000L)
        assertEquals(listOf(1L), picked)

        val altSongsJson = """
            [
              {"name": "Lemon", "ar": [{"name": "米津玄師"}], "dt": 256000, "id": 10},
              {"name": "Lemon", "ar": [{"name": "米津玄師"}], "dt": 255800, "id": 11},
              {"name": "Lemon", "ar": [{"name": "米津玄師"}], "dt": 254500, "id": 12}
            ]
        """.trimIndent()
        val altSongs = json.parseToJsonElement(altSongsJson).jsonArray
        val altPicked = NetEase.selectBestSongIds(altSongs, "Lemon", "Kenshi Yonezu", 256_000L)
        assertEquals(listOf(10L, 11L), altPicked)
    }

    @Test
    fun neteaseMatches_doesNotCrossMatchSpeedEditsWithOriginal() {
        val songsJson = """
            [
              {"name": "Apple Vines", "ar": [{"name": "The Autocollants"}], "dt": 159386, "id": 1},
              {"name": "Apple Vines (Slowed Down)", "ar": [{"name": "The Autocollants"}], "dt": 167775, "id": 2}
            ]
        """.trimIndent()
        val songs = json.parseToJsonElement(songsJson).jsonArray
        val pickedSlowed = NetEase.selectBestSongIds(songs, "Apple Vines (Slowed)", "The Autocollants", 168_000L)
        assertEquals(listOf(2L), pickedSlowed)
    }
}
