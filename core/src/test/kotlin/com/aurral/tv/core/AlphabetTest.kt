package com.aurral.tv.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AlphabetTest {
    // In the order SQLite's NOCASE gives, which is how Aurral sorts them.
    private val names = listOf("", "(What's the Story)", "1989", "Abbey Road", "aja", "Blue", "The Bends", "Zuma", "Ágætis byrjun")

    @Test fun `letters come from the first character, without case`() {
        assertEquals("###AABTZ#", names.map(Alphabet::letterOf).joinToString(""))
        assertEquals('#', Alphabet.letterOf("[untitled]"))
        assertEquals(27, Alphabet.letters.size)
    }

    @Test fun `a letter leads to its first name`() {
        assertEquals(0, Alphabet.indexOf(names, '#'))
        assertEquals(3, Alphabet.indexOf(names, 'A'))
        assertEquals(6, Alphabet.indexOf(names, 'T'))
    }

    @Test fun `a letter with no names leads to the next that has some`() {
        assertEquals(6, Alphabet.indexOf(names, 'C'))
    }

    @Test fun `a letter past the names loaded so far isn't found`() {
        assertNull(Alphabet.indexOf(names.take(6), 'T'))
        assertNull(Alphabet.indexOf(emptyList(), '#'))
    }

    @Test fun `Z to A runs the other way`() {
        val down = names.reversed()
        assertEquals(1, Alphabet.indexOf(down, 'Z', descending = true))
        assertEquals(3, Alphabet.indexOf(down, 'S', descending = true))
        assertEquals(6, Alphabet.indexOf(down, '#', descending = true))
        assertNull(Alphabet.indexOf(down.take(3), 'A', descending = true))
    }
}
