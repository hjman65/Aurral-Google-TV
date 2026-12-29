package com.aurral.tv.ui.components

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type

/**
 * Up and Down in a grid of covers, a row for each press and always in the same
 * column. Compose looks for the next row among what is laid out; with the
 * button held, a press often comes before that row is. It then lays out only
 * the row's first cover and goes to that, so focus jumped to the first column,
 * or the press did nothing. [first] is the place of the grid's first item in
 * the whole list, when more may be read in before it.
 */
class GridKeys internal constructor(private val state: LazyGridState, private val first: () -> Int) {
    private val covers = HashMap<Int, FocusRequester>()
    private var at: Int? = null

    /** For the grid itself. */
    val grid: Modifier = Modifier.onPreviewKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        when (event.key) {
            Key.DirectionDown -> move(1)
            Key.DirectionUp -> move(-1)
            else -> false
        }
    }

    /** For each item, by its [index] in the grid. */
    fun item(index: Int): Modifier = Modifier.composed {
        val place = first() + index
        val cover = remember { FocusRequester() }
        DisposableEffect(place) {
            covers[place] = cover
            onDispose { if (covers[place] === cover) covers.remove(place) }
        }
        focusRequester(cover).onFocusChanged { if (it.hasFocus) at = place else if (at == place) at = null }
    }

    /** False to leave the press to Compose, as at the grid's top and end. */
    private fun move(rows: Int): Boolean {
        val from = (at ?: return false) - first()
        val info = state.layoutInfo
        val columns = info.maxSpan
        val last = info.totalItemsCount - 1
        var to = from + rows * columns
        // A last row that is shorter: its last cover.
        if (to > last && last / columns > from / columns) to = last
        if (to !in 0..last) return false
        if (state.layoutInfo.visibleItemsInfo.none { it.index == to }) bring(to / columns, columns)
        return runCatching { covers[first() + to]?.requestFocus() }.getOrNull() == true
    }

    /** Scrolls just far enough for [row] to be laid out; focus going there then scrolls it to its place. */
    private fun bring(row: Int, columns: Int) {
        val info = state.layoutInfo
        val seen = info.visibleItemsInfo
        val top = seen.firstOrNull() ?: return
        val bottom = seen.last()
        val height = bottom.size.height
        val every = height + info.mainAxisItemSpacing
        if (row > bottom.index / columns) {
            val start = bottom.offset.y + (row - bottom.index / columns) * every
            state.dispatchRawDelta((start - info.viewportEndOffset + PEEK).coerceAtLeast(PEEK).toFloat())
        } else if (row < top.index / columns) {
            val end = top.offset.y - (top.index / columns - row) * every + height
            state.dispatchRawDelta((end - info.viewportStartOffset - PEEK).coerceAtMost(-PEEK).toFloat())
        }
    }

    private companion object {
        /** How much of a row is enough for it to be laid out, in pixels. */
        const val PEEK = 4
    }
}

@Composable
fun rememberGridKeys(state: LazyGridState, first: () -> Int = { 0 }): GridKeys = remember(state) { GridKeys(state, first) }
