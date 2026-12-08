/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped

import java.util.Locale

data class MessagePair(val range: LongRange, val tease: String, val reveal: String)

object WrappedRepository {
    private val messagesEn = listOf(
        MessagePair(0L..999L, "Every song counts.", "%d minutes of pure musical discovery."),
        MessagePair(0L..999L, "A great start.", "%d minutes of rhythm and melody."),
        MessagePair(0L..999L, "Your moments in music.", "%d minutes of tracks you enjoyed."),

        MessagePair(1000L..4999L, "Music found its groove with you.", "%d minutes shared with MIMUSIC."),
        MessagePair(1000L..4999L, "A steady, melodic flow.", "%d minutes of favorite tunes."),
        MessagePair(1000L..4999L, "Setting the right mood.", "%d minutes of good vibrations."),

        MessagePair(5000L..14999L, "Music is your personal soundtrack.", "%d minutes of memorable sounds."),
        MessagePair(5000L..14999L, "Deep listening, track after track.", "%d minutes of great choices."),
        MessagePair(5000L..14999L, "Rhythm in every step.", "%d minutes of your personal soundtrack."),

        MessagePair(15000L..39999L, "An inseparable musical companion.", "%d minutes of constant passion for music."),
        MessagePair(15000L..39999L, "Soundtracked from morning to night.", "%d minutes of uninterrupted musical journey."),
        MessagePair(15000L..39999L, "A true musical journey.", "%d minutes celebrating your taste."),

        MessagePair(40000L..Long.MAX_VALUE, "A remarkable dedication to sound.", "%d minutes of pure music immersion."),
        MessagePair(40000L..Long.MAX_VALUE, "Music lived in every corner of your days.", "%d minutes of devotion to your favorite artists."),
        MessagePair(40000L..Long.MAX_VALUE, "An unforgettable musical chapter.", "%d minutes of tunes on MIMUSIC.")
    )

    private val messagesEs = listOf(
        MessagePair(0L..999L, "Cada canción cuenta.", "%d minutos de puro descubrimiento musical."),
        MessagePair(0L..999L, "Un gran comienzo.", "%d minutos de ritmo y melodías."),
        MessagePair(0L..999L, "Tus momentos en música.", "%d minutos con los temas que disfrutaste."),

        MessagePair(1000L..4999L, "La música encontró su ritmo contigo.", "%d minutos compartidos con MIMUSIC."),
        MessagePair(1000L..4999L, "Un flujo constante de buenas canciones.", "%d minutos de tus temas favoritos."),
        MessagePair(1000L..4999L, "Creando la atmósfera perfecta.", "%d minutos de gran selección musical."),

        MessagePair(5000L..14999L, "La música es tu banda sonora personal.", "%d minutos de momentos memorables."),
        MessagePair(5000L..14999L, "Escucha profunda, canción tras canción.", "%d minutos de grandes elecciones."),
        MessagePair(5000L..14999L, "Ritmo en cada paso.", "%d minutos de tu banda sonora personal."),

        MessagePair(15000L..39999L, "Un acompañamiento musical inseparable.", "%d minutos de auténtica pasión por la música."),
        MessagePair(15000L..39999L, "Con música de principio a fin.", "%d minutos de un viaje musical ininterrumpido."),
        MessagePair(15000L..39999L, "Un recorrido musical extraordinario.", "%d minutos celebrando tus gustos."),

        MessagePair(40000L..Long.MAX_VALUE, "Una dedicación sonora extraordinaria.", "%d minutos de inmersión musical total."),
        MessagePair(40000L..Long.MAX_VALUE, "La música acompañó cada instante.", "%d minutos de devoción por tus artistas preferidos."),
        MessagePair(40000L..Long.MAX_VALUE, "Un capítulo musical inolvidable.", "%d minutos escuchando en MIMUSIC.")
    )

    fun getMessage(minutes: Long): MessagePair {
        val isEs = Locale.getDefault().language.equals("es", ignoreCase = true)
        val list = if (isEs) messagesEs else messagesEn
        val matches = list.filter { minutes in it.range }
        val chosen = matches.randomOrNull() ?: list.first()
        return chosen.copy(reveal = chosen.reveal.format(minutes))
    }
}
