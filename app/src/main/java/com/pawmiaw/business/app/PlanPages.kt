package com.pawmiaw.business

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.coerceAtMost
import androidx.compose.ui.unit.dp
import java.time.Duration
import java.time.Instant

//
//  The look every page about the plan shares (iOS PlanPages.swift): the ready page, "Bring your
//  team in", Olfato AI, "Your 7 days started", "You are on Free now". The PawMiaw corgis on one of
//  the app's colours, a title, one line, and the choice under it. On a phone the picture is on top;
//  where there is room (a tablet held sideways, an open folding phone) it takes the left side and
//  the choice the right.
//

/** The picture of a plan page. */
enum class PlanArt(@DrawableRes val image: Int) {
    /** The vet, the groomer and the walker: a team. */
    crew(R.drawable.plan_crew),
    /** Something good happened. */
    party(R.drawable.plan_party),
    /** Olfato AI. */
    vet(R.drawable.plan_vet),
}

@Composable
fun PlanHeroPage(
    art: PlanArt,
    title: String,
    modifier: Modifier = Modifier,
    hue: Hue = Hue.sky,
    message: String? = null,
    primaryTitle: String? = null,
    isWorking: Boolean = false,
    /** Why it can't go on, said where the button would be. */
    primaryHint: String? = null,
    /** One small line over the button. */
    note: String? = null,
    /** The quiet way on, under the button ("Not now", "See all plans"). */
    linkTitle: String? = null,
    onLink: (() -> Unit)? = null,
    onPrimary: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val asPage = LocalModalAsPage.current
    val sheet = LocalAppSheet.current
    val inCard = sheet != null && AppSheetSizing.presentationIsRoomy()
    val ground = Theme.wash(hue.color, 32.0)
    if (sheet != null) {
        PresentationBackground(Theme.surface)
        PresentationDragIndicator(false)
        SideEffect {
            sheet.cornerRadius = Theme.cardRadius
            sheet.dismissDisabled = isWorking
        }
    }
    val statusBar = if (asPage) WindowInsets.statusBars.only(WindowInsetsSides.Top) else WindowInsets(0, 0, 0, 0)
    BoxWithConstraints(
        modifier
            .then(if (asPage) Modifier.fillMaxHeight() else Modifier.sheetPresentation(setOf(PresentationDetent.large)))
            .fillMaxWidth()
            .background(Theme.surface),
    ) {
        val width = maxWidth
        val height = maxHeight
        // Side by side where it is wider than tall; a tablet held upright keeps the picture on top, bigger.
        val wide = width >= 640.dp && width > height * 0.95f
        // A short screen gives the picture less.
        val artHeight = if (width >= 640.dp) (height * 0.32f).coerceAtMost(380.dp) else (height * 0.24f).coerceAtLeast(110.dp).coerceAtMost(200.dp)
        val side = if (wide) 24.dp else 20.dp
        val footer: @Composable () -> Unit = { PlanFooter(side, inCard, primaryTitle, isWorking, primaryHint, note, linkTitle, onLink, onPrimary) }
        val words: @Composable () -> Unit = { PlanWords(title, message, big = width >= 640.dp) }
        val body: @Composable () -> Unit = {
            CompositionLocalProvider(LocalModalAsPage provides false) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp), content = content)
            }
        }
        if (wide) {
            Row(Modifier.fillMaxSize()) {
                Column(
                    Modifier.width(width * 0.38f).fillMaxHeight().background(ground).windowInsetsPadding(statusBar).padding(start = 24.dp, end = 24.dp, top = 40.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    words()
                    Spacer(Modifier.weight(1f))
                    PlanPicture(art, Modifier.fillMaxWidth().heightIn(max = (height * 0.5f).coerceAtLeast(200.dp)))
                }
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    Column(
                        Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).windowInsetsPadding(statusBar)
                            .padding(start = 24.dp, end = 24.dp, top = 36.dp, bottom = 20.dp),
                    ) { body() }
                    footer()
                }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                    Box(
                        Modifier.fillMaxWidth().background(ground).windowInsetsPadding(statusBar)
                            .padding(start = 20.dp, end = 20.dp, top = if (width >= 640.dp) 32.dp else if (asPage) 12.dp else 28.dp),
                    ) { PlanPicture(art, Modifier.fillMaxWidth().height(artHeight)) }
                    Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        words()
                        body()
                    }
                }
                footer()
            }
        }
        if (!asPage) {
            Box(Modifier.align(Alignment.TopCenter).padding(top = 9.dp).size(40.dp, 5.dp).background(Theme.inkMuted.copy(alpha = 0.35f), RoundedCornerShape(50)))
        }
    }
}

/** Standing on the edge of its colour. */
@Composable
private fun PlanPicture(art: PlanArt, modifier: Modifier) {
    Image(painterResource(art.image), contentDescription = null, contentScale = ContentScale.Fit, alignment = Alignment.BottomCenter, modifier = modifier)
}

@Composable
private fun PlanWords(title: String, message: String?, big: Boolean) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, Modifier.semantics { heading() }, style = Theme.heading(if (big) 32 else 26).tracking(-0.2), color = Theme.inkStrong)
        if (message != null) Text(message, style = Theme.text(16), color = Theme.inkMuted)
    }
}

@Composable
private fun PlanFooter(
    side: Dp, inCard: Boolean, primaryTitle: String?, isWorking: Boolean, primaryHint: String?, note: String?,
    linkTitle: String?, onLink: (() -> Unit)?, onPrimary: (() -> Unit)?,
) {
    val insets = if (inCard) WindowInsets(0, 0, 0, 0) else WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)
    if (primaryTitle == null && primaryHint == null && linkTitle == null) {
        Spacer(Modifier.windowInsetsBottomHeight(insets))
        return
    }
    val line = Theme.borderSoft
    Column(
        Modifier
            .fillMaxWidth()
            .background(Theme.surface)
            .drawWithContent {
                drawContent()
                drawRect(line, size = Size(size.width, 1.dp.toPx()))
            }
            .windowInsetsPadding(insets)
            .padding(start = side, end = side, top = 12.dp, bottom = if (linkTitle == null) 20.dp else 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (note != null) Text(note, Modifier.fillMaxWidth().padding(bottom = 2.dp), style = Theme.text(13), color = Theme.inkSoft, textAlign = TextAlign.Center)
        if (primaryHint != null) {
            Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                Text(primaryHint, style = Theme.text(14, FontWeight.SemiBold), color = Theme.inkSoft, textAlign = TextAlign.Center)
            }
        } else if (primaryTitle != null && onPrimary != null) {
            PMButton(primaryTitle, size = ButtonSize.sheet, fullWidth = true, isWorking = isWorking, action = onPrimary)
        }
        if (linkTitle != null && onLink != null) {
            PMButton(linkTitle, variant = ButtonVariant.ghost, size = ButtonSize.modal, fullWidth = true, tint = Theme.blueText, enabled = !isWorking, action = onLink)
        }
    }
}

// MARK: - Pieces

/** One plan to pick: its mark, its name, what it holds, its price, and what it brings once picked. */
@Composable
fun PlanTile(
    icon: String,
    hue: Hue,
    title: String,
    detail: String,
    on: Boolean,
    /** Said in blue before the detail ("7 days free"). */
    lead: String? = null,
    price: String? = null,
    unit: String? = null,
    badge: String? = null,
    highlights: List<String> = emptyList(),
    /** Every tile says what it brings (a wide page), not only the one picked. */
    open: Boolean = false,
    choose: () -> Unit,
) {
    val shape = RoundedCornerShape(Theme.boxRadius)
    val blue = Theme.blueText
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .background(if (on) Theme.wash(Hue.sky.color, 14.0) else Theme.surface, shape)
            .border(Theme.borderWidth, if (on) Theme.blue else Theme.borderSoft, shape)
            .plainButton(role = Role.RadioButton, onClick = choose)
            .semantics(mergeDescendants = true) { selected = on }
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            FormMark(icon, hue = hue, size = 44.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = Theme.heading(18), color = Theme.inkStrong)
                Text(
                    buildAnnotatedString {
                        if (lead != null) {
                            withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = blue)) { append(lead) }
                            append(", ")
                        }
                        append(detail)
                    },
                    style = Theme.text(13, FontWeight.Medium),
                    color = Theme.inkSoft,
                )
                if (badge != null) {
                    Text(
                        badge,
                        Modifier.padding(top = 2.dp).background(Theme.wash(Hue.lavender.color, 28.0), RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 2.dp),
                        style = Theme.text(12, FontWeight.Bold), color = Hue.lavender.ink,
                    )
                }
            }
            if (price != null) {
                Column(horizontalAlignment = Alignment.End) {
                    Text(price, style = Theme.heading(19), color = Theme.inkStrong)
                    if (unit != null) Text(unit, style = Theme.text(12, FontWeight.Medium), color = Theme.inkSoft)
                }
            }
            ChoiceTick(on = on)
        }
        if ((on || open) && highlights.isNotEmpty()) PlanPoints(highlights)
    }
}

/** What a plan brings, a check before each. */
@Composable
fun PlanPoints(points: List<String>, size: Int = 14, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(if (size > 14) 12.dp else 6.dp)) {
        points.forEach { point ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                Glyph("check", (size + 1).dp, tint = Theme.blue, modifier = Modifier.padding(top = 2.dp))
                Text(point, style = Theme.text(size), color = Theme.inkStrong)
            }
        }
    }
}

/** One line of a plan page: a mark, what it is, and its detail; joined by a line when they follow one another in time. */
@Composable
fun PlanStep(icon: String, hue: Hue, title: String, detail: String, continues: Boolean = false) {
    val line = Theme.borderSoft
    Row(
        Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {}
            .drawBehind {
                if (continues) {
                    val top = 46.dp.toPx()
                    drawRoundRect(line, Offset(21.dp.toPx(), top), Size(2.dp.toPx(), (size.height - top - 2.dp.toPx()).coerceAtLeast(0f)), CornerRadius(1.dp.toPx()))
                }
            }
            .padding(bottom = if (continues) 20.dp else 0.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        FormMark(icon, hue = hue, size = 44.dp)
        Column(Modifier.weight(1f).heightIn(min = 44.dp), verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)) {
            Text(title, style = Theme.heading(18), color = Theme.inkStrong)
            Text(detail, style = Theme.text(15), color = Theme.inkSoft)
        }
    }
}

// MARK: - What just happened

/** The plan changed: what happens next, and the way on. */
sealed interface PlanDone {
    /** The free days started, on this plan, until this day. */
    data class Trial(val plan: String, val ends: Instant?, val days: Int) : PlanDone
    data class Bought(val plan: String) : PlanDone
    data class Free(val pausedPeople: Int, val pausedLocations: Int) : PlanDone
}

@Composable
fun PlanDonePage(
    done: PlanDone,
    modifier: Modifier = Modifier,
    doneTitle: String = L("Done"),
    isWorking: Boolean = false,
    linkTitle: String? = null,
    onLink: (() -> Unit)? = null,
    onDone: () -> Unit,
) {
    fun name(plan: String) = PlanAccess.planName(plan) ?: plan
    PlanHeroPage(
        art = PlanArt.party,
        hue = if (done is PlanDone.Trial) Hue.butter else Hue.mint,
        title = when (done) {
            is PlanDone.Trial -> LF("Your %d days started", done.days)
            is PlanDone.Bought -> LF("You are on %@", name(done.plan))
            is PlanDone.Free -> L("You are on Free now")
        },
        message = when (done) {
            is PlanDone.Trial -> L("This is what happens next.")
            is PlanDone.Bought -> L("Thank you! Everything is open.")
            is PlanDone.Free -> L("Everything you made is here.")
        },
        primaryTitle = doneTitle, isWorking = isWorking, linkTitle = linkTitle, onLink = onLink, onPrimary = onDone, modifier = modifier,
    ) {
        when (done) {
            is PlanDone.Trial -> Column(Modifier.padding(top = 4.dp)) {
                PlanStep("check", Hue.mint, L("Today"), LF("Everything in %@ is open. No card.", name(done.plan)), continues = true)
                if (done.ends != null) PlanStep("bell", Hue.peach, PlanAccess.day(done.ends.minus(Duration.ofDays(3))), L("We remind you by email and in the app."), continues = true)
                PlanStep("store", Hue.sky, done.ends?.let { PlanAccess.day(it) } ?: L("The last day"), L("Choose a plan, or continue on Free."))
            }
            is PlanDone.Bought -> {
                PlanCatalog.entry(done.plan)?.let { entry ->
                    PlanStep("users-round", Hue.lavender, LP(entry.seats, "%d person", "%d people"), L("Invite them from Staff."))
                    PlanStep("map-pin", Hue.mint, LP(entry.locations, "%d location", "%d locations"), L("Add them from Locations."))
                }
                PlanStep("smartphone", Hue.sky, "Google Play", L("Change it or cancel it there, whenever you want."))
            }
            is PlanDone.Free -> {
                PlanPoints(listOf(L("All your clients, pets and visits"), L("Your calendar and your payments"), L("No card and no end date")), size = 16)
                if (done.pausedPeople > 0) PlanPaused("users-round", LP(done.pausedPeople, "%d person is paused", "%d people are paused"))
                if (done.pausedLocations > 0) PlanPaused("map-pin", LP(done.pausedLocations, "%d location is paused", "%d locations are paused"))
            }
        }
    }
}

@Composable
private fun PlanPaused(icon: String, title: String) {
    Row(
        Modifier.fillMaxWidth().background(Theme.wash(Theme.mango, 24.0), RoundedCornerShape(Theme.boxRadius)).padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBadge(icon = icon, accent = Theme.mango, size = 44.dp, ink = IconBadge.Ink.strong)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = Theme.heading(18), color = Theme.inkStrong)
            Text(L("They come back when you choose a plan."), style = Theme.text(14), color = Theme.inkMuted)
        }
    }
}
