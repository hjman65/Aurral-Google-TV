package com.aurral.tv.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.aurral.tv.data.IdleDrift
import com.aurral.tv.ui.AurralColors
import com.aurral.tv.ui.LocalApp
import com.aurral.tv.ui.LocalPlayer

private val waits = listOf(0 to "Never", 15 to "15 seconds", 30 to "30 seconds", 60 to "1 minute", 120 to "2 minutes", 300 to "5 minutes")

/** What the Idle screen row says it is set to. */
internal fun idleSummary(seconds: Int): String =
    if (seconds == 0) "Never" else "After ${waits.firstOrNull { it.first == seconds }?.second ?: "$seconds seconds"}"

/** When Now Playing goes idle, and how the idle screen looks, with a small one to show it. */
@Composable
internal fun IdlePage() {
    val store = LocalApp.current.store
    val settings by store.settings.collectAsState()
    val track = LocalPlayer.current.current

    SettingsList {
        item("title") { PageTitle("Idle screen", "Now Playing fades to just the cover and title when the remote is left alone. Any button brings the player back.") }
        item("preview") {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                val shape = RoundedCornerShape(8.dp)
                Box(Modifier.size(240.dp, 135.dp).border(BorderStroke(1.dp, AurralColors.Tertiary), shape).clip(shape)) {
                    // The real one at a quarter of its size, moving every few seconds rather than every minute.
                    val full = LocalDensity.current
                    CompositionLocalProvider(LocalDensity provides Density(full.density / 4, full.fontScale)) {
                        IdleContent(
                            track?.title ?: "Song title", track?.artist ?: "Artist", track?.artworkUrl,
                            settings.idleDrift, settings.idleBrightness, driftEveryMs = 3_000, driftMs = 2_000,
                        )
                    }
                }
            }
        }
        item("wait") {
            SettingChoice("Show it after", null, waits, settings.idleAfterSeconds, "idle:wait", primary = true) { seconds ->
                store.updateSettings { it.copy(idleAfterSeconds = seconds) }
            }
        }
        item("drift") {
            SettingChoice(
                "Drift",
                "How far the cover and title move, once a minute, so they don't mark the screen.",
                listOf(IdleDrift.OFF to "Off", IdleDrift.SMALL to "A little", IdleDrift.MEDIUM to "Medium", IdleDrift.LARGE to "A lot"),
                settings.idleDrift,
                "idle:drift",
            ) { drift -> store.updateSettings { it.copy(idleDrift = drift) } }
        }
        item("dim") {
            SettingChoice(
                "Dimness",
                null,
                listOf(100 to "Not dimmed", 80 to "Slightly dim", 60 to "Dim", 40 to "Dimmer", 20 to "Very dim"),
                settings.idleBrightness,
                "idle:dim",
            ) { brightness -> store.updateSettings { it.copy(idleBrightness = brightness) } }
        }
        if (settings.idleDrift == IdleDrift.OFF) {
            item("note") { SettingsNote("On an OLED TV, a picture that never moves can leave a mark over time. Some drift, or a dimmer screen, helps prevent it.", warning = true) }
        }
    }
}
