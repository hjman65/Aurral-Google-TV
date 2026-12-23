package com.aurral.tv.ui.components

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.aurral.tv.core.AurralApi
import com.aurral.tv.core.behindText
import com.aurral.tv.core.softBackdrop
import com.aurral.tv.playback.artworkUrl
import com.aurral.tv.ui.AurralColors
import com.aurral.tv.ui.opaque
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Covers are blurred at this size; stretching them over the screen smooths them further. */
private const val COVER_PX = 64

/** The last cover made, for the next page that shows it: Now Playing and the page behind it share one. */
private class SoftCover(val url: String, val light: Boolean, val image: ImageBitmap)

private var lastCover: SoftCover? = null
private val making = Mutex()

private suspend fun softCover(context: Context, url: String, light: Boolean): ImageBitmap? = making.withLock {
    lastCover?.takeIf { it.url == url && it.light == light }?.let { return it.image }
    // Its pixels are read back, which one in the graphics card's memory doesn't allow.
    val request = ImageRequest.Builder(context).data(url).size(COVER_PX, COVER_PX).allowHardware(false).build()
    val image = SingletonImageLoader.get(context).execute(request).image ?: return null
    val soft = withContext(Dispatchers.Default) {
        val pixels = IntArray(COVER_PX * COVER_PX)
        image.toBitmap(COVER_PX, COVER_PX).getPixels(pixels, 0, COVER_PX, 0, 0, COVER_PX, COVER_PX)
        Bitmap.createBitmap(softBackdrop(pixels, COVER_PX, COVER_PX, light), COVER_PX, COVER_PX, Bitmap.Config.ARGB_8888).asImageBitmap()
    }
    lastCover = SoftCover(url, light, soft)
    soft
}

/** The primary color, softly lit from the top left and gone by the bottom right. */
@Composable
internal fun ColorBackdrop() {
    val tint = opaque(behindText(AurralColors.accentRgb, AurralColors.light))
    Box(Modifier.fillMaxSize().background(Brush.linearGradient(0f to tint, 0.85f to AurralColors.Background)))
}

/**
 * The colors of [artwork], blurred by the app itself, as Android 11 and older
 * can't. The last cover stays until the next is ready; without one, nothing is drawn.
 */
@Composable
internal fun CoverBackdrop(artwork: String?, api: AurralApi?) {
    val context = LocalContext.current
    val light = AurralColors.light
    val url = remember(artwork, api) { artworkUrl(api, artwork, 128) }
    // One already made is there from the start, rather than fading in each time a page opens.
    var cover by remember { mutableStateOf(lastCover?.takeIf { it.url == url && it.light == light }?.image) }
    LaunchedEffect(url, light) { cover = url?.let { softCover(context, it, light) } }
    Crossfade(cover, Modifier.fillMaxSize(), tween(1_200), label = "backdrop") { shown ->
        if (shown != null) Image(shown, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}
