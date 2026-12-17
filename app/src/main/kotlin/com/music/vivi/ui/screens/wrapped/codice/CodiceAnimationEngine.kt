/**
 * vivimusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.music.vivi.ui.screens.wrapped.codice

import java.text.NumberFormat
import java.util.Locale
import kotlin.math.pow
import kotlin.math.roundToLong

data class CodiceElementAnimState(
    val alpha: Float = 1f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    val scale: Float = 1f,
    val growX: Float = 1f,
    val inkRevealDirection: String? = null,
    val inkRevealProgress: Float = 1f,
    val displayText: String? = null,
)

object CodiceAnimationEngine {
    private val countUpNumberRegex = Regex("""^([+\-−]?)\s*([0-9][0-9.,\s\u00A0]*)(.*)$""")

    /** Matches exact element ids and wildcard patterns like `progress_tick_*` or `row_*_label`. */
    fun matchesElementPattern(pattern: String, elementId: String): Boolean {
        if (pattern == elementId) return true
        if (!pattern.contains('*')) return false
        val parts = pattern.split('*')
        var cursor = 0
        for (i in parts.indices) {
            val part = parts[i]
            if (part.isEmpty()) continue
            val idx = elementId.indexOf(part, cursor)
            if (idx < 0) return false
            if (i == 0 && idx != 0) return false
            cursor = idx + part.length
        }
        val last = parts.last()
        if (last.isNotEmpty() && !elementId.endsWith(last)) return false
        return true
    }

    fun evaluateEasing(easing: String?, rawT: Float): Float {
        val t = rawT.coerceIn(0f, 1f)
        return when (easing) {
            "linear" -> t
            "ease_in_out" -> {
                if (t < 0.5f) {
                    4f * t * t * t
                } else {
                    1f - ((-2f * t + 2f).toDouble().pow(3.0) / 2.0).toFloat()
                }
            }
            "ease_out_back" -> {
                val c1 = 1.70158
                val c3 = c1 + 1.0
                val x = t - 1.0
                (1.0 + c3 * x * x * x + c1 * x * x).toFloat()
            }
            else -> { // ease_out: 1 - (1 - t)^3
                val inv = 1f - t
                1f - inv * inv * inv
            }
        }
    }

    fun activeEntranceAnimations(
        entries: List<CodiceAnimationEntry>,
        periodKey: CodicePeriodKey,
        orientation: String = "portrait",
    ): List<CodiceAnimationEntry> = entries.filter { entry ->
        entry.phase != "exit" &&
            entry.effect != "page_turn" &&
            (entry.only == null || entry.only == orientation) &&
            CodiceThemeResolver.isVisible(entry.onlyWhen, periodKey)
    }

    fun pageTurnMs(entries: List<CodiceAnimationEntry>): Int =
        entries.firstOrNull { it.effect == "page_turn" }?.durationMs?.toInt()?.coerceAtLeast(1) ?: 420

    fun maxDurationMs(
        entries: List<CodiceAnimationEntry>,
        periodKey: CodicePeriodKey,
        orientation: String = "portrait",
    ): Long = activeEntranceAnimations(entries, periodKey, orientation)
        .maxOfOrNull { it.delayMs + it.durationMs } ?: 0L

    fun evaluateElement(
        elementId: String,
        baseOpacity: Float,
        baseText: String?,
        periodKey: CodicePeriodKey,
        animations: List<CodiceAnimationEntry>,
        elapsedMs: Long,
        reduceMotion: Boolean,
        locale: Locale = Locale.US,
    ): CodiceElementAnimState {
        if (reduceMotion || elapsedMs == Long.MAX_VALUE) {
            return CodiceElementAnimState(
                alpha = baseOpacity,
                displayText = baseText,
            )
        }

        val matching = animations.filter { entry ->
            entry.phase != "exit" &&
                entry.effect != "page_turn" &&
                (entry.only == null || entry.only == "portrait") &&
                CodiceThemeResolver.isVisible(entry.onlyWhen, periodKey) &&
                matchesElementPattern(entry.element, elementId)
        }
        if (matching.isEmpty()) {
            return CodiceElementAnimState(alpha = baseOpacity, displayText = baseText)
        }

        var alpha = baseOpacity
        var offsetX = 0f
        var offsetY = 0f
        var scale = 1f
        var growX = 1f
        var revealDir: String? = null
        var revealProgress = 1f
        var displayText = baseText

        for (entry in matching) {
            val rawT = when {
                elapsedMs <= entry.delayMs -> 0f
                entry.durationMs <= 0L -> 1f
                else -> ((elapsedMs - entry.delayMs).toFloat() / entry.durationMs.toFloat()).coerceIn(0f, 1f)
            }
            val eased = evaluateEasing(entry.easing, rawT)
            val clamped = eased.coerceIn(0f, 1f)

            when (entry.effect) {
                "fade" -> {
                    alpha = baseOpacity * clamped
                }
                "slide" -> {
                    val inv = 1f - eased
                    offsetX += entry.fromDx * inv
                    offsetY += entry.fromDy * inv
                }
                "scale" -> {
                    scale *= entry.fromScale + (1f - entry.fromScale) * eased
                }
                "grow" -> {
                    growX *= clamped
                }
                "ink_reveal" -> {
                    revealDir = entry.direction ?: "left_to_right"
                    revealProgress = clamped
                }
                "count_up" -> {
                    if (rawT <= 0f) {
                        alpha = 0f
                    }
                    if (baseText != null) {
                        displayText = formatCountUp(baseText, clamped, locale)
                    }
                }
            }
        }

        return CodiceElementAnimState(
            alpha = alpha.coerceIn(0f, 1f),
            offsetX = offsetX,
            offsetY = offsetY,
            scale = scale,
            growX = growX.coerceIn(0f, 1f),
            inkRevealDirection = revealDir,
            inkRevealProgress = revealProgress,
            displayText = displayText,
        )
    }

    internal fun formatCountUp(targetText: String, progress: Float, locale: Locale = Locale.US): String {
        if (progress >= 0.999f) return targetText
        val match = countUpNumberRegex.matchEntire(targetText.trim()) ?: return targetText
        val sign = match.groupValues[1]
        val digitsRaw = match.groupValues[2]
        val suffix = match.groupValues[3]
        val hasGrouping = digitsRaw.contains(',') || digitsRaw.contains('.')
        val digitsOnly = digitsRaw.filter { it.isDigit() }
        val targetValue = digitsOnly.toLongOrNull() ?: return targetText
        val currentValue = (targetValue * progress).roundToLong().coerceIn(0L, targetValue)
        val formatted = if (hasGrouping) {
            NumberFormat.getIntegerInstance(locale).apply { isGroupingUsed = true }.format(currentValue)
        } else {
            currentValue.toString()
        }
        return "$sign$formatted$suffix"
    }
}
