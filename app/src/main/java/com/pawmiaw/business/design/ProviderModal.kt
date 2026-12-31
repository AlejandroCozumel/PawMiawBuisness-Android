package com.pawmiaw.business

import androidx.compose.runtime.CompositionLocalProvider
import androidx.activity.compose.BackHandler

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.layout.layout
import androidx.compose.runtime.Stable
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import android.os.Build
import android.view.WindowManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.UUID

//
//  Every drawer of the business side (the owner, 29 Dec 2026; the same on iOS and the web): a short
//  tinted header with the title and a small Cancel, the steps by name under it, the content on the
//  whole drawer, and at the bottom one big button, over a line that says what was chosen. A step
//  that can't go on yet says what is missing there instead of showing a dead button. A question
//  with nothing to fill in shows its icon, and its "no" is a quiet button under the "yes".
//  There is no ✕. Cancel closes; a pull down (or back) closes at once when nothing changed, and
//  while something did the drawer stays and asks "¿Descartar los cambios?" — Cancel asks too.
//
//      if (adding) AppSheet(onDismissRequest = { adding = false }) {
//          ProviderModal(title = L("New client"), systemImage = "person.badge.plus", accent = ModalAccent.aqua,
//                        isDirty = name.value.isNotEmpty(), form = form, primaryTitle = L("Save"), isWorking = saving,
//                        onPrimary = { save() }) { … fields … }
//      }
//
//  A sheet with nothing between its header and its answer (a confirm, DiscardChangesSheet)
//  passes no content (or `showsBody = false`): it is only as tall as its header and footer.
//

/** The colour of a question's icon (web `accent` of `ProviderModal`). */
sealed class ModalAccent {
    data object butter : ModalAccent()
    data object aqua : ModalAccent()
    data object pink : ModalAccent()
    data object lavender : ModalAccent()
    data object mint : ModalAccent()
    data object coral : ModalAccent()
    data object mango : ModalAccent()
    data object lime : ModalAccent()
    /** `--brand-sky` (#eaf4ff): the settings history's pale blue. */
    data object sky : ModalAccent()
    /** `--ink-soft`: a quiet, grey sheet (a death recorded, a stay ended). */
    data object grey : ModalAccent()
    /** `--hue-peach`: an orange category (a surgery room, a sale). */
    data object peach : ModalAccent()
    /** Any category hue (a room's kind, a role): `ROOM_KIND_HUE`, `ROLE_HUE`. */
    data class hue(val hue: Hue) : ModalAccent()
    /** `--brand-teal`: PAW Blue (a visit's "Sí vino", a sheet about the business itself). */
    data object blue : ModalAccent()

    val color: Color
        @Composable get() = when (this) {
            butter -> Theme.butter
            aqua -> Theme.aqua
            pink -> Theme.pink
            lavender -> Theme.lavender
            mint -> Hue.mint.color
            coral -> Theme.coral
            sky -> Theme.blueWash
            mango -> Theme.mango
            lime -> Theme.lime
            grey -> Theme.inkSoft
            peach -> Hue.peach.color
            is hue -> hue.color
            blue -> Theme.blue
        }

    val ink: Color get() = if (this == coral) Color.White else Theme.inkOnBright
}

/**
 * A button of a sheet's footer besides its primary action and Cancel (web
 * `ProviderModalAction intent="secondary" | "danger"`): "Archive", "Admit without the gate".
 * `tint`: the words' ink (web: a secondary action written in red, "Admit without the gate").
 */
class ModalAction(
    val title: String,
    val icon: String? = null,
    val variant: ButtonVariant = ButtonVariant.outline,
    val isWorking: Boolean = false,
    val disabled: Boolean = false,
    val tint: Color? = null,
    val action: () -> Unit,
) {
    val id: UUID = UUID.randomUUID()
}

private val stepEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

/** A drawer's progress, with a separate stage for substeps under the same label. */
class ModalSteps(
    val steps: List<String>,
    val current: Int,
    /** A step in two screens (the kind of service, then the service): the second slides in as a step does, under the same bar. */
    val part: Int = 0,
) {
    /** What the drawer slides by: the step and its part. */
    val stage: Int get() = current * 10 + part
}

/** Short flows show each step. Long flows and large type keep the current name at full width. */
@Composable
private fun ModalProgress(model: ModalSteps) {
    val steps = model.steps
    val current = model.current
    val name = steps.getOrNull(current) ?: return
    val label = LF("Step %d of %d", current + 1, steps.size) + ". " + name
    val progress = Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = label }
    if (steps.size > 3 || LocalOnboarding.current || LocalDensity.current.fontScale > 1.3f) {
        Column(progress, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                steps.indices.forEach { index ->
                    val color by animateColorAsState(if (index <= current) Theme.blue else Theme.borderSoft, tween(420, easing = stepEasing), label = "step bar")
                    Box(Modifier.weight(1f).height(4.dp).background(color, CapsuleShape))
                }
            }
            Text("${current + 1}/${steps.size} · $name", style = Theme.text(12, FontWeight.Bold), color = Theme.inkStrong)
        }
        return
    }
    Row(progress) {
        steps.forEachIndexed { index, title ->
            val active = index == current
            val done = index < current
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    val line = Modifier.weight(1f).height(2.dp)
                    Box(if (index == 0) line else line.background(if (index <= current) Theme.blue else Theme.borderSoft))
                    Box(
                        Modifier.padding(horizontal = 6.dp).size(24.dp)
                            .background(if (active) Theme.blue else Theme.surface, CircleShape)
                            .border(1.5.dp, if (done || active) Theme.blue else Theme.borderStrong, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (done) Glyph("check", 15.dp, tint = Theme.blue)
                        else Text("${index + 1}", style = Theme.text(12, FontWeight.Bold), color = if (active) Theme.onBlue else Theme.inkMuted)
                    }
                    Box(if (index == steps.lastIndex) line else line.background(if (done) Theme.blue else Theme.borderSoft))
                }
                Text(title, Modifier.padding(horizontal = 3.dp), style = Theme.text(12, if (active) FontWeight.Bold else FontWeight.SemiBold),
                    color = if (active) Theme.blueStrong else Theme.inkMuted, textAlign = TextAlign.Center)
            }
        }
    }
}

/**
 * What a step still needs or already has, said at the bottom of its drawer (the client and pet
 * picker's). `hint`: nothing chosen yet, said instead of the button; null once the step can go on.
 */
data class ModalChoice(
    val hint: String? = null,
    val title: String = "",
    val detail: String? = null,
    val pets: List<PickedPet> = emptyList(),
)

/** What a drawer's content tells the drawer it is in (iOS: preferences). */
@Stable
class ModalStage(val scroll: ScrollState) {
    var choice by mutableStateOf<ModalChoice?>(null)
    /** Stays under the header while the content scrolls (the picker's search). */
    var pinned by mutableStateOf<(@Composable () -> Unit)?>(null)
}

val LocalModalStage = compositionLocalOf<ModalStage?> { null }

/** The space at the sides of a drawer's content: a list in it takes it back, so its rows reach the edges. */
val ModalSide = 20.dp

/** Reaches the drawer's edges from inside its content. */
fun Modifier.bleedsToModalEdges(): Modifier = layout { measurable, constraints ->
    val side = ModalSide.roundToPx()
    val width = constraints.maxWidth + side * 2
    val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-side, 0) }
}

/** Takes what a form's own scroll to a field has left over: only a finger pulls a drawer down. */
private class KeepsFormScroll(private val form: FormState) : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
        if (form.isScrolling) available else Offset.Zero
}

/** What a drawer's header already says (its title, its step): a block of the same name shows no head. */
val LocalDrawerHeadings = compositionLocalOf<Set<String>> { emptySet() }

/**
 * A `ProviderModal` shown as a pushed page (a record or the checkout opened from
 * another screen): its header runs under the status bar and has no grab handle
 * (iOS `\.modalAsPage`). Provide `true` around the page.
 */
internal val LocalOnboarding = compositionLocalOf { false }
val LocalModalAsPage = compositionLocalOf { false }

/**
 * The drawer every form uses.
 *
 * - `systemImage`, `accent`: drawn by a question, where nothing else says what it is about.
 * - `steps`: a multi-step drawer's steps, under the title; a step change slides the body (in from
 *   20 on the side it comes from, out 12 the other way).
 * - `onBack`: past the first step, an arrow before the title.
 * - `secondaryActions`: more footer buttons, under the primary action.
 * - `primaryHint`: what is still missing, said where the primary action will be. Null once it can go on.
 * - `onHint`: a press on that hint (goes to the field it names).
 * - `footerSummary`: a line over the footer's buttons (a total, the vaccines' state).
 * - `primaryNote`: one line under the primary action saying what it does.
 * - `showsCancel`: false for a drawer whose work is done ("Done").
 * - `headerAvatar`: a photo before the title (a pet's drawer).
 * - `showsBody`: false for a question with nothing between its header and its answer; no
 *   `content` means the same (Swift `EmptyView`). Such a drawer fits its header and footer.
 *
 * - `hugsBody`: a short drawer (a photo's): as tall as what it holds, not the whole sheet.
 *
 * The root takes `modifier` first, so a caller's `Modifier.sheetPresentation(…)` (iOS
 * `.presentationDetents`) wins over the default whole height of a drawer with a body.
 */
@Composable
fun ProviderModal(
    title: String,
    subtitle: String? = null,
    systemImage: String = "square.and.pencil",
    accent: ModalAccent = ModalAccent.aqua,
    isDirty: Boolean = false,
    form: FormState? = null,
    primaryTitle: String? = null,
    primaryVariant: ButtonVariant = ButtonVariant.primary,
    isWorking: Boolean = false,
    cancelTitle: String = L("Cancel"),
    steps: ModalSteps? = null,
    onBack: (() -> Unit)? = null,
    secondaryActions: List<ModalAction> = emptyList(),
    primaryIcon: String? = null,
    primaryDisabled: Boolean = false,
    primaryHint: String? = null,
    onHint: (() -> Unit)? = null,
    footerSummary: (@Composable () -> Unit)? = null,
    primaryNote: String? = null,
    showsCancel: Boolean = true,
    headerAvatar: (@Composable () -> Unit)? = null,
    showsBody: Boolean = true,
    hugsBody: Boolean = false,
    onPrimary: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val asPage = LocalModalAsPage.current
    val dismiss = LocalDismiss.current
    var confirmDiscard by remember { mutableStateOf(false) }
    val fallbackForm = remember { FormState() }
    val shown = form ?: fallbackForm
    // A money box with text that can't be read: nothing is saved until it can.
    val amounts = remember { UnreadableAmounts() }
    val sheet = LocalAppSheet.current
    val inCard = sheet != null && AppSheetSizing.presentationIsRoomy()

    // A question with nothing between its header and its answer (a confirm, "Discard the changes?").
    val body = content?.takeIf { showsBody }
    val hasBody = body != null
    // A single form can fit its contents inside the card. Keep steps at a stable height
    // and leave pages full-height so their footer always sits at the bottom.
    val fitForm = inCard && hasBody && !hugsBody && steps == null && !asPage

    // Each step starts at its top.
    val scroll = rememberScrollState()
    val stage = remember { ModalStage(scroll) }
    val step = steps?.stage
    val seenStep = remember { arrayOf(step) }
    LaunchedEffect(step) {
        if (seenStep[0] != step) {
            seenStep[0] = step
            scroll.scrollTo(0)
        }
    }

    // The sheet's ground and corners (iOS `.presentationBackground`, `.presentationCornerRadius`).
    if (sheet != null) {
        PresentationBackground(Theme.surface)
        SideEffect { sheet.cornerRadius = Theme.cardRadius }
    }
    // A pull or a back press is refused while something changed or a save runs; a refused one
    // with changes asks, as the web does (iOS `.interactiveDismissDisabled` + DismissAttemptReader).
    if (!asPage) {
        DismissAttemptReader(blocks = isDirty || isWorking) { if (isDirty && !isWorking) confirmDiscard = true }
    } else {
        // Opened as a page (no back button, as iOS): the back gesture does what Cancel does —
        // asks first when something changed, waits while a save runs.
        BackHandler(enabled = !confirmDiscard) {
            if (isWorking) Unit else if (isDirty) confirmDiscard = true else dismiss()
        }
    }

    Column(
        modifier
            .then(
                // As a page it takes the whole page: a sheet's height would leave a strip under it.
                if (asPage) Modifier.fillMaxHeight()
                else if (fitForm) Modifier
                else if (hasBody && !hugsBody) Modifier.sheetPresentation(setOf(PresentationDetent.large))
                else Modifier.sheetPresentation(hugsContent = true)
            )
            .fillMaxWidth()
            .background(Theme.surface),
    ) {
        // "Keep it", "Not now": an answer to the question, said under the "yes" and not as a Cancel.
        val answersNo = !asPage && showsCancel && (!hasBody || cancelTitle !in listOf(L("Cancel"), L("Close"), L("Back"), L("Done")))
        val onCancel = { if (isDirty) confirmDiscard = true else dismiss() }
        // The header draws the handle in place of the sheet's generic one.
        PresentationDragIndicator(false)
        ModalHeader(
            title = title, subtitle = subtitle, systemImage = systemImage, accent = accent, steps = steps, avatar = headerAvatar,
            hasBody = hasBody, asPage = asPage, scrolled = scroll.value > 12, isWorking = isWorking,
            // The arrow goes back; this leaves the drawer.
            cancelTitle = if (showsCancel && !answersNo) (if (cancelTitle == L("Back")) L("Cancel") else cancelTitle) else null,
            onBack = onBack, onCancel = onCancel,
        )
        if (body != null) {
            CompositionLocalProvider(
                LocalModalStage provides stage,
                LocalDrawerHeadings provides setOfNotNull(title, steps?.let { it.steps.getOrNull(it.current) }),
            ) {
                stage.pinned?.let { pinned -> Box(Modifier.fillMaxWidth().padding(start = ModalSide, end = ModalSide, top = 12.dp)) { pinned() } }
                Column(
                    Modifier
                        .weight(1f, fill = !hugsBody && !fitForm)
                        .fillMaxWidth()
                        .background(Theme.surface)
                        .scrollDismissesKeyboard()
                        .nestedScroll(remember(shown) { KeepsFormScroll(shown) })
                        .verticalScroll(scroll),
                ) {
                    FormScroll(shown) {
                        StepSlide(steps?.stage ?: 0) {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(start = ModalSide, end = ModalSide, top = if (stage.pinned == null) 16.dp else 0.dp, bottom = 20.dp),
                                verticalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                val column = this
                                CompositionLocalProvider(LocalUnreadableAmounts provides amounts) { body(column) }
                            }
                        }
                    }
                }
            }
        }
        ModalFooter(
            hasBody = hasBody,
            inCard = inCard,
            footerSummary = footerSummary,
            choice = stage.choice,
            hint = stage.choice?.hint ?: primaryHint,
            onHint = onHint.takeIf { stage.choice?.hint == null },
            primaryNote = primaryNote,
            primaryTitle = primaryTitle,
            onPrimary = onPrimary?.let { save -> { if (!amounts.stop()) save() } },
            primaryIcon = primaryIcon,
            primaryVariant = primaryVariant,
            primaryDisabled = primaryDisabled,
            isWorking = isWorking,
            secondaryActions = secondaryActions,
            onSecondary = { extra -> if (extra.variant == ButtonVariant.destructive || !amounts.stop()) extra.action() },
            noTitle = if (answersNo) cancelTitle else null,
            onNo = onCancel,
        )
    }

    // "Discard the changes?": a card in the middle over the dimmed screen, as on the web and iOS.
    if (confirmDiscard) {
        DiscardChangesDialog(onKeep = { confirmDiscard = false }, onDiscard = { confirmDiscard = false; dismiss() })
    }
}

/**
 * The top of a drawer: the handle, the title (Fredoka 22) with Cancel at its end and the way back
 * before it, a line under it when there is one, the steps. A question's: its icon, what it asks
 * and what happens.
 */
@Composable
private fun ModalHeader(
    title: String,
    subtitle: String?,
    systemImage: String,
    accent: ModalAccent,
    steps: ModalSteps?,
    avatar: (@Composable () -> Unit)?,
    hasBody: Boolean,
    asPage: Boolean,
    scrolled: Boolean,
    isWorking: Boolean,
    cancelTitle: String?,
    onBack: (() -> Unit)?,
    onCancel: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .then(if (hasBody) Modifier.headerBand(scrolled) else Modifier.background(Theme.surface))
            .then(if (asPage) Modifier.windowInsetsPadding(WindowInsets.statusBars.only(WindowInsetsSides.Top)) else Modifier),
    ) {
        // A drawer opened as a page can't be pulled away: no handle.
        if (!asPage) DrawerHandle()
        Column(
            Modifier.fillMaxWidth().padding(start = ModalSide, end = ModalSide, top = 8.dp, bottom = if (hasBody) 12.dp else 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!hasBody) {
                QuestionTitle(title, subtitle, systemImage, accent)
            } else {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (onBack != null) {
                            Box(
                                Modifier.size(48.dp).background(Theme.surface, CircleShape).border(1.dp, Theme.borderSoft, CircleShape).plainButton(enabled = !isWorking, label = L("Back"), onClick = onBack),
                                contentAlignment = Alignment.Center,
                            ) { Glyph("arrow-left", 20.dp, tint = Theme.blue) }
                        }
                        avatar?.invoke()
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            DrawerTitle(title)
                            if (avatar != null && subtitle != null) Text(subtitle, style = Theme.text(14), color = Theme.inkMuted)
                        }
                        if (cancelTitle != null) DrawerCancel(cancelTitle, enabled = !isWorking, onClick = onCancel)
                    }
                    if (avatar == null && subtitle != null) Text(subtitle, style = Theme.text(14), color = Theme.inkMuted)
                }
                if (steps != null) ModalProgress(steps)
            }
        }
    }
}

@Composable
private fun DrawerHandle() {
    Box(Modifier.fillMaxWidth().padding(top = 9.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.size(40.dp, 5.dp).background(Theme.borderStrong, CapsuleShape))
    }
}

@Composable
private fun DrawerTitle(title: String, modifier: Modifier = Modifier) {
    Text(title, modifier.semantics { heading() }, style = Theme.heading(22).tracking(-0.2), color = Theme.inkStrong)
}

@Composable
private fun DrawerCancel(title: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(Modifier.heightIn(min = 48.dp).plainButton(enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center) {
        Text(title, style = Theme.text(15, FontWeight.Bold), color = Theme.blue, maxLines = if (LocalOnboarding.current) Int.MAX_VALUE else 1)
    }
}

/**
 * The top of a drawer that isn't a `ProviderModal` (a calendar, a page shown as a drawer): the same
 * title and quiet way out.
 */
@Composable
fun DrawerHead(title: String, closeTitle: String = L("Cancel"), showsHandle: Boolean = true, onClose: () -> Unit) {
    Column(Modifier.fillMaxWidth().headerBand()) {
        if (showsHandle) {
            PresentationDragIndicator(false)
            DrawerHandle()
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = ModalSide, vertical = 8.dp).heightIn(min = 48.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DrawerTitle(title, Modifier.weight(1f))
            DrawerCancel(closeTitle, onClick = onClose)
        }
    }
}

/** A question's top: its icon, what it asks and what happens. */
@Composable
private fun QuestionTitle(title: String, message: String?, systemImage: String, accent: ModalAccent) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            Modifier.size(44.dp).background(if (accent == ModalAccent.coral) Theme.coral else Theme.wash(accent.color, 55.0), CircleShape),
            contentAlignment = Alignment.Center,
        ) { Glyph(systemImage, 22.dp, tint = accent.ink) }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            DrawerTitle(title)
            if (message != null) Text(message, style = Theme.text(15), color = Theme.inkSoft)
        }
    }
}

/** Who was chosen, over the drawer's button: their faces, their names and whose they are. */
@Composable
private fun ModalChoiceRow(choice: ModalChoice) {
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (choice.pets.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy((-9).dp)) {
                choice.pets.take(3).forEach { pet ->
                    PetAvatar(name = pet.name, species = pet.petSpecies, photoURL = pet.photoUrl, size = 40.dp, modifier = Modifier.border(2.dp, Theme.surface, CircleShape))
                }
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(choice.title, style = Theme.text(16, FontWeight.Bold), color = Theme.inkStrong, maxLines = 2, overflow = TextOverflow.Ellipsis)
            choice.detail?.let { Text(it, style = Theme.text(13), color = Theme.inkSoft) }
        }
    }
}

/**
 * What was chosen, the main action on the whole width, then the other actions, over a line. The bar
 * runs to the drawer's bottom edge with 24 under the buttons (plus the navigation bar). Nothing to
 * show, no footer; and while someone types, a bare hint gives its room to the list.
 */
@Composable
private fun ModalFooter(
    hasBody: Boolean,
    inCard: Boolean,
    footerSummary: (@Composable () -> Unit)?,
    choice: ModalChoice?,
    hint: String?,
    onHint: (() -> Unit)?,
    primaryNote: String?,
    primaryTitle: String?,
    onPrimary: (() -> Unit)?,
    primaryIcon: String?,
    primaryVariant: ButtonVariant,
    primaryDisabled: Boolean,
    isWorking: Boolean,
    secondaryActions: List<ModalAction>,
    onSecondary: (ModalAction) -> Unit,
    noTitle: String?,
    onNo: () -> Unit,
) {
    val density = LocalDensity.current
    val typing = WindowInsets.ime.getBottom(density) > 0
    val hasPrimary = primaryTitle != null && onPrimary != null
    val others = secondaryActions.isNotEmpty() || footerSummary != null || noTitle != null
    val fitted = fitsWithoutBodyInset(fits = !hasBody && !inCard)
    val shows = if (choice?.hint != null && typing) others else hasPrimary || others || choice != null
    if (!shows) {
        if (hasBody && !inCard && !typing) Box(Modifier.fillMaxWidth().background(Theme.surface).windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)))
        return
    }
    val border = Theme.borderSoft

    Column(
        Modifier
            .fillMaxWidth()
            .background(Theme.surface)
            .drawWithContent {
                drawContent()
                if (hasBody) drawRect(border, size = Size(size.width, 1.dp.toPx()))
            }
            .then(
                when {
                    inCard -> Modifier.padding(bottom = if (hasBody) 24.dp else 16.dp)
                    hasBody -> Modifier.padding(bottom = if (noTitle != null) 12.dp else 20.dp).windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
                    else -> Modifier.padding(bottom = 8.dp + fitted)
                }
            )
            .padding(start = ModalSide, end = ModalSide, top = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        footerSummary?.invoke()
        if (choice != null && choice.hint == null) ModalChoiceRow(choice)
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (hint != null) {
                Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).then(if (onHint != null) Modifier.plainButton(onClick = onHint) else Modifier), contentAlignment = Alignment.Center) {
                    Text(hint, style = Theme.text(14, FontWeight.SemiBold), color = Theme.inkSoft, textAlign = TextAlign.Center)
                }
            } else if (primaryTitle != null && onPrimary != null) {
                PMButton(
                    primaryTitle, systemImage = primaryIcon, variant = primaryVariant, size = ButtonSize.sheet, fullWidth = true,
                    isWorking = isWorking, enabled = !primaryDisabled, action = onPrimary,
                )
                if (primaryNote != null) {
                    Text(primaryNote, Modifier.fillMaxWidth(), style = Theme.text(13), color = Theme.inkSoft, textAlign = TextAlign.Center)
                }
            }
            secondaryActions.forEach { extra ->
                PMButton(
                    extra.title, systemImage = extra.icon, variant = extra.variant, size = ButtonSize.sheet, fullWidth = true,
                    isWorking = extra.isWorking, tint = extra.tint, enabled = !(extra.disabled || isWorking), action = { onSecondary(extra) },
                )
            }
            if (noTitle != null) {
                PMButton(noTitle, variant = ButtonVariant.ghost, size = ButtonSize.modal, fullWidth = true, tint = Theme.blue, enabled = !isWorking, action = onNo)
            }
        }
    }
}

/**
 * A titled part inside a modal (web `ProviderModalSection`, now a `FormBlock`): the hue chip
 * with its icon, the title in Fredoka 20, the answers, and a 2 pt dashed rule before the next
 * part. `question` gives it that question's colour and icon; an older `tint` maps to the nearest
 * hue (aqua → sky, butter → butter, pink → peach, the greys → grey), and an icon alone takes its
 * question's colour. `required`: the red * after the title (a part the web marks required, "Why *").
 */
@Composable
fun ModalSection(
    title: String,
    subtitle: String? = null,
    systemImage: String? = null,
    tint: Color? = null,
    required: Boolean = false,
    question: FormQuestion? = null,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val hue = question?.hue ?: tint?.let { Hue.nearest(it) } ?: FormQuestion.guess(systemImage)?.hue ?: Hue.sky
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        FormBlock(question = question, hue = hue, title = title, hint = subtitle, systemImage = systemImage, required = required, content = content)
        // In a `FormFlow` the flow draws the rule between blocks; a second one would show.
        if (!LocalInFormFlow.current) StitchedDivider()
    }
}

/**
 * Every plain yes/no (web `ProviderConfirmSheet`): a compact drawer with the triangle, the
 * question and what happens, the red action, and Cancel (or the drawer's own words: "Keep it",
 * "Not now") quiet under it. Optionally a reason (money actions while the
 * owner is away; `reasonRequired` refuses an empty one) or a word to type before the action
 * unlocks (`confirmWord`, web "Enter DELETE to continue"). `accent`/`icon`: the pink triangle
 * unless the drawer says otherwise.
 */
@Composable
fun ConfirmSheet(
    title: String,
    message: String? = null,
    confirmTitle: String,
    destructive: Boolean = false,
    askReason: Boolean = false,
    reasonRequired: Boolean = false,
    reasonLabel: String = L("Reason"),
    cancelTitle: String = L("Cancel"),
    accent: ModalAccent = ModalAccent.pink,
    icon: String = "triangle-alert",
    confirmIcon: String? = null,
    confirmWord: String? = null,
    confirmHint: String? = null,
    /** One line under the action saying what it does. */
    confirmNote: String? = null,
    /** Told what is typed for `confirmWord`, for a server that checks the words itself. */
    onTypedChange: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
    action: suspend (String?) -> Unit,
) {
    val dismiss = LocalDismiss.current
    val reason = remember { mutableStateOf("") }
    var typed by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    val form = remember { FormState() }
    val scope = rememberCoroutineScope()
    val act by rememberUpdatedState(action)

    val typedMatches = confirmWord == null || typed.trim().uppercase() == confirmWord.uppercase()
    val hasBody = askReason || confirmWord != null

    ProviderModal(
        title = title,
        subtitle = message,
        systemImage = icon,
        accent = accent,
        isDirty = reason.value.isNotEmpty(),
        form = form,
        primaryTitle = confirmTitle,
        primaryVariant = if (destructive) ButtonVariant.destructive else ButtonVariant.primary,
        isWorking = working,
        cancelTitle = cancelTitle,
        primaryIcon = confirmIcon ?: (if (destructive) "triangle-alert" else null),
        primaryDisabled = !typedMatches,
        primaryNote = confirmNote,
        showsBody = hasBody,
        onPrimary = onPrimary@{
            if (askReason && reasonRequired) {
                if (!form.check(listOf("reason" to (if (reason.value.nonEmpty == null) L("Write the reason.") else null)))) return@onPrimary
            }
            working = true
            scope.launch {
                try {
                    act(reason.value.nonEmpty)
                    dismiss()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    form.apply(e, mapOf("reason" to "reason"))
                } finally {
                    working = false
                }
            }
        },
        modifier = modifier.confirmDetents(hasBody),
    ) {
        if (askReason) {
            PMTextField(reasonLabel, text = reason, key = "reason", required = reasonRequired, form = form, optional = !reasonRequired, multiline = true)
        }
        if (confirmWord != null) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(LF("Enter %@ to continue", confirmWord), style = Theme.text(14, FontWeight.SemiBold), color = Theme.inkStrong)
                if (confirmHint != null) Text(confirmHint, style = Theme.text(14), color = Theme.inkSoft)
                BasicTextField(
                    value = typed,
                    onValueChange = {
                        typed = it
                        onTypedChange?.invoke(it)
                    },
                    modifier = Modifier.fillMaxWidth().fieldChrome(),
                    textStyle = Theme.bodyFont.copy(color = Theme.inkStrong),
                    singleLine = true,
                    cursorBrush = SolidColor(Theme.blue),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
                    decorationBox = { inner ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (typed.isEmpty()) Text(confirmWord, style = Theme.bodyFont, color = Theme.inkSoft)
                            inner()
                        }
                    },
                )
            }
        }
    }
}

/** A confirm with a reason or a typed word takes room; a plain one fits itself (ProviderModal). iOS `ConfirmDetents`. */
private fun Modifier.confirmDetents(hasBody: Boolean): Modifier =
    if (hasBody) this.sheetPresentation(setOf(PresentationDetent.medium, PresentationDetent.large)) else this

/**
 * The bottom inset a fitted sheet had last time (the navigation bar's strip), so the next one
 * opens at its height straight away, before the window has told this one its insets.
 */
object SheetFit {
    var lastInset: Dp = 0.dp
}

/**
 * iOS `FitsWithoutBody`: a sheet with no body is as tall as its header and footer, and what sits
 * under the buttons is their own 16 pt above the navigation bar. Compose sizes the sheet to
 * its content, so only the bar's inset is needed: the live one, else the one last seen.
 */
@Composable
private fun fitsWithoutBodyInset(fits: Boolean): Dp {
    if (!fits) return 0.dp
    val density = LocalDensity.current
    val live = with(density) { WindowInsets.navigationBars.getBottom(density).toDp() }
    SideEffect { if (live > 0.dp) SheetFit.lastInset = live }
    return if (live > 0.dp) live else SheetFit.lastInset
}

/**
 * "¿Descartar los cambios?" (web `ProviderConfirmModal` for discarding): a card in the middle of the
 * screen over everything, which goes dim and soft behind it (the owner, 15 Dec 2026: centred, so it
 * has all the attention, on Android, iOS and the web): the eraser, the red "Discard" and "Keep
 * editing" quiet under it. Keep editing, a tap outside or back closes the card; Discard
 * closes the card and the sheet under it.
 */
@Composable
fun DiscardChangesDialog(onKeep: () -> Unit, onDiscard: () -> Unit) {
    Dialog(onDismissRequest = onKeep, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            window?.setDimAmount(0.32f)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                window?.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                window?.attributes = window?.attributes?.apply { blurBehindRadius = 24 }
            }
        }
        val shape = RoundedCornerShape(Theme.cardRadius)
        Column(
            Modifier
                .padding(horizontal = 20.dp)
                .widthIn(max = AppSheetSizing.smallWidth)
                .fillMaxWidth()
                .clip(shape)
                .background(Theme.surface)
                .border(Theme.borderWidth, Theme.borderSoft, shape)
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            QuestionTitle(L("Discard the changes?"), L("What you wrote here won't be saved."), "eraser", ModalAccent.pink)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PMButton(L("Discard"), variant = ButtonVariant.destructive, size = ButtonSize.sheet, fullWidth = true, action = onDiscard)
                PMButton(L("Keep editing"), variant = ButtonVariant.ghost, size = ButtonSize.modal, fullWidth = true, tint = Theme.blue, action = onKeep)
            }
        }
    }
}

/**
 * Hears a pull down or a back press the sheet refused (iOS `DismissAttemptReader`, which
 * stands in as the UIKit presentation controller's delegate): registers with the sheet's
 * `SheetDismissAttempts` for as long as the modal is shown. `blocks` refuses the pull.
 */
@Composable
private fun DismissAttemptReader(blocks: Boolean, onAttempt: () -> Unit) {
    val attempts = LocalSheetDismissAttempts.current ?: return
    val blocksNow by rememberUpdatedState(blocks)
    val attempted by rememberUpdatedState(onAttempt)
    val key = remember { Any() }
    DisposableEffect(attempts) {
        attempts.register(key, blocks = { blocksNow }, onAttempt = { attempted() })
        onDispose { attempts.unregister(key) }
    }
}

/** What a step change keeps between frames: the live layer, the last step's picture, the side it came from. */
private class StepStage {
    var step: Int? = null
    var direction = 1f
    var liveIsA = true
    var hasFrozen = false
}

/**
 * A step change slides, as the web's ProviderModalStage (iOS `.id(step)` + an asymmetric
 * transition): the new step comes in from 20 pt on the side it comes from while the last
 * step's picture leaves 12 pt the other way, both fading, 220 ms. The body is drawn through
 * a graphics layer so the step being left can be shown as it last looked.
 */
@Composable
private fun StepSlide(step: Int, content: @Composable () -> Unit) {
    val layerA = rememberGraphicsLayer()
    val layerB = rememberGraphicsLayer()
    val stage = remember { StepStage() }
    val progress = remember { mutableFloatStateOf(1f) }
    val previous = stage.step
    if (previous != step) {
        if (previous != null) {
            stage.direction = if (step >= previous) 1f else -1f
            stage.liveIsA = !stage.liveIsA
            stage.hasFrozen = true
            progress.floatValue = 0f
        }
        stage.step = step
    }
    LaunchedEffect(step) {
        if (progress.floatValue < 1f) {
            animate(progress.floatValue, 1f, animationSpec = tween(220, easing = stepEasing)) { value, _ -> progress.floatValue = value }
        }
        stage.hasFrozen = false
    }
    Box(
        Modifier.drawWithContent {
            val live = if (stage.liveIsA) layerA else layerB
            val frozen = if (stage.liveIsA) layerB else layerA
            val p = progress.floatValue
            live.record { this@drawWithContent.drawContent() }
            if (stage.hasFrozen && p < 1f) {
                frozen.alpha = 1f - p
                translate(left = -12.dp.toPx() * stage.direction * p) { drawLayer(frozen) }
            }
            live.alpha = p
            translate(left = 20.dp.toPx() * stage.direction * (1f - p)) { drawLayer(live) }
        }
    ) { content() }
}

data class QuickConfirmation(
    val title: String,
    val message: String? = null,
    val icon: String = "circle-check",
    val action: () -> Unit,
)

@Composable
fun QuickConfirmationSheet(pending: QuickConfirmation?, clear: () -> Unit) {
    val request = pending ?: return
    AppSheet(onDismissRequest = clear) {
        val dispatch = remember(request) { booleanArrayOf(false) }
        ConfirmSheet(
            title = request.title, message = request.message, confirmTitle = L("Confirm"),
            accent = ModalAccent.blue, icon = request.icon,
        ) {
            if (!dispatch[0]) {
                dispatch[0] = true
                clear()
                request.action()
            }
        }
    }
}

@Composable
fun rememberQuickConfirmation(): androidx.compose.runtime.MutableState<QuickConfirmation?> {
    val pending = remember { mutableStateOf<QuickConfirmation?>(null) }
    QuickConfirmationSheet(pending.value) { pending.value = null }
    return pending
}
