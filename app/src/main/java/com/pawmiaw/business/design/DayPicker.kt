package com.pawmiaw.business

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerState
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.drop
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.time.temporal.WeekFields

//
//  What opens from a date or a time field (iOS DayPicker.swift; web date-picker-field.tsx,
//  date-range-field.tsx, time-select.tsx, pickers.css). It opens outside the form, so it has its
//  own colour: butter, the "when" of every form. A sheet (iOS: a popover on an iPad, a sheet on
//  an iPhone).
//
//  - `DayPicker`: the day pop-up — the chosen day in full on a butter band, the month calendar
//    (Material's, in the app's colours and language), Today / Tomorrow (when they can be chosen;
//    never for a day that has already happened), and Clear on an optional day.
//  - `DateRangeField`: two days chosen together (a stay's arrival and leaving): both ends as
//    tiles, one calendar, tap the start then the end, the days between shaded.
//  - `TimePicker`: the times of a day by part of it (Before dawn, Morning, Afternoon, Evening,
//    sticky), four to a row, the chosen one filled.
//

/** "yyyy-MM-dd" ↔ a calendar day, read without a time zone shift. */
object DayKeys {
    fun date(day: String?): LocalDate? {
        val text = day.nonEmpty ?: return null
        return runCatching { LocalDate.parse(text.take(10)) }.getOrNull()
    }

    fun key(date: LocalDate): String = date.toString()
    val today: String get() = DateText.dayKey()

    fun adding(days: Int, to: String): String = date(to)?.plusDays(days.toLong())?.let(::key) ?: to

    fun between(start: String, end: String): Int? {
        val from = date(start) ?: return null
        val to = date(end) ?: return null
        return ChronoUnit.DAYS.between(from, to).toInt()
    }

    private fun format(day: String, template: String): String {
        val date = date(day) ?: return day
        val text = DateText.format(date.atTime(12, 0).toInstant(ZoneOffset.UTC), template, ZoneOffset.UTC)
        return text.replaceFirstChar { it.titlecase(appLocale) }
    }

    /** "Martes, 1 de diciembre de 2026" (the pop-up's band). */
    fun full(day: String): String = format(day, "EEEEdMMMMyyyy")
    /** "1 dic 2026" (a field's value). */
    fun short(day: String): String = format(day, "dMMMyyyy")
    /** "Mar 1 dic" (a range's ends). */
    fun withWeekday(day: String): String = format(day, "EEEdMMM")
}

/**
 * A pop-up of the date and time fields (iOS `.pickerPopover(isPresented:height:)`): a sheet that
 * fits its content. Fields inside it are drawn alone, not as the tile it opened from.
 */
@Composable
fun PickerPopover(isPresented: MutableState<Boolean>, height: Dp = 560.dp, content: @Composable () -> Unit) {
    if (!isPresented.value) return
    AppSheet(onDismissRequest = { isPresented.value = false }) {
        Column(Modifier.fillMaxWidth().heightIn(max = maxOf(height, 560.dp) + 120.dp).navigationBarsPadding().padding(top = 18.dp)) {
            content()
        }
    }
}

/** The butter band on top of a pop-up (web `.picker-head`). */
@Composable
private fun PickerHead(text: String, size: Int = 16) {
    Text(
        text,
        style = Theme.heading(size),
        color = Theme.inkStrong,
        modifier = Modifier
            .fillMaxWidth()
            .background(Theme.wash(Hue.butter.color, 22.0))
            .padding(horizontal = 16.dp, vertical = 12.dp),
    )
}

// MARK: - One day

/** The day pop-up's content (web `DatePickerField`'s popover). Days are "yyyy-MM-dd"; `onPick("")` clears. */
@Composable
fun DayPicker(
    day: String,
    min: String? = null,
    max: String? = null,
    /** A day that has already happened (a birthday): nothing after today, no shortcuts. */
    pastOnly: Boolean = false,
    /** Offers Clear while there is a day. */
    clearable: Boolean = false,
    onPick: (String) -> Unit,
) {
    val dismiss = LocalDismiss.current
    val latest: String? = if (!pastOnly) max else (max?.let { minOf(it, DayKeys.today) } ?: DayKeys.today)
    fun allowed(key: String): Boolean = (min?.let { key >= it } ?: true) && (latest?.let { key <= it } ?: true)
    val shortcuts = if (pastOnly) emptyList() else {
        val today = DayKeys.today
        listOf(L("Today") to today, L("Tomorrow") to DayKeys.adding(1, today)).filter { allowed(it.second) }
    }
    val lower = DayKeys.date(min)
    val upper = DayKeys.date(latest)?.let { if (lower != null && it < lower) lower else it }

    fun pick(key: String) {
        onPick(key)
        dismiss()
    }

    Column(Modifier.fillMaxWidth().background(Theme.surface)) {
        PickerHead(if (day.isEmpty()) L("Choose a day") else DayKeys.full(day))
        val state = remember {
            val start = DayKeys.date(day) ?: DayKeys.date(DayKeys.today) ?: LocalDate.now()
            val clamped = start.let { if (lower != null && it < lower) lower else it }.let { if (upper != null && it > upper) upper else it }
            val firstYear = maxOf(DatePickerDefaults.YearRange.first, lower?.year ?: DatePickerDefaults.YearRange.first)
            val lastYear = maxOf(firstYear, minOf(DatePickerDefaults.YearRange.last, upper?.year ?: DatePickerDefaults.YearRange.last))
            DatePickerState(
                locale = appLocale,
                initialSelectedDateMillis = if (day.isEmpty()) null else clamped.toEpochDay() * DAY_MILLIS,
                initialDisplayedMonthMillis = clamped.toEpochDay() * DAY_MILLIS,
                yearRange = firstYear..lastYear,
                selectableDates = object : SelectableDates {
                    override fun isSelectableDate(utcTimeMillis: Long): Boolean {
                        val date = LocalDate.ofEpochDay(Math.floorDiv(utcTimeMillis, DAY_MILLIS))
                        return (lower == null || date >= lower) && (upper == null || date <= upper)
                    }

                    override fun isSelectableYear(year: Int): Boolean =
                        (lower == null || year >= lower.year) && (upper == null || year <= upper.year)
                },
            )
        }
        LaunchedEffect(state) {
            snapshotFlow { state.selectedDateMillis }.drop(1).collect { millis ->
                if (millis != null) {
                    val key = DayKeys.key(LocalDate.ofEpochDay(Math.floorDiv(millis, DAY_MILLIS)))
                    if (key != day) pick(key)
                }
            }
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            BrandedDatePicker(state)
        }
        if (shortcuts.isNotEmpty() || (clearable && day.isNotEmpty())) {
            StitchedDivider()
            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                shortcuts.forEach { (name, key) ->
                    PMButton(name, variant = ButtonVariant.outline, size = ButtonSize.small) { pick(key) }
                }
                Spacer(Modifier.weight(1f))
                if (clearable && day.isNotEmpty()) {
                    PMButton(L("Clear date"), variant = ButtonVariant.ghost, size = ButtonSize.small) { pick("") }
                }
            }
        }
    }
}

/** Material's calendar in the app's colours, type and language (`PickerTheme`, DateFields.kt). */
@Composable
private fun BrandedDatePicker(state: DatePickerState) {
    PickerTheme {
        DatePicker(
            state = state,
            title = null,
            headline = null,
            showModeToggle = false,
            colors = DatePickerDefaults.colors(
                containerColor = Color.Transparent,
                weekdayContentColor = Theme.inkSoft,
                navigationContentColor = Theme.inkStrong,
                yearContentColor = Theme.inkStrong,
                currentYearContentColor = Theme.blue,
                selectedYearContentColor = Theme.onBlue,
                selectedYearContainerColor = Theme.blue,
                dayContentColor = Theme.inkStrong,
                disabledDayContentColor = Theme.inkSoft.copy(alpha = 0.38f),
                selectedDayContentColor = Theme.onBlue,
                selectedDayContainerColor = Theme.blue,
                todayContentColor = Theme.blue,
                todayDateBorderColor = Theme.blue,
                dividerColor = Theme.borderSoft,
            ),
        )
    }
}

// MARK: - Two days

/**
 * Two days chosen together (web `DateRangeField` with `tiles`): each end a tile on the form's
 * grid with its mark, the length ("2 nights") on the end; one calendar opens, tap the start then
 * the end, the days between shaded aqua. The form only hears about a finished range.
 * `single`: one day (daycare), the start alone. `minLength`: days the end must be after the start
 * (1 = at least a night; 0 = the same day allowed).
 */
@Composable
fun DateRangeField(
    start: MutableState<String>,
    end: MutableState<String>,
    startLabel: String,
    endLabel: String,
    /** "2 noches", from the days between the ends. */
    lengthLabel: ((Int) -> String)? = null,
    single: Boolean = false,
    minLength: Int = 1,
    min: String? = null,
    key: String? = null,
    form: FormState? = null,
    modifier: Modifier = Modifier,
) {
    val open = remember { mutableStateOf(false) }
    val error = key?.let { form?.error(it) }
    val hue = LocalFormHue.current ?: Hue.butter
    val length = if (single) null else DayKeys.between(start.value, end.value)
    Column(modifier.formScrollTarget(key ?: startLabel, form), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.plainButton { open.value = true }) {
            FormGrid {
                RangeEndTile(
                    icon = "calendar-days", label = startLabel,
                    value = if (start.value.isEmpty()) (if (single) L("Choose the day") else L("Add date")) else DayKeys.withWeekday(start.value),
                    empty = start.value.isEmpty(), length = null, hue = hue, invalid = error != null, open = open.value,
                )
                if (!single) {
                    RangeEndTile(
                        icon = "calendar-check", label = endLabel,
                        value = if (end.value.isEmpty()) L("Add date") else DayKeys.withWeekday(end.value),
                        empty = end.value.isEmpty(), length = length?.let { days -> lengthLabel?.invoke(days) }, hue = hue,
                        invalid = error != null, open = open.value,
                    )
                }
            }
        }
        if (error != null) Text(error, style = Theme.text(12, FontWeight.Medium), color = Theme.coral)
    }
    PickerPopover(open) {
        RangePicker(start.value, end.value, startLabel, endLabel, single, minLength, min) { from, to ->
            start.value = from
            end.value = to
            if (key != null) form?.clear(key)
        }
    }
}

@Composable
private fun RangeEndTile(icon: String, label: String, value: String, empty: Boolean, length: String?, hue: Hue, invalid: Boolean, open: Boolean) {
    val shape = RoundedCornerShape(Theme.boxRadius)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp)
            .background(Theme.inputFill, shape)
            .border(Theme.borderWidth, if (invalid) Theme.coral else if (open) Theme.blue else Theme.borderSoft, shape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FormMark(icon, hue = hue)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(label, style = Theme.text(12, FontWeight.SemiBold), color = Theme.inkSoft, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(value, style = Theme.text(15.2, FontWeight.Bold), color = if (empty) Theme.inkSoft else Theme.inkStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (length != null) {
            Text(
                length,
                style = Theme.text(12, FontWeight.Bold),
                color = Theme.inkStrong,
                modifier = Modifier.background(Theme.wash(Hue.butter.color, 38.0), CapsuleShape).padding(horizontal = 10.dp, vertical = 3.dp),
            )
        }
    }
}

/** The range's calendar: one month (two on a tablet), the chosen stretch shaded. */
@Composable
private fun RangePicker(
    start: String,
    end: String,
    startLabel: String,
    endLabel: String,
    single: Boolean,
    minLength: Int,
    min: String?,
    onPick: (String, String) -> Unit,
) {
    val dismiss = LocalDismiss.current
    val regular = LocalSizeClass.current == SizeClass.regular
    var draftStart by remember { mutableStateOf("") }
    var month by remember { mutableStateOf((start.nonEmpty ?: min ?: DayKeys.today).take(7)) }
    val choosingEnd = !single && draftStart.isNotEmpty()

    fun blocked(day: String): Boolean {
        if (min != null && day < min) return true
        if (choosingEnd) {
            val gap = DayKeys.between(draftStart, day)
            if (gap != null && gap > 0 && gap < minLength) return true
        }
        return false
    }

    fun finish(from: String, to: String) {
        onPick(from, to)
        dismiss()
    }

    fun tap(day: String) {
        val gap = if (choosingEnd) DayKeys.between(draftStart, day) else null
        when {
            single -> finish(day, day)
            choosingEnd && gap != null && gap >= minLength -> finish(draftStart, day)
            // First tap, or a day before the start: that's the start.
            else -> draftStart = day
        }
    }

    val cell: @Composable (String) -> Unit = { day ->
        val from = if (choosingEnd) draftStart else start
        val to = if (choosingEnd) "" else (if (single) start else end)
        val isEnd = day == from || (to.isNotEmpty() && day == to)
        val inside = from.isNotEmpty() && to.isNotEmpty() && day > from && day < to
        val off = blocked(day)
        val full = DayKeys.full(day)
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 40.dp)
                .then(
                    when {
                        isEnd -> Modifier.background(Theme.blue, CircleShape)
                        inside -> Modifier.background(Theme.wash(Theme.aqua, 32.0))
                        day == DayKeys.today -> Modifier.border(Theme.borderWidth, Theme.borderStrong, CircleShape)
                        else -> Modifier
                    }
                )
                .plainButton(enabled = !off) { tap(day) }
                .semantics { contentDescription = full; if (isEnd) selected = true },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                (day.takeLast(2).toIntOrNull() ?: 0).toString(),
                style = Theme.text(15, if (isEnd || inside) FontWeight.Bold else FontWeight.Medium).monospacedDigit(),
                color = if (isEnd) Theme.onBlue else if (off) Theme.inkSoft.copy(alpha = 0.5f) else Theme.inkStrong,
            )
        }
    }

    Column(Modifier.fillMaxWidth().background(Theme.surface)) {
        if (!single) {
            PickerHead(if (choosingEnd) LF("Now choose %@", endLabel.lowercase(appLocale)) else LF("Pick %@", startLabel.lowercase(appLocale)))
        }
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.Top) {
            MonthGrid(month, onMonth = { month = it }, showsArrows = true, cell = cell, modifier = Modifier.weight(1f, fill = false))
            if (regular && !single) {
                MonthGrid(RangePickerMonth.add(month, 1), onMonth = { month = RangePickerMonth.add(it, -1) }, showsArrows = false, cell = cell, modifier = Modifier.weight(1f, fill = false))
            }
        }
        if (choosingEnd) {
            StitchedDivider()
            Row(Modifier.fillMaxWidth().padding(12.dp)) {
                PMButton(L("Start over"), variant = ButtonVariant.link, size = ButtonSize.slim) { draftStart = "" }
            }
        }
    }
}

/**
 * A month as a grid of days ("yyyy-MM"), weeks from the locale's first weekday, six rows so the
 * arrows stay under the finger.
 */
@Composable
private fun MonthGrid(month: String, onMonth: (String) -> Unit, showsArrows: Boolean, cell: @Composable (String) -> Unit, modifier: Modifier = Modifier) {
    val first = DayKeys.date("$month-01")
    val title = first?.let {
        DateText.format(it.atTime(12, 0).toInstant(ZoneOffset.UTC), "MMMMyyyy", ZoneOffset.UTC).replaceFirstChar { c -> c.titlecase(appLocale) }
    } ?: month
    val firstWeekday = WeekFields.of(appLocale).firstDayOfWeek
    val days: List<String?> = if (first == null) emptyList() else {
        val lead = (first.dayOfWeek.value - firstWeekday.value + 7) % 7
        val count = first.lengthOfMonth()
        val out = MutableList<String?>(lead) { null }
        for (offset in 0 until count) out.add(DayKeys.key(first.plusDays(offset.toLong())))
        while (out.size < 42) out.add(null)
        out
    }
    val weekdays = (0 until 7).map { firstWeekday.plus(it.toLong()).getDisplayName(TextStyle.NARROW_STANDALONE, appLocale) }
    Column(modifier.widthIn(min = 280.dp, max = 340.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = Theme.heading(17), color = Theme.inkStrong, modifier = Modifier.weight(1f).semantics { heading() })
            if (showsArrows) {
                IconCircleButton("chevron-left", L("Previous month"), size = 32.dp, bordered = false) { onMonth(RangePickerMonth.add(month, -1)) }
                IconCircleButton("chevron-right", L("Next month"), size = 32.dp, bordered = false) { onMonth(RangePickerMonth.add(month, 1)) }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(Modifier.fillMaxWidth()) {
                weekdays.forEach { name ->
                    Text(name, style = Theme.text(12, FontWeight.Bold), color = Theme.inkSoft, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                }
            }
            days.chunked(7).forEach { week ->
                Row(Modifier.fillMaxWidth()) {
                    week.forEach { day ->
                        Box(Modifier.weight(1f).heightIn(min = 40.dp)) { if (day != null) cell(day) }
                    }
                }
            }
        }
    }
}

private object RangePickerMonth {
    fun add(month: String, months: Int): String {
        val parts = month.split("-").mapNotNull { it.toIntOrNull() }
        if (parts.size != 2) return month
        val total = parts[0] * 12 + (parts[1] - 1) + months
        return String.format(java.util.Locale.US, "%04d-%02d", Math.floorDiv(total, 12), Math.floorMod(total, 12) + 1)
    }
}

// MARK: - Times

/** The parts of a day, by the minute each ends (web `timesByPart`). */
object TimeParts {
    val parts: List<Pair<String, Int>> = listOf("Before dawn" to 6 * 60, "Morning" to 12 * 60, "Afternoon" to 19 * 60, "Evening" to 24 * 60)

    /** The times ("HH:mm") under the part of the day they are in; a part with none is left out. */
    fun timesByPart(options: List<String>): List<Pair<String, List<String>>> =
        parts.mapIndexedNotNull { index, (name, until) ->
            val from = if (index == 0) 0 else parts[index - 1].second
            val times = options.filter { option ->
                val minute = TimeField.minutes(option) ?: 0
                minute >= from && minute < until
            }
            if (times.isEmpty()) null else name to times
        }

    /** The part's words in the app's language. */
    fun title(name: String): String = when (name) {
        "Before dawn" -> L("Before dawn")
        "Morning" -> L("Morning")
        "Afternoon" -> L("Afternoon")
        else -> L("Evening")
    }
}

/**
 * The times pop-up (web `TimeSelect`'s list): the parts of the day as sticky butter bands, the
 * times four to a row (two for half hours) on the muted ground, the chosen one filled PAW Blue.
 * An empty choice ("No set time") goes first, across the row.
 * `inline = true` is the same grid inside a form (`TimeGridField`, a request's free times): no
 * scroll of its own, the parts' bands rounded, and a pick closes nothing.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TimePicker(
    value: String,
    options: List<String>,
    emptyTitle: String? = null,
    columns: Int = 4,
    label: (String) -> String = TimeField::clock,
    inline: Boolean = false,
    onPick: (String) -> Unit,
) {
    val dismiss = LocalDismiss.current
    val parts = remember(options) { TimeParts.timesByPart(options) }
    val cell: @Composable (String, String, Modifier) -> Unit = { time, title, modifier ->
        val chosen = time == value
        Box(
            modifier
                .heightIn(min = 40.dp)
                .background(if (chosen) Theme.blue else Theme.surfaceMuted, RoundedCornerShape(Theme.chipRadius))
                .plainButton {
                    onPick(time)
                    if (!inline) dismiss()
                }
                .semantics { if (chosen) selected = true },
            contentAlignment = Alignment.Center,
        ) {
            FittedText(
                title,
                style = Theme.text(13, FontWeight.SemiBold).monospacedDigit(),
                color = if (chosen) Theme.onBlue else Theme.inkStrong,
                minimumScaleFactor = 0.8f,
                textAlign = TextAlign.Center,
            )
        }
    }
    val rows: @Composable (List<String>) -> Unit = { times ->
        times.chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { time -> cell(time, label(time), Modifier.weight(1f)) }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
    if (inline) {
        // In a form: each part's band, then its times.
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (emptyTitle != null) cell("", emptyTitle, Modifier.fillMaxWidth())
            parts.forEach { (name, times) ->
                key(name) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            TimeParts.title(name),
                            Modifier
                                .fillMaxWidth()
                                .background(Theme.wash(Hue.butter.color, 22.0), RoundedCornerShape(Theme.chipRadius))
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                                .semantics { heading() },
                            style = Theme.heading(14),
                            color = Theme.inkStrong,
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { rows(times) }
                    }
                }
            }
        }
        return
    }
    val list = rememberLazyListState()
    // Opens on the chosen time.
    LaunchedEffect(Unit) {
        val part = parts.indexOfFirst { value.isNotEmpty() && value in it.second }
        if (part >= 0) list.scrollToItem((if (emptyTitle != null) 1 else 0) + part * 2)
    }
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 520.dp).background(Theme.surface), state = list) {
        if (emptyTitle != null) {
            item(key = "empty") { cell("", emptyTitle, Modifier.fillMaxWidth().padding(12.dp)) }
        }
        parts.forEach { (name, times) ->
            stickyHeader(key = "head-$name") { PickerHead(TimeParts.title(name), size = 14) }
            item(key = "times-$name") {
                Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    rows(times)
                }
            }
        }
    }
}

/**
 * The times of a day as a grid inside the form (web `TimeSelect`'s list, shown in place instead
 * of a pop-up): a `FormField` tile with its mark and name, the parts of the day, the chosen time
 * filled PAW Blue. `value` and `options` are "HH:mm". `timeLabel`: the words for a time.
 */
@Composable
fun TimeGridField(
    label: String,
    value: String,
    options: List<String>,
    key: String? = null,
    form: FormState? = null,
    icon: String? = "clock-3",
    hue: Hue? = null,
    hint: String? = null,
    required: Boolean = false,
    emptyTitle: String? = null,
    columns: Int = 4,
    timeLabel: (String) -> String = TimeField::clock,
    modifier: Modifier = Modifier,
    onPick: (String) -> Unit,
) {
    FormField(label = label, key = key, hint = hint, form = form, required = required, icon = icon, hue = hue, below = true, modifier = modifier) {
        TimePicker(value = value, options = options, emptyTitle = emptyTitle, columns = columns, label = timeLabel, inline = true) { time ->
            if (key != null) form?.clear(key)
            onPick(time)
        }
    }
}

private const val DAY_MILLIS = 86_400_000L
