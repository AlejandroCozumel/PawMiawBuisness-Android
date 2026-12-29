package com.pawmiaw.business

import com.pawmiaw.business.team.TeamHours
import kotlin.math.max
import kotlin.math.min

//
//  What each setup step checks and saves (iOS SetupSave.swift; the web's `next()` in
//  setup/*-step.tsx). Every save answers the whole setup state, which the next step opens from.
//

/** The button of the current page. Returns true when setup is finished. */
suspend fun OnboardSetupModel.next(form: FormState): Boolean {
    if (busy || (page == OnboardPage.spaces && spaceError)) return false
    when (page) {
        OnboardPage.money -> saveRegion(form)
        OnboardPage.business -> saveDetails(form)
        OnboardPage.services -> saveServices(form)
        OnboardPage.location -> saveLocation(form)
        OnboardPage.spaces -> return saveWork(form)
    }
    return false
}

/** The page before, as it was left; what is written here stays too. */
suspend fun OnboardSetupModel.back() {
    if (page.ordinal == 0) return
    keepDrafts()
    enter(OnboardPage.entries[page.ordinal - 1])
}

/** Saved: the state the server answers, and this page's draft is no longer needed. */
private fun OnboardSetupModel.saved(page: OnboardPage, fresh: OnboardSetupState) {
    state = fresh
    forgetDraft(page)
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
            saved(OnboardPage.money, fresh)
            Workspace.shared.refresh()
            enter(OnboardPage.business)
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
            saved(OnboardPage.business, fresh)
            Workspace.shared.refresh()
            enter(OnboardPage.services)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            form.apply(e, mapOf("name" to "name", "email" to "email", "phone" to "phone", "enabledCategories" to "categories"))
        }
    }
}

// MARK: The services → PUT /provider-setup/business

private suspend fun OnboardSetupModel.saveServices(form: FormState) {
    val business = state?.business ?: return
    val chosen = chosenServices
    if (!form.check(categoriesWithoutServices.map { "services-$it" to LF("Tick at least one service of %@", categoryName(it)) })) return
    whileSaving {
        try {
            val fresh: OnboardSetupState = API.put("/provider-setup/business", mapOf(
                "name" to business.name,
                "email" to business.email,
                "phone" to business.phone?.nonEmpty,
                "enabledCategories" to offeredCategories,
                "services" to chosen,
            ))
            saved(OnboardPage.services, fresh)
            Workspace.shared.refresh()
            enter(OnboardPage.location)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            form.apply(e, mapOf("services" to "services-${offeredCategories.firstOrNull().orEmpty()}"))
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
    // Not asked either: it stays as it is.
    val buffer = availability?.defaultBufferMinutes ?: 0
    whileSaving {
        try {
            val fresh: OnboardSetupState = API.put("/provider-setup/location", mapOf(
                "address" to address.value.trim(),
                "timezone" to timezone,
                "weeklySchedule" to TeamHours.body(week.value),
                "defaultAppointmentDurationMinutes" to (if (TeamHours.durationOptions.contains(length)) length else 30),
                "defaultBufferMinutes" to (if (TeamHours.bufferOptions.contains(buffer)) buffer else 0),
            ))
            saved(OnboardPage.location, fresh)
            Workspace.shared.refresh()
            enter(OnboardPage.spaces)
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
        val kind = OnboardSetupModel.roomKind(category)
        // Read first: a press repeated after a lost answer never makes two. Another room with that
        // name is not the same one: the server says the name is taken.
        loadRooms()
        if (activeRooms.none { it.name.trim().equals(name, true) && it.kind == kind && it.capacity == capacity && it.serviceIds.orEmpty().toSet() == ids.toSet() }) {
            rooms = rooms + API.post<OnboardRoom>("/provider-rooms", mapOf(
                "name" to name, "kind" to kind, "capacity" to capacity, "serviceIds" to ids,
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
        rules.add("stays" to staysMissing)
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
    val rooming = asks && usesRooms == "yes"
    val one = OnboardSetupModel.spaceWords(placeAreas).one
    val roomsProblem: String? = when {
        !asks -> null
        usesRooms.isEmpty() -> L("Choose one of the two.")
        rooming && activeRooms.isEmpty() && placeAreas.none { typed(it) != null } -> LF("Add at least one, or choose “%@”.", one)
        else -> null
    }
    if (!form.check(listOf("rooms" to roomsProblem) + stayProblems)) return false
    // A name typed and not added yet is added now: the person meant it.
    val several = offersStays && severalPlaces
    val written = (if (rooming) placeAreas else emptyList()) + (if (several) listOf(OnboardSetupModel.staySpace) else emptyList())
    for (area in written) if (typed(area) != null && !addSpace(area)) return false
    return whileSaving {
        try {
            if (offersStays && !several) saveOnePlace()
            val body = linkedMapOf<String, Any?>(
                "usesRooms" to rooming,
                "allowOnlineBooking" to allowOnline.value,
                // Not asked: how soon and how far ahead stay as they are (Availability has them).
                "minBookingNoticeMinutes" to (state?.location?.availability?.minBookingNoticeMinutes ?: 0),
                "bookingHorizonDays" to state?.location?.availability?.bookingHorizonDays,
                "onlineConfirmMode" to confirmMode.value,
            )
            if (!rooming) body["maxConcurrentVisits"] = min(10, max(1, capacity.value))
            if (offersStays) {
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
            saved(OnboardPage.spaces, fresh)
            if (fresh.setupCompletedAt != null) {
                SetupSession.ready = draftKey to fresh
                clearDraft()
                return@whileSaving true
            }
            // Something earlier is still missing (someone else changed it): back there.
            val next = startPage(fresh)
            if (next != OnboardPage.spaces) Toast.error(L("Some answers need a look."))
            enter(next)
            false
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            val api = e as? APIError
            val place = when (api?.code) { "rooms_required" -> "rooms"; "stays_required" -> "stays"; else -> null }
            if (api != null && place != null) {
                form.errors = mapOf(place to api.message)
                form.scrollTo(place)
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
            val kind = if (offersBoarding) "suite" else "playroom"
            // Read first: an answer that was lost must not make the same space twice.
            loadUnits()
            if (activeUnits.none { it.name.orEmpty().trim().equals(title, true) && it.kind == kind && it.capacity == count }) {
                units = units + API.post<OnboardStayUnit>("/provider-stays/units", mapOf(
                    "name" to title, "kind" to kind,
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
