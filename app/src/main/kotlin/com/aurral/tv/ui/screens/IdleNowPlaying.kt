package com.aurral.tv.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.aurral.tv.core.Track
import com.aurral.tv.data.IdleDrift
import com.aurral.tv.ui.Icons
import com.aurral.tv.ui.components.Artwork
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val DRIFT_EVERY_MS = 60_000L

/** Each way from the middle in turn, by one drift. */
private val spots = listOf(0 to 0, -1 to -1, 1 to 1, -1 to 1, 1 to -1)

/** How far that is, across and down. Even the most keeps everything on screen. */
private val IdleDrift.reach: Pair<Dp, Dp>
    get() = when (this) {
        IdleDrift.OFF -> 0.dp to 0.dp
        IdleDrift.SMALL -> 8.dp to 6.dp
        IdleDrift.MEDIUM -> 40.dp to 20.dp
        IdleDrift.LARGE -> 130.dp to 40.dp
    }

/**
 * Now Playing when nobody has touched the remote for a while: only the cover
 * and title, dimmed on black in the middle of the screen. They glide some
 * way ([drift]) every minute so nothing stays put long enough to mark the screen.
 * While [visible] the player fades to black, and then the cover and title fade in.
 */
@Composable
internal fun IdleNowPlaying(track: Track, visible: Boolean, drift: IdleDrift, brightness: Int) {
    val black = remember { Animatable(0f) }
    val content = remember { Animatable(0f) }
    LaunchedEffect(visible) {
        withContext(RealTime) {
            if (visible) {
                // One after the other: the player is gone before anything else appears.
                black.animateTo(1f, tween(2_500, easing = EaseInOut))
                delay(500)
                content.animateTo(1f, tween(4_000, easing = EaseInOut))
            } else {
                black.animateTo(0f, tween(400))
                content.snapTo(0f)
            }
        }
    }
    val shown by remember { derivedStateOf { black.value > 0f } }
    if (visible || shown) {
        IdleContent(
            track.title, track.artist, track.artworkUrl, drift, brightness,
            Modifier.graphicsLayer { alpha = black.value }, Modifier.graphicsLayer { alpha = content.value },
        )
    }
}

/** A TV set to hurry its animations still gets a slow fade: hurried, it looks like a jump. */
private object RealTime : MotionDurationScale {
    override val scaleFactor = 1f
}

/** The idle screen itself. [brightness] is in percent. */
@Composable
internal fun IdleContent(
    title: String,
    artist: String,
    artworkUrl: String?,
    drift: IdleDrift,
    brightness: Int,
    modifier: Modifier = Modifier,
    contentModifier: Modifier = Modifier,
    driftEveryMs: Long = DRIFT_EVERY_MS,
    driftMs: Int = 6_000,
) {
    var spot by remember { mutableIntStateOf(0) }
    LaunchedEffect(drift, driftEveryMs) {
        spot = 0
        while (drift != IdleDrift.OFF) {
            delay(driftEveryMs)
            spot = (spot + 1) % spots.size
        }
    }
    val x by animateDpAsState(drift.reach.first * spots[spot].first, tween(driftMs, easing = FastOutSlowInEasing), label = "idle x")
    val y by animateDpAsState(drift.reach.second * spots[spot].second, tween(driftMs, easing = FastOutSlowInEasing), label = "idle y")
    Box(modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        Column(
            contentModifier.offset { IntOffset(x.roundToPx(), y.roundToPx()) }.widthIn(max = 640.dp).alpha(brightness.coerceIn(10, 100) / 100f),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Artwork(artworkUrl, Modifier.size(300.dp), sizeHint = 340.dp, placeholder = Icons.Note, shape = RoundedCornerShape(16.dp))
            Spacer(Modifier.height(22.dp))
            Text(
                title,
                // On black in light mode too: this screen is there to be dark.
                color = Color.White,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(artist, color = Color.White, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
