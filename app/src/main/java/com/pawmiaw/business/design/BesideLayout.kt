package com.pawmiaw.business

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * A page's work and its side cards: beside each other where there is room, one under the other on
 * a phone. One layout for both, not an `if`: when a folding phone opens or closes the cards only
 * move, so what is being written in them isn't lost.
 *
 * [side] is the side cards' width beside the work, which takes the rest; on a wider page they may
 * grow to [share] of it (0.33 is a third).
 */
@Composable
fun BesideLayout(
    beside: Boolean,
    side: Dp,
    modifier: Modifier = Modifier,
    share: Float = 0f,
    sideFirst: Boolean = false,
    spacing: Dp = 16.dp,
    cards: @Composable () -> Unit,
    work: @Composable () -> Unit,
) {
    Layout(contents = listOf(work, cards), modifier = modifier) { (works, sides), constraints ->
        val width = constraints.maxWidth
        val gap = spacing.roundToPx()
        val sideWidth = if (beside) maxOf(side.roundToPx(), (width * share).roundToInt()).coerceAtMost(width) else width
        val workWidth = if (beside) (width - sideWidth - gap).coerceAtLeast(0) else width
        val main = works.map { it.measure(Constraints.fixedWidth(workWidth)) }
        val aside = sides.map { it.measure(Constraints.fixedWidth(sideWidth)) }
        val mainHeight = main.maxOfOrNull { it.height } ?: 0
        val asideHeight = aside.maxOfOrNull { it.height } ?: 0
        val under = if (mainHeight > 0 && asideHeight > 0) mainHeight + gap else mainHeight
        layout(width, if (beside) maxOf(mainHeight, asideHeight) else under + asideHeight) {
            main.forEach { it.placeRelative(if (beside && sideFirst) sideWidth + gap else 0, 0) }
            aside.forEach { it.placeRelative(if (beside && !sideFirst) workWidth + gap else 0, if (beside) 0 else under) }
        }
    }
}

/** Balance the rows across the available width. Infinity stacks fields. */
@Composable
fun FilledGrid(minimum: Dp, spacing: Dp = 12.dp, stretch: Boolean = false,
               modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    FormGridLayout(minimum, spacing, stretch = stretch, modifier = modifier, content = content)
}

fun filledGridColumns(items: Int, fit: Int): Int {
    if (items <= 0 || fit <= 1) return 1
    val rows = (items + fit - 1) / fit
    return (items + rows - 1) / rows
}
