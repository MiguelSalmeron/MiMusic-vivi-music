/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped.codice

import androidx.media3.common.C
import com.music.vivi.ui.screens.wrapped.RecapPeriod
import com.music.vivi.ui.screens.wrapped.WrappedAudioService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime

class CodiceLayoutsAndAccentsTest {

    private fun appMainDir(): File {
        val direct = File("src/main")
        if (direct.isDirectory) return direct
        val fromRoot = File("app/src/main")
        check(fromRoot.isDirectory) { "Could not locate app/src/main from ${File(".").absolutePath}" }
        return fromRoot
    }

    private fun readAsset(relativePath: String): String =
        File(appMainDir(), "assets/$relativePath").readText(Charsets.UTF_8)

    @Test
    fun portraitElementsStayInsideCanvasDuringEntranceAndAtRest() {
        val animations = CodiceParser.parseAnimations(readAsset("codice/animations.json"))
        for (slug in CodiceCardSlug.entries) {
            val portrait = CodiceParser.parseLayout(readAsset(slug.assetPath)).portrait
            val entries = animations.cards.getValue(slug.slug)
            val period = CodicePeriodKey.ANIO
            val duration = CodiceAnimationEngine.maxDurationMs(entries, period)
            assertTrue(duration > 0)
            assertEquals(420, CodiceAnimationEngine.pageTurnMs(entries))
            for (element in portrait.elements) {
                val label = "${slug.slug}#${element.id}"
                val box = element.rect
                if (element.type == CodiceElement.TYPE_TEXT) {
                    assertTrue("$label $box", box.w > 0 && box.h > 0)
                }
                for (point in listOfNotNull(element.from, element.to)) {
                    assertTrue(label, point.x in 0f..1080f)
                }
                for (ms in (0L..duration step 50L) + Long.MAX_VALUE) {
                    val anim = CodiceAnimationEngine.evaluateElement(
                        element.id, 1f, null, period, entries, ms, false,
                    )
                    val expansion = box.w * (anim.scale - 1f) / 2f
                    val left = box.x + anim.offsetX - expansion
                    val right = box.right + anim.offsetX + expansion
                    assertTrue("$label at $ms ms [$left, $right]", left >= 0f && right <= 1080f && right >= left)
                }
            }
        }
    }

    @Test
    fun textBoxesClearOtherTextAndPhotosOnEveryCard() {
        for (slug in CodiceCardSlug.entries) {
            val elements = CodiceParser.parseLayout(readAsset(slug.assetPath)).portrait.elements
            val content = elements.filter {
                it.type == CodiceElement.TYPE_TEXT || it.type == CodiceElement.TYPE_PHOTO_SLOT
            }
            for (text in content.filter { it.type == CodiceElement.TYPE_TEXT }) {
                for (other in content) {
                    if (text == other) continue
                    val a = text.rect
                    val b = other.rect
                    assertTrue(
                        "${slug.slug} ${text.id} overlaps ${other.id}",
                        a.right <= b.x || b.right <= a.x || a.bottom <= b.y || b.bottom <= a.y,
                    )
                }
            }
        }
    }

    @Test
    fun topFiveTextFitsBetweenCoverAndCountAndIndexClearsSubtitle() {
        val layout = CodiceParser.parseLayout(readAsset(CodiceCardSlug.TOP_5.assetPath))
        val boxes = layout.portrait.elements.associate { it.id to it.rect }
        assertTrue(boxes.getValue("title").right < boxes.getValue("subtitle").x)
        for (row in 1..5) {
            val photo = boxes.getValue("top5_thumb_$row")
            val title = boxes.getValue("top5_title_$row")
            val artist = boxes.getValue("top5_artist_$row")
            val count = boxes.getValue("top5_plays_$row")
            val countLabel = boxes.getValue("top5_plays_label_$row")
            for (box in listOf(title, artist)) {
                assertTrue("row $row", box.x > photo.right && box.right < count.x && box.right < countLabel.x)
            }
            assertTrue(title.bottom < artist.y)
        }
    }

    @Test
    fun portraitFitsRedmiAndShorterViewportsWithoutCropping() {
        val layout = CodiceParser.parseLayout(readAsset(CodiceCardSlug.TOP_CANCION.assetPath)).portrait
        assertEquals(CodiceViewport(1f, 0f, 240f), layout.fit(1080f, 2400f))
        assertEquals(CodiceViewport(1f, 0f, 40f), layout.fit(1080f, 2000f))
        assertEquals(CodiceViewport(0.5f, 90f, 0f), layout.fit(720f, 960f))
    }

    @Test
    fun localRecapThemeIsValidAudioAndAudioAttributesUseMediaMusic() {
        val theme = File(appMainDir(), "res/raw/wrapped_theme.mp3")
        assertTrue("wrapped_theme.mp3 must exist and be non-empty", theme.isFile && theme.length() > 10_000L)
        val header = theme.inputStream().use { stream -> ByteArray(3).also { stream.read(it) } }
        val isId3 = header[0] == 'I'.code.toByte() && header[1] == 'D'.code.toByte() && header[2] == '3'.code.toByte()
        val isMpegSync = (header[0].toInt() and 0xFF) == 0xFF && (header[1].toInt() and 0xE0) == 0xE0
        assertTrue("wrapped_theme.mp3 must have valid MP3/ID3 header", isId3 || isMpegSync)

        val attrs = WrappedAudioService.buildAudioAttributes()
        assertEquals(C.USAGE_MEDIA, attrs.usage)
        assertEquals(C.AUDIO_CONTENT_TYPE_MUSIC, attrs.contentType)
        assertTrue(
            "startup timeout should be between 6s and 8s",
            WrappedAudioService.STARTUP_TIMEOUT_MS in 6_000L..8_000L,
        )
    }

    @Test
    fun codiceV2BrandLogoSepiaVinylAutoshrinkAndExportModeAreConfigured() {
        val tokens = CodiceParser.parseTokens(readAsset("codice/tokens.json"))
        assertEquals("2.0", tokens.kitVersion)
        assertNotNull("export_mode must be present in tokens.json", tokens.exportMode)

        assertNotNull(CodiceAssetCatalog.drawableForLayer("layers/logo_mimusic.png"))
        assertNotNull(CodiceAssetCatalog.drawableForLayer("layers/vinyl_ejes_sepia.png"))

        var autoshrinkCount = 0
        for (slug in CodiceCardSlug.entries) {
            val layout = CodiceParser.parseLayout(readAsset(slug.assetPath))
            val byId = layout.portrait.elements.associateBy { it.id }

            // No footer_share in v2
            assertFalse("${slug.slug} must not have footer_share", "footer_share" in byId)

            val headerLogo = byId["header_logo"]
            val footerLogo = byId["footer_logo"]
            val footerBrand = byId["footer_brand"]
            assertNotNull("${slug.slug} missing header_logo", headerLogo)
            assertNotNull("${slug.slug} missing footer_logo", footerLogo)
            assertNotNull("${slug.slug} missing footer_brand", footerBrand)
            assertEquals("layers/logo_mimusic.png", headerLogo!!.layer)
            assertEquals("layers/logo_mimusic.png", footerLogo!!.layer)
            assertTrue("${slug.slug} footer_logo must have export_emphasis", footerLogo.exportEmphasis)
            assertTrue("${slug.slug} footer_brand must have export_emphasis", footerBrand!!.exportEmphasis)

            // Live vs export_mode resolution
            val liveBrand = CodiceThemeResolver.resolveForExport(footerBrand, tokens, isExport = false)
            val exportBrand = CodiceThemeResolver.resolveForExport(footerBrand, tokens, isExport = true)
            assertEquals("sepia", liveBrand.colorToken)
            assertEquals("ink", exportBrand.colorToken)
            assertEquals(footerBrand.font!!.sizePx + 2f, exportBrand.sizePx!!, 0.01f)

            val liveLogo = CodiceThemeResolver.resolveForExport(footerLogo, tokens, isExport = false)
            val exportLogo = CodiceThemeResolver.resolveForExport(footerLogo, tokens, isExport = true)
            assertEquals(0.85f, liveLogo.opacity, 0.01f)
            assertEquals(1f, exportLogo.opacity, 0.01f)

            for (el in layout.portrait.elements) {
                val shrink = el.autoshrink
                if (shrink != null && shrink.enabled) {
                    autoshrinkCount++
                    assertTrue("${slug.slug}#${el.id} min_size_px > 0", shrink.minSizePx > 0f)
                    val resolvedMin = CodiceThemeResolver.resolveMinTextSizePx(el, el.font!!.sizePx)
                    assertEquals(shrink.minSizePx, resolvedMin, 0.01f)
                }
            }
        }
        assertTrue("Expected hero autoshrink elements across v2 layouts", autoshrinkCount >= 8)

        val card01 = CodiceParser.parseLayout(readAsset(CodiceCardSlug.TIEMPO_TOTAL.assetPath))
        val vinyl01 = card01.portrait.elements.first { it.id == "vinyl" }
        assertEquals("layers/vinyl_ejes_sepia.png", vinyl01.layer)
    }

    @Test
    fun parsesAllTenPortraitLayoutsAndVerifiesLayersAndPhotoSlots() {
        val drawableDir = File(appMainDir(), "res/drawable-nodpi")
        assertTrue("drawable-nodpi must exist", drawableDir.isDirectory)

        val slugs = CodiceCardSlug.entries
        assertEquals(10, slugs.size)

        val parsedLayouts = slugs.map { slug ->
            val raw = readAsset(slug.assetPath)
            val layout = CodiceParser.parseLayout(raw)
            assertEquals(slug.cardNumber, layout.card)
            assertEquals(slug.slug, layout.slug)
            assertEquals(1080, layout.portrait.width)
            assertEquals(1920, layout.portrait.height)
            assertTrue("${slug.slug} must have portrait elements", layout.portrait.elements.isNotEmpty())

            // Verify stable z sorting
            val sorted = CodiceParser.sortedElements(layout.portrait.elements)
            for (i in 1 until sorted.size) {
                assertTrue(
                    "Elements in ${slug.slug} must be sorted by z",
                    sorted[i - 1].z <= sorted[i].z,
                )
            }

            // Every referenced PNG layer / accent_layer / mask exists in drawable-nodpi with valid Android resource name
            for (el in layout.portrait.elements) {
                listOfNotNull(el.layer, el.accentLayer, el.mask).forEach { path ->
                    val fileName = path.substringAfterLast('/')
                    assertEquals(fileName.lowercase(), fileName)
                    assertFalse("Drawable name must not contain hyphens: $fileName", fileName.contains('-'))
                    val file = File(drawableDir, fileName)
                    assertTrue("Missing drawable-nodpi/$fileName referenced by ${slug.slug}#${el.id}", file.isFile)
                    assertNotNull(
                        "CodiceAssetCatalog must map $path",
                        CodiceAssetCatalog.drawableForLayer(path),
                    )
                }
            }
            layout
        }

        // Verify expected photo slots on cards 02, 03, 04, 10
        val card02 = parsedLayouts[1]
        assertTrue(card02.portrait.elements.any { it.type == "photo_slot" && it.slot == "cover" && it.mask == "layers/mascara_portada_02.png" })

        val card03 = parsedLayouts[2]
        assertTrue(card03.portrait.elements.any { it.type == "photo_slot" && it.slot == "artist" && it.mask == "layers/mascara_medallon_artista_03.png" })

        val card04 = parsedLayouts[3]
        val top5Slots = card04.portrait.elements.filter { it.type == "photo_slot" && it.slot?.startsWith("top5_cover_") == true }
        assertEquals(5, top5Slots.size)

        val card10 = parsedLayouts[9]
        val profileSlot = card10.portrait.elements.firstOrNull { it.id == "user_profile_photo" }
        assertNotNull(profileSlot)
        assertEquals("user_profile", profileSlot!!.slot)
        assertEquals("layers/mascara_perfil.png", profileSlot.mask)
        assertEquals("inicial_del_nombre", profileSlot.fallback)
    }

    @Test
    fun resolvesPeriodAccentsAndSealRaysVisibility() {
        val tokens = CodiceParser.parseTokens(readAsset("codice/tokens.json"))
        val now = LocalDateTime.of(2026, 12, 16, 12, 0)

        val week = RecapPeriod.Week(LocalDate.of(2026, 12, 7), now, DayOfWeek.MONDAY)
        val month = RecapPeriod.Month(2026, 11, now)
        val half = RecapPeriod.Half(2026, 2, now)
        val year = RecapPeriod.Year(2025, now)

        val weekKey = CodiceThemeResolver.resolvePeriodKey(week)
        val monthKey = CodiceThemeResolver.resolvePeriodKey(month)
        val halfKey = CodiceThemeResolver.resolvePeriodKey(half)
        val yearKey = CodiceThemeResolver.resolvePeriodKey(year)

        assertEquals(CodicePeriodKey.SEMANA, weekKey)
        assertEquals(CodicePeriodKey.MES, monthKey)
        assertEquals(CodicePeriodKey.MEDIO_ANIO, halfKey)
        assertEquals(CodicePeriodKey.ANIO, yearKey)

        // Exact hex accents required by tokens.json
        assertEquals("#2A4B7C", CodiceThemeResolver.resolveAccentHex(weekKey, tokens))
        assertEquals("#B8860B", CodiceThemeResolver.resolveAccentHex(monthKey, tokens))
        assertEquals("#9E3B2B", CodiceThemeResolver.resolveAccentHex(halfKey, tokens))
        assertEquals("#9E3B2B", CodiceThemeResolver.resolveAccentHex(yearKey, tokens))

        // ARGB resolution for dynamic "accent" token
        assertEquals(0xFF2A4B7C.toInt(), CodiceThemeResolver.resolveColorArgb("accent", weekKey, tokens))
        assertEquals(0xFFB8860B.toInt(), CodiceThemeResolver.resolveColorArgb("accent", monthKey, tokens))
        assertEquals(0xFF9E3B2B.toInt(), CodiceThemeResolver.resolveColorArgb("accent", halfKey, tokens))
        assertEquals(0xFF9E3B2B.toInt(), CodiceThemeResolver.resolveColorArgb("accent", yearKey, tokens))

        // Fixed sanguine token does NOT change with period
        assertEquals(0xFF9E3B2B.toInt(), CodiceThemeResolver.resolveColorArgb("sanguine", weekKey, tokens))
        assertEquals(0xFF2C221E.toInt(), CodiceThemeResolver.resolveColorArgb("ink", monthKey, tokens))

        // Seal rays ONLY on anio
        assertFalse(CodiceThemeResolver.hasSealRays(weekKey, tokens))
        assertFalse(CodiceThemeResolver.hasSealRays(monthKey, tokens))
        assertFalse(CodiceThemeResolver.hasSealRays(halfKey, tokens))
        assertTrue(CodiceThemeResolver.hasSealRays(yearKey, tokens))

        assertFalse(CodiceThemeResolver.isVisible("period == 'anio'", weekKey))
        assertFalse(CodiceThemeResolver.isVisible("period == 'anio'", monthKey))
        assertFalse(CodiceThemeResolver.isVisible("period == 'anio'", halfKey))
        assertTrue(CodiceThemeResolver.isVisible("period == 'anio'", yearKey))

        // Period aliases
        assertEquals(CodicePeriodKey.SEMANA, CodiceThemeResolver.resolvePeriodKey("week", tokens))
        assertEquals(CodicePeriodKey.MES, CodiceThemeResolver.resolvePeriodKey("month", tokens))
        assertEquals(CodicePeriodKey.MEDIO_ANIO, CodiceThemeResolver.resolvePeriodKey("semestre", tokens))
        assertEquals(CodicePeriodKey.MEDIO_ANIO, CodiceThemeResolver.resolvePeriodKey("medio", tokens))
        assertEquals(CodicePeriodKey.ANIO, CodiceThemeResolver.resolvePeriodKey("year", tokens))

        // Numerals & RPM
        assertEquals("I", CodiceThemeResolver.resolvePeriodStyle(weekKey, tokens).numeral)
        assertEquals("II", CodiceThemeResolver.resolvePeriodStyle(monthKey, tokens).numeral)
        assertEquals("III", CodiceThemeResolver.resolvePeriodStyle(halfKey, tokens).numeral)
        assertEquals("IV", CodiceThemeResolver.resolvePeriodStyle(yearKey, tokens).numeral)
        assertEquals("45", CodiceThemeResolver.resolvePeriodStyle(weekKey, tokens).rpm)
        assertEquals("33⅓", CodiceThemeResolver.resolvePeriodStyle(yearKey, tokens).rpm)
    }

    @Test
    fun parsesAnimationsAndRespectsReduceMotionAndWildcards() {
        val animations = CodiceParser.parseAnimations(readAsset("codice/animations.json"))
        CodiceCardSlug.entries.forEach { slug ->
            val cardAnims = animations.cards[slug.slug]
            assertNotNull("Missing animations for ${slug.slug}", cardAnims)
            assertTrue("Empty animations for ${slug.slug}", cardAnims!!.isNotEmpty())
        }

        // Wildcard matching (prefix and middle wildcards)
        assertTrue(CodiceAnimationEngine.matchesElementPattern("progress_tick_*", "progress_tick_01"))
        assertTrue(CodiceAnimationEngine.matchesElementPattern("row_*_label", "row_plays_label"))
        assertFalse(CodiceAnimationEngine.matchesElementPattern("row_*_label", "row_plays_value"))

        val card1Anims = animations.cards.getValue("01-tiempo-total")

        // At t = 0 with animations enabled, delayed elements start hidden/interpolated
        val startState = CodiceAnimationEngine.evaluateElement(
            elementId = "stat_total",
            baseOpacity = 1f,
            baseText = "8,124",
            periodKey = CodicePeriodKey.ANIO,
            animations = card1Anims,
            elapsedMs = 0L,
            reduceMotion = false,
        )
        assertEquals(0f, startState.alpha, 0.001f)
        assertEquals("0", startState.displayText)

        // With reduceMotion = true, immediately resolves to final state
        val reducedState = CodiceAnimationEngine.evaluateElement(
            elementId = "stat_total",
            baseOpacity = 1f,
            baseText = "8,124",
            periodKey = CodicePeriodKey.ANIO,
            animations = card1Anims,
            elapsedMs = 0L,
            reduceMotion = true,
        )
        assertEquals(1f, reducedState.alpha, 0.001f)
        assertEquals("8,124", reducedState.displayText)
        assertEquals(0f, reducedState.offsetX, 0.001f)
        assertEquals(0f, reducedState.offsetY, 0.001f)
        assertEquals(1f, reducedState.scale, 0.001f)
    }

    @Test
    fun bundledFontsAndOflLicensesArePresent() {
        val fontDir = File(appMainDir(), "res/font")
        val expectedFonts = listOf(
            "cormorant_garamond_regular.ttf",
            "cormorant_garamond_italic.ttf",
            "cormorant_garamond_medium.ttf",
            "cormorant_garamond_medium_italic.ttf",
            "cormorant_garamond_semibold.ttf",
            "cormorant_sc_regular.ttf",
            "cormorant_sc_semibold.ttf",
            "source_sans_3_regular.ttf",
            "source_sans_3_semibold.ttf",
        )
        expectedFonts.forEach { fileName ->
            assertTrue("Missing font res/font/$fileName", File(fontDir, fileName).isFile)
        }

        val licensesDir = File(appMainDir(), "assets/licenses")
        listOf(
            "OFL-cormorantgaramond.txt",
            "OFL-cormorantsc.txt",
            "OFL-sourcesans3.txt",
        ).forEach { fileName ->
            val file = File(licensesDir, fileName)
            assertTrue("Missing OFL license assets/licenses/$fileName", file.isFile)
            assertTrue(file.readText().contains("SIL OPEN FONT LICENSE"))
        }
    }
}
