package com.pawmiaw.business

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import com.pawmiaw.business.places.PlacesTimeZones
import com.pawmiaw.business.team.TeamHours
import com.pawmiaw.business.team.TeamWeekEditor
import kotlinx.coroutines.launch

//
//  Setup's last two pages (iOS SetupSteps.swift): where and when (the address, the time zone as
//  one quiet row, the week from a preset; web setup/location-step.tsx) and the spaces (rooms or
//  how many pets at once, the stays' times and spaces, online booking; web setup/work-step.tsx).
//

// MARK: - Where and when

@Composable
internal fun OnboardLocationPage(model: OnboardSetupModel, form: FormState, pickZone: () -> Unit) {
    val presets = listOf(
        OptionCard(OnboardSetupModel.WeekPreset.weekdays, title = L("Office hours"), description = L("Monday to Friday, 9:00 to 17:00"), icon = "briefcase-business", hue = Hue.sky),
        OptionCard(OnboardSetupModel.WeekPreset.split, title = L("With a lunch break"), description = L("Mon–Fri 9–14 and 16–20, Saturday 10–14"), icon = "coffee", hue = Hue.butter),
        OptionCard(OnboardSetupModel.WeekPreset.everyDay, title = L("Every day"), description = L("Monday to Sunday, 9:00 to 18:00"), icon = "calendar-days", hue = Hue.mint),
    )
    OnboardColumns(trailing = {
        FormBlock(question = FormQuestion.`when`, title = L("Opening hours")) {
            FormChoices(
                options = presets,
                selection = stateOf<OnboardSetupModel.WeekPreset?>({ model.weekPreset }) { preset ->
                    if (preset == null) return@stateOf
                    model.week.value = OnboardSetupModel.preset(preset)
                    form.clear("hours")
                },
            )
            OnboardWeek(model, form)
        }
    }) {
        FormBlock(question = FormQuestion.where, title = L("Your address")) {
            PMTextField(
                L("Address or area"), text = model.address, key = "address", form = form, prompt = L("e.g. Av. Juárez 10, Centro, CDMX"),
                hint = L("If you only visit homes, the area you cover."), capitalization = KeyboardCapitalization.Words,
            )
            Column(Modifier.padding(horizontal = 4.dp).formScrollTarget("timezone", form)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Glyph("clock-3", 16.dp, tint = Theme.inkSoft)
                    Text(
                        if (model.timezone.isEmpty()) L("Choose the time zone") else LF("%@ time", PlacesTimeZones.cityName(model.timezone)),
                        Modifier.weight(1f), style = Theme.text(14, FontWeight.SemiBold), color = Theme.inkStrong,
                    )
                    OnboardLink(L("Change"), label = L("Change the time zone"), action = pickZone)
                }
                form.error("timezone")?.let { FieldError(it) }
            }
        }
    }
}

@Composable
private fun OnboardWeek(model: OnboardSetupModel, form: FormState) {
    val box = RoundedCornerShape(Theme.boxRadius)
    val error = form.error("hours")
    Column(
        Modifier
            .fillMaxWidth()
            .formScrollTarget("hours", form)
            .background(Theme.surfaceMuted, box)
            .then(if (error != null) Modifier.border(Theme.borderWidth, Theme.destructive, box) else Modifier)
            .padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(L("Your week"), Modifier.weight(1f), style = Theme.text(14, FontWeight.Bold), color = Theme.inkStrong)
            OnboardLink(if (model.editingHours) L("Done editing") else L("Edit hours")) { model.editingHours = !model.editingHours }
        }
        if (model.editingHours) {
            TeamWeekEditor(
                schedule = stateOf({ model.week.value }) {
                    model.week.value = it
                    form.clear("hours")
                },
                closedHint = L("Closed: no visits that day."),
            )
        } else {
            TeamHours.summary(model.week.value).forEach { (days, hours, open) ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                    Text(days, style = Theme.text(14, FontWeight.SemiBold), color = Theme.inkStrong)
                    Text(hours, Modifier.weight(1f), style = Theme.text(14), color = if (open) Theme.inkStrong else Theme.inkSoft, textAlign = TextAlign.End)
                }
            }
        }
        error?.let { FieldError(it) }
    }
}

// MARK: - Spaces

@Composable
internal fun OnboardSpacesPage(model: OnboardSetupModel, form: FormState) {
    if (model.readingSpaces) {
        LoadingState()
        return
    }
    if (model.spaceError) {
        ErrorState(message = L("We couldn’t read your spaces.")) { if (!model.busy) model.enter(OnboardStep.work) }
        return
    }
    if (model.placeAreas.isEmpty() && !model.hasVisits) {
        // Only stays: nothing else to put beside them but booking.
        OnboardColumns(trailing = { OnboardOnline(model) }) { OnboardStays(model, form) }
    } else {
        OnboardColumns(trailing = { OnboardOnline(model) }) {
            OnboardVisits(model, form)
            if (model.offersStays) OnboardStays(model, form)
        }
    }
}

@Composable
private fun OnboardVisits(model: OnboardSetupModel, form: FormState) {
    val areas = model.placeAreas
    if (areas.isEmpty()) {
        FormBlock(hue = Hue.mint, title = L("Your visits"), systemImage = "paw-print") { OnboardAtOnce(model) }
        return
    }
    val words = OnboardSetupModel.spaceWords(areas)
    FormBlock(question = FormQuestion.where, title = words.question, systemImage = "door-open") {
        FormChoices(
            options = listOf(
                OptionCard("no", title = words.one, icon = "square", hue = Hue.mint),
                OptionCard("yes", title = words.many, icon = "layout-grid", hue = Hue.sky),
            ),
            selection = stateOf<String?>({ model.usesRooms.nonEmpty }) {
                model.usesRooms = it.orEmpty()
                form.clear("rooms")
            },
            invalid = form.error("rooms") != null,
            minimum = 200.dp,
            modifier = Modifier.formScrollTarget("rooms", form),
        )
        form.error("rooms")?.let { FieldError(it) }
        if (model.usesRooms == "no") OnboardAtOnce(model)
        if (model.usesRooms == "yes") {
            OnboardSpaceList(model.activeRooms.map { it.name to LP(it.capacity ?: 1, "1 at a time", "%d at a time") }, icon = "door-open")
            areas.forEach { area ->
                key(area) {
                    val (placeholder, add) = roomWords(area)
                    OnboardSpaceAdder(model, area, heading = if (areas.size > 1) model.categoryName(area) else null, prompt = placeholder, add = add, range = 1..10) { form.clear("rooms") }
                }
            }
        }
    }
}

@Composable
private fun OnboardAtOnce(model: OnboardSetupModel) {
    FormStepper(L("How many pets at once?"), value = model.capacity, range = 1..10, icon = "paw-print", hue = Hue.mint, hint = L("Drying one dog while bathing another is 2."))
}

// MARK: What there is, and adding another

@Composable
private fun OnboardSpaceList(spaces: List<Pair<String, String>>, icon: String) {
    if (spaces.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        spaces.forEach { (name, capacity) ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp)
                    .background(Theme.surfaceMuted, RoundedCornerShape(Theme.boxRadius))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Glyph(icon, 16.dp, tint = Theme.blue)
                Text(name, Modifier.weight(1f), style = Theme.text(15, FontWeight.SemiBold), color = Theme.inkStrong)
                Text(capacity, style = Theme.text(13), color = Theme.inkSoft)
            }
        }
    }
}

private fun roomWords(category: String): Pair<String, String> = when (category) {
    "vet", "emergency" -> L("e.g. Consult room 1") to L("Add consult room")
    "groomer" -> L("e.g. Table 1") to L("Add table or tub")
    "trainer" -> L("e.g. Main room") to L("Add class room")
    else -> L("e.g. Room 1") to L("Add room")
}

@Composable
private fun OnboardSpaceAdder(model: OnboardSetupModel, area: String, heading: String?, prompt: String, add: String, range: IntRange, added: () -> Unit) {
    val name = stateOf({ model.names[area].orEmpty() }) { model.names = model.names + (area to it) }
    val capacity = stateOf({ model.counts[area] ?: 1 }) { model.counts = model.counts + (area to it) }
    val empty = name.value.isBlank()
    val save = {
        if (!empty && !model.busy) model.viewModelScope.launch { if (model.addSpace(area)) added() }
        Unit
    }
    Column(
        Modifier.fillMaxWidth().dashedBorder(Theme.borderWidth, Theme.borderSoft, Theme.boxRadius, on = 5.dp, off = 4.dp).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (heading != null) Text(heading, style = Theme.text(14, FontWeight.Bold), color = Theme.inkStrong)
        // The keyboard covers the button: its own key adds the space too.
        PMTextField(L("Name"), text = name, prompt = prompt, capitalization = KeyboardCapitalization.Words, onSubmit = save)
        FormStepper(L("How many pets at once?"), value = capacity, range = range, icon = null)
        PMButton(
            add, systemImage = "plus", variant = ButtonVariant.outline, size = ButtonSize.modal, fullWidth = true,
            isWorking = model.working == area, enabled = !empty && (!model.busy || model.working == area), action = save,
        )
    }
}

// MARK: Stays (web setup/stay-setup.tsx)

@Composable
private fun OnboardStays(model: OnboardSetupModel, form: FormState) {
    FormFlow {
        FormBlock(hue = Hue.lavender, title = L("Stays"), systemImage = "bed-double") {
            if (model.offersBoarding) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                    TimeField(L("Check-in from"), model.checkIn, from = "00:00", to = "23:45", key = "checkIn", form = form, modifier = Modifier.weight(1f))
                    TimeField(L("Check-out by"), model.checkOut, from = "00:00", to = "23:45", key = "checkOut", form = form, modifier = Modifier.weight(1f))
                }
            }
            if (model.offersDaycare) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                    TimeField(L("Daycare from"), model.daycareStart, from = "00:00", to = "23:45", key = "daycareStart", form = form, modifier = Modifier.weight(1f))
                    TimeField(L("Pickup by"), model.daycareEnd, from = "00:00", to = "23:45", key = "daycareEnd", form = form, modifier = Modifier.weight(1f))
                }
            }
        }
        FormBlock(hue = Hue.lavender, title = L("Where do the pets stay?"), systemImage = "house", modifier = Modifier.formScrollTarget("stays", form)) {
            // Several already: they are listed, there is nothing to choose.
            if (model.activeUnits.size < 2) {
                FormChoices(
                    options = listOf(
                        OptionCard(OnboardSetupModel.StayPlace.one, title = L("One place"), description = L("Your home, a room or an area."), icon = "house", hue = Hue.lavender),
                        OptionCard(OnboardSetupModel.StayPlace.many, title = L("Several spaces"), description = L("Kennels, suites or rooms, each with its own room for pets."), icon = "layout-grid", hue = Hue.sky),
                    ),
                    selection = stateOf<OnboardSetupModel.StayPlace>({ model.stayPlace }) {
                        model.stayPlace = it
                        form.clear("stays")
                    },
                )
            }
            if (model.stayPlace == OnboardSetupModel.StayPlace.one && model.activeUnits.size < 2) {
                FormStepper(L("How many pets fit at once?"), value = model.stayCapacity, range = 1..200, icon = "paw-print", hue = Hue.lavender)
            } else {
                OnboardSpaceList(model.activeUnits.map { it.name.orEmpty() to LP(it.capacity ?: 1, "1 pet", "%d pets") }, icon = "bed-double")
                OnboardSpaceAdder(model, OnboardSetupModel.staySpace, heading = null, prompt = L("e.g. Suite 1"), add = L("Add a space"), range = 1..200) { form.clear("stays") }
            }
            form.error("stays")?.let { FieldError(it) }
        }
    }
}

// MARK: Online booking (web `OnlineBookingFields`)

@Composable
private fun OnboardOnline(model: OnboardSetupModel) {
    FormBlock(question = FormQuestion.`when`, title = L("Online booking"), systemImage = "calendar-check") {
        ToggleRow(title = L("Families can book online"), subtitle = L("Only families linked to you, inside your hours."), isOn = model.allowOnline)
        if (model.allowOnline.value) {
            FormChoices(
                options = listOf(
                    OptionCard("approve", title = L("I confirm each booking"), description = L("The time is held until you answer."), icon = "hand", hue = Hue.butter),
                    OptionCard("instant", title = L("They confirm themselves"), description = L("It goes straight into the Schedule."), icon = "zap", hue = Hue.mint),
                ),
                selection = model.confirmMode,
            )
        }
    }
}
