/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped.codice

import com.music.vivi.ui.screens.wrapped.RecapPeriod
import java.util.Locale

object CodiceThemeResolver {
    private val visibleWhenRegex = Regex("""period\s*==\s*['"]([a-zA-Z0-9_]+)['"]""")

    fun resolvePeriodKey(period: RecapPeriod?): CodicePeriodKey = when (period) {
        is RecapPeriod.Week, is RecapPeriod.Day -> CodicePeriodKey.SEMANA
        is RecapPeriod.Month -> CodicePeriodKey.MES
        is RecapPeriod.Half, is RecapPeriod.Season -> CodicePeriodKey.MEDIO_ANIO
        is RecapPeriod.Year, is RecapPeriod.AllTime, null -> CodicePeriodKey.ANIO
    }

    fun resolvePeriodKey(raw: String, tokens: CodiceTokens): CodicePeriodKey {
        val normalized = raw.trim().lowercase(Locale.ROOT)
        val canonical = tokens.periodAliases[normalized] ?: normalized
        return CodicePeriodKey.entries.firstOrNull { it.tokenKey == canonical }
            ?: CodicePeriodKey.ANIO
    }

    fun resolvePeriodStyle(periodKey: CodicePeriodKey, tokens: CodiceTokens): CodicePeriodStyle {
        tokens.periods[periodKey.tokenKey]?.let { return it }
        return defaultPeriodStyle(periodKey)
    }

    fun resolveAccentHex(periodKey: CodicePeriodKey, tokens: CodiceTokens): String {
        val style = resolvePeriodStyle(periodKey, tokens)
        return style.hex.ifBlank {
            tokens.palette[style.accent]?.hex ?: defaultPeriodStyle(periodKey).hex
        }
    }

    fun resolveAccentArgb(periodKey: CodicePeriodKey, tokens: CodiceTokens): Int =
        parseHexColor(resolveAccentHex(periodKey, tokens))

    fun hasSealRays(periodKey: CodicePeriodKey, tokens: CodiceTokens): Boolean =
        resolvePeriodStyle(periodKey, tokens).sealRays

    fun resolveColorArgb(
        token: String?,
        periodKey: CodicePeriodKey,
        tokens: CodiceTokens,
        fallbackArgb: Int = DEFAULT_INK_ARGB,
    ): Int {
        if (token.isNullOrBlank()) return fallbackArgb
        val key = token.trim().lowercase(Locale.ROOT)
        if (key.startsWith("#")) return parseHexColor(key, fallbackArgb)
        if (key == "accent") return resolveAccentArgb(periodKey, tokens)
        val paletteHex = tokens.palette[key]?.hex
        if (paletteHex != null) return parseHexColor(paletteHex, fallbackArgb)
        return fallbackPaletteArgb(key, fallbackArgb)
    }

    fun isVisible(visibleWhen: String?, periodKey: CodicePeriodKey): Boolean {
        if (visibleWhen.isNullOrBlank()) return true
        val match = visibleWhenRegex.find(visibleWhen.trim()) ?: return true
        val expected = match.groupValues[1].lowercase(Locale.ROOT)
        return periodKey.tokenKey == expected
    }

    data class ExportStyle(
        val colorToken: String?,
        val opacity: Float,
        val sizePx: Float?,
        val sizeDeltaPx: Float,
        val reinforced: Boolean,
    )

    fun isExportEmphasized(element: CodiceElement, tokens: CodiceTokens): Boolean {
        if (element.exportEmphasis) return true
        val reinforcedIds = tokens.exportMode?.reinforce?.elements.orEmpty()
        return element.id in reinforcedIds
    }

    fun resolveForExport(
        element: CodiceElement,
        tokens: CodiceTokens,
        isExport: Boolean,
    ): ExportStyle {
        val baseSize = element.font?.sizePx
        if (!isExport || !isExportEmphasized(element, tokens)) {
            return ExportStyle(
                colorToken = element.color,
                opacity = element.opacity,
                sizePx = baseSize,
                sizeDeltaPx = 0f,
                reinforced = false,
            )
        }
        val reinforce = tokens.exportMode?.reinforce ?: CodiceExportReinforce()
        val delta = if (element.type == CodiceElement.TYPE_TEXT) reinforce.sizeDeltaPx else 0f
        return ExportStyle(
            colorToken = if (element.type == CodiceElement.TYPE_TEXT) reinforce.color else element.color,
            opacity = reinforce.opacity.coerceIn(0f, 1f),
            sizePx = baseSize?.plus(delta),
            sizeDeltaPx = delta,
            reinforced = true,
        )
    }

    fun resolveMinTextSizePx(
        element: CodiceElement,
        baseSizePx: Float,
        twoLineTitleIds: Set<String> = DEFAULT_TWO_LINE_TITLE_IDS,
    ): Float {
        val autoshrink = element.autoshrink
        if (autoshrink != null && autoshrink.enabled && autoshrink.minSizePx > 0f) {
            return autoshrink.minSizePx.coerceAtMost(baseSizePx)
        }
        return if (element.id.startsWith("top5_") || element.id in twoLineTitleIds) {
            baseSizePx * 0.72f
        } else {
            baseSizePx * 0.55f
        }
    }

    private val DEFAULT_TWO_LINE_TITLE_IDS = setOf("song_title", "artist_name", "profile_name")

    fun parseHexColor(hex: String, fallback: Int = DEFAULT_INK_ARGB): Int {
        val cleaned = hex.trim().removePrefix("#")
        return when (cleaned.length) {
            6 -> cleaned.toLongOrNull(16)?.let { (0xFF000000L or it).toInt() } ?: fallback
            8 -> cleaned.toLongOrNull(16)?.toInt() ?: fallback
            else -> fallback
        }
    }

    private fun fallbackPaletteArgb(key: String, fallback: Int): Int = when (key) {
        "ivory" -> 0xFFF4ECE1.toInt()
        "cream" -> 0xFFE8DCC8.toInt()
        "parchment" -> 0xFFDFD0B8.toInt()
        "ink" -> DEFAULT_INK_ARGB
        "sepia" -> 0xFF6E5D4F.toInt()
        "sanguine" -> 0xFF9E3B2B.toInt()
        "ochre" -> 0xFFB8860B.toInt()
        "lapis" -> 0xFF2A4B7C.toInt()
        "shadow" -> DEFAULT_INK_ARGB
        "photo_placeholder" -> 0xFFA08C78.toInt()
        else -> fallback
    }

    private fun defaultPeriodStyle(periodKey: CodicePeriodKey): CodicePeriodStyle = when (periodKey) {
        CodicePeriodKey.SEMANA -> CodicePeriodStyle(
            accent = "lapis",
            hex = "#2A4B7C",
            edition = "folio",
            numeral = "I",
            head = "recap semanal",
            rpm = "45",
            stamp = "folio semanal · ",
            sealRays = false,
        )
        CodicePeriodKey.MES -> CodicePeriodStyle(
            accent = "ochre",
            hex = "#B8860B",
            edition = "cuaderno",
            numeral = "II",
            head = "recap mensual",
            rpm = "45",
            stamp = "cuaderno · ",
            sealRays = false,
        )
        CodicePeriodKey.MEDIO_ANIO -> CodicePeriodStyle(
            accent = "sanguine",
            hex = "#9E3B2B",
            edition = "libro",
            numeral = "III",
            head = "wrapped semestral",
            rpm = "33⅓",
            stamp = "libro · ",
            sealRays = false,
        )
        CodicePeriodKey.ANIO -> CodicePeriodStyle(
            accent = "sanguine",
            hex = "#9E3B2B",
            edition = "códice",
            numeral = "IV",
            head = "wrapped anual",
            rpm = "33⅓",
            stamp = "códice · wrapped · ",
            sealRays = true,
            sealRaysColor = "ochre",
        )
    }

    const val DEFAULT_INK_ARGB: Int = 0xFF2C221E.toInt()
    const val DEFAULT_CREAM_ARGB: Int = 0xFFE8DCC8.toInt()
    const val DEFAULT_IVORY_ARGB: Int = 0xFFF4ECE1.toInt()
    const val DEFAULT_SEPIA_ARGB: Int = 0xFF6E5D4F.toInt()
}
