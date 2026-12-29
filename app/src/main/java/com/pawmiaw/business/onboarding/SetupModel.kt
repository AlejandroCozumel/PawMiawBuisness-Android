package com.pawmiaw.business

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pawmiaw.business.team.TeamAvailability
import com.pawmiaw.business.team.TeamDay
import com.pawmiaw.business.team.TeamHours
import com.pawmiaw.business.team.TeamRegion
import com.pawmiaw.business.team.TeamServiceCatalog
import com.pawmiaw.business.team.TeamTimeRange
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

//
//  Finishing a new business after paying, on the phone (iOS SetupModel.swift): the four steps
//  of the web's setup (pawmiaw-web components/app/provider-setup.tsx and setup/*,
//  hooks/use-provider-setup.ts; PawMiawIos docs/onboarding.md). Country and money, the
//  business with its services and prices, the main location with an explicit time zone and its
//  hours, and how you work. Each step saves on Next to the same endpoint the web's does, so
//  setup resumes where it stopped (`GET /provider-setup` answers `nextStep`), on the web or here.
//
//  The drafts live in one model the setup's root owns, so a menu or a picker opened inside a
//  step never resets them.
//

// MARK: - What the server says (GET /provider-setup)

@Serializable
data class OnboardSetupState(
    val setupCompletedAt: String? = null,
    val missing: List<String>? = null,
    val nextStep: String? = null,
    val steps: Map<String, StepStatus>? = null,
    val canEdit: Boolean? = null,
    val canEditRegion: Boolean? = null,
    val business: Business? = null,
    val region: Region? = null,
    val location: Location? = null,
    val work: Work? = null,
) {
    @Serializable
    data class StepStatus(val done: Boolean? = null, val missing: List<String>? = null)

    @Serializable
    data class Service(
        val serviceId: String,
        val category: String? = null,
        val defaultDurationMinutes: Int? = null,
        val offered: Boolean? = null,
        val suggested: Boolean? = null,
        val durationMinutes: Int? = null,
        /** Cents in the business currency; null = no priced catalog item behind it. */
        val priceAmount: Int? = null,
        val catalogItemId: String? = null,
    )

    @Serializable
    data class Business(
        val detailsConfirmed: Boolean? = null,
        val name: String? = null,
        val email: String? = null,
        val phone: String? = null,
        val logoUrl: String? = null,
        val enabledCategories: List<String>? = null,
        val services: List<Service>? = null,
    )

    @Serializable
    data class Region(
        val confirmed: Boolean? = null,
        val country: String? = null,
        val currency: String? = null,
        val currencyLocked: Boolean? = null,
        val defaultTaxRateBps: Int? = null,
        val pricesIncludeTax: Boolean? = null,
        val clientLanguage: String? = null,
        val cashDifferenceAlertAmount: Int? = null,
    )

    @Serializable
    data class Location(
        val id: String? = null,
        val name: String? = null,
        val address: String? = null,
        val timezoneConfirmed: Boolean? = null,
        val availability: TeamAvailability? = null,
    )

    @Serializable
    data class Work(
        val usesRooms: Boolean? = null,
        val activeRoomCount: Int? = null,
        val maxConcurrentVisits: Int? = null,
        val offersStays: Boolean? = null,
    )

    fun done(step: OnboardStep): Boolean = steps?.get(step.rawValue)?.done ?: false
    fun missing(step: OnboardStep): List<String> = steps?.get(step.rawValue)?.missing ?: emptyList()
    val offeredServices: List<Service> get() = (business?.services ?: emptyList()).filter { it.offered == true }
}

/** What a business in each country starts with (public). */
@Serializable
data class OnboardCountryDefaults(val countries: List<Entry>? = null) {
    @Serializable
    data class Entry(
        val country: String? = null,
        val currency: String? = null,
        val defaultTaxRateBps: Int? = null,
        val pricesIncludeTax: Boolean? = null,
        val language: String? = null,
        val timezone: String? = null,
        /** Cents in `currency`: about five US dollars. */
        val cashDifferenceAlertAmount: Int? = null,
    )
}

/** The person setting it up (`GET /users/me`). */
@Serializable
data class OnboardPerson(val name: String? = null, val email: String? = null, val phone: String? = null)

@Serializable
data class OnboardRoom(
    val id: String,
    val name: String,
    val kind: String? = null,
    val capacity: Int? = null,
    val status: String? = null,
)

@Serializable
data class OnboardStayUnit(
    val id: String,
    val name: String? = null,
    val kind: String? = null,
    val capacity: Int? = null,
    val status: String? = null,
)

/** The four steps, in the web's order (lib/provider-setup.ts `SETUP_STEPS`); the plan was step 1. */
enum class OnboardStep(val rawValue: String) {
    region("region"), business("business"), location("location"), work("work");

    val number: Int get() = entries.indexOf(this) + 2

    companion object {
        val total: Int get() = entries.size + 1
        fun from(raw: String?): OnboardStep? = entries.firstOrNull { it.rawValue == raw }
    }
}

// MARK: - The drafts

class OnboardSetupModel {
    enum class Pane { details, services }

    data class ServiceDraft(
        val offered: Boolean,
        val minutes: Int,
        /** Cents; null or 0 = no price yet. */
        val price: Int?,
    )

    enum class StayPlace { unanswered, one, many }

    var state by mutableStateOf<OnboardSetupState?>(null)
    var loadError by mutableStateOf<String?>(null)
    var step by mutableStateOf(OnboardStep.region)
    var pane by mutableStateOf(Pane.details)
    var saving by mutableStateOf(false)
    var countries by mutableStateOf<List<OnboardCountryDefaults.Entry>>(emptyList())
    var catalog by mutableStateOf<TeamServiceCatalog?>(null)
    var person by mutableStateOf<OnboardPerson?>(null)

    // Country and money.
    val country = mutableStateOf("")
    val currency = mutableStateOf("MXN")
    val tax = mutableStateOf("")
    val included = mutableStateOf(true)
    val language = mutableStateOf("es")
    val cashAlert = mutableStateOf<Int?>(null)
    /** The amount suggested last: while it is still the one in the box, a new currency brings its own. */
    private var suggestedAlert: Int? = null

    // The business.
    val personName = mutableStateOf("")
    val personPhone = mutableStateOf("")
    val name = mutableStateOf("")
    val email = mutableStateOf("")
    val phone = mutableStateOf("")
    val logo = mutableStateOf(PhotoDraft())
    var categories by mutableStateOf<List<String>>(emptyList())
    var services by mutableStateOf<Map<String, ServiceDraft>>(emptyMap())

    // The main location.
    val address = mutableStateOf("")
    var timezone by mutableStateOf("")
    var suggestedZone by mutableStateOf<String?>(null)
    val week = mutableStateOf(preset(WeekPreset.weekdays))
    var editingHours by mutableStateOf(false)
    val buffer = mutableStateOf(0)

    // How you work.
    var usesRooms by mutableStateOf("")
    val capacity = mutableStateOf(1)
    var rooms by mutableStateOf<List<OnboardRoom>>(emptyList())
    var units by mutableStateOf<List<OnboardStayUnit>>(emptyList())
    var stayPlace by mutableStateOf(StayPlace.unanswered)
    val stayCapacity = mutableStateOf(1)
    val checkIn = mutableStateOf("")
    val checkOut = mutableStateOf("")
    val daycareStart = mutableStateOf("")
    val daycareEnd = mutableStateOf("")
    val allowOnline = mutableStateOf(false)
    val confirmMode = mutableStateOf("approve")
    val notice = mutableStateOf(0)
    var horizon by mutableStateOf<Int?>(null)

    // MARK: Loading

    suspend fun load() {
        loadError = null
        try {
            coroutineScope {
                val setupCall = async { API.get<OnboardSetupState>("/provider-setup") }
                val defaultsCall = async { runCatching { API.get<OnboardCountryDefaults>("/provider-country-defaults") }.getOrNull() }
                val catalogCall = async { runCatching { API.get<TeamServiceCatalog>("/appointment-services", mapOf("scope" to "all")) }.getOrNull() }
                val personCall = async { runCatching { API.get<OnboardPerson>("/users/me") }.getOrNull() }
                val loaded = setupCall.await()
                countries = defaultsCall.await()?.countries ?: emptyList()
                catalog = catalogCall.await()
                person = personCall.await()
                state = loaded
                enter(OnboardStep.from(loaded.nextStep) ?: OnboardStep.work)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            loadError = errorText(e, fallback = L("We couldn’t load your setup"))
        }
    }

    /** Opens a step with its draft filled from what is saved. */
    suspend fun enter(next: OnboardStep, servicesPane: Boolean = false) {
        val state = state ?: return
        when (next) {
            OnboardStep.region -> fillRegion(state)
            OnboardStep.business -> fillBusiness(state, servicesPane)
            OnboardStep.location -> fillLocation(state)
            OnboardStep.work -> fillWork(state)
        }
        step = next
    }

    // MARK: Country and money (web region-step.tsx `initialRegionDraft`)

    private fun fillRegion(state: OnboardSetupState) {
        val region = state.region
        currency.value = region?.currency ?: Workspace.shared.currency
        tax.value = TeamRegion.percent(region?.defaultTaxRateBps ?: 0)
        included.value = region?.pricesIncludeTax ?: true
        if (region?.confirmed == true) {
            country.value = region.country?.uppercase() ?: ""
            language.value = region.clientLanguage ?: TeamRegion.defaultLanguage(country.value) ?: "es"
            cashAlert.value = region.cashDifferenceAlertAmount
            suggestedAlert = alertDefault(currency.value, countries)
            return
        }
        language.value = if (LocalizationManager.currentLanguage.rawValue == "es") "es" else "en"
        // Never "no warning" by accident, even when the countries' defaults couldn't be read.
        cashAlert.value = alertDefault(currency.value, countries)
        suggestedAlert = cashAlert.value
        // A guess the person confirms: what is saved, else this device's region when we know it.
        val device = Locale.getDefault().country.uppercase().takeIf { it.isNotEmpty() }
        val guess = region?.country?.uppercase() ?: device?.takeIf { code -> countries.any { it.country == code } }
        country.value = ""
        if (guess != null) pick(guess)
    }

    val currencyLocked: Boolean get() = state?.region?.currencyLocked == true

    /** A country's defaults over the draft; a fixed currency stays. */
    fun pick(code: String) {
        country.value = code
        val preset = countries.firstOrNull { it.country == code }
        if (preset == null) {
            language.value = TeamRegion.defaultLanguage(code) ?: language.value
            return
        }
        if (!currencyLocked) preset.currency?.let { currency.value = it }
        tax.value = TeamRegion.percent(preset.defaultTaxRateBps ?: 0)
        included.value = preset.pricesIncludeTax ?: included.value
        language.value = TeamRegion.defaultLanguage(code) ?: preset.language ?: language.value
        suggestAlert()
    }

    /** The suggestion follows the currency, unless the person typed theirs. */
    fun suggestAlert() {
        if (cashAlert.value != suggestedAlert) return
        val suggestion = alertDefault(currency.value, countries)
        cashAlert.value = suggestion
        suggestedAlert = suggestion
    }

    val taxBps: Int?
        get() {
            val cleaned = tax.value.replace("%", "").replace(",", ".").trim()
            val value = cleaned.toDoubleOrNull() ?: return null
            if (value !in 0.0..100.0) return null
            return (value * 100).roundToInt()
        }

    // MARK: The business (web business-step.tsx)

    private fun fillBusiness(state: OnboardSetupState, servicesPane: Boolean) {
        val business = state.business
        val done = state.done(OnboardStep.business)
        name.value = if (business?.detailsConfirmed == true || done) (business?.name ?: "") else ""
        email.value = business?.email ?: ""
        phone.value = business?.phone ?: ""
        logo.value = PhotoDraft()
        categories = business?.enabledCategories ?: emptyList()
        val map = LinkedHashMap<String, ServiceDraft>()
        for (service in business?.services ?: emptyList()) {
            map[service.serviceId] = ServiceDraft(
                offered = service.offered ?: false,
                minutes = service.durationMinutes ?: service.defaultDurationMinutes ?: 30,
                price = service.priceAmount?.takeIf { it > 0 },
            )
        }
        services = map
        personName.value = person?.name ?: ""
        personPhone.value = person?.phone ?: ""
        pane = if (servicesPane || (business?.detailsConfirmed == true && !done)) Pane.services else Pane.details
    }

    /** The catalog's services of a category, in its order. */
    fun catalogServices(category: String): List<TeamServiceCatalog.Service> =
        (catalog?.services ?: emptyList()).filter { it.category == category }

    fun toggle(category: String) {
        if (categories.contains(category)) {
            categories = categories - category
            return
        }
        categories = categories + category
        // A kind of care just chosen offers its usual services, unless some were already ticked.
        // Boarding and daycare too: here the ticks are seen before anything is saved.
        val own = catalogServices(category)
        if (own.any { services[it.id]?.offered == true }) return
        val suggested = (state?.business?.services ?: emptyList()).associate { it.serviceId to it.suggested }
        // The server's suggestion when it gives one; else every named service, never the catch-alls.
        val knows = own.any { suggested[it.id] != null }
        var usual = own.filter { if (knows) suggested[it.id] == true else !(it.id.endsWith("_other") || it.id == "custom_service") }
        if (usual.isEmpty()) usual = own
        val usualIds = usual.map { it.id }.toSet()
        val next = services.toMutableMap()
        for (service in own) {
            val draft = next[service.id] ?: ServiceDraft(offered = false, minutes = service.defaultMinutes, price = null)
            next[service.id] = draft.copy(offered = service.id in usualIds)
        }
        services = next
    }

    /** `price`: null leaves it; `Optional(null)` clears it (iOS `Int??`). */
    fun setService(service: TeamServiceCatalog.Service, offered: Boolean? = null, minutes: Int? = null, price: PriceChange? = null) {
        var draft = services[service.id] ?: ServiceDraft(offered = false, minutes = service.defaultMinutes, price = null)
        if (offered != null) draft = draft.copy(offered = offered)
        if (minutes != null) draft = draft.copy(minutes = minutes)
        if (price != null) draft = draft.copy(price = price.cents)
        services = services + (service.id to draft)
    }

    /** A price set or cleared (iOS `Int??`'s outer optional). */
    data class PriceChange(val cents: Int?)

    /** The categories that are on, need a service and have none ticked. */
    val categoriesWithoutServices: List<String>
        get() = categories.filter { category ->
            category !in stayOnly && catalogServices(category).none { services[it.id]?.offered == true }
        }

    /** The ticked services as the server takes them (web `chosen`): a typed price, or 0 to clear a saved one. */
    val chosenServices: List<Map<String, Any?>>
        get() {
            val chosen = ArrayList<Map<String, Any?>>()
            val saved = (state?.business?.services ?: emptyList()).associateBy { it.serviceId }
            for (category in categories) {
                for (service in catalogServices(category)) {
                    val draft = services[service.id] ?: continue
                    if (!draft.offered) continue
                    val row = linkedMapOf<String, Any?>("serviceId" to service.id, "durationMinutes" to draft.minutes)
                    val price = draft.price
                    if (price != null && price > 0) {
                        row["priceAmount"] = price
                    } else if (saved[service.id]?.catalogItemId != null) {
                        row["priceAmount"] = 0
                    }
                    chosen.add(row)
                }
            }
            return chosen
        }

    // MARK: The main location (web location-step.tsx)

    enum class WeekPreset { weekdays, split, everyDay }

    /** The preset the week is exactly, or null for one of its own. */
    val weekPreset: WeekPreset? get() = WeekPreset.entries.firstOrNull { TeamHours.sameWeek(preset(it), week.value) }

    val countryZone: String? get() = countries.firstOrNull { it.country == state?.region?.country?.uppercase() }?.timezone

    private fun fillLocation(state: OnboardSetupState) {
        val availability = state.location?.availability
        address.value = state.location?.address ?: ""
        val confirmed = state.location?.timezoneConfirmed == true
        suggestedZone = preferredZone(countryZone, java.util.TimeZone.getDefault().id)
        timezone = if (confirmed) (availability?.timezone ?: "") else (suggestedZone ?: "")
        val missingHours = state.missing(OnboardStep.location).contains("hours")
        val saved = availability?.weeklySchedule ?: emptyList()
        week.value = if (missingHours || !confirmed || saved.isEmpty()) preset(WeekPreset.weekdays) else TeamHours.ordered(saved)
        editingHours = false
        buffer.value = availability?.defaultBufferMinutes ?: 0
    }

    /** The usual visit length, not asked: the length most offered services have (the shorter on a tie). */
    val usualVisitLength: Int?
        get() {
            val counts = HashMap<Int, Int>()
            for (service in state?.offeredServices ?: emptyList()) {
                val minutes = service.durationMinutes ?: service.defaultDurationMinutes ?: 30
                counts[minutes] = (counts[minutes] ?: 0) + 1
            }
            val usual = counts.entries.sortedWith(compareByDescending<Map.Entry<Int, Int>> { it.value }.thenBy { it.key }).firstOrNull()?.key ?: return null
            return TeamHours.durationOptions.minByOrNull { abs(it - usual) }
        }

    val weekHasOpenDay: Boolean get() = week.value.any { it.enabled && TeamHours.ranges(it).isNotEmpty() }

    // MARK: How you work (web work-step.tsx, rooms-setup.tsx, stay-setup.tsx)

    val placeAreas: List<String>
        get() {
            val offered = state?.offeredServices ?: emptyList()
            return (state?.business?.enabledCategories ?: emptyList()).filter { category ->
                category in placeCategories && offered.any { it.category == category }
            }
        }

    val offersBoarding: Boolean get() = state?.business?.enabledCategories?.contains("boarding") == true || state?.offeredServices?.any { it.category == "boarding" } == true
    val offersDaycare: Boolean get() = state?.business?.enabledCategories?.contains("daycare") == true || state?.offeredServices?.any { it.category == "daycare" } == true
    val hasVisits: Boolean get() = state?.offeredServices?.any { it.category != "boarding" && it.category != "daycare" } ?: false

    val activeRooms: List<OnboardRoom> get() = rooms.filter { (it.status ?: "active") == "active" }
    val activeUnits: List<OnboardStayUnit> get() = units.filter { (it.status ?: "active") == "active" && (it.capacity ?: 0) > 0 }

    private suspend fun fillWork(state: OnboardSetupState) {
        val asks = placeAreas.isNotEmpty()
        usesRooms = if (!asks) "no" else state.work?.usesRooms?.let { if (it) "yes" else "no" } ?: ""
        capacity.value = max(1, state.work?.maxConcurrentVisits ?: 1)
        val availability = state.location?.availability
        allowOnline.value = availability?.allowOnlineBooking ?: false
        confirmMode.value = availability?.onlineConfirmMode ?: "approve"
        notice.value = availability?.minBookingNoticeMinutes ?: 0
        horizon = availability?.bookingHorizonDays
        if (asks) loadRooms()
        if (offersBoarding || offersDaycare) {
            coroutineScope {
                val settingsCall = async { runCatching { API.get<JsonObject>("/provider-stays/settings") }.getOrNull() }
                val unitsCall = async { runCatching { API.get<List<OnboardStayUnit>>("/provider-stays/units") }.getOrNull() }
                val settings = settingsCall.await()
                units = unitsCall.await() ?: emptyList()
                checkIn.value = settings?.get("checkInTime").string ?: ""
                checkOut.value = settings?.get("checkOutTime").string ?: ""
                daycareStart.value = settings?.get("daycareStartTime").string ?: ""
                daycareEnd.value = settings?.get("daycareEndTime").string ?: ""
            }
            val active = activeUnits
            stayPlace = if (active.size > 1) StayPlace.many else StayPlace.one // The only way to start: more are added in Stays.
            stayCapacity.value = if (active.size == 1) max(1, active[0].capacity ?: 1) else 1
        }
    }

    suspend fun loadRooms() {
        rooms = runCatching { API.get<List<OnboardRoom>>("/provider-rooms") }.getOrNull() ?: rooms
    }

    /** The offered services of an area: what its rooms are for. */
    fun serviceIds(category: String): List<String> =
        (state?.offeredServices ?: emptyList()).filter { it.category == category }.map { it.serviceId }

    companion object {
        /** 500 (the owner's choice, 29 Sep 2026), or the currency's own when 500 is next to nothing in it (Colombian pesos). */
        fun alertDefault(currency: String, countries: List<OnboardCountryDefaults.Entry>): Int =
            maxOf(50_000, countries.firstOrNull { it.currency == currency }?.cashDifferenceAlertAmount ?: 0)

        /** Boarding and daycare may stay on with no service ticked (they can be on for Stays alone). */
        val stayOnly: Set<String> = setOf("boarding", "daycare")

        /** Areas whose visits happen at the place and can take a room; walks and home visits never do. */
        val placeCategories = listOf("vet", "emergency", "groomer", "trainer", "other")

        /** A week to start from: office hours, the split day with Saturday morning, or every day. */
        fun preset(preset: WeekPreset): List<TeamDay> {
            fun weekday(day: String) = TeamHours.weekdays.contains(day)
            return TeamHours.dayKeys.map { day ->
                when (preset) {
                    WeekPreset.weekdays -> TeamHours.day(day, if (weekday(day)) listOf(TeamTimeRange("09:00", "17:00")) else emptyList())
                    WeekPreset.split ->
                        if (weekday(day)) TeamHours.day(day, listOf(TeamTimeRange("09:00", "14:00"), TeamTimeRange("16:00", "20:00")))
                        else TeamHours.day(day, if (day == "saturday") listOf(TeamTimeRange("10:00", "14:00")) else emptyList())
                    WeekPreset.everyDay -> TeamHours.day(day, listOf(TeamTimeRange("09:00", "18:00")))
                }
            }
        }

        /**
         * The zone a new business starts on: this device's when it keeps the country's time now,
         * else the country's main zone (web `preferredTimeZone`, without the country's zone list).
         */
        fun preferredZone(countryZone: String?, device: String): String? {
            val main = countryZone?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: return device
            val here = runCatching { ZoneId.of(device) }.getOrNull() ?: return countryZone
            if (device == countryZone) return device
            // Same clock now and the same part of the world: the device's (Cancún, not Mexico City).
            val now = Instant.now()
            val sameRegion = device.substringBefore("/") == countryZone.substringBefore("/")
            return if (sameRegion && here.rules.getOffset(now) == main.rules.getOffset(now)) device else countryZone
        }

        /** The first kind of room an area takes (web `roomKindsForCategory`). */
        fun roomKind(category: String): String = when (category) {
            "vet", "emergency" -> "consult"
            "groomer" -> "grooming"
            else -> "other"
        }

        fun validClock(value: String): Boolean = Regex("^([01]\\d|2[0-3]):[0-5]\\d$").matches(value)
    }
}
