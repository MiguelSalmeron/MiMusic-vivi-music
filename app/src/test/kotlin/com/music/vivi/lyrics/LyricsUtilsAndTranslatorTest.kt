package com.music.vivi.lyrics

import com.music.vivi.db.entities.LyricsEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsUtilsAndTranslatorTest {

    @Test
    fun parseLyrics_readsAuxTagsAndWordsWithColons() {
        val raw = """
            [00:10.00]Meet at 12:00
            <Meet:10.0:10.5|at:10.5:11.0|12:00:11.0:12.5>
            <end:12500>
            <tr:Nos vemos a las 12:00>
            <rm:nos vemos>
        """.trimIndent()

        val entries = LyricsUtils.parseLyrics(raw)
        assertEquals(1, entries.size)
        val entry = entries[0]
        assertEquals(12_500L, entry.endTime)
        assertEquals("Nos vemos a las 12:00", entry.translatedTextFlow.value)
        assertEquals("nos vemos", entry.romanizedTextFlow.value)
        assertNotNull(entry.words)
        assertEquals(3, entry.words!!.size)
        assertEquals("12:00", entry.words!![2].text)
        assertEquals(11.0, entry.words!![2].startTime, 0.001)
        assertEquals(12.5, entry.words!![2].endTime, 0.001)
    }

    @Test
    fun insertInstrumentals_insertsIntroMiddleAndOutroOver5Seconds() {
        val base = listOf(
            LyricsEntry(time = 8_000L, text = "First line", endTime = 11_000L),
            LyricsEntry(time = 20_000L, text = "Second line", endTime = 24_000L),
        )
        val result = LyricsUtils.insertInstrumentals(base, songDurationMs = 35_000L)
        assertEquals(5, result.size)
        assertTrue(result[0].isInstrumental)
        assertEquals(0L, result[0].time)
        assertEquals(8_000L, result[0].endTime)

        assertFalse(result[1].isInstrumental)
        assertTrue(result[2].isInstrumental)
        assertEquals(11_000L, result[2].time)
        assertEquals(20_000L, result[2].endTime)

        assertTrue(result[4].isInstrumental)
        assertEquals(24_000L, result[4].time)
        assertEquals(35_000L, result[4].endTime)
    }

    @Test
    fun classifySyncTier_ranksWordOverLineOverRetimedOverPlain() {
        assertEquals(
            LyricsSyncTier.WORD_SYNCED,
            LyricsUtils.classifySyncTier("[00:01.00]Hi\n<Hi:1.0:1.5>", "Unison"),
        )
        assertEquals(
            LyricsSyncTier.LINE_SYNCED,
            LyricsUtils.classifySyncTier("[00:01.00]One\n[00:05.00]Two", "LrcLib"),
        )
        assertEquals(
            LyricsSyncTier.ORIGINAL_RETIMED,
            LyricsUtils.classifySyncTier("[00:01.00]One\n[00:05.00]Two", "OriginalRetimed"),
        )
        assertEquals(
            LyricsSyncTier.PLAIN,
            LyricsUtils.classifySyncTier("Just plain words\nNo timestamps", "YouTubeMusic"),
        )
        assertEquals(
            LyricsSyncTier.NONE,
            LyricsUtils.classifySyncTier("LYRICS_NOT_FOUND", "Unknown"),
        )
    }

    @Test
    fun translatorHelpers_deduplicateSplitAndRestoreSavedTranslations() {
        val unique = AutoLyricsTranslator.deduplicateLines(listOf("Are you sick?", "♪", "Are you sick?", "Yes"))
        assertEquals(listOf("Are you sick?", "Yes"), unique)

        val splitExact = AutoLyricsTranslator.splitGoogleJoinedResponse("Hola${AutoLyricsTranslator.BATCH_SEPARATOR}Mundo", 2)
        assertEquals(listOf("Hola", "Mundo"), splitExact)

        val splitRelaxed = AutoLyricsTranslator.splitGoogleJoinedResponse("Hola\n;\nMundo", 2)
        assertEquals(listOf("Hola", "Mundo"), splitRelaxed)

        assertNull(AutoLyricsTranslator.splitGoogleJoinedResponse("Todo pegado sin separador", 2))

        assertFalse(AutoLyricsTranslator.isMeaningfulTranslation("Oye mi amor", "oye mi amor"))
        assertTrue(AutoLyricsTranslator.isMeaningfulTranslation("Are you sick of me?", "¿Estás harto de mí?"))

        val entries = listOf(
            LyricsEntry(time = 0L, text = "♪", isInstrumental = true, endTime = 5000L),
            LyricsEntry(time = 5000L, text = "Hello"),
            LyricsEntry(time = 9000L, text = "World"),
        )
        val entity = LyricsEntity(
            id = "track1",
            lyrics = "[00:05.00]Hello\n[00:09.00]World",
            provider = "LrcLib",
            translatedLyrics = "Hola\nMundo",
            translationLanguage = "es",
            translationMode = "Auto",
        )
        assertTrue(AutoLyricsTranslator.applySavedTranslations(entries, entity, "es"))
        assertEquals("Hola", entries[1].translatedTextFlow.value)
        assertEquals("Mundo", entries[2].translatedTextFlow.value)

        val staleCjkEntity = entity.copy(translatedLyrics = "你好\n世界", translationLanguage = "es")
        assertFalse(AutoLyricsTranslator.applySavedTranslations(entries, staleCjkEntity, "es"))

        val taggedNetEase = LyricsUtils.parseLyrics("[00:05.00]Before the end of the song\n<tr@zh-Hans:在这首歌结束之前>")
        assertEquals(1, taggedNetEase.size)
        assertFalse(AutoLyricsTranslator.matchesTargetLanguage(taggedNetEase[0], "es"))
        assertTrue(AutoLyricsTranslator.matchesTargetLanguage(taggedNetEase[0], "zh"))
    }
}
