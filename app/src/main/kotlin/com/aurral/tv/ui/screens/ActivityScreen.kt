package com.aurral.tv.ui.screens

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

    // Downloads move along on their own, so the list keeps itself current.
    LaunchedEffect(view) {
        while (true) {
            delay(10_000)
            page.refresh()
        }
    }

    Column(Modifier.fillMaxSize().padding(top = 28.dp)) {
        Row(Modifier.padding(horizontal = ScreenPadding), verticalAlignment = Alignment.CenterVertically) {
            Text("Activity", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(end = 32.dp))
            TabRow(selectedTabIndex = tab) {
                views.forEachIndexed { index, (_, label) ->
                    Tab(selected = tab == index, onFocus = { tab = index }, modifier = Modifier.rememberFocus("activity:tab:$index", primary = index == tab)) {
                        Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            page.data?.let {
                Text(
                    if (it.paused) "Downloads paused" else "${it.total} ${if (tab == 0) "in progress" else "recent"}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (it.paused) AurralColors.Warning else AurralColors.Subtle,
                )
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
                contentPadding = PaddingValues(start = ScreenPadding, end = ScreenPadding, top = 16.dp, bottom = 48.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(data.items, key = { it.id }) { ActivityRow(it) }
            }
        }
    }
}

@Composable
private fun ActivityRow(item: ActivityItem) {
    val nav = LocalNavigator.current
    val shape = RoundedCornerShape(12.dp)
    val href = item.href.orEmpty()
    val albumMbid = href.removePrefix("/album/").takeIf { href.startsWith("/album/") && it.isNotBlank() }
    val artistMbid = href.removePrefix("/artist/").takeIf { href.startsWith("/artist/") && it.isNotBlank() }
    Surface(
        onClick = {
            when {
                albumMbid != null -> nav.push(Route.Album(releaseGroupMbid = albumMbid, title = item.albumName ?: item.title, artist = item.artistName.orEmpty()))
                artistMbid != null -> nav.push(Route.Artist(mbid = artistMbid, name = item.artistName ?: item.title))
            }
        },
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
                        "completed", "done", "available", "imported" -> AurralColors.Brand
                        else -> AurralColors.Warning
                    },
                )
                relativeTime(item.requestedAt)?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = AurralColors.Tertiary)
                }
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
