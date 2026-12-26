package com.aurral.tv.ui.screens

import com.aurral.tv.ui.components.tabColors
import com.aurral.tv.ui.components.TitleTop
import com.aurral.tv.ui.components.ScreenTitle
import com.aurral.tv.ui.components.LocalMenuEntryFocus
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.layout.height
import android.text.format.DateUtils
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Tab
import androidx.tv.material3.TabRow
import androidx.tv.material3.Text
import com.aurral.tv.core.ActivityItem
import com.aurral.tv.data.query
import com.aurral.tv.ui.AurralColors
import com.aurral.tv.ui.Icons
import com.aurral.tv.ui.LocalApi
import com.aurral.tv.ui.LocalMenu
import com.aurral.tv.ui.LocalSession
import com.aurral.tv.ui.rememberActions
import com.aurral.tv.ui.components.ActionButton
import com.aurral.tv.ui.components.MenuItem
import com.aurral.tv.ui.LocalNavigator
import com.aurral.tv.ui.components.EmptyView
import com.aurral.tv.ui.components.ErrorView
import com.aurral.tv.ui.components.Loading
import com.aurral.tv.ui.components.ScreenPadding
import com.aurral.tv.ui.components.rememberFocus
import com.aurral.tv.ui.nav.Route
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

private val views = listOf("queue" to "In progress", "history" to "History")

@Composable
fun ActivityScreen() {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val view = views[tab].first
    val page = query("activity/$view", staleMs = 5_000) { it.activity(view) }
    val api = LocalApi.current
    val menu = LocalMenu.current
    val actions = rememberActions()
    val nav = LocalNavigator.current

    // Runs a cancel, then reloads the list so the row changes straight away.
    fun cancel(failure: String, done: String, block: suspend () -> Unit) = actions.launch(failure) {
        block()
        actions.toast(done)
        page.refresh()
    }

    val canRetry = LocalSession.current.user?.canRequest != false

    fun retryAll(items: List<ActivityItem>) = actions.launch("Couldn't retry the downloads.") {
        // One the server turns down doesn't stop the rest.
        val results = items.map { item -> runCatching { api.retryJob(item.jobId!!) } }
        val started = results.count { it.isSuccess }
        if (started == 0) throw results.first().exceptionOrNull()!!
        actions.toast("Looking again for ${songCount(started)}")
        page.refresh()
    }

    fun openMenu(item: ActivityItem) {
        val href = item.href.orEmpty()
        val albumMbid = href.removePrefix("/album/").takeIf { href.startsWith("/album/") && it.isNotBlank() }
        val artistMbid = href.removePrefix("/artist/").takeIf { href.startsWith("/artist/") && it.isNotBlank() }
        val items = buildList {
            if (albumMbid != null) {
                add(MenuItem("Go to album", Icons.Album) {
                    nav.push(Route.Album(releaseGroupMbid = albumMbid, title = item.albumName ?: item.title, artist = item.artistName.orEmpty()))
                })
            }
            if (artistMbid != null) {
                add(MenuItem("Go to artist", Icons.Person) {
                    nav.push(Route.Artist(mbid = artistMbid, name = item.artistName ?: item.title))
                })
            }
            if (canRetry && item.canRetry) add(MenuItem("Try again", Icons.Refresh) { retryAll(listOf(item)) })
            cancelChoice(item)?.let { choice ->
                add(MenuItem(choice.label, Icons.Close) {
                    if (choice.wholeAlbum) {
                        cancel("Couldn't cancel the album.", "Cancelled: ${item.title}") { api.cancelAlbum(choice.id) }
                    } else {
                        cancel("Couldn't cancel it.", "Cancelled: ${item.title}") { api.cancelJob(choice.id) }
                    }
                })
            }
        }
        // Nothing to cancel: OK goes straight to the album or artist, as before.
        if (items.size == 1 && cancelChoice(item) == null && !(canRetry && item.canRetry)) items.single().action() else menu.show(item.title, items)
    }

    fun cancelAll(count: Int) = menu.show(
        "Cancel $count queued download${if (count == 1) "" else "s"}?",
        listOf(
            MenuItem("Cancel them", Icons.Close) {
                cancel("Couldn't cancel the downloads.", "Downloads cancelled") { api.cancelAllDownloads() }
            },
            MenuItem("Keep downloading", null) {},
        ),
    )

    // Downloads move along on their own, so the list keeps itself current.
    LaunchedEffect(view) {
        while (true) {
            delay(10_000)
            page.refresh()
        }
    }

    val menuEntry = LocalMenuEntryFocus.current
    val toMenu = Modifier.focusProperties { if (menuEntry != null) left = menuEntry }
    Column(Modifier.fillMaxSize().padding(top = TitleTop)) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            ScreenTitle("Activity")
            // Up from the list returns to the tab showing, not to whichever sits nearest.
            TabRow(selectedTabIndex = tab, modifier = Modifier.focusRestorer()) {
                views.forEachIndexed { index, (_, label) ->
                    Tab(
                        selected = tab == index,
                        onFocus = { tab = index },
                        colors = tabColors(),
                        modifier = (if (index == 0) toMenu else Modifier).rememberFocus("activity:tab:$index", primary = index == tab),
                    ) {
                        Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                    }
                }
            }
            // As tall without its buttons as with them, so the list doesn't move when they come and go.
            Row(
                Modifier.padding(horizontal = ScreenPadding).padding(top = 6.dp).height(28.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Failed ones only: a cancelled download was cancelled on purpose.
                val failed = page.data?.items?.filter { it.canRetry && it.status == "failed" }?.takeIf { canRetry && it.size > 1 }
                if (failed != null) {
                    ActionButton(
                        "Retry ${failed.size} failed", Icons.Refresh, onClick = { retryAll(failed) }, small = true,
                        modifier = toMenu, focusKey = "activity:retryAll",
                    )
                }
                page.data?.takeIf { tab == 0 && it.cancelable > 0 }?.let {
                    ActionButton(
                        "Cancel all", Icons.Close, onClick = { cancelAll(it.cancelable) }, small = true,
                        modifier = if (failed == null) toMenu else Modifier, focusKey = "activity:cancelAll",
                    )
                }
                page.data?.let {
                    Text(
                        if (it.paused) "Downloads paused" else "${it.total} ${if (tab == 0) "in progress" else "recent"}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (it.paused) AurralColors.Warning else AurralColors.Subtle,
                    )
                }
            }
        }
        val data = page.data
        when {
            data == null && page.error != null -> ErrorView(page.error!!, page::refresh)
            data == null -> Loading()
            data.items.isEmpty() -> EmptyView(
                if (tab == 0) "Nothing downloading" else "No activity yet",
                if (tab == 0) "Albums and songs you add to your Library show here while Aurral fetches them." else null,
            )
            else -> LazyColumn(
                contentPadding = PaddingValues(start = ScreenPadding, end = ScreenPadding, top = 10.dp, bottom = 48.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(data.items, key = { it.id }) { item -> ActivityRow(item) { openMenu(item) } }
            }
        }
    }
}

@Composable
private fun ActivityRow(item: ActivityItem, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().rememberFocus("activity:${item.id}"),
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
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val line = item.subtitle ?: listOfNotNull(item.artistName, item.albumName).joinToString(" · ")
                if (line.isNotBlank()) {
                    Text(line, style = MaterialTheme.typography.bodySmall, color = AurralColors.Subtle, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.width(24.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    item.progressLabel ?: item.statusLabel ?: item.status.replaceFirstChar { it.uppercase() },
                    style = MaterialTheme.typography.labelLarge,
                    color = when (item.status) {
                        "failed", "error" -> AurralColors.Error
                        "completed", "done", "available", "imported" -> AurralColors.Success
                        else -> AurralColors.Warning
                    },
                )
                // Where it came from, then when. A failed one came from nowhere: the source the server
                // names is only the last it tried, and the line above already says what each one did.
                val failed = item.status == "failed" || item.status == "error"
                listOfNotNull(item.sourceLabel?.takeUnless { failed }?.let { "via $it" }, relativeTime(item.requestedAt))
                    .joinToString(" · ")
                    .takeIf { it.isNotEmpty() }
                    ?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = AurralColors.Tertiary, maxLines = 1) }
            }
        }
    }
}

private fun relativeTime(iso: String?): String? {
    if (iso.isNullOrBlank()) return null
    val millis = listOf("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", "yyyy-MM-dd'T'HH:mm:ss'Z'").firstNotNullOfOrNull { pattern ->
        runCatching {
            SimpleDateFormat(pattern, Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(iso)?.time
        }.getOrNull()
    } ?: return null
    return DateUtils.getRelativeTimeSpanString(millis, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
}

/** A song whose download failed or was cancelled, and that this user may try again, as in the web app. */
internal val ActivityItem.canRetry: Boolean
    get() = kind == "track_download" && jobId != null && !jobRemoved && canControl && (status == "failed" || status == "cancelled")

internal data class CancelChoice(val label: String, val id: String, val wholeAlbum: Boolean)

/**
 * How an Activity row can be cancelled, matching what the web app offers.
 * Null when the signed-in user can't cancel it.
 */
internal fun cancelChoice(item: ActivityItem): CancelChoice? {
    val active = item.status == "pending" || item.status == "processing"
    val jobId = item.jobId
    if (item.kind == "track_download" && jobId != null && !item.jobRemoved) {
        if (item.canControl && active) return CancelChoice("Cancel download", jobId, false)
        if (item.canStopWatching) return CancelChoice("Stop retrying this song", jobId, false)
    }
    if (item.kind == "album_download" && item.inQueue) {
        val album = item.libraryAlbumId ?: item.albumId ?: return null
        return CancelChoice("Cancel album download", album, true)
    }
    return null
}
