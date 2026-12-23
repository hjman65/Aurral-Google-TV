package com.aurral.tv

import com.aurral.tv.ui.AurralColors
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import android.app.SearchManager
import android.content.Intent
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableIntStateOf
import com.aurral.tv.playback.PlayerController
import com.aurral.tv.playback.voiceRequestOf
import com.aurral.tv.ui.AppRoot
import com.aurral.tv.ui.AurralTheme

class MainActivity : ComponentActivity() {
    private lateinit var player: PlayerController

    /** Goes up each time the now-playing notification or card opens the app. */
    private val nowPlayingRequests = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        player = PlayerController(this)
        if (savedInstanceState == null) hearRequest(intent)
        val fromNowPlaying = intent.getBooleanExtra(EXTRA_NOW_PLAYING, false)
        if (savedInstanceState == null && fromNowPlaying) nowPlayingRequests.intValue += 1
        // Opening the app (not returning to what is playing) asks who is listening when several users are saved.
        if (savedInstanceState == null && !fromNowPlaying) {
            val store = aurralApp.store
            aurralApp.askWhoIsListening.value = store.session.value != null && store.accounts.value.isNotEmpty()
        }
        // Before anything is drawn, so the app never opens in the wrong colors.
        AurralColors.use(aurralApp.store.appearance.value)
        setContent {
            val look by aurralApp.store.appearance.collectAsState()
            AurralTheme(look) {
                AppRoot(player = player, nowPlayingRequests = nowPlayingRequests.intValue)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        hearRequest(intent)
        if (intent.getBooleanExtra(EXTRA_NOW_PLAYING, false)) nowPlayingRequests.intValue += 1
    }

    /** "Play … on Aurral TV", as the Assistant passes it on. */
    private fun hearRequest(intent: Intent) {
        if (intent.action != MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH) return
        aurralApp.voiceRequest.value = voiceRequestOf(intent.getStringExtra(SearchManager.QUERY), intent.extras)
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
