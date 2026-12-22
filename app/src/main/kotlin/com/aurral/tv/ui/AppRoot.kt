@file:OptIn(ExperimentalComposeUiApi::class)

package com.aurral.tv.ui

import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.Density
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.platform.LocalFocusManager
import com.aurral.tv.ui.components.MotionMs
import com.aurral.tv.ui.components.motionIn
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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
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
import com.aurral.tv.ui.components.FocusReturn
import com.aurral.tv.ui.components.KeyboardLift
import com.aurral.tv.ui.components.LocalFocusReturn
import com.aurral.tv.ui.components.MenuDialog
import com.aurral.tv.ui.components.MenuHost
import com.aurral.tv.ui.components.MotionIn
import com.aurral.tv.ui.components.ToastHost
import com.aurral.tv.ui.components.UpdateNotice
import com.aurral.tv.ui.components.RailWidth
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
import com.aurral.tv.ui.screens.DiscoverScreen
import com.aurral.tv.ui.screens.SearchScreen
import com.aurral.tv.ui.screens.SettingsPageScreen
import com.aurral.tv.ui.screens.SettingsScreen
import com.aurral.tv.ui.screens.WhoIsListeningScreen
import com.aurral.tv.ui.screens.switchUserMenu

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
            val askWho by app.askWhoIsListening.collectAsState()
            if (signedIn == null || currentApi == null) {
                KeyboardLift { ConnectScreen() }
            } else if (askWho) {
                WhoIsListeningScreen(signedIn) { app.askWhoIsListening.value = false }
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
                // Another user or server starts afresh at Home: open screens hold
                // ids that mean something else, or nothing, on the new one.
                androidx.compose.runtime.key(signedIn.serverUrl, signedIn.user?.username) {
                    val nav = rememberNavigator()
                    LaunchedEffect(nowPlayingRequests) {
                        if (nowPlayingRequests > 0 && player.hasQueue) nav.push(Route.NowPlaying)
                    }
                    CompositionLocalProvider(LocalApi provides currentApi, LocalSession provides signedIn, LocalNavigator provides nav) {
                        AppShell(nav, player)
                    }
                }
            }
            MenuDialog(menu)
            ToastHost(app.toaster)
            UpdateNotice(app.updater)
        }
    }
}

private data class Section(val route: Route, val label: String, val icon: ImageVector)

@Composable
private fun AppShell(nav: Navigator, player: PlayerController) {
    val sections = remember {
        listOfNotNull(
            Section(Route.Search, "Search", Icons.Search),
            Section(Route.Home, "Home", Icons.Home),
            Section(Route.Library, "Library", Icons.Library),
            Section(Route.Discover, "Discover", Icons.Discover),
            Section(Route.Activity, "Activity", Icons.Activity),
            Section(Route.Settings, "Settings", Icons.Settings),
        )
    }
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val focusManager = LocalFocusManager.current
    val focusReturn = remember { FocusReturn() }
    val songFocus = remember { FocusRequester() }
    val sectionFocus = remember(sections) { sections.associate { it.route to FocusRequester() } }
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
        // A new screen slides in from the right; going back, from the left.
        val depth = nav.stack.size
        var lastDepth by remember { mutableIntStateOf(depth) }
        val direction = remember(key) { if (depth < lastDepth) -1 else 1 }
        SideEffect { lastDepth = depth }
        holder.SaveableStateProvider(key) {
            MotionIn(key, offset = 48.dp * direction) {
                CompositionLocalProvider(LocalFocusReturn provides focusReturn) { FocusScreen { Screen(nav.current) } }
            }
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
                    // Right goes back to the item the screen had focused, not to whichever
                    // lines up with the menu entry.
                    .onPreviewKeyEvent { event ->
                        event.type == KeyEventType.KeyDown && event.key == Key.DirectionRight && focusReturn.restoreNow()
                    }
                    .selectableGroup()
                    // Opening the menu lands on where the listener is: the playing song on
                    // Now Playing, otherwise the current section.
                    .focusProperties {
                        onEnter = {
                            val target = if (nav.current == Route.NowPlaying && player.current != null) songFocus
                            else sectionFocus[nav.section]
                            if (requestedFocusDirection == FocusDirection.Left && target != null && target.requestFocus()) cancelFocusChange()
                        }
                    }
                    .focusGroup(),
                verticalArrangement = CenteredWithLastAtBottom,
            ) {
                // The playing song grows into the menu when playback starts and
                // keeps its last look while it shrinks away.
                val current = player.current
                var track by remember { mutableStateOf(current) }
                if (current != null) track = current
                AnimatedVisibility(
                    visible = current != null,
                    enter = expandVertically(tween(MotionMs, easing = FastOutSlowInEasing)) + fadeIn(tween(MotionMs)),
                    exit = shrinkVertically(tween(MotionMs)) + fadeOut(tween(MotionMs / 2)),
                ) {
                    val shownTrack = track ?: return@AnimatedVisibility
                    Column {
                        DrawerEntry(
                            selected = fullScreen,
                            label = shownTrack.title,
                            supporting = shownTrack.artist,
                            icon = null,
                            artwork = shownTrack.artworkUrl,
                            // A new song fades in rather than snapping.
                            modifier = Modifier.focusRequester(songFocus).motionIn(shownTrack.key, offset = (-12).dp),
                            onClick = {
                                // Already there: just hand focus back to the player.
                                if (nav.current == Route.NowPlaying) {
                                    focusReturn.tick++
                                }
                                else nav.push(Route.NowPlaying)
                            },
                        )
                        Spacer(Modifier.height(12.dp))
                    }
                }
                sections.forEach { section ->
                    DrawerEntry(
                        // On Now Playing the song is where the listener is, not the section behind it.
                        selected = !fullScreen && nav.section == section.route,
                        label = section.label,
                        icon = section.icon,
                        onClick = { nav.select(section.route) },
                        modifier = Modifier.focusRequester(sectionFocus.getValue(section.route)),
                    )
                }
                // Last, so it sits at the bottom of the menu.
                DrawerEntry(selected = false, label = "Switch user", icon = Icons.Person, onClick = switchUserMenu())
            }
        },
    ) {
        Box(Modifier.fillMaxSize().padding(start = if (fullScreen) 0.dp else RailWidth)) { KeyboardLift(content) }
    }
}

/**
 * Centres the side menu's entries on the screen with the last one at the
 * bottom, moving the rest up only when a playing song leaves too little room.
 */
private object CenteredWithLastAtBottom : Arrangement.Vertical {
    override val spacing = 8.dp

    override fun Density.arrange(totalSize: Int, sizes: IntArray, outPositions: IntArray) {
        if (sizes.isEmpty()) return
        val gap = spacing.roundToPx()
        val last = sizes.lastIndex
        val bottom = totalSize - sizes[last]
        val group = sizes.sum() - sizes[last] + gap * (last - 1).coerceAtLeast(0)
        var y = ((totalSize - group) / 2).coerceAtMost(bottom - gap - group).coerceAtLeast(0)
        for (i in 0 until last) {
            outPositions[i] = y
            y += sizes[i] + gap
        }
        outPositions[last] = bottom
    }
}

@Composable
private fun NavigationDrawerScope.DrawerEntry(
    selected: Boolean,
    label: String,
    icon: ImageVector?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    artwork: String? = null,
) {
    NavigationDrawerItem(
        selected = selected,
        onClick = onClick,
        modifier = modifier,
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
        Route.Discover -> DiscoverScreen()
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
