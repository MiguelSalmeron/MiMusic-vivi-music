/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped.codice

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

enum class CodicePeriodKey(val tokenKey: String) {
    SEMANA("semana"),
    MES("mes"),
    MEDIO_ANIO("medio_anio"),
    ANIO("anio"),
}

enum class CodiceCardSlug(val cardNumber: Int, val slug: String) {
    TIEMPO_TOTAL(1, "01-tiempo-total"),
    TOP_CANCION(2, "02-top-cancion"),
    TOP_ARTISTA(3, "03-top-artista"),
    TOP_5(4, "04-top-5"),
    CEL_VS_LAPTOP(5, "05-cel-vs-laptop"),
    PERFIL_MUSICAL(6, "06-perfil-musical"),
    DATO_SORPRESA(7, "07-dato-sorpresa"),
    COMPARACION(8, "08-comparacion"),
    PLAYLISTS(9, "09-playlists"),
    CIERRE(10, "10-cierre"),
    ;

    val assetPath: String get() = "codice/layouts/$slug.json"
    val side: String get() = if (cardNumber <= 5) "A" else "B"

    companion object {
        fun fromSlug(slug: String): CodiceCardSlug? = entries.firstOrNull { it.slug == slug }
    }
}

@Serializable
data class CodiceBrandSpec(
    @SerialName("logo_layer") val logoLayer: String = "layers/logo_mimusic.png",
    val treatment: String = "",
)

@Serializable
data class CodiceExportReinforce(
    val elements: List<String> = emptyList(),
    val color: String = "ink",
    @SerialName("size_delta_px") val sizeDeltaPx: Float = 2f,
    val opacity: Float = 1f,
    val note: String = "",
)

@Serializable
data class CodiceExportMode(
    val name: String = "",
    val hide: List<String> = emptyList(),
    val show: List<String> = emptyList(),
    val reinforce: CodiceExportReinforce = CodiceExportReinforce(),
)

@Serializable
data class CodiceTokens(
    @SerialName("schema_version") val schemaVersion: String = "1.0",
    @SerialName("kit_version") val kitVersion: String = "1.0",
    val palette: Map<String, CodicePaletteColor> = emptyMap(),
    val periods: Map<String, CodicePeriodStyle> = emptyMap(),
    @SerialName("period_aliases") val periodAliases: Map<String, String> = emptyMap(),
    val fonts: Map<String, CodiceFontFamilySpec> = emptyMap(),
    val brand: CodiceBrandSpec? = null,
    @SerialName("export_mode") val exportMode: CodiceExportMode? = null,
)

@Serializable
data class CodicePaletteColor(
    val hex: String,
    val name: String = "",
    val use: String = "",
)

@Serializable
data class CodicePeriodStyle(
    val accent: String,
    val hex: String,
    val edition: String,
    val numeral: String,
    val head: String,
    val rpm: String,
    val stamp: String,
    @SerialName("seal_rays") val sealRays: Boolean = false,
    @SerialName("seal_rays_color") val sealRaysColor: String? = null,
)

@Serializable
data class CodiceFontFamilySpec(
    val files: Map<String, String> = emptyMap(),
)

@Serializable
data class CodiceLayout(
    @SerialName("schema_version") val schemaVersion: String = "1.0",
    val card: Int,
    val slug: String,
    val units: String = "px",
    val origin: String = "top-left",
    val source: String = "",
    val portrait: CodiceOrientationLayout,
    val landscape: CodiceOrientationLayout? = null,
)

@Serializable
data class CodiceOrientationLayout(
    val width: Int,
    val height: Int,
    val elements: List<CodiceElement> = emptyList(),
)

@Serializable
data class CodiceRect(
    val x: Float,
    val y: Float,
    val w: Float,
    val h: Float,
)

@Serializable
data class CodicePoint(
    val x: Float,
    val y: Float,
)

@Serializable
data class CodiceShadow(
    val dx: Float = 0f,
    val dy: Float = 0f,
    val blur: Float = 0f,
    val color: String = "shadow",
    val opacity: Float = 0.3f,
)

@Serializable
data class CodiceFontSpec(
    val family: String,
    val style: String = "normal",
    @SerialName("size_px") val sizePx: Float,
    val weight: Int = 400,
    val align: String = "left",
    @SerialName("tracking_em") val trackingEm: Float = 0f,
    @SerialName("line_height") val lineHeight: Float? = null,
    val case: String? = null,
)

@Serializable
data class CodiceBorder(
    val color: String = "ink",
    @SerialName("width_px") val widthPx: Float = 2f,
)

@Serializable
data class CodiceFrameRing(
    val color: String = "ink",
    @SerialName("width_px") val widthPx: Float = 2f,
    @SerialName("gap_px") val gapPx: Float = 0f,
)

@Serializable
data class CodiceRingText(
    val text: String = "",
    val placeholder: Boolean = false,
    val binding: String? = null,
    val note: String? = null,
)

@Serializable
data class CodiceAutoshrink(
    val enabled: Boolean = false,
    @SerialName("min_size_px") val minSizePx: Float = 0f,
    val basis: String = "",
    val note: String? = null,
)

@Serializable
data class CodiceElement(
    val id: String,
    val type: String,
    val rect: CodiceRect,
    val z: Int = 0,
    val color: String? = null,
    val opacity: Float = 1f,
    val note: String? = null,
    val binding: String? = null,
    val role: String? = null,
    @SerialName("export_emphasis") val exportEmphasis: Boolean = false,
    // image fields
    val layer: String? = null,
    val fit: String? = null,
    @SerialName("accent_layer") val accentLayer: String? = null,
    @SerialName("accent_color") val accentColor: String? = null,
    val tint: String? = null,
    @SerialName("rotation_deg") val rotationDeg: Float = 0f,
    val shadow: CodiceShadow? = null,
    @SerialName("visible_when") val visibleWhen: String? = null,
    @SerialName("ring_text") val ringText: CodiceRingText? = null,
    // text fields
    val text: String? = null,
    val placeholder: Boolean = false,
    val font: CodiceFontSpec? = null,
    val autoshrink: CodiceAutoshrink? = null,
    val underline: Boolean = false,
    val align: String? = null,
    // photo_slot fields
    val slot: String? = null,
    val mask: String? = null,
    val shape: String? = null,
    @SerialName("corner_radius_px") val cornerRadiusPx: Float = 0f,
    val frame: String? = null,
    val border: CodiceBorder? = null,
    @SerialName("frame_ring") val frameRing: CodiceFrameRing? = null,
    val optional: Boolean = false,
    val fallback: String? = null,
    // shape & line fields
    val fill: String? = null,
    val stroke: String? = null,
    @SerialName("stroke_width_px") val strokeWidthPx: Float? = null,
    val from: CodicePoint? = null,
    val to: CodicePoint? = null,
) {
    companion object {
        const val TYPE_IMAGE = "image"
        const val TYPE_TEXT = "text"
        const val TYPE_PHOTO_SLOT = "photo_slot"
        const val TYPE_SHAPE = "shape"
        const val TYPE_LINE = "line"
    }
}

@Serializable
data class CodiceAnimations(
    @SerialName("schema_version") val schemaVersion: String = "1.0",
    val note: String = "",
    val cards: Map<String, List<CodiceAnimationEntry>> = emptyMap(),
)

@Serializable
data class CodiceAnimationEntry(
    val element: String,
    val effect: String,
    @SerialName("delay_ms") val delayMs: Long = 0L,
    @SerialName("duration_ms") val durationMs: Long = 0L,
    val easing: String = "ease_out",
    val direction: String? = null,
    @SerialName("from_dx") val fromDx: Float = 0f,
    @SerialName("from_dy") val fromDy: Float = 0f,
    @SerialName("from_scale") val fromScale: Float = 1f,
    val axis: String? = null,
    val phase: String? = null,
    val only: String? = null,
    @SerialName("only_when") val onlyWhen: String? = null,
    @SerialName("to_opacity_from_layout") val toOpacityFromLayout: Boolean = false,
    val note: String? = null,
)
