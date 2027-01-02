package com.aurral.tv.ui.components

import androidx.compose.foundation.focusGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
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

    /** Set while an item asks for focus here, as opposed to a press or Android giving it. */
    internal var claiming = false
        private set

    /** Whether nothing here has had focus yet. */
    internal val unvisited get() = !settled && key == null

    /** Goes up each time the search for somewhere to put focus begins again. */
    internal var starts by mutableIntStateOf(0)
    internal var primary: FocusRequester? = null
    internal var last: FocusRequester? = null

    /** What stays when a list's only item goes, such as the buttons above it. */
    internal var fallback: FocusRequester? = null

    /** The item that has focus now, and the one it was given, for being primary or for being nearest, rather than chosen by the listener. */
    private var focused: String? = null
    private var given: String? = null

    /**
     * Asks for focus with [request], and settles only once an item has it. An
     * item just added can turn it down, and is then asked again.
     */
    internal fun claim(request: () -> Boolean): Boolean {
        claiming = true
        val taken = runCatching(request).getOrDefault(false)
        claiming = false
        if (taken) settled = true
        return taken
    }

    /**
     * Focus to the item under [key]. A row sends whoever enters it to its first
     * card, this [request] included; asked again from inside the row, it lands.
     */
    internal fun goTo(key: String, request: () -> Boolean): Boolean = request() && (focused == key || request())

    /** Whether the item under [key] has focus now, as it does again once a menu over it has closed. */
    internal fun isOn(key: String) = focused == key

    /** [claim] for the primary item. */
    internal fun claimPrimary(request: () -> Boolean): Boolean = claim(request).also { if (it) given = focused }

    /**
     * Whether the item under [key], just added, should ask for focus: it had it
     * last, or it is [primary] and the listener hasn't chosen another. That
     * holds when it arrives late too, as long as the primary item before it
     * still has the focus it was given.
     */
    internal fun wants(key: String, primary: Boolean): Boolean = when {
        settled -> primary && given != null && given == focused && given != key
        this.key == null -> primary
        else -> this.key == key
    }

    internal fun focusChanged(key: String, requester: FocusRequester, isFocused: Boolean) {
        if (isFocused) {
            // With nothing in focus yet, a press lands wherever is nearest. That isn't the listener
            // choosing, so the primary item can still take over.
            if (unvisited) given = key
            this.key = key
            last = requester
            settled = true
            // Moving off the item it was given is the listener choosing.
            if (key != given) given = null
            focused = key
        } else if (focused == key) {
            focused = null
        }
    }

    /** Where focus goes back to from the menu: the item the listener was on, or the primary one if they never chose. */
    internal val back: FocusRequester? get() = if (given != null) primary ?: last else last ?: primary

    /**
     * Moves focus off the item under [key], which is about to go, to one like
     * it beside it; else Android would look for something, and open the side
     * menu. [inPlace] says the items after it move up under other keys, as in a
     * numbered list, so only the one before stays as it is.
     */
    fun stepAside(key: String, inPlace: Boolean, move: (FocusDirection) -> Boolean) {
        if (this.key != key || focused != key) return
        val from = last ?: return
        val kind = key.substringBeforeLast(':')
        val ways = if (inPlace) listOf(FocusDirection.Up) else listOf(FocusDirection.Right, FocusDirection.Left, FocusDirection.Down, FocusDirection.Up)
        for (way in ways) {
            move(way)
            if (this.key != key && this.key?.substringBeforeLast(':') == kind) return
            runCatching { from.requestFocus() }
        }
        // The only one: the screen starts again on its first item.
        val stays = fallback
        startOver()
        // At once, before Android gives it to the side menu.
        if (stays != null) claim { stays.requestFocus() }
    }

    /** Has the primary item take focus again, as on a first visit. */
    fun startOver() {
        key = null
        last = null
        primary = null
        given = null
        settled = false
        starts += 1
    }

    /**
     * For when the item with focus goes away: focus starts over, from [primary],
     * the one there was before it. What comes in its place can still take it.
     */
    internal fun startOverFrom(primary: FocusRequester?) {
        startOver()
        this.primary = primary
        // At once, before Android gives it to the side menu.
        if (primary != null) claimPrimary { primary.requestFocus() }
    }

    companion object {
        val saver: Saver<FocusMemory, String> = Saver(save = { it.key ?: "" }, restore = { FocusMemory(it.ifEmpty { null }) })
    }
}

val LocalFocusMemory = staticCompositionLocalOf<FocusMemory?> { null }

/**
 * Gives focus back to the button a menu came from. A choice that changes the list under it
 * takes focus off the button, and the next press would then open the side menu.
 */
@Composable
fun rememberFocusGiver(): (FocusRequester) -> Unit {
    var chosenFrom by remember { mutableStateOf<FocusRequester?>(null) }
    LaunchedEffect(chosenFrom) {
        val button = chosenFrom ?: return@LaunchedEffect
        for (attempt in 1..20) {
            withFrameNanos {}
            if (runCatching { button.requestFocus() }.getOrDefault(false)) break
        }
        chosenFrom = null
    }
    return { chosenFrom = it }
}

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
            if (primary != null && memory.claimPrimary { primary.requestFocus() }) return@LaunchedEffect
            delay(300)
        }
    }
    val tick = LocalFocusReturn.current?.tick ?: 0
    LaunchedEffect(tick) {
        if (tick == 0) return@LaunchedEffect
        val target = memory.back ?: return@LaunchedEffect
        runCatching { target.requestFocus() }
    }
    // The side menu hands focus back through this, so Right returns to the item
    // left rather than whichever one lines up with the menu entry.
    val focusReturn = LocalFocusReturn.current
    DisposableEffect(focusReturn, memory) {
        val restore = {
            val target = memory.back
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
        // Wait a frame so a lazy list has placed the item; a busy TV can take several.
        repeat(10) {
            if (!memory.wants(key, primary)) return@LaunchedEffect
            delay(32)
            if (!memory.wants(key, primary)) return@LaunchedEffect
            val ask = { memory.goTo(key) { requester.requestFocus() } }
            val taken = if (primary) memory.claimPrimary(ask) else memory.claim(ask)
            if (taken) return@LaunchedEffect
        }
    }
    focusRequester(requester).onFocusChanged {
        memory.focusChanged(key, requester, it.isFocused)
    }
}

/**
 * On a screen's first visit, has focus start at the primary item, or nowhere
 * until that is known. A press before then, or Android as the app opens, would
 * give it to whatever is nearest, which may be further down and scroll the
 * primary item away.
 */
fun Modifier.startAtPrimary(): Modifier = composed {
    val memory = LocalFocusMemory.current ?: return@composed this
    focusProperties {
        onEnter = {
            if (memory.unvisited && !memory.claiming) {
                val primary = memory.primary
                // Cancelled only with nowhere to go: told that a move was cancelled, Android looks on
                // for something else to focus, and would take it off the primary item again.
                if (primary == null || !memory.claimPrimary { primary.requestFocus() }) cancelFocusChange()
            }
        }
    }.focusGroup()
}

/**
 * The side menu's entry for the section showing. Given as Left for the first
 * item of a centred row, which would otherwise go to a card lower on the left.
 */
val LocalMenuEntryFocus = staticCompositionLocalOf<FocusRequester?> { null }
