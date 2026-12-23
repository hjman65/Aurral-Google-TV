package com.aurral.tv.core

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

// Colours here are 0xRRGGBB.

const val AURRAL_GREEN = 0x84CC16

/** In each mode, the surface nearest to the colours drawn on it, which the accent has to stand out from. */
const val DARK_SURFACE_HIGH = 0x242424
const val LIGHT_SURFACE_HIGH = 0xE4E4E4

private const val WHITE = 0xFFFFFF
private const val BLACK = 0x000000

/** Enough to tell an outline or an icon from what is behind it, as WCAG has it. */
private const val MIN_CONTRAST = 3.0

/**
 * The app's main colour in the forms it's drawn in. [main] is the colour chosen,
 * or a lighter one (darker, in [light] mode) when that would be lost on the
 * background: it marks what the remote is on, so it always has to show. [strong] is for text on a
 * faint wash of it, and [on] for text and icons on top of it.
 */
data class Accent(val main: Int, val strong: Int, val on: Int)

fun accentOf(chosen: Int, light: Boolean = false): Accent {
    val surface = if (light) LIGHT_SURFACE_HIGH else DARK_SURFACE_HIGH
    val away = if (light) BLACK else WHITE
    // White turns to near-black in light mode, rather than to the first gray that shows.
    var main = if (light && chosen == WHITE) 0x171717 else chosen and WHITE
    var moved = 0
    while (contrast(main, surface) < MIN_CONTRAST && moved < 100) {
        moved += 2
        main = mix(chosen, away, moved / 100.0)
    }
    val strong = if (main == AURRAL_GREEN) 0xA3E635 else mix(main, away, 0.3)
    return Accent(main, strong, if (contrast(main, BLACK) >= contrast(main, WHITE)) BLACK else WHITE)
}

private fun channels(rgb: Int) = intArrayOf(rgb shr 16 and 0xFF, rgb shr 8 and 0xFF, rgb and 0xFF)

private fun mix(from: Int, to: Int, amount: Double): Int {
    val a = channels(from)
    val b = channels(to)
    return a.indices.fold(0) { rgb, i -> (rgb shl 8) or (a[i] + (b[i] - a[i]) * amount).roundToInt().coerceIn(0, 255) }
}

private fun luminance(rgb: Int): Double {
    val (r, g, b) = channels(rgb).map {
        val c = it / 255.0
        if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }
    return 0.2126 * r + 0.7152 * g + 0.0722 * b
}

/** WCAG's contrast ratio, from 1 to 21. */
fun contrast(a: Int, b: Int): Double {
    val x = luminance(a)
    val y = luminance(b)
    return (max(x, y) + 0.05) / (min(x, y) + 0.05)
}

/** "#1E90FF", "1e90ff" or "#19f" as a colour; null for anything else. */
fun parseColorCode(text: String): Int? {
    val code = text.trim().removePrefix("#")
    if (code.any { it !in '0'..'9' && it.lowercaseChar() !in 'a'..'f' }) return null
    return when (code.length) {
        3 -> code.map { "$it$it" }.joinToString("").toInt(16)
        6 -> code.toInt(16)
        else -> null
    }
}

fun colorCode(rgb: Int): String = "#" + (rgb and WHITE).toString(16).padStart(6, '0').uppercase()

/** A colour as sliders set it: [hue] in degrees, 0 to 359; [strength] and [brightness] in percent. */
data class SliderColor(val hue: Int, val strength: Int, val brightness: Int) {
    fun toRgb(): Int {
        val v = brightness / 100.0
        val c = v * strength / 100.0
        val h = hue / 60.0
        val x = c * (1 - kotlin.math.abs(h % 2 - 1))
        val (r, g, b) = when (h.toInt()) {
            0 -> Triple(c, x, 0.0)
            1 -> Triple(x, c, 0.0)
            2 -> Triple(0.0, c, x)
            3 -> Triple(0.0, x, c)
            4 -> Triple(x, 0.0, c)
            else -> Triple(c, 0.0, x)
        }
        fun channel(value: Double) = ((value + v - c) * 255).roundToInt().coerceIn(0, 255)
        return (channel(r) shl 16) or (channel(g) shl 8) or channel(b)
    }

    companion object {
        /** The nearest the sliders come to [rgb]. */
        fun of(rgb: Int): SliderColor {
            val (r, g, b) = channels(rgb).map { it / 255.0 }
            val top = maxOf(r, g, b)
            val range = top - minOf(r, g, b)
            val sixth = when {
                range == 0.0 -> 0.0
                top == r -> ((g - b) / range).mod(6.0)
                top == g -> (b - r) / range + 2
                else -> (r - g) / range + 4
            }
            return SliderColor(
                (sixth * 60).roundToInt() % 360,
                if (top == 0.0) 0 else (range / top * 100).roundToInt(),
                (top * 100).roundToInt(),
            )
        }
    }
}
