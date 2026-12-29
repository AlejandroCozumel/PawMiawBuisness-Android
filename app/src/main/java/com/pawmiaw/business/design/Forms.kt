package com.pawmiaw.business

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.runtime.DisposableEffect
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

//
//  Every form fails the same way (the form error standard, iOS Forms.swift): each invalid
//  field is marked (red border and its sentence), one toast says what to fix, and the form
//  scrolls to the FIRST invalid field.
//
//      val form = remember { FormState() }
//      …
//      PMTextField(L("Name"), text = name, key = "name", form = form)
//      …
//      if (!form.check(listOf("name" to (if (name.value.nonEmpty == null) L("Write the client's name.") else null)))) return
//      try { … } catch (e: Throwable) { form.apply(e, known = mapOf("name" to "name")) }
//
//  A field scrolls itself into view when the form names it (`FormField` does it; any other
//  view: `Modifier.formScrollTarget(key, form)`, iOS `.id(key)`), inside whatever scrolls
//  (a page's `verticalScroll`, a ProviderModal's body). `FormScroll(form)` is kept for the
//  Swift shape and adds nothing.
//
//  SwiftUI → Kotlin for the rest of a form:
//      TextField(prompt, text: $x)                   → PlainTextField(x, prompt)
//      x.fieldChrome(invalid:)                       → FieldChrome(invalid) { … } (a row), or Modifier.fieldChrome(…)
//      Toggle(isOn: $x) { … }.toggleStyle(PMSwitchStyle()) → PMSwitchStyle(isOn = x) { … }
//      UIKeyboardType .emailAddress/.phonePad/.numberPad/.decimalPad → KeyboardType.Email/Phone/Number/Decimal
//      TextInputAutocapitalization .never/.words/.sentences → KeyboardCapitalization.None/Words/Sentences
//

@Stable
class FormState(val inlineErrors: Boolean = false) {
    var errors: Map<String, String> by mutableStateOf(emptyMap())
    var scrollTarget: String? by mutableStateOf(null)
    /** Bumped on every scroll request, so the same first field scrolls again on a second try. */
    var scrollRequest: Int by mutableIntStateOf(0)
        private set
    /** While a field is being brought into view (`formScrollTarget`). */
    var isScrolling = false

    fun error(key: String): String? = errors[key]
    fun clear(key: String) {
        if (errors[key] != null) errors = errors - key
    }

    /** Runs the rules in the order the fields appear; false (with toast and scroll) when any fails. */
    fun check(rules: List<Pair<String, String?>>): Boolean {
        val found = LinkedHashMap<String, String>()
        var first: String? = null
        for ((key, message) in rules) {
            if (message == null) continue
            if (found[key] == null) found[key] = message
            if (first == null) first = key
        }
        errors = found
        if (first == null) return true
        if (!inlineErrors) Toast.error(if (found.size == 1) (found[first] ?: "") else LF("Check the %d marked fields.", found.size))
        scrollTo(first)
        return false
    }

    /**
     * A refused save: the server's sentence for each field it named, under the form's own key
     * (`known` maps the request's name to the form's key). Returns true when it placed at least
     * one; the toast says the first.
     */
    fun apply(error: Throwable, known: Map<String, String> = emptyMap()): Boolean {
        val api = error as? APIError
        if (api == null || api.fields.isEmpty()) {
            Toast.error(error)
            return false
        }
        val placed = LinkedHashMap<String, String>()
        for ((path, sentence) in api.fields.toSortedMap()) {
            val key = known[path] ?: known.entries.firstOrNull { path.startsWith(it.key + ".") }?.value
            if (key != null && placed[key] == null) placed[key] = sentence
        }
        if (!inlineErrors || placed.isEmpty()) Toast.error(api.message)
        val first = placed.keys.firstOrNull() ?: return false
        errors = placed
        scrollTo(first)
        return true
    }

    /** Brings a part of the form into view (it says itself what is missing). */
    fun scrollTo(key: String) {
        scrollTarget = key
        scrollRequest += 1
    }
}

/** Scrolls to a form's first invalid field when it fails (iOS `FormScroll`): the fields do it themselves. */
@Composable
fun FormScroll(form: FormState, content: @Composable () -> Unit) {
    content()
}

/**
 * Marks a view as the place a form scrolls to for `id` (iOS `.id(key)` inside a `FormScroll`):
 * when the form fails on that key, it is brought to the middle of whatever scrolls around it.
 */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.formScrollTarget(id: String, form: FormState?): Modifier = if (form == null) this else composed {
    val requester = remember { BringIntoViewRequester() }
    val seen = remember { intArrayOf(if (form.inlineErrors && form.error(id) != null) -1 else form.scrollRequest) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val density = LocalDensity.current
    val request = form.scrollRequest
    LaunchedEffect(request) {
        if (request == seen[0]) return@LaunchedEffect
        seen[0] = request
        if (form.scrollTarget == id) {
            // Room above and below, so the field lands near the middle (iOS `anchor: .center`).
            val room = with(density) { 160.dp.toPx() }
            // Near the top there is nothing left to scroll: the rest must not pull the drawer down.
            form.isScrolling = true
            try {
                requester.bringIntoView(Rect(0f, -room, size.width.toFloat(), size.height + room))
            } finally {
                form.isScrolling = false
            }
        }
    }
    this.bringIntoViewRequester(requester).onSizeChanged { size = it }
}

/**
 * A field's label (web `Label`, §6.5): 14 medium, sentence case, "(optional)" after it; with
 * `caps` the Store/Inventory/Pharmacy modals' `FieldLabel` — 12 bold uppercase tracked 0.12em,
 * grey, "· optional" in normal case. The required mark is coral.
 */
@Composable
fun FieldLabel(
    title: String,
    caps: Boolean = false,
    required: Boolean = false,
    optional: Boolean = false,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (caps) {
            Text(title.uppercase(), style = Theme.text(12, FontWeight.Bold).copy(letterSpacing = (12 * 0.12).sp), color = Theme.inkSoft)
        } else {
            Text(title, style = Theme.text(14, FontWeight.Medium), color = Theme.inkStrong)
        }
        if (required && !LocalOnboarding.current) Text("*", style = Theme.text(if (caps) 12 else 14, FontWeight.Bold), color = Theme.destructive)
        if (optional) {
            if (caps) {
                Text("· ${L("optional")}", style = Theme.text(12, FontWeight.SemiBold), color = Theme.inkSoft)
            } else {
                Text(L("(optional)"), style = Theme.text(13), color = Theme.inkSoft)
            }
        }
    }
}

/**
 * What the chromed control inside a `FormField` tells its tile (iOS `FormTileReport`): that it is
 * there (once), and whether it is focused, invalid or several lines.
 */
data class FormTileReport(
    val focused: Boolean = false,
    val invalid: Boolean = false,
    val multiline: Boolean = false,
)

/**
 * A `FormField`'s tile as its controls see it (iOS `FormTileReportKey` + `formTileFocusRequest`):
 * each chromed control reports itself here; a tap on the tile around them counts in `focusRequest`.
 */
@Stable
class FormTile {
    private val reports = mutableStateMapOf<Any, FormTileReport>()
    val controls: Int get() = reports.size
    val focused: Boolean get() = reports.values.any { it.focused }
    val invalid: Boolean get() = reports.values.any { it.invalid }
    val multiline: Boolean get() = reports.values.any { it.multiline }

    /** Counts taps on the tile around the control: a text box takes the focus on each. */
    var focusRequest: Int by mutableIntStateOf(0)
        private set

    fun report(owner: Any, report: FormTileReport) {
        if (reports[owner] != report) reports[owner] = report
    }

    fun remove(owner: Any) {
        reports.remove(owner)
    }

    fun tap() {
        focusRequest += 1
    }
}

/** The tile of the `FormField` a control is drawn in (iOS's preference key goes up to it). */
val LocalFormTile = compositionLocalOf<FormTile?> { null }

/** The control is drawn inside a `FormField` tile: the tile has the border, the control none (iOS `formTileActive`). */
val LocalFormTileActive = compositionLocalOf { false }

/** Outside any form tile: a sheet or pop-up opened from a field draws its own fields alone. */
@Composable
fun OutsideFormTile(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalFormTile provides null, LocalFormTileActive provides false, content = content)
}

/** The mango focus ring (or the coral one) 3 outside a rounded shape, faded by `shown` (0…1). */
fun Modifier.outerRing(color: Color, shown: Float, radius: Dp): Modifier = drawBehind {
    if (shown > 0f) {
        val w = 3.dp.toPx()
        val r = radius.toPx() + w / 2
        drawRoundRect(
            color = color.copy(alpha = color.alpha * shown),
            topLeft = Offset(-w / 2, -w / 2),
            size = Size(size.width + w, size.height + w),
            cornerRadius = CornerRadius(r, r),
            style = Stroke(w),
        )
    }
}

/**
 * A field (web `FormField`, form-kit.css `.form-tile`). Around ONE input (anything drawn with
 * `fieldChrome`/`FieldChrome`: a text box, a menu, a date) it is a tile: a 2 pt grey border, 16
 * corners. With a mark in a hue chip at the left (`icon`, `hue`) the name is inside it (12 semibold,
 * grey) above the value (15 bold), at least 64 tall. Without a mark it is the plain field: the name
 * above the box (`FieldLabel`: a red * when required, "(optional)"), the value alone in it, at least
 * 52 tall (the owner, 15 Dec 2026: a name squeezed in a box without a mark looked unfinished; as iOS).
 * A `suffix` after the value ("MXN", "kg"); the arrow of a field that opens a list (`picks`). A tap anywhere in it types in the box. Focused:
 * a mango edge and ring; invalid: coral. Around anything else (chips, cards, several boxes) the
 * name stays above it, as before; `below = true` puts those inside the tile too, under the name.
 * The error and the hint both show under it. `caps`: the uppercase name of the Store/Inventory/
 * Pharmacy modals; `strongHint`: a hint that says a result (14 semibold navy) rather than a help line.
 */
@Composable
fun FormField(
    label: String,
    key: String? = null,
    hint: String? = null,
    form: FormState? = null,
    optional: Boolean = false,
    caps: Boolean = false,
    required: Boolean = false,
    strongHint: Boolean = false,
    /** What the control itself can't accept (an amount that can't be read): said before the form's error. */
    problem: String? = null,
    /** The mark at the tile's left (a Lucide name) and its hue (the block's when not given). */
    icon: String? = null,
    hue: Hue? = null,
    /** After the value: "MXN", "kg". */
    suffix: String? = null,
    /** It opens a list or a calendar: the tile shows the arrow. */
    picks: Boolean = false,
    /** Several controls (chips, a stepper) inside the tile, under its name. */
    below: Boolean = false,
    modifier: Modifier = Modifier,
    control: @Composable () -> Unit,
) {
    val tile = remember { FormTile() }
    val error = problem ?: key?.let { form?.error(it) }
    // One input inside: it is the tile's value.
    val tiled = !below && tile.controls == 1
    val framed = tiled || below
    val mark = if (framed) icon.nonEmpty else null
    // The name inside the tile: beside its mark, or over several controls (`below`). Otherwise above it.
    val labelInside = below || (tiled && mark != null)
    val invalid = error != null || tile.invalid
    val multiline = tile.multiline
    val shownHue = hue ?: LocalFormHue.current ?: Hue.sky
    val shape = RoundedCornerShape(Theme.boxRadius)
    val motion = tween<Color>(160, easing = EaseOut)
    val edge by animateColorAsState(if (invalid) Theme.destructive else if (tile.focused) Theme.mango else Theme.borderSoft, motion, label = "edge")
    val ringShown by animateFloatAsState(if (framed && (tile.focused || invalid)) 1f else 0f, tween(160, easing = EaseOut), label = "ring")
    val ring = if (invalid) Theme.destructive.copy(alpha = 0.2f) else Theme.mango.copy(alpha = 0.5f)

    Column(modifier.formScrollTarget(key ?: label, form), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (!labelInside && label.isNotEmpty()) {
            FieldLabel(label, caps = caps, required = required, optional = optional, modifier = Modifier.padding(bottom = if (caps) 0.dp else 2.dp))
        }
        Row(
            Modifier
                .fillMaxWidth()
                .then(
                    if (framed) Modifier
                        .heightIn(min = if (tiled) (if (multiline) 112.dp else if (labelInside) 64.dp else 52.dp) else 0.dp)
                        .outerRing(ring, ringShown, Theme.boxRadius)
                        .background(if (invalid) Theme.coralWash else Theme.inputFill, shape)
                        .border(Theme.borderWidth, edge, shape)
                    else Modifier
                )
                // A tap anywhere on a tile reaches its box (types in it, opens its calendar); elsewhere only the controls answer.
                .pointerInput(tiled) { if (tiled) detectTapGestures { tile.tap() } }
                .padding(
                    start = if (framed) (if (tiled && mark != null) 12.dp else if (below) 12.dp else 16.dp) else 0.dp,
                    end = if (framed) (if (below) 12.dp else 14.dp) else 0.dp,
                    top = if (framed) (if (below) 12.dp else 10.dp) else 0.dp,
                    bottom = if (framed) (if (below) 12.dp else 10.dp) else 0.dp,
                ),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = if (tiled && !multiline) Alignment.CenterVertically else Alignment.Top,
        ) {
            if (mark != null && tiled) FormMark(mark, hue = shownHue)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(if (below) 12.dp else 3.dp)) {
                if (labelInside) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (mark != null && below) FormMark(mark, hue = shownHue)
                        TileLabel(label, caps = caps, required = required, optional = optional, modifier = Modifier.weight(1f))
                    }
                }
                CompositionLocalProvider(LocalFormTile provides tile, LocalFormTileActive provides tiled) { control() }
            }
            if (tiled) {
                val nudge = if (labelInside) 14.dp else 0.dp
                suffix.nonEmpty?.let { Text(it, style = Theme.text(12, FontWeight.Bold), color = Theme.inkSoft, modifier = Modifier.padding(top = nudge)) }
                if (picks) Glyph("chevron-down", 16.dp, tint = Theme.inkSoft, modifier = Modifier.padding(top = nudge))
            }
        }
        if (error != null) {
            FieldError(error)
        }
        hint.nonEmpty?.let {
            Text(
                it,
                style = Theme.text(if (strongHint) 14 else 12, if (strongHint) FontWeight.SemiBold else FontWeight.Normal),
                color = if (strongHint) Theme.inkStrong else Theme.inkSoft,
            )
        }
    }
}

/** The name inside a tile: 12 semibold grey (11 bold tracked uppercase with `caps`), the coral *, "· optional". */
@Composable
private fun TileLabel(label: String, caps: Boolean, required: Boolean, optional: Boolean, modifier: Modifier = Modifier) {
    val soft = Theme.inkSoft
    val coral = if (LocalOnboarding.current) Theme.inkSoft else Theme.destructive
    val optionalWord = L("optional")
    Text(
        buildAnnotatedString {
            if (caps) {
                withStyle(Theme.text(11, FontWeight.Bold).copy(letterSpacing = (11 * 0.12).sp).toSpanStyle().copy(color = soft)) { append(label.uppercase()) }
            } else {
                withStyle(Theme.text(12, FontWeight.SemiBold).toSpanStyle().copy(color = soft)) { append(label) }
            }
            if (required) withStyle(Theme.text(12, FontWeight.Bold).toSpanStyle().copy(color = coral)) { append(" *") }
            if (optional) withStyle(Theme.text(12).toSpanStyle().copy(color = soft)) { append(" · $optionalWord") }
        },
        style = Theme.text(12),
        maxLines = if (LocalOnboarding.current) Int.MAX_VALUE else 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

/**
 * The field chrome (web `Input`) as a modifier. Alone: 48 tall (112 multiline), 16 corners, a 2
 * grey border; while anything inside has focus the border turns mango with a 3 mango ring;
 * invalid is coral with a coral ring. Inside a `FormField` it is that tile's value: no border of
 * its own, and it tells the tile when it is focused or invalid (and takes the focus when the tile
 * is tapped). Prefer `FieldChrome { … }`, which also sets the text (16, navy; 15 bold in a tile).
 */
fun Modifier.fieldChrome(invalid: Boolean = false, multiline: Boolean = false): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    val tile = LocalFormTile.current
    val inTile = LocalFormTileActive.current
    val owner = remember { Any() }
    if (tile != null) {
        val report = FormTileReport(focused = focused, invalid = invalid, multiline = multiline)
        SideEffect { tile.report(owner, report) }
        DisposableEffect(tile) { onDispose { tile.remove(owner) } }
    }
    val requester = remember { FocusRequester() }
    if (tile != null && inTile) {
        val request = tile.focusRequest
        val seen = remember { intArrayOf(request) }
        LaunchedEffect(request) {
            if (request != seen[0]) {
                seen[0] = request
                runCatching { requester.requestFocus() }
            }
        }
    }
    if (inTile) {
        this
            .onFocusChanged { focused = it.hasFocus }
            .focusRequester(requester)
            .heightIn(min = if (multiline) 72.dp else 24.dp)
    } else {
        val shape = RoundedCornerShape(Theme.fieldRadius)
        val motion = tween<Color>(180, easing = EaseOut)
        val edge by animateColorAsState(if (invalid) Theme.destructive else if (focused) Theme.mango else Theme.borderSoft, motion, label = "edge")
        val ring = if (invalid) Theme.destructive.copy(alpha = 0.2f) else Theme.mango.copy(alpha = 0.5f)
        val ringShown by animateFloatAsState(if (focused || invalid) 1f else 0f, tween(180, easing = EaseOut), label = "ring")
        this
            .onFocusChanged { focused = it.hasFocus }
            .focusRequester(requester)
            .heightIn(min = if (multiline) 112.dp else 48.dp)
            .outerRing(ring, ringShown, Theme.fieldRadius)
            .background(if (invalid) Theme.coralWash else Theme.inputFill, shape)
            .border(Theme.borderWidth, edge, shape)
            .padding(horizontal = 16.dp, vertical = if (multiline) 12.dp else 0.dp)
    }
}

/** iOS `.fieldChrome(invalid:multiline:)` on an HStack: the chrome as a full-width row, its text 16 navy (15 bold in a tile). */
@Composable
fun FieldChrome(
    invalid: Boolean = false,
    multiline: Boolean = false,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    val inTile = LocalFormTileActive.current
    Row(
        modifier.fillMaxWidth().fieldChrome(invalid, multiline),
        verticalAlignment = if (multiline) Alignment.Top else Alignment.CenterVertically,
    ) {
        val row = this
        CompositionLocalProvider(
            LocalTextStyle provides (if (inTile) Theme.text(15, FontWeight.Bold) else Theme.bodyFont),
            LocalContentColor provides Theme.inkStrong,
        ) { row.content() }
    }
}

/**
 * Runs `action` when the `FormField` tile around this control is tapped outside it (iOS
 * `.opensOnTileTap`): a calendar, the times, a list of countries.
 */
@Composable
fun OpensOnTileTap(action: () -> Unit) {
    val tile = LocalFormTile.current ?: return
    val latest by rememberUpdatedState(action)
    val request = tile.focusRequest
    val seen = remember { intArrayOf(request) }
    LaunchedEffect(request) {
        if (request != seen[0]) {
            seen[0] = request
            latest()
        }
    }
}

/** The grey of a field's prompt (iOS `placeholderText`). */
val FieldPrompt = SchemeColor(Color(0x4D3C3C43), Color(0x4DEBEBF5))

/**
 * SwiftUI's bare `TextField(prompt, text:)` (and `SecureField`, and `axis: .vertical` with
 * `lines`): the words and the prompt, no chrome (put it in `FieldChrome`). Text style from
 * `LocalTextStyle`, colour from `LocalContentColor`, the caret PAW Blue. `onChange` runs after
 * each edit (iOS `.onChange(of: text)`), `onSubmit` on the keyboard's action.
 */
@Composable
fun PlainTextField(
    text: MutableState<String>,
    prompt: String = "",
    modifier: Modifier = Modifier,
    keyboard: KeyboardType = KeyboardType.Text,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.Sentences,
    autocorrect: Boolean = true,
    secure: Boolean = false,
    lines: IntRange = 1..1,
    style: TextStyle = LocalTextStyle.current,
    imeAction: ImeAction = ImeAction.Default,
    enabled: Boolean = true,
    focusRequester: FocusRequester? = null,
    onSubmit: (() -> Unit)? = null,
    onChange: ((String) -> Unit)? = null,
) {
    val ink = style.color.takeOrElse { LocalContentColor.current }
    val textStyle = style.copy(color = ink)
    val promptColor = FieldPrompt.resolve()
    val single = lines.last <= 1
    val isEnabled = enabled && LocalIsEnabled.current
    val submit = onSubmit
    BasicTextField(
        value = text.value,
        onValueChange = { value ->
            text.value = value
            onChange?.invoke(value)
        },
        modifier = modifier.then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier),
        enabled = isEnabled,
        textStyle = textStyle,
        keyboardOptions = KeyboardOptions(
            capitalization = capitalization,
            autoCorrectEnabled = autocorrect,
            keyboardType = keyboard,
            imeAction = imeAction,
        ),
        keyboardActions = if (submit == null) KeyboardActions.Default else KeyboardActions(
            onDone = { submit() }, onGo = { submit() }, onSearch = { submit() }, onSend = { submit() },
        ),
        singleLine = single,
        minLines = if (single) 1 else lines.first.coerceAtLeast(1),
        maxLines = if (single) 1 else lines.last,
        visualTransformation = if (secure) PasswordVisualTransformation() else VisualTransformation.None,
        cursorBrush = SolidColor(Theme.blue),
        decorationBox = { inner ->
            Box(contentAlignment = if (single) Alignment.CenterStart else Alignment.TopStart) {
                if (text.value.isEmpty() && prompt.isNotEmpty()) Text(prompt, style = textStyle.copy(color = promptColor), maxLines = if (single) 1 else lines.last)
                inner()
            }
        },
    )
}

/** iOS `PMTextField.Number`. */
object PMTextField {
    /** A quantity box: `large` bold 18 (a count, a delivery), `plain` bold 16; `none` a text. */
    enum class Number { none, large, plain }
}

/**
 * A text field under its label. `caps`/`required`: the Store/Inventory/Pharmacy modals'
 * uppercase label. `number`: a quantity box — bold and tabular (18 for a count or a delivery,
 * 16 with `.plain`), the number pad, a unit after it (`suffix`). `lines`: how many lines a
 * multiline box shows before it scrolls.
 */
@Composable
fun PMTextField(
    label: String,
    text: MutableState<String>,
    key: String? = null,
    form: FormState? = null,
    prompt: String? = null,
    hint: String? = null,
    keyboard: KeyboardType = KeyboardType.Text,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.Sentences,
    optional: Boolean = false,
    multiline: Boolean = false,
    secure: Boolean = false,
    caps: Boolean = false,
    required: Boolean = false,
    strongHint: Boolean = false,
    number: PMTextField.Number = PMTextField.Number.none,
    suffix: String? = null,
    lines: IntRange = 3..8,
    /** The tile's mark (a Lucide name) and its hue. */
    icon: String? = null,
    hue: Hue? = null,
    /** The keyboard's return key (iOS `.onSubmit` on the field): a one-line box only. */
    onSubmit: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val invalid = key?.let { form?.error(it) } != null
    val numberKeyboard = if (keyboard == KeyboardType.Text) KeyboardType.Number else keyboard
    val plainKeyboard = keyboard == KeyboardType.Email || keyboard == KeyboardType.Phone
    OnChange(text.value) { if (key != null) form?.clear(key) }
    FormField(
        label, key = key, hint = hint, form = form, optional = optional, caps = caps, required = required, strongHint = strongHint,
        icon = icon, hue = hue, suffix = if (number == PMTextField.Number.none) suffix else null, modifier = modifier,
    ) {
        val requester = remember { FocusRequester() }
        if (form?.inlineErrors == true && invalid && key == form.scrollTarget) {
            LaunchedEffect(form.scrollRequest) { requester.requestFocus() }
        }
        FieldChrome(
            invalid = invalid,
            multiline = multiline,
            modifier = Modifier.pointerInput(Unit) { detectTapGestures { runCatching { requester.requestFocus() } } },
        ) {
            when {
                number != PMTextField.Number.none -> {
                    PlainTextField(
                        text,
                        prompt ?: "0",
                        Modifier.weight(1f).semantics { contentDescription = label },
                        keyboard = numberKeyboard,
                        capitalization = KeyboardCapitalization.None,
                        autocorrect = false,
                        style = Theme.text(if (number == PMTextField.Number.large) 18 else 16, FontWeight.Bold).copy(fontFeatureSettings = "tnum"),
                        imeAction = if (onSubmit != null) ImeAction.Done else ImeAction.Default,
                        focusRequester = requester,
                        onSubmit = onSubmit,
                    )
                    if (suffix != null) {
                        Spacer(Modifier.padding(horizontal = 3.dp))
                        Text(suffix, style = Theme.text(12), color = Theme.inkSoft)
                    }
                }
                else -> PlainTextField(
                    text,
                    prompt ?: "",
                    Modifier.weight(1f).semantics { contentDescription = label },
                    keyboard = keyboard,
                    capitalization = if (keyboard == KeyboardType.Email) KeyboardCapitalization.None else capitalization,
                    autocorrect = !plainKeyboard,
                    secure = secure,
                    lines = if (multiline && !secure) lines else 1..1,
                    imeAction = if (onSubmit != null && (!multiline || secure)) ImeAction.Done else ImeAction.Default,
                    focusRequester = requester,
                    onSubmit = onSubmit,
                )
            }
        }
    }
}

/** An amount in the business's currency, typed as text and read as cents. */
@Composable
fun MoneyField(
    label: String,
    cents: MutableState<Int?>,
    key: String? = null,
    form: FormState? = null,
    hint: String? = null,
    optional: Boolean = false,
    required: Boolean = false,
    /** The Store / Inventory / Pharmacy small-caps label. */
    caps: Boolean = false,
    /** The currency after the amount, when it isn't the business's saved one (setup's choice). */
    currency: String? = null,
    /** The tile's mark (a Lucide name). */
    icon: String? = null,
    modifier: Modifier = Modifier,
) {
    val text = remember { mutableStateOf("") }
    val box = readsAmount(text, into = cents) { if (key != null) form?.clear(key) }
    FormField(
        label, key = key, hint = hint, form = form, optional = optional, caps = caps, required = required,
        problem = if (box.unreadable) Money.unreadableMessage else null,
        icon = icon, suffix = currency ?: Workspace.shared.currency, modifier = modifier,
    ) {
        val requester = remember { FocusRequester() }
        FieldChrome(
            invalid = box.unreadable || key?.let { form?.error(it) } != null,
            modifier = Modifier.pointerInput(Unit) { detectTapGestures { runCatching { requester.requestFocus() } } },
        ) {
            Text("$", color = Theme.inkSoft)
            Spacer(Modifier.padding(horizontal = 3.dp))
            PlainTextField(
                text, "0.00", Modifier.weight(1f).semantics { contentDescription = label }.then(box.focus),
                keyboard = KeyboardType.Decimal, autocorrect = false, focusRequester = requester,
            )
            // Alone (no tile around it), the currency stays after the amount.
            if (!LocalFormTileActive.current) {
                Spacer(Modifier.padding(horizontal = 3.dp))
                Text(currency ?: Workspace.shared.currency, style = Theme.captionFont, color = Theme.inkSoft)
            }
        }
    }
}

/**
 * The money boxes of a sheet (or page) whose text can't be read. While there is one nothing is
 * saved: an optional price is never saved as "no price" because of how it was typed.
 * iOS `UnreadableAmounts` (a preference key).
 */
class UnreadableAmounts {
    private val boxes = mutableSetOf<Any>()

    fun set(box: Any, unreadable: Boolean) { if (unreadable) boxes.add(box) else boxes.remove(box) }

    /** Says so and returns true when something can't be read: whatever saves stops there. */
    fun stop(): Boolean {
        if (boxes.isEmpty()) return false
        Toast.error(Money.unreadableMessage)
        return true
    }
}

/** Who is told about unreadable amounts; `ProviderModal` and setup's pages provide their own. */
val LocalUnreadableAmounts = compositionLocalOf<UnreadableAmounts?> { null }

/** What `readsAmount` gives a money box: whether its text can't be read, and the modifier its text field takes. */
class AmountBox(val unreadable: Boolean, val focus: Modifier)

/**
 * A money box's text and its cents, for every box that takes an amount (iOS `.readsAmount`).
 * Text that can't be read gives no cents, and tells the sheet around it. Once the cursor leaves,
 * the box shows the amount as it was understood.
 */
@Composable
fun readsAmount(text: MutableState<String>, into: MutableState<Int?>, onEdit: () -> Unit): AmountBox {
    // Every change of the words, typed or set here, reads the cents.
    OnChange(text.value) { value ->
        val read = Money.parse(value)
        if (read != into.value) into.value = read
        onEdit()
    }
    LaunchedEffect(Unit) { if (text.value.isEmpty()) into.value?.let { text.value = Money.input(it) } }
    // An amount set by code (a total, a suggested price) shows; typing never loops back here.
    OnChange(into.value) { value -> if (Money.parse(text.value) != value) text.value = Money.input(value) }

    val unreadable = Money.read(text.value) == Money.Reading.Unreadable
    val amounts = LocalUnreadableAmounts.current
    val owner = remember { Any() }
    DisposableEffect(amounts, unreadable) {
        amounts?.set(owner, unreadable)
        onDispose { amounts?.set(owner, false) }
    }
    val typing = remember { booleanArrayOf(false) }
    return AmountBox(unreadable, Modifier.onFocusChanged { focus ->
        if (typing[0] && !focus.isFocused) text.value = Money.tidy(text.value)
        typing[0] = focus.isFocused
    })
}

/**
 * A row with a label and a switch: the web's `FormToggle` (FormKit.kt) — the whole tile is the
 * switch, washed in its hue once on, with an optional mark.
 */
@Composable
fun ToggleRow(
    title: String,
    subtitle: String? = null,
    isOn: MutableState<Boolean>,
    icon: String? = null,
    hue: Hue? = null,
    modifier: Modifier = Modifier,
) {
    FormToggle(title, detail = subtitle, icon = icon, hue = hue, isOn = isOn, modifier = modifier)
}

/** iOS `ChoiceCards.Layout` and the tiles' option. */
object ChoiceCards {
    enum class Layout { stack, tiles }

    /** A tile side by side with the others (web `PetSexButton`, kg/lb), with an optional icon. */
    data class Tile<Value>(val value: Value, val title: String, val icon: String? = null)
}

/**
 * A choice among a few values drawn as `FormChoice` cards (web `FormChoices`), the modal's yes/no
 * rows: the cards on the form's grid. Options are (value, title, subtitle).
 */
@Composable
fun <Value> ChoiceCards(
    options: List<Triple<Value, String, String?>>,
    selection: MutableState<Value>,
    modifier: Modifier = Modifier,
) {
    val optional = stateOf<Value?>({ selection.value }, { value -> if (value != null) selection.value = value })
    OptionCards(
        options = options.map { (value, title, subtitle) -> OptionCard(value, title = title, description = subtitle, icon = null, accent = Theme.aqua) },
        selection = optional,
        modifier = modifier,
    )
}

/** Tiles side by side (web `PetSexButton`, the kg/lb buttons): `FormChoice` cards, each with its mark. */
@JvmName("ChoiceCardsTiles")
@Composable
fun <Value> ChoiceCards(
    tiles: List<ChoiceCards.Tile<Value>>,
    selection: MutableState<Value>,
    modifier: Modifier = Modifier,
) {
    Row(modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
        tiles.forEach { tile ->
            FormChoice(
                title = tile.title,
                icon = tile.icon,
                selected = tile.value == selection.value,
                markOver = true,
                modifier = Modifier.weight(1f).fillMaxHeight(),
                onSelect = { selection.value = tile.value },
            )
        }
    }
}

/** A picker drawn as a field (a menu of the options): the tile with the arrow (`picks`). */
@Composable
fun <Value> MenuField(
    label: String,
    options: List<Pair<Value, String>>,
    selection: MutableState<Value>,
    key: String? = null,
    form: FormState? = null,
    optional: Boolean = false,
    required: Boolean = false,
    /** The tile's mark (a Lucide name) and its hue. */
    icon: String? = null,
    hue: Hue? = null,
    hint: String? = null,
    /** A first row that empties the choice (its value and its words), shown while nothing is chosen. */
    none: Pair<Value, String>? = null,
    /** Rows shown but not choosable, each with why (the chosen one stays choosable). */
    unavailable: Map<Value, String> = emptyMap(),
    /** What the control itself says is wrong (said before the form's error). */
    problem: String? = null,
    modifier: Modifier = Modifier,
) {
    fun pick(value: Value) {
        selection.value = value
        if (key != null) form?.clear(key)
    }
    FormField(label, key = key, hint = hint, form = form, optional = optional, required = required, problem = problem, icon = icon, hue = hue, picks = true, modifier = modifier) {
        val expanded = remember { mutableStateOf(false) }
        OpensOnTileTap { expanded.value = true }
        val inTile = LocalFormTileActive.current
        AppMenu(
            label = {
                FieldChrome(invalid = problem != null || key?.let { form?.error(it) } != null) {
                    val chosen = options.firstOrNull { it.first == selection.value }?.second
                    Text(
                        chosen ?: none?.second ?: L("Choose"),
                        color = if (chosen == null) Theme.inkSoft else Theme.inkStrong,
                        maxLines = if (LocalOnboarding.current) Int.MAX_VALUE else 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    // Alone (no tile around it), the arrow is the box's own.
                    if (!inTile) Glyph("chevron-down", 16.dp, tint = Theme.inkSoft)
                }
            },
            modifier = Modifier.fillMaxWidth(),
            expanded = expanded,
        ) {
            if (none != null) {
                item(none.second) { pick(none.first) }
                divider()
            }
            options.forEach { (value, title) ->
                val reason = unavailable[value].nonEmpty
                if (reason != null && value != selection.value) {
                    item(title, enabled = false, subtitle = reason) {}
                } else {
                    item(title) { pick(value) }
                }
            }
        }
    }
}

/**
 * The web's switch (ui/switch.tsx): a 32 × 18.4 track, emerald when on, pale red when off, a
 * white 16 thumb. SwiftUI `Toggle(isOn: $x) { label }.toggleStyle(PMSwitchStyle())`: the label
 * leads and the switch sits at the end; without a label (`{ EmptyView() }.fixedSize()`), only
 * the switch. Read out as "On"/"Off".
 */
@Composable
fun PMSwitchStyle(
    isOn: MutableState<Boolean>,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    label: (@Composable RowScope.() -> Unit)? = null,
) {
    val isEnabled = enabled && LocalIsEnabled.current
    val on = isOn.value
    val motion = tween<Color>(180, easing = EaseOut)
    val track by animateColorAsState(if (on) Theme.switchOn else Theme.switchOff, motion, label = "track")
    val thumbX by animateDpAsState(if (on) 14.8.dp else 1.2.dp, tween(180, easing = EaseOut), label = "thumb")
    val stateWord = if (on) L("On") else L("Off")
    Row(
        modifier
            .then(if (label != null) Modifier.fillMaxWidth() else Modifier)
            .toggleable(value = on, enabled = isEnabled, role = Role.Switch, interactionSource = remember { MutableInteractionSource() }, indication = null) { isOn.value = it }
            .semantics(mergeDescendants = true) { stateDescription = stateWord },
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // SwiftUI `Spacer(minLength: 0)`: the label takes the room the switch leaves.
        if (label != null) Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) { label() }
        Box(
            Modifier
                .graphicsLayer { alpha = if (isEnabled) 1f else 0.5f }
                .size(32.dp, 18.4.dp)
                .background(track, RoundedCornerShape(50)),
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(
                Modifier
                    .offset(x = thumbX)
                    .size(16.dp)
                    .softShadow(CircleShape, Color.Black.copy(alpha = 0.15f), radius = 1.dp, y = 0.5.dp)
                    .background(Color.White, CircleShape)
            )
        }
    }
}

/** SwiftUI `.onChange(of: value)`: runs on each change after the first composition. */
@Composable
private fun <T> OnChange(value: T, action: (T) -> Unit) {
    val latest by rememberUpdatedState(action)
    val previous = remember { arrayOf<Any?>(value) }
    LaunchedEffect(value) {
        if (previous[0] != value) {
            previous[0] = value
            latest(value)
        }
    }
}

@Composable
fun FieldError(text: String, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Glyph("circle-alert", 14.dp, tint = Theme.coralText, modifier = Modifier.padding(top = 1.5.dp))
        Text(text, style = Theme.text(13, FontWeight.SemiBold), color = Theme.coralText)
    }
}
