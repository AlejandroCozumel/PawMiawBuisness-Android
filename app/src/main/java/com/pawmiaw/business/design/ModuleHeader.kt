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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
 * The page header. `media`: a photo in place of the icon (a pet, a person). `titleAccessory`:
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
    ModuleHeaderBody(icon, title, subtitle, accent, media, titleAccessory, tool, drawer, stats, actionsOnRow, storageKey, modifier, actions, null)
}

/** The page header with a `footer` under the stats, inside the same card (`actions` may be null). */
@Composable
fun ModuleHeader(
    icon: String,
    title: String,
    subtitle: String? = null,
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
    ModuleHeaderBody(icon, title, subtitle, accent, media, titleAccessory, tool, drawer, stats, actionsOnRow, storageKey, modifier, actions, footer)
}

@Composable
private fun ModuleHeaderBody(
    icon: String,
    title: String,
    subtitle: String?,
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

    val setCollapsed: (Boolean) -> Unit = { value ->
        tapped = value
        if (foldKey != null) AppContext.defaults.edit().putBoolean(foldKey, value).apply()
    }

    val canFold = stats.isNotEmpty() || actions != null || !subtitle.isNullOrBlank()
    val parts = HeaderParts(icon, title, subtitle, accent, media, titleAccessory, tool, drawer, stats, actionsOnRow, actions, wide, collapsed, canFold, setCollapsed)
    val shape = RoundedCornerShape(Theme.cardRadius)
    Column(
        modifier
            .fillMaxWidth()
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
) {
    @Composable
    fun Open() = Hero(showDetails = true)

    @Composable
    fun Folded() = Hero(showDetails = false)

    @Composable
    private fun Hero(showDetails: Boolean) {
        Box(Modifier.fillMaxWidth().background(Theme.heroFill)) {
            Glyph(
                "pawprint", 88.dp, tint = Theme.blue.copy(alpha = 0.16f),
                modifier = Modifier.align(Alignment.BottomEnd).rotate(-18f),
            )
            Column(
                Modifier.fillMaxWidth().padding(horizontal = if (wide) 20.dp else 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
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
                if (titleAccessory != null) MovesWithDay { FlowLayout(spacing = 6.dp) { titleAccessory.invoke() } }
                if (wide) drawer?.invoke() else PhoneDrawer()
                if (stats.isNotEmpty() && (showDetails || stats.any { it.action != null })) {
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
                if (actions != null && (showDetails || !actionsOnRow)) ActionRow(scrolls = true, Modifier.bleed(16.dp))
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
