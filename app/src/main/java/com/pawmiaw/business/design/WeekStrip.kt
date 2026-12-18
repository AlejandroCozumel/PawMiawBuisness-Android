package com.pawmiaw.business

import android.animation.ValueAnimator
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs

//
//  The days a page moves through, as a week (iOS WeekStrip.swift, web `WeekStrip`): the month
//  with its arrows and seven days under it, with a dot on the ones that hold something. Every
//  page that moves between days has it (owner, 30 Nov 2026): always there, in its own card
//  (`WeekCard`), except on Home, where the header's button opens it (`WeekButton`).
//
//  A day is chosen with a tap, or any other from the month's calendar. The arrows or a swipe
//  turn the week and leave the chosen day alone, unless the page shows several days at once
//  (`turnsDay`): then they move it. Weeks count from today: today and the next six, the seven
//  before, and so on; where no day ahead can be opened, they end today (`endsToday`).
//

/** What a day holds, for its dots. Null where it isn't known (or isn't this person's to see). */
@Serializable
data class DayMark(val date: String, val visits: Int? = null, val stays: Int? = null) {
    /** What a page shows of it: the rest is neither drawn nor read aloud. */
    fun only(dots: Set<WeekDots>): DayMark =
        copy(visits = visits.takeIf { WeekDots.visits in dots }, stays = stays.takeIf { WeekDots.stays in dots })
}

/** What a page's dots can say. */
enum class WeekDots {
    visits, stays;

    companion object {
        val all: Set<WeekDots> = entries.toSet()
    }
}

@Serializable
private data class DayMarksAnswer(val days: List<DayMark> = emptyList())

/**
 * The dots of the weeks seen so far (`GET /provider-day-marks`: counts only, by the rules of
 * each day's own page). Without them (no signal, an older server) the strip still works.
 */
@Stable
class DayMarks(
    private val read: suspend (query: Map<String, String?>) -> List<DayMark> = { API.get<DayMarksAnswer>("/provider-day-marks", it).days },
) {
    private data class Key(val start: String, val clinicId: String?, val locationId: String?)

    private val byDay = mutableStateMapOf<String, DayMark>()
    private val answers = LatestAnswer<Key>()
    private var asked: Key? = null

    fun of(day: String): DayMark? = byDay[day]

    /**
     * The week from `start`, with the ones beside it: their dots are there when it turns.
     * A page with no `dots` asks for nothing.
     */
    suspend fun load(start: String, clinicId: String?, locationId: String?, dots: Set<WeekDots> = WeekDots.all) {
        if (dots.isEmpty()) return
        val key = Key(start, clinicId, locationId)
        // Another place's dots are never shown as this one's.
        if (asked?.clinicId != clinicId || asked?.locationId != locationId) byDay.clear()
        asked = key
        val reading = answers.start(key)
        val days = try {
            read(mapOf("from" to WeekDays.shift(start, -7), "days" to "21", "locationId" to locationId))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            return
        }
        if (asked != key || !answers.takes(reading, key)) return
        for (mark in days) if (byDay[mark.date] != mark) byDay[mark.date] = mark
    }
}

/** Plain calendar days ("2026-11-30"): no clock and no time zone to move them. */
object WeekDays {
    /** How far, in days, a page that says nothing can go: ten years each way. */
    private const val FARTHEST = 3_650

    fun date(key: String): LocalDate? = runCatching { LocalDate.parse(key) }.getOrNull()

    fun shift(key: String, days: Int): String = date(key)?.plusDays(days.toLong())?.toString() ?: key

    /** The first day of the week `day` is in, counted from today (also before it), or up to it. */
    fun start(day: String, today: String, endsToday: Boolean = false): String {
        val first = date(if (endsToday) shift(today, -6) else today) ?: return day
        val date = date(day) ?: return day
        return first.plusDays(Math.floorDiv(ChronoUnit.DAYS.between(first, date), 7L) * 7).toString()
    }

    /** The days that can be chosen: ten years each way unless the page says otherwise. */
    fun limits(first: String?, last: String?, today: String): ClosedRange<String> {
        val from = first ?: shift(today, -FARTHEST)
        return from..maxOf(from, last ?: shift(today, FARTHEST))
    }

    /** Whether the week `weeks` away from the one on show holds a day that can be chosen. */
    fun canTurn(start: String, weeks: Int, limits: ClosedRange<String>): Boolean {
        val next = shift(start, weeks * 7)
        return shift(next, 6) >= limits.start && next <= limits.endInclusive
    }

    /** Where the arrows take the chosen day (`turnsDay`): as far as it can go. */
    fun turnDay(day: String, weeks: Int, limits: ClosedRange<String>): String = shift(day, weeks * 7).coerceIn(limits)

    /** Whether "Today" has somewhere to take you. Where the whole week is chosen, only from another week. */
    fun isAway(start: String, day: String, today: String, endsToday: Boolean, wholeWeek: Boolean): Boolean =
        start != start(today, today, endsToday) || (day != today && !wholeWeek)

    /** The week a swipe (dp) asks for: 1 the next one (to the left), -1 the one before, 0 none. */
    fun swiped(dx: Float, dy: Float): Int = when {
        abs(dx) <= 50 || !sideways(dx, dy) -> 0
        dx < 0 -> 1
        else -> -1
    }

    /** More across than down: anything else is the page's own scroll. */
    fun sideways(dx: Float, dy: Float): Boolean = abs(dx) > abs(dy) * 1.5f

    private fun upper(text: String, locale: Locale): String = text.take(1).uppercase(locale) + text.drop(1)

    private fun part(key: String, pattern: String, locale: Locale): String =
        date(key)?.let { upper(DateTimeFormatter.ofPattern(pattern, locale).format(it).replace(".", ""), locale) } ?: key

    /** "Dom" */
    fun weekday(key: String, locale: Locale = appLocale): String = part(key, "EEE", locale)

    /** "Domingo, 29 de noviembre" */
    fun long(key: String): String {
        val noon = date(key)?.atTime(12, 0)?.toInstant(ZoneOffset.UTC) ?: return key
        return upper(DateText.format(noon, "EEEEdMMMM", ZoneOffset.UTC), appLocale)
    }

    /** "Noviembre", or "Nov – Dic" for a week in both; with the year when it isn't this one. */
    fun months(start: String, today: String, locale: Locale = appLocale): String {
        val end = shift(start, 6)
        val year = if (start.take(4) == today.take(4) && end.take(4) == today.take(4)) "" else " ${end.take(4)}"
        if (start.take(7) == end.take(7)) return part(start, "LLLL", locale) + year
        return "${part(start, "LLL", locale)} – ${part(end, "LLL", locale)}$year"
    }
}

/**
 * Which week is on show: the chosen day's, until it is turned. The page keeps it, so the week is
 * the same one when its header is drawn again.
 */
@Stable
class ShownWeek {
    private data class Turned(val start: String, val day: String, val today: String)

    private var turned by mutableStateOf<Turned?>(null)

    /**
     * Another day chosen anywhere brings its own week, and past midnight weeks count from the new day.
     * Where the arrows move the day (`turnsDay`) it is always the chosen day's: one turned before that
     * (the Agenda's day view) would not be the week the page shows.
     */
    fun start(day: String, today: String, endsToday: Boolean = false, turnsDay: Boolean = false): String =
        turned?.takeIf { !turnsDay && it.day == day && it.today == today }?.start ?: WeekDays.start(day, today, endsToday)

    fun turn(start: String, day: String, today: String) {
        turned = Turned(start, day, today)
    }

    /** The day chosen now: a week turned from another one is forgotten, also for when that one is chosen again. */
    fun follow(day: String, today: String) {
        val last = turned ?: return
        if (last.day != day || last.today != today) turned = null
    }

    /** The chosen day's week again. */
    fun reset() {
        turned = null
    }
}

private val turning = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

/** The week being drawn, and the day its weeks count from. */
private data class DrawnWeek(val start: String, val today: String)

/**
 * The week in its own card, always there: what a page that moves between days has over them.
 * Already inside a box, it has no frame of its own (`framed = false`).
 */
@Composable
fun WeekCard(
    day: String,
    today: String,
    dots: Set<WeekDots> = emptySet(),
    first: String? = null,
    last: String? = null,
    endsToday: Boolean = false,
    turnsDay: Boolean = false,
    wholeWeek: Boolean = false,
    framed: Boolean = true,
    modifier: Modifier = Modifier,
    choose: (String) -> Unit,
) {
    val marks = remember { DayMarks() }
    val shownWeek = remember { ShownWeek() }
    val shape = RoundedCornerShape(Theme.cardRadius)
    WeekStrip(
        day = day, today = today, marks = marks, shownWeek = shownWeek, dots = dots, first = first, last = last,
        endsToday = endsToday, turnsDay = turnsDay, wholeWeek = wholeWeek,
        modifier = if (!framed) modifier else modifier
            .cardShadow(shape)
            .background(Theme.surface, shape)
            .border(Theme.borderWidth, Theme.cardBorder, shape)
            .padding(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 10.dp),
        choose = choose,
    )
}

class HeaderWeek(
    val button: @Composable () -> Unit,
    val strip: @Composable () -> Unit,
    val open: Boolean,
)

@Composable
fun rememberHeaderWeek(
    day: String,
    today: String,
    dots: Set<WeekDots> = emptySet(),
    first: String? = null,
    last: String? = null,
    endsToday: Boolean = false,
    turnsDay: Boolean = false,
    wholeWeek: Boolean = false,
    resetKey: Any? = null,
    choose: (String) -> Unit,
): HeaderWeek {
    var open by remember { mutableStateOf(false) }
    val marks = remember { DayMarks() }
    val shown = remember(resetKey) { ShownWeek() }
    return HeaderWeek(
        button = {
            WeekButton(open = open, away = today in WeekDays.limits(first, last, today) && !wholeWeek && day != today) {
                open = !open
                if (open) shown.reset()
            }
        },
        strip = {
            if (open) {
                val shape = RoundedCornerShape(Theme.boxRadius)
                WeekStrip(
                    day = day, today = today, marks = marks, shownWeek = shown, dots = dots,
                    first = first, last = last, endsToday = endsToday, turnsDay = turnsDay, wholeWeek = wholeWeek,
                    modifier = Modifier.background(Theme.surface, shape).border(Theme.borderWidth, Theme.cardBorder, shape).padding(6.dp),
                    choose = choose,
                )
            }
        },
        open = open,
    )
}

/**
 * The header's round button that opens and closes the week: blue while it is open, or while the
 * day on screen isn't today (with the week closed, that is what says so).
 */
@Composable
fun WeekButton(open: Boolean, away: Boolean, modifier: Modifier = Modifier, toggle: () -> Unit) {
    val on = open || away
    Box(
        modifier
            .plainButton(label = if (open) L("Hide the week") else L("Choose another day"), onClick = toggle)
            .size(36.dp)
            .background(if (on) Theme.wash(Theme.blue, 10.0) else Theme.surface, CircleShape)
            .border(Theme.borderWidth, if (on || LocalHeaderButtons.current) Theme.blue else Theme.borderSoft, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Glyph("calendar-days", 16.dp, tint = if (on) Theme.blue else Theme.inkSoft)
    }
}

/**
 * - `day`: the day chosen (`asked`, where a page reads it before showing it).
 * - `dots`: only what the page shows.
 * - `first`, `last`: the first and the last day that can be chosen.
 * - `endsToday`: weeks end today, where no day ahead can be opened.
 * - `turnsDay`: the arrows move the chosen day with the week: the page shows several days.
 * - `wholeWeek`: the page shows the whole week: all of it is marked, not one day.
 */
@Composable
fun WeekStrip(
    day: String,
    today: String,
    marks: DayMarks,
    shownWeek: ShownWeek,
    dots: Set<WeekDots> = WeekDots.all,
    first: String? = null,
    last: String? = null,
    endsToday: Boolean = false,
    turnsDay: Boolean = false,
    wholeWeek: Boolean = false,
    modifier: Modifier = Modifier,
    choose: (String) -> Unit,
) {
    val workspace = Workspace.shared
    val limits = WeekDays.limits(first, last, today)
    val start = shownWeek.start(day, today, endsToday, turnsDay)
    LaunchedEffect(shownWeek, day, today, turnsDay) {
        if (turnsDay) shownWeek.reset() else shownWeek.follow(day, today)
    }
    val move: (Int) -> Unit = { weeks ->
        // As it is now: two quick taps turn it twice.
        val from = shownWeek.start(day, today, endsToday, turnsDay)
        if (WeekDays.canTurn(from, weeks, limits)) {
            // Its week follows the day.
            if (turnsDay) choose(WeekDays.turnDay(day, weeks, limits))
            else shownWeek.turn(WeekDays.shift(from, weeks * 7), day, today)
        }
    }
    val swipe by rememberUpdatedState(move)

    val load by rememberUpdatedState<suspend () -> Unit> { marks.load(start, workspace.current?.clinicId, workspace.locationId, dots) }
    LaunchedEffect(start, workspace.scopeVersion, dots) { load() }
    LaunchedEffect(Unit) { AppEvents.dataChanged.collect { launch { load() } } }

    Column(
        modifier
            .fillMaxWidth()
            .pointerInput(Unit) { detectWeekSwipes { swipe(it) } },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        WeekHeader(
            month = WeekDays.months(start, today),
            day = day,
            limits = limits,
            choose = choose,
            backToToday = if (!WeekDays.isAway(start, day, today, endsToday, wholeWeek)) null else ({
                shownWeek.turn(WeekDays.start(today, today, endsToday), day, today)
                if (day != today) choose(today)
            }),
            canMove = { WeekDays.canTurn(start, it, limits) },
            move = move,
        )
        AnimatedContent(
            targetState = DrawnWeek(start, today),
            modifier = Modifier.fillMaxWidth().clipToBounds(),
            transitionSpec = {
                val from = initialState
                val to = targetState
                // Midnight only counts the same days again, and with the phone's animations off nothing slides.
                if (from.today != to.today || !ValueAnimator.areAnimatorsEnabled()) {
                    EnterTransition.None togetherWith ExitTransition.None
                } else {
                    val side = if (to.start > from.start) 1 else -1
                    (slideInHorizontally(tween(350, easing = turning)) { side * it } + fadeIn(tween(350))) togetherWith
                        (slideOutHorizontally(tween(350, easing = turning)) { -side * it } + fadeOut(tween(350)))
                } using null
            },
            label = "week",
        ) { week ->
            // A week on its way out can't be tapped, nor read by TalkBack.
            val leaves = transition.targetState == EnterExitState.PostExit
            val whole = wholeWeek && week.start == WeekDays.start(day, today, endsToday)
            Row(
                Modifier
                    .fillMaxWidth()
                    .then(if (whole) Modifier.background(Theme.wash(Theme.blue, 10.0), dayShape) else Modifier)
                    .then(if (leaves) Modifier.clearAndSetSemantics {} else Modifier),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                for (index in 0 until 7) {
                    val key = WeekDays.shift(week.start, index)
                    WeekDayTile(
                        key, chosen = key == day && !wholeWeek, isToday = key == today, mark = marks.of(key)?.only(dots),
                        can = key in limits, enabled = !leaves, modifier = Modifier.weight(1f),
                    ) { choose(key) }
                }
            }
        }
    }
}

// MARK: The month and its arrows

@Composable
private fun WeekHeader(
    month: String,
    day: String,
    limits: ClosedRange<String>,
    choose: (String) -> Unit,
    backToToday: (() -> Unit)?,
    canMove: (Int) -> Boolean,
    move: (Int) -> Unit,
) {
    // With large text the month has its own line: beside the buttons it would be cut.
    val stacked = LocalDensity.current.fontScale >= 1.3f
    Column(Modifier.fillMaxWidth()) {
        if (stacked) WeekMonth(month, day, limits, choose = choose)
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (stacked) Spacer(Modifier.weight(1f)) else Box(Modifier.weight(1f)) { WeekMonth(month, day, limits, choose = choose) }
            if (backToToday != null) {
                val hint = L("Back to today")
                PMButton(
                    L("Today"), variant = ButtonVariant.link, size = ButtonSize.slim,
                    modifier = Modifier.minimumInteractiveComponentSize().semantics { onClick(label = hint) { backToToday(); true } },
                    action = backToToday,
                )
            }
            WeekArrow("chevron-left", L("Previous week"), on = canMove(-1)) { move(-1) }
            WeekArrow("chevron-right", L("Next week"), on = canMove(1)) { move(1) }
        }
    }
}

/** The month opens the calendar, to go straight to any day. */
@Composable
private fun WeekMonth(month: String, day: String, limits: ClosedRange<String>, modifier: Modifier = Modifier, choose: (String) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    val hint = L("Choose another day")
    Row(
        modifier
            .semantics {
                heading()
                onClick(label = hint) { picking = true; true }
            }
            .plainButton { picking = true }
            .heightIn(min = 48.dp)
            .padding(horizontal = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FittedText(month, Modifier.weight(1f, fill = false), style = Theme.heading(18), color = Theme.inkStrong, minimumScaleFactor = 0.8f)
        Glyph("chevron-down", 14.dp, tint = Theme.inkSoft)
    }
    val initial = WeekDays.date(day.coerceIn(limits))
    if (picking && initial != null) {
        DayPickerSheet(
            initial = initial,
            min = WeekDays.date(limits.start),
            max = WeekDays.date(limits.endInclusive),
            onPick = { date ->
                val key = date.toString()
                if (key != day && key in limits) choose(key)
            },
            onDismiss = { picking = false },
        )
    }
}

@Composable
private fun WeekArrow(icon: String, label: String, on: Boolean, action: () -> Unit) {
    Box(
        Modifier
            .size(48.dp)
            .alpha(if (on) 1f else 0.35f)
            .plainButton(enabled = on, label = label, onClick = action),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(34.dp).background(Theme.wash(Theme.blue, 10.0), CircleShape), contentAlignment = Alignment.Center) {
            Glyph(icon, 16.dp, tint = Theme.blue)
        }
    }
}

// MARK: The seven days

private val dayShape = RoundedCornerShape(16.dp)

@Composable
private fun WeekDayTile(
    key: String,
    chosen: Boolean,
    isToday: Boolean,
    mark: DayMark?,
    /** A day that can be chosen. */
    can: Boolean,
    enabled: Boolean,
    modifier: Modifier,
    choose: () -> Unit,
) {
    val visits = (mark?.visits ?: 0) > 0
    val stays = (mark?.stays ?: 0) > 0
    val fill by animateColorAsState(if (chosen) Theme.blue else Theme.blue.copy(alpha = 0f), tween(200, easing = EaseOut), label = "day fill")
    val name by animateColorAsState(
        if (chosen) Theme.onBlue else if (isToday) Theme.blue else Theme.inkSoft, tween(200, easing = EaseOut), label = "day name",
    )
    val number by animateColorAsState(
        if (chosen) Theme.onBlue else if (visits || stays || isToday) Theme.inkStrong else Theme.inkSoft, tween(200, easing = EaseOut), label = "day number",
    )
    // The counts are part of its name, so TalkBack still says whether it is the one chosen.
    val spoken = (listOf(if (isToday) "${L("Today")}, ${WeekDays.long(key)}" else WeekDays.long(key)) + spokenMarks(mark)).joinToString(", ")
    Box(
        modifier
            .heightIn(min = 68.dp)
            .alpha(if (can) 1f else 0.35f)
            .background(fill, dayShape)
            .border(Theme.borderWidth, if (isToday && !chosen) Theme.blue else Color.Transparent, dayShape)
            .semantics {
                selected = chosen
                contentDescription = spoken
            }
            .plainButton(enabled = can && enabled, onClick = choose),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 8.dp).clearAndSetSemantics {},
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            FittedText(
                if (isToday) L("Today") else WeekDays.weekday(key), style = Theme.text(12, FontWeight.Bold),
                color = name, minimumScaleFactor = 0.7f, textAlign = TextAlign.Center,
            )
            FittedText(
                key.takeLast(2).trimStart('0'), style = Theme.heading(19).copy(fontFeatureSettings = "tnum"),
                color = number, minimumScaleFactor = 0.7f, textAlign = TextAlign.Center,
            )
            Row(Modifier.height(6.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                if (visits) Box(Modifier.size(6.dp).background(if (chosen) Theme.onBlue else Theme.blue, CircleShape))
                if (stays) Box(Modifier.size(6.dp).background(Theme.mango, CircleShape))
            }
        }
    }
}

/** What the dots say, for whoever doesn't see them; nothing where it isn't known. */
private fun spokenMarks(mark: DayMark?): List<String> = listOfNotNull(
    mark?.visits?.let { if (it == 0) L("No visits") else LP(it, "%d visit", "%d visits") },
    mark?.stays?.takeIf { it > 0 }?.let { LP(it, "%d stay arriving or leaving", "%d stays arriving or leaving") },
)

// MARK: Turning

/**
 * A swipe sideways turns the week. It is taken only once it is clearly sideways (from there the
 * page doesn't scroll and the day under the finger isn't chosen); the page's own scroll is left alone.
 */
private suspend fun PointerInputScope.detectWeekSwipes(turn: (Int) -> Unit) = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false)
    var moved = Offset.Zero
    var taken = false
    while (true) {
        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
        if (!taken && change.isConsumed) return@awaitEachGesture
        moved = change.position - down.position
        if (!taken && abs(moved.x) > viewConfiguration.touchSlop && WeekDays.sideways(moved.x, moved.y)) taken = true
        if (taken) change.consume()
        if (change.changedToUpIgnoreConsumed()) break
        if (!taken) {
            // Whatever is around it answers after this: the page has started to scroll.
            val after = awaitPointerEvent(PointerEventPass.Final).changes.firstOrNull { it.id == down.id }
            if (after == null || after.isConsumed) return@awaitEachGesture
        }
    }
    if (taken) turn(WeekDays.swiped(moved.x.toDp().value, moved.y.toDp().value))
}
