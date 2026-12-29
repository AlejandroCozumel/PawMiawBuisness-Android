package com.pawmiaw.business
import androidx.compose.ui.unit.sp

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

//
//  The top of every business page, the web's `ProviderModuleHeader` (iOS ModuleHeader.swift,
//  provider-module-header.tsx): one card with the page's icon on its colour, the title, one
//  line of context, the page's main actions as 36 pt buttons, and the numbers that matter
//  today as tiles, two by two on a phone, in one row on an iPad. A wash of the page's colour
//  runs in from the left. It folds into one slim row (the numbers become chips): a phone
//  starts folded, a tablet open, and once someone folds or opens a page's header that choice
//  is remembered for the page (`storageKey`).
//
//  On an opened page its name goes in the page's bar (`PageBarState.header`): on a phone the photo, the
//  name, one line and the round buttons live there and the card starts with its chips; on a tablet the
//  card stays whole and the bar takes the photo and the name once the card is scrolled past.
//
//  A page never draws its own title block or stat tiles: it passes them here.
//

/** `IconBadge.Ink`. */
object IconBadge {
    enum class Ink { onAccent, strong, accent }
}

/**
 * The round icon well every provider card and header uses (web `IconBadge`; the provider
 * workspace draws them round). `washPercent`: a wash of the accent (an empty state's well, a
 * card's icon) instead of the solid fill.
 */
@Composable
fun IconBadge(
    icon: String,
    accent: Color = Theme.blue,
    size: Dp = 44.dp,
    iconSize: Dp? = null,
    ink: IconBadge.Ink = IconBadge.Ink.onAccent,
    washPercent: Double? = null,
    modifier: Modifier = Modifier,
) {
    val inkColor = when (ink) {
        IconBadge.Ink.onAccent -> if (accent in listOf(Theme.lime, Theme.mango, Theme.butter)) Theme.inkOnBright else Theme.onBlue
        IconBadge.Ink.strong -> if (washPercent != null) Theme.inkStrong else Theme.inkOnBright
        IconBadge.Ink.accent -> accent
    }
    Box(
        modifier
            .size(size)
            .then(
                if (washPercent != null) Modifier.background(Theme.wash(accent, washPercent), CircleShape)
                else Modifier.background(accent, CircleShape).border(Theme.borderWidth, accent, CircleShape)
            ),
        contentAlignment = Alignment.Center,
    ) {
        Glyph(icon, iconSize ?: (size * 0.45f), tint = inkColor)
    }
}

/**
 * One number in a module header (web `ProviderModuleStat`). `attention`: the number needs
 * acting on (low stock, requests), it reads red. `active`: a filter that is on. `muted`:
 * quieter, a step still to come. `action` makes the stat a filter. `accent`
 * `Color.Unspecified` is PAW Blue (iOS `Theme.blue`, which follows the theme).
 */
class ModuleStat(
    val id: String,
    val label: String,
    val value: String,
    val hint: String? = null,
    val icon: String,
    val accent: Color = Color.Unspecified,
    val attention: Boolean = false,
    val active: Boolean = false,
    val muted: Boolean = false,
    val action: (() -> Unit)? = null,
)

/** The stat's accent, PAW Blue unless it has its own. */
private val ModuleStat.tone: Color
    @Composable get() = if (accent == Color.Unspecified) Theme.blue else accent

/** Inside a module header: every `PMButton` is the header's 36 pt size (iOS `\.headerButtons`). */
val LocalHeaderButtons = compositionLocalOf { false }

private val foldEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

/**
 * The page header. `barLine`: the one line under the name in a phone's bar, where the subtitle is too
 * long for it or says something else first (whose pet it is); the whole subtitle is then in the opened
 * card. `media`: a photo in place of the icon (a pet, a person). `titleAccessory`:
 * badges beside the title (a client's status, a record's state, a patient's triage), wrapping
 * under the title on a phone. `tool`: a round button beside the fold's (Home's "choose a day").
 * `drawer`: what it opens, right under the title, folded or not, whatever the rest says (Home's
 * week); it brings its own space above, so closed it takes none. `actionsOnRow`: the actions get a line of their own under the
 * title (a page with many). `storageKey`: the key the folded state is remembered under (the page).
 * `actions`: the page's `PMButton`s (the trailing lambda).
 */
@Composable
fun ModuleHeader(
    icon: String,
    title: String,
    subtitle: String? = null,
    barLine: String? = null,
    accent: Color = Theme.blue,
    media: (@Composable () -> Unit)? = null,
    titleAccessory: (@Composable () -> Unit)? = null,
    tool: (@Composable () -> Unit)? = null,
    drawer: (@Composable () -> Unit)? = null,
    stats: List<ModuleStat> = emptyList(),
    actionsOnRow: Boolean = false,
    storageKey: String? = null,
    modifier: Modifier = Modifier,
    actions: (@Composable RowScope.() -> Unit)? = null,
) {
    ModuleHeaderBody(icon, title, subtitle, barLine, accent, media, titleAccessory, tool, drawer, stats, actionsOnRow, storageKey, modifier, actions, null)
}

/** The page header with a `footer` under the stats, inside the same card (`actions` may be null). */
@Composable
fun ModuleHeader(
    icon: String,
    title: String,
    subtitle: String? = null,
    barLine: String? = null,
    accent: Color = Theme.blue,
    media: (@Composable () -> Unit)? = null,
    titleAccessory: (@Composable () -> Unit)? = null,
    tool: (@Composable () -> Unit)? = null,
    drawer: (@Composable () -> Unit)? = null,
    stats: List<ModuleStat> = emptyList(),
    actionsOnRow: Boolean = false,
    storageKey: String? = null,
    modifier: Modifier = Modifier,
    actions: (@Composable RowScope.() -> Unit)?,
    footer: @Composable () -> Unit,
) {
    ModuleHeaderBody(icon, title, subtitle, barLine, accent, media, titleAccessory, tool, drawer, stats, actionsOnRow, storageKey, modifier, actions, footer)
}

@Composable
private fun ModuleHeaderBody(
    icon: String,
    title: String,
    subtitle: String?,
    barLine: String?,
    accent: Color,
    media: (@Composable () -> Unit)?,
    titleAccessory: (@Composable () -> Unit)?,
    tool: (@Composable () -> Unit)?,
    drawer: (@Composable () -> Unit)?,
    stats: List<ModuleStat>,
    actionsOnRow: Boolean,
    storageKey: String?,
    modifier: Modifier,
    actions: (@Composable RowScope.() -> Unit)?,
    footer: (@Composable () -> Unit)?,
) {
    val wide = LocalSizeClass.current == SizeClass.regular
    val foldKey = storageKey?.let { "header-collapsed:$it" }
    // The fold chosen by a tap on this screen; null until then.
    var tapped by remember(foldKey) { mutableStateOf<Boolean?>(null) }

    // Folded or open (web provider-module-header.tsx): what the person chose for this page
    // (remembered once they fold or open it), else the screen's default — folded on a phone,
    // open on a tablet. Read while drawing, so a phone never shows it open first.
    val collapsed: Boolean = tapped
        ?: foldKey?.let { key -> if (AppContext.defaults.contains(key)) AppContext.defaults.getBoolean(key, false) else null }
        ?: !wide

    val bar = LocalPageBar.current?.takeIf { it.takesHeader && LocalAppSheet.current == null }
    // The name is in the page's bar, not in the card.
    val inBar = bar != null && !wide
    val toTop = LocalPageToTop.current
    var titleCut by remember { mutableStateOf(false) }
    var lineCut by remember { mutableStateOf(false) }
    // A sentence ("Confirm, propose other dates or decline.") is for the opened card: the bar would only cut it.
    val shownBarLine = barLine.nonEmpty ?: subtitle.nonEmpty?.takeIf { barLine == null && !(it.endsWith(".") && it.length >= 32) }
    // The bar doesn't say all of the subtitle: the opened card does.
    val cardSubtitle = subtitle.nonEmpty?.takeIf { !inBar || lineCut || shownBarLine != it }

    val setCollapsed: (Boolean) -> Unit = { value ->
        tapped = value
        if (inBar && !value) toTop?.invoke()
        if (foldKey != null) AppContext.defaults.edit().putBoolean(foldKey, value).apply()
    }

    val canFold = stats.isNotEmpty() || cardSubtitle != null || (actions != null && !inBar)
    val parts = HeaderParts(icon, title, cardSubtitle, accent, media, titleAccessory, tool, drawer, stats, actionsOnRow, actions, wide, collapsed, canFold, setCollapsed, inBar, titleCut)
    if (bar != null) {
        // The bar is drawn before the page: it is told what the header says now once the header is drawn.
        val latest = remember { mutableStateOf(parts to shownBarLine) }
        SideEffect { latest.value = parts to shownBarLine }
        DisposableEffect(bar) {
            val slot: @Composable () -> Unit = { latest.value.let { (now, line) -> now.InBar(line, { titleCut = it }, { lineCut = it }) } }
            bar.header = slot
            onDispose { if (bar.header === slot) { bar.header = null; bar.passed = false } }
        }
    }
    val nameHeight = with(LocalDensity.current) { 60.dp.toPx() }
    val shape = RoundedCornerShape(Theme.cardRadius)
    Column(
        modifier
            .fillMaxWidth()
            .then(if (bar != null && wide) Modifier.onGloballyPositioned { bar.passed = it.positionInWindow().y + nameHeight < bar.bottom } else Modifier)
            // A card with its name in the bar and nothing else to say isn't drawn.
            .drawWithContent { if (size.height >= 1f) drawContent() }
            .cardShadow(shape)
            .clip(shape)
            .background(Theme.surface, shape)
            .border(Theme.borderWidth, Theme.heroOutline, shape),
    ) {
        AnimatedContent(
            targetState = collapsed,
            transitionSpec = {
                fadeIn(tween(340, easing = foldEasing)) togetherWith fadeOut(tween(200, easing = foldEasing)) using
                    SizeTransform(clip = true) { _, _ -> tween(340, easing = foldEasing) }
            },
            label = "module header fold",
        ) { folded ->
            if (folded) parts.Folded() else parts.Open()
        }
        footer?.invoke()
    }
}

/** What the open and folded faces of a header draw from. */
private class HeaderParts(
    val icon: String,
    val title: String,
    val subtitle: String?,
    val accent: Color,
    val media: (@Composable () -> Unit)?,
    val titleAccessory: (@Composable () -> Unit)?,
    val tool: (@Composable () -> Unit)?,
    val drawer: (@Composable () -> Unit)?,
    val stats: List<ModuleStat>,
    val actionsOnRow: Boolean,
    val actions: (@Composable RowScope.() -> Unit)?,
    val wide: Boolean,
    val collapsed: Boolean,
    val canFold: Boolean,
    val setCollapsed: (Boolean) -> Unit,
    val inBar: Boolean,
    /** The bar cut the name: the card has all of it. */
    val titleCut: Boolean,
) {
    /** The photo, the name, one line and, on a phone, the round buttons: in the page's bar. */
    @Composable
    fun InBar(line: String?, onTitleCut: (Boolean) -> Unit, onLineCut: (Boolean) -> Unit) {
        // The bar keeps its height: its words grow only as far as they fit.
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.15f))) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (media != null) {
                    // Drawn at the size the page gives it, then made to fit.
                    val drawn = if (wide) 56.dp else 36.dp
                    Box(Modifier.size(36.dp).clip(CircleShape), contentAlignment = Alignment.Center) {
                        Box(Modifier.requiredSize(drawn).scale(36.dp / drawn).clip(CircleShape), contentAlignment = Alignment.Center) { media.invoke() }
                    }
                } else {
                    // On its own pale colour: the bar has no hero behind it.
                    Box(Modifier.size(36.dp).background(Theme.wash(accent, 30.0), CircleShape), contentAlignment = Alignment.Center) {
                        Glyph(icon, 18.dp, tint = Theme.inkStrong)
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        title, style = Theme.heading(18).copy(lineHeight = 21.sp), color = Theme.inkStrong, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        onTextLayout = { onTitleCut(it.hasVisualOverflow) }, modifier = Modifier.semantics { heading() },
                    )
                    if (line != null) Text(
                        line, style = Theme.text(12.5, FontWeight.SemiBold).copy(lineHeight = 16.sp), color = Theme.inkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        onTextLayout = { onLineCut(it.hasVisualOverflow) },
                    )
                }
                if (inBar) Buttons()
            }
        }
    }

    @Composable
    fun Open() = Hero(showDetails = true)

    @Composable
    fun Folded() = Hero(showDetails = false)

    @Composable
    private fun Hero(showDetails: Boolean) {
        Box(Modifier.fillMaxWidth().background(Theme.heroFill)) {
            // It fills the corner of the card, whatever its height: a short one cuts it.
            Box(Modifier.matchParentSize()) {
                Glyph(
                    "pawprint", 88.dp, tint = Theme.blue.copy(alpha = 0.16f),
                    modifier = Modifier.align(Alignment.BottomEnd).wrapContentSize(Alignment.BottomEnd, unbounded = true).rotate(-18f),
                )
            }
            FilledColumn(
                Modifier.fillMaxWidth().padding(horizontal = if (wide) 20.dp else 16.dp).padFilled(if (inBar) 12.dp else 10.dp),
                spacing = 10.dp,
            ) {
                if (inBar) {
                    if (titleCut) MovesWithDay { Text(title, style = Theme.heading(18), color = Theme.inkStrong) }
                } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    MovesWithDay(Modifier.weight(1f)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Lead(if (wide) 44.dp else 36.dp)
                            Column {
                                Text(title, style = Theme.heading(20), color = Theme.inkStrong, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                if (showDetails) subtitle.nonEmpty?.let {
                                    Text(it, style = Theme.text(13, FontWeight.Medium), color = Theme.inkStrong)
                                }
                            }
                        }
                    }
                    Buttons()
                }
                if (inBar) PhoneDrawer()
                if (titleAccessory != null) MovesWithDay { FlowLayout(spacing = 6.dp) { titleAccessory.invoke() } }
                if (inBar && showDetails && subtitle != null) MovesWithDay { Text(subtitle, style = Theme.text(13, FontWeight.Medium), color = Theme.inkStrong) }
                if (wide) drawer?.invoke() else if (!inBar) PhoneDrawer()
                if (stats.isNotEmpty() && (showDetails || inBar || stats.any { it.action != null })) {
                    if (showDetails) StatTiles(stats) else {
                        val statScroll = rememberScrollState()
                        MovesWithDay(Modifier.bleed(16.dp)) {
                            Row(
                                Modifier.horizontalOverflowFade(statScroll).horizontalScroll(statScroll).padding(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) { stats.forEach { StatChip(it) } }
                        }
                    }
                }
                if (actions != null && (showDetails || inBar || !actionsOnRow)) ActionRow(scrolls = true, Modifier.bleed(16.dp))
            }
        }
    }

    @Composable
    fun Lead(size: Dp) {
        if (media != null) {
            // The photo clipped round, a ring of the surface over it.
            Box(Modifier.size(size).clip(CircleShape).border(if (wide) 4.dp else 2.dp, Theme.surface, CircleShape)) {
                media.invoke()
            }
        } else {
            IconBadge(
                icon = icon,
                accent = accent,
                washPercent = 0.0,
                ink = IconBadge.Ink.accent,
                size = size,
                iconSize = if (size >= 56.dp) 24.dp else 18.dp,
                modifier = Modifier.shadow(1.dp, CircleShape, clip = false, ambientColor = Theme.navy.copy(alpha = 0.08f), spotColor = Theme.navy.copy(alpha = 0.08f)),
            )
        }
    }

    @Composable
    fun ActionRow(scrolls: Boolean, modifier: Modifier = Modifier) {
        val content = actions ?: return
        val actionScroll = rememberScrollState()
        CompositionLocalProvider(LocalHeaderButtons provides true) {
            MovesWithDay(modifier) {
                Row(
                    if (scrolls) Modifier.horizontalOverflowFade(actionScroll).horizontalScroll(actionScroll).padding(horizontal = 16.dp) else Modifier,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    content = content,
                )
            }
        }
    }

    @Composable
    fun Buttons() {
        // The round controls (the week, the fold) are on the hero too: its blue edge.
        CompositionLocalProvider(LocalHeaderButtons provides true) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                tool?.invoke()
                if (canFold) ToggleButton()
            }
        }
    }

    /** On a phone it comes out a little to the sides. */
    @Composable
    private fun PhoneDrawer() {
        if (drawer != null) Box(Modifier.bleed(6.dp)) { drawer.invoke() }
    }

    @Composable
    fun ToggleButton() {
        val turn by animateFloatAsState(if (collapsed) 180f else 0f, tween(340, easing = foldEasing), label = "header chevron")
        val label = if (collapsed) L("Show summary") else L("Hide summary")
        Box(
            Modifier
                .plainButton { setCollapsed(!collapsed) }
                .semantics { contentDescription = label }
                .size(36.dp)
                .background(Theme.surface, CircleShape)
                // On the hero: its blue edge, as the hero's buttons.
                .border(Theme.borderWidth, Theme.heroOutline, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Glyph("chevron-up", 16.dp, tint = Theme.inkSoft, modifier = Modifier.rotate(turn))
        }
    }

}

/** A column where what is closed (a week's drawer) takes no space of its own, nor between the others. */
@Composable
private fun FilledColumn(modifier: Modifier, spacing: Dp, content: @Composable () -> Unit) {
    Layout(content, modifier) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val items = measurables.map { it.measure(loose) }
        var y = 0
        val tops = items.map { item ->
            // One that is opening pushes the next as it grows.
            if (y > 0) y += minOf(spacing.roundToPx(), item.height)
            y.also { y += item.height }
        }
        layout(constraints.maxWidth, y) { items.forEachIndexed { index, item -> item.place(0, tops[index]) } }
    }
}

/** Space over and under, only around something. */
private fun Modifier.padFilled(space: Dp): Modifier = layout { measurable, constraints ->
    val inner = measurable.measure(constraints.copy(minHeight = 0))
    val pad = if (inner.height > 0) space.roundToPx() else 0
    layout(inner.width, inner.height + pad * 2) { inner.place(0, pad) }
}

/** A stat folded to one line: its dot, label and value. */
@Composable
private fun StatChip(stat: ModuleStat) {
    val tone = if (stat.active) Color.White else if (stat.tone == Theme.blue) Theme.heroOutline else stat.tone
    val action = stat.action
    Row(
        Modifier
            .then(if (action != null) Modifier.plainButton(onClick = action) else Modifier)
            .alpha(if (stat.muted) 0.6f else 1f)
            .height(32.dp)
            .background(if (stat.active) Theme.heroOutline else Theme.surface, CapsuleShape)
            .border(Theme.borderWidth, if (stat.active) Theme.heroOutline else Theme.heroOutline.copy(alpha = 0.4f), CapsuleShape)
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).background(tone, CircleShape))
        Text(stat.label, style = brandText(12, FontWeight.Bold), color = if (stat.active) Color.White else Theme.inkStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            stat.value, style = brandText(14, FontWeight.ExtraBold).copy(fontFeatureSettings = "tnum"), color = if (stat.active || stat.attention) Color.White else Theme.inkStrong,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = if (stat.attention) Modifier.background(Theme.coral, CapsuleShape).padding(horizontal = 6.dp) else Modifier,
        )
    }
}

@Composable
private fun StatTiles(stats: List<ModuleStat>) {
    val style = brandText(10.5, FontWeight.ExtraBold).copy(letterSpacing = 1.05.sp)
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val words = stats.flatMap { it.label.uppercase(appLocale).split(' ') }
    val longest = words.maxOf { measurer.measure(it, style).size.width }
    val minimum = with(androidx.compose.ui.platform.LocalDensity.current) { maxOf(124.dp, 70.dp + longest.toDp()) }
    FilledGrid(minimum, spacing = 1.dp, stretch = true, modifier = Modifier.background(Theme.borderSoft)) {
        stats.forEach { stat ->
            val action = stat.action
            Column(
                Modifier.background(if (stat.active) Theme.surfaceMuted else Theme.surface)
                    .then(if (action == null) Modifier else Modifier.plainButton(onClick = action))
                    .alpha(if (stat.muted) 0.55f else 1f),
            ) {
                Box(Modifier.fillMaxWidth().height(3.dp).background(if (stat.active) stat.tone else Color.Transparent))
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(26.dp).background(Theme.wash(stat.tone, 30.0), CircleShape), contentAlignment = Alignment.Center) {
                            Glyph(stat.icon, 14.dp, tint = Theme.inkStrong)
                        }
                        Text(stat.label.uppercase(appLocale), style = style, color = Theme.inkSoft)
                    }
                    Text(stat.value, style = Theme.heading(24), color = if (stat.attention) Theme.destructive else Theme.inkStrong)
                    stat.hint?.takeIf { it.isNotBlank() }?.let { Text(it, style = Theme.text(12), color = Theme.inkSoft) }
                }
            }
        }
    }
}
