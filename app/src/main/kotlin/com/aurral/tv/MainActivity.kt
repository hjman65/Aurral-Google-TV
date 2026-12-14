package com.aurral.tv

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableIntStateOf
import com.aurral.tv.playback.PlayerController
import com.aurral.tv.ui.AppRoot
import com.aurral.tv.ui.AurralTheme

class MainActivity : ComponentActivity() {
    private lateinit var player: PlayerController

    /** Goes up each time the now-playing notification or card opens the app. */
    private val nowPlayingRequests = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        player = PlayerController(this)
        val fromNowPlaying = intent.getBooleanExtra(EXTRA_NOW_PLAYING, false)
        if (savedInstanceState == null && fromNowPlaying) nowPlayingRequests.intValue += 1
        // Opening the app (not returning to what is playing) asks who is listening when several users are saved.
        if (savedInstanceState == null && !fromNowPlaying) {
            val store = aurralApp.store
            aurralApp.askWhoIsListening.value = store.session.value?.user != null && store.accounts.value.isNotEmpty()
        }
        setContent {
            AurralTheme {
                AppRoot(player = player, nowPlayingRequests = nowPlayingRequests.intValue)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(EXTRA_NOW_PLAYING, false)) nowPlayingRequests.intValue += 1
    }

    override fun onStart() {
        super.onStart()
        player.connect()
    }

    override fun onStop() {
        player.release()
        super.onStop()
    }

    companion object {
        const val EXTRA_NOW_PLAYING = "com.aurral.tv.NOW_PLAYING"
    }
}
