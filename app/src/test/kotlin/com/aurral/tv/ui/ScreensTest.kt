package com.aurral.tv.ui

import android.content.ComponentName
import android.content.pm.PackageManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.aurral.tv.AurralTvApp
import com.aurral.tv.MainActivity
import com.aurral.tv.core.HeldPlay
import com.aurral.tv.core.Session
import com.aurral.tv.core.Track
import com.aurral.tv.playback.PlaybackService
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.util.concurrent.CountDownLatch

/** The whole app against a pretend server, worked with the remote's keys as on a TV. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
class ScreensTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val server = PretendAurral()
    private val app = ApplicationProvider.getApplicationContext<AurralTvApp>()
    private var ana = server.session("ana", 1)
    private val ben = server.session("ben", 2)
    private var scenario: ActivityScenario<MainActivity>? = null

    /** Lists scroll by Android TV's rule only on a device that says it is one. */
    @Before fun asTv() = shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_LEANBACK, true)

    /** Robolectric can't run the playback service, so these tests cover everything but the player. */
    @Before fun withoutPlayer() {
        shadowOf(app).declareComponentUnbindable(ComponentName(app, PlaybackService::class.java))
    }

    @After fun close() {
        scenario?.close()
        server.close()
    }

    private fun open(user: Session? = ana, others: List<Session> = emptyList()) {
        user?.let(app::signIn)
        app.store.saveAccounts(others)
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    /** What the item with focus says, or the title right under it, as a cover has. Null when nothing has focus. */
    private fun focused(): String? {
        val item = compose.onAllNodes(isFocused()).fetchSemanticsNodes().lastOrNull() ?: return null
        item.text()?.let { return it }
        val cover = item.boundsInRoot
        return compose.onAllNodes(hasText("", substring = true)).fetchSemanticsNodes()
            .filter { it.boundsInRoot.center.x in cover.left..cover.right && it.boundsInRoot.top >= cover.bottom - 20 }
            .minByOrNull { it.boundsInRoot.top }?.text()
    }

    private fun SemanticsNode.text() = config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }

    private fun waitForFocus(text: String) = try {
        compose.waitUntil(10_000) { focused()?.contains(text) == true }
    } catch (e: Throwable) {
        throw AssertionError("Expected focus on \"$text\", but it is on \"${focused()}\"", e)
    }

    private fun waitForText(text: String) = compose.waitUntil("\"$text\" on screen", 10_000) {
        compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun press(key: Key, times: Int = 1) = repeat(times) {
        compose.onAllNodes(isFocused()).onLast().performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    private fun back() {
        scenario!!.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    @Test fun `Home starts on the saved queue`() {
        open()
        waitForFocus("Pick up where you left off")
    }

    @Test fun `a saved queue that loads slowly still takes focus, not the side menu`() {
        server.queueGate = CountDownLatch(1)
        open()
        waitForFocus("Your Radio")
        server.queueGate.countDown()
        waitForFocus("Pick up where you left off")
    }

    @Test fun `a slow saved queue leaves focus where the listener moved it`() {
        server.queueGate = CountDownLatch(1)
        open()
        waitForFocus("Your Radio")
        press(Key.DirectionRight)
        waitForFocus("Shuffle your Library")
        server.queueGate.countDown()
        waitForText("Pick up where you left off")
        compose.waitForIdle()
        assertTrue(focused(), focused()!!.contains("Shuffle your Library"))
    }

    @Test fun `Back returns to the album that was opened`() {
        open()
        waitForFocus("Pick up where you left off")
        waitForText("Album 1")
        press(Key.DirectionDown)
        waitForFocus("Album 1")
        press(Key.DirectionRight, times = 2)
        waitForFocus("Album 3")
        press(Key.DirectionCenter)
        compose.waitUntil(10_000) { focused()?.contains("Album 3") != true }
        back()
        waitForFocus("Album 3")
    }

    /** Opens the Library on [tab], with focus on its tab. */
    private fun openLibrary(tab: String, steps: Int) {
        open()
        waitForFocus("Pick up where you left off")
        press(Key.DirectionLeft)
        waitForFocus("Home")
        press(Key.DirectionDown)
        waitForFocus("Library")
        press(Key.DirectionCenter)
        waitForFocus("Albums")
        press(Key.DirectionRight, times = steps)
        waitForFocus(tab)
    }

    /** Try again on the tab [steps] along, failing twice and then working: focus comes back to it, and then goes to [thenOn]. */
    private fun tryAgain(steps: Int, thenShows: String, thenOn: String) {
        // Playlists shows only to accounts allowed to open them.
        server.role = "admin"
        ana = server.session("ana", 1)
        openLibrary("Albums", steps = 0)
        waitForText("Album 1")
        server.broken = true
        press(Key.DirectionRight, times = steps)
        waitForText("Try again")
        for (key in listOf(Key.DirectionDown, Key.DirectionDown)) if (focused() != "Try again") press(key)
        waitForFocus("Try again")
        repeat(2) {
            val asked = server.requests.size
            press(Key.DirectionCenter)
            compose.waitUntil(10_000) { server.requests.size > asked }
            // Until the answer has shown: the button goes while it loads.
            Thread.sleep(300)
            compose.waitForIdle()
            waitForFocus("Try again")
        }
        server.broken = false
        press(Key.DirectionCenter)
        waitForText(thenShows)
        waitForFocus(thenOn)
    }

    @Test fun `trying Artists again keeps focus off the side menu`() = tryAgain(steps = 1, thenShows = "Artist 1", thenOn = "Artist 1")

    @Test fun `trying Playlists again keeps focus off the side menu`() = tryAgain(steps = 3, thenShows = "New playlist", thenOn = "New playlist")

    @Test fun `trying Genres again keeps focus off the side menu`() = tryAgain(steps = 4, thenShows = "Rock", thenOn = "Rock")

    @Test fun `a page that loads by itself leaves focus in the side menu`() {
        openLibrary("Albums", steps = 0)
        server.broken = true
        press(Key.DirectionRight, times = 4)
        waitForFocus("Genres")
        waitForText("Try again")
        for (key in listOf(Key.DirectionDown, Key.DirectionDown)) if (focused() != "Try again") press(key)
        waitForFocus("Try again")
        press(Key.DirectionLeft)
        waitForFocus("Library")
        server.broken = false
        compose.runOnUiThread { app.libraryChanges.value += 1 }
        waitForText("Rock")
        compose.waitForIdle()
        waitForFocus("Library")
    }

    /** Whether the Library's title and tabs show, rather than being folded away. */
    private fun headerShows() = compose.onAllNodes(hasText("Genres")).fetchSemanticsNodes().any { it.boundsInRoot.height > 1f }

    @Test fun `the Library's header comes back on the song where it folded`() {
        openLibrary("Songs", steps = 2)
        waitForText("Song 1")
        press(Key.DirectionDown, times = 2)
        waitForFocus("Song 1")
        assertTrue(headerShows())
        for (song in 2..3) {
            press(Key.DirectionDown)
            waitForFocus("Song $song")
            assertTrue("there on song $song", headerShows())
        }
        for (song in 4..6) {
            press(Key.DirectionDown)
            waitForFocus("Song $song")
            assertFalse("folded on song $song", headerShows())
        }
        press(Key.DirectionUp)
        waitForFocus("Song 5")
        assertFalse("still folded on song 5", headerShows())
        for (song in 4 downTo 1) {
            press(Key.DirectionUp)
            waitForFocus("Song $song")
            assertTrue("back on song $song", headerShows())
            // The list is at its top, as before it folded.
            assertTrue(compose.onAllNodes(hasText("40 songs")).fetchSemanticsNodes().any { it.boundsInRoot.height > 1f })
        }
        press(Key.DirectionUp)
        waitForFocus("All songs")
    }

    @Test fun `the Library's header comes back on the row of covers where it folded`() {
        openLibrary("Artists", steps = 1)
        waitForText("Artist 1")
        press(Key.DirectionDown, times = 2)
        waitForFocus("Artist 2")
        assertTrue(headerShows())
        press(Key.DirectionDown)
        assertFalse("folds on the second row", headerShows())
        press(Key.DirectionDown)
        assertFalse(headerShows())
        press(Key.DirectionUp)
        assertTrue("back on the second row", headerShows())
        press(Key.DirectionRight)
        assertTrue("along the row", headerShows())
        press(Key.DirectionDown)
        assertFalse("folds again", headerShows())
    }

    @Test fun `a song goes straight to its place as the header folds`() {
        openLibrary("Songs", steps = 2)
        waitForText("Song 1")
        press(Key.DirectionDown, times = 2)
        waitForFocus("Song 1")
        var tops = emptyList<Float>()
        compose.mainClock.autoAdvance = false
        for (step in 1..10) {
            compose.onAllNodes(isFocused()).onLast().performKeyInput { pressKey(Key.DirectionDown) }
            tops = List(90) {
                compose.mainClock.advanceTimeByFrame()
                compose.onAllNodes(isFocused()).fetchSemanticsNodes().last().boundsInRoot.top
            }
            if (!headerShows()) break
        }
        compose.mainClock.autoAdvance = true
        assertFalse(headerShows())
        assertTrue("went to ${tops.min()} and back to ${tops.last()}", tops.last() - tops.min() < 3f)
    }

    /** The number of the album in focus, counted from the first in the Library. */
    private fun albumInFocus() = Regex("album (\\d+)").find(focused().orEmpty())?.groupValues?.get(1)?.toInt()

    @Test fun `a letter far down a large Library is there at once, and the albums before it too`() {
        server.albums = 4_000
        openLibrary("Albums", steps = 0)
        waitForText(server.albumTitle(0))
        press(Key.DirectionDown, times = 2)
        compose.waitUntil(10_000) { albumInFocus() != null }
        press(Key.DirectionRight, times = 12)
        val asked = server.requests.size
        // The strip starts on A, the letter the list is at.
        press(Key.DirectionDown, times = 'N' - 'A')
        press(Key.DirectionCenter)
        waitForFocus(server.albumTitle(2_000))
        assertTrue("${server.requests.size - asked} requests", server.requests.size - asked < 40)
        assertFalse(headerShows())

        press(Key.DirectionDown)
        val row = albumInFocus()!! - 2_000
        press(Key.DirectionUp)
        // Past where the first pages read began, row by row and without leaving the list.
        for (up in 1..60) {
            press(Key.DirectionUp)
            compose.waitUntil("row $up above the letter, not ${focused()}", 10_000) { albumInFocus() == 2_000 - up * row }
        }
        assertFalse(headerShows())
    }

    /** Presses [key] with only [frames] drawn between presses, as when it is held on a busy TV. */
    private fun hold(key: Key, times: Int, frames: Int) {
        compose.mainClock.autoAdvance = false
        repeat(times) {
            compose.onRoot().performKeyInput { keyDown(key); keyUp(key) }
            repeat(frames) { compose.mainClock.advanceTimeByFrame() }
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
    }

    @Test fun `holding Down or Up keeps to the column, a row for each press`() {
        server.albums = 4_000
        openLibrary("Albums", steps = 0)
        waitForText(server.albumTitle(0))
        press(Key.DirectionDown, times = 2)
        compose.waitUntil(10_000) { albumInFocus() != null }
        press(Key.DirectionLeft)
        val left = albumInFocus()!!
        press(Key.DirectionRight)
        assertEquals("in the second column", 1, albumInFocus()!! - left)
        press(Key.DirectionDown)
        val row = albumInFocus()!! - 1
        press(Key.DirectionUp)
        var at = 1
        for (frames in listOf(3, 1, 0, 2, 0, 1)) {
            hold(Key.DirectionDown, times = 8, frames)
            at += 8 * row
            compose.waitUntil("album $at with $frames frames a press, not ${focused()}", 10_000) { albumInFocus() == at }
            // The rows after are read in by then, however fast this computer is.
            Thread.sleep(150)
        }
        for (frames in listOf(3, 1, 0, 2, 0, 1)) {
            hold(Key.DirectionUp, times = 7, frames)
            at -= 7 * row
            compose.waitUntil("album $at with $frames frames a press, not ${focused()}", 10_000) { albumInFocus() == at }
        }
    }

    @Test fun `letters are found on a slow server, one after another`() {
        server.albums = 4_000
        server.slowMs = 120
        openLibrary("Albums", steps = 0)
        waitForText(server.albumTitle(0))
        press(Key.DirectionDown, times = 2)
        var at = 'A'
        // To W with the pages after A still coming, and on before those around W are all here.
        for (letter in listOf('W', 'G', 'K', 'Z', 'B')) {
            press(Key.DirectionRight, times = 5)
            press(if (letter > at) Key.DirectionDown else Key.DirectionUp, times = kotlin.math.abs(letter - at))
            press(Key.DirectionCenter)
            compose.waitUntil("an album under $letter, not ${focused()}", 10_000) { focused()?.startsWith("$letter album") == true }
            at = letter
        }
    }

    /** Holds OK on what has focus, for its menu. */
    private fun longPress() {
        compose.onAllNodes(isFocused()).onLast().performKeyInput { keyDown(Key.DirectionCenter); advanceEventTime(1_200); keyUp(Key.DirectionCenter) }
        compose.waitForIdle()
    }

    /** From an item's menu to the question about deleting it. */
    private fun askToDelete() {
        longPress()
        waitForText("Delete from server")
        // The menu shows a moment before its first choice has focus.
        compose.waitUntil("the menu to have focus, not ${focused()}", 10_000) { focused() in setOf("Play", "Play next") }
        for (row in 1..15) if (focused() != "Delete from server") press(Key.DirectionDown)
        press(Key.DirectionCenter)
        waitForFocus("Keep it")
    }

    private fun delete(kind: String) {
        askToDelete()
        press(Key.DirectionDown)
        waitForFocus("Delete $kind")
        press(Key.DirectionCenter)
    }

    private fun openLibraryAsAdmin(tab: String, steps: Int) {
        server.role = "admin"
        ana = server.session("ana", 1)
        openLibrary(tab, steps)
    }

    @Test fun `deleting an album asks first, and focus goes to the one beside it`() {
        openLibraryAsAdmin("Albums", steps = 0)
        waitForText("Album 1")
        press(Key.DirectionDown, times = 2)
        waitForFocus("Album 2")
        askToDelete()
        press(Key.DirectionCenter)
        waitForFocus("Album 2")
        assertEquals("kept", emptyList<String>(), server.deleted)

        delete("album")
        waitForFocus("Album 3")
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("Album 2")).fetchSemanticsNodes().isEmpty() }
        waitForFocus("Album 3")
        assertEquals(listOf("albums/2"), server.deleted)
    }

    @Test fun `deleted songs leave the Library, and focus stays among the rest`() {
        openLibraryAsAdmin("Songs", steps = 2)
        waitForText("Song 1")
        press(Key.DirectionDown, times = 3)
        val song = focused()!!
        val number = Regex("Song (\\d+)").find(song)!!.groupValues[1]
        delete("song")
        compose.waitUntil(10_000) { "tracks/$number" in server.deleted }
        compose.waitUntil("another song, not ${focused()}", 10_000) { focused()?.let { it.contains("Song") && it != song } == true }
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("Song $number")).fetchSemanticsNodes().isEmpty() }
        assertTrue(focused(), focused()!!.contains("Song"))
    }

    @Test fun `deleting songs on an album keeps focus on the album's page`() {
        openLibraryAsAdmin("Albums", steps = 0)
        waitForText("Album 1")
        press(Key.DirectionDown, times = 2)
        press(Key.DirectionCenter)
        waitForFocus("Play")
        waitForText("Song 3")
        press(Key.DirectionDown, times = 3)
        waitForFocus("Song 3")
        delete("song")
        waitForFocus("Song 2")
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("Song 3")).fetchSemanticsNodes().isEmpty() }
        waitForFocus("Song 2")
        // The first, with only the buttons above it.
        press(Key.DirectionUp)
        waitForFocus("Song 1")
        delete("song")
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("Song 1")).fetchSemanticsNodes().isEmpty() }
        waitForFocus("Play")
        assertEquals(listOf("tracks/3", "tracks/1"), server.deleted)
    }

    @Test fun `a delete the server refuses says why and changes nothing`() {
        server.refuseDelete = true
        openLibraryAsAdmin("Albums", steps = 0)
        waitForText("Album 1")
        press(Key.DirectionDown, times = 2)
        waitForFocus("Album 2")
        delete("album")
        waitForText("This file is in a read-only folder.")
        waitForFocus("Album 2")
    }

    @Test fun `an account that may not delete isn't offered it`() {
        openLibrary("Albums", steps = 0)
        waitForText("Album 1")
        press(Key.DirectionDown, times = 2)
        waitForFocus("Album 2")
        longPress()
        waitForText("Add to queue")
        assertTrue(compose.onAllNodes(hasText("Delete from server")).fetchSemanticsNodes().isEmpty())
    }

    /** Picks [letter] with none under it, and gives the message that shows. */
    private fun jumpToMissing(letter: Char, message: String, landsOn: String) {
        server.albums = 4_000
        server.missing = letter
        openLibrary("Albums", steps = 0)
        waitForText(server.albumTitle(0))
        press(Key.DirectionDown, times = 2)
        press(Key.DirectionRight, times = 12)
        press(if (letter == '#') Key.DirectionUp else Key.DirectionDown, times = if (letter == '#') 1 else letter - 'A')
        press(Key.DirectionCenter)
        waitForText(message)
        waitForFocus(landsOn)
    }

    @Test fun `a letter with no albums says so and goes to the next`() = jumpToMissing('W', "No albums under W", "X album 3385")

    @Test fun `a last letter with no albums says so and goes to the end`() = jumpToMissing('Z', "No albums under Z", "Y album 3999")

    @Test fun `no albums before A says so and goes to the first`() = jumpToMissing('#', "No albums start with a number or symbol", "A album 0000")

    @Test fun `a letter with albums says nothing`() {
        server.albums = 4_000
        openLibrary("Albums", steps = 0)
        waitForText(server.albumTitle(0))
        press(Key.DirectionDown, times = 2)
        press(Key.DirectionRight, times = 12)
        press(Key.DirectionDown, times = 'W' - 'A')
        press(Key.DirectionCenter)
        waitForFocus("W album 3385")
        assertEquals(null, app.toaster.message)
    }

    @Test fun `OK held on a letter until the jump is done doesn't open the album`() {
        server.albums = 4_000
        openLibrary("Albums", steps = 0)
        waitForText(server.albumTitle(0))
        press(Key.DirectionDown, times = 2)
        press(Key.DirectionRight, times = 12)
        press(Key.DirectionDown, times = 'N' - 'A')
        compose.onAllNodes(isFocused()).onLast().performKeyInput { keyDown(Key.DirectionCenter) }
        waitForText(server.albumTitle(2_000))
        compose.waitForIdle()
        compose.onAllNodes(isFocused()).onLast().performKeyInput { keyUp(Key.DirectionCenter) }
        waitForFocus(server.albumTitle(2_000))
        compose.waitForIdle()
        Thread.sleep(300)
        waitForFocus(server.albumTitle(2_000))
    }

    @Test fun `the Library opens at its top again after a letter`() {
        server.albums = 4_000
        openLibrary("Albums", steps = 0)
        waitForText(server.albumTitle(0))
        press(Key.DirectionDown, times = 2)
        press(Key.DirectionRight, times = 12)
        press(Key.DirectionDown, times = 'Z' - 'A')
        press(Key.DirectionCenter)
        compose.waitUntil(10_000) { focused()?.startsWith("Z album") == true }
        // An album and back comes back to it.
        val album = focused()!!
        press(Key.DirectionCenter)
        compose.waitUntil(10_000) { focused() != album }
        back()
        waitForFocus(album.take("Z album 0000".length))
        // Up from the strip's top goes to the sort button and the tab above it; coming back to Albums starts over.
        press(Key.DirectionRight, times = 12)
        press(Key.DirectionUp, times = 28)
        waitForFocus("Genres")
        for (tab in 1..6) if (focused() != "Albums") press(Key.DirectionLeft)
        waitForFocus("Albums")
        waitForText(server.albumTitle(0))
    }

    @Test fun `a mistyped address is explained`() {
        open(user = null)
        waitForText("Connect to your server")
        for (typed in listOf("nas:30o1", "192.168.1.20:99999")) {
            compose.onNode(hasSetTextAction()).performTextReplacement(typed)
            compose.onNode(hasSetTextAction()).performKeyInput { pressKey(Key.Enter) }
            waitForText("doesn't look right")
        }
    }

    @Test fun `opening with several users asks who is listening`() {
        open(others = listOf(ben))
        waitForText("Who's listening?")
        waitForFocusOnFirstPerson()
        press(Key.DirectionCenter)
        waitForFocus("Pick up where you left off")
        assertEquals(ana.user, app.store.session.value?.user)
    }

    private fun chooseAna() {
        open(others = listOf(ben))
        waitForText("Who's listening?")
        waitForFocusOnFirstPerson()
        compose.onAllNodes(isFocused()).onLast().performKeyInput { pressKey(Key.DirectionCenter) }
    }

    /** A press before anything has focus, as on a slow first start. */
    private fun pressEarly(key: Key) {
        waitForText("Album 1")
        assertEquals(null, focused())
        compose.onNode(isRoot()).performKeyInput { pressKey(key) }
        compose.mainClock.advanceTimeByFrame()
    }

    @Test fun `a press before Home has focus doesn't keep the saved queue from it`() {
        server.queueGate = CountDownLatch(1)
        chooseAna()
        pressEarly(Key.DirectionLeft)
        server.queueGate.countDown()
        waitForFocus("Pick up where you left off")
    }

    @Test fun `coming back from the menu lands on a saved queue that arrived meanwhile`() {
        server.queueGate = CountDownLatch(1)
        chooseAna()
        pressEarly(Key.DirectionLeft)
        waitForFocus("Your Radio")
        press(Key.DirectionLeft)
        waitForFocus("Home")
        server.queueGate.countDown()
        waitForText("Pick up where you left off")
        waitForFocus("Home")
        press(Key.DirectionRight)
        waitForFocus("Pick up where you left off")
    }

    @Test fun `an album just played goes to the front of Recently played`() {
        open()
        waitForFocus("Pick up where you left off")
        waitForText("Album 1")
        val song = Track("lib:9", "Song", "Artist 6", streamPath = "/library/stream/6/9")
        app.recordPlay(HeldPlay(song, System.currentTimeMillis(), server.url, 1))
        // In Recently added it stays last.
        fun left(title: String) = compose.onAllNodes(hasText(title)).fetchSemanticsNodes().map { it.boundsInRoot }.filter { it.width > 0 }.minOfOrNull { it.left }
        compose.waitUntil("Album 6 first in a row", 10_000) { left("Album 6")?.let { it <= (left("Album 1") ?: 0f) } == true }
        press(Key.DirectionDown)
        waitForFocus("Album 6")
    }

    private fun waitForFocusOnFirstPerson() = compose.waitUntil(10_000) {
        compose.onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty()
    }

    @Test fun `a user can be removed from the TV, and Cancel comes first`() {
        open()
        waitForFocus("Pick up where you left off")
        app.store.saveAccounts(listOf(ben))

        fun chooseBen() {
            press(Key.DirectionLeft)
            waitForFocus("Home")
            press(Key.DirectionDown, times = 5)
            waitForFocus("Switch user")
            press(Key.DirectionCenter)
            waitForFocus("ben")
            press(Key.DirectionDown, times = 3)
            waitForFocus("Remove a user")
            press(Key.DirectionCenter)
            waitForFocus("ben")
            press(Key.DirectionCenter)
            waitForText("Remove ben and their settings from this TV?")
            waitForFocus("Cancel")
        }
        chooseBen()
        press(Key.DirectionCenter)
        assertEquals(listOf(ben), app.store.accounts.value)

        waitForFocus("Switch user")
        press(Key.DirectionRight)
        waitForFocus("Pick up where you left off")
        chooseBen()
        press(Key.DirectionDown)
        waitForFocus("Remove ben")
        press(Key.DirectionCenter)
        compose.waitUntil(10_000) { app.store.accounts.value.isEmpty() }
        // Their session ends on the server; the one signed in here goes on.
        compose.waitUntil(10_000) { server.requests.any { it == "POST /auth/logout" to "token-ben" } }
        assertFalse(server.requests.any { it == "POST /auth/logout" to "token-ana" })
        assertEquals(ana.token, app.store.session.value?.token)
    }
}
