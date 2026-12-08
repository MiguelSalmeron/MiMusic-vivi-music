package com.music.vivi.betterlyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TtmlTranslationTest {

    @Test
    fun parseTTML_preservesInlineAndHeadTranslationsAndRomanizations() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata" xmlns:itunes="http://music.apple.com/lyric-ttml-internal">
              <head>
                <metadata>
                  <iTunesMetadata>
                    <translations>
                      <translation lang="es">
                        <text for="L1">¿Estás harto de mí?</text>
                      </translation>
                    </translations>
                    <transliterations>
                      <transliteration lang="es-Latn">
                        <text for="L2">kokoro ga</text>
                      </transliteration>
                    </transliterations>
                  </iTunesMetadata>
                </metadata>
              </head>
              <body>
                <div>
                  <p begin="00:10.000" end="00:14.500" ttm:agent="v1" itunes:key="L1">
                    <span begin="00:10.000" end="00:11.000">Are</span> <span begin="00:11.000" end="00:12.000">you</span>
                  </p>
                  <p begin="00:15.000" end="00:18.000" ttm:agent="v2" itunes:key="L2">
                    心<span ttm:role="x-translation">My heart</span><span ttm:role="x-bg"><span begin="00:16.000" end="00:17.500">(oh yeah)</span></span>
                  </p>
                </div>
              </body>
            </tt>
        """.trimIndent()

        val parsed = TTMLParser.parseTTML(ttml)
        assertEquals(2, parsed.size)
        assertEquals("¿Estás harto de mí?", parsed[0].translation)
        assertEquals(14.5, parsed[0].endTime!!, 0.001)
        assertEquals("v1", parsed[0].agent)

        assertEquals("My heart", parsed[1].translation)
        assertEquals("kokoro ga", parsed[1].romanization)
        assertEquals(1, parsed[1].backgroundLines.size)

        val lrc = TTMLParser.toLRC(parsed)
        assertTrue(lrc.contains("[00:10.00]{agent:v1}Are you"))
        assertTrue(lrc.contains("<Are:10.0:11.0|you:11.0:12.0>"))
        assertTrue(lrc.contains("<end:14500>"))
        assertTrue(lrc.contains("<tr:¿Estás harto de mí?>"))
        assertTrue(lrc.contains("<rm:kokoro ga>"))
        assertTrue(lrc.contains("{bg}(oh yeah)"))
    }
}
