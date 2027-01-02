package com.aurral.tv.ui.screens

import androidx.compose.ui.text.style.TextAlign
import com.aurral.tv.ui.components.TitleTop
import com.aurral.tv.ui.components.ScreenTitle
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Switch
import androidx.tv.material3.SwitchDefaults
import androidx.tv.material3.Text
import com.aurral.tv.BuildConfig
import com.aurral.tv.core.normalizeDiscoverLayout
import com.aurral.tv.data.ProblemLog
import com.aurral.tv.data.Updater
import com.aurral.tv.data.query
import com.aurral.tv.ui.AurralColors
import com.aurral.tv.ui.Icons
import com.aurral.tv.ui.LocalApp
import com.aurral.tv.ui.LocalMenu
import com.aurral.tv.ui.LocalNavigator
import com.aurral.tv.ui.LocalPlayer
import com.aurral.tv.ui.LocalSession
import com.aurral.tv.ui.components.MenuItem
import com.aurral.tv.ui.components.ScreenPadding
import com.aurral.tv.ui.components.SectionTitle
import com.aurral.tv.ui.components.rememberFocus
import com.aurral.tv.ui.nav.Route
import kotlinx.coroutines.launch

/** The list of settings pages, then About and signing out. */
@Composable
fun SettingsScreen() {
    val app = LocalApp.current
    val session = LocalSession.current
    val player = LocalPlayer.current
    val menu = LocalMenu.current
    val nav = LocalNavigator.current
    val user = session.user
    val scrobbling = if (user != null) query("settings/scrobbling", staleMs = 30_000) { it.scrobbleStatus() } else null
    val layout = query("discover-layout", staleMs = 5 * 60_000) { it.discoverLayout() }
    val settings by app.store.settings.collectAsState()

    SettingsList {
        item("title") { PageTitle("Settings") }
        item("account") {
            SettingRow(
                "Account",
                value = user?.username ?: "Sign-in is off",
                icon = Icons.Person,
                onClick = { nav.push(Route.SettingsPage(PAGE_ACCOUNT)) },
                focusKey = "settings:account",
                primary = true,
                opensPage = true,
            )
        }
        if (user != null) {
            item("listening") {
                val status = scrobbling?.data
                val linked = listOfNotNull(
                    "ListenBrainz".takeIf { status?.listenbrainz?.connected == true },
                    "Koito".takeIf { status?.koito?.connected == true },
                )
                SettingRow(
                    "Listening",
                    value = if (status == null) null else if (linked.isEmpty()) "Not connected" else "Scrobbling to ${linked.joinToString(" and ")}",
                    body = "ListenBrainz and Koito: scrobbling and listening history",
                    icon = Icons.Radio,
                    onClick = { nav.push(Route.SettingsPage(PAGE_LISTENING)) },
                    focusKey = "settings:listening",
                    opensPage = true,
                )
            }
        }
        item("playback") {
            SettingRow(
                "Playback",
                value = settings.streamFormat?.let { "${it.uppercase()} · ${settings.streamKbps} kbps" } ?: "Original quality",
                body = "Crossfade, quality, loudness levelling, autoplay",
                icon = Icons.Play,
                onClick = { nav.push(Route.SettingsPage(PAGE_PLAYBACK)) },
                focusKey = "settings:playback",
                opensPage = true,
            )
        }
        item("appearance") {
            val look by app.store.appearance.collectAsState()
            SettingRow(
                "Appearance",
                value = "${if (look.light) "Light" else "Dark"} · ${primaryColorName(look.accent, look.light)}",
                body = "Dark or light mode, the primary color and backgrounds",
                icon = Icons.Palette,
                onClick = { nav.push(Route.SettingsPage(PAGE_APPEARANCE)) },
                focusKey = "settings:appearance",
                opensPage = true,
            )
        }
        item("idle") {
            SettingRow(
                "Idle screen",
                value = idleSummary(settings.idleAfterSeconds),
                body = "When Now Playing dims, how much, and how far the cover drifts",
                icon = Icons.Moon,
                onClick = { nav.push(Route.SettingsPage(PAGE_IDLE)) },
                focusKey = "settings:idle",
                opensPage = true,
            )
        }
        item("home") {
            val shown = (layout.data ?: normalizeDiscoverLayout(null)).count { it.enabled && it.id in HOME_SECTIONS }
            SettingRow(
                "Home screen",
                value = "$shown of ${HOME_SECTIONS.size} rows",
                body = "Which of Aurral's Discover rows Home shows",
                icon = Icons.Home,
                onClick = { nav.push(Route.SettingsPage(PAGE_HOME)) },
                focusKey = "settings:home",
                opensPage = true,
            )
        }
        item("hidden") {
            val hidden by app.store.hiddenReleases.collectAsState()
            SettingRow(
                "Hidden albums",
                value = if (hidden.isEmpty()) "None" else "${hidden.size}",
                body = "Albums you took off an artist's page because they aren't theirs",
                icon = Icons.Album,
                onClick = {
                    if (hidden.isEmpty()) app.toaster.show("None yet. Hold OK on an album you don't have, on an artist's page, to hide it.")
                    else nav.push(Route.SettingsPage(PAGE_HIDDEN))
                },
                focusKey = "settings:hidden",
                opensPage = true,
            )
        }
        item("server") {
            SettingRow(
                "Server",
                value = session.serverUrl.removePrefix("http://").removePrefix("https://"),
                body = if (user?.isAdmin == true) "Scan the Library, proxy headers" else "Proxy headers",
                icon = Icons.Library,
                onClick = { nav.push(Route.SettingsPage(PAGE_SERVER)) },
                focusKey = "settings:server",
                opensPage = true,
            )
        }

        item("about-title") { SectionTitle("About") }
        item("version") {
            SettingRow(
                "Aurral TV ${BuildConfig.VERSION_NAME}",
                value = session.serverVersion?.let { "Server: Aurral $it" },
                body = "An unofficial client for Aurral. Hold OK on any song, album or artist for more options.",
                onClick = null,
                focusKey = "settings:version",
            )
        }
        item("updates") { UpdateRow() }
        item("problems") {
            val problems by app.problems.all.collectAsState()
            SettingRow(
                "Recent problems",
                value = problems.count { it.user == ProblemLog.ownerOf(session) }.let { if (it == 0) "None" else "$it" },
                body = "Songs that wouldn't play and lost connections, and why.",
                onClick = { nav.push(Route.SettingsPage(PAGE_PROBLEMS)) },
                focusKey = "settings:problems",
                opensPage = true,
            )
        }
        item("licences") {
            SettingRow(
                "Licences",
                body = "Aurral's logo and the open-source libraries this app is built with, and their licences.",
                onClick = { nav.push(Route.SettingsPage(PAGE_LICENCES)) },
                focusKey = "settings:licences",
                opensPage = true,
            )
        }
        item("switchuser") {
            val accounts by app.store.accounts.collectAsState()
            SettingRow(
                "Switch user",
                value = accounts.size.takeIf { it > 0 }?.let { if (it == 1) "1 other user" else "$it other users" },
                body = "Change to another person's Aurral account, on this server or another one. You stay signed in, so switching back needs no password.",
                icon = Icons.Person,
                onClick = switchUserMenu(),
                focusKey = "settings:switchuser",
            )
        }
        item("signout") {
            SettingRow(
                if (user == null) "Disconnect" else "Sign out",
                icon = Icons.Close,
                destructive = true,
                onClick = {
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
}

/** Checks GitHub for a newer Aurral TV, then downloads and installs it on request. */
@Composable
private fun UpdateRow() {
    val updater = LocalApp.current.updater
    val state by updater.state.collectAsState()
    val title: String
    var value: String? = null
    val body: String
    val onClick: (() -> Unit)?
    when (val s = state) {
        Updater.State.Idle -> {
            title = "Check for updates"
            body = "Looks for a newer version of Aurral TV on GitHub."
            onClick = updater::check
        }
        Updater.State.Checking -> {
            title = "Checking for updates…"
            body = "Asking GitHub for the latest version."
            onClick = null
        }
        is Updater.State.UpToDate -> {
            title = "Aurral TV is up to date"
            value = s.version
            body = "You have the latest version. Press to check again."
            onClick = updater::check
        }
        is Updater.State.Available -> {
            title = "Update to ${s.version}"
            value = "Install"
            body = "Downloads the new version from GitHub and opens Android's installer. You stay signed in."
            onClick = { updater.download(s) }
        }
        is Updater.State.Downloading -> {
            title = "Downloading ${s.version}…"
            value = "${s.percent}%"
            body = "The installer opens when the download finishes. Press to cancel."
            onClick = updater::cancel
        }
        is Updater.State.Ready -> {
            title = "Install ${s.version}"
            value = "Install"
            body = "If Android asked to allow installing apps, allow it, then press here again."
            onClick = { updater.install(s) }
        }
        is Updater.State.Failed -> {
            title = "Couldn't update"
            body = s.message
            onClick = updater::check
        }
    }
    SettingRow(title, "settings:updates", onClick = onClick ?: {}, value = value, body = body, icon = Icons.Download)
}

internal const val PAGE_ACCOUNT = "account"
internal const val PAGE_LISTENING = "listening"
internal const val PAGE_PLAYBACK = "playback"
internal const val PAGE_APPEARANCE = "appearance"
internal const val PAGE_IDLE = "idle"
internal const val PAGE_HOME = "home"
internal const val PAGE_SERVER = "server"
internal const val PAGE_PROBLEMS = "problems"
internal const val PAGE_HIDDEN = "hidden"
internal const val PAGE_LICENCES = "licences"

/** The Discover sections Home can show, with their names on the TV. */
internal val HOME_SECTIONS = linkedMapOf(
    "recentlyAdded" to "Recently added",
    "madeForYou" to "Made for you",
    "playlists" to "Playlists to explore",
    "recommended" to "Recommended for you",
    "globalTop" to "Popular now",
)

// ------------------------------------------------------------------ parts

@Composable
internal fun SettingsList(content: LazyListScope.() -> Unit) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = ScreenPadding, end = ScreenPadding, top = TitleTop, bottom = 64.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

@Composable
internal fun PageTitle(text: String, subtitle: String? = null) {
    Column(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        ScreenTitle(text)
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = AurralColors.Subtle, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun SettingsNote(text: String, warning: Boolean = false) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = if (warning) AurralColors.Warning else AurralColors.Tertiary,
        modifier = Modifier.widthIn(max = 900.dp).padding(start = 4.dp, top = 2.dp, bottom = 6.dp),
    )
}

/** One setting: a title with its value on the right, and a line saying what it does. */
@Composable
internal fun SettingRow(
    title: String,
    focusKey: String,
    onClick: (() -> Unit)?,
    value: String? = null,
    body: String? = null,
    icon: ImageVector? = null,
    primary: Boolean = false,
    enabled: Boolean = true,
    destructive: Boolean = false,
    opensPage: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
) {
    val shape = RoundedCornerShape(12.dp)
    Surface(
        onClick = onClick ?: {},
        enabled = enabled,
        modifier = Modifier.widthIn(max = 900.dp).fillMaxWidth().rememberFocus(focusKey, primary),
        shape = ClickableSurfaceDefaults.shape(shape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = AurralColors.Clear,
            contentColor = if (destructive) AurralColors.Error else AurralColors.Text,
            focusedContainerColor = AurralColors.Clear,
            focusedContentColor = if (destructive) AurralColors.Error else AurralColors.Text,
            disabledContainerColor = AurralColors.Clear,
            disabledContentColor = AurralColors.Tertiary,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.01f),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(2.dp, AurralColors.Brand), shape = shape)),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(icon, null, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(18.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!body.isNullOrBlank()) Text(body, style = MaterialTheme.typography.bodySmall, color = AurralColors.Subtle)
            }
            if (!value.isNullOrBlank()) {
                Spacer(Modifier.width(16.dp))
                Text(value, style = MaterialTheme.typography.bodyMedium, color = AurralColors.Subtle, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 360.dp))
            }
            if (trailing != null) {
                Spacer(Modifier.width(16.dp))
                trailing()
            }
            if (opensPage) {
                Spacer(Modifier.width(12.dp))
                Text("›", style = MaterialTheme.typography.titleLarge, color = AurralColors.Subtle)
            }
        }
    }
}

@Composable
internal fun SettingSwitch(title: String, body: String?, checked: Boolean, focusKey: String, enabled: Boolean = true, primary: Boolean = false, onChange: (Boolean) -> Unit) {
    SettingRow(title, focusKey, onClick = { onChange(!checked) }, body = body, enabled = enabled, primary = primary) {
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            colors = SwitchDefaults.colors(checkedTrackColor = AurralColors.Brand, checkedThumbColor = AurralColors.Background),
        )
    }
}

/** A setting with a few choices, picked from a menu. */
@Composable
internal fun <T> SettingChoice(
    title: String,
    body: String?,
    choices: List<Pair<T, String>>,
    selected: T,
    focusKey: String,
    enabled: Boolean = true,
    primary: Boolean = false,
    onSelect: (T) -> Unit,
) {
    val menu = LocalMenu.current
    SettingRow(
        title,
        focusKey,
        onClick = {
            menu.show(title, choices.map { (value, label) -> MenuItem(label, if (value == selected) Icons.Check else null) { onSelect(value) } })
        },
        value = choices.firstOrNull { it.first == selected }?.second,
        body = body,
        enabled = enabled,
        primary = primary,
    )
}
