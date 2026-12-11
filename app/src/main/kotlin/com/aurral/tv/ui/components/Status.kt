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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.aurral.tv.data.friendly
import com.aurral.tv.ui.AurralColors
import com.aurral.tv.ui.Icons
import kotlinx.coroutines.delay

@Composable
fun Loading(modifier: Modifier = Modifier, label: String = "Loading…") {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(label, style = MaterialTheme.typography.titleMedium, color = AurralColors.Subtle)
    }
}

/** An error with a way to try again, which takes focus so the remote can reach it. */
@Composable
fun ErrorView(error: Throwable, onRetry: (() -> Unit)?, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().padding(ScreenPadding),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(error.friendly(), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 640.dp))
        if (onRetry != null) {
            Spacer(Modifier.height(20.dp))
            ActionButton("Try again", Icons.Refresh, onRetry, focusKey = "retry", primary = true)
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
                .background(if (focused) AurralColors.SurfaceHigh else AurralColors.Surface, RoundedCornerShape(12.dp))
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
        delay(3_200)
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
            modifier = Modifier
                .background(AurralColors.SurfaceHigh, RoundedCornerShape(50))
                .border(1.dp, AurralColors.Brand.copy(alpha = 0.5f), RoundedCornerShape(50))
                .padding(horizontal = 26.dp, vertical = 14.dp),
        )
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

    fun show(title: String, items: List<MenuItem>) {
        if (items.isEmpty()) return
        this.title = title
        this.items = items
    }

    fun dismiss() {
        title = null
        items = emptyList()
    }
}

@Composable
fun MenuDialog(host: MenuHost) {
    val title = host.title ?: return
    val first = remember(title) { FocusRequester() }
    Dialog(onDismissRequest = host::dismiss) {
        Column(
            Modifier
                .width(420.dp)
                .background(AurralColors.Surface, RoundedCornerShape(20.dp))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, modifier = Modifier.padding(start = 6.dp, bottom = 6.dp))
            host.items.forEachIndexed { index, item ->
                ActionButton(
                    item.label,
                    item.icon,
                    onClick = {
                        host.dismiss()
                        item.action()
                    },
                    modifier = Modifier.fillMaxWidth().then(if (index == 0) Modifier.focusRequester(first) else Modifier),
                )
            }
        }
    }
    LaunchedEffect(title) {
        delay(50)
        runCatching { first.requestFocus() }
    }
}
