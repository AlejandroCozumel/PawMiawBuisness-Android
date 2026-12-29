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
    val serviceIds: List<String>? = null,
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

/** The setup's pages, as the bars show them (the business is asked in two). */
enum class OnboardPage {
    money, business, services, location, spaces;

    val bar: Int get() = ordinal + 1
    val step: OnboardStep
        get() = when (this) {
            money -> OnboardStep.region
            business, services -> OnboardStep.business
            location -> OnboardStep.location
            spaces -> OnboardStep.work
        }
}

// MARK: - The drafts

class OnboardSetupModel : androidx.lifecycle.ViewModel() {
    var draftKey = ""
    // What was typed (SetupDraft.kt).
    internal var drafts = OnboardDrafts()
    /** Each page as it was filled from the server. */
    internal var base = OnboardDrafts()
    /** The pages filled since their last save. */
    internal var opened: Set<OnboardPage> = emptySet()
    var spaceError by mutableStateOf(false)
    var readingSpaces by mutableStateOf(false)
    var expanded by mutableStateOf<String?>(null)
    var names by mutableStateOf(mapOf<String,String>())
    var counts by mutableStateOf(mapOf<String,Int>())
    /** The space being added right now: its area, or "stay". */
    var working by mutableStateOf<String?>(null)
    /** The money's boxes instead of its summary. */
    var editingMoney by mutableStateOf(false)
    val busy get() = saving || readingSpaces || working != null

    var page by mutableStateOf(OnboardPage.money)

    @Serializable
    data class ServiceDraft(
        val offered: Boolean,
        val minutes: Int,
        /** Cents; null or 0 = no price yet. */
        val price: Int?,
    )

    enum class StayPlace { one, many }

    var state by mutableStateOf<OnboardSetupState?>(null)
    var loadError by mutableStateOf<String?>(null)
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
    /** The kinds of care whose usual services were offered already. */
    var ticked by mutableStateOf<Set<String>>(emptySet())

    // The main location.
    val address = mutableStateOf("")
    var timezone by mutableStateOf("")
    var suggestedZone by mutableStateOf<String?>(null)
    val week = mutableStateOf(preset(WeekPreset.weekdays))
    var editingHours by mutableStateOf(false)

    // How you work.
    var usesRooms by mutableStateOf("")
    val capacity = mutableStateOf(1)
    var rooms by mutableStateOf<List<OnboardRoom>>(emptyList())
    var units by mutableStateOf<List<OnboardStayUnit>>(emptyList())
    var stayPlace by mutableStateOf(StayPlace.one)
    val stayCapacity = mutableStateOf(1)
    val checkIn = mutableStateOf("")
    val checkOut = mutableStateOf("")
    val daycareStart = mutableStateOf("")
    val daycareEnd = mutableStateOf("")
    val allowOnline = mutableStateOf(false)
    val confirmMode = mutableStateOf("approve")

    // MARK: Loading

    private var loading = false
    suspend fun load() {
        if (loading) return
        loading = true
        loadError = null
        try {
            coroutineScope {
                val setupCall = async { API.get<OnboardSetupState>("/provider-setup") }
                val defaultsCall = async { runCatching { API.get<OnboardCountryDefaults>("/provider-country-defaults") }.getOrNull() }
                val catalogCall = async { API.get<TeamServiceCatalog>("/appointment-services", mapOf("scope" to "all")) }
                val personCall = async { API.get<OnboardPerson>("/users/me") }
                val loaded = setupCall.await()
                countries = defaultsCall.await()?.countries ?: emptyList()
                catalog = catalogCall.await()
                person = personCall.await()
                state = loaded
                if (loaded.setupCompletedAt != null) {
                    clearDraft()
                    return@coroutineScope
                }
                readDrafts()
                enter(startPage(loaded))
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            loadError = errorText(e, fallback = L("We couldn’t load your setup"))
        } finally {
            loading = false
        }
    }

    /** Where setup stopped: the server's next step, and the services once the business is confirmed. */
    fun startPage(state: OnboardSetupState): OnboardPage = when (OnboardStep.from(state.nextStep) ?: OnboardStep.work) {
        OnboardStep.region -> OnboardPage.money
        OnboardStep.business ->
            if (state.business?.detailsConfirmed == true && !state.business.enabledCategories.isNullOrEmpty()) OnboardPage.services else OnboardPage.business
        OnboardStep.location -> OnboardPage.location
        OnboardStep.work -> OnboardPage.spaces
    }

    /** Opens a page: filled from what is saved, with what was typed and not saved over it. */
    suspend fun enter(next: OnboardPage) {
        val state = state ?: return
        if (next !in opened) {
            when (next) {
                OnboardPage.money -> fillRegion(state)
                OnboardPage.business -> fillBusiness(state)
                OnboardPage.services -> fillServices(state)
                OnboardPage.location -> fillLocation(state)
                OnboardPage.spaces -> fillSpaces(state)
            }
            base = base.with(next, written)
            restore(next)
            opened += next
        }
        when (next) {
            OnboardPage.services -> tickUsual()
            OnboardPage.location -> followCountryZone()
            OnboardPage.spaces -> loadSpaces()
            else -> {}
        }
        page = next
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
        editingMoney = false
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

    private fun fillBusiness(state: OnboardSetupState) {
        val business = state.business
        val done = state.done(OnboardStep.business)
        name.value = if (business?.detailsConfirmed == true || done) (business?.name ?: "") else ""
        email.value = business?.email?.nonEmpty ?: person?.email.orEmpty()
        phone.value = business?.phone ?: ""
        logo.value = PhotoDraft()
        categories = business?.enabledCategories ?: emptyList()
        personName.value = person?.name ?: ""
        personPhone.value = person?.phone ?: ""
    }

    private fun fillServices(state: OnboardSetupState) {
        services = (state.business?.services ?: emptyList()).associate { service ->
            service.serviceId to ServiceDraft(
                offered = service.offered ?: false,
                minutes = service.durationMinutes ?: service.defaultDurationMinutes ?: 30,
                price = service.priceAmount?.takeIf { it > 0 },
            )
        }
        expanded = null
        // Saved once: what is ticked is what they chose, nothing more is offered.
        ticked = if (state.done(OnboardStep.business)) offeredCategories.toSet() else emptySet()
    }

    /** The kinds of care the business has on, as saved. */
    val offeredCategories: List<String> get() = state?.business?.enabledCategories ?: emptyList()

    /** The catalog's services of a category, in its order. */
    fun catalogServices(category: String): List<TeamServiceCatalog.Service> =
        (catalog?.services ?: emptyList()).filter { it.category == category }

    fun toggle(category: String) {
        categories = if (category in categories) categories - category else categories + category
    }

    /**
     * A kind of care just chosen starts with its usual services ticked, unless some already are.
     * Boarding and daycare start with none: their nights and days live in Stays.
     */
    private fun tickUsual() {
        if (catalog == null) return
        val untouched = written.services == base.services
        val suggested = (state?.business?.services ?: emptyList()).associate { it.serviceId to it.suggested }
        for (category in offeredCategories) {
            if (category in ticked || category in stayOnly) continue
            val own = catalogServices(category)
            if (own.any { services[it.id]?.offered == true }) continue
            // The server's suggestion when it gives one; else every named service, never the catch-alls.
            val knows = own.any { suggested[it.id] != null }
            val usual = own.filter { if (knows) suggested[it.id] == true else !(it.id.endsWith("_other") || it.id == "custom_service") }
            for (service in usual.ifEmpty { own }) setService(service, offered = true)
        }
        ticked = offeredCategories.toSet()
        // Ticked here, not by the person: nothing of theirs to keep yet.
        if (untouched) base = base.with(OnboardPage.services, written)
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
        get() = offeredCategories.filter { category ->
            category !in stayOnly && catalogServices(category).none { services[it.id]?.offered == true }
        }

    /** The ticked services as the server takes them (web `chosen`): a typed price, or 0 to clear a saved one. */
    val chosenServices: List<Map<String, Any?>>
        get() {
            val chosen = ArrayList<Map<String, Any?>>()
            val saved = (state?.business?.services ?: emptyList()).associateBy { it.serviceId }
            for (category in offeredCategories) {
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
        suggestedZone = preferredZone(state.region?.country, countryZone, java.util.TimeZone.getDefault().id)
        timezone = if (confirmed) (availability?.timezone ?: "") else (suggestedZone ?: "")
        val missingHours = state.missing(OnboardStep.location).contains("hours")
        val saved = availability?.weeklySchedule ?: emptyList()
        week.value = if (missingHours || !confirmed || saved.isEmpty()) preset(WeekPreset.weekdays) else TeamHours.ordered(saved)
        editingHours = false
    }

    /** The country changed after this page was filled: a time zone nobody touched follows it. */
    private fun followCountryZone() {
        if (state?.location?.timezoneConfirmed == true) return
        val untouched = timezone == base.location?.timezone
        val zone = preferredZone(state?.region?.country, countryZone, java.util.TimeZone.getDefault().id)
        suggestedZone = zone
        if (!untouched || zone == null) return
        timezone = zone
        base = base.copy(location = base.location?.copy(timezone = zone))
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
        get() = state?.business?.enabledCategories.orEmpty().filter { it in placeCategories }

    val offersBoarding: Boolean get() = state?.business?.enabledCategories?.contains("boarding") == true
    val offersDaycare: Boolean get() = state?.business?.enabledCategories?.contains("daycare") == true
    val hasVisits: Boolean get() = state?.business?.enabledCategories?.any { it !in stayOnly } ?: false

    val activeRooms: List<OnboardRoom> get() = rooms.filter { (it.status ?: "active") == "active" }
    val activeUnits: List<OnboardStayUnit> get() = units.filter { (it.status ?: "active") == "active" && (it.capacity ?: 0) > 0 }
    /** The stays keep their own list of spaces: chosen here, or there are several already. */
    val severalPlaces: Boolean get() = stayPlace == StayPlace.many || activeUnits.size > 1

    /** What the list of stay spaces still needs (the server's rule): a night needs a place to sleep, a play area is not one. */
    val staysMissing: String?
        get() = when {
            !offersStays || !severalPlaces || typed(staySpace) != null -> null
            activeUnits.isEmpty() -> L("Add at least one space")
            offersBoarding && activeUnits.none { it.kind in sleepingKinds } -> L("Add at least one space for the nights")
            else -> null
        }

    private fun fillSpaces(state: OnboardSetupState) {
        usesRooms = state.work?.usesRooms?.let { if (it) "yes" else "no" } ?: ""
        capacity.value = max(1, state.work?.maxConcurrentVisits ?: 1)
        val availability = state.location?.availability
        allowOnline.value = availability?.allowOnlineBooking ?: false
        confirmMode.value = availability?.onlineConfirmMode ?: "approve"
        stayPlace = StayPlace.one
        stayCapacity.value = 1
        for (time in listOf(checkIn, checkOut, daycareStart, daycareEnd)) time.value = ""
        names = emptyMap()
        counts = emptyMap()
    }

    /** The rooms and the stays' times and spaces. One that can't be read is said, with "Try again". */
    suspend fun loadSpaces() {
        readingSpaces = true
        try {
            if (placeAreas.isNotEmpty()) loadRooms()
            if (offersStays) {
                val settings = API.get<JsonObject>("/provider-stays/settings")
                loadUnits()
                // Times nobody wrote yet take the saved ones; a draft keeps its own.
                for ((time, name) in listOf(checkIn to "checkInTime", checkOut to "checkOutTime", daycareStart to "daycareStartTime", daycareEnd to "daycareEndTime")) {
                    if (time.value.isEmpty()) time.value = settings[name].string.orEmpty()
                }
                if (drafts.spaces == null) {
                    stayPlace = if (activeUnits.size > 1) StayPlace.many else StayPlace.one
                    stayCapacity.value = max(1, activeUnits.singleOrNull()?.capacity ?: 1)
                    base = base.with(OnboardPage.spaces, written)
                }
            }
            spaceError = false
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            spaceError = true
        } finally {
            readingSpaces = false
        }
    }

    suspend fun loadUnits() {
        units = API.get<List<OnboardStayUnit>>("/provider-stays/units")
    }

    suspend fun loadRooms() {
        rooms = API.get<List<OnboardRoom>>("/provider-rooms")
    }

    // MARK: What is still missing

    /** The first thing missing on this page (its field, and what to say where the button will be); null once it can go on. */
    val missing: Pair<String, String>?
        get() = when (page) {
            OnboardPage.money -> when {
                state?.canEditRegion == false -> "country" to L("Only the owner or someone who manages billing can set the money. Ask them to finish this step.")
                country.value.isEmpty() -> "country" to L("Choose your country")
                else -> null
            }
            OnboardPage.business -> when {
                name.value.isBlank() -> "name" to L("Add your business’s name")
                categories.isEmpty() -> "categories" to L("Choose what you offer")
                email.value.isBlank() -> "email" to L("Add your business’s email")
                person != null && personName.value.isBlank() -> "personName" to L("Add your name")
                else -> null
            }
            OnboardPage.services -> categoriesWithoutServices.firstOrNull()?.let { "services-$it" to LF("Tick at least one service of %@", categoryName(it)) }
            OnboardPage.location -> when {
                address.value.isBlank() -> "address" to L("Add your address or area")
                timezone.isEmpty() -> "timezone" to L("Choose the time zone")
                else -> null
            }
            OnboardPage.spaces -> when {
                spaceError -> "rooms" to L("We couldn’t read your spaces.")
                placeAreas.isNotEmpty() && usesRooms.isEmpty() -> "rooms" to L("Choose one of the two")
                placeAreas.isNotEmpty() && usesRooms == "yes" && activeRooms.isEmpty() && placeAreas.none { typed(it) != null } -> "rooms" to L("Add at least one space")
                else -> staysMissing?.let { "stays" to it }
            }
        }

    val offersStays: Boolean get() = offersBoarding || offersDaycare
    /** A space's name typed and not added yet. */
    fun typed(area: String): String? = names[area].nonEmpty
    fun categoryName(id: String): String = catalog?.categories?.firstOrNull { it.id == id }?.label ?: id

    /** The offered services of an area: what its rooms are for. */
    fun serviceIds(category: String): List<String> =
        (state?.offeredServices ?: emptyList()).filter { it.category == category }.map { it.serviceId }

    companion object {
        /** The key of a stay space being added, beside the areas' own. */
        const val staySpace = "stay"

        /** The stay spaces a pet can spend the night in (backend lib/provider-setup-stays.ts). */
        val sleepingKinds = setOf("kennel", "suite", "condo", "run")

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

        /** The countries with more than one zone (web lib/provider-setup.ts `COUNTRY_ZONES_FALLBACK`), the best known first. */
        private val countryZones = mapOf(
            "MX" to listOf(
                "America/Mexico_City", "America/Cancun", "America/Merida", "America/Monterrey", "America/Chihuahua", "America/Ciudad_Juarez",
                "America/Mazatlan", "America/Bahia_Banderas", "America/Hermosillo", "America/Tijuana", "America/Matamoros", "America/Ojinaga",
            ),
            "US" to listOf(
                "America/New_York", "America/Chicago", "America/Denver", "America/Phoenix", "America/Los_Angeles", "America/Anchorage", "Pacific/Honolulu",
            ),
            "CA" to listOf("America/Toronto", "America/Winnipeg", "America/Edmonton", "America/Vancouver", "America/Halifax", "America/St_Johns"),
        )

        /**
         * The zone a new business starts on (web `preferredTimeZone`): this device's when it is one of
         * the country's; else the country's zone showing the device's time now (a phone set to Bogotá
         * in Cancún); else the country's main one.
         */
        fun preferredZone(country: String?, countryZone: String?, device: String): String? {
            val zones = listOfNotNull(countryZone) + countryZones[country?.uppercase()].orEmpty()
            val main = zones.firstOrNull() ?: return device
            if (device in zones) return device
            val now = Instant.now()
            fun offset(zone: String) = runCatching { ZoneId.of(zone).rules.getOffset(now) }.getOrNull()
            val here = offset(device) ?: return main
            return zones.firstOrNull { offset(it) == here } ?: main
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
