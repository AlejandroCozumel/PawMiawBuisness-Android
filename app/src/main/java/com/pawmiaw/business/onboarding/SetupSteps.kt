package com.pawmiaw.business

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pawmiaw.business.team.TeamHours
import com.pawmiaw.business.team.TeamWeekEditor
import kotlinx.coroutines.launch

//
//  Setup's last two steps (iOS SetupSteps.swift): the main location (address, the time zone as
//  an explicit choice, the week from a preset, the time between visits; web
//  setup/location-step.tsx) and how you work (rooms or how many pets at once, the stays' times
//  and space, online booking; web setup/work-step.tsx).
//

// MARK: - Step 4: the main location

@Composable
fun OnboardLocationStep(model: OnboardSetupModel, form: FormState, pickZone: () -> Unit) {
    val presets = listOf(
        OptionCard(OnboardSetupModel.WeekPreset.weekdays, title = L("Office hours"), description = L("Monday to Friday, 9:00 to 17:00"), icon = "briefcase-business", accent = Theme.aqua),
        OptionCard(OnboardSetupModel.WeekPreset.split, title = L("With a lunch break"), description = L("Mon–Fri 9–14 and 16–20, Saturday 10–14"), icon = "coffee", accent = Theme.mango),
        OptionCard(OnboardSetupModel.WeekPreset.everyDay, title = L("Every day"), description = L("Monday to Sunday, 9:00 to 18:00"), icon = "calendar-days", accent = Theme.lime),
    )
    val box = RoundedCornerShape(Theme.boxRadius)
    val hoursError = form.error("hours")

    Disabled(model.saving) {
        Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
            OnboardBlock(icon = "map-pin", accent = Theme.pink, title = L("Location details")) {
                PMTextField(
                    L("Address or service area"),
                    text = model.address,
                    key = "address",
                    form = form,
                    prompt = L("e.g. Av. Juárez 10, Centro, CDMX"),
                    hint = L("If you only visit homes, the neighborhoods you cover."),
                    capitalization = KeyboardCapitalization.Words,
                    required = true,
                )
                FormField(label = L("Time zone"), key = "timezone", hint = zoneHint(model), form = form, required = true) {
                    FieldChrome(invalid = form.error("timezone") != null, modifier = Modifier.plainButton(onClick = pickZone)) {
                        Text(
                            if (model.timezone.isEmpty()) L("Choose the time zone") else TeamHours.zoneLabel(model.timezone),
                            color = if (model.timezone.isEmpty()) Theme.inkSoft else Theme.inkStrong,
                            modifier = Modifier.weight(1f),
                        )
                        Glyph("chevrons-up-down", 16.dp, tint = Theme.inkSoft)
                    }
                }
            }
            OnboardBlock(icon = "calendar-days", accent = Theme.lime, title = L("Opening hours"), required = true, hint = L("Start with a schedule, then adjust any day.")) {
                OptionCards(
                    options = presets,
                    selection = stateOf({ model.weekPreset }) { preset ->
                        if (preset == null) return@stateOf
                        model.week.value = OnboardSetupModel.preset(preset)
                        form.clear("hours")
                    },
                )
                Column(
                    Modifier
                        .fillMaxWidth()
                        .formScrollTarget("hours", form)
                        .background(Theme.wash(Theme.surfaceMuted, 40.0), box)
                        .border(Theme.borderWidth, if (hoursError != null) Theme.coral else Theme.borderSoft, box)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Glyph("clock-3", 16.dp, tint = Theme.blue)
                            Text(L("Your weekly schedule"), style = Theme.text(14, FontWeight.SemiBold), color = Theme.inkStrong)
                        }
                        PMButton(if (model.editingHours) L("Done editing") else L("Edit hours"), variant = ButtonVariant.link, size = ButtonSize.slim) {
                            model.editingHours = !model.editingHours
                        }
                    }
                    AnimatedVisibility(model.editingHours) {
                        TeamWeekEditor(
                            schedule = stateOf({ model.week.value }) {
                                model.week.value = it
                                form.clear("hours")
                            },
                            closedHint = L("Closed: no visits that day."),
                        )
                    }
                    if (!model.editingHours) {
                        TeamHours.summary(model.week.value).forEach { (days, hours, open) ->
                            Row(verticalAlignment = Alignment.Top) {
                                Text(days, style = Theme.text(14, FontWeight.Medium), color = Theme.inkStrong)
                                Spacer(Modifier.weight(1f))
                                Text(hours, style = Theme.text(14), color = if (open) Theme.inkStrong else Theme.inkSoft, textAlign = TextAlign.End)
                            }
                        }
                    }
                    hoursError?.let { Text(it, style = Theme.text(14, FontWeight.SemiBold), color = Theme.coral) }
                }
                Text(L("Days you close (holidays, vacations) are added later in Availability."), style = Theme.text(12), color = Theme.inkSoft)
            }
            OnboardBlock(icon = "calendar-clock", accent = Theme.pink, title = L("Visits")) {
                MenuField(
                    label = L("Time between visits"),
                    options = TeamHours.withSaved(TeamHours.bufferOptions, model.buffer.value).map { it to TeamHours.duration(it) },
                    selection = model.buffer,
                )
                Text(L("Kept free after each visit to clean up. Double bookings and free times online count it."), style = Theme.text(12), color = Theme.inkSoft)
            }
        }
    }
}

private fun zoneHint(model: OnboardSetupModel): String {
    val confirmed = model.state?.location?.timezoneConfirmed == true
    if (!confirmed && model.timezone.isNotEmpty() && model.timezone == model.suggestedZone) {
        return if (java.util.TimeZone.getDefault().id == model.timezone) L("Using your device’s time zone. You can change it for this location.")
        else L("Suggested from your country and this device’s clock. Change it if this location keeps another time.")
    }
    return L("Bookings and reminders follow this time zone.")
}

// MARK: - Step 5: how you work

@Composable
fun OnboardWorkStep(model: OnboardSetupModel, form: FormState) {
    val areas = model.placeAreas
    val words = OnboardSetupModel.spaceWords(areas)
    val stays = model.offersBoarding || model.offersDaycare
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        if (areas.isNotEmpty()) {
            OnboardBlock(
                icon = "door-open",
                accent = Theme.lime,
                title = words.question,
                required = true,
                hint = listOfNotNull(words.meaning, words.why, if (stays) L("Rooms for stays go below, on their own.") else null).joinToString(" "),
            ) {
                ChoiceCards(
                    options = listOf(
                        Triple("no", words.one, L("Nothing to keep track of: we only ask how many pets you see at once.")),
                        Triple("yes", words.many, L("Each visit takes one; we warn before two share it.")),
                    ),
                    selection = stateOf({ model.usesRooms }) {
                        if (model.saving) return@stateOf
                        model.usesRooms = it
                        form.clear("rooms")
                    },
                    modifier = Modifier.formScrollTarget("rooms", form),
                )
                if (model.usesRooms == "yes") {
                    OnboardRoomsEditor(model, form, areas)
                } else if (model.usesRooms == "no") {
                    OnboardCapacityRow(model)
                }
                form.error("rooms")?.let { Text(it, style = Theme.text(14, FontWeight.SemiBold), color = Theme.coral) }
            }
        } else if (model.hasVisits) {
            OnboardBlock(icon = "paw-print", accent = Theme.lime, title = L("Your visits")) { OnboardCapacityRow(model) }
        }
        if (stays) OnboardStaysBlock(model, form)
        OnboardOnlineBlock(model)
    }
}

@Composable
private fun OnboardCapacityRow(model: OnboardSetupModel) {
    Disabled(model.saving) {
        Row(
            Modifier.fillMaxWidth().border(Theme.borderWidth, Theme.borderSoft, RoundedCornerShape(Theme.boxRadius)).padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(L("How many pets do you take at once?"), style = Theme.text(16, FontWeight.SemiBold), color = Theme.inkStrong, modifier = Modifier.weight(1f, fill = false))
                    Text("*", style = brandText(14, FontWeight.Bold), color = Theme.coral)
                }
                Text(
                    L("A groomer drying one dog while bathing another takes 2. People who join your team start with the same."),
                    style = Theme.text(14),
                    color = Theme.inkSoft,
                )
            }
            OnboardCountStepper(model.capacity, label = L("How many pets do you take at once?"))
        }
    }
}

// MARK: Rooms (web setup/rooms-setup.tsx)

@Composable
private fun OnboardRoomsEditor(model: OnboardSetupModel, form: FormState, areas: List<String>) {
    val rooms = model.activeRooms
    if (rooms.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            rooms.forEach { room ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(Theme.surfaceMuted, RoundedCornerShape(Theme.boxRadius))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Glyph("door-open", 16.dp, tint = Theme.blue)
                    Text(room.name, style = Theme.text(14, FontWeight.SemiBold), color = Theme.inkStrong, modifier = Modifier.weight(1f))
                    Text(LP(room.capacity ?: 1, "1 at a time", "%d at a time"), style = Theme.text(12), color = Theme.inkSoft)
                }
            }
        }
    }
    areas.forEach { area -> OnboardRoomAdder(model, form, area, showsHeading = areas.size > 1) }
}

private fun roomWords(category: String): Pair<String, String> = when (category) {
    "vet", "emergency" -> L("e.g. Consult room 1") to L("Add consult room")
    "groomer" -> L("e.g. Table 1") to L("Add table or tub")
    "trainer" -> L("e.g. Main room") to L("Add class room")
    else -> L("e.g. Room 1") to L("Add room")
}

@Composable
private fun OnboardRoomAdder(model: OnboardSetupModel, form: FormState, area: String, showsHeading: Boolean) {
    val scope = rememberCoroutineScope()
    val (placeholder, addTitle) = roomWords(area)
    val name = remember(area) { mutableStateOf("") }
    val capacity = remember(area) { mutableStateOf(1) }
    var adding by remember(area) { mutableStateOf(false) }
    val dash = Theme.borderSoft
    Column(
        Modifier
            .fillMaxWidth()
            .drawBehind {
                val radius = Theme.boxRadius.toPx()
                drawRoundRect(
                    color = dash,
                    cornerRadius = CornerRadius(radius, radius),
                    style = Stroke(width = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))),
                )
            }
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (showsHeading) {
            Text(model.catalog?.categories?.firstOrNull { it.id == area }?.label ?: area, style = Theme.text(14, FontWeight.Bold), color = Theme.inkStrong)
        }
        PMTextField(L("Name"), text = name, prompt = placeholder, capitalization = KeyboardCapitalization.Words)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(L("Pets at once"), style = Theme.text(14, FontWeight.Medium), color = Theme.inkStrong, modifier = Modifier.weight(1f))
            OnboardCountStepper(capacity, label = L("Pets at once"))
        }
        PMButton(addTitle, systemImage = "plus", variant = ButtonVariant.outline, size = ButtonSize.compact, isWorking = adding) {
            val typed = name.value.trim()
            if (typed.isEmpty()) {
                Toast.error(L("Give the room a name."))
                return@PMButton
            }
            adding = true
            scope.launch {
                if (model.addRoom(area, typed, capacity.value)) {
                    name.value = ""
                    capacity.value = 1
                    form.clear("rooms")
                }
                adding = false
            }
        }
    }
}

// MARK: Stays (web setup/stay-setup.tsx)

@Composable
private fun OnboardStaysBlock(model: OnboardSetupModel, form: FormState) {
    Disabled(model.saving) {
        OnboardBlock(
            icon = "bed-double",
            accent = Theme.lavender,
            title = L("Stays"),
            required = true,
            hint = L("Times and capacity tell families when to come and keep two from booking the last place. Rates can wait."),
        ) {
            if (model.offersBoarding) {
                Text(L("Boarding"), style = Theme.text(14, FontWeight.Bold), color = Theme.inkStrong)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                    TimeField(L("Check-in from"), model.checkIn, from = "00:00", to = "23:45", key = "checkIn", form = form, required = true, modifier = Modifier.weight(1f))
                    TimeField(L("Check-out by"), model.checkOut, from = "00:00", to = "23:45", key = "checkOut", form = form, required = true, modifier = Modifier.weight(1f))
                }
            }
            if (model.offersDaycare) {
                Text(L("Daycare"), style = Theme.text(14, FontWeight.Bold), color = Theme.inkStrong)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                    TimeField(L("Arrival from"), model.daycareStart, from = "00:00", to = "23:45", key = "daycareStart", form = form, required = true, modifier = Modifier.weight(1f))
                    TimeField(L("Pickup by"), model.daycareEnd, from = "00:00", to = "23:45", key = "daycareEnd", form = form, required = true, modifier = Modifier.weight(1f))
                }
            }
            FormField(label = L("Where do the pets stay?"), key = "stayPlace", form = form, required = true) {
                if (model.stayPlace == OnboardSetupModel.StayPlace.many) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(L("Your stay units"), style = Theme.text(14, FontWeight.SemiBold), color = Theme.inkStrong)
                        model.activeUnits.forEach { unit ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(unit.name ?: "", style = Theme.text(14), color = Theme.inkStrong, modifier = Modifier.weight(1f))
                                Text(LP(unit.capacity ?: 1, "1 pet", "%d pets"), style = Theme.text(12), color = Theme.inkSoft)
                            }
                        }
                        Text(L("Add or change them later in Stays."), style = Theme.text(12), color = Theme.inkSoft)
                    }
                } else {
                    ChoiceCards(
                        options = listOf(Triple("one", L("One place"), L("Your home, a room or an area: just say how many pets fit."))),
                        selection = stateOf({ if (model.stayPlace == OnboardSetupModel.StayPlace.one) "one" else "" }) {
                            if (model.saving) return@stateOf
                            model.stayPlace = OnboardSetupModel.StayPlace.one
                            form.clear("stayPlace")
                        },
                    )
                }
            }
            if (model.stayPlace == OnboardSetupModel.StayPlace.one) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(L("How many pets fit at once?"), style = Theme.text(14, FontWeight.Medium), color = Theme.inkStrong, modifier = Modifier.weight(1f))
                    OnboardCountStepper(model.stayCapacity, range = 1..200, label = L("How many pets fit at once?"))
                }
                Text(L("Several kennels or suites, each with its own capacity, are added later in Stays."), style = Theme.text(12), color = Theme.inkSoft)
            }
        }
    }
}

// MARK: Online booking (web work-step.tsx `OnlineBookingFields`)

@Composable
private fun OnboardOnlineBlock(model: OnboardSetupModel) {
    Disabled(model.saving) {
        OnboardBlock(icon = "calendar-check", accent = Theme.aqua, title = L("Can families book online?")) {
            ToggleRow(
                title = L("Families can ask for visits online"),
                subtitle = L("Only families already linked to you can book, from the PawMiaw app, inside your hours."),
                isOn = model.allowOnline,
            )
            if (model.allowOnline.value) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(L("How bookings are confirmed"), style = Theme.text(14, FontWeight.Bold), color = Theme.inkStrong)
                    ChoiceCards(
                        options = listOf(
                            Triple("approve", L("I confirm each booking"), L("The time is held while you answer: confirm it, move it or decline it. With no answer it is released.")),
                            Triple("instant", L("They confirm themselves"), L("A booking goes straight into the Schedule, like one your team made.")),
                        ),
                        selection = stateOf({ model.confirmMode.value }) { if (!model.saving) model.confirmMode.value = it },
                    )
                    MenuField(
                        label = L("Minimum notice"),
                        options = TeamHours.withSaved(TeamHours.noticeOptions, model.notice.value).map { it to TeamHours.notice(it) },
                        selection = model.notice,
                    )
                    val horizons = model.horizon?.let { TeamHours.withSaved(TeamHours.horizonOptions, it) } ?: TeamHours.horizonOptions
                    MenuField(
                        label = L("How far ahead"),
                        options = listOf(-1 to TeamHours.horizon(null)) + horizons.map { it to TeamHours.horizon(it) },
                        selection = stateOf({ model.horizon ?: -1 }) { model.horizon = if (it < 0) null else it },
                    )
                }
            }
        }
    }
}
