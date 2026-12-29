package com.pawmiaw.business

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

//
//  A choice of a TYPE/KIND/SERVICE (iOS OptionCards.swift; web `OptionCardGrid`, now
//  `FormChoices`): each option a `FormChoice` card on the form's grid — its hue mark, a Fredoka
//  title, a line under it, the tick once chosen, and why it can't be chosen in its footer.
//  `OptionCards` keeps its name for the sheets that use it; `FormChoices` (FormKit.kt) is the
//  same with checkboxes too.
//

class OptionCard<Value>(
    val value: Value,
    val title: String,
    val description: String? = null,
    val icon: String? = "circle",
    /** An older accent colour; the card's hue is the nearest one (`hue` wins when given). */
    val accent: Color = Theme.lime,
    /** Optional pill beside the title (e.g. "Recommended"). */
    val badge: String? = null,
    /** Shown but not choosable, with why. */
    val unavailableReason: String? = null,
    /** The card's own hue (a kind of room, a sex). */
    hue: Hue? = null,
    /** Under a dashed rule: a price, whether it is free. */
    val footer: String? = null,
    /** The mark's face instead of the icon: an emoji (a mood), or a photo URL (a location's picture). */
    val emoji: String? = null,
    val photoURL: String? = null,
) {
    val ownHue: Hue? = hue
    val id: Value get() = value
    val hue: Hue get() = ownHue ?: Hue.nearest(accent)
}

/** A choice that may be empty (`selection` null until a card is tapped). `invalid`: the cards take the coral edge. */
@Composable
fun <Value> OptionCards(
    options: List<OptionCard<Value>>,
    selection: MutableState<Value?>,
    invalid: Boolean = false,
    modifier: Modifier = Modifier,
    /** Picking moves the drawer on by itself (`FormChoices`). */
    confirms: Boolean = false,
) {
    FormChoices(options = options, selection = selection, invalid = invalid, modifier = modifier, confirms = confirms)
}

/** A choice that always has a value (iOS `OptionCards(options:selection:invalid:)` over a non-optional binding). */
@JvmName("OptionCardsRequired")
@Composable
fun <Value : Any> OptionCards(
    options: List<OptionCard<Value>>,
    selection: MutableState<Value>,
    invalid: Boolean = false,
    modifier: Modifier = Modifier,
    confirms: Boolean = false,
) {
    val optional = stateOf<Value?>({ selection.value }, { value -> if (value != null) selection.value = value })
    OptionCards(options, optional, invalid, modifier, confirms)
}
