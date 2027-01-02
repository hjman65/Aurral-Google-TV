package com.aurral.tv.ui

import android.os.Looper
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.test.core.app.ApplicationProvider
import com.aurral.tv.AurralTvApp
import com.aurral.tv.core.Session
import com.aurral.tv.core.Track
import com.aurral.tv.core.User
import com.aurral.tv.data.Appearance
import com.aurral.tv.playback.MediaItems
import com.aurral.tv.playback.PlayerController
import com.aurral.tv.playback.items
import com.aurral.tv.ui.components.MenuHost
import com.aurral.tv.ui.screens.QueuePanel
import com.aurral.tv.ui.screens.QueuePlace
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** The queue beside Now Playing, worked with the remote's keys, on a real player that stays paused. */
@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
class QueuePanelTest {
    @get:Rule val compose = createComposeRule()

    private val app = ApplicationProvider.getApplicationContext<AurralTvApp>()
    private val player = ExoPlayer.Builder(app).build()
    private val session = MediaSession.Builder(app, player).setId("queue-${System.nanoTime()}").build()
    private val screen = PlayerController(app)
    private lateinit var controller: MediaController
    private var closed = 0

    @Before fun show() {
        app.signIn(Session("http://aurral.example", token = "t", user = User(1, "ana")))
        player.setMediaItems(
            listOf("One", "Two", "Three", "Four").map {
                MediaItems.build(Track(key = it, title = it, artist = "A", streamPath = "/library/stream/1/$it"), app.api.value, MediaItems.options(app))
            },
        )
        val connecting = MediaController.Builder(app, session.token).buildAsync()
        while (!connecting.isDone) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(5) }
        controller = connecting.get()
        screen.follow(controller)
        var entering by mutableStateOf(true)
        val api = app.api.value!!
        val menu = MenuHost()
        val play = FocusRequester()
        val place = QueuePlace()
        compose.setContent {
            CompositionLocalProvider(LocalApp provides app, LocalPlayer provides screen, LocalMenu provides menu, LocalApi provides api) {
                AurralTheme(Appearance()) {
                    Box(Modifier.size(440.dp, 500.dp)) {
                        QueuePanel(play, place, entering, { entering = false }, onClear = {}, onClose = { closed += 1 })
                    }
                }
            }
        }
        waitForFocus("One")
    }

    @After fun release() {
        controller.release()
        session.release()
        player.release()
    }

    private fun focused() = compose.onAllNodes(isFocused()).fetchSemanticsNodes().lastOrNull()
        ?.config?.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }

    private fun waitForFocus(title: String) = compose.waitUntil("focus on $title", 10_000) { focused()?.contains(title) == true }

    private fun press(key: Key) {
        compose.onAllNodes(isFocused()).onLast().performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    private fun order() = player.items().map { MediaItems.track(it)!!.title }

    @Test fun `the button beside a song moves it with Up and Down until OK`() {
        press(Key.DirectionDown)
        waitForFocus("Two")
        press(Key.DirectionRight)
        press(Key.DirectionRight)
        press(Key.DirectionCenter)
        waitForFocus("Two")
        press(Key.DirectionDown)
        compose.waitUntil("it has moved", 10_000) { order() == listOf("One", "Three", "Two", "Four") }
        waitForFocus("Two")
        press(Key.DirectionDown)
        compose.waitUntil("and again", 10_000) { order() == listOf("One", "Three", "Four", "Two") }
        press(Key.DirectionCenter)
        press(Key.DirectionUp)
        waitForFocus("Four")
        assertEquals(listOf("One", "Three", "Four", "Two"), order())
        assertEquals(0, closed)
    }

    @Test fun `the button nearest a song still closes the queue`() {
        press(Key.DirectionDown)
        waitForFocus("Two")
        press(Key.DirectionRight)
        press(Key.DirectionCenter)
        assertEquals(1, closed)
    }
}
