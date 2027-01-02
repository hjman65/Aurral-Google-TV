package com.aurral.tv.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.aurral.tv.core.BrowseCategory
import com.aurral.tv.core.ExplorePage
import com.aurral.tv.core.ExploreTopic
import com.aurral.tv.data.query
import com.aurral.tv.ui.Icons
import com.aurral.tv.ui.LocalNavigator
import com.aurral.tv.ui.components.EmptyView
import com.aurral.tv.ui.components.ErrorView
import com.aurral.tv.ui.components.Loading
import com.aurral.tv.ui.components.MediaCard
import com.aurral.tv.ui.components.ScreenPadding
import com.aurral.tv.ui.components.ScreenTitle
import com.aurral.tv.ui.components.SectionAtTopScrolling
import com.aurral.tv.ui.components.Shelf
import com.aurral.tv.ui.components.TitleTop
import com.aurral.tv.ui.components.coverAboveSection
import com.aurral.tv.ui.components.rememberGridKeys
import com.aurral.tv.ui.components.wholeSection
import com.aurral.tv.ui.nav.Route

private const val MOODS = "moods"
private const val DECADES = "decades"

/** The genres have no page on the server, so theirs is the list of them on the first page. */
private const val GENRES = "genres"

/** The first page, whose rows are Discover's. */
private const val FIRST = "home"

/** The ways to browse Aurral's catalogue from its first page, each with a picture from it. */
internal fun ExplorePage.ways(): List<ExploreTopic> {
    val used = HashSet<String>()
    return listOf(
        Triple(MOODS, "Moods", moods),
        Triple(GENRES, "Genres", genres),
        Triple("scenes", "Scenes", scenes),
        Triple("labels", "Labels", labels),
        Triple(DECADES, "Decades", decades),
    ).filter { it.third.isNotEmpty() }.map { (id, name, topics) ->
        // The same playlist can lead several of them.
        val images = topics.mapNotNull { it.image }
        ExploreTopic(id, name, images.firstOrNull(used::add) ?: images.firstOrNull())
    }
}

/** A mood, genre, scene, label or decade of Aurral's own catalogue, or all of one row of it. */
@Composable
fun ExploreScreen(route: Route.Explore) {
    val category = route.category.takeUnless { it == GENRES || it == FIRST }
    val loaded = query("browse/explore/${route.category}/${route.section}", staleMs = 10 * 60_000) { it.explorePage(category, route.section) }
    val page = loaded.data ?: return if (loaded.error != null) ErrorView(loaded.error!!, loaded::refresh) else Loading(holdFocus = true)
    if (route.section != null) {
        val playlists = page.sections.firstOrNull { it.id == route.section }?.playlists.orEmpty()
        return CardGrid(route.name, playlists, key = { "${it.provider}:${it.id}" }) { playlist, index, modifier ->
            BrowsePlaylistCard(playlist, "explore:all:${playlist.provider}:${playlist.id}", modifier, primary = index == 0, width = Dp.Unspecified)
        }
    }
    if (route.category == GENRES) {
        return CardGrid(route.name, page.genres, key = { it.id }) { topic, index, modifier ->
            TopicCard(topic, "explore:genre:${topic.id}", modifier, primary = index == 0, width = Dp.Unspecified)
        }
    }

    val topics = when (route.category) {
        MOODS -> page.moods
        DECADES -> page.decades
        else -> emptyList()
    }
    val sections = page.sections.filter { it.playlists.isNotEmpty() }
    val near = if (route.category == MOODS) emptyList() else page.genres.filter { it.id != route.category }
    if (topics.isEmpty() && sections.isEmpty() && near.isEmpty()) return NothingHere(route.name)
    val title: @Composable () -> Unit = { ScreenTitle(route.name, Modifier.padding(bottom = 6.dp)) }
    val state = rememberLazyListState()
    SectionAtTopScrolling { LazyColumn(Modifier.fillMaxSize().coverAboveSection(state), state = state, contentPadding = PaddingValues(top = TitleTop, bottom = 240.dp)) {
        if (topics.isNotEmpty()) topicShelf(if (route.category == MOODS) "Pick a mood" else "Pick a decade", topics, title, primary = true)
        sections.forEachIndexed { index, section ->
            val first = index == 0 && topics.isEmpty()
            item("section:${section.id}") { PlaylistShelf(section, route.category, title.takeIf { first }, primary = first) }
        }
        val onlyNear = topics.isEmpty() && sections.isEmpty()
        if (near.isNotEmpty()) topicShelf("Keep exploring", near, title.takeIf { onlyNear }, primary = onlyNear)
    } }
}

private fun LazyListScope.topicShelf(name: String, topics: List<ExploreTopic>, above: (@Composable () -> Unit)?, primary: Boolean) = item("topics:$name") {
    Shelf(name, Modifier.wholeSection(), above = above) {
        itemsIndexed(topics, key = { _, topic -> topic.id }) { index, topic ->
            TopicCard(topic, "explore:topic:${topic.id}", primary = primary && index == 0)
        }
    }
}

/** A row of Aurral's playlists on the page of [category], with a way to all of them when there are more. */
@Composable
internal fun PlaylistShelf(section: BrowseCategory, category: String = FIRST, above: (@Composable () -> Unit)? = null, primary: Boolean = false) {
    val nav = LocalNavigator.current
    Shelf(section.name, Modifier.wholeSection(), above = above) {
        items(section.playlists, key = { "${it.provider}:${it.id}" }) {
            BrowsePlaylistCard(it, "pl:cat:${section.id}:${it.provider}:${it.id}", primary = primary && it == section.playlists.first())
        }
        if (section.total > section.playlists.size) item("all") {
            MediaCard(
                title = "Show all",
                subtitle = "${section.total} playlists",
                artwork = null,
                placeholder = Icons.More,
                onClick = { nav.push(Route.Explore(category, section.name, section.id)) },
                focusKey = "pl:all:${section.id}",
            )
        }
    }
}

@Composable
internal fun TopicCard(topic: ExploreTopic, focusKey: String, modifier: Modifier = Modifier, primary: Boolean = false, width: Dp = 180.dp) {
    val nav = LocalNavigator.current
    MediaCard(
        title = topic.name,
        subtitle = null,
        artwork = topic.image,
        placeholder = Icons.Playlists,
        onClick = { nav.push(Route.Explore(topic.id, topic.name)) },
        modifier = modifier,
        width = width,
        focusKey = focusKey,
        primary = primary,
    )
}

/** A page of nothing but cards, under its [name]. */
@Composable
private fun <T> CardGrid(name: String, cards: List<T>, key: (T) -> Any, card: @Composable (T, Int, Modifier) -> Unit) {
    if (cards.isEmpty()) return NothingHere(name)
    val state = rememberLazyGridState()
    val keys = rememberGridKeys(state)
    Column(Modifier.fillMaxSize().padding(top = TitleTop)) {
        ScreenTitle(name, Modifier.padding(bottom = 6.dp))
        LazyVerticalGrid(
            modifier = keys.grid,
            columns = GridCells.Adaptive(170.dp),
            state = state,
            contentPadding = PaddingValues(start = ScreenPadding, end = ScreenPadding, top = 12.dp, bottom = 48.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            verticalArrangement = Arrangement.spacedBy(26.dp),
        ) {
            itemsIndexed(cards, key = { _, it -> key(it) }) { index, it -> card(it, index, keys.item(index)) }
        }
    }
}

@Composable
private fun NothingHere(name: String) = EmptyView("Nothing in $name right now", "Check back once Aurral can reach its catalogue.", Modifier.padding(top = 48.dp))
