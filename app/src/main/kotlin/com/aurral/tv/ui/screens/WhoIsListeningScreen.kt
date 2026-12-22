package com.aurral.tv.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.aurral.tv.core.Session
import com.aurral.tv.ui.AurralColors
import com.aurral.tv.ui.Icons
import com.aurral.tv.ui.LocalApp
import com.aurral.tv.ui.LocalPlayer
import kotlinx.coroutines.delay

/**
 * Shown when the app opens with more than one user saved on this TV, so
 * whoever is listening plays and scrobbles as themselves.
 */
@Composable
fun WhoIsListeningScreen(current: Session, onDone: () -> Unit) {
    val app = LocalApp.current
    val player = LocalPlayer.current
    val accounts by app.store.accounts.collectAsState()
    val people = listOf(current) + accounts
    val severalServers = accounts.any { it.serverUrl != current.serverUrl }
    val firstFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        delay(80)
        runCatching { firstFocus.requestFocus() }
    }

    Column(
        Modifier.fillMaxSize().padding(horizontal = 96.dp, vertical = 64.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Who's listening?", style = MaterialTheme.typography.displaySmall)
        Spacer(Modifier.height(48.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(28.dp), contentPadding = PaddingValues(16.dp)) {
            items(people, key = { "${it.serverUrl}|${it.user?.id}|${it.user?.username}" }) { person ->
                val isCurrent = person === current
                PersonTile(
                    name = person.displayName,
                    detail = person.address.takeIf { severalServers && person.user != null },
                    icon = Icons.Person,
                    modifier = if (isCurrent) Modifier.focusRequester(firstFocus) else Modifier,
                ) {
                    if (!isCurrent) {
                        player.stop()
                        app.switchTo(person)
                    }
                    onDone()
                }
            }
            item("add") {
                PersonTile(name = "Add user", detail = null, icon = Icons.Add) {
                    player.stop()
                    // Without sign-in here, another user can only be on another server.
                    app.addUser(otherServer = current.user == null)
                    onDone()
                }
            }
        }
    }
}

@Composable
private fun PersonTile(name: String, detail: String?, icon: ImageVector, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(180.dp)) {
        Surface(
            onClick = onClick,
            modifier = modifier.size(160.dp),
            shape = ClickableSurfaceDefaults.shape(shape),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = AurralColors.Surface,
                contentColor = AurralColors.Subtle,
                focusedContainerColor = AurralColors.SurfaceHigh,
                focusedContentColor = AurralColors.Text,
            ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
            border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(3.dp, AurralColors.Brand), shape = shape)),
        ) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(icon, null, modifier = Modifier.size(72.dp))
            }
        }
        Spacer(Modifier.height(14.dp))
        Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        if (detail != null) {
            Text(detail, style = MaterialTheme.typography.bodySmall, color = AurralColors.Tertiary, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        }
    }
}
