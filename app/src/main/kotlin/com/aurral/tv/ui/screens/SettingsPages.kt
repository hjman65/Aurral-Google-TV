package com.aurral.tv.ui.screens

import com.aurral.tv.core.NewSongs
import androidx.tv.material3.Text
import androidx.tv.material3.MaterialTheme
import com.aurral.tv.ui.AurralColors
import com.aurral.tv.ui.components.rememberFocus
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.aurral.tv.core.ApiException
import com.aurral.tv.core.isSendableHeader
import com.aurral.tv.core.DiscoverLayoutEntry
import com.aurral.tv.core.ScrobbleConnection
import com.aurral.tv.data.friendly
import com.aurral.tv.data.query
import com.aurral.tv.playback.MediaItems
import com.aurral.tv.ui.Icons
import com.aurral.tv.ui.LocalApi
import com.aurral.tv.ui.LocalApp
import com.aurral.tv.ui.LocalMenu
import com.aurral.tv.ui.LocalSession
import com.aurral.tv.ui.components.ActionButton
import com.aurral.tv.ui.components.EmptyView
import com.aurral.tv.ui.components.MenuItem
import com.aurral.tv.ui.components.SectionTitle
import com.aurral.tv.ui.components.TextInput
import com.aurral.tv.ui.nav.Route
import com.aurral.tv.ui.rememberActions
import kotlinx.coroutines.launch

@Composable
fun SettingsPageScreen(route: Route.SettingsPage) {
    when (route.page) {
        PAGE_ACCOUNT -> AccountPage()
        PAGE_LISTENING -> ListeningPage()
        PAGE_PLAYBACK -> PlaybackPage()
        PAGE_APPEARANCE -> AppearancePage()
        PAGE_IDLE -> IdlePage()
        PAGE_HOME -> HomeRowsPage()
        PAGE_SERVER -> ServerPage()
        PAGE_PROBLEMS -> ProblemsPage()
        PAGE_HIDDEN -> HiddenPage()
        PAGE_LICENCES -> LicencesPage()
        else -> EmptyView("This setting isn't in this version of the app")
    }
}

private val FieldWidth = Modifier.widthIn(max = 900.dp).fillMaxWidth()

// ------------------------------------------------------------------ account

@Composable
private fun AccountPage() {
    val session = LocalSession.current
    val api = LocalApi.current
    val actions = rememberActions()
    val user = session.user
    var current by remember { mutableStateOf("") }
    var next by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }

    fun change() {
        problem = when {
            current.isEmpty() || next.isEmpty() -> "Enter your current password and a new one."
            next != confirm -> "The new passwords don't match."
            next == current -> "The new password is the same as the current one."
            else -> null
        }
        if (problem != null || busy) return
        busy = true
        actions.launch("Couldn't change the password.") {
            try {
                api.changePassword(current, next)
                current = ""
                next = ""
                confirm = ""
                actions.toast("Password changed")
            } catch (e: ApiException) {
                problem = if (e.status == 401 || e.code == "reauth_required") "Your current password is wrong." else e.message
            } finally {
                busy = false
            }
        }
    }

    SettingsList {
        item("title") { PageTitle("Account", session.serverUrl) }
        if (user == null) {
            item("none") { SettingsNote("This server doesn't ask anyone to sign in, so there's no account to manage.") }
            return@SettingsList
        }
        item("user") { SettingRow("Username", "account:user", onClick = null, value = user.username, primary = true) }
        item("role") { SettingRow("Role", "account:role", onClick = null, value = if (user.isAdmin) "Admin" else "User") }
        item("rights") {
            val rights = listOfNotNull(
                "Add music".takeIf { user.canRequest },
                "Playlists".takeIf { user.canOpenPlaylists },
                "Settings".takeIf { user.isAdmin || user.permissions.accessSettings },
            )
            SettingRow("Can use", "account:rights", onClick = null, value = rights.joinToString(", ").ifBlank { "Listening only" })
        }
        item("pw-title") { SectionTitle("Change password") }
        item("pw-current") { TextInput(current, { current = it }, "Current password", FieldWidth, password = true, imeAction = ImeAction.Next) }
        item("pw-new") { TextInput(next, { next = it }, "New password", FieldWidth, password = true, imeAction = ImeAction.Next) }
        item("pw-confirm") { TextInput(confirm, { confirm = it }, "New password again", FieldWidth, password = true, imeAction = ImeAction.Done, onSubmit = ::change) }
        item("pw-save") {
            Row(Modifier.padding(top = 4.dp)) {
                ActionButton(if (busy) "Changing…" else "Change password", Icons.Check, ::change, emphasized = true, enabled = !busy, focusKey = "account:save")
            }
        }
        problem?.let { item("pw-problem") { SettingsNote(it, warning = true) } }
    }
}

// ------------------------------------------------------------------ listening

private data class Service(val id: String, val label: String, val historyLabel: String, val tokenLabel: String, val tokenHelp: String)

private val SERVICES = listOf(
    Service(
        "listenbrainz", "ListenBrainz", "ListenBrainz username", "User token",
        "Find your user token at listenbrainz.org, under Settings. Connecting also fills in your username.",
    ),
    Service("koito", "Koito", "Koito URL, like https://koito.example.com:4110", "API key", "Uses the Koito URL above."),
)

@Composable
private fun ListeningPage() {
    val actions = rememberActions()
    val api = LocalApi.current
    val session = LocalSession.current
    val history = query("settings/listening-history", staleMs = 10_000) { it.listeningHistory() }
    val status = query("settings/scrobbling", staleMs = 10_000) { it.scrobbleStatus() }

    SettingsList {
        item("title") { PageTitle("Listening", "Scrobbling sends what you play. Your history shapes Aurral's recommendations.") }
        if (history.data == null && status.data == null) {
            val error = history.error ?: status.error
            item("state") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (error != null) {
                    SettingsNote("Couldn't load your listening services: ${error.friendly()}", warning = true)
                    ActionButton("Try again", Icons.Refresh, { history.refresh(); status.refresh() }, focusKey = "listening:retry", primary = true)
                } else {
                    SettingsNote("Loading…")
                }
                }
            }
            return@SettingsList
        }
        SERVICES.forEachIndexed { index, service ->
            serviceSection(
                service,
                saved = when (service.id) {
                    "listenbrainz" -> history.data?.listenbrainz
                    else -> history.data?.koito
                }.orEmpty(),
                connection = when (service.id) {
                    "listenbrainz" -> status.data?.listenbrainz
                    else -> status.data?.koito
                },
                // Aurral lets only accounts with Access Settings link Koito.
                canLink = service.id != "koito" || session.user?.isAdmin == true || session.user?.permissions?.accessSettings == true,
                primary = index == 0,
                onSaveHistory = { value ->
                    actions.launch("Couldn't save your listening history.") {
                        api.updateListeningHistory(mapOf(service.id to value))
                        history.refresh()
                        actions.toast("Saved")
                    }
                },
                onLink = { token ->
                    actions.launch("${service.label} isn't connected.") {
                        api.linkScrobbler(service.id, token)
                        status.refresh()
                        history.refresh()
                        actions.toast("${service.label} connected")
                    }
                },
                onUnlink = {
                    actions.launch("Couldn't disconnect ${service.label}.") {
                        api.unlinkScrobbler(service.id)
                        status.refresh()
                        actions.toast("${service.label} disconnected")
                    }
                },
            )
        }
    }
}

private fun LazyListScope.serviceSection(
    service: Service,
    saved: String,
    connection: ScrobbleConnection?,
    canLink: Boolean,
    primary: Boolean,
    onSaveHistory: (String) -> Unit,
    onLink: (String) -> Unit,
    onUnlink: () -> Unit,
) {
    item("${service.id}-title") { SectionTitle(service.label) }
    item("${service.id}-status") {
        SettingRow(
            "Scrobbling",
            "${service.id}:status",
            onClick = null,
            value = when {
                connection == null -> null
                connection.connected -> connection.displayName?.let { "Connected as $it" } ?: "Connected"
                else -> "Not connected"
            },
            primary = primary,
        )
    }
    item("${service.id}-history") {
        var draft by rememberSaveable(saved) { mutableStateOf(saved) }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TextInput(
                draft,
                { draft = it },
                service.historyLabel,
                FieldWidth,
                keyboardType = if (service.id == "koito") KeyboardType.Uri else KeyboardType.Text,
                onSubmit = { if (draft.trim() != saved) onSaveHistory(draft) },
            )
            if (draft.trim() != saved) {
                ActionButton("Save listening history", Icons.Check, { onSaveHistory(draft) }, emphasized = true, focusKey = "${service.id}:save")
            }
            SettingsNote("Aurral reads your ${service.label} plays to shape your recommendations.")
        }
    }
    if (canLink) {
        item("${service.id}-token") {
            var token by remember { mutableStateOf("") }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextInput(token, { token = it }, service.tokenLabel, FieldWidth, onSubmit = { if (token.isNotBlank()) onLink(token).also { token = "" } })
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    ActionButton(
                        if (connection?.connected == true) "Update ${service.label}" else "Connect ${service.label}",
                        Icons.Check,
                        { onLink(token); token = "" },
                        emphasized = true,
                        enabled = token.isNotBlank(),
                        focusKey = "${service.id}:link",
                    )
                    if (connection?.connected == true) {
                        ActionButton("Disconnect", Icons.Close, onUnlink, focusKey = "${service.id}:unlink")
                    }
                }
                SettingsNote(service.tokenHelp)
            }
        }
    } else {
        item("${service.id}-nolink") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (connection?.connected == true) {
                ActionButton("Disconnect", Icons.Close, onUnlink, focusKey = "${service.id}:unlink")
            }
            SettingsNote("Connecting ${service.label} needs the Access Settings permission. Ask an admin.")
            }
        }
    }
}

// ------------------------------------------------------------------ playback

@Composable
private fun PlaybackPage() {
    val app = LocalApp.current
    val session = LocalSession.current
    val settings by app.store.settings.collectAsState()
    val transcodes = session.hasFeature("streamTranscoding")

    SettingsList {
        item("title") { PageTitle("Playback") }
        item("autoplay") {
            SettingSwitch(
                "Autoplay",
                "When the queue ends, keep playing similar music from your Library.",
                settings.autoplay,
                "playback:autoplay",
                primary = true,
            ) { on -> app.store.updateSettings { it.copy(autoplay = on) } }
        }
        if (session.hasFeature("radioNewSongs")) {
            item("new-songs") {
                SettingChoice(
                    "New songs in radio",
                    "How often radio plays a song you don't have. They stream from YouTube through your server, and nothing is added to your Library.",
                    listOf(
                        NewSongs.OFF to "Off",
                        2 to "Every other song",
                        3 to "Every 3 songs",
                        5 to "Every 5 songs",
                        10 to "Every 10 songs",
                        NewSongs.RANDOM to "Random",
                    ),
                    settings.newSongEvery,
                    "playback:new-songs",
                ) { every -> app.store.updateSettings { it.copy(newSongEvery = every) } }
            }
        }

        item("crossfade") {
            SettingChoice(
                "Crossfade",
                "Fades each song into the next. An album playing in order keeps its own joins.",
                listOf(0 to "Off", 3 to "3 seconds", 5 to "5 seconds", 8 to "8 seconds", 12 to "12 seconds"),
                settings.crossfadeSeconds,
                "playback:crossfade",
            ) { seconds -> app.store.updateSettings { it.copy(crossfadeSeconds = seconds) } }
        }
        item("cache") {
            SettingChoice(
                "Keep songs on the TV",
                "Loads the playing song and the next ones ahead of time, so music carries on if the server or network drops. Uses up to a quarter of the TV's free space, at most 1 GB, and is emptied when playback next starts.",
                listOf(0 to "Off", 3 to "Next 3 songs", 5 to "Next 5 songs", 10 to "Next 10 songs"),
                settings.songsKeptAhead,
                "playback:cache",
            ) { songs -> app.store.updateSettings { it.copy(songsKeptAhead = songs) } }
        }

        item("quality-title") { SectionTitle("Quality") }
        item("format") {
            SettingChoice(
                "Stream format",
                if (transcodes) "Original plays each file as it is. A format has Aurral convert it as it streams, which needs less bandwidth."
                else "This server can't convert streams, so files play as they are.",
                listOf<Pair<String?, String>>(null to "Original") + MediaItems.TRANSCODE_FORMATS.map { it to it.uppercase().replace("OPUS", "Opus") },
                if (transcodes) settings.streamFormat else null,
                "playback:format",
                enabled = transcodes,
            ) { format ->
                MediaItems.conversionFailed = false
                app.store.updateSettings { it.copy(streamFormat = format) }
            }
        }
        if (transcodes && settings.streamFormat != null) {
            item("bitrate") {
                val most = if (settings.streamFormat == "opus") 256 else 320
                SettingChoice(
                    "Bitrate",
                    "Aurral never sends more than the file has.",
                    listOf(96, 128, 160, 192, 256, 320).filter { it <= most }.map { it to "$it kbps" },
                    settings.streamKbps.coerceAtMost(most),
                    "playback:bitrate",
                ) { kbps -> app.store.updateSettings { it.copy(streamKbps = kbps) } }
            }
        }
        item("quality-note") {
            if (MediaItems.conversionFailed && settings.streamFormat != null) {
                SettingsNote("Aurral couldn't convert a song (its server may be missing ffmpeg), so songs are playing as they are. Choose a format again to retry.", warning = true)
            } else {
                SettingsNote("Changes apply to songs queued from now on.")
            }
        }

        item("volume-title") { SectionTitle("Volume") }
        item("level") {
            SettingSwitch(
                "Level loud tracks",
                "Turns tracks louder than Aurral's target down, so a loud song after a quiet one doesn't blast. Off plays songs exactly as their files are.",
                settings.levelLoudTracks,
                "playback:level",
            ) { on -> app.store.updateSettings { it.copy(levelLoudTracks = on) } }
        }
        item("boost") {
            SettingSwitch(
                "Turn up quiet tracks",
                "Raises quiet tracks toward the same level, by up to 6 dB.",
                settings.turnUpQuietTracks,
                "playback:boost",
            ) { on -> app.store.updateSettings { it.copy(turnUpQuietTracks = on) } }
        }
        item("volume-note") { SettingsNote("Levelling needs Aurral to have measured a song; until then it plays as it is.") }

        item("screen-title") { SectionTitle("Screen") }
        item("keep-on") {
            SettingSwitch(
                "Keep screen on with lyrics",
                "Stops the TV dimming or starting its screensaver while lyrics show on Now Playing.",
                settings.keepScreenOnWithLyrics,
                "playback:keepon",
            ) { on -> app.store.updateSettings { it.copy(keepScreenOnWithLyrics = on) } }
        }
    }
}

// ------------------------------------------------------------------ home rows

@Composable
private fun HomeRowsPage() {
    val app = LocalApp.current
    val api = LocalApi.current
    val layout = query("discover-layout", staleMs = 0) { it.discoverLayout() }
    var local by remember { mutableStateOf<List<DiscoverLayoutEntry>?>(null) }
    val entries = local ?: layout.data

    SettingsList {
        item("title") { PageTitle("Home screen", "Shared with Discover in Aurral's web app and Pocket, so turning a row off there turns it off here too.") }
        if (entries == null) {
            item("state") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (layout.error != null) {
                    SettingsNote("Couldn't load your layout: ${layout.error!!.friendly()}", warning = true)
                    ActionButton("Try again", Icons.Refresh, layout::refresh, focusKey = "home:retry", primary = true)
                } else {
                    SettingsNote("Loading…")
                }
                }
            }
            return@SettingsList
        }
        var first = true
        entries.filter { it.id in HOME_SECTIONS }.forEach { entry ->
            val isFirst = first
            first = false
            item(entry.id) {
                SettingSwitch(HOME_SECTIONS.getValue(entry.id), null, entry.enabled, "home:${entry.id}", primary = isFirst) { on ->
                    val next = entries.map { if (it.id == entry.id) it.copy(enabled = on) else it }
                    local = next
                    app.scope.launch {
                        try {
                            local = api.saveDiscoverLayout(next)
                            app.cache.invalidate("${api.serverUrl}|discover-layout")
                        } catch (e: Exception) {
                            local = entries
                            app.toaster.show("Couldn't save the layout. ${e.friendly()}")
                        }
                    }
                }
            }
        }
        item("note") { SettingsNote("Start listening, Recently played and Your playlists always show.") }
    }
}

// ------------------------------------------------------------------ hidden albums

@Composable
private fun HiddenPage() {
    val hidden by LocalApp.current.store.hiddenReleases.collectAsState()
    val actions = rememberActions()
    SettingsList {
        item("title") { PageTitle("Hidden albums", "Choose one to put it back on the artist's page.") }
        itemsIndexed(hidden, key = { _, it -> "${it.artistMbid}|${it.releaseId}" }) { index, release ->
            SettingRow(
                release.title,
                "hidden:${release.artistMbid}|${release.releaseId}",
                onClick = { actions.showRelease(release) },
                value = "Show again",
                body = "Hidden from ${release.artistName}'s page",
                primary = index == 0,
            )
        }
    }
}

// ------------------------------------------------------------------ server

@Composable
private fun ServerPage() {
    val app = LocalApp.current
    val api = LocalApi.current
    val session = LocalSession.current
    val actions = rememberActions()
    val menu = LocalMenu.current
    val user = session.user

    SettingsList {
        item("title") { PageTitle("Server") }
        item("url") { SettingRow("Address", "server:url", onClick = null, value = session.serverUrl, primary = true) }
        item("version") { SettingRow("Aurral version", "server:version", onClick = null, value = session.serverVersion ?: "Unknown") }

        if (user?.isAdmin == true) {
            item("scan-title") { SectionTitle("Library") }
            item("scan") {
                SettingRow(
                    "Scan the Library",
                    "server:scan",
                    onClick = {
                        menu.show(
                            "Scan the Library",
                            listOf(
                                MenuItem("Quick scan: new and changed files", Icons.Refresh) {
                                    actions.launch("Couldn't start the scan.") {
                                        api.scanLibrary(full = false)
                                        actions.toast("Aurral is scanning for new and changed files.")
                                    }
                                },
                                MenuItem("Full scan: read every file again", Icons.Refresh) {
                                    actions.launch("Couldn't start the scan.") {
                                        api.scanLibrary(full = true)
                                        actions.toast("Aurral is reading every file again. This can take a while.")
                                    }
                                },
                            ),
                        )
                    },
                    body = "Finds music added to the folders Aurral watches.",
                    icon = Icons.Refresh,
                )
            }
        }

        item("headers-title") { SectionTitle("Proxy headers") }
        item("headers") {
            HeaderEditor(session.headers) { headers -> app.updateSession { it.copy(headers = headers) } }
        }
        item("headers-note") {
            SettingsNote("Sent with every request to this server, for a proxy in front of it, such as Cloudflare Access service tokens.")
        }
    }
}

/**
 * Lists headers, each removable, and adds a new one. Used on Server settings
 * and before signing in, for a server only reachable through a proxy.
 */
@Composable
fun HeaderEditor(headers: Map<String, String>, onChange: (Map<String, String>) -> Unit) {
    val menu = LocalMenu.current
    var name by rememberSaveable { mutableStateOf("") }
    var value by rememberSaveable { mutableStateOf("") }
    val sendable = isSendableHeader(name.trim().ifEmpty { "X" }, value.trim())
    val valid = sendable && name.isNotBlank() && value.isNotBlank() && name.trim().all { it.isLetterOrDigit() || it == '-' || it == '_' } &&
        !name.trim().equals("Authorization", ignoreCase = true)

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        headers.forEach { (header, headerValue) ->
            SettingRow(
                header,
                "header:$header",
                onClick = {
                    menu.show(header, listOf(MenuItem("Remove $header", Icons.Close) { onChange(headers - header) }))
                },
                value = if (headerValue.length <= 4) "••••" else headerValue.take(4) + "••••",
            )
        }
        TextInput(name, { name = it }, "Header name, like CF-Access-Client-Id", FieldWidth, keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Next)
        TextInput(value, { value = it }, "Value", FieldWidth, imeAction = ImeAction.Done, onSubmit = {
            if (valid) {
                onChange(headers + (name.trim() to value.trim()))
                name = ""
                value = ""
            }
        })
        if (!sendable) SettingsNote("Headers can only have plain letters, digits and symbols. Check for accents or a long dash.")
        Row {
            ActionButton(
                "Add header",
                Icons.Add,
                {
                    onChange(headers + (name.trim() to value.trim()))
                    name = ""
                    value = ""
                },
                enabled = valid,
                focusKey = "header:add",
            )
        }
    }
}

// ------------------------------------------------------------------ licences

private enum class NoticeKind { Heading, Text, Licence }

private class NoticeBlock(val kind: NoticeKind, val text: String)

/**
 * Splits the notices (a small Markdown file) into headings, paragraphs and
 * licence text, one block per paragraph, so the remote can step through it.
 */
private fun noticeBlocks(markdown: String): List<NoticeBlock> {
    val blocks = mutableListOf<NoticeBlock>()
    val lines = mutableListOf<String>()
    var inLicence = false
    fun flush() {
        val text = lines.joinToString("\n").trimEnd()
        if (text.isNotBlank()) blocks += NoticeBlock(if (inLicence) NoticeKind.Licence else NoticeKind.Text, text)
        lines.clear()
    }
    for (line in markdown.lines()) {
        when {
            line.startsWith("```") -> { flush(); inLicence = !inLicence }
            !inLicence && line.startsWith("#") -> { flush(); blocks += NoticeBlock(NoticeKind.Heading, line.trimStart('#').trim()) }
            line.isBlank() -> flush()
            else -> lines += line.replace("**", "")
        }
    }
    flush()
    return blocks
}

@Composable
private fun LicencesPage() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val blocks = remember {
        runCatching { context.assets.open("third_party_notices.md").bufferedReader().use { it.readText() } }
            .map(::noticeBlocks)
            .getOrDefault(emptyList())
            .filterNot { it.kind == NoticeKind.Heading && it.text == "Third-party notices" }
    }
    SettingsList {
        item("title") { PageTitle("Licences", "Aurral's logo and the libraries this app is built with") }
        itemsIndexed(blocks) { index, block ->
            Surface(
                onClick = {},
                modifier = Modifier.widthIn(max = 1000.dp).fillMaxWidth().rememberFocus("licence:$index", primary = index == 0),
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = androidx.compose.ui.graphics.Color.Transparent,
                    focusedContainerColor = AurralColors.Clear,
                ),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
                border = ClickableSurfaceDefaults.border(focusedBorder = androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(2.dp, AurralColors.Brand), shape = RoundedCornerShape(10.dp))),
            ) {
                Text(
                    block.text,
                    style = when (block.kind) {
                        NoticeKind.Heading -> MaterialTheme.typography.titleLarge
                        NoticeKind.Text -> MaterialTheme.typography.bodyLarge
                        NoticeKind.Licence -> MaterialTheme.typography.bodySmall.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                    },
                    color = if (block.kind == NoticeKind.Licence) AurralColors.Subtle else AurralColors.Text,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = if (block.kind == NoticeKind.Heading) 10.dp else 6.dp),
                )
            }
        }
    }
}
