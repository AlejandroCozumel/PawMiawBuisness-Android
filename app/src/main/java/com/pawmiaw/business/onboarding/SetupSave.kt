package com.pawmiaw.business

import com.pawmiaw.business.team.TeamHours
import kotlin.math.max
import kotlin.math.min

//
//  What each setup step checks and saves (iOS SetupSave.swift; the web's `next()` in
//  setup/*-step.tsx). Every save answers the whole setup state, which the next step opens from.
//

/** Next on the current step. Returns true when setup is finished. */
suspend fun OnboardSetupModel.next(form: FormState): Boolean {
    if (busy || (step == OnboardStep.work && spaceError)) return false
    when (step) {
        OnboardStep.region -> saveRegion(form)
        OnboardStep.business -> if (pane == OnboardSetupModel.Pane.details) saveDetails(form) else saveServices(form)
        OnboardStep.location -> saveLocation(form)
        OnboardStep.work -> return saveWork(form)
    }
    return false
}

/**
 * Back: the business step's services go back to its details; otherwise the step before,
 * landing on its end (the services, for the business).
 */
suspend fun OnboardSetupModel.back() {
    if (step == OnboardStep.business && pane == OnboardSetupModel.Pane.services) {
        pane = OnboardSetupModel.Pane.details
        return
    }
    val index = OnboardStep.entries.indexOf(step)
    if (index <= 0) return
    val previous = OnboardStep.entries[index - 1]
    enter(previous, servicesPane = previous == OnboardStep.business)
}

/** Runs a save with the spinner on, whatever happens. */
private suspend fun <T> OnboardSetupModel.whileSaving(work: suspend () -> T): T {
    saving = true
    try {
        return work()
    } finally {
        saving = false
    }
}

// MARK: Country and money → PUT /provider-setup/region

private suspend fun OnboardSetupModel.saveRegion(form: FormState) {
    if (state?.canEditRegion == false) return
    // The tax box is behind "Change": it opens when it is what needs a look.
    if (taxBps == null) editingMoney = true
    if (!form.check(listOf(
            "country" to (if (country.value.isEmpty()) L("Choose a country from the list.") else null),
            "tax" to (if (taxBps == null) L("Enter the tax rate as a percentage, like 16.") else null),
        ))) return
    val bps = taxBps ?: return
    whileSaving {
        try {
            val fresh: OnboardSetupState = API.put("/provider-setup/region", mapOf(
                "country" to country.value, "currency" to currency.value, "defaultTaxRateBps" to bps, "pricesIncludeTax" to included.value,
                "clientLanguage" to language.value, "cashDifferenceAlertAmount" to cashAlert.value,
            ))
            if (!zoneTouched && state?.region?.country != fresh.region?.country) {
                suggestedZone = OnboardSetupModel.preferredZone(fresh.region?.country, countries.firstOrNull { it.country == fresh.region?.country }?.timezone, java.util.TimeZone.getDefault().id)
                timezone = suggestedZone.orEmpty()
            }
            state = fresh
            Workspace.shared.refresh()
            enter(OnboardStep.business)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is APIError) editingMoney = true
            form.apply(e, mapOf("country" to "country", "currency" to "currency", "defaultTaxRateBps" to "tax", "clientLanguage" to "language", "pricesIncludeTax" to "tax"))
        }
    }
}

// MARK: The business → PATCH /users/me, the logo, PUT /provider-setup/business/details

private fun phoneProblem(value: String, international: Boolean): String? {
    val trimmed = value.trim()
    if (trimmed.isEmpty()) return null
    val digits = trimmed.count { it.isDigit() }
    if (digits < 8 || digits > 15) return L("Finish the phone number, or leave it empty.")
    if (international && !trimmed.startsWith("+")) return L("Start with + and the country code, like +52 55 1234 5678.")
    return null
}

private suspend fun OnboardSetupModel.saveDetails(form: FormState) {
    val cleanName = name.value.trim()
    val cleanEmail = email.value.trim()
    val cleanPhone = phone.value.trim()
    val emailOk = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$").matches(cleanEmail)
    if (!form.check(listOf(
            "name" to (if (cleanName.isEmpty()) L("Your business needs a name.") else null),
            "categories" to (if (categories.isEmpty()) L("Choose at least one thing you offer.") else null),
            "email" to (if (cleanEmail.isEmpty()) L("Email is required.") else if (emailOk) null else L("Check the email address.")),
            "phone" to phoneProblem(cleanPhone, international = true),
            "personName" to (if (person != null && personName.value.trim().isEmpty()) L("Add your name.") else null),
            "personPhone" to (if (person != null) phoneProblem(personPhone.value, international = false) else null),
        ))) return
    whileSaving {
        try {
            person?.let { saved ->
                val n = personName.value.trim()
                val p = personPhone.value.trim()
                if (n != (saved.name ?: "") || p != (saved.phone ?: "")) {
                    // An empty phone clears it.
                    try {
                        person = API.patch<OnboardPerson>("/users/me", mapOf("name" to n, "phone" to p))
                    } catch (e: APIError) {
                        form.apply(e, mapOf("name" to "personName", "phone" to "personPhone"))
                        return@whileSaving
                    }
                }
            }
            // The logo is optional: a refused one says so and the step goes on.
            try {
                val draft = logo.value
                if (draft.data != null) {
                    ImageUpload.upload<EmptyResponse>(draft.data, to = "/provider-setup/logo", field = "logo")
                } else if (draft.removed) {
                    API.send("DELETE", "/provider-setup/logo")
                }
                logo.value = PhotoDraft()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.error(errorText(e, fallback = L("Could not upload the logo.")))
            }
            val fresh: OnboardSetupState = API.put("/provider-setup/business/details", mapOf(
                "name" to cleanName, "email" to cleanEmail, "phone" to cleanPhone.nonEmpty, "enabledCategories" to categories,
            ))
            state = fresh
            Workspace.shared.refresh()
            pane = OnboardSetupModel.Pane.services
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            form.apply(e, mapOf("name" to "name", "email" to "email", "phone" to "phone", "enabledCategories" to "categories"))
        }
    }
}

// MARK: The services → PUT /provider-setup/business

private suspend fun OnboardSetupModel.saveServices(form: FormState) {
    val chosen = chosenServices
    if (!form.check(categoriesWithoutServices.map { "services-$it" to LF("Tick at least one service of %@", categoryName(it)) })) return
    whileSaving {
        try {
            val fresh: OnboardSetupState = API.put("/provider-setup/business", mapOf(
                "name" to name.value.trim(),
                "email" to email.value.trim(),
                "phone" to phone.value.trim().nonEmpty,
                "enabledCategories" to categories,
                "services" to chosen,
            ))
            state = fresh
            Workspace.shared.refresh()
            enter(OnboardStep.location)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            form.apply(e, mapOf("services" to "services-${categories.firstOrNull().orEmpty()}"))
        }
    }
}

// MARK: The main location → PUT /provider-setup/location

private suspend fun OnboardSetupModel.saveLocation(form: FormState) {
    val hours: String? = if (!weekHasOpenDay) L("Open at least one day.")
    else if (week.value.all { TeamHours.dayIsValid(it) }) null
    else L("Check the opening and closing times.")
    if (hours != null) editingHours = true
    if (!form.check(listOf(
            "address" to (if (address.value.trim().isEmpty()) L("Add the address, or the area you cover.") else null),
            "timezone" to (if (timezone.isEmpty()) L("Choose the time zone your hours are in.") else null),
            "hours" to hours,
        ))) return
    val availability = state?.location?.availability
    // Not asked: each service has its own length. Once saved it is changed in Availability.
    val length = (if (state?.done(OnboardStep.location) == true) null else usualVisitLength)
        ?: availability?.defaultAppointmentDurationMinutes ?: 30
    whileSaving {
        try {
            val fresh: OnboardSetupState = API.put("/provider-setup/location", mapOf(
                "address" to address.value.trim(),
                "timezone" to timezone,
                "weeklySchedule" to TeamHours.body(week.value),
                "defaultAppointmentDurationMinutes" to (if (TeamHours.durationOptions.contains(length)) length else 30),
                "defaultBufferMinutes" to (if (TeamHours.bufferOptions.contains(buffer.value)) buffer.value else 0),
            ))
            state = fresh
            Workspace.shared.refresh()
            enter(OnboardStep.work)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            val api = e as? APIError
            when (api?.code) {
                "invalid_timezone" -> {
                    form.errors = mapOf("timezone" to api.message)
                    form.scrollTo("timezone")
                }
                "hours_required" -> {
                    form.errors = mapOf("hours" to api.message)
                    form.scrollTo("hours")
                }
                else -> form.apply(e, mapOf("address" to "address", "timezone" to "timezone", "weeklySchedule" to "hours"))
            }
        }
    }
}

// MARK: How you work → rooms, the stay space, PUT /provider-setup/work

/** Adds a room for an area (POST /provider-rooms), for its offered services only. */
suspend fun OnboardSetupModel.addRoom(category: String, name: String, capacity: Int): Boolean {
    val ids = serviceIds(category)
    if (ids.isEmpty()) return false
    return try {
        // Read first: a press repeated after a lost answer never makes two.
        loadRooms()
        if (activeRooms.none { it.name.equals(name, true) }) {
            rooms = rooms + API.post<OnboardRoom>("/provider-rooms", mapOf(
                "name" to name, "kind" to OnboardSetupModel.roomKind(category), "capacity" to capacity, "serviceIds" to ids,
            ))
        }
        true
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        Toast.error(errorText(e, fallback = L("Could not add the room.")))
        false
    }
}

val OnboardSetupModel.stayProblems: List<Pair<String, String?>>
    get() {
        val rules = ArrayList<Pair<String, String?>>()
        val valid = OnboardSetupModel::validClock
        if (offersBoarding) {
            rules.add("checkIn" to (if (valid(checkIn.value)) null else L("Choose a check-in time.")))
            rules.add("checkOut" to (if (valid(checkOut.value)) null else L("Choose a check-out time.")))
        }
        if (offersDaycare) {
            rules.add("daycareStart" to (if (valid(daycareStart.value)) null else L("Choose an arrival time.")))
            val order = valid(daycareStart.value) && valid(daycareEnd.value) && daycareStart.value >= daycareEnd.value
            rules.add("daycareEnd" to (if (!valid(daycareEnd.value)) L("Choose a pickup time.") else if (order) L("Pickup must be after arrival.") else null))
        }
        if (offersStays && stayPlace == OnboardSetupModel.StayPlace.many && activeUnits.isEmpty() && typed(OnboardSetupModel.staySpace) == null) rules.add("stays" to L("Add at least one space"))
        return rules
    }

/** "One place": the stays' single space, made or resized before the step so the server finds it. */
internal suspend fun OnboardSetupModel.saveOnePlace(
    refresh: suspend () -> Unit = { loadUnits() },
    create: suspend (String, Int) -> OnboardStayUnit = { kind, count ->
        API.post("/provider-stays/units", mapOf(
            "name" to L("Our place"), "kind" to kind, "species" to "any", "capacity" to count,
            "nightlyRateCents" to 0, "dayRateCents" to 0, "notes" to null,
        ))
    },
) {
    val kind = if (offersBoarding) "suite" else "playroom"
    refresh()
    if (activeUnits.size > 1) {
        stayPlace = OnboardSetupModel.StayPlace.many
        return
    }
    val existing = activeUnits.singleOrNull()
    if (existing != null) {
        val needsKind = offersBoarding && existing.kind == "playroom"
        if (existing.capacity == stayCapacity.value && !needsKind) return
        val values = linkedMapOf<String, Any?>("capacity" to stayCapacity.value)
        if (needsKind) values["kind"] = kind
        API.patch<OnboardStayUnit>("/provider-stays/units/${existing.id}", values)
    } else {
        units = units + create(kind, stayCapacity.value)
    }
}

private suspend fun OnboardSetupModel.saveWork(form: FormState): Boolean {
    val asks = placeAreas.isNotEmpty()
    val one = OnboardSetupModel.spaceWords(placeAreas).one
    val roomsProblem: String? = when {
        !asks -> null
        usesRooms.isEmpty() -> L("Choose one of the two.")
        usesRooms == "yes" && activeRooms.isEmpty() && placeAreas.none { typed(it) != null } -> LF("Add at least one, or choose “%@”.", one)
        else -> null
    }
    if (!form.check(listOf("rooms" to roomsProblem) + stayProblems)) return false
    // A name typed and not added yet is added now: the person meant it.
    val several = offersStays && stayPlace == OnboardSetupModel.StayPlace.many
    val written = (if (asks && usesRooms == "yes") placeAreas else emptyList()) + (if (several) listOf(OnboardSetupModel.staySpace) else emptyList())
    for (area in written) if (typed(area) != null && !addSpace(area)) return false
    return whileSaving {
        try {
            if ((offersBoarding || offersDaycare) && stayPlace == OnboardSetupModel.StayPlace.one) saveOnePlace()
            val body = linkedMapOf<String, Any?>(
                "usesRooms" to (usesRooms == "yes"),
                "allowOnlineBooking" to allowOnline.value,
                "minBookingNoticeMinutes" to notice.value,
                "bookingHorizonDays" to horizon,
                "onlineConfirmMode" to confirmMode.value,
            )
            if (usesRooms != "yes") body["maxConcurrentVisits"] = min(10, max(1, capacity.value))
            if (offersBoarding || offersDaycare) {
                val times = linkedMapOf<String, Any?>()
                if (offersBoarding) {
                    times["checkInTime"] = checkIn.value
                    times["checkOutTime"] = checkOut.value
                }
                if (offersDaycare) {
                    times["daycareStartTime"] = daycareStart.value
                    times["daycareEndTime"] = daycareEnd.value
                }
                body["stayTimes"] = times
            }
            val fresh: OnboardSetupState = API.put("/provider-setup/work", body)
            state = fresh
            if (fresh.setupCompletedAt != null) {
                SetupSession.ready = draftKey to fresh
                clearDraft()
                return@whileSaving true
            }
            // Something earlier is still missing (someone else changed it): back there.
            val next = OnboardStep.from(fresh.nextStep)
            if (next != null && next != OnboardStep.work) {
                Toast.error(L("Some answers need a look."))
                enter(next)
            }
            false
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            val api = e as? APIError
            if (api?.code == "rooms_required") {
                form.errors = mapOf("rooms" to api.message)
                form.scrollTo("rooms")
            } else {
                form.apply(e, mapOf("stayTimes.checkInTime" to "checkIn", "stayTimes.checkOutTime" to "checkOut",
                    "stayTimes.daycareStartTime" to "daycareStart", "stayTimes.daycareEndTime" to "daycareEnd",
                    "usesRooms" to "rooms", "stayTimes" to "stays"))
            }
            false
        }
    }
}

// MARK: Words

/** How the Spaces step asks, in the business's own words (web rooms-setup.tsx `spaceWords`). */
data class OnboardSpaceWords(val title: String, val question: String, val one: String, val many: String)

fun OnboardSetupModel.Companion.spaceWords(areas: List<String>): OnboardSpaceWords {
    fun noun(category: String) = when (category) {
        "vet", "emergency" -> "consult"
        "groomer" -> "table"
        "trainer" -> "classroom"
        else -> "space"
    }
    val nouns = areas.map(::noun).toSet()
    return when (if (nouns.size == 1) nouns.first() else "space") {
        "consult" -> OnboardSpaceWords(
            L("Your consult rooms"), L("How many consult rooms do you have?"), L("Just one"), L("More than one"),
        )
        "table" -> OnboardSpaceWords(
            L("Your tables and tubs"), L("How many grooming tables or tubs do you have?"), L("Just one table"), L("More than one table"),
        )
        "classroom" -> OnboardSpaceWords(
            L("Your class rooms"), L("How many rooms do you hold classes in?"), L("Just one"), L("More than one"),
        )
        else -> OnboardSpaceWords(
            L("Your spaces"), L("How many spaces do you have?"), L("Just one"), L("More than one"),
        )
    }
}

/** Adds the room or the stay space whose name is typed. False when it couldn't (said in a toast, the name stays). */
internal suspend fun OnboardSetupModel.addSpace(area: String): Boolean {
    val title = typed(area) ?: return false
    if (busy || spaceError) return false
    val count = counts[area] ?: 1
    working = area
    try {
        if (area == OnboardSetupModel.staySpace) {
            // Read first: an answer that was lost must not make the same space twice.
            loadUnits()
            if (activeUnits.none { it.name.equals(title, true) }) {
                units = units + API.post<OnboardStayUnit>("/provider-stays/units", mapOf(
                    "name" to title, "kind" to if (offersBoarding) "suite" else "playroom",
                    "species" to "any", "capacity" to count, "nightlyRateCents" to 0, "dayRateCents" to 0,
                ))
            }
        } else if (!addRoom(area, title, count)) return false
        names = names - area
        counts = counts - area
        return true
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        Toast.error(errorText(e, fallback = L("Could not add the room.")))
        return false
    } finally {
        working = null
    }
}
