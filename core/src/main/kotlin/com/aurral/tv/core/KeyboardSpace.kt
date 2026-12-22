package com.aurral.tv.core

/**
 * Where a text field goes so the TV's on-screen keyboard doesn't cover it.
 * Keyboards on TVs float over the app and often don't say how tall they are,
 * so a field is kept in the part of the screen above where any of them reach.
 */
object KeyboardSpace {
    /** How far down the screen a field's lower edge may be while typing. */
    private const val CLEAR_PART = 0.40f

    /**
     * How far to move the page, 0 or negative (up), for a field from [top] to
     * [bottom] on a page [height] tall. [keyboard] is the keyboard's height
     * when it gives one, else 0. The field never goes above [margin].
     */
    fun shift(top: Float, bottom: Float, height: Float, keyboard: Float, margin: Float): Float {
        val lowest = minOf(height * CLEAR_PART, height - keyboard - margin)
        return maxOf(lowest - bottom, margin - top).coerceAtMost(0f)
    }
}
