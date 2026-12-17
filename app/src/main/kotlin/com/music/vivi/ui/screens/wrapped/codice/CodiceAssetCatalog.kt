/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped.codice

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import androidx.annotation.DrawableRes
import androidx.annotation.FontRes
import androidx.core.content.res.ResourcesCompat
import com.music.vivi.R
import java.util.concurrent.ConcurrentHashMap

/**
 * Static registry of all Códice PNG drawables and TTF fonts so Android resource shrinking
 * (`isShrinkResources = true`) retains every asset referenced by the JSON layouts.
 */
object CodiceAssetCatalog {
    @DrawableRes
    fun drawableForLayer(layerPath: String?): Int? {
        if (layerPath.isNullOrBlank()) return null
        val name = layerPath.substringAfterLast('/').substringBeforeLast('.')
        return when (name) {
            "anillo_mascara" -> R.drawable.anillo_mascara
            "anillo_ocre" -> R.drawable.anillo_ocre
            "cassette" -> R.drawable.cassette
            "cassette_accent" -> R.drawable.cassette_accent
            "cassette_mixtape" -> R.drawable.cassette_mixtape
            "cassette_mixtape_accent" -> R.drawable.cassette_mixtape_accent
            "cassette_mixtape_sepia" -> R.drawable.cassette_mixtape_sepia
            "filigrana_corno" -> R.drawable.filigrana_corno
            "flecha" -> R.drawable.flecha
            "hoja_crema_apaisada" -> R.drawable.hoja_crema_apaisada
            "hoja_crema_horizontal" -> R.drawable.hoja_crema_horizontal
            "hoja_crema_vertical" -> R.drawable.hoja_crema_vertical
            "hoja_marco_portada_02" -> R.drawable.hoja_marco_portada_02
            "hoja_pergamino_nota" -> R.drawable.hoja_pergamino_nota
            "hoja_pergamino_tira" -> R.drawable.hoja_pergamino_tira
            "lamina_leonardo_anatomia" -> R.drawable.lamina_leonardo_anatomia
            "lamina_leonardo_viola_organista" -> R.drawable.lamina_leonardo_viola_organista
            "lamina_petrucci_pentagrama" -> R.drawable.lamina_petrucci_pentagrama
            "logo_mimusic" -> R.drawable.logo_mimusic
            "mascara_medallon_artista_03" -> R.drawable.mascara_medallon_artista_03
            "mascara_miniatura_top5" -> R.drawable.mascara_miniatura_top5
            "mascara_perfil" -> R.drawable.mascara_perfil
            "mascara_portada_02" -> R.drawable.mascara_portada_02
            "medallon_artista_03" -> R.drawable.medallon_artista_03
            "monocordio" -> R.drawable.monocordio
            "monocordio_accent" -> R.drawable.monocordio_accent
            "ornamento_fleuron_groenland_03" -> R.drawable.ornamento_fleuron_groenland_03
            "ornamento_fleuron_groenland_06" -> R.drawable.ornamento_fleuron_groenland_06
            "ornamento_rosa_vientos" -> R.drawable.ornamento_rosa_vientos
            "papel_base_mosaico" -> R.drawable.papel_base_mosaico
            "pentagrama" -> R.drawable.pentagrama
            "pentagrama_accent" -> R.drawable.pentagrama_accent
            "sello_rayos" -> R.drawable.sello_rayos
            "sello_timbre" -> R.drawable.sello_timbre
            "vinyl_2025" -> R.drawable.vinyl_2025
            "vinyl_artista" -> R.drawable.vinyl_artista
            "vinyl_artista_accent" -> R.drawable.vinyl_artista_accent
            "vinyl_ejes" -> R.drawable.vinyl_ejes
            "vinyl_ejes_accent" -> R.drawable.vinyl_ejes_accent
            "vinyl_ejes_sepia" -> R.drawable.vinyl_ejes_sepia
            "vinyl_simple" -> R.drawable.vinyl_simple
            "vinyl_simple_accent" -> R.drawable.vinyl_simple_accent
            else -> null
        }
    }

    @FontRes
    fun fontResFor(family: String, style: String, weight: Int): Int {
        val italic = style.equals("italic", ignoreCase = true)
        return when (family) {
            "CormorantSC" -> if (weight >= 550) R.font.cormorant_sc_semibold else R.font.cormorant_sc_regular
            "SourceSans3" -> if (weight >= 550) R.font.source_sans_3_semibold else R.font.source_sans_3_regular
            else -> when {
                italic && weight >= 450 -> R.font.cormorant_garamond_medium_italic
                italic -> R.font.cormorant_garamond_italic
                weight >= 550 -> R.font.cormorant_garamond_semibold
                weight >= 450 -> R.font.cormorant_garamond_medium
                else -> R.font.cormorant_garamond_regular
            }
        }
    }
}

class CodiceAssetStore(context: Context) {
    private val appContext = context.applicationContext
    private val layoutCache = ConcurrentHashMap<String, CodiceLayout>()
    private val bitmapCache = ConcurrentHashMap<Int, Bitmap>()
    private val typefaceCache = ConcurrentHashMap<Int, Typeface>()

    @Volatile
    private var cachedTokens: CodiceTokens? = null

    @Volatile
    private var cachedAnimations: CodiceAnimations? = null

    fun tokens(): CodiceTokens {
        cachedTokens?.let { return it }
        val raw = appContext.assets.open("codice/tokens.json").bufferedReader().use { it.readText() }
        return CodiceParser.parseTokens(raw).also { cachedTokens = it }
    }

    fun animations(): CodiceAnimations {
        cachedAnimations?.let { return it }
        val raw = appContext.assets.open("codice/animations.json").bufferedReader().use { it.readText() }
        return CodiceParser.parseAnimations(raw).also { cachedAnimations = it }
    }

    fun layout(slug: CodiceCardSlug): CodiceLayout = layoutCache.getOrPut(slug.slug) {
        val raw = appContext.assets.open(slug.assetPath).bufferedReader().use { it.readText() }
        CodiceParser.parseLayout(raw)
    }

    fun layerBitmap(layerPath: String?): Bitmap? {
        val resId = CodiceAssetCatalog.drawableForLayer(layerPath) ?: return null
        return bitmapCache.getOrPut(resId) {
            val opts = BitmapFactory.Options().apply {
                inScaled = false
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeResource(appContext.resources, resId, opts)
                ?: error("Missing Códice drawable resource for $layerPath")
        }
    }

    fun typeface(font: CodiceFontSpec): Typeface {
        val resId = CodiceAssetCatalog.fontResFor(font.family, font.style, font.weight)
        return typefaceByRes(resId)
    }

    fun fallbackFractionTypeface(): Typeface = typefaceByRes(R.font.source_sans_3_regular)

    fun initialFallbackTypeface(): Typeface = typefaceByRes(R.font.cormorant_garamond_semibold)

    fun placeholderNoteTypeface(): Typeface = typefaceByRes(R.font.cormorant_garamond_italic)

    private fun typefaceByRes(@FontRes resId: Int): Typeface = typefaceCache.getOrPut(resId) {
        ResourcesCompat.getFont(appContext, resId) ?: Typeface.SERIF
    }

    companion object {
        @Volatile
        private var instance: CodiceAssetStore? = null

        fun get(context: Context): CodiceAssetStore =
            instance ?: synchronized(this) {
                instance ?: CodiceAssetStore(context).also { instance = it }
            }
    }
}
