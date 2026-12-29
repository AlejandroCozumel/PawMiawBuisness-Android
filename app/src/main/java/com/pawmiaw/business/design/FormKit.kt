package com.pawmiaw.business

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import coil.compose.AsyncImage
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

//
//  What goes inside a sheet (iOS FormKit.swift; web form-kit.tsx / form-kit.css). Every sheet
//  is made of these and draws none of its own:
//
//    FormFlow      the body: one gap between its blocks, a dashed rule between them
//    FormBlock     one question (who, what, when…): its colour and icon, its title, its answers
//    FormGrid      equal columns, as many as fit (one on a phone)
//    FormField     a field as a tile (Forms.kt): its mark, its name inside, its value
//    FormChoices   one of several as cards (or several of them, a `Set` selection)
//    FormToggle    on or off (ToggleRow draws through it)
//    FormFacts     what is already known, only to read
//    FormNotice    something to know, to check, wrong, or done
//    PetTile       a pet to choose, as a portrait
//    FormPhoto / FormPhotos (FormPhoto.kt), PhoneField, DayPicker, TimePicker
//
//  A question keeps its colour everywhere; `hue` is only for a choice that has its own (a kind
//  of room, a sex).
//

// MARK: - Questions

/** Each question has one colour and one icon in every sheet (web `FORM_QUESTIONS`), Lucide icons drawn by `Glyph`. */
enum class FormQuestion(val rawValue: String) {
    who("who"), contact("contact"), what("what"), `when`("when"), where("where"), staff("staff"),
    health("health"), price("price"), stock("stock"), save("save"), settings("settings"), notes("notes");

    val hue: Hue
        get() = when (this) {
            who, contact -> Hue.sky
            what -> Hue.lavender
            `when` -> Hue.butter
            where, stock -> Hue.mint
            staff, health -> Hue.teal
            price -> Hue.peach
            save, settings -> Hue.periwinkle
            notes -> Hue.grey
        }

    val icon: String
        get() = when (this) {
            who -> "user-round"
            contact -> "phone"
            what -> "clipboard-list"
            `when` -> "calendar-days"
            where -> "map-pin"
            staff -> "user-round-check"
            health -> "stethoscope"
            price -> "banknote"
            stock -> "package"
            save -> "check"
            settings -> "settings-2"
            notes -> "notebook-pen"
        }

    companion object {
        /** The question an older section's icon stands for, to give it that colour. */
        fun guess(icon: String?): FormQuestion? = when (icon) {
            "user-round", "users-round", "contact-round", "person", "person.fill", "person.2", "user-round-plus" -> who
            "phone", "mail", "message-square-text", "message-circle" -> contact
            "clipboard-list", "file-text", "receipt-text", "list", "zap", "scissors" -> what
            "calendar-days", "calendar-range", "calendar", "clock-3", "clock", "repeat", "history" -> `when`
            "map-pin", "house", "door-open", "earth", "building-2" -> where
            "user-round-check", "users" -> staff
            "stethoscope", "paw-print", "scale", "heart-pulse", "syringe", "pill" -> health
            "circle-dollar-sign", "banknote", "wallet", "credit-card" -> price
            "package", "boxes" -> stock
            "lock", "settings-2", "link-2", "shield" -> settings
            "notebook-pen", "paperclip", "sticky-note" -> notes
            else -> null
        }
    }
}

/** The hue of the block a piece sits in: a field or a photo without its own takes it (iOS `formHue`). */
val LocalFormHue = compositionLocalOf<Hue?> { null }

// MARK: - The mark

/**
 * The colour mark (web `.form-mark`): a 40 pt rounded chip washed in the hue at 30%, the icon in
 * the hue's ink (ink-strong in dark). A question's, a field's and a choice's are the same.
 * A choice may wear a face instead: an `emoji` (a mood) on the same wash, or a `photoURL` (a
 * location's picture, web `LocationThumb`) that fills the chip; the icon shows until it loads.
 */
@Composable
fun FormMark(
    icon: String,
    hue: Hue = Hue.sky,
    size: Dp = 40.dp,
    dimmed: Boolean = false,
    emoji: String? = null,
    photoURL: String? = null,
    modifier: Modifier = Modifier,
) {
    val dark = LocalIsDark.current
    val shape = RoundedCornerShape(Theme.chipRadius)
    Box(
        modifier
            .graphicsLayer { alpha = if (dimmed) 0.6f else 1f }
            .size(size)
            .background(Theme.wash(if (dimmed) Hue.grey.color else hue.color, 30.0), shape)
            .clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        val face = emoji.nonEmpty
        if (face != null) {
            Text(face, fontSize = (size.value * 0.52f).sp, lineHeight = (size.value * 0.62f).sp)
        } else {
            Glyph(icon, size * 0.46f, tint = if (dimmed) Theme.inkSoft else if (dark) Theme.inkStrong else hue.ink)
        }
        APIConfig.assetURL(photoURL)?.let { url ->
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                colorFilter = if (dimmed) ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }) else null,
                modifier = Modifier.size(size).clip(shape),
            )
        }
    }
}

// MARK: - Flow, block, grid

/** Inside a `FormFlow`, which rules its blocks apart itself (iOS `\.inFormFlow`): a `ModalSection` in it leaves out its own. */
val LocalInFormFlow = compositionLocalOf { false }

/** The body of a sheet (web `FormFlow`): its blocks 24 apart with a hairline between them (no dashes: the owner, 15 Dec 2026). */
@Composable
fun FormFlow(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val rules = remember { mutableStateOf(FloatArray(0)) }
    val color = Theme.borderSoft
    Layout(
        // The flow draws the rules: a `ModalSection` in it leaves out its own.
        { CompositionLocalProvider(LocalInFormFlow provides true, content = content) },
        modifier
            .fillMaxWidth()
            .drawBehind {
                val w = 1.dp.toPx()
                for (y in rules.value) drawLine(color, Offset(0f, y), Offset(size.width, y), strokeWidth = w)
            },
    ) { measurables, constraints ->
        val gap = 24.dp.roundToPx()
        val rule = 2.dp.roundToPx()
        val loose = constraints.copy(minHeight = 0)
        val placeables = measurables.map { it.measure(loose) }
        val ys = IntArray(placeables.size)
        val ruleYs = FloatArray((placeables.size - 1).coerceAtLeast(0))
        var y = 0
        placeables.forEachIndexed { index, placeable ->
            if (index > 0) {
                ruleYs[index - 1] = y + gap + rule / 2f
                y += gap * 2 + rule
            }
            ys[index] = y
            y += placeable.height
        }
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else (placeables.maxOfOrNull { it.width } ?: 0)
        rules.value = ruleYs
        layout(width, y.coerceAtLeast(constraints.minHeight)) {
            placeables.forEachIndexed { index, placeable -> placeable.place(0, ys[index]) }
        }
    }
}

/** iOS `FormBlock.sideBySide`. */
object FormBlock {
    /** Wider than the web's 46rem: the title goes beside the answers. */
    val sideBySide: Dp = 736.dp
}

/**
 * One question of a sheet (web `FormBlock`): the hue chip with its icon, the title (Fredoka 20)
 * and its hint, an `action` at the end of the title row (a photo, "Change"), and the answers under
 * it, 12 apart. Where the block is 736 or more wide (a tablet), the title stands in a 176 column
 * beside the answers, like the web's container query. Its pieces take its colour (`LocalFormHue`).
 */
@Composable
fun FormBlock(
    question: FormQuestion? = null,
    hue: Hue? = null,
    title: String,
    hint: String? = null,
    systemImage: String? = null,
    required: Boolean = false,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    // The block's colour: its question's, else the one given, else grey.
    val shownHue = question?.hue ?: hue ?: Hue.grey
    val mark = systemImage.nonEmpty ?: question?.icon
    // The drawer's title or its step already says it: not twice.
    if (action == null && hint.nonEmpty == null && title in LocalDrawerHeadings.current) {
        CompositionLocalProvider(LocalFormHue provides shownHue) {
            Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
        }
        return
    }
    CompositionLocalProvider(LocalFormHue provides shownHue) {
        BoxWithConstraints(modifier.fillMaxWidth()) {
            val wide = maxWidth >= FormBlock.sideBySide
            // What sits at the end of the title never pushes the title out (a removed photo's words wrap).
            val actionWidth = maxWidth * 0.42f
            if (wide) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.Top) {
                    Column(Modifier.width(176.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (mark != null) FormMark(mark, hue = shownHue)
                        BlockTitle(title, hint, required)
                        action?.invoke()
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
                }
            } else {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (mark != null) FormMark(mark, hue = shownHue)
                        BlockTitle(title, hint, required, Modifier.weight(1f))
                        if (action != null) Box(Modifier.widthIn(max = actionWidth)) { action() }
                    }
                    content()
                }
            }
        }
    }
}

@Composable
private fun BlockTitle(title: String, hint: String?, required: Boolean, modifier: Modifier = Modifier) {
    val coral = Theme.destructive
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.5.dp)) {
        Text(
            buildAnnotatedString {
                append(title)
                if (required) withStyle(SpanStyle(color = coral)) { append(" *") }
            },
            style = Theme.heading(20),
            color = Theme.inkStrong,
            modifier = Modifier.semantics { heading() },
        )
        hint.nonEmpty?.let { Text(it, style = Theme.text(12.8), color = Theme.inkSoft) }
    }
}

/**
 * Pieces in equal columns at least `minimum` wide, as many as fit, `spacing` between them both
 * ways (SwiftUI `LazyVGrid` with `.adaptive(minimum:)`); `columns` fixes how many. `stretch`: the
 * pieces of a row as tall as the tallest (cards). With nothing inside, nothing.
 */
@Composable
fun FormGridLayout(
    minimum: Dp = 208.dp,
    spacing: Dp = 12.dp,
    columns: Int? = null,
    stretch: Boolean = false,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Layout(content, modifier.fillMaxWidth()) { measurables, constraints ->
        if (measurables.isEmpty()) return@Layout layout(0, 0) {}
        val gap = spacing.roundToPx()
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else minimum.roundToPx()
        val fit = if (minimum == Dp.Infinity) 1 else ((width + gap) / (minimum.roundToPx() + gap)).coerceAtLeast(1)
        val count = (columns ?: filledGridColumns(measurables.size, fit)).coerceIn(1, measurables.size)
        val cell = ((width - gap * (count - 1)) / count).coerceAtLeast(0)
        val rows = measurables.chunked(count)
        val placed = rows.map { row ->
            if (stretch) {
                val tallest = row.maxOf { it.maxIntrinsicHeight(cell) }
                row.map { it.measure(Constraints.fixed(cell, tallest)) }
            } else {
                row.map { it.measure(Constraints(minWidth = cell, maxWidth = cell)) }
            }
        }
        val heights = placed.map { row -> row.maxOf { it.height } }
        val total = heights.sum() + gap * (heights.size - 1).coerceAtLeast(0)
        layout(width, total) {
            var y = 0
            placed.forEachIndexed { r, row ->
                row.forEachIndexed { c, placeable -> placeable.place(c * (cell + gap), y) }
                y += heights[r] + gap
            }
        }
    }
}

/**
 * Fields side by side (web `FormGrid`): equal columns at least 208 wide, as many as fit; one
 * column on a phone. 12 between them both ways.
 */
@Composable
fun FormGrid(minimum: Dp = 208.dp, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val compact = LocalSizeClass.current != SizeClass.regular
    FilledGrid(minimum = if (compact) Dp.Infinity else minimum, modifier = modifier, content = content)
}

// MARK: - Choices

/**
 * The tick of a chosen card (web `ChoiceTick`): a 24 circle, PAW Blue with a white edge and a
 * check when on, a grey ring when off.
 */
@Composable
fun ChoiceTick(on: Boolean, invalid: Boolean = false, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(24.dp)
            .background(if (on) Theme.blue else Theme.surface, CircleShape)
            .border(Theme.borderWidth, if (on) Theme.surface else if (invalid) Theme.destructive else Theme.borderStrong, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (on) Glyph("check", 14.dp, tint = Theme.onBlue)
    }
}

/**
 * One of several as a card (web `FormChoice`): its mark, a Fredoka title, a line under it and the
 * tick; chosen = a PAW Blue edge on its hue at 12%. A card that can't be chosen is dashed on the
 * muted ground, its mark grey, and says why in its footer (under a hairline: a price, whether
 * it is free, why it can't be chosen).
 */
@Composable
fun FormChoice(
    title: String,
    detail: String? = null,
    icon: String? = null,
    /** A face for the mark instead of the icon (a mood's emoji), or a photo that fills it (a location's). */
    emoji: String? = null,
    photoURL: String? = null,
    hue: Hue? = null,
    badge: String? = null,
    selected: Boolean,
    multiple: Boolean = false,
    disabled: Boolean = false,
    invalid: Boolean = false,
    /** The mark over the title, for several side by side on a phone (the words get the whole card). */
    markOver: Boolean = false,
    modifier: Modifier = Modifier,
    onSelect: () -> Unit,
    footer: (@Composable RowScope.() -> Unit)? = null,
) {
    val shownHue = hue ?: LocalFormHue.current ?: Hue.sky
    val shape = RoundedCornerShape(Theme.boxRadius)
    val motion = tween<Color>(160, easing = EaseOut)
    val fill by animateColorAsState(
        if (disabled) Theme.surfaceMuted else if (selected) Theme.wash(shownHue.color, 12.0) else Theme.surface, motion, label = "fill",
    )
    val edge by animateColorAsState(if (selected) Theme.blue else if (invalid) Theme.destructive else Theme.borderSoft, motion, label = "edge")
    val isEnabled = !disabled && LocalIsEnabled.current
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier
            .clip(shape)
            .background(fill, shape)
            .then(if (disabled) Modifier.dashedBorder(Theme.borderWidth, edge, Theme.boxRadius, 5.dp, 4.dp) else Modifier.border(Theme.borderWidth, edge, shape))
            .then(
                if (multiple) Modifier.toggleable(selected, interaction, null, isEnabled, Role.Checkbox) { onSelect() }
                else Modifier.selectable(selected, interaction, null, isEnabled, Role.RadioButton, onSelect)
            ),
    ) {
        val mark: (@Composable () -> Unit)? = if (icon.nonEmpty != null || emoji.nonEmpty != null || photoURL.nonEmpty != null) {
            { FormMark(icon.nonEmpty ?: "map-pin", hue = shownHue, dimmed = disabled, emoji = emoji, photoURL = photoURL) }
        } else {
            null
        }
        val tick: @Composable () -> Unit = {
            ChoiceTick(on = selected, invalid = invalid, modifier = Modifier.graphicsLayer { alpha = if (selected || (multiple && !disabled)) 1f else 0f })
        }
        val words: @Composable () -> Unit = {
            FlowLayout(spacing = 8.dp) {
                Text(title, style = Theme.heading(16), color = Theme.inkStrong)
                badge.nonEmpty?.let { Chip(it, color = shownHue.color, percent = 24.0, dot = true, size = Chip.Size.small) }
            }
            detail.nonEmpty?.let { Text(it, style = Theme.text(12), color = Theme.inkSoft) }
        }
        if (markOver && mark != null) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    mark()
                    tick()
                }
                words()
            }
        } else {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                mark?.invoke()
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) { words() }
                tick()
            }
        }
        if (footer != null) {
            StitchedDivider()
            CompositionLocalProvider(LocalTextStyle provides Theme.text(12, FontWeight.SemiBold), LocalContentColor provides Theme.inkSoft) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    content = footer,
                )
            }
        }
    }
}

/** The cards of `FormChoices`, for any of its three selections. */
@Composable
private fun <Value> FormChoicesGrid(
    options: List<OptionCard<Value>>,
    multiple: Boolean,
    isOn: (Value) -> Boolean,
    pick: (Value) -> Unit,
    invalid: Boolean,
    minimum: Dp,
    stacked: Boolean,
    modifier: Modifier,
    clears: Boolean = false,
    confirms: Boolean = false,
) {
    // Picking moves the drawer on by itself: the chosen card shows it was chosen first, and the
    // selection is only set after that beat (web `useSelectionConfirm`).
    var confirming by remember { mutableStateOf<OptionCard<Value>?>(null) }
    val scale = remember { Animatable(1f) }
    val ring = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val blue = Theme.blue
    val passedOver by animateFloatAsState(if (confirming == null) 1f else 0.4f, tween(180, easing = EaseOut), label = "passed over")
    fun choose(option: OptionCard<Value>) {
        if (!confirms) return pick(option.value)
        // The first tap counts: another card can't be picked while this one is being shown.
        if (confirming != null) return
        confirming = option
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        scope.launch {
            scale.animateTo(0.965f, tween(90))
            scale.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = 500f))
        }
        scope.launch {
            ring.animateTo(1f, tween(140))
            ring.animateTo(0f, tween(320))
        }
        scope.launch {
            delay(450)
            pick(option.value)
            confirming = null
        }
    }
    FilledGrid(minimum = if (stacked) Dp.Infinity else minimum, stretch = true, modifier = modifier) {
        options.forEach { option ->
            val picked = confirming?.value == option.value && confirming != null
            val on = if (confirming != null) picked else isOn(option.value)
            val reason = option.unavailableReason.nonEmpty
            val footer: (@Composable RowScope.() -> Unit)? = when {
                reason != null -> { { Glyph("info", 13.dp); Text(reason, Modifier.weight(1f)) } }
                option.footer.nonEmpty != null -> { { Text(option.footer ?: "") } }
                else -> null
            }
            val hint = reason ?: if (on && clears) L("Tap again to clear") else null
            FormChoice(
                title = option.title,
                detail = option.description,
                icon = option.icon,
                emoji = option.emoji,
                photoURL = option.photoURL,
                hue = option.hue,
                badge = option.badge,
                selected = on,
                multiple = multiple,
                disabled = reason != null && !on,
                invalid = invalid && !on,
                onSelect = { choose(option) },
                footer = footer,
                modifier = (if (hint != null) Modifier.semantics { stateDescription = hint } else Modifier)
                    .then(if (confirms) Modifier.pickedPulse(picked, blue, { scale.value }, { ring.value }, { passedOver }) else Modifier),
            )
        }
    }
}

/**
 * The card just picked: it gives under the finger, comes back with a soft blue ring, and the others
 * step back (web `.selection-confirm-blink`). With the phone's animations off, only the choice shows.
 */
private fun Modifier.pickedPulse(picked: Boolean, blue: Color, scale: () -> Float, ring: () -> Float, passedOver: () -> Float): Modifier = this
    .graphicsLayer {
        if (picked) { scaleX = scale(); scaleY = scale() } else alpha = passedOver()
    }
    .drawBehind {
        if (!picked || ring() <= 0f) return@drawBehind
        val out = 2.5.dp.toPx()
        drawRoundRect(
            blue.copy(alpha = ring() * 0.35f), topLeft = Offset(-out, -out), size = Size(size.width + out * 2, size.height + out * 2),
            cornerRadius = CornerRadius(Theme.boxRadius.toPx() + out), style = Stroke(5.dp.toPx()),
        )
    }

/**
 * Several `FormChoice` cards on the form's grid (web `FormChoices`): exactly one chosen (a
 * `Value?` selection here, a `Value` one below), or any of them (a `Set<Value>`, checkboxes).
 * Options are `OptionCard`s: title, description, icon (or an emoji, or a photo), a hue (or an
 * older accent colour), a badge, a footer, and why one can't be chosen. `minimum`: the narrowest
 * a card gets before the row wraps (web 13rem); `stacked`: one under another even where two would
 * fit. With a `Value?` selection and `allowsClear`, a second tap on the chosen card clears it
 * (the app only: the web's radios don't).
 */
@Composable
fun <Value> FormChoices(
    options: List<OptionCard<Value>>,
    selection: MutableState<Value?>,
    allowsClear: Boolean = false,
    invalid: Boolean = false,
    minimum: Dp = 208.dp,
    stacked: Boolean = false,
    modifier: Modifier = Modifier,
    /** Picking moves the drawer on by itself: the pick is shown for a beat before it is set. */
    confirms: Boolean = false,
) {
    FormChoicesGrid(
        options, false, { selection.value == it },
        { value -> selection.value = if (allowsClear && selection.value == value) null else value },
        invalid, minimum, stacked, modifier, clears = allowsClear, confirms = confirms,
    )
}

/** Exactly one, always chosen. */
@JvmName("FormChoicesRequired")
@Composable
fun <Value : Any> FormChoices(
    options: List<OptionCard<Value>>,
    selection: MutableState<Value>,
    invalid: Boolean = false,
    minimum: Dp = 208.dp,
    stacked: Boolean = false,
    modifier: Modifier = Modifier,
) {
    FormChoicesGrid(options, false, { selection.value == it }, { selection.value = it }, invalid, minimum, stacked, modifier)
}

/** Checkboxes: any of them, none included. */
@JvmName("FormChoicesSet")
@Composable
fun <Value> FormChoices(
    options: List<OptionCard<Value>>,
    selection: MutableState<Set<Value>>,
    invalid: Boolean = false,
    minimum: Dp = 208.dp,
    stacked: Boolean = false,
    modifier: Modifier = Modifier,
) {
    FormChoicesGrid(
        options, true, { it in selection.value },
        { value -> selection.value = if (value in selection.value) selection.value - value else selection.value + value },
        invalid, minimum, stacked, modifier,
    )
}

// MARK: - On or off

/**
 * On or off (web `FormToggle`): the whole tile is the switch, washed in its hue once it is on.
 * `ToggleRow` draws through it.
 */
@Composable
fun FormToggle(
    label: String,
    detail: String? = null,
    icon: String? = null,
    hue: Hue? = null,
    isOn: MutableState<Boolean>,
    modifier: Modifier = Modifier,
) {
    val shownHue = hue ?: LocalFormHue.current ?: Hue.sky
    val shape = RoundedCornerShape(Theme.boxRadius)
    val motion = tween<Color>(160, easing = EaseOut)
    val on = isOn.value
    val fill by animateColorAsState(if (on) Theme.wash(shownHue.color, 12.0) else Theme.surface, motion, label = "fill")
    val edge by animateColorAsState(if (on) Theme.mix(shownHue.color, 75.0, Theme.borderSoft) else Theme.borderSoft, motion, label = "edge")
    val isEnabled = LocalIsEnabled.current
    PMSwitchStyle(
        isOn = isOn,
        modifier = modifier
            .graphicsLayer { alpha = if (isEnabled) 1f else 0.6f }
            .heightIn(min = 68.dp)
            .background(fill, shape)
            .border(Theme.borderWidth, edge, shape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            icon.nonEmpty?.let { FormMark(it, hue = shownHue) }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(label, style = Theme.text(14.4, FontWeight.SemiBold), color = Theme.inkStrong)
                detail.nonEmpty?.let { Text(it, style = Theme.text(12), color = Theme.inkSoft) }
            }
        }
    }
}

// MARK: - Counts

/**
 * A whole number with − and + (web `CountStepper` in a `FormField`): the tile with its mark and
 * name, the value (or `text(value)`, "6 visits in all") in it, the two round buttons at its end.
 * It never goes under `range`'s first or over its last; TalkBack reads it as a stepper.
 */
@Composable
fun FormStepper(
    label: String,
    value: MutableState<Int>,
    range: IntRange,
    icon: String? = "hash",
    hue: Hue? = null,
    hint: String? = null,
    key: String? = null,
    form: FormState? = null,
    modifier: Modifier = Modifier,
    text: ((Int) -> String)? = null,
) {
    val shown = text?.invoke(value.value) ?: "${value.value}"
    fun step(by: Int) {
        value.value = (value.value + by).coerceIn(range.first, range.last)
        if (key != null) form?.clear(key)
    }
    FormField(label = label, key = key, hint = hint, form = form, icon = icon, hue = hue, modifier = modifier) {
        // One value in the tile: it lays out as a field's (mark, name, value).
        val tile = LocalFormTile.current
        val owner = remember { Any() }
        if (tile != null) {
            SideEffect { tile.report(owner, FormTileReport()) }
            DisposableEffect(tile) { onDispose { tile.remove(owner) } }
        }
        Row(
            Modifier.fillMaxWidth().semantics {
                stateDescription = shown
                progressBarRangeInfo = ProgressBarRangeInfo(value.value.toFloat(), range.first.toFloat()..range.last.toFloat(), (range.last - range.first - 1).coerceAtLeast(0))
                setProgress { target -> val next = target.roundToInt().coerceIn(range.first, range.last); step(next - value.value); true }
            },
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AnimatedContent(shown, Modifier.weight(1f), transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(160)) }, label = "count") { words ->
                Text(words, style = Theme.text(15, FontWeight.Bold).copy(fontFeatureSettings = "tnum"), color = Theme.inkStrong)
            }
            Disabled(value.value <= range.first) {
                IconCircleButton(systemImage = "minus", label = L("Fewer")) { step(-1) }
            }
            Disabled(value.value >= range.last) {
                IconCircleButton(systemImage = "plus", label = L("More")) { step(1) }
            }
        }
    }
}

// MARK: - Facts

/**
 * One fact to read in `FormFacts`. An empty value leaves it out. The value can be a view (web
 * `value: ReactNode`): a coloured dot before the words, a chip beside them. `content` is drawn
 * instead of `value` (always shown); its text style is the fact's (15.2 bold), it can set its own.
 */
data class FormFact(
    val label: String,
    val value: String?,
    val icon: String? = null,
    val hue: Hue? = null,
    val content: (@Composable () -> Unit)? = null,
) {
    val id: String get() = label

    /** A fact whose value is a view (Swift `init(_:icon:hue:content:)`). */
    constructor(label: String, icon: String? = null, hue: Hue? = null, content: @Composable () -> Unit) :
        this(label, null, icon, hue, content)
}

/**
 * What is already known, only to read (web `FormFacts`): a field's shape without its border, on
 * the muted ground, on the form's grid. Facts without a value are left out; none, nothing.
 */
@Composable
fun FormFacts(items: List<FormFact?>, minimum: Dp = 208.dp, modifier: Modifier = Modifier) {
    val shown = items.filterNotNull().filter { it.content != null || it.value.nonEmpty != null }
    if (shown.isEmpty()) return
    val blockHue = LocalFormHue.current
    FilledGrid(minimum = minimum, stretch = true, modifier = modifier) {
        shown.forEach { fact ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 68.dp)
                    .background(Theme.surfaceMuted, RoundedCornerShape(Theme.boxRadius))
                    .semantics(mergeDescendants = true) {}
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                fact.icon.nonEmpty?.let { FormMark(it, hue = fact.hue ?: blockHue ?: Hue.sky) }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(fact.label, style = Theme.text(12, FontWeight.SemiBold), color = Theme.inkSoft)
                    val content = fact.content
                    if (content != null) {
                        CompositionLocalProvider(LocalTextStyle provides Theme.text(15.2, FontWeight.Bold), LocalContentColor provides Theme.inkStrong) { content() }
                    } else {
                        Text(fact.value ?: "", style = Theme.text(15.2, FontWeight.Bold), color = Theme.inkStrong)
                    }
                }
            }
        }
    }
}

// MARK: - Notices

/** iOS `FormNotice.Tone`. */
object FormNotice {
    enum class Tone {
        info, warn, danger, good;

        val color: Color
            @Composable get() = when (this) {
                info -> Hue.sky.color
                warn -> Theme.mango
                danger -> Theme.destructive
                good -> Hue.mint.color
            }

        val icon: String
            get() = when (this) {
                info -> "info"
                warn, danger -> "triangle-alert"
                good -> "circle-check"
            }

        companion object {
            /** The same tone as a `NoticeCard`'s (Swift `Tone(_:)`). */
            fun of(tone: NoticeCard.Tone): Tone = when (tone) {
                NoticeCard.Tone.info, is NoticeCard.Tone.custom -> info
                NoticeCard.Tone.warning -> warn
                NoticeCard.Tone.problem -> danger
                NoticeCard.Tone.success, NoticeCard.Tone.lime -> good
            }
        }
    }
}

/**
 * Something to know (`info`), to check (`warn`), wrong or unsafe (`danger`), or done (`good`)
 * (web `FormNotice`): the tone washed at 14% behind the words, its icon in the tone's 60% mix.
 * Inside a sheet's body; a page's notices stay `NoticeCard`. Under the words it can hold its own
 * `content` (a list, a link button), 8 apart, in 14 pt; `action` sits at the end.
 */
@Composable
fun FormNotice(
    tone: FormNotice.Tone = FormNotice.Tone.info,
    title: String? = null,
    message: String? = null,
    icon: String? = null,
    modifier: Modifier = Modifier,
    content: (@Composable ColumnScope.() -> Unit)? = null,
    action: (@Composable () -> Unit)? = null,
) {
    val color = tone.color
    Row(
        modifier
            .fillMaxWidth()
            .background(if (tone == FormNotice.Tone.danger) Theme.coralWash else Theme.wash(color, 14.0), RoundedCornerShape(Theme.boxRadius))
            .then(if (tone == FormNotice.Tone.danger) Modifier.border(Theme.borderWidth, Theme.destructive.copy(alpha = 0.55f), RoundedCornerShape(Theme.boxRadius)) else Modifier)
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Glyph(icon.nonEmpty ?: tone.icon, 20.dp, tint = Theme.mix(color, 60.0, Theme.inkStrong))
        // Words only read as one; a notice with its own buttons keeps them reachable.
        Column(
            Modifier.weight(1f).then(if (content == null) Modifier.semantics(mergeDescendants = true) {} else Modifier),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            title.nonEmpty?.let { Text(it, style = Theme.text(14, FontWeight.Bold), color = Theme.inkStrong) }
            message.nonEmpty?.let { Text(it, style = Theme.text(14), color = Theme.inkStrong) }
            if (content != null) {
                CompositionLocalProvider(LocalTextStyle provides Theme.text(14), LocalContentColor provides Theme.inkStrong) {
                    Column(
                        Modifier.padding(top = if (title.nonEmpty != null || message.nonEmpty != null) 6.dp else 0.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        content = content,
                    )
                }
            }
        }
        action?.invoke()
    }
}

// MARK: - Pets

/** iOS `PetTile.grid`. */
object PetTile {
    /** The pets' grid (web `.form-pets`): as many columns of at least 144 as fit (`FormGridLayout(minimum = PetTile.grid)`). */
    val grid: Dp = 144.dp
}

/**
 * A pet to choose, as a portrait (web `PetTile`): the big face (ringed in PAW Blue once chosen,
 * the tick on its corner), the name in Fredoka, "Dog · Beagle", and a note (red when it says why
 * it can't be chosen: `alarm`). On a `FormGridLayout(minimum = PetTile.grid)`.
 */
@Composable
fun PetTile(
    name: String,
    species: String? = null,
    photoURL: String? = null,
    detail: String,
    note: String? = null,
    alarm: Boolean = false,
    selected: Boolean,
    multiple: Boolean = false,
    disabled: Boolean = false,
    modifier: Modifier = Modifier,
    action: () -> Unit,
) {
    val shape = RoundedCornerShape(Theme.boxRadius)
    val isEnabled = !disabled && LocalIsEnabled.current
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier
            .background(if (disabled) Theme.surfaceMuted else if (selected) Theme.wash(Hue.sky.color, 12.0) else Theme.surface, shape)
            .then(
                if (disabled) Modifier.dashedBorder(Theme.borderWidth, Theme.borderSoft, Theme.boxRadius, 5.dp, 4.dp)
                else Modifier.border(Theme.borderWidth, if (selected) Theme.blue else Theme.borderSoft, shape)
            )
            .clip(shape)
            .then(
                if (multiple) Modifier.toggleable(selected, interaction, null, isEnabled, Role.Checkbox) { action() }
                else Modifier.selectable(selected, interaction, null, isEnabled, Role.RadioButton, action)
            )
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 12.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box {
            PetAvatar(name = name, species = species, photoURL = photoURL, size = 72.dp)
            if (selected) Box(Modifier.size(72.dp).border(3.dp, Theme.blue, CircleShape))
            if (selected || multiple) ChoiceTick(on = selected, modifier = Modifier.align(Alignment.BottomEnd).offset(x = 4.dp, y = 4.dp))
        }
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(name, style = Theme.heading(16), color = Theme.inkStrong, textAlign = TextAlign.Center)
            Text(detail, style = Theme.text(12), color = Theme.inkSoft, textAlign = TextAlign.Center)
            note.nonEmpty?.let {
                Text(it, style = Theme.text(12, FontWeight.SemiBold), color = if (alarm) Theme.destructive else Theme.inkSoft, textAlign = TextAlign.Center)
            }
        }
    }
}

/** A pet from the client picker, with the line its sheet puts under it (`note`: the words, and whether it can't be chosen). */
@Composable
fun PetTile(
    pet: PickedPet,
    chosen: Boolean,
    several: Boolean,
    note: Pair<String, Boolean>?,
    modifier: Modifier = Modifier,
    action: () -> Unit,
) {
    PetTile(
        name = pet.name,
        species = pet.petSpecies,
        photoURL = pet.photoUrl,
        detail = listOfNotNull(PickerSpecies.label(pet.petSpecies), pet.petBreed.nonEmpty).joinToString(" · ").nonEmpty ?: L("Pet profile"),
        note = note?.first,
        alarm = note?.second == true,
        selected = chosen,
        multiple = several,
        disabled = note?.second == true && !chosen,
        modifier = modifier,
        action = action,
    )
}
