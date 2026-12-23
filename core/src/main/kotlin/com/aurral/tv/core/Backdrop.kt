package com.aurral.tv.core

import kotlin.math.pow

private fun toLinear(channel: Int): Double {
    val c = channel / 255.0
    return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
}

private fun fromLinear(value: Double): Double =
    255 * if (value <= 0.0031308) value * 12.92 else 1.055 * value.pow(1 / 2.4) - 0.055

private fun luminance(linear: DoubleArray) = 0.2126 * linear[0] + 0.7152 * linear[1] + 0.0722 * linear[2]

/**
 * [rgb] darkened (lightened, in [light] mode) until it is no nearer to the text
 * than the app's own surfaces are, keeping its hue. Whatever reads on those
 * reads on this, so any color or cover can go behind the app.
 */
fun behindText(rgb: Int, light: Boolean): Int {
    val surface = if (light) LIGHT_SURFACE_HIGH else DARK_SURFACE_HIGH
    fun linear(color: Int) = doubleArrayOf(toLinear(color shr 16 and 0xFF), toLinear(color shr 8 and 0xFF), toLinear(color and 0xFF))
    val limit = luminance(linear(surface))
    val channels = linear(rgb)
    val now = luminance(channels)
    if (if (light) now >= limit else now <= limit) return rgb and 0xFFFFFF
    return channels.fold(0) { out, c ->
        val moved = fromLinear(if (light) c + (1 - c) * (limit - now) / (1 - now) else c * limit / now)
        // Rounded away from the text, so it never ends up just past the limit.
        val channel = if (light) kotlin.math.ceil(moved) else kotlin.math.floor(moved)
        (out shl 8) or channel.toInt().coerceIn(0, 255)
    }
}

/** A small picture blurred until only its colors are left, each made to go [behindText]. */
fun softBackdrop(pixels: IntArray, width: Int, height: Int, light: Boolean): IntArray {
    val radius = maxOf(1, maxOf(width, height) / 12)
    var from = pixels
    // Three plain averages in a row come close to a true blur.
    repeat(3) {
        from = averaged(from, width, height, radius, across = true)
        from = averaged(from, width, height, radius, across = false)
    }
    return IntArray(from.size) { 0xFF000000.toInt() or behindText(from[it], light) }
}

private fun averaged(from: IntArray, width: Int, height: Int, radius: Int, across: Boolean): IntArray =
    IntArray(from.size) { at ->
        val x = at % width
        val y = at / width
        var r = 0
        var g = 0
        var b = 0
        for (step in -radius..radius) {
            // The edge repeats past the edge.
            val pixel = if (across) from[y * width + (x + step).coerceIn(0, width - 1)]
            else from[(y + step).coerceIn(0, height - 1) * width + x]
            r += pixel shr 16 and 0xFF
            g += pixel shr 8 and 0xFF
            b += pixel and 0xFF
        }
        val count = 2 * radius + 1
        ((r / count) shl 16) or ((g / count) shl 8) or (b / count)
    }
