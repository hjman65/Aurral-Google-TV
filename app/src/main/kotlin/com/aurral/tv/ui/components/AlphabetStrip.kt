package com.aurral.tv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.aurral.tv.core.Alphabet
import com.aurral.tv.ui.AurralColors

/**
 * The alphabet down the right of a list sorted by name. Right from the list
 * lands on the letter the list is at, Up and Down pick another, and OK goes
 * there. Left goes back to [list]. It is one stop for the remote, not 27.
 */
@Composable
fun AlphabetStrip(
    current: Char,
    descending: Boolean,
    finding: Boolean,
    list: FocusRequester,
    onJump: (Char) -> Unit,
    modifier: Modifier = Modifier,
) {
    val letters = remember(descending) { if (descending) Alphabet.letters.reversed() else Alphabet.letters }
    var focused by remember { mutableStateOf(false) }
    var picked by remember { mutableIntStateOf(0) }
    val here = letters.indexOf(current)
    Column(
        modifier
            .width(24.dp)
            .fillMaxHeight()
            .background(if (focused) AurralColors.SurfaceHigh else AurralColors.Surface.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
            .onFocusChanged {
                if (it.isFocused && !focused) picked = here.coerceAtLeast(0)
                focused = it.isFocused
            }
            .focusProperties { left = list }
            .onKeyEvent { event ->
                val down = event.type == KeyEventType.KeyDown
                when (event.key) {
                    // Up from the top goes on to the filters.
                    Key.DirectionUp -> (picked > 0).also { if (it && down) picked -= 1 }
                    Key.DirectionDown -> { if (down && picked < letters.lastIndex) picked += 1; true }
                    Key.DirectionRight -> true
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                        if (down && event.nativeKeyEvent.repeatCount == 0 && !finding) onJump(letters[picked])
                        true
                    }
                    else -> false
                }
            }
            .semantics { contentDescription = "Jump to letter ${letters[picked]}" }
            .focusable()
            .padding(vertical = 6.dp),
        verticalArrangement = Arrangement.SpaceEvenly,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        letters.forEachIndexed { index, letter ->
            val chosen = focused && index == picked
            Box(Modifier.weight(1f).fillMaxWidth().zIndex(if (chosen) 1f else 0f), contentAlignment = Alignment.Center) {
                if (chosen) {
                    // Big enough to read from the sofa, beside the strip.
                    Box(
                        Modifier.requiredSize(if (finding) 132.dp else 56.dp, 56.dp).offset(x = if (finding) (-90).dp else (-52).dp)
                            .background(AurralColors.Brand, RoundedCornerShape(14.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            if (finding) "Finding $letter…" else "$letter",
                            style = if (finding) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineMedium,
                            color = androidx.compose.ui.graphics.Color.Black,
                            maxLines = 1,
                        )
                    }
                }
                Text(
                    "$letter",
                    fontSize = 11.sp,
                    lineHeight = 12.sp,
                    fontWeight = if (index == here || chosen) FontWeight.Bold else FontWeight.Medium,
                    color = when {
                        chosen -> AurralColors.Text
                        index == here -> AurralColors.Brand
                        else -> AurralColors.Subtle
                    },
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}
