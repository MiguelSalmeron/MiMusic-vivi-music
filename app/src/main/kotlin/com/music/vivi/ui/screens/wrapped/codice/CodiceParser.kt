/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped.codice

import kotlinx.serialization.json.Json

object CodiceParser {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    fun parseLayout(raw: String): CodiceLayout {
        val layout = json.decodeFromString<CodiceLayout>(raw)
        return layout.copy(portrait = layout.portrait.withTextBounds())
    }

    fun parseTokens(raw: String): CodiceTokens = json.decodeFromString(raw)

    fun parseAnimations(raw: String): CodiceAnimations = json.decodeFromString(raw)

    /** Stable z-order sort: lower z paints first; ties keep original JSON array order. */
    fun sortedElements(elements: List<CodiceElement>): List<CodiceElement> =
        elements.sortedBy { it.z }
}
