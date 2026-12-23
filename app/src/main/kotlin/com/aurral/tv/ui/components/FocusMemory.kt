package com.aurral.tv.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import kotlinx.coroutines.delay

/**
 * Remembers which item of a screen had focus, so Back lands on the card the
 * listener opened rather than at the top. On a screen's first visit the item
 * marked primary takes focus instead.
 */
class FocusMemory(var key: String?) {
    internal var settled = false
    /** Goes up each time the search for somewhere to put focus begins again. */
    internal var starts by mutableIntStateOf(0)
    internal var primary: FocusRequester? = null
    internal var last: FocusRequester? = null

    /** Has the primary item take focus again, as on a first visit. */
    fun startOver() {
        key = null
        last = null
        primary = null
        settled = false
        starts += 1
    }

    companion object {
        val saver: Saver<FocusMemory, String> = Saver(save = { it.key ?: "" }, restore = { FocusMemory(it.ifEmpty { null }) })
    }
}

val LocalFocusMemory = staticCompositionLocalOf<FocusMemory?> { null }

/** Bumping [tick] hands focus back to the item the current screen last had focused. */
class FocusReturn {
    var tick by mutableIntStateOf(0)

    /** Set by the screen showing: moves focus to its last focused item, if it can. */
    internal var restore: (() -> Boolean)? = null

    /** Focus to the current screen's last focused item now. False when there is none to go to. */
    fun restoreNow(): Boolean = restore?.invoke() == true
}

val LocalFocusReturn = staticCompositionLocalOf<FocusReturn?> { null }

/** Gives a screen its own focus memory, saved with the screen's state. */
@Composable
fun FocusScreen(content: @Composable () -> Unit) {
    val memory = rememberSaveable(saver = FocusMemory.saver) { FocusMemory(null) }
    // When the remembered item no longer exists, as after a refresh, the
    // primary item takes focus so the remote always has somewhere to start.
    LaunchedEffect(memory, memory.starts) {
        delay(if (memory.starts == 0) 700 else 50)
        // The primary item may arrive with data that is still loading.
        repeat(30) {
            if (memory.settled) return@LaunchedEffect
            val primary = memory.primary
            if (primary != null && runCatching { primary.requestFocus() }.getOrDefault(false)) {
                memory.settled = true
                return@LaunchedEffect
            }
            delay(300)
        }
    }
    val tick = LocalFocusReturn.current?.tick ?: 0
    LaunchedEffect(tick) {
        if (tick == 0) return@LaunchedEffect
        val target = memory.last ?: memory.primary ?: return@LaunchedEffect
        runCatching { target.requestFocus() }
    }
    // The side menu hands focus back through this, so Right returns to the item
    // left rather than whichever one lines up with the menu entry.
    val focusReturn = LocalFocusReturn.current
    DisposableEffect(focusReturn, memory) {
        val restore = {
            val target = memory.last ?: memory.primary
            target != null && runCatching { target.requestFocus() }.getOrDefault(false)
        }
        focusReturn?.restore = restore
        onDispose { if (focusReturn?.restore === restore) focusReturn.restore = null }
    }
    CompositionLocalProvider(LocalFocusMemory provides memory, content = content)
}

/**
 * Takes part in its screen's focus memory under [key]. [primary] marks where
 * focus starts on a first visit.
 */
fun Modifier.rememberFocus(key: String, primary: Boolean = false): Modifier = composed {
    val memory = LocalFocusMemory.current ?: return@composed this
    val requester = remember { FocusRequester() }
    if (primary) memory.primary = requester
    LaunchedEffect(key) {
        if (memory.settled) return@LaunchedEffect
        val restore = memory.key == key || (memory.key == null && primary)
        if (restore) {
            // Wait a frame so a lazy list has placed the item.
            delay(32)
            if (runCatching { requester.requestFocus() }.isSuccess) memory.settled = true
        }
    }
    focusRequester(requester).onFocusChanged {
        if (it.isFocused) {
            memory.key = key
            memory.last = requester
            memory.settled = true
        }
    }
}

/**
 * The side menu's entry for the section showing. Given as Left for the first
 * item of a centred row, which would otherwise go to a card lower on the left.
 */
val LocalMenuEntryFocus = staticCompositionLocalOf<FocusRequester?> { null }
