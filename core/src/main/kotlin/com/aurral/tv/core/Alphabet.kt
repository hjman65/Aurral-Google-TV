package com.aurral.tv.core

/**
 * Letters for jumping through a Library list. Aurral orders names by their
 * plain characters without case: symbols and digits, then A to Z, then
 * accented and other letters. "The Beatles" is under T, as in the list.
 */
object Alphabet {
    /** For names that don't start with A to Z. */
    const val OTHER = '#'

    val letters: List<Char> = listOf(OTHER) + ('A'..'Z')

    /** Where [name] falls: 0 before A, 1 to 26 for A to Z, 27 after Z. */
    private fun rankOf(name: String): Int {
        val first = name.firstOrNull() ?: return 0
        return when (first) {
            in 'A'..'Z' -> first - 'A' + 1
            in 'a'..'z' -> first - 'a' + 1
            else -> if (first < 'a') 0 else 27
        }
    }

    fun letterOf(name: String): Char = when (val rank = rankOf(name)) {
        in 1..26 -> 'A' + (rank - 1)
        else -> OTHER
    }

    /**
     * Where [letter] starts in [names], or the next letter that has any.
     * Null when the names, which may be only the first pages, end before it.
     */
    fun indexOf(names: List<String>, letter: Char, descending: Boolean = false): Int? {
        val target = if (letter == OTHER) 0 else letter - 'A' + 1
        return names.indexOfFirst { if (descending) rankOf(it) <= target else rankOf(it) >= target }.takeIf { it >= 0 }
    }
}
