package com.pawmiaw.business.schedule

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pawmiaw.business.*
import com.pawmiaw.business.clients.ClientsAddress
import com.pawmiaw.business.clients.ClientsAddressSheet
import com.pawmiaw.business.clients.ClientsHome
import com.pawmiaw.business.hospital.HospTone
import com.pawmiaw.business.hospital.HospVitalsDraft
import com.pawmiaw.business.hospital.HospVitalsError
import com.pawmiaw.business.hospital.HospVitalsFields
import com.pawmiaw.business.hospital.HospWords
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

//
//  SchedBookingExtras.kt (iOS SchedBookingExtras.swift)
//
//  The booking sheet's optional parts (web provider-appointment-sheet.tsx):
//  "Does this visit repeat?" (lib/visit-repeat.ts, booking-repeat-fields.tsx),
//  where a home visit happens (addresses/visit-address-picker.tsx), and the
//  emergency triage at arrival (hospital/triage-fields.tsx), which the
//  walk-in, the check-in and the visit's triage card share.
//

// MARK: - Repeating bookings

/** A repeating booking: every N weeks a number of times, or on chosen weekdays until a day. */
data class SchedRepeatDraft(
    var on: Boolean = false,
    /** A preset's id, or "custom" for "Other…". */
    var choice: String = "custom",
    /** "weeks" or "weekdays". */
    var mode: String = "weeks",
    var everyWeeks: Int = 1,
    var occurrences: Int = 8,
    /** ISO weekdays, 1 (Monday) … 7 (Sunday). */
    var weekdays: List<Int> = emptyList(),
    /** "yyyy-MM-dd", inclusive; null = four weeks after the first visit. */
    var until: String? = null,
)

object SchedRepeat {
    const val maxWeeks = 26
    const val maxVisits = 120

    data class Preset(val id: String, val label: String, val mode: String, val everyWeeks: Int, val occurrences: Int, val weekdays: List<Int> = emptyList())

    /** Only a walk, sitting, class or daycare repeats; anyone else says when it comes back on finishing. */
    fun repeats(category: String?): Boolean = listOf("walker", "sitter", "trainer", "daycare").contains(category ?: "")

    fun presets(category: String?): List<Preset> {
        val weekly = { n: Int -> Preset(id = "weekly", label = L("Every week"), mode = "weeks", everyWeeks = 1, occurrences = n) }
        val every = { weeks: Int, n: Int -> Preset(id = "every-$weeks", label = if (weeks == 2) L("Every 2 weeks") else L("Every 4 weeks"), mode = "weeks", everyWeeks = weeks, occurrences = n) }
        val weekdays = Preset(id = "weekdays", label = L("Monday to Friday"), mode = "weekdays", everyWeeks = 1, occurrences = 0, weekdays = listOf(1, 2, 3, 4, 5))
        return when (category) {
            "walker", "sitter", "daycare" -> listOf(weekdays, weekly(8), every(2, 6))
            "trainer" -> listOf(weekly(6), every(2, 6))
            else -> listOf(weekly(4), every(2, 4), every(4, 3))
        }
    }

    /** 1 Monday … 7 Sunday. */
    fun isoWeekday(day: String): Int = SchedDay.start(day).atZone(SchedDay.zone).dayOfWeek.value

    fun defaultUntil(first: String): String = SchedDay.addDays(first, 28)
    fun lastUntil(first: String): String = SchedDay.addDays(first, maxWeeks * 7)

    /** The chosen weekdays with the first visit's day always in, in week order. */
    fun weekdays(chosen: List<Int>, first: String): List<Int> =
        (chosen + isoWeekday(first)).toSet().filter { it in 1..7 }.sorted()

    fun untilProblem(first: String, until: String): Boolean = until < first || until > lastUntil(first)

    /** The days the repeat books, the first visit included (as the server counts them). */
    fun dates(draft: SchedRepeatDraft, first: String): List<String> {
        if (!draft.on) return emptyList()
        val every = maxOf(1, minOf(maxWeeks, draft.everyWeeks))
        if (draft.mode == "weeks") {
            val count = maxOf(2, minOf(52, draft.occurrences))
            return (0 until count).map { SchedDay.addDays(first, it * every * 7) }
        }
        val until = draft.until ?: defaultUntil(first)
        if (untilProblem(first, until)) return emptyList()
        val chosen = weekdays(draft.weekdays, first)
        val monday = SchedDay.addDays(first, 1 - isoWeekday(first))
        val days = mutableListOf<String>()
        var week = 0
        while (days.size < maxVisits) {
            val start = SchedDay.addDays(monday, week * 7)
            if (start > until) break
            for (weekday in chosen) {
                val day = SchedDay.addDays(start, weekday - 1)
                if (day < first || day > until) continue
                if (days.size < maxVisits) days.add(day)
            }
            week += every
        }
        return days
    }

    /** What `repeat` carries on the booking; null when it doesn't repeat. */
    fun body(draft: SchedRepeatDraft, first: String): Map<String, Any>? {
        if (!draft.on) return null
        val every = maxOf(1, minOf(maxWeeks, draft.everyWeeks))
        if (draft.mode == "weekdays") {
            return mapOf("everyWeeks" to every, "weekdays" to weekdays(draft.weekdays, first), "until" to (draft.until ?: defaultUntil(first)))
        }
        return mapOf("everyWeeks" to every, "occurrences" to maxOf(2, minOf(52, draft.occurrences)))
    }

    fun weekdayLabel(weekday: Int): String = when (weekday) {
        1 -> L("Mon")
        2 -> L("Tue")
        3 -> L("Wed")
        4 -> L("Thu")
        5 -> L("Fri")
        6 -> L("Sat")
        else -> L("Sun")
    }
}

/** "Does this visit repeat?": no, the service's usual rhythms, or "Other…" with every option. The dates it books are listed. */
@Composable
fun SchedRepeatFields(
    draft: MutableState<SchedRepeatDraft>,
    /** The first visit's day. */
    firstDay: String,
    category: String?,
    modifier: Modifier = Modifier,
) {
    val shown = 8
    val value = draft.value
    val presets = SchedRepeat.presets(category)
    val choice = if (!value.on) "none" else if (presets.any { it.id == value.choice }) value.choice else "custom"
    val until = value.until ?: SchedRepeat.defaultUntil(firstDay)
    val dates = SchedRepeat.dates(value, first = firstDay)

    fun pick(preset: SchedRepeat.Preset) {
        draft.value = draft.value.copy(
            on = true,
            choice = preset.id,
            mode = preset.mode,
            everyWeeks = preset.everyWeeks,
            occurrences = if (preset.mode == "weeks") preset.occurrences else draft.value.occurrences,
            weekdays = preset.weekdays,
            until = if (preset.mode == "weekdays" && draft.value.until == null) SchedRepeat.defaultUntil(firstDay) else draft.value.until,
        )
    }

    fun pickChoice(picked: String) {
        when (picked) {
            "none" -> draft.value = draft.value.copy(on = false)
            "custom" -> draft.value = draft.value.copy(on = true, choice = "custom")
            else -> presets.firstOrNull { it.id == picked }?.let { pick(it) }
        }
    }

    val choiceOptions = listOf(OptionCard("none", title = L("Does not repeat"), icon = null, hue = Hue.butter)) +
        presets.map { OptionCard(it.id, title = it.label, icon = null, hue = Hue.butter) } +
        listOf(OptionCard("custom", title = L("Other…"), icon = null, hue = Hue.butter))

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FormChoices(options = choiceOptions, selection = stateOf<String>({ choice }, { pickChoice(it) }), minimum = 150.dp)
        if (value.on) {
            if (choice == "custom") {
                Segmented(
                    options = listOf(
                        Segmented.Option("weeks", L("Every N weeks")),
                        Segmented.Option("weekdays", L("On these days")),
                    ),
                    selection = stateOf({ draft.value.mode }, { draft.value = draft.value.copy(mode = it) }),
                    look = Segmented.Look.raised,
                    label = L("Repeat"),
                )
                if (value.mode == "weekdays") SchedWeekdayChips(draft, firstDay)
                FormStepper(
                    L("Every"), value = stateOf({ draft.value.everyWeeks }, { draft.value = draft.value.copy(everyWeeks = it) }),
                    range = 1..SchedRepeat.maxWeeks, icon = "repeat",
                ) { "$it ${L("week(s)")}" }
            }
            if (value.mode == "weeks") {
                FormStepper(
                    L("How many times"), value = stateOf({ draft.value.occurrences }, { draft.value = draft.value.copy(occurrences = it) }),
                    range = 2..52, icon = "hash",
                ) { "$it ${L("visits in all")}" }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    DayField(
                        label = L("Until"),
                        day = stateOf({ until }, { draft.value = draft.value.copy(until = it) }),
                        min = firstDay,
                        max = SchedRepeat.lastUntil(firstDay),
                    )
                    if (SchedRepeat.untilProblem(firstDay, until)) {
                        Text(L("Choose an end date within 26 weeks of the first visit"), style = Theme.text(13, FontWeight.SemiBold), color = Theme.coralText)
                    } else if (value.mode == "weekdays") {
                        val days = SchedRepeat.weekdays(value.weekdays, first = firstDay).joinToString(", ") { SchedRepeat.weekdayLabel(it) }
                        Text(LF("%@ visits · %@ · until %@", dates.size.toString(), days, SchedDay.shortLabel(until)), style = Theme.captionFont, color = Theme.inkSoft)
                    }
                }
            }
            if (dates.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    FlowLayout(spacing = 6.dp) {
                        dates.take(shown).forEach { day ->
                            Text(
                                SchedDay.shortLabel(day),
                                style = Theme.text(12, FontWeight.SemiBold),
                                color = Theme.inkStrong,
                                modifier = Modifier
                                    .background(Theme.blueWash, RoundedCornerShape(50))
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                        if (dates.size > shown) {
                            Text(LF("and %@ more", (dates.size - shown).toString()), style = Theme.text(12, FontWeight.SemiBold), color = Theme.inkSoft)
                        }
                    }
                    Text(LF("%@ visits are booked now. Days that are closed or already taken are skipped.", dates.size.toString()), style = Theme.captionFont, color = Theme.inkSoft)
                }
            }
        }
    }
}

@Composable
private fun SchedWeekdayChips(draft: MutableState<SchedRepeatDraft>, firstDay: String) {
    val locked = SchedRepeat.isoWeekday(firstDay)
    FormChoices(
        options = (1..7).map { OptionCard(it, title = SchedRepeat.weekdayLabel(it), icon = if (it == locked) "lock" else null, hue = Hue.butter) },
        selection = stateOf<Set<Int>>(
            { SchedRepeat.weekdays(draft.value.weekdays, first = firstDay).toSet() },
            // The first visit's day is always one of them.
            { draft.value = draft.value.copy(weekdays = SchedRepeat.weekdays(it.toList(), first = firstDay)) },
        ),
        minimum = 96.dp,
    )
}

// MARK: - Where a home visit happens

/**
 * The client's addresses (the family's and the business's) as cards, the default first; a new
 * one added without leaving the booking; and the arrival notes that travel with the visit.
 */
@Composable
fun SchedAddressPicker(
    clientId: String,
    addressId: MutableState<String?>,
    accessNotes: MutableState<String>,
    error: String? = null,
    /** Its own "Where" title; false inside a sheet's "Where" block, which has it. */
    titled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val workspace = Workspace.shared
    var home by remember { mutableStateOf<ClientsHome?>(null) }
    var failed by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun sorted(from: ClientsHome?): List<ClientsAddress> =
        (from?.addresses ?: emptyList()).filter { it.status != "archived" }
            .sortedWith(compareBy<ClientsAddress> { if (it.isDefault == true) 0 else 1 }.thenBy { it.name })
    val addresses = sorted(home)
    val canEdit = workspace.can(Permission.clientsEdit)

    /** The default is chosen first; a choice that is no longer the client's falls back to it. A new one is chosen. */
    suspend fun load(selectNew: Boolean) {
        val before = sorted(home).map { it.id }.toSet()
        try {
            home = API.get<ClientsHome>("/provider-clients/$clientId/home")
            failed = false
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            failed = true
            return
        }
        val now = sorted(home)
        if (selectNew) {
            val added = now.firstOrNull { !before.contains(it.id) }
            if (added != null) {
                addressId.value = added.id
                Toast.show(L("Address added."))
                return
            }
        }
        val chosen = addressId.value
        if (chosen != null && now.any { it.id == chosen }) return
        addressId.value = now.firstOrNull { it.isDefault == true }?.id ?: now.firstOrNull()?.id
    }

    LaunchedEffect(clientId) { load(selectNew = false) }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (titled || (canEdit && addresses.isNotEmpty())) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (titled) Text(L("Where"), style = Theme.text(15, FontWeight.Bold), color = Theme.inkStrong)
                Spacer(Modifier.weight(1f))
                if (canEdit && addresses.isNotEmpty()) {
                    PMButton(L("New address"), systemImage = "plus", variant = ButtonVariant.link, size = ButtonSize.slim) { adding = true }
                }
            }
        }
        if (failed && home == null) {
            FormNotice(tone = FormNotice.Tone.warn, title = L("Couldn’t load the addresses.")) {
                PMButton(L("Try again"), variant = ButtonVariant.link, size = ButtonSize.slim) { scope.launch { load(selectNew = false) } }
            }
        } else if (home == null) {
            SchedProgressView()
        } else if (addresses.isEmpty()) {
            FormNotice(
                tone = FormNotice.Tone.info,
                title = L("No address yet"),
                message = if (canEdit) L("A home visit needs the client’s address. Add it here.") else L("Ask someone who can edit clients to add the address."),
                icon = "map-pin",
                action = if (canEdit) ({ PMButton(L("Add address"), systemImage = "plus", size = ButtonSize.small) { adding = true } }) else null,
            )
        } else {
            FormChoices(options = addresses.map { schedAddressOption(it) }, selection = addressId, invalid = error != null, stacked = true)
        }
        if (error != null) Text(error, style = Theme.text(12, FontWeight.Medium), color = Theme.coral)
        PMTextField(
            L("Arrival & access notes"),
            text = accessNotes,
            prompt = L("Ring the side door; the dog barks but is friendly."),
            hint = L("Travels with this visit. Codes and keys go in the address’s access details."),
            optional = true,
            multiline = true,
            icon = "notebook-pen",
        )
    }

    if (adding) {
        AppSheet(onDismissRequest = { adding = false }) {
            ClientsAddressSheet(clientId = clientId, address = null, makeDefault = addresses.isEmpty()) { load(selectNew = true) }
        }
    }
}

/** An address as a choice card: its name, the address and its reference, its tags, whether its access details are written. */
private fun schedAddressOption(address: ClientsAddress): OptionCard<String> {
    val tags = listOfNotNull(if (address.isDefault == true) L("Default") else null, if (address.source == "family") L("From the family") else null)
    val detail = listOfNotNull(address.formatted ?: address.line1 ?: "—", address.reference.nonEmpty).joinToString("\n")
    return OptionCard(
        address.id, title = address.label.nonEmpty ?: L("Address"), description = detail, icon = "map-pin",
        badge = if (tags.isEmpty()) null else tags.joinToString(" · "), hue = Hue.mint,
        footer = if (address.vault?.hasVault == true) L("Access details written") else null,
    )
}

// MARK: - Emergency triage

/** The triage typed at arrival (a walk-in, a check-in) or on the visit. */
data class SchedTriageDraft(
    var on: Boolean = false,
    var priority: String? = null,
    var reason: String = "",
    var vitals: HospVitalsDraft = HospVitalsDraft(),
) {
    sealed class Missing {
        data object priority : Missing()
        data object reason : Missing()
        data class vital(val field: HospVitalsDraft.Field) : Missing()
    }

    /** What is sent (null when it isn't an emergency), or what is missing. The visit's reason stands in for a blank one. */
    fun parsed(fallbackReason: String = ""): Pair<Map<String, Any?>?, Missing?> {
        if (!on) return Pair(null, null)
        val priority = priority ?: return Pair(null, Missing.priority)
        val why = reason.nonEmpty ?: fallbackReason.nonEmpty ?: return Pair(null, Missing.reason)
        val result = vitals.parsed()
        val problem = result.exceptionOrNull()
        if (problem != null) {
            val field = (problem as? HospVitalsError)?.field ?: HospVitalsDraft.Field.temperatureC
            return Pair(null, Missing.vital(field))
        }
        return Pair(mapOf("priority" to priority, "reason" to why, "vitals" to result.getOrNull()), null)
    }

    companion object {
        fun missingText(missing: Missing): String = when (missing) {
            Missing.priority -> L("Choose the triage: critical, urgent or stable.")
            Missing.reason -> L("Say why the patient came in.")
            is Missing.vital -> LF("Check %@.", HospVitalsDraft.label(missing.field))
        }
    }
}

/** "Emergency" at arrival: the switch, then the priority, why they came and quick vitals. */
@Composable
fun SchedTriageFields(
    draft: MutableState<SchedTriageDraft>,
    /** Always an emergency (the triage sheet): no switch. */
    lockOn: Boolean = false,
    invalid: SchedTriageDraft.Missing? = null,
    /** The form that scrolls here ("triage") when something is missing. */
    form: FormState? = null,
    modifier: Modifier = Modifier,
) {
    var showVitals by remember { mutableStateOf(false) }
    val shown = draft.value.on || lockOn
    val vitalInvalid = (invalid as? SchedTriageDraft.Missing.vital)?.field

    Column(
        modifier
            .formScrollTarget("triage", form)
            .fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (lockOn) {
            FormNotice(tone = FormNotice.Tone.danger, title = L("Emergency"), icon = "siren")
        } else {
            ToggleRow(
                title = L("Emergency"),
                subtitle = L("Triage it: the waiting room goes by priority."),
                isOn = stateOf({ draft.value.on }, { draft.value = draft.value.copy(on = it) }),
                icon = "siren", hue = Hue.peach,
            )
        }
        if (shown) {
            FormChoices(
                options = HospWords.priorities.map { OptionCard(it, title = HospWords.triage(it), icon = null, accent = HospTone.triage(it)) },
                selection = stateOf<String?>({ draft.value.priority }, { draft.value = draft.value.copy(priority = it, on = true) }),
                invalid = invalid == SchedTriageDraft.Missing.priority,
                minimum = 96.dp,
            )
            if (invalid == SchedTriageDraft.Missing.priority) {
                Text(SchedTriageDraft.missingText(SchedTriageDraft.Missing.priority), style = Theme.text(12, FontWeight.Medium), color = Theme.coral)
            }
            PMTextField(
                L("Why"),
                text = stateOf({ draft.value.reason }, { draft.value = draft.value.copy(reason = it, on = true) }),
                prompt = L("Why they came, e.g. Hit by a car, breathing fast"),
                icon = "stethoscope",
            )
            if (invalid == SchedTriageDraft.Missing.reason) {
                Text(SchedTriageDraft.missingText(SchedTriageDraft.Missing.reason), style = Theme.text(12, FontWeight.Medium), color = Theme.coral)
            }
            SchedDisclosure(
                title = L("Quick vitals"),
                expanded = showVitals || vitalInvalid != null,
                onToggle = { showVitals = it },
            ) {
                HospVitalsFields(
                    draft = stateOf({ draft.value.vitals }, { draft.value = draft.value.copy(vitals = it) }),
                    invalid = vitalInvalid,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}

/** SwiftUI's `DisclosureGroup`: the label and a chevron that turns, the content under it when open. */
@Composable
private fun SchedDisclosure(title: String, expanded: Boolean, onToggle: (Boolean) -> Unit, content: @Composable () -> Unit) {
    val turn by animateFloatAsState(if (expanded) 90f else 0f, label = "disclosure")
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .plainButton(label = title) { onToggle(!expanded) }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = Theme.text(15, FontWeight.Bold), color = Theme.inkStrong, modifier = Modifier.weight(1f))
            Glyph("chevron-right", 14.dp, tint = Theme.inkStrong, modifier = Modifier.size(14.dp).rotate(turn))
        }
        AnimatedVisibility(visible = expanded) { content() }
    }
}
