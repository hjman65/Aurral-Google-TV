package com.aurral.tv.ui.components

import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.aurral.tv.data.friendly
import com.aurral.tv.ui.AurralColors
import com.aurral.tv.ui.Icons
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * A loading message. With [holdFocus], as on a page just opened, it keeps focus
 * while the page loads: the card that opened the page is gone, and focus would
 * otherwise fall to the side menu and open it. The page's primary item takes
 * focus from it once loaded.
 */
@Composable
fun Loading(modifier: Modifier = Modifier, label: String = "Loading…", holdFocus: Boolean = false) {
    val holder = remember { FocusRequester() }
    if (holdFocus) LaunchedEffect(Unit) { runCatching { holder.requestFocus() } }
    Box(
        modifier
            .fillMaxSize()
            .then(if (holdFocus) Modifier.focusRequester(holder).focusable() else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MaterialTheme.typography.titleMedium, color = AurralColors.Subtle)
    }
}

/** An error with a way to try again, which takes focus so the remote can reach it. */
@Composable
fun ErrorView(error: Throwable, onRetry: (() -> Unit)?, modifier: Modifier = Modifier) {
    val memory = LocalFocusMemory.current
    val before = remember { memory?.primary }
    val scope = rememberCoroutineScope()
    var focused by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf<Job?>(null) }
    // This goes away while it tries again, or once that worked, with the button in focus.
    DisposableEffect(memory) { onDispose { if (focused) memory?.startOverFrom(before) } }
    Column(
        modifier.fillMaxSize().padding(ScreenPadding),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(error.friendly(), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 640.dp))
        if (onRetry != null) {
            Spacer(Modifier.height(20.dp))
            ActionButton(
                "Try again", Icons.Refresh, onRetry, focusKey = "retry", primary = true,
                modifier = Modifier.onFocusChanged {
                    // It loses focus just before it goes, too. That is told from the listener moving off by this scope having ended.
                    leaving?.cancel()
                    if (it.hasFocus) focused = true else if (focused) leaving = scope.launch { withFrameNanos {}; focused = false }
                },
            )
        }
    }
}

@Composable
fun EmptyView(title: String, body: String? = null, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(ScreenPadding),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        if (body != null) {
            Spacer(Modifier.height(8.dp))
            Text(body, style = MaterialTheme.typography.bodyLarge, color = AurralColors.Subtle, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 640.dp))
        }
    }
}

/**
 * A text field that reads well from across the room and shows focus clearly.
 * Passwords are masked, showing the last character typed for a moment.
 */
@Composable
fun TextInput(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    password: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Done,
    onSubmit: () -> Unit = {},
    focusRequester: FocusRequester? = null,
    leading: androidx.compose.ui.graphics.vector.ImageVector? = null,
) {
    var focused by remember { mutableStateOf(false) }
    // The field keeps its own text state; callers keep a plain String.
    val state = rememberTextFieldState(value)
    val latestOnChange by rememberUpdatedState(onValueChange)
    // Texts reported to the caller that it hasn't handed back yet. A value that
    // is one of them is only the caller catching up, and copying it in would
    // undo keys typed since; any other value was changed outside the field
    // (cleared, upper-cased) and is copied in.
    val pending = remember { ArrayDeque<String>() }
    LaunchedEffect(value) {
        val echo = pending.indexOf(value)
        if (echo >= 0) {
            repeat(echo + 1) { pending.removeFirst() }
        } else {
            pending.clear()
            if (state.text.toString() != value) state.setTextAndPlaceCursorAtEnd(value)
        }
    }
    LaunchedEffect(state) {
        var last = state.text.toString()
        snapshotFlow { state.text.toString() }.collect {
            if (it != last) {
                last = it
                pending.addLast(it)
                latestOnChange(it)
            }
        }
    }

    val fieldModifier = modifier
        .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
        .onFocusChanged { focused = it.isFocused }
        .clearOfKeyboard()
    val textStyle = MaterialTheme.typography.titleMedium.copy(color = AurralColors.Text)
    val cursor = SolidColor(AurralColors.Brand)
    val keyboard = KeyboardOptions(
        keyboardType = if (password) KeyboardType.Password else keyboardType,
        imeAction = imeAction,
        autoCorrectEnabled = false,
    )
    val decorator = TextFieldDecorator { inner ->
        Row(
            Modifier
                .fillMaxWidth()
                .height(58.dp)
                .border(
                    BorderStroke(if (focused) 3.dp else 1.dp, if (focused) AurralColors.Brand else AurralColors.SurfaceHigh),
                    RoundedCornerShape(12.dp),
                )
                .padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leading != null) {
                Icon(leading, null, tint = AurralColors.Subtle, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(12.dp))
            }
            Box(Modifier.weight(1f)) {
                if (state.text.isEmpty()) Text(placeholder, style = MaterialTheme.typography.titleMedium, color = AurralColors.Tertiary)
                inner()
            }
        }
    }
    if (password) {
        BasicSecureTextField(
            state = state,
            modifier = fieldModifier,
            textStyle = textStyle,
            keyboardOptions = keyboard,
            onKeyboardAction = { onSubmit() },
            cursorBrush = cursor,
            decorator = decorator,
        )
    } else {
        BasicTextField(
            state = state,
            modifier = fieldModifier,
            textStyle = textStyle,
            keyboardOptions = keyboard,
            onKeyboardAction = { onSubmit() },
            lineLimits = TextFieldLineLimits.SingleLine,
            cursorBrush = cursor,
            decorator = decorator,
        )
    }
}

/** Short messages, such as "Added to queue", shown at the bottom for a few seconds. */
@Stable
class Toaster {
    var message by mutableStateOf<String?>(null)
        private set
    var serial by mutableIntStateOf(0)
        private set

    fun show(text: String) {
        message = text
        serial += 1
    }

    internal fun hide(at: Int) {
        if (serial == at) message = null
    }
}

@Composable
fun BoxScope.ToastHost(toaster: Toaster) {
    val message = toaster.message
    val serial = toaster.serial
    LaunchedEffect(serial) {
        // A longer message stays long enough to read.
        delay((message.orEmpty().length * 70L).coerceAtLeast(3_200))
        toaster.hide(serial)
    }
    AnimatedVisibility(
        visible = message != null,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 36.dp),
    ) {
        Text(
            message ?: "",
            style = MaterialTheme.typography.titleSmall,
            color = AurralColors.Text,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .widthIn(max = 720.dp)
                .background(AurralColors.SurfaceHigh, RoundedCornerShape(28.dp))
                .border(1.dp, AurralColors.Brand.copy(alpha = 0.5f), RoundedCornerShape(28.dp))
                .padding(horizontal = 26.dp, vertical = 14.dp),
        )
    }
}

private fun KeyEvent.isSelectKey() =
    key == Key.DirectionCenter || key == Key.Enter || key == Key.NumPadEnter || key == Key.ButtonA

/** For a dialog's first item. The dialog's window can take a while to be laid out on a busy TV, and refuses focus until then. */
private suspend fun FocusRequester.requestFocusOnceShown() {
    repeat(100) {
        delay(50)
        if (runCatching { requestFocus() }.getOrDefault(false)) return
    }
}

/** One choice of a long-press menu. */
data class MenuItem(val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector?, val action: () -> Unit)

/** Long-press menus, as one dialog for the whole app. */
@Stable
class MenuHost {
    var title by mutableStateOf<String?>(null)
        private set
    var items by mutableStateOf<List<MenuItem>>(emptyList())
        private set
    /** Label and value rows shown above the choices, as a song's About has. */
    var details by mutableStateOf<List<Pair<String, String>>>(emptyList())
        private set

    /** Goes up at each menu, so one opened from another starts on its own first choice. */
    internal var serial by mutableIntStateOf(0)
        private set

    internal class Prompt(val title: String, val placeholder: String, val initial: String, val confirm: String, val onText: (String) -> Unit)
    internal var prompt by mutableStateOf<Prompt?>(null)
        private set

    /** Asks for a line of text; [onText] gets it trimmed and never blank. */
    fun ask(title: String, placeholder: String, confirm: String, initial: String = "", onText: (String) -> Unit) {
        dismiss()
        prompt = Prompt(title, placeholder, initial, confirm, onText)
    }

    fun show(title: String, items: List<MenuItem>, details: List<Pair<String, String>> = emptyList()) {
        if (items.isEmpty()) return
        prompt = null
        serial += 1
        this.title = title
        this.items = items
        this.details = details
    }

    fun dismiss() {
        prompt = null
        title = null
        items = emptyList()
        details = emptyList()
    }
}

/** As many choices as fit one under another on a TV, below a title of two lines. */
private const val MENU_ROWS = 7

@Composable
fun MenuDialog(host: MenuHost) {
    host.prompt?.let { return PromptDialog(host, it) }
    val title = host.title ?: return
    val choices = remember(host.serial) { List(host.items.size) { FocusRequester() } }
    // Two columns when that lets every choice show. Longer still, as a list of playlists, scrolls.
    val inTwo = host.details.isEmpty() && host.items.size in MENU_ROWS + 1..2 * MENU_ROWS
    val rows = if (inTwo) (host.items.size + 1) / 2 else host.items.size
    // The menu opens while OK is still held from the long press. Until OK is
    // pressed afresh, its repeats and its release are swallowed, so letting go
    // doesn't choose the first item.
    var armed by remember(host.serial) { mutableStateOf(false) }
    // Long details scroll above the choices, which stay in view.
    val reading = remember(host.serial) { ScrollState(0) }
    val scope = rememberCoroutineScope()
    var chosen by remember(host.serial) { mutableIntStateOf(0) }
    fun read(key: Key): Boolean {
        val way = when {
            host.details.isEmpty() -> return false
            key == Key.DirectionDown && reading.canScrollForward -> 1
            key == Key.DirectionUp && chosen == 0 && reading.canScrollBackward -> -1
            else -> return false
        }
        scope.launch { reading.animateScrollBy(way * reading.viewportSize * 0.6f) }
        return true
    }
    @Composable
    fun Choice(index: Int) {
        val item = host.items[index]
        ActionButton(
            item.label,
            item.icon,
            onClick = {
                host.dismiss()
                item.action()
            },
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { if (it.hasFocus) chosen = index }
                .focusRequester(choices[index])
                .then(
                    if (!inTwo) Modifier else Modifier.focusProperties {
                        // Down goes through them all, on from the foot of one column to the head of the next.
                        up = choices.getOrElse(index - 1) { FocusRequester.Cancel }
                        down = choices.getOrElse(index + 1) { FocusRequester.Cancel }
                        left = if (index >= rows) choices[index - rows] else FocusRequester.Cancel
                        right = if (index < rows) choices[minOf(index + rows, choices.lastIndex)] else FocusRequester.Cancel
                    },
                ),
        )
    }
    Dialog(onDismissRequest = host::dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown && read(event.key)) return@onPreviewKeyEvent true
                    if (!event.isSelectKey()) return@onPreviewKeyEvent false
                    if (!armed && event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) armed = true
                    !armed
                }
                .padding(vertical = 24.dp)
                .width(if (inTwo) 800.dp else if (host.details.isEmpty()) 420.dp else 620.dp)
                .background(AurralColors.Surface, RoundedCornerShape(20.dp))
                .padding(vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, modifier = Modifier.padding(start = 26.dp, end = 20.dp, bottom = 2.dp))
            if (host.details.isNotEmpty()) {
                Column(
                    Modifier.weight(1f, fill = false).verticalScroll(reading).padding(start = 26.dp, end = 26.dp, bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    host.details.forEach { (label, value) ->
                        Row {
                            Text(label, style = MaterialTheme.typography.bodyMedium, color = AurralColors.Subtle, modifier = Modifier.width(150.dp))
                            Text(value, style = MaterialTheme.typography.bodyMedium, color = AurralColors.Text)
                        }
                    }
                }
            }
            // The sides and ends are padded inside, for the choice with focus to grow into.
            Row(
                (if (host.details.isEmpty()) Modifier.weight(1f, fill = false).verticalScroll(remember(host.serial) { ScrollState(0) }) else Modifier)
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                for (column in host.items.indices.chunked(rows)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) { column.forEach { Choice(it) } }
                }
            }
        }
    }
    LaunchedEffect(host.serial) {
        choices.first().requestFocusOnceShown()
    }
}

/** Asks for a line of text, such as a playlist's name. At the top of the screen, clear of the keyboard. */
@Composable
private fun PromptDialog(host: MenuHost, prompt: MenuHost.Prompt) {
    val field = remember(prompt) { FocusRequester() }
    var text by remember(prompt) { mutableStateOf(prompt.initial) }
    fun submit() {
        if (text.isBlank()) return
        host.dismiss()
        prompt.onText(text.trim())
    }
    Dialog(onDismissRequest = host::dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().padding(top = 36.dp), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.width(620.dp).background(AurralColors.Surface, RoundedCornerShape(20.dp)).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(prompt.title, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                TextInput(text, { text = it.take(100) }, prompt.placeholder, onSubmit = ::submit, focusRequester = field)
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    ActionButton(prompt.confirm, Icons.Check, ::submit, emphasized = true, enabled = text.isNotBlank())
                    ActionButton("Cancel", Icons.Close, host::dismiss)
                }
            }
        }
    }
    LaunchedEffect(prompt) {
        field.requestFocusOnceShown()
    }
}
