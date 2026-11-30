package com.pawmiaw.business

import android.animation.ValueAnimator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

//
//  Moving between days (or weeks), the same on every page (iOS DayGlide.swift): the day on
//  screen stays and fades a little while the next one is read, and the next one glides in from
//  its side once it is there: a later day from the right, an earlier one from the left. It starts
//  as faded as the other was left, so nothing is ever empty or blinks, and no spinner stands in
//  between.
//
//      var asked …                                   // the week changes it, and counts from it
//      var shown …                                   // set together with that day's data
//      WeekCard(…)                                   // outside: it answers at once
//      DayGlide(rememberDayGlide(shown, asked)) { …what the day shows… }
//
//  Until `shown` is `asked` the day can't be touched, so a page that could not read it must
//  show its error as that day, or go back to `shown`. Which answer to take: `LatestAnswer`.
//
//  Where something inside has to stay still (Home's week, in the header of the day it changes):
//  `DayGlideParts(…) { }` moves nothing itself, only each `MovesWithDay { }` inside it.
//

/** One move, which several parts of a page can share (Domicilio's list and the bar under it). */
class DayGlideState(
    /** The day asked for is being read: what is on screen is the one leaving. */
    val waiting: Boolean,
    internal val alpha: Animatable<Float, AnimationVector1D>,
    /** In dp. */
    internal val shift: Animatable<Float, AnimationVector1D>,
)

private val enteringEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

/**
 * - `shown`: the day whose content is on screen ("2026-11-30"; a week's first day), "" for none.
 * - `asked`: the day chosen.
 */
@Composable
fun rememberDayGlide(shown: String, asked: String): DayGlideState {
    // The phone's animations are off ("Remove animations", a scale of 0): the day changes in its place.
    val moves = ValueAnimator.areAnimatorsEnabled()
    val steps = remember { DayGlideSteps() }
    // Made with the new day, in the same composition: its first frame is already at its side.
    val start = remember(shown) { DayGlideRules.start(steps.arrive(shown), moves) }
    val alpha = remember(shown) { Animatable(start.alpha) }
    val shift = remember(shown) { Animatable(start.shift) }
    val waiting = DayGlideRules.waits(shown, asked)
    val target = DayGlideRules.target(shown, asked, moves)
    // From wherever it is to where it goes now, so a change of mind never leaves it halfway.
    LaunchedEffect(alpha, target) {
        val step = if (waiting) tween<Float>(DayGlideRules.LEAVING_MILLIS, easing = EaseOut)
        else tween(DayGlideRules.ENTERING_MILLIS, easing = enteringEasing)
        launch { alpha.animateTo(target.alpha, step) }
        launch { shift.animateTo(target.shift, step) }
    }
    return remember(waiting, alpha, shift) { DayGlideState(waiting, alpha, shift) }
}

/** Before showing a day that needs no reading (Home's today): the one on screen fades first. Cancelled when another is chosen. */
suspend fun waitForDayToLeave() = delay(DayGlideRules.leaving(moves = ValueAnimator.areAnimatorsEnabled()))

private val pressKeys = setOf(Key.Enter, Key.NumPadEnter, Key.DirectionCenter, Key.Spacebar)

/** The layer that moves, and what keeps a press from landing on the day that is leaving. */
@Composable
private fun Modifier.movesWith(state: DayGlideState): Modifier {
    val waiting = rememberUpdatedState(state.waiting)
    return this
        .graphicsLayer {
            alpha = state.alpha.value
            translationX = state.shift.value.dp.toPx()
        }
        // A press already under way when the day was asked for ends here, undone.
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (waiting.value) event.changes.forEach { it.consume() }
                }
            }
        }
        .onPreviewKeyEvent { waiting.value && it.key in pressKeys }
        // Nor can TalkBack act on the day that is leaving.
        .then(if (state.waiting) Modifier.clearAndSetSemantics {} else Modifier)
}

/**
 * A tap meant for the day that is coming never lands on the one that is leaving. It is over the
 * content, not on it, so the page still scrolls.
 */
@Composable
private fun BoxScope.WaitingCover(state: DayGlideState) {
    if (state.waiting) Box(Modifier.matchParentSize().pointerInput(Unit) {})
}

/** What a day shows, in a column. Only its layer moves: nothing inside is laid out or made again. */
@Composable
fun DayGlide(state: DayGlideState, modifier: Modifier = Modifier, spacing: Dp = 0.dp, content: @Composable ColumnScope.() -> Unit) {
    Box(modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().movesWith(state),
            verticalArrangement = Arrangement.spacedBy(spacing),
            content = content,
        )
        WaitingCover(state)
    }
}

private val LocalDayMove = compositionLocalOf<DayGlideState?> { null }

/** Moves nothing itself: each `MovesWithDay` inside does, and what is in none of them stays still and can be touched. */
@Composable
fun DayGlideParts(state: DayGlideState, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalDayMove provides state, content = content)
}

/**
 * A part of a page under `DayGlideParts` (iOS `.movesWithDay()`). Anywhere else it does nothing.
 * Its content is laid out as if this weren't here (`modifier` is its place: a weight).
 */
@Composable
fun MovesWithDay(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val state = LocalDayMove.current
    Box(modifier, propagateMinConstraints = true) {
        Box(if (state != null) Modifier.movesWith(state) else Modifier, propagateMinConstraints = true) {
            // It moves once: a part inside it would fade twice (and so would a sheet opened from it).
            CompositionLocalProvider(LocalDayMove provides null, content = content)
        }
        if (state != null) WaitingCover(state)
    }
}
