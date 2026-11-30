package com.pawmiaw.business

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

//
//  Chips, pills and tags that wrap onto the next line when the row is full (iOS
//  FlowLayout.swift). The one wrapping layout of the app: `FlowLayout(spacing = 6.dp) { … }`.
//  Each piece keeps its own size (never wider than the row) and lines sit at the top.
//

@Composable
fun FlowLayout(
    spacing: Dp = 8.dp,
    /** Space between lines; the same as `spacing` unless given. */
    lineSpacing: Dp? = null,
    modifier: Modifier = Modifier,
    /** Each line in the middle: buttons under a centred message (an `EmptyState`'s). */
    centered: Boolean = false,
    content: @Composable () -> Unit,
) {
    Layout(content, modifier) { measurables, constraints ->
        val bounded = constraints.hasBoundedWidth
        val width = if (bounded) constraints.maxWidth else Int.MAX_VALUE
        val gap = spacing.roundToPx()
        val lineGap = (lineSpacing ?: spacing).roundToPx()
        val placeables = measurables.map { it.measure(Constraints(maxWidth = if (bounded) width else Constraints.Infinity)) }

        val positions = ArrayList<Pair<Int, Int>>(placeables.size)
        // Each one's line, and how wide each line is.
        val lineOf = ArrayList<Int>(placeables.size)
        val lineWidths = arrayListOf(0)
        var x = 0
        var y = 0
        var line = 0
        var widest = 0
        for (placeable in placeables) {
            val w = minOf(placeable.width, width)
            if (x > 0 && x + w > width) {
                y += line + lineGap
                x = 0
                line = 0
                lineWidths.add(0)
            }
            positions.add(x to y)
            lineOf.add(lineWidths.lastIndex)
            lineWidths[lineWidths.lastIndex] = x + w
            x += w + gap
            line = maxOf(line, placeable.height)
            widest = maxOf(widest, x - gap)
        }
        val reportedWidth = (if (bounded) constraints.maxWidth else widest).coerceIn(constraints.minWidth, constraints.maxWidth)
        val reportedHeight = (y + line).coerceIn(constraints.minHeight, constraints.maxHeight)
        layout(reportedWidth, reportedHeight) {
            placeables.forEachIndexed { index, placeable ->
                val (px, py) = positions[index]
                val start = if (centered) maxOf(0, (reportedWidth - lineWidths[lineOf[index]]) / 2) else 0
                placeable.placeRelative(start + px, py)
            }
        }
    }
}
