package com.aurral.tv.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Switch
import androidx.tv.material3.SwitchDefaults
import androidx.tv.material3.Text
import com.aurral.tv.BuildConfig
import com.aurral.tv.ui.AurralColors
import com.aurral.tv.ui.Icons
import com.aurral.tv.ui.LocalApp
import com.aurral.tv.ui.LocalMenu
import com.aurral.tv.ui.LocalPlayer
import com.aurral.tv.ui.LocalSession
import com.aurral.tv.ui.components.ActionButton
import com.aurral.tv.ui.components.MenuItem
import com.aurral.tv.ui.components.ScreenPadding
import com.aurral.tv.ui.components.SectionTitle
import com.aurral.tv.ui.components.rememberFocus
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen() {
    val app = LocalApp.current
    val session = LocalSession.current
    val player = LocalPlayer.current
    val menu = LocalMenu.current
    val autoplay by app.store.autoplay.collectAsState()
    val user = session.user

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = ScreenPadding, end = ScreenPadding, top = 28.dp, bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item("title") { Text("Settings", style = MaterialTheme.typography.headlineMedium) }

        item("playback") { SectionTitle("Playback") }
        item("autoplay") {
            SettingRow(
                title = "Autoplay",
                body = "When the queue ends, keep playing similar music from your Library.",
                onClick = { app.store.setAutoplay(!autoplay) },
                focusKey = "settings:autoplay",
                primary = true,
            ) {
                Switch(
                    checked = autoplay,
                    onCheckedChange = null,
                    colors = SwitchDefaults.colors(checkedTrackColor = AurralColors.Brand, checkedThumbColor = AurralColors.Background),
                )
            }
        }

        item("account") { SectionTitle("Account") }
        item("server") {
            SettingRow(
                title = session.serverUrl,
                body = listOfNotNull(
                    session.serverVersion?.let { "Aurral $it" },
                    when {
                        user == null -> "Sign-in is off on this server"
                        else -> "Signed in as ${user.username}" + if (user.isAdmin) " (admin)" else ""
                    },
                ).joinToString(" · "),
                onClick = null,
                focusKey = "settings:server",
            )
        }
        item("signout") {
            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                ActionButton(
                    if (user == null) "Disconnect" else "Sign out",
                    Icons.Close,
                    {
                        menu.show(
                            if (user == null) "Disconnect from ${session.serverUrl}?" else "Sign out of ${session.serverUrl}?",
                            listOf(
                                MenuItem(if (user == null) "Disconnect" else "Sign out", Icons.Close) {
                                    player.stop()
                                    app.scope.launch { app.signOut() }
                                },
                                MenuItem("Cancel", null) {},
                            ),
                        )
                    },
                    focusKey = "settings:signout",
                )
            }
        }

        item("about") { SectionTitle("About") }
        item("version") {
            SettingRow(
                title = "Aurral for Google TV ${BuildConfig.VERSION_NAME}",
                body = "An unofficial client for Aurral, the self-hosted music server. " +
                    "Requests, flows and playlists are set up in Aurral's web app; this app plays them.",
                onClick = null,
                focusKey = "settings:version",
            )
        }
        item("remote") {
            SettingRow(
                title = "Remote tips",
                body = "Hold OK on any song, album or artist for more options. " +
                    "On Now Playing, select the progress bar, then press left or right to skip 10 seconds.",
                onClick = null,
                focusKey = "settings:tips",
            )
        }
    }
}

@Composable
private fun SettingRow(
    title: String,
    body: String?,
    onClick: (() -> Unit)?,
    focusKey: String,
    primary: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
) {
    val shape = RoundedCornerShape(12.dp)
    Surface(
        onClick = onClick ?: {},
        modifier = Modifier.widthIn(max = 900.dp).fillMaxWidth().rememberFocus(focusKey, primary),
        shape = ClickableSurfaceDefaults.shape(shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = AurralColors.Surface,
            contentColor = AurralColors.Text,
            focusedContainerColor = AurralColors.SurfaceHigh,
            focusedContentColor = AurralColors.Text,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.01f),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(2.dp, AurralColors.Brand), shape = shape)),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (!body.isNullOrBlank()) Text(body, style = MaterialTheme.typography.bodySmall, color = AurralColors.Subtle)
            }
            if (trailing != null) {
                Spacer(Modifier.padding(start = 16.dp))
                trailing()
            }
        }
    }
}
