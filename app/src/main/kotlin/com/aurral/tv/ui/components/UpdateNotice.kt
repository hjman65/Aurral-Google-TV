package com.aurral.tv.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.aurral.tv.data.Updater
import com.aurral.tv.ui.AurralColors
import com.aurral.tv.ui.Icons
import kotlinx.coroutines.delay

/** How long the notice stays, and how often a running app looks again. */
private const val SHOW_MS = 10_000L
private const val RECHECK_MS = 6 * 60 * 60_000L

/**
 * Looks for a new release when the app opens, and every few hours after, and
 * says so in the top-left corner for a few seconds. It never takes focus, so
 * the remote carries on with whatever the listener was doing.
 */
@Composable
fun BoxScope.UpdateNotice(updater: Updater) {
    LaunchedEffect(updater) {
        delay(4_000)
        while (true) {
            // Leave alone a check, download or install the listener started.
            val state = updater.state.value
            if (state is Updater.State.Idle || state is Updater.State.UpToDate) updater.check(quiet = true)
            delay(RECHECK_MS)
        }
    }

    val state by updater.state.collectAsState()
    // Each version is announced once per launch.
    var announced by remember { mutableStateOf<String?>(null) }
    var shown by remember { mutableStateOf<String?>(null) }
    val available = (state as? Updater.State.Available)?.version
    LaunchedEffect(available) {
        if (available == null || available == announced) return@LaunchedEffect
        announced = available
        shown = available
        delay(SHOW_MS)
        shown = null
    }

    AnimatedVisibility(
        visible = shown != null,
        enter = slideInHorizontally(tween(320, easing = FastOutSlowInEasing)) { -it / 2 } + fadeIn(tween(260)),
        exit = slideOutHorizontally(tween(220)) { -it / 2 } + fadeOut(tween(180)),
        modifier = Modifier.align(Alignment.TopStart).padding(start = 32.dp, top = 28.dp),
    ) {
        Row(
            Modifier
                .background(AurralColors.SurfaceHigh, RoundedCornerShape(18.dp))
                .border(1.dp, AurralColors.Brand.copy(alpha = 0.5f), RoundedCornerShape(18.dp))
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(Icons.Download, contentDescription = null, tint = AurralColors.Brand, modifier = Modifier.size(26.dp))
            Column {
                Text("Update available: Aurral TV ${announced.orEmpty()}", style = MaterialTheme.typography.titleSmall, color = AurralColors.Text)
                Text("Install it from Settings → About", style = MaterialTheme.typography.bodySmall, color = AurralColors.Subtle)
            }
        }
    }
}
