package com.aurral.tv.ui.components

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import com.aurral.tv.core.Track
import com.aurral.tv.ui.fileDetails
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val TV = "w960dp-h540dp-land-television-xhdpi"

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
class MenuDetailsTest {
    @get:Rule val compose = createComposeRule()

    private fun press(key: Key) {
        compose.onNode(isFocused()).performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    @Test fun `details too long for the screen can be read, with the choices in view`() {
        val host = MenuHost()
        compose.setContent { MenuDialog(host) }
        host.show("Sound", listOf(MenuItem("Settings", null) {}, MenuItem("Close", null) {}), List(60) { "Row $it" to "value" })
        compose.waitUntil(5_000) { compose.onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Row 0").assertIsDisplayed()
        compose.onNodeWithText("Close").assertIsDisplayed()
        repeat(10) { press(Key.DirectionDown) }
        compose.onNodeWithText("Row 59").assertIsDisplayed()
        compose.onNodeWithText("Row 0").assertIsNotDisplayed()
        repeat(10) { press(Key.DirectionUp) }
        compose.onNodeWithText("Row 0").assertIsDisplayed()
    }

    private fun open(choices: Int): MenuHost {
        val host = MenuHost()
        compose.setContent { MenuDialog(host) }
        host.show("A title long enough to take up two whole lines of the menu. ".repeat(4), List(choices) { MenuItem("Choice $it", null) {} })
        focusOn("Choice 0")
        return host
    }

    private fun focusOn(text: String) = compose.waitUntil("focus on $text", 5_000) {
        compose.onAllNodes(isFocused() and hasText(text)).fetchSemanticsNodes().isNotEmpty()
    }

    /** All of it, not just a part, with room left around the menu. */
    private fun assertWhole(text: String) {
        val node = compose.onNodeWithText(text).fetchSemanticsNode()
        assertEquals("$text is cut off", node.size.height.toFloat(), node.boundsInRoot.height, 0.5f)
        compose.onNodeWithText(text).assertHeightIsAtLeast(48.dp)
    }

    @Test @Config(qualifiers = TV) fun `a menu of up to fourteen shows every choice whole`() {
        val host = open(14)
        for (count in 1..14) {
            host.show("A title long enough to take up two whole lines of the menu. ".repeat(4), List(count) { MenuItem("Of $count: $it.", null) {} })
            focusOn("Of $count: 0.")
            for (index in 0 until count) assertWhole("Of $count: $index.")
        }
    }

    @Test @Config(qualifiers = TV) fun `Down goes through both columns, and Right across`() {
        open(11)
        for (index in 1..10) { press(Key.DirectionDown); focusOn("Choice $index") }
        press(Key.DirectionDown); focusOn("Choice 10")
        press(Key.DirectionLeft); focusOn("Choice 4")
        press(Key.DirectionDown); focusOn("Choice 5")
        // Nothing right beside the sixth: the last one.
        press(Key.DirectionRight); focusOn("Choice 10")
        for (index in 9 downTo 0) { press(Key.DirectionUp); focusOn("Choice $index") }
    }

    @Test @Config(qualifiers = TV) fun `a longer menu scrolls under its title`() {
        open(40)
        repeat(39) { press(Key.DirectionDown) }
        focusOn("Choice 39")
        assertWhole("Choice 39")
        compose.onNodeWithText("Choice 0").assertIsNotDisplayed()
        compose.onNodeWithText("A title", substring = true).assertIsDisplayed()
    }

    @Test fun `a song's file is told in full, and what isn't known is left out`() {
        val song = Track("lib:1", "Song", "Artist")
        assertEquals(emptyList<Pair<String, String>>(), fileDetails(song))
        assertEquals(
            listOf("File type" to "FLAC (lossless)", "Bitrate" to "1,012 kbps", "Sample rate" to "44.1 kHz", "Bit depth" to "16-bit", "File" to "01 Song.flac"),
            fileDetails(song.copy(format = "flac", bitrateKbps = 1012, sampleRateHz = 44_100, bitDepth = 16, fileName = "01 Song.flac")),
        )
    }
}
