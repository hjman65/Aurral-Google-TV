@file:OptIn(ExperimentalComposeUiApi::class)

package com.aurral.tv.ui

import androidx.compose.ui.draw.alpha
import androidx.compose.animation.core.animateFloatAsState
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.DrawerValue
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.ModalNavigationDrawer
import androidx.tv.material3.NavigationDrawerItem
import androidx.tv.material3.NavigationDrawerItemDefaults
import androidx.tv.material3.NavigationDrawerScope
import androidx.tv.material3.Text
import androidx.tv.material3.rememberDrawerState
import com.aurral.tv.aurralApp
import com.aurral.tv.playback.PlayerController
import com.aurral.tv.ui.components.Artwork
import com.aurral.tv.ui.components.FocusScreen
import com.aurral.tv.ui.components.MenuDialog
import com.aurral.tv.ui.components.MenuHost
import com.aurral.tv.ui.components.ToastHost
import com.aurral.tv.ui.nav.Navigator
import com.aurral.tv.ui.nav.Route
import com.aurral.tv.ui.nav.rememberNavigator
import com.aurral.tv.ui.screens.ActivityScreen
import com.aurral.tv.ui.screens.AlbumScreen
import com.aurral.tv.ui.screens.ArtistScreen
import com.aurral.tv.ui.screens.BrowsePlaylistScreen
import com.aurral.tv.ui.screens.ConnectScreen
import com.aurral.tv.ui.screens.GenreScreen
import com.aurral.tv.ui.screens.HomeScreen
import com.aurral.tv.ui.screens.LibraryScreen
import com.aurral.tv.ui.screens.NowPlayingScreen
import com.aurral.tv.ui.screens.PlaylistScreen
import com.aurral.tv.ui.screens.PlaylistsScreen
import com.aurral.tv.ui.screens.SearchScreen
import com.aurral.tv.ui.screens.SettingsPageScreen
import com.aurral.tv.ui.screens.SettingsScreen

/** Signed out, the connect flow; signed in, the app. */
@Composable
fun AppRoot(player: PlayerController, nowPlayingRequests: Int) {
    val app = LocalContext.current.aurralApp
    val session by app.store.session.collectAsState()
    val api by app.api.collectAsState()
    val menu = remember { MenuHost() }

    CompositionLocalProvider(LocalApp provides app, LocalPlayer provides player, LocalMenu provides menu) {
        Box(Modifier.fillMaxSize().background(AurralColors.Background)) {
            val signedIn = session
            val currentApi = api
            if (signedIn == null || currentApi == null) {
                ConnectScreen()
            } else {
                // Refresh what the server says about itself and this account; a
                // session the server no longer knows signs out here.
                LaunchedEffect(currentApi) {
                    runCatching { currentApi.bootstrap() }.onSuccess { boot ->
                        if (signedIn.token != null && boot.authRequired && boot.user == null) {
                            app.signOut(remote = false, reason = "Your session ended. Sign in again.")
                        } else {
                            app.updateSession {
                                it.copy(
                                    user = boot.user ?: it.user,
                                    features = boot.api?.features ?: it.features,
                                    serverVersion = boot.appVersion ?: it.serverVersion,
                                )
                            }
                        }
                    }
                }
                val nav = rememberNavigator()
                LaunchedEffect(nowPlayingRequests) {
                    if (nowPlayingRequests > 0 && player.hasQueue) nav.push(Route.NowPlaying)
                }
                CompositionLocalProvider(LocalApi provides currentApi, LocalSession provides signedIn, LocalNavigator provides nav) {
                    AppShell(nav, player)
                }
            }
            MenuDialog(menu)
            ToastHost(app.toaster)
        }
    }
}

private data class Section(val route: Route, val label: String, val icon: ImageVector)

@Composable
private fun AppShell(nav: Navigator, player: PlayerController) {
    val session = LocalSession.current
    val sections = remember(session.user?.canOpenPlaylists) {
        listOfNotNull(
            Section(Route.Search, "Search", Icons.Search),
            Section(Route.Home, "Home", Icons.Home),
            Section(Route.Library, "Library", Icons.Library),
            Section(Route.Playlists, "Playlists", Icons.Playlists).takeIf { session.user?.canOpenPlaylists != false },
            Section(Route.Activity, "Activity", Icons.Activity),
            Section(Route.Settings, "Settings", Icons.Settings),
        )
    }
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val savedKeys = remember { mutableSetOf<String>() }

    // Back walks the stack; from a section's top it goes Home, and from Home it leaves the app.
    BackHandler(enabled = nav.stack.size > 1 || nav.current != Route.Home) {
        if (!nav.pop()) nav.select(Route.Home)
    }

    val fullScreen = nav.current == Route.NowPlaying
    val holder = rememberSaveableStateHolder()
    val content: @Composable () -> Unit = {
        val index = nav.stack.lastIndex
        val key = nav.keyOf(index)
        // Drop the saved state of screens that have left the stack.
        LaunchedEffect(nav.stack.size) {
            val live = nav.stack.indices.map(nav::keyOf).toSet()
            savedKeys.retainAll { k -> (k in live).also { if (!it) holder.removeState(k) } }
            savedKeys.add(key)
        }
        holder.SaveableStateProvider(key) {
            FocusScreen { Screen(nav.current) }
        }
    }

    // Now Playing fills the screen: its menu stays hidden until focus moves
    // into it, by pressing Left from the leftmost button.
    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = { value ->
            val shown by animateFloatAsState(
                if (!fullScreen || value == DrawerValue.Open) 1f else 0f,
                label = "menu",
            )
            Column(
                Modifier
                    .fillMaxHeight()
                    .alpha(shown)
                    .background(if (value == DrawerValue.Open) AurralColors.Background else androidx.compose.ui.graphics.Color.Transparent)
                    .padding(horizontal = 12.dp, vertical = 24.dp)
                    .selectableGroup()
                    .focusRestorer(),
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
            ) {
                val track = player.current
                if (track != null) {
                    DrawerEntry(
                        selected = false,
                        label = track.title,
                        supporting = track.artist,
                        icon = null,
                        artwork = track.artworkUrl,
                        onClick = { if (nav.current != Route.NowPlaying) nav.push(Route.NowPlaying) },
                    )
                    Spacer(Modifier.height(12.dp))
                }
                sections.forEach { section ->
                    DrawerEntry(
                        selected = nav.section == section.route,
                        label = section.label,
                        icon = section.icon,
                        onClick = { nav.select(section.route) },
                    )
                }
            }
        },
    ) {
        Box(Modifier.fillMaxSize().padding(start = if (fullScreen) 0.dp else 80.dp)) { content() }
    }
}

@Composable
private fun NavigationDrawerScope.DrawerEntry(
    selected: Boolean,
    label: String,
    icon: ImageVector?,
    onClick: () -> Unit,
    supporting: String? = null,
    artwork: String? = null,
) {
    NavigationDrawerItem(
        selected = selected,
        onClick = onClick,
        leadingContent = {
            if (artwork != null || icon == null) {
                Artwork(artwork, Modifier.size(28.dp), sizeHint = 48.dp, placeholder = Icons.Note, shape = RoundedCornerShape(4.dp))
            } else {
                Icon(icon, contentDescription = null)
            }
        },
        supportingContent = supporting?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
        colors = NavigationDrawerItemDefaults.colors(
            focusedContainerColor = AurralColors.Brand,
            focusedContentColor = androidx.compose.ui.graphics.Color.Black,
            selectedContainerColor = AurralColors.SurfaceHigh,
            selectedContentColor = AurralColors.BrandStrong,
        ),
    ) {
        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
private fun Screen(route: Route) {
    when (route) {
        Route.Home -> HomeScreen()
        Route.Search -> SearchScreen()
        Route.Library -> LibraryScreen()
        Route.Playlists -> PlaylistsScreen()
        Route.Activity -> ActivityScreen()
        Route.Settings -> SettingsScreen()
        Route.NowPlaying -> NowPlayingScreen()
        is Route.Album -> AlbumScreen(route)
        is Route.Artist -> ArtistScreen(route)
        is Route.Playlist -> PlaylistScreen(route)
        is Route.BrowsePlaylist -> BrowsePlaylistScreen(route)
        is Route.Genre -> GenreScreen(route)
        is Route.SettingsPage -> SettingsPageScreen(route)
    }
}
